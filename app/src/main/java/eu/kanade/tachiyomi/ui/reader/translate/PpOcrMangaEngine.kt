package eu.kanade.tachiyomi.ui.reader.translate

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 漫画专用 OCR：PP-OCRv6_manga（Kellenok，Apache-2.0，见 assets/manga-ocr/NOTICE.txt），
 * ONNX FP16 检测（0.92MB）+ 识别（10.71MB）+ 19,053 字字典，打包在
 * assets/manga-ocr/，ONNX Runtime 端侧推理，图片不出手机。
 *
 * 管线照模型卡与官方示例（examples/onnx_openvino.py）复刻：
 * - 检测：上下分半重叠 15%、每半长边 1280（长条图按 3:4 页像素预算），边长取 32 倍数，
 *   BGR 通道序 + ImageNet mean/std 归一化（官方示例用 cv2 读图不转 RGB，
 *   这里照抄，不自作主张改通道序）；
 * - DB 后处理：thresh=0.15、box_thresh=0.25、unclip_ratio=1.5（模型卡推荐值；
 *   示例代码里 unclip 是 1.4，以模型卡为准）。无 OpenCV/pyclipper，
 *   用连通域 + 包围盒外扩近似轮廓与多边形 unclip——日漫文字行基本轴对齐，
 *   近似误差由渲染时盖框外扩兜底；
 * - 识别：按检测框裁剪，竖排（高>宽）逆时针转 90°，缩到高 48、
 *   宽按比例，(x/255-0.5)/0.5 归一化，CTC 贪心解码，
 *   词表 = [blank] + 字典 + [空格]。
 *
 * 模型已整图转 FP32（权重 upcast、内部 Cast 改 FP32，文件约翻倍：
 * det 1.82MB + rec 21.33MB）。原因：4.6.48–4.6.50 真机漫画 OCR 恒
 * 检出 0（FP32 IO 边界 Cast 没救回来），而电脑 Python 同管线正常，
 * Kotlin 预处理逐值复刻亦正常——嫌疑集中在 Android ARM 上 ORT 的
 * FP16 内部计算（CPU EP 对 FP16 算子支持不全）。整图 FP32 后
 * FloatBuffer FLOAT 张量全程无 FP16。识别模型输出已是 softmax 概率
 * （每行和为 1，本地实测），置信度直接取发射字符的最大概率均值，
 * 不要再套一层 softmax。
 *
 * 本地已用 Python + onnxruntime 跑通同一管线验证识别质量（叙事/对话列
 * 基本全对，粉色字/浅粉/网点/JPEG 合成页均可检出）；Android 端 ORT
 * 性能未真机验证。
 */
@Inject
@SingleIn(AppScope::class)
class PpOcrMangaEngine(
    private val context: Context,
) : OcrEngine {

    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private val detSession: OrtSession by lazy { createSession(DET_MODEL) }
    private val recSession: OrtSession by lazy { createSession(REC_MODEL) }

    private val vocab: List<String> by lazy {
        val dict = context.assets.open(DICT_FILE).bufferedReader(Charsets.UTF_8)
            .readLines()
            .map { it.trimEnd('\r') }
        listOf("blank") + dict + listOf(" ")
    }

    private fun createSession(assetPath: String): OrtSession {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        val expected = EXPECTED_MODEL_BYTES[assetPath]
        check(expected == null || bytes.size == expected) {
            "模型文件大小不符 $assetPath: ${bytes.size} != $expected"
        }
        val options = OrtSession.SessionOptions().apply {
            // p8：rec 三路并发 + det 两块并发，单 session 线程降到 2
            // 防超订（3×2=6 线程，骁龙 8 Elite 八核留余量给渲染）。
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return env.createSession(bytes, options)
    }

    /**
     * 上次运行的可见诊断（临时，2026-12-12 真机检出 0 深挖）：
     * det 框数、概率图 max/mean、输入张量 mean、bitmap 尺寸/config。
     * pmax≈0 → 输入或模型在真机跑偏；pmax 正常但框 0 → 后处理问题；
     * 框正常但行 0 → rec 问题。MangaPageTranslator 拼进诊断小字。
     */
    @Volatile
    var lastRunInfo: String = "未运行"
        private set

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> = withContext(Dispatchers.Default) {
        val boxes = detect(bitmap)
        // p8：rec 逐行串行是 OCR 大头（每行一次 ORT run + CTC 全词表
        // argmax），三路并发跑同一 session（ORT Run 线程安全）。
        val semaphore = Semaphore(REC_PARALLELISM)
        val lines = coroutineScope {
            boxes.map { box ->
                async { semaphore.withPermit { recognizeLine(bitmap, box.rect) } }
            }.awaitAll().filterNotNull()
        }
        lastRunInfo = "det框${boxes.size} pmax${"%.3f".format(detProbMax)} " +
            "pmean${"%.4f".format(detProbMean)} imean${"%.2f".format(detInputMean)} " +
            "${bitmap.width}x${bitmap.height} ${bitmap.config}"
        logcat(LogPriority.INFO) {
            "Manga OCR: $lastRunInfo, ${lines.size} rec lines"
        }
        lines
    }

    // detectTile 回填的诊断统计（单线程顺序跑，无并发写）
    private var detProbMax = 0f
    private var detProbMean = 0f
    private var detInputMean = 0f
    private var detTileCount = 0

    // ---------- 检测 ----------

    /** 检测框 + 域内平均概率（分块合并去重、限框数时按它排序）。 */
    private data class DetBox(val rect: Rect, val score: Float)

    /**
     * 分块检测：整页上下两半、重叠 15%，每半长边 1280 分别检测再合并去重。
     * 2026-12-12 本地合成整页实测（1500×2250 与 2000×3000、多气泡/小字/
     * 日历数字）：整页 960 出 30–45 框（数字行碎成一片），分半 1280 出
     * 21–23 框最干净、GT 全命中；代价本地总耗时约 1.0s→2.3s。
     * 有效分辨率约整页 960 的 1.9 倍，治小字漏检。长条图同样分半，
     * 每半仍走像素预算缩放。
     */
    private suspend fun detect(bitmap: Bitmap): List<DetBox> {
        detProbMax = 0f
        detProbMean = 0f
        detInputMean = 0f
        detTileCount = 0
        val pageH = bitmap.height
        val overlap = (pageH * TILE_OVERLAP_RATIO).toInt()
        val mid = pageH / 2
        val tiles = listOf(
            0 to min(pageH, mid + overlap / 2),
            max(0, mid - overlap / 2) to pageH,
        )
        // p8：上下两块并发检测（旧串行，det 占 OCR 约一半）。
        val all = coroutineScope {
            tiles.map { (top, bottom) ->
                async {
                    val tile = Bitmap.createBitmap(bitmap, 0, top, bitmap.width, bottom - top)
                    try {
                        detectTile(tile).map { box ->
                            DetBox(Rect(box.rect).apply { offset(0, top) }, box.score)
                        }
                    } finally {
                        tile.recycle()
                    }
                }
            }.awaitAll().flatten()
        }
        // 重叠区同一行会被检两次：IoU>0.5 留分数高的。
        val deduped = mutableListOf<DetBox>()
        for (box in all.sortedByDescending { it.score }) {
            if (deduped.none { iou(it.rect, box.rect) > 0.5f }) deduped += box
        }
        // 框数上限保护：rec 逐行跑，框爆了真机耗时失控；按分数截断。
        // p8 另滤原图坐标下过小的噪声框（边 <8px 不可能是字），省 rec。
        return deduped
            .filter { it.rect.width() >= MIN_BOX_PX && it.rect.height() >= MIN_BOX_PX }
            .take(MAX_DET_BOXES)
    }

    private fun iou(a: Rect, b: Rect): Float {
        val inter = Rect(a)
        if (!inter.intersect(b)) return 0f
        val interArea = inter.width().toFloat() * inter.height()
        val unionArea = a.width().toFloat() * a.height() + b.width().toFloat() * b.height() - interArea
        return if (unionArea > 0) interArea / unionArea else 0f
    }

    /** 单块检测，返回块坐标系下的文字行矩形（已 unclip 外扩）。 */
    private fun detectTile(bitmap: Bitmap): List<DetBox> {
        val pageW = bitmap.width
        val pageH = bitmap.height
        val ratio = if (max(pageW, pageH).toFloat() / min(pageW, pageH) > 2f) {
            min(1f, sqrt(0.75f * DET_LONG_SIDE * DET_LONG_SIDE / (pageW.toFloat() * pageH)))
        } else {
            DET_LONG_SIDE.toFloat() / max(pageW, pageH)
        }
        val rw = max((pageW * ratio / 32).roundToInt() * 32, 32)
        val rh = max((pageH * ratio / 32).roundToInt() * 32, 32)

        val resized = Bitmap.createScaledBitmap(bitmap, rw, rh, true)
        val pixels = IntArray(rw * rh)
        resized.getPixels(pixels, 0, rw, 0, 0, rw, rh)
        if (resized !== bitmap) resized.recycle()

        // BGR + ImageNet mean/std（照官方示例，cv2 读图即 BGR 不转换）
        val input = FloatArray(3 * rw * rh)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (i in pixels.indices) {
            val p = pixels[i]
            val b = (p and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val r = ((p shr 16) and 0xFF) / 255f
            input[i] = (b - mean[0]) / std[0]
            input[rw * rh + i] = (g - mean[1]) / std[1]
            input[2 * rw * rh + i] = (r - mean[2]) / std[2]
        }

        val pred = runModel(detSession, input, longArrayOf(1, 3, rh.toLong(), rw.toLong()))
        // 诊断统计：两 tile 取 pmax 最大、pmean/imean 平均（p8 并发写加锁）
        var pMax = 0f
        var pSum = 0.0
        for (v in pred) {
            if (v > pMax) pMax = v
            pSum += v
        }
        var iSum = 0.0
        for (v in input) iSum += v
        synchronized(this) {
            if (pMax > detProbMax) detProbMax = pMax
            detTileCount++
            detProbMean += ((pSum / pred.size).toFloat() - detProbMean) / detTileCount
            detInputMean += ((iSum / input.size).toFloat() - detInputMean) / detTileCount
        }
        // pred: [1, 1, rh, rw] 概率图
        return dbPostProcess(pred, rw, rh, pageW, pageH)
    }

    /**
     * DB 后处理（无 OpenCV 版）：二值化 → 连通域 → 域内平均概率过滤 →
     * 包围盒按 unclip 距离外扩 → 缩回原图坐标。
     */
    private fun dbPostProcess(pred: FloatArray, rw: Int, rh: Int, pageW: Int, pageH: Int): List<DetBox> {
        val mask = BooleanArray(rw * rh) { pred[it] > THRESH }
        val visited = BooleanArray(rw * rh)
        val boxes = mutableListOf<DetBox>()
        val stack = ArrayDeque<Int>()

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            // BFS 一个连通域，同时统计包围盒、像素数、概率和、边界像素数
            var count = 0
            var scoreSum = 0f
            var boundary = 0
            var minX = rw
            var maxX = -1
            var minY = rh
            var maxY = -1
            stack.clear()
            stack.addLast(start)
            visited[start] = true
            while (stack.isNotEmpty()) {
                val idx = stack.removeLast()
                val x = idx % rw
                val y = idx / rw
                count++
                scoreSum += pred[idx]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                var isBoundary = false
                for ((dx, dy) in NEIGHBORS) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until rw || ny !in 0 until rh) {
                        isBoundary = true
                        continue
                    }
                    val nIdx = ny * rw + nx
                    if (!mask[nIdx]) {
                        isBoundary = true
                    } else if (!visited[nIdx]) {
                        visited[nIdx] = true
                        stack.addLast(nIdx)
                    }
                }
                if (isBoundary) boundary++
            }
            if (count < MIN_COMPONENT_PIXELS) continue
            if (scoreSum / count < BOX_THRESH) continue
            val boxW = maxX - minX + 1
            val boxH = maxY - minY + 1
            if (min(boxW, boxH) < MIN_BOX_SIDE) continue

            // unclip：外扩距离 = 面积 * ratio / 周长（面积用像素数、
            // 周长用边界像素数近似，官方是轮廓多边形的面积/周长）
            val expand = (count.toFloat() * UNCLIP_RATIO / max(boundary, 1))
                .coerceIn(1f, MAX_EXPAND_PX)
            val left = floor((minX - expand) / rw * pageW).toInt().coerceIn(0, pageW)
            val top = floor((minY - expand) / rh * pageH).toInt().coerceIn(0, pageH)
            val right = ceil((maxX + 1 + expand) / rw * pageW).toInt().coerceIn(0, pageW)
            val bottom = ceil((maxY + 1 + expand) / rh * pageH).toInt().coerceIn(0, pageH)
            if (right - left >= 4 && bottom - top >= 4) {
                boxes += DetBox(Rect(left, top, right, bottom), scoreSum / count)
            }
        }
        return boxes
    }

    // ---------- 识别 ----------

    private fun recognizeLine(bitmap: Bitmap, box: Rect): OcrLine? {
        val cropW = box.width()
        val cropH = box.height()
        if (cropW <= 0 || cropH <= 0) return null
        var crop = Bitmap.createBitmap(bitmap, box.left, box.top, cropW, cropH)
        val vertical = cropH > cropW
        if (vertical) {
            // 竖排逆时针转 90° 成横排（官方示例 ROTATE_90_COUNTERCLOCKWISE）
            val rotated = Bitmap.createBitmap(
                crop, 0, 0, cropW, cropH,
                Matrix().apply { postRotate(-90f) }, true,
            )
            crop.recycle()
            crop = rotated
        }
        val targetW = max(16, (REC_HEIGHT.toFloat() * crop.width / max(1, crop.height)).roundToInt())
        val resized = Bitmap.createScaledBitmap(crop, targetW, REC_HEIGHT, true)
        val pixels = IntArray(targetW * REC_HEIGHT)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, REC_HEIGHT)
        if (resized !== crop) resized.recycle()
        crop.recycle()

        // BGR + (x/255 - 0.5) / 0.5（照官方示例）
        val input = FloatArray(3 * targetW * REC_HEIGHT)
        for (i in pixels.indices) {
            val p = pixels[i]
            input[i] = ((p and 0xFF) / 255f - 0.5f) / 0.5f
            input[targetW * REC_HEIGHT + i] = (((p shr 8) and 0xFF) / 255f - 0.5f) / 0.5f
            input[2 * targetW * REC_HEIGHT + i] = (((p shr 16) and 0xFF) / 255f - 0.5f) / 0.5f
        }

        val probs = runModel(
            recSession, input,
            longArrayOf(1, 3, REC_HEIGHT.toLong(), targetW.toLong()),
        )
        // probs: [1, T, V]，模型输出已是 softmax 概率（每行和为 1）
        val vocabSize = vocab.size
        val steps = probs.size / vocabSize
        if (steps <= 0) return null

        val text = StringBuilder()
        var prevIndex = -1
        var probSum = 0f
        var emitted = 0
        for (t in 0 until steps) {
            val offset = t * vocabSize
            var bestIndex = 0
            var bestValue = probs[offset]
            for (v in 1 until vocabSize) {
                val value = probs[offset + v]
                if (value > bestValue) {
                    bestValue = value
                    bestIndex = v
                }
            }
            if (bestIndex != 0 && bestIndex != prevIndex) {
                text.append(vocab[bestIndex])
                probSum += bestValue
                emitted++
            }
            prevIndex = bestIndex
        }
        val result = text.toString().trim()
        if (result.isEmpty()) return null
        return OcrLine(
            text = result,
            rect = Rect(box),
            confidence = if (emitted > 0) probSum / emitted else 0f,
            vertical = vertical,
        )
    }

    // ---------- ORT 基础 ----------

    /** 跑一次模型：FP32 输入张量（模型图边界有 Cast 转 FP16），输出读回 FloatArray。 */
    private fun runModel(session: OrtSession, input: FloatArray, shape: LongArray): FloatArray {
        val buffer = ByteBuffer.allocateDirect(input.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(input)
        buffer.rewind()
        OnnxTensor.createTensor(env, buffer, shape).use { tensor ->
            session.run(mapOf(INPUT_NAME to tensor)).use { result ->
                val output = result[0] as OnnxTensor
                val floatBuffer = output.floatBuffer
                val out = FloatArray(floatBuffer.remaining())
                floatBuffer.get(out)
                return out
            }
        }
    }

    private companion object {
        const val DET_MODEL = "manga-ocr/manga_det_fp32.onnx"
        const val REC_MODEL = "manga-ocr/manga_rec_fp32.onnx"
        const val DICT_FILE = "manga-ocr/ppocrv6_dict.txt"
        const val INPUT_NAME = "x"

        /** assets 模型期望字节数，防打包/读取损坏时静默跑偏。 */
        val EXPECTED_MODEL_BYTES = mapOf(
            DET_MODEL to 1_819_019,
            REC_MODEL to 21_334_819,
        )

        const val DET_LONG_SIDE = 1280
        const val TILE_OVERLAP_RATIO = 0.15f
        // p8：80→56。真机整页检出约 19-25 框，56 已留足余量；
        // 黑白密线条页噪声框多，截断保 rec 耗时有界。
        const val MAX_DET_BOXES = 56
        const val REC_PARALLELISM = 3
        const val MIN_BOX_PX = 8
        const val THRESH = 0.15f
        const val BOX_THRESH = 0.25f
        const val UNCLIP_RATIO = 1.5f
        const val MIN_COMPONENT_PIXELS = 12
        const val MIN_BOX_SIDE = 3
        const val MAX_EXPAND_PX = 24f
        const val REC_HEIGHT = 48

        val NEIGHBORS = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}

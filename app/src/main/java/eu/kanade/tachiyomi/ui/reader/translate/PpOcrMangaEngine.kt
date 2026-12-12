package eu.kanade.tachiyomi.ui.reader.translate

import ai.onnxruntime.OnnxJavaType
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
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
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
 * - 检测：长边缩到 960（长条图按 3:4 页像素预算），边长取 32 倍数，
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
 * 模型输入是 tensor(float16)：用 ByteBuffer + OnnxJavaType.FLOAT16 建张量，
 * float→half 位转换手写（不依赖 android.util.Half 的 API 级别）。
 * 输出用 getFloatBuffer() 读（ORT 会把 fp16 转成 float）。
 *
 * 本地已用 Python + onnxruntime 跑通同一管线验证识别质量（叙事/对话列
 * 基本全对）；Android 端 ORT 性能与 FP16 张量路径未真机验证。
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
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        return env.createSession(bytes, options)
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> = withContext(Dispatchers.Default) {
        val boxes = detect(bitmap)
        boxes.mapNotNull { box -> recognizeLine(bitmap, box) }
    }

    // ---------- 检测 ----------

    /** 返回原图坐标系下的文字行矩形（已 unclip 外扩）。 */
    private fun detect(bitmap: Bitmap): List<Rect> {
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
        // pred: [1, 1, rh, rw] 概率图
        return dbPostProcess(pred, rw, rh, pageW, pageH)
    }

    /**
     * DB 后处理（无 OpenCV 版）：二值化 → 连通域 → 域内平均概率过滤 →
     * 包围盒按 unclip 距离外扩 → 缩回原图坐标。
     */
    private fun dbPostProcess(pred: FloatArray, rw: Int, rh: Int, pageW: Int, pageH: Int): List<Rect> {
        val mask = BooleanArray(rw * rh) { pred[it] > THRESH }
        val visited = BooleanArray(rw * rh)
        val boxes = mutableListOf<Rect>()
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
                boxes += Rect(left, top, right, bottom)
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

        val logits = runModel(
            recSession, input,
            longArrayOf(1, 3, REC_HEIGHT.toLong(), targetW.toLong()),
        )
        // logits: [1, T, V]
        val vocabSize = vocab.size
        val steps = logits.size / vocabSize
        if (steps <= 0) return null

        val text = StringBuilder()
        var prevIndex = -1
        var probSum = 0f
        var emitted = 0
        for (t in 0 until steps) {
            val offset = t * vocabSize
            var bestIndex = 0
            var bestValue = logits[offset]
            for (v in 1 until vocabSize) {
                val value = logits[offset + v]
                if (value > bestValue) {
                    bestValue = value
                    bestIndex = v
                }
            }
            if (bestIndex != 0 && bestIndex != prevIndex) {
                text.append(vocab[bestIndex])
                // 发射字符的 softmax 概率（只对发射步算，省开销）
                var denom = 0f
                for (v in 0 until vocabSize) {
                    denom += exp((logits[offset + v] - bestValue).toDouble()).toFloat()
                }
                probSum += 1f / denom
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

    /** 跑一次模型：float 输入转 FP16 张量，输出读回 FloatArray。 */
    private fun runModel(session: OrtSession, input: FloatArray, shape: LongArray): FloatArray {
        val buffer = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
        for (value in input) buffer.putShort(floatToHalfBits(value))
        buffer.rewind()
        OnnxTensor.createTensor(env, buffer, shape, OnnxJavaType.FLOAT16).use { tensor ->
            session.run(mapOf(INPUT_NAME to tensor)).use { result ->
                val output = result[0] as OnnxTensor
                val floatBuffer = output.floatBuffer
                val out = FloatArray(floatBuffer.remaining())
                floatBuffer.get(out)
                return out
            }
        }
    }

    /** float → IEEE 754 half 位模式（输入都是归一化后的小数值，无需处理 inf/nan 全集）。 */
    private fun floatToHalfBits(value: Float): Short {
        val bits = value.toRawBits()
        val sign = (bits shr 16) and 0x8000
        var exponent = ((bits shr 23) and 0xFF) - 112
        var mantissa = bits and 0x7FFFFF
        if (exponent >= 31) return (sign or 0x7C00).toShort() // inf
        if (exponent <= 0) {
            if (exponent < -10) return sign.toShort() // 下溢为 0
            mantissa = mantissa or 0x800000
            val shift = 14 - exponent
            var half = mantissa shr shift
            if ((mantissa shr (shift - 1)) and 1 == 1) half++ // 四舍五入
            return (sign or half).toShort()
        }
        // 正常数：尾数截断+四舍五入
        var half = sign or (exponent shl 10) or (mantissa shr 13)
        if (mantissa and 0x1000 != 0) half++
        return half.toShort()
    }

    private companion object {
        const val DET_MODEL = "manga-ocr/manga_det_fp16.onnx"
        const val REC_MODEL = "manga-ocr/manga_rec_fp16.onnx"
        const val DICT_FILE = "manga-ocr/ppocrv6_dict.txt"
        const val INPUT_NAME = "x"

        const val DET_LONG_SIDE = 960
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

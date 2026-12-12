package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 一块译好的文字：位置（原图像素坐标，气泡整体包围盒）+ 原文 + 译文。 */
data class TranslatedBlock(
    val rect: Rect,
    val originalText: String,
    val translatedText: String,
    /** OCR 平均置信度 0..1；0 表示引擎没给。 */
    val confidence: Float,
)

/** 翻译一页的结果。失败原因分开，UI 给不同的中文提示。 */
sealed interface PageTranslationResult {
    data class Success(val blocks: List<TranslatedBlock>) : PageTranslationResult

    /** 翻译模型还没下好（没 Wi-Fi 或下载失败）。 */
    data object ModelNotReady : PageTranslationResult

    /** OCR 没认出可译的日文（可能是纯图页或全是拟声词）。 */
    data object NoTextFound : PageTranslationResult

    data class Failed(val cause: Throwable) : PageTranslationResult
}

/**
 * 日漫一页的本地翻译管线：OCR（[PpOcrMangaEngine] 漫画专用，失败回退
 * [MlKitOcrEngine]）→ 行过滤/聚类成气泡块 → [TranslationEngine] 逐块翻译。
 * 嵌字渲染在 [TranslatedPageRenderer]。
 *
 * 聚类（2026-12-12 Boss 真机反馈后重做）：P0 把竖排多列逐列翻、顺序碎。
 * 现在同一气泡的竖排多列先按右→左合并成完整一句再翻译；横排上→下。
 * 合并判据按列宽/行高相对量算，不用绝对像素，适应不同分辨率页面。
 * 低置信度行、纯拟声词（短片假名串）丢弃，不盖框——宁缺毋滥。
 */
@Inject
@SingleIn(AppScope::class)
class MangaPageTranslator(
    private val engine: TranslationEngine,
    private val mangaOcr: PpOcrMangaEngine,
    private val mlKitOcr: MlKitOcrEngine,
) {

    suspend fun translatePage(bitmap: Bitmap): PageTranslationResult {
        if (!engine.ensureModel()) return PageTranslationResult.ModelNotReady
        return try {
            val clusters = clusterLines(recognizeWithFallback(bitmap))
            if (clusters.isEmpty()) return PageTranslationResult.NoTextFound
            val translations = engine.translate(clusters.map { it.text })
            val blocks = clusters.mapIndexed { index, cluster ->
                TranslatedBlock(
                    rect = cluster.rect,
                    originalText = cluster.text,
                    translatedText = translations.getOrElse(index) { cluster.text },
                    confidence = cluster.confidence,
                )
            }
            PageTranslationResult.Success(blocks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Error 也要兜住（UnsatisfiedLinkError/NoClassDefFoundError 等），
            // 变成 Failed 让 UI 弹提示，不要带崩阅读器。
            logcat(LogPriority.WARN, e) { "Manga page translation failed" }
            PageTranslationResult.Failed(e)
        }
    }

    /**
     * 漫画 OCR 优先，过滤后为空（抛异常、返回空、或认出的行全被过滤）
     * 都回退 ML Kit，不整页失败；两边都空才由调用方报 NoTextFound。
     * ORT 加载/链接类 Error（UnsatisfiedLinkError、NoClassDefFoundError）
     * 同样回退。
     *
     * 2026-12-12 真机教训：4.6.48 粉字页漫画 OCR 结果为空却没回退，
     * 直接误报「这一页没识别出日文」。空结果和异常一样是失败信号。
     */
    private suspend fun recognizeWithFallback(bitmap: Bitmap): List<OcrLine> {
        val mangaLines = try {
            filterLines(mangaOcr.recognize(bitmap))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Manga OCR failed, falling back to ML Kit OCR" }
            emptyList()
        }
        if (mangaLines.isNotEmpty()) {
            logcat(LogPriority.INFO) { "Manga OCR kept ${mangaLines.size} lines" }
            return mangaLines
        }
        logcat(LogPriority.WARN) { "Manga OCR empty, falling back to ML Kit OCR" }
        val mlKitLines = filterLines(mlKitOcr.recognize(bitmap))
        logcat(LogPriority.INFO) { "ML Kit OCR kept ${mlKitLines.size} lines" }
        return mlKitLines
    }

    /** 模型状态透传给设置页。 */
    suspend fun modelState(): TranslationEngine.ModelState = engine.modelState()

    /** 设置页点"下载模型"时调用。 */
    suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) { engine.ensureModel() }

    private data class Cluster(
        val text: String,
        val rect: Rect,
        val confidence: Float,
    )

    private fun filterLines(lines: List<OcrLine>): List<OcrLine> {
        val kept = lines.filter { line ->
            val text = line.text.trim()
            text.isNotEmpty() &&
                // 置信度 0 = 引擎没给，不据此丢弃；给了且太低才丢。
                line.confidence !in 0.01f..MIN_CONFIDENCE &&
                text.any { it.isJapanese() } &&
                !isLikelySoundEffect(text)
        }
        // 去重：两个框高度重叠（IoU>0.5）时留置信度高的，防检测双框叠字。
        val sorted = kept.sortedByDescending { it.confidence }
        val result = mutableListOf<OcrLine>()
        for (line in sorted) {
            if (result.none { iou(it.rect, line.rect) > 0.5f }) result += line
        }
        return result
    }

    private fun iou(a: Rect, b: Rect): Float {
        val inter = Rect(a)
        if (!inter.intersect(b)) return 0f
        val interArea = inter.width().toFloat() * inter.height()
        val unionArea = a.width().toFloat() * a.height() + b.width().toFloat() * b.height() - interArea
        return if (unionArea > 0) interArea / unionArea else 0f
    }

    /**
     * 相邻同方向行合并成气泡块（并查集）。
     *
     * 竖排两列合并条件：列间距 ≤ 1.6 倍平均列宽，且纵向重叠 ≥ 较短列的 25%
     * （或一列的纵向中心落在另一列纵向范围内——短列/碎列贴长列的情况）。
     * 横排同理转置。方向不同的行不合并（旁白框和气泡不会粘一起）。
     */
    private fun clusterLines(lines: List<OcrLine>): List<Cluster> {
        if (lines.isEmpty()) return emptyList()
        val parent = IntArray(lines.size) { it }
        fun find(i: Int): Int {
            var root = i
            while (parent[root] != root) root = parent[root]
            var cur = i
            while (parent[cur] != root) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }
        for (i in lines.indices) {
            for (j in i + 1 until lines.size) {
                val a = lines[i]
                val b = lines[j]
                if (a.vertical != b.vertical) continue
                if (sameBubble(a, b)) parent[find(i)] = find(j)
            }
        }
        return lines.indices
            .groupBy { find(it) }
            .values
            .map { indices ->
                val group = indices.map { lines[it] }
                val ordered = if (group.first().vertical) {
                    // 竖排：列从右往左读；同列碎片（x 接近）按上→下。
                    group.sortedWith(
                        compareByDescending<OcrLine> { it.rect.centerX() }
                            .thenBy { it.rect.top },
                    )
                } else {
                    group.sortedWith(
                        compareBy<OcrLine> { it.rect.centerY() }
                            .thenBy { it.rect.left },
                    )
                }
                val rect = Rect(ordered.first().rect)
                ordered.drop(1).forEach { rect.union(it.rect) }
                Cluster(
                    text = ordered.joinToString("") { it.text.trim() },
                    rect = rect,
                    confidence = group.map { it.confidence }.average().toFloat(),
                )
            }
            .sortedWith(compareBy({ it.rect.top }, { -it.rect.right }))
            .take(MAX_BLOCKS)
    }

    private fun sameBubble(a: OcrLine, b: OcrLine): Boolean {
        return if (a.vertical) {
            val gapX = max(0, max(a.rect.left, b.rect.left) - min(a.rect.right, b.rect.right))
            val avgColWidth = (a.rect.width() + b.rect.width()) / 2f
            val overlapY = min(a.rect.bottom, b.rect.bottom) - max(a.rect.top, b.rect.top)
            val minHeight = min(a.rect.height(), b.rect.height())
            gapX <= avgColWidth * COLUMN_GAP_RATIO &&
                (overlapY >= minHeight * OVERLAP_RATIO ||
                    centerInside(a.rect.centerY(), b.rect.top, b.rect.bottom) ||
                    centerInside(b.rect.centerY(), a.rect.top, a.rect.bottom))
        } else {
            val gapY = max(0, max(a.rect.top, b.rect.top) - min(a.rect.bottom, b.rect.bottom))
            val avgRowHeight = (a.rect.height() + b.rect.height()) / 2f
            val overlapX = min(a.rect.right, b.rect.right) - max(a.rect.left, b.rect.left)
            val minWidth = min(a.rect.width(), b.rect.width())
            gapY <= avgRowHeight * COLUMN_GAP_RATIO &&
                (overlapX >= minWidth * OVERLAP_RATIO ||
                    centerInside(a.rect.centerX(), b.rect.left, b.rect.right) ||
                    centerInside(b.rect.centerX(), a.rect.left, a.rect.right))
        }
    }

    private fun centerInside(center: Int, start: Int, end: Int): Boolean =
        center in start..end || abs(center - (start + end) / 2) <= (end - start) / 2

    private fun Char.isJapanese(): Boolean =
        this in '\u3040'..'\u30FF' || this in '\u4E00'..'\u9FFF' || this in '\u3400'..'\u4DBF'

    /** 纯短片假名串多半是拟声词（ドクン、バン之类），不翻不盖。 */
    private fun isLikelySoundEffect(text: String): Boolean {
        val cleaned = text.filterNot { it in "…・！？!?ー〜~" }
        return cleaned.length in 1..5 && cleaned.all { it in '\u30A0'..'\u30FF' }
    }

    private companion object {
        const val MIN_CONFIDENCE = 0.5f
        const val MAX_BLOCKS = 40
        const val COLUMN_GAP_RATIO = 1.6f
        const val OVERLAP_RATIO = 0.25f
    }
}

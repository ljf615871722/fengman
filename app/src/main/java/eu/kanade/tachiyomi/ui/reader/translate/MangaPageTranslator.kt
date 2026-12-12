package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min

/** 一块译好的文字：位置（原图像素坐标）+ 原文 + 译文。 */
data class TranslatedBlock(
    val rect: Rect,
    val originalText: String,
    val translatedText: String,
    /** OCR 平均置信度 0..1；0 表示 ML Kit 没给。 */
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
 * 日漫一页的本地翻译管线（P0）：ML Kit 日文 OCR → 文本行聚类成气泡块 →
 * [TranslationEngine] 逐块翻译。嵌字渲染在 [TranslatedPageRenderer]。
 *
 * OCR 用打包版 com.google.mlkit:text-recognition-japanese（模型在 APK 里，
 * 约 +4MB，开箱离线）；翻译模型仍按需 Wi-Fi 下载（见 MlKitTranslationEngine）。
 *
 * 聚类是启发式：同方向（竖排/横排）、位置相邻的行合并成一块；
 * 竖排块内按列从右往左拼（日漫阅读顺序），横排按行从上往下拼。
 * 低置信度行、纯拟声词（短片假名串）直接丢弃，不盖框——宁缺毋滥，
 * 乱码框比不翻更难看。
 */
@Inject
@SingleIn(AppScope::class)
class MangaPageTranslator(
    private val engine: TranslationEngine,
) {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    suspend fun translatePage(bitmap: Bitmap): PageTranslationResult {
        if (!engine.ensureModel()) return PageTranslationResult.ModelNotReady
        return try {
            val ocrText = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
            val clusters = clusterLines(extractLines(ocrText))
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
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Manga page translation failed" }
            PageTranslationResult.Failed(e)
        }
    }

    /** 模型状态透传给设置页。 */
    suspend fun modelState(): TranslationEngine.ModelState = engine.modelState()

    /** 设置页点"下载模型"时调用。 */
    suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) { engine.ensureModel() }

    private data class OcrLine(
        val text: String,
        val rect: Rect,
        val confidence: Float,
        val vertical: Boolean,
    )

    private data class Cluster(
        val text: String,
        val rect: Rect,
        val confidence: Float,
    )

    private fun extractLines(ocrText: Text): List<OcrLine> {
        val lines = mutableListOf<OcrLine>()
        for (block in ocrText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
                // 置信度 0 = ML Kit 没给（旧 Play 服务），不据此丢弃；给了且太低才丢。
                if (line.confidence in 0.01f..MIN_CONFIDENCE) continue
                if (!text.any { it.isJapanese() }) continue
                if (isLikelySoundEffect(text)) continue
                lines += OcrLine(
                    text = text,
                    rect = Rect(rect),
                    confidence = line.confidence,
                    vertical = rect.height() > rect.width() * VERTICAL_RATIO,
                )
            }
        }
        return lines
    }

    /**
     * 相邻同方向行合并成块（并查集）：两行矩形各外扩半个行高后相交，
     * 且方向一致，就认为在同一个气泡里。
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
                if (expandedIntersects(a.rect, b.rect)) {
                    parent[find(i)] = find(j)
                }
            }
        }
        return lines.indices
            .groupBy { find(it) }
            .values
            .map { indices ->
                val group = indices.map { lines[it] }
                val ordered = if (group.first().vertical) {
                    // 竖排：列从右往左读。
                    group.sortedByDescending { it.rect.centerX() }
                } else {
                    group.sortedBy { it.rect.top }
                }
                val rect = Rect(ordered.first().rect)
                ordered.drop(1).forEach { rect.union(it.rect) }
                Cluster(
                    text = ordered.joinToString("") { it.text },
                    rect = rect,
                    confidence = group.map { it.confidence }.average().toFloat(),
                )
            }
            .sortedWith(compareBy({ it.rect.top }, { -it.rect.right }))
            .take(MAX_BLOCKS)
    }

    private fun expandedIntersects(a: Rect, b: Rect): Boolean {
        val padA = max(a.width(), a.height()) / 2
        val padB = max(b.width(), b.height()) / 2
        val pad = min(padA, padB).coerceAtLeast(8)
        return Rect(a).apply { inset(-pad, -pad) }.intersect(Rect(b).apply { inset(-pad, -pad) })
    }

    private fun Char.isJapanese(): Boolean =
        this in '\u3040'..'\u30FF' || this in '\u4E00'..'\u9FFF' || this in '\u3400'..'\u4DBF'

    /** 纯短片假名串多半是拟声词（ドクン、バン之类），P0 不翻不盖。 */
    private fun isLikelySoundEffect(text: String): Boolean {
        val cleaned = text.filterNot { it in "…・！？!?ー〜~" }
        return cleaned.length in 1..5 && cleaned.all { it in '\u30A0'..'\u30FF' }
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    private companion object {
        const val MIN_CONFIDENCE = 0.5f
        const val VERTICAL_RATIO = 1.2f
        const val MAX_BLOCKS = 40
    }
}

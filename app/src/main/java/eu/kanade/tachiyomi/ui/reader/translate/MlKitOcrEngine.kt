package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit 日文 OCR（打包版 com.google.mlkit:text-recognition-japanese）。
 *
 * P0 的默认引擎，Boss 真机试后认为竖排多列识别碎、顺序乱，
 * 2026-12-12 起降为兜底：[PpOcrMangaEngine] 失败时回退到这里，
 * 也方便日后对比。过滤/聚类不在这里做，见 [MangaPageTranslator]。
 */
@Inject
@SingleIn(AppScope::class)
class MlKitOcrEngine : OcrEngine {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(bitmap: Bitmap): List<OcrLine> {
        val ocrText = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitTask()
        val lines = mutableListOf<OcrLine>()
        for (block in ocrText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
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
        const val VERTICAL_RATIO = 1.2f
    }
}

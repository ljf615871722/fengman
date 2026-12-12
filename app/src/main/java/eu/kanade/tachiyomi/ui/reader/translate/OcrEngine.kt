package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Rect

/** OCR 认出的一行文字：位置（原图像素坐标）+ 文字 + 置信度 + 是否竖排。 */
data class OcrLine(
    val text: String,
    val rect: Rect,
    /** 平均置信度 0..1；0 表示引擎没给。 */
    val confidence: Float,
    val vertical: Boolean,
)

/**
 * 日漫 OCR 引擎接口（与 [TranslationEngine] 对称，可插拔）。
 *
 * 默认实现 [PpOcrMangaEngine]（PP-OCRv6_manga，漫画专用，Boss 2026-12-12
 * 真机试后拍板换掉 ML Kit）；[MlKitOcrEngine] 保留作兜底/对比，
 * 漫画 OCR 抛异常时 [MangaPageTranslator] 自动回退到它。
 *
 * 实现只能用端侧模型，图片不出手机（Boss 铁律）。
 */
interface OcrEngine {

    /**
     * 识别整页，返回行级结果（未聚类、未过滤拟声词——那是
     * [MangaPageTranslator] 的事，两个引擎共用同一套后处理）。
     * 失败抛异常，由调用方决定回退还是报错。
     */
    suspend fun recognize(bitmap: Bitmap): List<OcrLine>
}

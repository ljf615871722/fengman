package eu.kanade.tachiyomi.ui.reader.translate

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max
import kotlin.math.min

/**
 * 把译文嵌回原图（P0）：原图副本上每块盖圆角白框 + 中文横排自动换行，
 * 字号按框大小自适应（放不下就缩，缩到下限还放不下就允许框向下长一点）。
 *
 * 生成"译图"而不是阅读器浮层：缩放/翻页天然兼容，不用跟各 viewer
 * 的坐标同步。原图不改动，返回新 Bitmap；调用方负责回收旧译图。
 */
object TranslatedPageRenderer {

    fun render(source: Bitmap, blocks: List<TranslatedBlock>): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 0, 0, 0)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, source.width / 900f)
        }
        for (block in blocks) {
            if (block.translatedText.isBlank()) continue
            drawBlock(canvas, source.width, source.height, block, boxPaint, borderPaint)
        }
        return result
    }

    private fun drawBlock(
        canvas: Canvas,
        pageWidth: Int,
        pageHeight: Int,
        block: TranslatedBlock,
        boxPaint: Paint,
        borderPaint: Paint,
    ) {
        val pad = max(6f, pageWidth / 220f)
        // 框比原文块略放大一圈，盖住原文边缘；不超出页面。
        val box = RectF(
            max(0f, block.rect.left - pad),
            max(0f, block.rect.top - pad),
            min(pageWidth.toFloat(), block.rect.right + pad),
            min(pageHeight.toFloat(), block.rect.bottom + pad),
        )
        val textWidth = (box.width() - pad * 2).toInt().coerceAtLeast(24)
        val layout = fitLayout(block.translatedText, textWidth, box.height() - pad * 2)
        // 字缩到下限还比框高：框向下长（不超页面），宁可多盖一点画面也不截字。
        val neededHeight = layout.height + pad * 2
        if (neededHeight > box.height()) {
            box.bottom = min(pageHeight.toFloat(), box.top + neededHeight)
        }
        val radius = max(8f, pageWidth / 160f)
        canvas.drawRoundRect(box, radius, radius, boxPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)
        canvas.save()
        canvas.translate(box.left + pad, box.top + pad)
        layout.draw(canvas)
        canvas.restore()
    }

    /** 从大到小试字号，选第一个能塞进框高的；都塞不下就用最小号。 */
    private fun fitLayout(text: String, width: Int, maxHeight: Float): StaticLayout {
        var size = MAX_TEXT_SIZE
        while (size > MIN_TEXT_SIZE) {
            val layout = buildLayout(text, width, size)
            if (layout.height <= maxHeight) return layout
            size -= TEXT_SIZE_STEP
        }
        return buildLayout(text, width, MIN_TEXT_SIZE)
    }

    private fun buildLayout(text: String, width: Int, textSize: Float): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            this.textSize = textSize
            typeface = Typeface.DEFAULT_BOLD
        }
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.15f)
            .setIncludePad(false)
            .build()
    }

    // 字号是原图像素单位（页面图常见宽 1200–2000px）；P1 再按框宽比例细化。
    private const val MAX_TEXT_SIZE = 44f
    private const val MIN_TEXT_SIZE = 20f
    private const val TEXT_SIZE_STEP = 4f
}

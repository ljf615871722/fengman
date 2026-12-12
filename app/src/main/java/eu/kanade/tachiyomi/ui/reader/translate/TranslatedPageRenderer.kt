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
 * 把译文嵌回原图：每块盖圆角白框 + 中文横排居中，生成"译图"
 * （原图不改动，返回新 Bitmap；调用方负责回收旧译图）。
 *
 * 2026-12-12 Boss 真机反馈后重做盖框：P0 的框只盖识别块一小块，
 * 原文露在框外、中文像贴标签。现在框按气泡整体来：
 * - 包围盒四边外扩（原文全盖住，包括列间距里的残字边缘）；
 * - 竖排气泡（高窄）横排中文放不下时，框以气泡中心向两侧加宽，
 *   最宽到页宽 46%，宁可多盖一点画面也不挤小字；
 * - 字号从大到小试，选能塞进框的最大号，垂直居中；
 * - 框高不够时上下对称长（不超页面），不截字。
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
            color = Color.argb(70, 0, 0, 0)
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
        val rect = block.rect
        val pad = max(14f, pageWidth / 90f)
        // 气泡整体包围盒外扩，原文全盖住
        var left = rect.left - pad
        var right = rect.right + pad
        var top = rect.top - pad
        var bottom = rect.bottom + pad

        // 高窄的竖排气泡：横排中文需要宽度，以中心加宽（上限页宽 46%）
        val maxBoxWidth = pageWidth * MAX_BOX_WIDTH_RATIO
        if (right - left < maxBoxWidth && rect.height() > rect.width()) {
            val centerX = (left + right) / 2f
            val targetWidth = min(maxBoxWidth, max(right - left, pageWidth * MIN_VERTICAL_BOX_RATIO))
            left = centerX - targetWidth / 2f
            right = centerX + targetWidth / 2f
        }
        // 夹回页面内（加宽后可能出界，整体平移回来，保宽度）
        if (left < 0f) {
            right -= left
            left = 0f
        }
        if (right > pageWidth) {
            left -= right - pageWidth
            right = pageWidth.toFloat()
        }
        left = max(0f, left)
        top = max(0f, top)
        bottom = min(pageHeight.toFloat(), bottom)

        val textWidth = (right - left - pad * 2).toInt().coerceAtLeast(32)
        val layout = fitLayout(block.translatedText, textWidth, bottom - top - pad * 2)
        // 字缩到下限还比框高：框上下对称长（夹在页面内），不截字
        val neededHeight = layout.height + pad * 2
        if (neededHeight > bottom - top) {
            val grow = (neededHeight - (bottom - top)) / 2f
            top = max(0f, top - grow)
            bottom = min(pageHeight.toFloat(), top + neededHeight)
            top = max(0f, bottom - neededHeight)
        }

        val box = RectF(left, top, right, bottom)
        val radius = max(14f, pageWidth / 70f)
        canvas.drawRoundRect(box, radius, radius, boxPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)
        canvas.save()
        // 水平居中（layout 宽度=textWidth，框内左右各 pad），垂直居中
        canvas.translate(left + pad, top + (bottom - top - layout.height) / 2f)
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
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.2f)
            .setIncludePad(false)
            .build()
    }

    // 字号是原图像素单位（页面图常见宽 1200–2000px）
    private const val MAX_TEXT_SIZE = 56f
    private const val MIN_TEXT_SIZE = 24f
    private const val TEXT_SIZE_STEP = 4f
    private const val MAX_BOX_WIDTH_RATIO = 0.46f
    private const val MIN_VERTICAL_BOX_RATIO = 0.34f
}

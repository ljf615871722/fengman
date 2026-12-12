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
 * - 竖排气泡（高窄）只在译文按可读字号放不下时才以中心加宽，
 *   上限页宽 34% 且不超过气泡宽 2.2 倍（2026-12-12 真机：旧版无条件
 *   加宽到 34–46% 页宽，框比气泡大一圈遮画面；收紧后本地估算
 *   框/气泡面积比约 4.6→1.3）；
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
        // 大框先画、小框后画：框重叠时小框译文不被大框盖住。
        val ordered = blocks.sortedByDescending {
            it.rect.width().toLong() * it.rect.height()
        }
        for (block in ordered) {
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
        val pad = max(8f, pageWidth / 140f)
        // 气泡整体包围盒外扩，原文全盖住
        var left = rect.left - pad
        var right = rect.right + pad
        var top = rect.top - pad
        var bottom = rect.bottom + pad

        // 高窄的竖排气泡：先按气泡本身宽度试排，字号被压到可读下限
        // 以下才逐步加宽（每步 8% 页宽），上限页宽 34% / 气泡宽 2.2 倍。
        if (rect.height() > rect.width()) {
            val maxBoxWidth = min(
                pageWidth * MAX_BOX_WIDTH_RATIO,
                rect.width() * MAX_WIDEN_RATIO + pad * 2,
            )
            val boxHeight = bottom - top - pad * 2
            while (right - left < maxBoxWidth) {
                val trialWidth = (right - left - pad * 2).toInt().coerceAtLeast(32)
                val trial = fitLayout(block.translatedText, trialWidth, boxHeight)
                if (trial.paint.textSize >= READABLE_TEXT_SIZE) break
                val grow = min(pageWidth * WIDEN_STEP_RATIO, maxBoxWidth - (right - left)) / 2f
                left -= grow
                right += grow
            }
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
    private const val MAX_BOX_WIDTH_RATIO = 0.34f
    private const val MAX_WIDEN_RATIO = 2.2f
    private const val WIDEN_STEP_RATIO = 0.08f

    /** 试排字号低于此值才加宽（原图像素单位）。 */
    private const val READABLE_TEXT_SIZE = 30f
}

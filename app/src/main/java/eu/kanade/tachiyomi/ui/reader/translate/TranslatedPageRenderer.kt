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
        // 先算全部框再避让重叠，最后大框先画、小框后画。
        val boxes = blocks
            .filter { it.translatedText.isNotBlank() }
            .map { layoutBox(source.width, source.height, it) }
            .toMutableList()
        resolveOverlaps(boxes, source.width, source.height)
        boxes.sortByDescending { it.box.width() * it.box.height() }
        for (placed in boxes) {
            drawPlaced(canvas, source.width, placed, boxPaint, borderPaint)
        }
        return result
    }

    private class PlacedBox(
        val box: RectF,
        val layout: android.text.StaticLayout,
        val pad: Float,
    )

    /**
     * 框重叠避让（p7，真机底部两框叠字）：相交超过小框面积 8%
     * 时把小框沿穿透较浅的轴推开（远离大框中心），夹回页面内；
     * 迭代 4 轮。推不开（贴边）则接受轻微重叠，小框后画保译文可见。
     */
    private fun resolveOverlaps(boxes: MutableList<PlacedBox>, pageWidth: Int, pageHeight: Int) {
        repeat(4) {
            var moved = false
            for (i in boxes.indices) {
                for (j in i + 1 until boxes.size) {
                    val a = boxes[i].box
                    val b = boxes[j].box
                    val overlapW = min(a.right, b.right) - max(a.left, b.left)
                    val overlapH = min(a.bottom, b.bottom) - max(a.top, b.top)
                    if (overlapW <= 0 || overlapH <= 0) continue
                    val small = if (a.width() * a.height() <= b.width() * b.height()) a else b
                    val big = if (small === a) b else a
                    if (overlapW * overlapH <= small.width() * small.height() * 0.08f) continue
                    if (overlapW <= overlapH) {
                        val dir = if (small.centerX() >= big.centerX()) 1f else -1f
                        small.offset(dir * (overlapW + 4f), 0f)
                    } else {
                        val dir = if (small.centerY() >= big.centerY()) 1f else -1f
                        small.offset(0f, dir * (overlapH + 4f))
                    }
                    clampToPage(small, pageWidth, pageHeight)
                    moved = true
                }
            }
            if (!moved) return
        }
    }

    private fun clampToPage(box: RectF, pageWidth: Int, pageHeight: Int) {
        if (box.left < 0f) box.offset(-box.left, 0f)
        if (box.right > pageWidth) box.offset(pageWidth - box.right, 0f)
        if (box.top < 0f) box.offset(0f, -box.top)
        if (box.bottom > pageHeight) box.offset(0f, pageHeight - box.bottom)
        box.left = max(0f, box.left)
        box.top = max(0f, box.top)
    }

    private fun drawPlaced(
        canvas: Canvas,
        pageWidth: Int,
        placed: PlacedBox,
        boxPaint: Paint,
        borderPaint: Paint,
    ) {
        val box = placed.box
        val radius = max(14f, pageWidth / 70f)
        canvas.drawRoundRect(box, radius, radius, boxPaint)
        canvas.drawRoundRect(box, radius, radius, borderPaint)
        canvas.save()
        canvas.translate(
            box.left + placed.pad,
            box.top + (box.height() - placed.layout.height) / 2f,
        )
        placed.layout.draw(canvas)
        canvas.restore()
    }

    private fun layoutBox(
        pageWidth: Int,
        pageHeight: Int,
        block: TranslatedBlock,
    ): PlacedBox {
        val rect = block.rect
        val pad = max(10f, pageWidth / 110f)
        // p7 外扩加大：OCR 框只包文字，气泡比文字宽一圈，旧 pad
        // 盖不满露原文（真机粉气泡）。按气泡朝向比例外扩：
        // 竖排横向多扩、横排纵向多扩，上限防遮画面。
        val vertical = rect.height() > rect.width()
        val expandX = if (vertical) {
            min(max(pad, rect.width() * 0.45f), pageWidth * 0.07f)
        } else {
            min(max(pad, rect.width() * 0.10f), pageWidth * 0.05f)
        }
        val expandY = if (vertical) {
            min(max(pad, rect.height() * 0.08f), pageHeight * 0.04f)
        } else {
            min(max(pad, rect.height() * 0.45f), pageHeight * 0.05f)
        }
        var left = rect.left - expandX
        var right = rect.right + expandX
        var top = rect.top - expandY
        var bottom = rect.bottom + expandY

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

        return PlacedBox(RectF(left, top, right, bottom), layout, pad)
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

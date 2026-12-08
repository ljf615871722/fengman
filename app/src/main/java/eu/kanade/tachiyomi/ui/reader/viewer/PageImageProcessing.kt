package eu.kanade.tachiyomi.ui.reader.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import eu.kanade.tachiyomi.ui.reader.model.InsertPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import okio.BufferedSource
import tachiyomi.core.common.util.system.ImageUtil

/**
 * A small downsampled preview of the page image, decoded from the already processed [source]
 * (split/rotated, so it matches the final image) without consuming it: [BufferedSource.peek]
 * leaves the data whole for the full-size decode that follows. Callers decode it on the same
 * background thread that processes the page, so it costs one ~10-30ms downsample and no extra
 * network, disk read or full-size decode. Returns null when the image cannot be decoded; the
 * caller then simply shows no preview. The bitmap is small (a typical page decodes to
 * 200-400px wide, a few hundred KB; at most ~360x1440, ~2MB, for a very tall strip) and lives
 * only inside the visible holder that shows it.
 */
fun decodePreview(source: BufferedSource, targetWidth: Int = 360, maxHeight: Int = 1440): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source.peek().inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return null
        // inSampleSize is a power of two; grow it until both sides fit the caps, so a very
        // tall strip cannot blow up the preview bitmap either.
        var sampleSize = 1
        while (width / sampleSize > targetWidth || height / sampleSize > maxHeight) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        source.peek().inputStream().use { BitmapFactory.decodeStream(it, null, options) }
    } catch (_: Exception) {
        null
    }
}

/**
 * The image of [page] as a pager shows it: a wide page rotated to fit or split in two, the half on the reading
 * side first, so [isLeftToRight] tells which. [onPageSplit] is told of the [InsertPage] for the second half.
 */
fun DualPageSettings.processPagedImage(
    page: ReaderPage,
    imageSource: BufferedSource,
    isLeftToRight: Boolean,
    // V4.4: 横幅宽图自动适配竖屏（页漫），先于双页处理；命中后直接返回，不再进入双页处理
    autoAdaptWidePagesToPortrait: Boolean = false,
    widePageFitMode: Int = 0,
    onPageSplit: (InsertPage) -> Unit,
): BufferedSource {
    if (autoAdaptWidePagesToPortrait && ImageUtil.isWideImage(imageSource)) {
        if (widePageFitMode == 0) {
            // 整页旋转 90° 填满竖屏
            return ImageUtil.rotateImage(imageSource, 90f)
        }
        // 拆成左右两半依次阅读：非 InsertPage 时先插入另一半页面
        if (page !is InsertPage) {
            onPageSplit(InsertPage(page))
        }
        return splitInHalf(imageSource, page, isLeftToRight)
    }

    if (dualPageRotateToFit) {
        return rotateDualPage(imageSource)
    }

    if (!dualPageSplit) {
        return imageSource
    }

    if (page is InsertPage) {
        return splitInHalf(imageSource, page, isLeftToRight)
    }

    val isDoublePage = ImageUtil.isWideImage(imageSource)
    if (!isDoublePage) {
        return imageSource
    }

    onPageSplit(InsertPage(page))

    return splitInHalf(imageSource, page, isLeftToRight)
}

/**
 * The image of a page as a strip shows it: a wide page rotated to fit, or split with its halves one above the other.
 */
fun DualPageSettings.processStripImage(imageSource: BufferedSource): BufferedSource {
    if (dualPageRotateToFit) {
        return rotateDualPage(imageSource)
    }

    if (dualPageSplit) {
        val isDoublePage = ImageUtil.isWideImage(imageSource)
        if (isDoublePage) {
            val upperSide = if (dualPageInvert) ImageUtil.Side.LEFT else ImageUtil.Side.RIGHT
            return ImageUtil.splitAndMerge(imageSource, upperSide)
        }
    }

    return imageSource
}

private fun DualPageSettings.rotateDualPage(imageSource: BufferedSource): BufferedSource {
    val isDoublePage = ImageUtil.isWideImage(imageSource)
    return if (isDoublePage) {
        val rotation = if (dualPageRotateToFitInvert) -90f else 90f
        ImageUtil.rotateImage(imageSource, rotation)
    } else {
        imageSource
    }
}

private fun DualPageSettings.splitInHalf(
    imageSource: BufferedSource,
    page: ReaderPage,
    isLeftToRight: Boolean,
): BufferedSource {
    var side = when {
        isLeftToRight && page is InsertPage -> ImageUtil.Side.RIGHT
        !isLeftToRight && page is InsertPage -> ImageUtil.Side.LEFT
        isLeftToRight && page !is InsertPage -> ImageUtil.Side.LEFT
        else -> ImageUtil.Side.RIGHT
    }

    if (dualPageInvert) {
        side = when (side) {
            ImageUtil.Side.RIGHT -> ImageUtil.Side.LEFT
            ImageUtil.Side.LEFT -> ImageUtil.Side.RIGHT
        }
    }

    return ImageUtil.splitInHalf(imageSource, side)
}

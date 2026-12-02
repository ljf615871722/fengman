package eu.kanade.presentation.theme.colorscheme

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min

/**
 * 从封面位图提取主色，作为 Material You 动态配色种子。
 * 纯本地实现：把图片降采样后按像素亮度/饱和度加权聚类，取最亮且饱和度适中的主色。
 * 无网络、无数据库依赖；失败时返回 null 由调用方回退到默认主题。
 */
object CoverColorExtractor {

    /** 从 Bitmap 提取封面种子色，失败返回 null。 */
    fun extract(bitmap: Bitmap?): Color? {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return null
        return try {
            val sample = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            // 用 Long 累加 RGB，避免极端同色封面下 Int 溢出
            val buckets = LongArray(BUCKET_COUNT)
            val counts = IntArray(BUCKET_COUNT)
            val pixelBuffer = IntArray(sample.width * sample.height)
            sample.getPixels(pixelBuffer, 0, sample.width, 0, 0, sample.width, sample.height)
            for (argb in pixelBuffer) {
                val a = argb ushr 24
                if (a < 128) continue
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                val saturation = saturation(r, g, b)
                if (saturation < MIN_SATURATION) continue
                val index = bucketIndex(r, g, b)
                buckets[index] += (argb and 0x00FFFFFF).toLong()
                counts[index]++
            }
            val best = counts.indices.maxByOrNull { index ->
                if (counts[index] == 0) -1f else counts[index] * (1f + saturationOf((buckets[index] / counts[index]).toInt()))
            } ?: return null
            if (counts[best] == 0) return null
            val average = (buckets[best] / counts[best]).toInt()
            val r = (average shr 16) and 0xFF
            val g = (average shr 8) and 0xFF
            val b = average and 0xFF
            Color((0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b)
        } catch (e: Throwable) {
            null
        }
    }

    /** 把提取色压到中等亮度，避免亮封面生成过浅主色导致文字看不清。 */
    fun toSeed(color: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(color.toArgb(), hsv)
        hsv[1] = max(0.35f, min(hsv[1], 0.72f))
        hsv[2] = 0.55f
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun bucketIndex(r: Int, g: Int, b: Int): Int =
        (r / 64).coerceIn(0, 3) * 16 + (g / 64).coerceIn(0, 3) * 4 + (b / 64).coerceIn(0, 3)

    private fun saturation(r: Int, g: Int, b: Int): Float {
        val max = max(max(r, g), b)
        val min = min(min(r, g), b)
        return if (max == 0) 0f else (max - min).toFloat() / max.toFloat()
    }

    private fun saturationOf(rgb: Int): Float =
        saturation((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)

    private const val BUCKET_COUNT = 64
    private const val MIN_SATURATION = 0.12f
}

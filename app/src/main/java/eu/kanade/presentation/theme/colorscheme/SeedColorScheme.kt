package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 封面主题色入口：用封面种子色生成完整 ColorScheme。
 * 包装 MonetCompatColorScheme.generateColorSchemeFromSeed，调用方（详情页/阅读器）只需传种子色与明暗模式。
 */
object SeedColorScheme {
    fun fromSeed(seed: Color, dark: Boolean): ColorScheme =
        MonetCompatColorScheme.generateColorSchemeFromSeed(seed = CoverColorExtractor.toSeed(seed), dark = dark)
}

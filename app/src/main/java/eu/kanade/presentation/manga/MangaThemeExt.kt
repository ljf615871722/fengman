package eu.kanade.presentation.manga

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import eu.kanade.presentation.theme.colorscheme.SeedColorScheme

/**
 * 详情页封面主题色入口：把封面种子色包装成 Material You ColorScheme。
 * 只负责 Compose 侧主题；阅读器 View 背景不在本文件处理（见 MangaScreen.kt 内的 TODO）。
 * [seed] 为 null 时回退到当前 MaterialTheme 色系，保证默认行为不变。
 */
@Composable
fun mangaCoverColorScheme(seed: Color?, dark: Boolean): ColorScheme =
    seed?.let { SeedColorScheme.fromSeed(seed = it, dark = dark) }
        ?: MaterialTheme.colorScheme

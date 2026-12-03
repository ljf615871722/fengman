package tachiyomi.presentation.core.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 枫漫 V4.7：强调色统一到品牌紫。
 *
 * 原来是琥珀黄（#FFC107 / #FFEB3B），是全 App 里唯一一个不在紫色体系里的强调色，
 * 视觉上跟紫底图标、紫色选中态打架。这里换成与主色同源的紫：
 * 浅色主题用深紫 #6D41C8（够深，能当文字/图标色），深色主题用浅紫 #C9B8F0。
 */
val ColorScheme.active: Color
    @Composable
    get() {
        return if (isSystemInDarkTheme()) Color(0xFFC9B8F0) else Color(0xFF6D41C8)
    }

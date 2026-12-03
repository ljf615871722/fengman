package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Colors for Default theme — 枫漫 V4.7「品牌紫」版
 *
 * 原默认主题是红色系（浅色 primary #C8231B / 深色 #F26B62），但底栏选中态又是浅紫，
 * 于是出现「红图标 + 紫选中 + 灰未选中」的混色。本版把默认主题整体换成紫色系，
 * 与 App 图标（深紫底 + 金色 H）的品牌色对齐：
 *
 * Key colors（浅色）
 * Primary   #6D41C8  深紫，白字对比 6.4:1，在米色 #F4F1EA 上看得清
 * Secondary #6A3FB8  未读徽章
 * Tertiary  #B79BFF  已下载徽章（浅紫底 + 深紫字）
 * Neutral   #59544B  保持原米灰
 * Background #F4F1EA 米色，按要求保持不变
 *
 * Key colors（深色）
 * Primary   #C9B8F0  老板指定的浅紫，深色底上对比 ≈ 8:1
 * Secondary #D7C7FF  未读徽章
 * Tertiary  #CDBBFF  已下载徽章
 * Background #171512 保持不变
 */
internal object TachiyomiColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFC9B8F0),
        onPrimary = Color(0xFF2A1160),
        primaryContainer = Color(0xFF4A3585),
        onPrimaryContainer = Color(0xFFEBE0FF),
        inversePrimary = Color(0xFF6D41C8),
        secondary = Color(0xFFD7C7FF), // Unread badge
        onSecondary = Color(0xFF34128A), // Unread badge text
        secondaryContainer = Color(0xFF4A2E9E), // Navigation bar selector pill & pro
        onSecondaryContainer = Color(0xFFE9DDFF), // Navigation bar selector icon
        tertiary = Color(0xFFCDBBFF), // Downloaded badge
        onTertiary = Color(0xFF331080), // Downloaded badge text
        tertiaryContainer = Color(0xFF4A2E9E),
        onTertiaryContainer = Color(0xFFEDE4FF),
        background = Color(0xFF171512),
        onBackground = Color(0xFFEDE9E1),
        surface = Color(0xFF171512),
        onSurface = Color(0xFFEDE9E1),
        surfaceVariant = Color(0xFF2E2A25), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFFBFB9AC),
        surfaceTint = Color(0xFFC9B8F0),
        inverseSurface = Color(0xFFE3E2E6),
        inverseOnSurface = Color(0xFF1B1B1F),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFFBFB9AC),
        outlineVariant = Color(0xFF6B655B),
        surfaceContainerLowest = Color(0xFF201D19),
        surfaceContainerLow = Color(0xFF24211D),
        surfaceContainer = Color(0xFF2E2A25), // Navigation bar background
        surfaceContainerHigh = Color(0xFF24211D),
        surfaceContainerHighest = Color(0xFF2E2A25),
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFF6D41C8),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFE9DEFF),
        onPrimaryContainer = Color(0xFF2A1160),
        inversePrimary = Color(0xFFC9B8F0),
        secondary = Color(0xFF6A3FB8), // Unread badge
        onSecondary = Color(0xFFFFFFFF), // Unread badge text
        secondaryContainer = Color(0xFFE4D8FF), // Navigation bar selector pill & progress indicator (remaining)
        onSecondaryContainer = Color(0xFF3B1D86), // Navigation bar selector icon
        tertiary = Color(0xFFB79BFF), // Downloaded badge
        onTertiary = Color(0xFF2A1160), // Downloaded badge text
        tertiaryContainer = Color(0xFF6D41C8),
        onTertiaryContainer = Color(0xFFFFFFFF),
        background = Color(0xFFF4F1EA),
        onBackground = Color(0xFF111111),
        surface = Color(0xFFF4F1EA),
        onSurface = Color(0xFF111111),
        surfaceVariant = Color(0xFFE8E3D8), // Navigation bar background (ThemePrefWidget)
        onSurfaceVariant = Color(0xFF59544B),
        surfaceTint = Color(0xFF6D41C8),
        inverseSurface = Color(0xFF303034),
        inverseOnSurface = Color(0xFFF2F0F4),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF59544B),
        outlineVariant = Color(0xFFCFCAC0),
        surfaceContainerLowest = Color(0xFFFAF7F0),
        surfaceContainerLow = Color(0xFFF8F5EE),
        surfaceContainer = Color(0xFFF0ECE2), // Navigation bar background
        surfaceContainerHigh = Color(0xFFE8E3D8),
        surfaceContainerHighest = Color(0xFFE0DBCF),
    )
}

package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Fork V4: modern design tokens, ported in spirit from BiliPai.
 *
 * Mihon shipped with the stock Material 3 defaults (8–12dp corners, small
 * titles), which reads as dated. We inject a larger-radius shape scale and a
 * slightly larger / heavier type scale at the single theme entry point so every
 * screen picks it up without touching individual components.
 */
// 枫漫 V4.2「墨卷」：杂志编辑风，全方角、无阴影。
// 封面/卡片一律直角，只保留徽标角标必要的几何；圆角归零后真机不再出现方块阴影感。
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

internal val AppTypography = Typography().run {
    copy(
        // Screen titles: bigger + heavier, matching the reference app's presence.
        // 墨卷刊头用宋体族，字面收得更紧；正文仍用系统黑体。
        headlineSmall = headlineSmall.copy(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif),
        titleLarge = titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif),
        titleMedium = titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
        // Preference rows: clearer hierarchy between title and subtitle.
        bodyLarge = bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp),
        bodySmall = bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
    )
}

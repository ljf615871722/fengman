package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 枫漫 V4.7：全 App 统一的形状 + 字阶（单点注入，所有页面自动生效）。
 *
 * 形状（V4.6.18 圆润弧度，取代 V4.2「墨卷」方角）：extraSmall 8dp / small 12dp /
 * medium 16dp / large 24dp / extraLarge 32dp。只有底栏胶囊在 HomeScreen 里
 * 用 RoundedCornerShape 显式覆盖。
 */
internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * 字阶规范（全 App 只用下面这几级，不再出现宋体/黑体混排）：
 *
 * - headlineSmall 28/34 Bold      页面大标题（书架「书架 2065」、更多页刊头）
 * - titleLarge    22/28 SemiBold  顶栏 / 页面标题
 * - titleMedium   16/22 SemiBold  条目主标题、设置项标题、分类名
 * - titleSmall    14/20 Medium    次级条目标题
 * - bodyLarge     16/22 Normal    长正文
 * - bodyMedium    14/20 Normal    正文 / 描述（默认正文级）
 * - bodySmall     12/16 Normal    辅助说明、时间戳、副标题
 * - labelLarge    14/18 Medium    按钮文字
 * - labelMedium   12/16 Medium    标签 / 底栏 tab 文字（选中时加 Bold）
 * - labelSmall    11/14 Medium    徽章数字、极小标注
 *
 * V4.7 关键改动：去掉 headlineSmall / titleLarge 上的 FontFamily.Serif。
 * 宋体刊头 + 黑体正文是「风格不统一」的元凶之一；现在全 App 统一系统无衬线，
 * 只靠字号和字重建立层级。不引入任何新字体文件。
 */
internal val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        ),
        titleLarge = titleLarge.copy(
            fontSize = 22.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleMedium = titleMedium.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        titleSmall = titleSmall.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Medium,
        ),
        bodyLarge = bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodyMedium = bodyMedium.copy(
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
        ),
        bodySmall = bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal,
        ),
        labelLarge = labelLarge.copy(
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelMedium = labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
        labelSmall = labelSmall.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

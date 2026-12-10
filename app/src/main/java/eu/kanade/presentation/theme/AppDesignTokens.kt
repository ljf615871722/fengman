package eu.kanade.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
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

/**
 * 枫漫 UI 设计语言定稿（2026-12-10，Boss 定死）——本文件即提案里的 DesignTokens.kt。
 * 全 App 只有一个 token 文件：新数字只许往这里加，不许散落在各处凭感觉写。
 *
 * 框架（定死）：Material 3 Expressive 唯一框架（TachiyomiTheme 已用
 * MaterialExpressiveTheme）；个性只从 ColorOS/HyperOS 借一个（分组卡片 +
 * 大标题 + 一个弹簧），不搬 Miuix/COUI/Iris/Mochi/Glasmio；玻璃只用
 * Haze haze-glass（P0，零新依赖——Kyant backdrop 暂不引入），只在顶栏和
 * 弹层/对话框，书架卡片是实色 surfaceContainerLow（见 GlassBlur.kt 的
 * glassCardStrong 试验结论：卡片底下是平色，折射看不见，还贵）。
 *
 * 字阶不另列：直接用上面 AppTypography 的 M3 字阶——书架屏最多 3 种：
 * 标题 titleSmall 14sp/500（最多 2 行）、作者 bodySmall 12sp、元信息
 * labelSmall 11sp（下限）；分组标题 titleMedium 16sp/500；屏幕标题
 * headlineSmall 28sp（书架根页可用 32–34sp 大标题，滚动收起成 titleLarge 22sp）。
 */
internal object DesignTokens {

    /** 间距：只许这 6 个值。别处不许出现 6dp、10dp 之类。 */
    object Spacing {
        val s4 = 4.dp
        val s8 = 8.dp
        val s12 = 12.dp
        val s16 = 16.dp
        val s24 = 24.dp
        val s32 = 32.dp

        /** 屏幕边距。 */
        val screenMargin = 16.dp

        /** 网格 gutter（横向列距 = 纵向行距）。 */
        val gridGutter = 12.dp

        /** 分组间距（动态视图：组头上边距 16dp + 上组行距 8dp = 24dp）。 */
        val sectionGap = 24.dp

        /** 卡片内边距。 */
        val cardPadding = 16.dp

        /** 封面 → 书名。 */
        val coverToTitle = 4.dp

        /** 书名 → 作者/元信息。 */
        val titleToMeta = 2.dp

        /** 网格行上下各留 8dp，行距 16dp。 */
        val gridRowVertical = 8.dp
    }

    /** 书架网格。 */
    object Grid {
        /** 手机竖屏列数（默认）。≥600dp 4 列，≥840dp 5–6 列（自适应）。 */
        const val columnsPhone = 3

        /**
         * 自适应列宽下限：360dp 手机上 3 列。
         * (360 − 2×16 边距 − 2×12 gutter) / 3 ≈ 101dp，取 100dp。
         * 平板上列数自适应变多，封面宽保持 ~100dp；想固定列数去设置里改。
         */
        val coverMinWidth = 100.dp

        /** 封面固定比例 2:3，不拉伸，不混比例。 */
        const val coverAspectRatio = 2f / 3f

        /** 封面圆角。 */
        val coverRadius = 12.dp

        /** 卡片圆角（16–20dp 档取 16dp）。 */
        val cardRadius = 16.dp

        /** 对话框 / 底弹圆角。 */
        val dialogRadius = 28.dp
    }

    /** 颜色：单主色紫 + 米色底。色板本身在 TachiyomiColorScheme（默认主题），
     * 这里只锁定品牌色值和用量预算，改色板去那边改，别在这里另起一套。 */
    object Color {
        /** 浅色主色。 */
        val brandPurpleLight = Color(0xFF6D41C8)

        /** 深色主色。 */
        val brandPurpleDark = Color(0xFFC9B8F0)

        /** 浅色 surface（米色）。 */
        val creamSurface = Color(0xFFF4F1EA)

        /** 深色 surface（tone 6，不是纯黑；纯黑只做名叫“OLED 黑”的可选项）。 */
        val darkSurface = Color(0xFF171512)

        /** 紫色全屏占比上限 5%（主按钮、激活态导航、未读角标）。 */
        const val accentMaxFraction = 0.05f
    }

    /** 动效：默认 standard() 弹簧；expressive() 只给一个 hero 转场（封面 → 详情）。 */
    object Motion {
        /** 小元素按压缩放（Iris 实测）。 */
        const val pressScaleSmall = 0.85f

        /** 大元素按压缩放（Iris 实测；书架卡片已是 0.97）。 */
        const val pressScaleLarge = 0.97f

        /** 页面 push 时长，临界阻尼，无回弹。 */
        const val pagePushMs = 280

        /** 小动效。 */
        const val durationSmallMs = 200

        /** 标准动效。 */
        const val durationStandardMs = 300

        /** 强调动效。 */
        const val durationEmphasizedMs = 500
    }

    /**
     * 玻璃规则（定死）：
     * - 只用在顶栏（滚动时）和底弹/对话框，有真模糊 + 边缘光才算数；
     *   平填充半透明不算玻璃，直接删。
     * - 书架卡片不做玻璃：实色 surfaceContainerLow + 封面。
     * - 封面取色只在详情页，只给主按钮 + 进度条（TonalSpot/Neutral，
     *   tone 40 浅 / 80 深）；书架网格不取色，保持中性。
     * - 密度默认 Comfortable（3 列 + 12dp 间距），Compact 是设置里的可选项。
     */
    object Glass {
        /** 顶栏 haze-glass 模糊半径（glassTopBarLiquid）。 */
        val topBarBlurRadius = 12.dp

        /** 顶栏 tint 透明度。 */
        const val topBarTintAlpha = 0.45f

        /** 未读角标最大尺寸。 */
        val unreadBadgeMaxSize = 16.dp

        /** 进度条高度（封面下方，主色 40% 透明）。 */
        val progressBarHeight = 2.dp
    }
}

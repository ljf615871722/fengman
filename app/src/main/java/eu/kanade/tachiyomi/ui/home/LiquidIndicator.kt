package eu.kanade.tachiyomi.ui.home

// V4.6.14：液态指示器——单个共享底衬，在 tab 之间弹簧滑动，落点带果冻回弹。
// 按行为重写自 BiliPai（GPLv3，这些文件没有 Apache-2.0 header，不能直接抄）：
//   几何 MatchedLiquidIndicatorGeometry.kt：壳 64dp / 指示器 56dp / 按压 78dp（比 1.393）
//   弹簧 LiquidIndicatorMotion.kt：定位 spring(1, 1000)、速度 spring(0.5, 300)、
//     scaleX spring(0.6, 250)、scaleY spring(0.7, 250)
//   回弹 LiquidIndicatorWobble.kt：松手回落 spring(damping 0.65, stiffness 300)，
//     初速 -(1.8 + 0.5*(1 - 2/(exp(2*speed/3)+1)))，拉伸限幅 ±0.18，
//     scaleX = base*(1+stretch)、scaleY = base*(1-1.4*stretch)
// 简化（枫漫只有点按切 tab，没有 pager、没有拖动）：
//   - 只保留点按场景：选中变化 → 位置弹簧滑动 → 落点触发回弹（BiliPai 是在
//     剩余行程 2.5% 时触发，这里简化成位置到位后触发，视觉差只有几毫秒）。
//   - 速度形变用 Animatable 的实时速率（绝对值，方向无关的拉长），不照抄
//     BiliPai 的有符号公式，也不用它那个速度平滑弹簧；拉伸仍限幅 ±0.2。
//     速度/拉伸都在 graphicsLayer 阶段读和算，不触发重组——positionAnim.value
//     变化会让图层每帧失效重算，velocity 也就每帧重读（不管它本身是不是 State）。
//   - 新选中时先把上一次没跑完的回弹 snapTo(0f) 清零，避免它冻在半路、
//     下一程全程带着变形滑，也避免 distance≈0 提前返回时拉伸永久卡在非零值。
//   - 不做按压鼓起（56→78dp）：tab 行没有按压输入；不做贴边位移补偿
//     （指示器 0.92 槽宽 × 最大拉伸 1.18 仍在胶囊内，见 NOTES）。
//   - 系统减少动效（animator duration scale = 0）时直接定位、拉伸恒为 0。
//   - 指示器本身不带透镜（V4.6.13 的底衬就是平的 primaryContainer），
//     液态感靠滑动 + 回弹 + 底栏已有的透镜。
// 颜色沿用 V4.6.13：底衬 primaryContainer @ 0.55，边框 onPrimaryContainer @ 0.35。
// 快速连切：LaunchedEffect 按 selectedIndex 重启，旧动画（位置 + 回弹）取消，
// 新动画从当前位置接管，不叠加。

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp

/** 指示器高度：BiliPai 几何，壳 64dp → 指示器 56dp。 */
private val LiquidIndicatorHeight = 56.dp

/** 指示器宽度占一个 tab 槽位的比例（Bilibili 的选中底衬约占槽位 0.92）。 */
private const val LiquidIndicatorWidthRatio = 0.92f

/** 回弹拉伸限幅（BiliPai Wobble：±0.18）。 */
private const val LiquidWobbleStretchLimit = 0.18f

/**
 * 共享液态指示器：一个底衬，画在玻璃上面、tab 图标下面。
 *
 * @param selectedIndex 当前选中 tab 的索引。
 * @param itemCount tab 总数。
 * @param barWidthPx 胶囊宽度（px，父级 onSizeChanged 量到；0 表示还没量到，不画）。
 * @param rowHorizontalPaddingPx tab 行两侧内边距（px，和 GlassBottomBar 的 Row 共用 6dp）。
 */
@Composable
fun LiquidIndicator(
    selectedIndex: Int,
    itemCount: Int,
    barWidthPx: Float,
    rowHorizontalPaddingPx: Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    // 系统减少动效：animator duration scale = 0 时直接定位，不做弹簧/回弹。
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
    val pillColor = MaterialTheme.colorScheme.primaryContainer
    val pillBorderColor = MaterialTheme.colorScheme.onPrimaryContainer

    // 位置：tab 索引（可分数），弹簧驱动。
    val positionAnim = remember { Animatable(selectedIndex.toFloat()) }
    // 回弹拉伸：-0.18..0.18。
    val stretchAnim = remember { Animatable(0f) }

    // 选中变化 → 滑动 + 落点回弹。快速连切时 LaunchedEffect 重启，旧动画取消，不叠加。
    LaunchedEffect(selectedIndex, reduceMotion) {
        val target = selectedIndex.toFloat()
        val start = positionAnim.value
        val distance = abs(target - start)
        if (reduceMotion) {
            positionAnim.snapTo(target)
            stretchAnim.snapTo(0f)
            return@LaunchedEffect
        }
        // 新选中：先把上一次没跑完的回弹清零，避免它冻在半路、下一程全程带着变形滑，
        // 也避免 distance≈0 时提前返回、拉伸永久卡在非零值。
        stretchAnim.snapTo(0f)
        if (distance < 0.001f) return@LaunchedEffect
        // 位置弹簧：BiliPai positionSpec，临界阻尼（不过冲）+ 高刚度（快）。
        positionAnim.animateTo(
            target,
            spring(dampingRatio = 1f, stiffness = 1000f, visibilityThreshold = 0.001f),
        )
        // 落点回弹：BiliPai Wobble 的松手回落弹簧，初速按移动距离估算。
        val speed = (distance * 10f).coerceAtMost(30f)
        val initialVelocity = -(1.8f + 0.5f * (1f - 2f / (exp(2f * speed / 3f) + 1f)))
        stretchAnim.animateTo(
            targetValue = 0f,
            animationSpec = spring(dampingRatio = 0.65f, stiffness = 300f, visibilityThreshold = 0.001f),
            initialVelocity = initialVelocity,
        )
    }

    // 槽位宽：barWidthPx 没量到（首帧）时为 0，不画指示器；量到后画。
    val slotWidthPx = if (barWidthPx > 0f && itemCount > 0) {
        (barWidthPx - rowHorizontalPaddingPx * 2f) / itemCount
    } else {
        0f
    }
    val indicatorWidthPx = slotWidthPx * LiquidIndicatorWidthRatio

    val indicatorShape = RoundedCornerShape(LiquidIndicatorHeight / 2)
    // 胶囊宽没量到（首帧）时不画；量到后画。if 包裹，不用提前 return，
    // 保证每次组合调用的 composable 顺序一致。
    if (slotWidthPx > 0f) {
        Box(
            modifier = modifier
                .size(
                    width = with(density) { indicatorWidthPx.toDp() },
                    height = LiquidIndicatorHeight,
                )
                .graphicsLayer {
                    // 中心对准选中 tab 的槽位中心。
                    val centerX = rowHorizontalPaddingPx + (positionAnim.value + 0.5f) * slotWidthPx
                    translationX = centerX - indicatorWidthPx / 2f
                    // 速度形变 + 回弹拉伸都在图层阶段读、图层阶段算，不触发重组：
                    // positionAnim.value 变化会让图层每帧失效重算，velocity 也就
                    // 每帧重读（不管它本身是不是 State）；stretchAnim.value 在
                    // 图层里读，摇摆时只失效图层、不重组整个 composable。
                    // 速度形变（方向无关的拉长）：滑动越快，指示器沿运动方向拉得越长。
                    val speed = abs(positionAnim.velocity)
                    val velStretch = (speed / 10f * 0.75f).coerceIn(0f, 0.2f)
                    val velScaleX = 1f / (1f - velStretch)
                    val velScaleY = 1f - (speed / 10f * 0.25f).coerceIn(0f, 0.2f)
                    // 回弹拉伸（BiliPai Wobble）：X 拉长时 Y 压扁，限幅 ±0.18。
                    val stretch = stretchAnim.value.coerceIn(-LiquidWobbleStretchLimit, LiquidWobbleStretchLimit)
                    this.scaleX = velScaleX * (1f + stretch)
                    this.scaleY = velScaleY * (1f - stretch * 1.4f)
                }
                .background(pillColor.copy(alpha = 0.55f), indicatorShape)
                .border(1.dp, pillBorderColor.copy(alpha = 0.35f), indicatorShape),
        ) {
            // 底衬本身就是背景 + 边框，没有子内容。
        }
    }
}

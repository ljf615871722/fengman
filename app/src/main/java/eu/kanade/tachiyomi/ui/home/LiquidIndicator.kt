package eu.kanade.tachiyomi.ui.home

// V4.6.14：液态指示器——单个共享底衬，在 tab 之间弹簧滑动，落点带果冻回弹。
// 按行为重写自 BiliPai（GPLv3，这些文件没有 Apache-2.0 header，不能直接抄）：
//   几何 MatchedLiquidIndicatorGeometry.kt：壳 64dp / 指示器 56dp / 按压 78dp（比 1.393）
//   弹簧 LiquidIndicatorMotion.kt：定位 spring(1, 1000)、速度 spring(0.5, 300)、
//     scaleX spring(0.6, 250)、scaleY spring(0.7, 250)
//   回弹 LiquidIndicatorWobble.kt：松手回落 spring(damping 0.65, stiffness 300)，
//     初速 -(1.8 + 0.5*(1 - 2/(exp(2*speed/3)+1)))，拉伸限幅 ±0.18，
//     scaleX = base*(1+stretch)、scaleY = base*(1-1.4*stretch)
// 简化（枫漫只有点按 + 横拖切 tab，没有 pager）：
//   - 只保留点按场景：选中变化 → 位置弹簧滑动 → 落点触发回弹（BiliPai 是在
//     剩余行程 2.5% 时触发，这里简化成位置到位后触发，视觉差只有几毫秒）。
//   - V4.6.15：横拖切 tab——父级把手指位置（可分数）经 dragPosition 传进来；
//     拖动时指示器直接 snapTo 跟手指，松手后 effect 把它弹簧弹到选中 tab
//     （拖回原地也一样弹回正位）。落点回弹仍按移动距离算，和点按同一套。
//   - V4.6.15 补：拖动中的速度形变——拖动时 positionAnim 被 snapTo、速率 ≈ 0，
//     所以父级用 VelocityTracker 采手指速度（slots/sec），经 dragVelocity
//     传进来；图层里拖动时读它、点按/松手时读 positionAnim.velocity，
//     两者都除以 range（itemCount - 1 = 3）归一化，和 BiliPai 的
//     normalizeFloatingDockDragVelocity 同标尺（见 BILIPAI-DRAG-COMPARISON.md
//     §4）。V4.6.15 之前没除，同样手指速度下拉伸比 Bilibili 狠 3 倍，
//     这次一并改成 BiliPai 的标尺——点按滑动的拉伸会比之前柔和一点。
//   - V4.6.15 补：按压鼓起——pressed（点按按压 或 拖动中）为 true 时底衬
//     胀到 1.393×（56dp → 78dp，BiliPai 几何），松手缩回；X / Y 各一个
//     Animatable，BiliPai 的两个 scale 弹簧（0.6/250、0.7/250）。
//     鼓起和速度形变、回弹拉伸三层相乘，不互相抵消。鼓起要漫出胶囊
//     （78dp > 64dp 壳），HomeScreen.kt 的胶囊 clip 已拿掉（见那边的注释）。
//   - 速度形变用实时速率（绝对值，方向无关的拉长），不照抄
//     BiliPai 的有符号公式，也不用它那个速度平滑弹簧；拉伸仍限幅 ±0.2。
//     速度/拉伸都在 graphicsLayer 阶段读和算，不触发重组——positionAnim.value
//     变化会让图层每帧失效重算，velocity 也就每帧重读（不管它本身是不是 State）。
//   - 新选中时先把上一次没跑完的回弹 snapTo(0f) 清零，避免它冻在半路、
//     下一程全程带着变形滑，也避免 distance≈0 提前返回时拉伸永久卡在非零值。
//     松手时 dragVelocity 也清 0（父级 endDrag），拖动拉伸不残留。
//   - 不做贴边位移补偿（指示器 0.92 槽宽 × 最大拉伸 1.18 仍在胶囊内，见 NOTES）。
//   - 系统减少动效（animator duration scale = 0）时直接定位、拉伸恒为 0。
//   - 指示器本身不带透镜（V4.6.13 的底衬就是平的 primaryContainer），
//     液态感靠滑动 + 回弹 + 底栏已有的透镜。
// 颜色沿用 V4.6.13：底衬 primaryContainer @ 0.55。
// V4.6.15：1dp 描边整条去掉——深紫描边（onPrimaryContainer @ 0.35）让底衬
// 读起来像个有框的紫盒子（Boss 视频里的“紫框”）；Bilibili 的选中底衬没有
// 描边，只是一块柔和的底衬。宽度 0.92 槽位不动，视频里静止时是正常药丸形，
// 框感来自描边，不是宽度。
// 快速连切：LaunchedEffect 按 selectedIndex 重启，旧动画（位置 + 回弹）取消，
// 新动画从当前位置接管，不叠加。

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import kotlinx.coroutines.launch

/** 指示器高度：BiliPai 几何，壳 64dp → 指示器 56dp。 */
private val LiquidIndicatorHeight = 56.dp

/** 指示器宽度占一个 tab 槽位的比例（Bilibili 的选中底衬约占槽位 0.92）。 */
private const val LiquidIndicatorWidthRatio = 0.92f

/** 回弹拉伸限幅（BiliPai Wobble：±0.18）。 */
private const val LiquidWobbleStretchLimit = 0.18f

/** 按压鼓起倍率：BiliPai 几何，按压 78dp / 静止 56dp = 1.393。 */
private const val LiquidPressedScale = 78f / 56f

/**
 * 共享液态指示器：一个底衬，画在玻璃上面、tab 图标下面。
 *
 * @param selectedIndex 当前选中 tab 的索引。
 * @param itemCount tab 总数。
 * @param barWidthPx 胶囊宽度（px，父级 onSizeChanged 量到；0 表示还没量到，不画）。
 * @param rowHorizontalPaddingPx tab 行两侧内边距（px，和 GlassBottomBar 的 Row 共用 6dp）。
 * @param dragPosition V4.6.15：拖动时手指所在的 tab 位置（可分数），null = 没在拖；
 *   非 null 时指示器直接跟手指（snapTo），松手后 effect 把它弹到选中 tab。
 * @param dragVelocity V4.6.15 补：拖动时手指速度（slots/sec，有符号；0 = 没在拖
 *   或手指静止），父级用 VelocityTracker 采样；拖动中的速度拉伸用它算——
 *   拖动时 positionAnim 被 snapTo、速率 ≈ 0，不能用它。图层里除以 range
 *   （itemCount - 1）归一化。
 * @param pressed V4.6.15 补：手指是否正按在底栏上（点按按压 或 拖动中），
 *   true 时底衬鼓起 1.393×；松手后缩回。
 */
@Composable
fun LiquidIndicator(
    selectedIndex: Int,
    itemCount: Int,
    barWidthPx: Float,
    rowHorizontalPaddingPx: Float,
    dragPosition: Float? = null,
    dragVelocity: Float = 0f,
    pressed: Boolean = false,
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

    // 位置：tab 索引（可分数），弹簧驱动。
    val positionAnim = remember { Animatable(selectedIndex.toFloat()) }
    // 回弹拉伸：-0.18..0.18。
    val stretchAnim = remember { Animatable(0f) }
    // V4.6.15 补：按压鼓起——X / Y 各一个 Animatable，BiliPai 的两个 scale 弹簧
    //（scaleX spring(0.6, 250)、scaleY spring(0.7, 250)）；读值在图层阶段，
    // 只失效图层、不触发重组。
    val bloomXAnim = remember { Animatable(1f) }
    val bloomYAnim = remember { Animatable(1f) }

    // V4.6.15：一个 effect 同时管点按和拖动，避免两个 effect 抢同一个 Animatable。
    // 选中变化 → 滑动 + 落点回弹；拖动时跟手指（snapTo，无弹簧）。
    // 快速连切时 LaunchedEffect 重启，旧动画取消，不叠加。
    LaunchedEffect(selectedIndex, dragPosition, reduceMotion) {
        val drag = dragPosition
        if (drag != null) {
            // 拖动中：指示器直接跟手指；回弹清零，避免松手后带着变形滑。
            positionAnim.snapTo(drag)
            stretchAnim.snapTo(0f)
            return@LaunchedEffect
        }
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

    // V4.6.15 补：鼓起跟 pressed 走（点按按压 或 拖动中），和位置 effect 独立、
    // 各管各的 Animatable，不抢。松手就立刻开始缩（和位置弹簧并行），不等
    // 落稳——位置弹簧快（1000 刚度，约 200-300ms 落稳），鼓起弹簧 0.6/250
    // 约 400-500ms 收完，两者基本同时到位；BiliPai 玻璃模式也是松手就缩
    // （只等一帧 + 位置进 2.5% 就缩，不等鼓起胀满）。点按很快抬手时鼓起只
    // 胀到一部分就缩回，和 Bilibili 玻璃模式同一行为。
    // reduceMotion 时直接 snap 到 1f，不鼓起。
    LaunchedEffect(pressed, reduceMotion) {
        if (reduceMotion) {
            bloomXAnim.snapTo(1f)
            bloomYAnim.snapTo(1f)
            return@LaunchedEffect
        }
        val target = if (pressed) LiquidPressedScale else 1f
        launch {
            bloomXAnim.animateTo(
                target,
                spring(dampingRatio = 0.6f, stiffness = 250f, visibilityThreshold = 0.001f),
            )
        }
        launch {
            bloomYAnim.animateTo(
                target,
                spring(dampingRatio = 0.7f, stiffness = 250f, visibilityThreshold = 0.001f),
            )
        }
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
                    // 速度来源：拖动中用手指速度（dragVelocity，父级 VelocityTracker
                    // 采样，slots/sec），因为拖动时 positionAnim 被 snapTo、速率 ≈ 0；
                    // 点按/松手滑动用 positionAnim.velocity。两者都除以 range
                    //（itemCount - 1 = 3），和 BiliPai 的归一化同标尺（BiliPai
                    // normalizeFloatingDockDragVelocity：slots/sec ÷ range）。
                    // 速度只在图层阶段读，不触发重组（和 positionAnim.velocity 一样）。
                    val range = (itemCount - 1).coerceAtLeast(1).toFloat()
                    val rawVelocity = if (dragPosition != null) dragVelocity else positionAnim.velocity
                    val speed = abs(rawVelocity) / range
                    val velStretch = (speed / 10f * 0.75f).coerceIn(0f, 0.2f)
                    val velScaleX = 1f / (1f - velStretch)
                    val velScaleY = 1f - (speed / 10f * 0.25f).coerceIn(0f, 0.2f)
                    // 回弹拉伸（BiliPai Wobble）：X 拉长时 Y 压扁，限幅 ±0.18。
                    val stretch = stretchAnim.value.coerceIn(-LiquidWobbleStretchLimit, LiquidWobbleStretchLimit)
                    // 按压鼓起（BiliPai base）：X / Y 都乘鼓起倍率，再叠速度形变
                    // 和回弹拉伸——三层相乘，不互相抵消；松手时鼓起归零（父级
                    // endDrag 把 dragVelocity 清 0，dragPosition 变 null 后
                    // 这里也不再读它）。
                    this.scaleX = bloomXAnim.value * velScaleX * (1f + stretch)
                    this.scaleY = bloomYAnim.value * velScaleY * (1f - stretch * 1.4f)
                }
                .background(pillColor.copy(alpha = 0.55f), indicatorShape),
        ) {
            // 底衬本身就是背景，没有子内容。
        }
    }
}

package eu.kanade.tachiyomi.ui.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.rememberHazeState

/**
 * Fork (personal use, V3/V3.4): real backdrop blur + liquid glass for the bottom bar.
 *
 * V3: [glassBlur] — Haze 2 backdrop blur (Apache-2.0, Maven Central).
 * V3.4: [glassLiquid] — Haze's official `haze-glass` material, which adds the
 * edge refraction / rim highlight / chromatic aberration seen in BiliPai's
 * screenshot. Optics parameters mirror BiliPai's BALANCED tuning
 * (blur 4dp, refraction 24dp, surfaceAlpha 0.40, whiteOverlay 0.04, vibrancy).
 * BiliPai itself is GPLv3 so no of its code was copied — this uses only the
 * Apache-2.0 Haze library APIs, same version already in the fork.
 *
 * V4.7: [glassBlur] 新增 [surfaceAlpha] 参数。原来内部把底色写死成 0.55，
 * 底栏没法把胶囊压成“深色玻璃”就只能再叠一层 0.55 深色罩，结果模糊被糊死、
 * 浅色页上看起来像一块灰色塑料板（V4.6.8 的病症）。现在底色不透明度由调用方
 * 决定：底栏传 0.80 得到深色玻璃，其余玻璃面沿用默认 0.55，行为不变。
 *
 * Real blur/refraction only works on Android 12+ (API 31). Below that the
 * modifiers fall back to the V2 translucent pill so older phones keep working.
 */
@Composable
fun rememberGlassHazeState(): HazeState = rememberHazeState()

/**
 * Fork V4.7: CompositionLocal carrying the home HazeState down to top bars,
 * so AppBar can blur content scrolling underneath it without every caller
 * threading a HazeState through. Default null = opaque bar (V4.1 behavior).
 * Same pattern as BiliPai v0.11.6's AdaptiveChrome.kt (LocalAdaptiveScaffoldHaze).
 */
val LocalGlassHazeState: ProvidableCompositionLocal<HazeState?> =
    compositionLocalOf { null }

/**
 * V3 frosted-glass blur (kept as fallback and for non-liquid surfaces).
 *
 * @param surfaceAlpha 底色不透明度。越高越“实”、越深；越低越透、模糊越明显。
 *   默认 0.55 与原 V3 行为完全一致（顶部栏 / 玻璃卡片都用这个默认值）。
 */
fun Modifier.glassBlur(
    hazeState: HazeState,
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color,
    blurRadius: Dp = 25.dp,
    surfaceAlpha: Float = 0.55f,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), shape)
    }
    return this
        .clip(shape)
        .hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = HazeBlurStyle {
                blurRadius(blurRadius)
                backgroundColor(tint.copy(alpha = surfaceAlpha))
                // 着色 effect 压低到 0.14：只给模糊内容一点紫调，不再二次压暗模糊
                colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = 0.14f))))
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.78f)))
                blurredEdgeTreatment(BlurredEdgeTreatment(shape))
            },
            performanceMode = HazePerformanceMode.Fixed(0.5f),
        )
}

/**
 * V3.4 liquid glass: real edge refraction + rim highlight + chromatic dispersion.
 * Uses Haze's official `haze-glass` module (hazeGlass), API 31+; below that it
 * degrades to the same translucent V2 pill as [glassBlur].
 *
 * @param cornerRadius pill corner radius — 28dp for the dock, or ~26dp for the
 *   selected-tab indicator circle-ish pill.
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.glassLiquid(
    hazeState: HazeState,
    cornerRadius: Dp = 28.dp,
    tint: Color,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), RoundedCornerShape(cornerRadius))
    }
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .hazeGlass(
            input = HazeInput.Sources(hazeState),
            // BiliPai BALANCED mapped onto Haze Glass optics:
            //   backdrop blur 4dp, refraction height ~25% of short side,
            //   displacement 24dp (capped by Haze for the 64dp pill),
            //   shallow depth to avoid an extra blur cascade on the 2055-book grid.
            style = GlassStyle {
                shape(shape)
                optics(
                    refractionStrength = 0.85f,
                    refractionHeightFraction = 0.25f,
                    refractionDisplacement = 24.dp,
                    depth = 0.35f,
                    blurRadius = 4.dp,
                )
                // vibrancy: lift saturation of the refracted content (BiliPai sat 1.5x).
                tint(tint.copy(alpha = 0.40f))
                specularIntensity(0.42f)
                chromaticAberrationStrength(0.12f)
                alpha(1f)
            },
            // V3.7: sample at the lowest resolution so the full-screen cover
            // grid capture stays cheap while scrolling. The pill is small, so
            // visual quality loss is negligible; refraction/rim/dispersion
            // parameters above are unchanged.
            performanceMode = HazePerformanceMode.Performance,
        )
}

/**
 * P0 试验（2026-12-10 UI 改版）：书架卡片用的强力 haze-glass。
 * 调得比底栏胶囊更强：tint 0.55（与旧 glassBlur 的 surfaceAlpha 默认值一致）、
 * 折射 1.0、色散 0.15、镜面 0.50、圆角 16dp（卡片半径）。
 *
 * 结论：不要把这个接进书架网格。按代码路径核过，它在卡片上看不见、还贵：
 * 1. 卡片底下是整页平铺的米色 surface（tone 98 均匀底），折射在纯色上
 *    本来就不可见——只有卡片边缘那一圈能蹭到邻格封面，中间全是平的。
 * 2. 每张可见卡片都要单独采一次背景；2000 本的网格滚动时就是 V3.7
 *    修好的卡顿原样回来（本文件 V3.9 注释 + CommonMangaItem V4.7 注释）。
 * 3. 底栏胶囊能显出来，是因为它小、又压在滚动的封面上方——卡片不具备
 *    这两个条件。所以卡片按定稿走实色 surfaceContainerLow，不做玻璃；
 *    这个函数留着只做试验对照，不接任何调用方。
 * 玻璃的升级走 [glassTopBarLiquid]（顶栏，单面、底下是滚动封面）。
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.glassCardStrong(
    hazeState: HazeState,
    tint: Color,
    cornerRadius: Dp = 16.dp,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), RoundedCornerShape(cornerRadius))
    }
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .hazeGlass(
            input = HazeInput.Sources(hazeState),
            style = GlassStyle {
                shape(shape)
                optics(
                    refractionStrength = 1.0f,
                    refractionHeightFraction = 0.30f,
                    refractionDisplacement = 24.dp,
                    depth = 0.50f,
                    blurRadius = 8.dp,
                )
                tint(tint.copy(alpha = 0.55f))
                specularIntensity(0.50f)
                chromaticAberrationStrength(0.15f)
                alpha(1f)
            },
            performanceMode = HazePerformanceMode.Performance,
        )
}

/**
 * P0（2026-12-10 UI 改版）：顶栏用的 haze-glass，顶替 [glassTopBar] 的纯模糊。
 * 顶栏是全宽单面，底下是滚动的封面（有细节可折），一次背景采样就够，
 * 所以真折射在这里看得见、也不贵——和底栏胶囊 [glassLiquid] 同一套
 * 已验证的管线。模糊 12dp（比胶囊的 4dp 深，顶栏标题要可读），
 * 采样成本与原来 [glassTopBar] 的 Fixed(0.5f) 一致。
 * Kyant backdrop 暂不引入：haze-glass 已能把顶栏玻璃做显，P0 不加新依赖；
 * 以后想要更强折射再评估 Kyant。
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.glassTopBarLiquid(
    hazeState: HazeState,
    tint: Color,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return this.background(tint.copy(alpha = 0.78f), RoundedCornerShape(0.dp))
    }
    val shape = RoundedCornerShape(0.dp)
    return this
        .clip(shape)
        .hazeGlass(
            input = HazeInput.Sources(hazeState),
            style = GlassStyle {
                shape(shape)
                optics(
                    refractionStrength = 0.85f,
                    refractionHeightFraction = 0.25f,
                    refractionDisplacement = 24.dp,
                    depth = 0.35f,
                    blurRadius = 12.dp,
                )
                tint(tint.copy(alpha = 0.45f))
                specularIntensity(0.42f)
                chromaticAberrationStrength(0.12f)
                alpha(1f)
            },
            performanceMode = HazePerformanceMode.Fixed(0.5f),
        )
}

/**
 * Selected-tab circular glass bump, drawn on top of the liquid-glass pill.
 * Mirrors BiliPai's drawLiquidSphereSurface look (center glow + sweep rim)
 * but deliberately does NOT nest another refraction sample, which would
 * create dark seams ("黑虾线") at the bump boundary.
 */
fun Modifier.drawLiquidIndicator(isDark: Boolean): Modifier = drawBehind {
    val r = size.minDimension / 2f
    val corner = CornerRadius(r, r)
    // base translucent body
    drawRoundRect(
        color = if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.55f),
        cornerRadius = corner,
    )
    // center soft glow
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.30f),
                Color.White.copy(alpha = 0.06f),
                Color.Transparent,
            ),
            center = Offset(size.width / 2f, size.height * 0.52f),
            radius = size.minDimension * 0.85f,
        ),
        cornerRadius = corner,
    )
    // optical sweep rim (highlight -> mid -> shadow -> mid -> highlight)
    drawRoundRect(
        brush = Brush.sweepGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.18f),
                Color.Black.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.18f),
                Color.White.copy(alpha = 0.55f),
            ),
            center = Offset(size.width / 2f, size.height / 2f),
        ),
        cornerRadius = corner,
        style = Stroke(width = 1.5f),
    )
}

/**
 * Fork (personal use, V3.9): unified liquid-glass design language applied
 * across the app. These two helpers reuse the SAME Haze backdrop recipe as the
 * floating dock, so every glass surface looks consistent (24dp frosted blur +
 * surface tint + saturation lift), with no new dependencies.
 *
 * IMPORTANT performance note: these use [glassBlur] (HazeBlur), NOT the heavier
 * [glassLiquid] optics. Refraction/chromatic dispersion is reserved for the
 * small bottom pill only; running it on full-width top bars or every list card
 * would multiply the sampling cost and reintroduce the scrolling jank that
 * V3.7 fixed. Below API 31 both fall back to a translucent surface.
 */

/** Full-width frosted top bar: content scrolls underneath and is blurred. */
fun Modifier.glassTopBar(
    hazeState: HazeState,
    tint: Color,
): Modifier = glassBlur(
    hazeState = hazeState,
    shape = RoundedCornerShape(0.dp),
    tint = tint,
    blurRadius = 24.dp,
)

/** Frosted card surface for list items / stat cards. */
fun Modifier.glassCard(
    hazeState: HazeState,
    tint: Color,
    cornerRadius: Dp = 16.dp,
): Modifier = glassBlur(
    hazeState = hazeState,
    shape = RoundedCornerShape(cornerRadius),
    tint = tint,
    blurRadius = 14.dp,
)

/**
 * Fork V4.7 (4.6.34): hand-drawn frosted top highlight — white @ 0.10 fading
 * to transparent at 35% height. Same recipe as the bookshelf cards
 * (CommonMangaItem) and SectionCard, shared so every frosted surface uses
 * one value. Draw it on an element INSIDE the surface (below content, above
 * the surface background); on a Surface's own modifier it would be covered
 * by the Surface's background color (SectionCard's note).
 */
fun Modifier.frostedTopHighlight(): Modifier = drawBehind {
    drawRect(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.10f),
            0.35f to Color.Transparent,
        ),
    )
}

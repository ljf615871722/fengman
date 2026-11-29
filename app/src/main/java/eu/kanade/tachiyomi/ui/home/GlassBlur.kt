package eu.kanade.tachiyomi.ui.home

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.rememberHazeState

/**
 * Fork (personal use, V3): real backdrop blur for the liquid-glass UI.
 *
 * Uses Chris Banes' Haze 2 (Apache-2.0, Maven Central) — the same library
 * the BiliPai app Boss shared uses for its glass bottom bar. Pattern:
 * one [HazeState] per screen, the content behind the glass is marked with
 * `hazeSource(state)`, and the glass surface blurs that source with
 * [glassBlur]. This is our own thin wrapper written for this fork; no
 * BiliPai code was copied (BiliPai is GPLv3).
 *
 * Real blur only works on Android 12+ (API 31), where Haze is backed by
 * RenderEffect. Below that [glassBlur] falls back to the V2 translucent
 * pill, so older phones keep working and look the same as V2.
 */
@Composable
fun rememberGlassHazeState(): HazeState = rememberHazeState()

fun Modifier.glassBlur(
    hazeState: HazeState,
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color,
    blurRadius: Dp = 25.dp,
): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        // No RenderEffect-backed blur below Android 12: keep the V2 look.
        return this.background(tint.copy(alpha = 0.78f), shape)
    }
    return this
        .clip(shape)
        .hazeBlur(
            input = HazeInput.Sources(hazeState),
            style = HazeBlurStyle {
                blurRadius(blurRadius)
                backgroundColor(tint.copy(alpha = 0.55f))
                colorEffects(listOf(HazeColorEffect.tint(tint.copy(alpha = 0.30f))))
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.78f)))
                blurredEdgeTreatment(BlurredEdgeTreatment(shape))
            },
            // Fixed half-resolution input while scrolling keeps the 2055-book
            // grid smooth; Haze still re-renders the blur as content moves.
            performanceMode = HazePerformanceMode.Fixed(0.5f),
        )
}

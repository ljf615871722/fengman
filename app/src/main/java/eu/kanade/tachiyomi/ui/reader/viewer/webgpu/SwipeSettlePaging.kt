package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.Velocity
import ca.mpreg.webgpuviewer.viewer.ImageViewerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Owns the swipe page-turn settle animation, replacing the library's spring.
 *
 * The problem: the library settles a released drag with
 * `spring(StiffnessMediumLow)` started from the finger's release velocity. A spring's
 * acceleration is proportional to the distance left, and Boss flicks short - the finger only
 * drags 0.06-0.20 of a page before lifting, leaving 0.8-0.94 of a page for the spring - so it
 * starts almost as abruptly as a tap turn from rest: the release speed (1-3 pages/s) jumps to
 * a ~6.5 pages/s peak within 1-2 frames, which reads as a jump (frame analysis, 4.6.39/4.6.40
 * recordings). The tap turn was already fixed the same way (tween + FastOutSlowInEasing, see
 * `WebGpuViewer.animatePageTurn`); this is the swipe half.
 *
 * How the takeover works (release-only, no mid-drag driving):
 * The interceptor sits on the outer modifier, so it sees every pointer event in the Initial
 * pass before the library's inner gesture handling. During a drag it is a pure bystander - it
 * never consumes anything, so the library's 1:1 tracking, pinch, double-tap, long-press and
 * mid-drag reversal are all untouched. On the lift it decides, from the public state only
 * (`isPanning` + `pageOffset` tell it a drag-turn is in flight), whether to take over:
 * it consumes the lift, which makes the library's drag loop see the event cancelled and exit
 * *without* its spring settle (`if (longPressed || canceled) return@awaitEachGesture` in the
 * library's `ImageViewer.kt`), and then runs its own tween settle. Nothing is polled and no
 * library code is copied: the handoff is a single consume at a moment the finger is already
 * gone, so there is no frame where two owners drive `pageOffset`.
 *
 * Why not drive `pageOffset` from the moment the turn starts (the proposal's first sketch):
 * the jump is only in the settle, never in the drag - the library already tracks the finger
 * 1:1 correctly. Driving mid-drag would mean re-implementing the library's drag loop in the
 * app (pan amounts, edge overflow, the reverse-crossing reset, pinch transitions) and any
 * 1 px disagreement with it would show as a step. Release-only takeover owns exactly the
 * broken part and nothing else.
 *
 * Takeover rule (revised from the proposal after the frame analysis - the proposal's
 * velocity rule would never have fired on Boss's flicks, which lift at 1.0-3.0 pages/s):
 * take over when the remaining distance is over half a page, whatever the speed:
 * `remaining = |target - pageOffset| > 0.5`. The target is computed with the library's own
 * three-tier rule, copied verbatim (reverse flick / |velocity| > 1 / |offset| > 0.5). The
 * settle is a tween with the release velocity as its initial velocity - a fast flick keeps
 * its speed feel, it just eases into the landing instead of peaking - with the duration
 * from the remaining distance, 200-400 ms.
 *
 * Deliberate limits:
 * - Tap-interrupt (tapping while a turn is still settling) is NOT taken over. The library
 *   detects a tap with `waitForCleanUp`, which returns null if any change is consumed; eating
 *   the tap's lift would drop the gesture into the library's drag branch and strand its
 *   gesture loop there, breaking the next tap and double-tap zoom. So that spring stays, and
 *   double-tap zoom is preserved by construction.
 * - The re-centring at the start of a turn (`page.animateTo(0.5, 0.5)`, library spring) stays
 *   as it is - the proposal's acknowledged residual.
 * - Continuous mode is untouched (it has its own `Content()` and no such settle).
 * - Dual-page mode uses the same settle path, so it benefits uniformly; it is on the phone
 *   checklist, not special-cased.
 *
 * Frame clock: the settle job MUST launch with a MonotonicFrameClock in context -
 * [Animatable.animateTo] throws `IllegalStateException` without one. The viewer's `scope`
 * is a plain `MainScope()` (no clock), so this launches with [AndroidUiDispatcher.Main],
 * exactly as the 4.6.40 crash fix does. Do not drop the context argument: plain
 * `scope.launch` crashes on the first taken-over settle (4.6.39, `A MonotonicFrameClock
 * is not available`).
 *
 * The settle job is stored in `state.animationJob`, so the library cancels it on the next
 * gesture or tap exactly as it cancels its own spring. If it is cancelled mid-settle, the
 * offset simply stays where it was and the next drag resumes from there - the same as the
 * library's spring being interrupted.
 */
fun Modifier.swipeSettlePaging(
    state: ImageViewerState,
    scope: CoroutineScope,
): Modifier = pointerInput(state, scope) {
    awaitPointerEventScope {
        var dragId: PointerId? = null
        var multiTouch = false
        val velocityTracker = VelocityTracker()
        var lastMoveTime = 0L
        var lastEventTime = 0L

        fun resetGesture() {
            dragId = null
            multiTouch = false
            velocityTracker.resetTracking()
            lastMoveTime = 0L
            lastEventTime = 0L
        }

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press &&
                event.type != PointerEventType.Move &&
                event.type != PointerEventType.Release
            ) {
                continue
            }

            // A second finger anywhere in the gesture: pinch / double-tap-drag territory,
            // the library owns all of it - never take over.
            if (event.changes.count { it.pressed } > 1) multiTouch = true

            val down = event.changes.firstOrNull { it.changedToDown() }
            if (down != null) {
                val oldStillPressed = dragId?.let { oldId ->
                    event.changes.any { it.id == oldId && it.pressed }
                } ?: false
                if (dragId == null || !oldStillPressed) {
                    // Fresh gesture (or the previous one ended without its lift reaching us).
                    dragId = down.id
                    multiTouch = false
                    velocityTracker.resetTracking()
                    lastMoveTime = down.uptimeMillis
                    lastEventTime = down.uptimeMillis
                } else if (down.id != dragId) {
                    multiTouch = true
                }
            }

            val id = dragId ?: continue
            val finger = event.changes.firstOrNull { it.id == id } ?: continue
            lastEventTime = finger.uptimeMillis

            if (finger.changedToUp()) {
                // Release: decide whether this drag-turn's settle is ours.
                val offset = state.pageOffset
                val turning = state.isPanning && offset != 0f
                if (turning && !multiTouch) {
                    // Same 100 ms rule as the library: a finger held still before the lift
                    // counts as speed 0, like Android's tracker.
                    val velocity = if (lastEventTime - lastMoveTime > RELEASE_STILL_MS) {
                        Velocity.Zero
                    } else {
                        velocityTracker.calculateVelocity()
                    }
                    val initialVelocity = if (state.isVertical) {
                        -velocity.y / state.height
                    } else {
                        -velocity.x / state.width
                    }

                    // The library's target rule, verbatim (ImageViewer.kt): reverse flick
                    // goes back, a fast flick or a past-halfway drag commits the turn.
                    val flickingOpposite =
                        (offset > 0f && initialVelocity < -0.5f) ||
                            (offset < 0f && initialVelocity > 0.5f)
                    val target = when {
                        flickingOpposite -> 0f
                        initialVelocity > 1f && state.haveNext -> 1f
                        initialVelocity < -1f && state.havePrev -> -1f
                        offset > 0.5f && state.haveNext -> 1f
                        offset < -0.5f && state.havePrev -> -1f
                        else -> 0f
                    }
                    val remaining = abs(target - offset)
                    if (remaining > TAKEOVER_MIN_REMAINING) {
                        // Consume the lift: the library's drag loop sees it cancelled and
                        // returns without its spring settle, so this tween owns the landing.
                        finger.consume()
                        val durationMs =
                            (SETTLE_BASE_MS + SETTLE_PER_PAGE_MS * remaining)
                                .toInt()
                                .coerceIn(SETTLE_MIN_MS, SETTLE_MAX_MS)
                        state.animationJob = scope.launch(AndroidUiDispatcher.Main) {
                            val anim = Animatable(offset)
                            anim.updateBounds(lowerBound = -1f, upperBound = 1f)
                            anim.animateTo(
                                target,
                                initialVelocity = initialVelocity,
                                animationSpec = tween(
                                    durationMillis = durationMs,
                                    easing = FastOutSlowInEasing,
                                ),
                            ) {
                                state.pageOffset = value
                                state.invalidate()
                            }
                        }
                    }
                }
                resetGesture()
                continue
            }

            if (finger.pressed) {
                velocityTracker.addPointerInputChange(finger)
                if (finger.positionChanged()) lastMoveTime = finger.uptimeMillis
            }
        }
    }
}

/** Take over the settle only when over half a page is left to travel. */
private const val TAKEOVER_MIN_REMAINING = 0.5f

/** Settle duration: 250 ms plus 150 ms per page left, clamped to 200-400 ms. */
private const val SETTLE_BASE_MS = 250
private const val SETTLE_PER_PAGE_MS = 150
private const val SETTLE_MIN_MS = 200
private const val SETTLE_MAX_MS = 400

/** A lift over 100 ms after the last move counts as speed 0, as in the library. */
private const val RELEASE_STILL_MS = 100L

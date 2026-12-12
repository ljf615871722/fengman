package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.math.abs

/** 译图页滑动翻页方向判定（纯逻辑，verify 镜像判例覆盖）。 */
enum class OverlaySwipe { Forward, Backward, None }

/**
 * p6 重写判定（4.6.54 真机：上下滑多次不翻页）：
 * - 实际滑动的主导轴决定方向：竖滑上=下一页/下=上一页，
 *   横滑 LTR 左=下一页、RTL 相反。阅读模式是横向时竖滑
 *   也认（旧判定把非模式轴当副轴吞掉，看起来就是滑不动）。
 * - 阈值放宽到调用方 48dp；只要求主导轴大于另一轴，
 *   不再要求 1.5 倍。
 */
fun overlaySwipeDirection(
    dx: Float,
    dy: Float,
    vertical: Boolean,
    reversed: Boolean,
    thresholdPx: Float,
): OverlaySwipe {
    val absX = abs(dx)
    val absY = abs(dy)
    if (maxOf(absX, absY) < thresholdPx) return OverlaySwipe.None
    if (absX == absY) return OverlaySwipe.None
    return if (absY > absX) {
        if (dy < 0) OverlaySwipe.Forward else OverlaySwipe.Backward
    } else {
        val forward = if (reversed) dx > 0 else dx < 0
        if (forward) OverlaySwipe.Forward else OverlaySwipe.Backward
    }
}

/**
 * 日漫本地翻译的译图覆盖层：全屏盖在阅读器上。
 * 未缩放时单指滑动翻页（翻页后自动翻译下一页，见
 * ReaderViewModel.onPageSelected）；双指缩放、缩放后拖动看图，
 * 双击复位；点右上角按钮或再点底栏"翻译"切回原图。
 *
 * p6 手势重写（4.6.54 真机滑不动）：
 * - 只用一个 pointerInput：旧版滑动检测与 detectTapGestures
 *   两个检测器并行，tap 检测器会消费 position change，
 *   滑动位移累积受消费影响；现合并为单一 awaitEachGesture，
 *   双击自己判。
 * - 位移用 positionChangeIgnoreConsumed 累积，子组件消费
 *   事件也不影响滑动判定。
 * - awaitFirstDown(requireUnconsumed = false)，不被已消费的
 *   down 挡住。
 */
@Composable
fun TranslatedPageOverlay(
    bitmap: Bitmap?,
    isTranslating: Boolean,
    diagnostics: String? = null,
    verticalSwipe: Boolean = true,
    reversedSwipe: Boolean = false,
    onSwipeForward: () -> Unit = {},
    onSwipeBackward: () -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bitmap == null && !isTranslating) return

    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var swipeOffset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    // 临时手势诊断：上次滑动位移与判定，真机确认翻页后删。
    var gestureDebug by remember(bitmap) { mutableStateOf<String?>(null) }
    var lastTapTime by remember(bitmap) { mutableLongStateOf(0L) }
    val thresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val tapSlopPx = with(LocalDensity.current) { 24.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(bitmap, verticalSwipe, reversedSwipe, thresholdPx, tapSlopPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTime = down.uptimeMillis
                    var dragTotal = Offset.Zero
                    var multiTouch = false
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multiTouch = true
                        if (multiTouch || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                            swipeOffset = Offset.Zero
                            dragTotal = Offset.Zero
                        } else {
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.first()
                            dragTotal += change.positionChangeIgnoreConsumed()
                            swipeOffset = dragTotal
                        }
                        event.changes.forEach { it.consume() }
                        pressed = event.changes.any { it.pressed }
                    }
                    swipeOffset = Offset.Zero
                    if (multiTouch) return@awaitEachGesture
                    val isTap = abs(dragTotal.x) < tapSlopPx &&
                        abs(dragTotal.y) < tapSlopPx
                    if (isTap) {
                        if (downTime - lastTapTime in 1..300) {
                            scale = 1f
                            offset = Offset.Zero
                            lastTapTime = 0L
                        } else {
                            lastTapTime = downTime
                        }
                        return@awaitEachGesture
                    }
                    if (scale > 1f) return@awaitEachGesture
                    val direction = overlaySwipeDirection(
                        dragTotal.x,
                        dragTotal.y,
                        verticalSwipe,
                        reversedSwipe,
                        thresholdPx,
                    )
                    gestureDebug = "滑 dx=${dragTotal.x.toInt()} dy=${dragTotal.y.toInt()} " +
                        "判定=$direction"
                    when (direction) {
                        OverlaySwipe.Forward -> onSwipeForward()
                        OverlaySwipe.Backward -> onSwipeBackward()
                        OverlaySwipe.None -> Unit
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(MR.strings.action_translate_page),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x + swipeOffset.x,
                        translationY = offset.y + swipeOffset.y,
                    ),
            )
        }

        if (isTranslating) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }

        if (diagnostics != null && bitmap != null) {
            Text(
                text = diagnostics,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        gestureDebug?.let { debug ->
            Text(
                text = debug,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Button(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp),
        ) {
            Text(stringResource(MR.strings.action_show_original_page))
        }
    }
}

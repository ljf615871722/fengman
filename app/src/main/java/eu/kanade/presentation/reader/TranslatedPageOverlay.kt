package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.math.abs

/** 译图页滑动翻页方向判定（纯逻辑，verify 镜像判例覆盖）。 */
enum class OverlaySwipe { Forward, Backward, None }

fun overlaySwipeDirection(
    dx: Float,
    dy: Float,
    vertical: Boolean,
    reversed: Boolean,
    thresholdPx: Float,
): OverlaySwipe {
    val main = if (vertical) dy else dx
    val cross = if (vertical) dx else dy
    // 主轴位移须过阈值且明显大于副轴，斜滑/误触不翻页。
    if (abs(main) < thresholdPx || abs(main) < abs(cross) * 1.5f) return OverlaySwipe.None
    // 竖向：上滑=下一页；横向 LTR：左滑=下一页，RTL 相反。
    val forward = if (vertical) main < 0 else if (reversed) main > 0 else main < 0
    return if (forward) OverlaySwipe.Forward else OverlaySwipe.Backward
}

/**
 * 日漫本地翻译的译图覆盖层：全屏盖在阅读器上。
 * 未缩放时单指滑动按阅读方向翻页（翻页后自动翻译下一页，
 * 见 ReaderViewModel.onPageSelected）；双指缩放、缩放后拖动看图，
 * 双击复位；点右上角按钮或再点底栏"翻译"切回原图。
 */
@Composable
fun TranslatedPageOverlay(
    bitmap: Bitmap?,
    isTranslating: Boolean,
    // 临时可见诊断（引擎/检出/保留/气泡数），质量稳定后删。
    diagnostics: String? = null,
    // 滑动翻页轴向与阅读方向一致：vertical=上下滑，reversed=RTL 横向。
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
    // 未缩放滑动翻页时的跟手位移，未过阈值松手回弹。
    var swipeOffset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val thresholdPx = with(LocalDensity.current) { 80.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(bitmap, verticalSwipe, reversedSwipe, thresholdPx) {
                awaitEachGesture {
                    awaitFirstDown()
                    var dragTotal = Offset.Zero
                    var multiTouch = false
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multiTouch = true
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (multiTouch || scale > 1f) {
                            // 缩放/已缩放拖动看图，不翻页。
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                            swipeOffset = Offset.Zero
                            dragTotal = Offset.Zero
                        } else {
                            dragTotal += pan
                            swipeOffset = dragTotal
                        }
                        event.changes.forEach { it.consume() }
                        pressed = event.changes.any { it.pressed }
                    }
                    if (!multiTouch && scale <= 1f) {
                        when (
                            overlaySwipeDirection(
                                dragTotal.x,
                                dragTotal.y,
                                verticalSwipe,
                                reversedSwipe,
                                thresholdPx,
                            )
                        ) {
                            OverlaySwipe.Forward -> onSwipeForward()
                            OverlaySwipe.Backward -> onSwipeBackward()
                            OverlaySwipe.None -> Unit
                        }
                    }
                    swipeOffset = Offset.Zero
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = 1f
                        offset = Offset.Zero
                        swipeOffset = Offset.Zero
                    },
                )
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

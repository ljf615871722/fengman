package eu.kanade.presentation.library.components

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.DragHandle

/**
 * 书架漫画条目的可复用拖拽手柄。
 *
 * 长按手柄后开始拖动；拖动过程中通过 [onDrag] 回报相对长按起点的累计像素位移，
 * 松手或取消时回调 [onDragEnd]。组件不依赖任何第三方拖拽库，也不直接操作列表状态，
 * 由调用方决定如何把位移映射成索引并重排数据。
 *
 * 手柄图标参照 `presentation/category/components/CategoryListItem.kt:44-50` 的用法，
 * 手势改为自包含的 `detectDragGesturesAfterLongPress`，避免依赖 reorderable 库的
 * `draggableHandle()` 作用域。
 *
 * @param enabled 为 false 时不响应手势（例如多选模式下关闭手柄）。
 * @param onDragStart 长按开始拖动时回调。
 * @param onDrag 拖动中回调，dx/dy 为相对长按起点的累计像素位移。
 * @param onDragEnd 松手或手势取消时回调。
 */
@Composable
fun LibraryDragHandle(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDragStart: () -> Unit = {},
    onDrag: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit = {},
) {
    // 累计位移放在 pointerInput 协程的局部变量中，拖动期间不触发重组。
    val gestureModifier = if (enabled) {
        Modifier.pointerInput(onDragStart, onDrag, onDragEnd) {
            var totalDragX = 0f
            var totalDragY = 0f
            detectDragGesturesAfterLongPress(
                onDragStart = {
                    totalDragX = 0f
                    totalDragY = 0f
                    onDragStart()
                },
                onDrag = { _, dragAmount ->
                    totalDragX += dragAmount.x
                    totalDragY += dragAmount.y
                    onDrag(totalDragX, totalDragY)
                },
                onDragEnd = onDragEnd,
                onDragCancel = onDragEnd,
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier.then(gestureModifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MaterialSymbols.Rounded.DragHandle,
            contentDescription = null, // 不新增 i18n key；手柄语义由外层说明
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

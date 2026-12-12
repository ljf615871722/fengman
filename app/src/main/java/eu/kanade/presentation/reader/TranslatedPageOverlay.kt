package eu.kanade.presentation.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * 日漫本地翻译的译图覆盖层（P0）：全屏盖在阅读器上，可双指缩放/拖动，
 * 双击复位，点右上角按钮或再点底栏"翻译"切回原图；翻页自动退出
 * （ReaderViewModel.onPageSelected 里清状态）。
 */
@Composable
fun TranslatedPageOverlay(
    bitmap: Bitmap?,
    isTranslating: Boolean,
    // 临时可见诊断（引擎/检出/保留/气泡数），质量稳定后删。
    diagnostics: String? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bitmap == null && !isTranslating) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            var scale by remember(bitmap) { mutableFloatStateOf(1f) }
            var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(MR.strings.action_translate_page),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    )
                    .pointerInput(bitmap) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                        }
                    }
                    .pointerInput(bitmap) {
                        detectTapGestures(
                            onDoubleTap = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                        )
                    },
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

package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import mihon.icons.custommaterialsymbols.CustomMaterialSymbols
import mihon.icons.custommaterialsymbols.rounded.CropOff
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Crop
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun ReaderBottomBar(
    readingMode: ReadingMode,
    onClickReadingMode: () -> Unit,
    orientation: ReaderOrientation,
    onClickOrientation: () -> Unit,
    cropEnabled: Boolean,
    onClickCropBorder: () -> Unit,
    onClickSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 墨卷：实色 surface 平铺 + 发丝线描边；图标间以竖向发丝线分隔；裁边开启时用朱砂红点明状态。
    val readerBarColor = MaterialTheme.colorScheme.surface
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    val hairlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {},
        shape = MaterialTheme.shapes.large,
        color = readerBarColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = hairlineColor,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onClickReadingMode,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = readingMode.icon,
                    contentDescription = stringResource(MR.strings.viewer),
                )
            }

            // 墨卷：竖向发丝线分隔工具栏分组
            Spacer(
                modifier = Modifier
                    .height(24.dp)
                    .width(1.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(hairlineColor),
            )

            IconButton(
                onClick = onClickOrientation,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = orientation.icon,
                    contentDescription = stringResource(MR.strings.rotation_type),
                )
            }

            Spacer(
                modifier = Modifier
                    .height(24.dp)
                    .width(1.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(hairlineColor),
            )

            // 墨卷：裁边开启时图标用朱砂红点明状态
            IconButton(
                onClick = onClickCropBorder,
                colors = IconButtonDefaults.iconButtonColors(
                    contentColor = if (cropEnabled) MaterialTheme.colorScheme.primary else iconColor,
                ),
            ) {
                Icon(
                    imageVector = if (cropEnabled) MaterialSymbols.Rounded.Crop else CustomMaterialSymbols.Rounded.CropOff,
                    contentDescription = stringResource(MR.strings.pref_crop_borders),
                )
            }

            Spacer(
                modifier = Modifier
                    .height(24.dp)
                    .width(1.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(hairlineColor),
            )

            IconButton(
                onClick = onClickSettings,
                colors = IconButtonDefaults.iconButtonColors(contentColor = iconColor),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Settings,
                    contentDescription = stringResource(MR.strings.action_settings),
                )
            }
        }
    }
}

package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowUp
import mihon.icons.materialsymbols.rounded.Settings

/** 悬浮分类导航条停靠位置。 */
enum class HopperPosition {
    LEFT,
    CENTER,
    RIGHT,
}

/**
 * 长列表竖向分类导航胶囊：上/下箭头切换分组，中间按钮展开跳转面板，底部进入分组设置。
 *
 * 只依赖基本类型，供库列表外层直接接线；每个可点击区域不小于 44.dp。
 */
@Composable
fun CategoryHopper(
    groups: List<String>,
    currentIndex: Int,
    onJumpTo: (Int) -> Unit,
    onJumpNext: () -> Unit,
    onJumpPrevious: () -> Unit,
    onOpenJumpDialog: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    position: HopperPosition = HopperPosition.RIGHT,
) {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val currentLabel = groups.getOrNull(currentIndex) ?: "无分组"

    val alignment = when (position) {
        HopperPosition.LEFT -> Alignment.TopStart
        HopperPosition.CENTER -> Alignment.TopCenter
        HopperPosition.RIGHT -> Alignment.TopEnd
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = alignment,
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colors.surfaceContainerHigh.copy(alpha = 0.94f),
            shadowElevation = 6.dp,
            tonalElevation = 2.dp,
            modifier = Modifier.padding(12.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                HopperIconButton(
                    icon = MaterialSymbols.Rounded.KeyboardArrowUp,
                    description = "上一组",
                    onClick = onJumpPrevious,
                    enabled = currentIndex > 0,
                )

                // 中间按钮显示当前组序号/名称缩写，点击展开跳转面板。
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .padding(horizontal = 4.dp)
                        .clip(shapes.medium)
                        .background(colors.primaryContainer)
                        .clickable(onClick = onOpenJumpDialog)
                        .semantics {
                            contentDescription = "跳转到分组，当前：$currentLabel"
                            role = Role.Button
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (currentIndex >= 0) (currentIndex + 1).toString() else "0",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }

                HopperIconButton(
                    icon = MaterialSymbols.Rounded.KeyboardArrowDown,
                    description = "下一组",
                    onClick = onJumpNext,
                    enabled = currentIndex in 0 until groups.lastIndex,
                )

                HorizontalDivider(
                    color = colors.outlineVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                )

                HopperIconButton(
                    icon = MaterialSymbols.Rounded.Settings,
                    description = "分组设置",
                    onClick = onOpenSettings,
                    small = true,
                )
            }
        }
    }
}

/**
 * 分组跳转面板：列出全部分组名称与序号，当前分组高亮。
 * onJumpTo 回调传目标分组索引，面板随后关闭。
 */
@Composable
fun HopperJumpSheet(
    groups: List<String>,
    currentIndex: Int,
    onJumpTo: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(bottom = 12.dp)) {
            Text(
                text = "跳转到分组",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            HorizontalDivider(color = colors.outlineVariant)
            LazyColumn(
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(groups) { index, label ->
                    val selected = index == currentIndex
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(
                                color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                            )
                            .clickable {
                                onJumpTo(index)
                                onDismiss()
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "$label，第 ${index + 1} 组，${if (selected) "当前分组" else "点击跳转"}"
                                role = Role.Button
                                this.selected = selected
                            },
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = (index + 1).toString(),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "第 ${index + 1} 组",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (groups.isEmpty()) {
                Text(
                    text = "暂无分组",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** 胶囊内单个图标按钮：默认 48.dp 点击区，关闭时禁用点击与可访问焦点。 */
@Composable
private fun HopperIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val size = if (small) 44.dp else 48.dp
    Box(
        modifier = modifier
            .size(size)
            .clip(MaterialTheme.shapes.medium)
            .background(
                color = if (enabled) colors.surfaceContainerHighest else colors.surfaceContainer,
            )
            .then(
                if (enabled) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                },
            )
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        // Icon 的 contentDescription 置空，避免与外层按钮语义重复播报。
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            modifier = Modifier
                .size(if (small) 20.dp else 24.dp)
                .then(if (enabled) Modifier else Modifier.alpha(0.5f)),
        )
    }
}

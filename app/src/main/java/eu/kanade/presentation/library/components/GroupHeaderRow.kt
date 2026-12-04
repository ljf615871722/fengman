package eu.kanade.presentation.library.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Sort
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight
import mihon.icons.materialsymbols.rounded.Refresh

/**
 * 分组吸顶标题行：左侧折叠箭头 + 组名 + 数量角标 +「动态」标签，
 * 右侧排序 / 刷新两个 44.dp 图标按钮。
 *
 * [collapsed] 为 false 时，子元素外部的 AnimatedVisibility 可平滑收起/展开附属内容；
 * 本组件自身仅负责标题行的渲染与点击回调。
 */
@Composable
fun GroupHeaderRow(
    label: String,
    count: Int,
    isDynamic: Boolean,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onSort: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes
    val typography = MaterialTheme.typography

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(colors.surfaceContainerLow)
            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
    ) {
        // 折叠箭头：44.dp 点击区。
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                .clip(shapes.small)
                .clickable(onClick = onToggleCollapse)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (collapsed) "展开分组：$label" else "折叠分组：$label"
                    role = Role.Button
                }
                .padding(horizontal = 10.dp),
        ) {
            Icon(
                imageVector = if (collapsed) {
                    MaterialSymbols.Rounded.KeyboardArrowRight
                } else {
                    MaterialSymbols.Rounded.KeyboardArrowDown
                },
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        Text(
            text = label,
            style = typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp),
        )

        // 数量角标。
        Text(
            text = count.toString(),
            style = typography.labelMedium,
            color = colors.onSecondaryContainer,
            modifier = Modifier
                .clip(shapes.small)
                .background(colors.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp)
                .semantics {
                    contentDescription = "共 $count 项"
                },
        )

        // 动态分组小标签，仅动态分组显示。
        AnimatedVisibility(
            visible = isDynamic,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Text(
                text = "动态",
                style = typography.labelSmall,
                color = colors.onTertiaryContainer,
                modifier = Modifier
                    .padding(start = 8.dp)
                    // Fork V4.6.18：动态标签改成 small，配合新形状比例变成全圆 pill。
                    .clip(shapes.small)
                    .background(colors.tertiaryContainer)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp),
        ) {
            HeaderIconButton(
                icon = MaterialSymbols.AutoMirroredRounded.Sort,
                description = "排序",
                onClick = onSort,
            )
            HeaderIconButton(
                icon = MaterialSymbols.Rounded.Refresh,
                description = "刷新",
                onClick = onRefresh,
            )
        }
    }
}

/** 标题行图标按钮：44.dp 最小点击区，与 CategoryHopper 内按钮规格一致。 */
@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

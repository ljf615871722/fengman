package eu.kanade.presentation.updates

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowDown
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight

/**
 * 新增：更新列表按来源分组时，每个分组头部的数据模型。
 * 只保存渲染所需信息，不引用数据库实体，方便在 Compose 层复用。
 */
data class UpdateGroupHeader(
    val sourceId: Long,
    val sourceName: String,
    val count: Int,
    val collapsed: Boolean,
)

/**
 * 新增：分组头「来源名 + 计数 + 折叠」。
 * 点击左侧箭头即可折叠/展开该来源下的更新；颜色全部走 MaterialTheme.colorScheme 派生。
 */
@Composable
internal fun UpdateGroupHeaderRow(
    group: UpdateGroupHeader,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (group.collapsed) "展开来源：${group.sourceName}" else "折叠来源：${group.sourceName}"
    Row(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (group.collapsed) {
                MaterialSymbols.Rounded.KeyboardArrowRight
            } else {
                MaterialSymbols.Rounded.KeyboardArrowDown
            },
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onToggle)
                .semantics {
                    role = Role.Button
                    contentDescription = label
                },
        )
        Text(
            text = group.sourceName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(end = 4.dp)
                .weight(1f),
        )
        Text(
            text = group.count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

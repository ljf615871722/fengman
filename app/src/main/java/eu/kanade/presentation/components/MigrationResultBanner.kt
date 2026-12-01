package eu.kanade.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 迁移结果横幅的状态。
 *
 * 原工程中没有这个数据类，这里自带一份独立定义，供迁移 Worker 完成后写入成功/失败数量，
 * 再由 [MigrationResultBanner] 或 [migrationResultBanner] 工厂展示。
 * 不引入新的 i18n key，文案按工程惯例中文硬编码。
 */
data class MigrationResultState(
    val successCount: Int = 0,
    val failedCount: Int = 0,
    // 是否展示横幅：没有结果或用户已关闭时不显示
    val hasResult: Boolean = false,
)

/**
 * 迁移结果横幅：显示迁移成功/失败数量，并提供「查看详情」按钮。
 *
 * 所有颜色均从 [MaterialTheme.colorScheme] 派生，不写死 hex。
 */
@Composable
fun MigrationResultBanner(
    state: MigrationResultState,
    onViewDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.hasResult) return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = buildString {
                append("迁移完成：成功 ")
                append(state.successCount)
                append(" 项")
                if (state.failedCount > 0) {
                    append("，失败 ")
                    append(state.failedCount)
                    append(" 项")
                }
            },
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Start,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onViewDetails) {
            Text(
                text = "查看详情",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * 迁移结果横幅工厂。
 *
 * 返回可直接放进 `AppStateBanners` 第 4 槽的 `@Composable () -> Unit`。
 * 无回调的重载用于只展示数量的场景；需要跳转日志页时使用带 [onViewDetails] 的重载。
 */
fun migrationResultBanner(state: MigrationResultState): @Composable () -> Unit = {
    MigrationResultBanner(state = state, onViewDetails = {})
}

/**
 * 带「查看详情」回调的迁移结果横幅工厂。
 */
fun migrationResultBanner(
    state: MigrationResultState,
    onViewDetails: () -> Unit,
): @Composable () -> Unit = {
    MigrationResultBanner(state = state, onViewDetails = onViewDetails)
}

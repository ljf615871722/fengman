package eu.kanade.ui.migration

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkQuery
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.MigrationResultState
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tachiyomi.presentation.core.components.material.Scaffold

/**
 * 迁移日志页：从 WorkInfo 读取迁移结果，展示成功/失败数量与失败条目列表。
 *
 * 原工程的错误通知（LibraryUpdateNotifier.kt:155-176）只给外部 ACTION_VIEW 的日志 URI，
 * 本页把日志解析放在应用内，点击「查看详情」直接进入此页，不再跳出应用。
 * 顶层没有使用 combine（避免 Kotlin 1.11.0 的 5-flow 限制），只做单 flow 的 map。
 */
class MigrationLogScreen : Screen() {

    companion object {
        // 迁移 Worker 用这个 tag 入队，本页据此读取对应 WorkInfo
        const val MIGRATION_WORK_TAG = "migration_result"
        const val KEY_SUCCESS_COUNT = "migration_success_count"
        const val KEY_FAILED_COUNT = "migration_failed_count"
        const val KEY_FAILED_ENTRIES = "migration_failed_entries"
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<MigrationLogViewModel>()
        val state by viewModel.state.collectAsState()

        Scaffold(
            topBar = {
                AppBar(
                    title = "迁移日志",
                    navigateUp = navigator::pop,
                    scrollBehavior = it,
                )
            },
        ) { contentPadding ->
            MigrationLogContent(
                state = state,
                // 点击失败条目的重试按钮：回调参数为 mangaId，由集成方重新入队迁移
                onRetry = { mangaId -> viewModel.retry(mangaId) },
                contentPadding = contentPadding,
            )
        }
    }
}

/**
 * 日志页状态：统计 + 失败条目；条目格式为「 mangaId|标题|失败原因」。
 */
data class MigrationLogUiState(
    val result: MigrationResultState = MigrationResultState(),
    val failedEntries: List<FailedEntry> = emptyList(),
)

data class FailedEntry(
    val mangaId: Long,
    val title: String,
    val reason: String,
)

@Composable
private fun MigrationLogContent(
    state: MigrationLogUiState,
    onRetry: (Long) -> Unit,
    contentPadding: PaddingValues,
) {
    LazyColumn(contentPadding = contentPadding) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "迁移完成：成功 ${state.result.successCount} 项，失败 ${state.result.failedCount} 项",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.failedEntries.isEmpty()) {
                    Text(
                        text = "没有失败的条目",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            HorizontalDivider()
        }

        itemsIndexed(state.failedEntries) { _, entry ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = entry.reason,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(onClick = { onRetry(entry.mangaId) }) {
                        Text(
                            text = "重试",
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class MigrationLogViewModel(
    context: Context,
) : ViewModel() {

    private val workManager = context.workManager

    /**
     * 从 WorkInfo 读取迁移日志：成功/失败数量与失败条目列表。
     * 只用一个 flow（getWorkInfosFlow），不做顶层 combine。
     */
    val state = workManager
        .getWorkInfosFlow(WorkQuery.fromTags(listOf(MigrationLogScreen.MIGRATION_WORK_TAG)))
        .map { infos ->
            // 取最近一条已结束的迁移任务；没有则给出空状态
            val finished = infos
                .filter { it.state == WorkInfo.State.SUCCEEDED || it.state == WorkInfo.State.FAILED }
                .maxByOrNull { it.outputData.getLong(KEY_FINISHED_AT, 0L) }

            if (finished == null) {
                MigrationLogUiState()
            } else {
                val data = finished.outputData
                val success = data.getInt(MigrationLogScreen.KEY_SUCCESS_COUNT, 0)
                val failed = data.getInt(MigrationLogScreen.KEY_FAILED_COUNT, 0)
                val entries = data.getStringArray(MigrationLogScreen.KEY_FAILED_ENTRIES)
                    .orEmpty()
                    .mapNotNull(::parseFailedEntry)
                MigrationLogUiState(
                    result = MigrationResultState(
                        successCount = success,
                        failedCount = failed,
                        hasResult = true,
                    ),
                    failedEntries = entries,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), MigrationLogUiState())

    /**
     * 重试回调：由集成方接入迁移入队逻辑。
     * 这里只保留可注入的默认实现入口，避免本文件依赖具体的迁移 Repository。
     */
    fun retry(mangaId: Long) {
        // 集成方：在此处调用迁移调度器重新入队该 mangaId，例如 migrationRepository.enqueue(listOf(mangaId))
    }

    companion object {
        private const val KEY_FINISHED_AT = "migration_finished_at"
    }
}

/**
 * 解析「mangaId|标题|失败原因」格式的失败条目。
 */
private fun parseFailedEntry(raw: String): FailedEntry? {
    val parts = raw.split("|", limit = 3)
    if (parts.size != 3) return null
    val mangaId = parts[0].toLongOrNull() ?: return null
    return FailedEntry(mangaId = mangaId, title = parts[1], reason = parts[2])
}

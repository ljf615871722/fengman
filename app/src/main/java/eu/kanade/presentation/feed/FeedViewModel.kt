package eu.kanade.presentation.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingSource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import logcat.logcat
import mihon.domain.upcoming.interactor.GetUpcomingManga
import tachiyomi.core.common.util.lang.SubscriberGate
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.interactor.GetRemoteManga
import tachiyomi.domain.source.service.SourceManager
import kotlinx.coroutines.plus
import kotlin.time.Duration.Companion.seconds

/**
 * 任务 2：Feed tab 的状态容器。
 *
 * 数据源：置顶源的最新更新（各源 Latest 第 1 页）+ 书架待更新预览。
 * 容错：单个源失败（离线、限流、反爬）只跳过该源，不影响其余内容与待更新预览；
 * 不持久化任何用户设置（无 SavedSearch）。
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class FeedViewModel(
    private val getRemoteManga: GetRemoteManga,
    private val sourceManager: SourceManager,
    private val sourcePreferences: SourcePreferences,
    private val getUpcomingManga: GetUpcomingManga,
) : ViewModel() {
    private val subscriberGate = SubscriberGate()

    private val mutableState = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = mutableState
        .stateIn(
            viewModelScope + subscriberGate,
            subscriberGate.whileSubscribed(5.seconds),
            FeedState(),
        )

    // 顶层 combine 最多 5 个 flow（Kotlin 1.11.0 限制），本类不用 combine：
    // 一次异步加载写入单个 StateFlow；加载/刷新走同一个入口。
    fun load() {
        viewModelScope.launch(Dispatchers.IO) {
            mutableState.value = mutableState.value.copy(isLoading = true, error = null)
            val pinned = sourcePreferences.pinnedSources.get()
            val sources = withContext(Dispatchers.IO) { sourceManager.getAll() }
                .filter { "${it.id}" in pinned }
                .sortedBy { it.name }

            // 限制并发，避免触发源站限流
            val semaphore = Semaphore(MAX_CONCURRENT_SOURCES)
            val latest = coroutineScope {
                sources.map { source ->
                    async {
                        semaphore.withPermit {
                            runCatching {
                                val paging = getRemoteManga(source.id, GetRemoteManga.QUERY_LATEST, FilterList())
                                val params = PagingSource.LoadParams.Refresh<Long>(
                                    key = null,
                                    loadSize = LATEST_PER_SOURCE,
                                    placeholdersEnabled = false,
                                )
                                when (val result = paging.load(params)) {
                                    is PagingSource.LoadResult.Page<*, Manga> -> result.data
                                    is PagingSource.LoadResult.Error<*, Manga> -> throw result.throwable
                                    else -> emptyList()
                                }
                            }
                                .onFailure { e ->
                                    if (e !is CancellationException) {
                                        logcat { "Feed: 源 ${source.name} 最新更新加载失败: ${e.message}" }
                                    }
                                }
                                .getOrNull()
                                ?.take(LATEST_PER_SOURCE)
                                ?.map { manga -> FeedItem.Latest(manga = manga, sourceName = source.name) }
                                .orEmpty()
                        }
                    }
                }.awaitAll().flatten()
            }

            // 待更新预览：一次性取快照，失败静默为空（无持久化订阅）
            val updating = runCatching { getUpcomingManga.subscribe(emptyList(), emptyList()).firstOrNull() }
                .getOrNull()
                .orEmpty()
                .take(UPCOMING_PREVIEW_COUNT)
                .map { FeedItem.Updating(it) }

            mutableState.value = FeedState(
                latest = latest,
                updating = updating,
                isLoading = false,
                error = null,
                hasPinnedSources = sources.isNotEmpty(),
            )
        }
    }

    private companion object {
        const val MAX_CONCURRENT_SOURCES = 3
        const val LATEST_PER_SOURCE = 6
        const val UPCOMING_PREVIEW_COUNT = 6
    }
}

/** Feed 页面单条内容：置顶源最新更新或待更新预览。 */
sealed interface FeedItem {
    data class Latest(val manga: Manga, val sourceName: String) : FeedItem
    data class Updating(val manga: Manga) : FeedItem
}

/** Feed 页面状态。 */
data class FeedState(
    val latest: List<FeedItem.Latest> = emptyList(),
    val updating: List<FeedItem.Updating> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val hasPinnedSources: Boolean = true,
)

package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.stickyHeader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import eu.kanade.tachiyomi.ui.library.LibraryGroup
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import kotlin.time.Duration.Companion.seconds

/**
 * 动态分组长列表视图：所有分组在一个可滚动列表里，分组头吸顶、可折叠，
 * 并可悬浮 hopper 快速跳转。原 [LibraryContent] 的公开签名保持不变。
 *
 * 注意：CategoryHopper / HopperJumpSheet / GroupHeaderRow 由另一个模块提供，
 * 这里只用 String/Int/Boolean 基本类型接线，不依赖其内部结构。
 */
@Composable
fun LibraryDynamicContent(
    groups: List<LibraryGroup>,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    currentGroupIndex: Int,
    hopperPosition: HopperPosition,
    onToggleGroupCollapsed: (String) -> Unit,
    onSortGroup: (String) -> Unit,
    onRefreshGroup: (String) -> Unit,
    onRefresh: suspend () -> Boolean,
    onCurrentGroupIndexChanged: (Int) -> Unit,
    onOpenHopperSettings: () -> Unit,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryGroup, LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryGroup, LibraryManga) -> Unit,
    onGlobalSearchClicked: () -> Unit,
    getItemsForGroup: (LibraryGroup) -> List<LibraryItem>,
    getItemCountForGroup: (LibraryGroup) -> Int?,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }
    var showJumpSheet by remember { mutableStateOf(false) }

    val groupLabels = groups.map { it.label }
    val safeIndex = currentGroupIndex.coerceIn(0, groups.lastIndex.coerceAtLeast(0))

    // 索引变化时滚到对应分组（hopper 跳转 / 外部切维度均走这里）。
    LaunchedEffect(safeIndex, groups) {
        if (groups.isEmpty()) return@LaunchedEffect
        val firstVisible = listState.firstVisibleItemIndex
        val headerIndex = groupHeaderIndex(groups, safeIndex, collapsedGroups, searchQuery)
        if (firstVisible != headerIndex) {
            listState.animateScrollToItem(headerIndex)
        }
        onCurrentGroupIndexChanged(safeIndex)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PullRefresh(
            refreshing = isRefreshing,
            enabled = selection.isEmpty(),
            onRefresh = {
                scope.launch {
                    if (!onRefresh()) return@launch
                    isRefreshing = true
                    delay(1.seconds)
                    isRefreshing = false
                }
            },
        ) {
            FastScrollLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = contentPadding.calculateTopPadding(),
                    bottom = contentPadding.calculateBottomPadding(),
                    start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                    end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
                ),
            ) {
                if (!searchQuery.isNullOrEmpty()) {
                    item {
                        GlobalSearchItem(
                            modifier = Modifier.fillMaxWidth(),
                            searchQuery = searchQuery,
                            onClick = onGlobalSearchClicked,
                        )
                    }
                }

                groups.forEachIndexed { index, group ->
                    stickyHeaderGroup(key = "header:${group.key}") {
                        GroupHeaderRow(
                            label = group.label,
                            count = getItemCountForGroup(group) ?: group.items.size,
                            isDynamic = group.isDynamic,
                            collapsed = group.key in collapsedGroups,
                            onToggleCollapse = { onToggleGroupCollapsed(group.key) },
                            onSort = { onSortGroup(group.key) },
                            onRefresh = { onRefreshGroup(group.key) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (group.key !in collapsedGroups) {
                        val items = getItemsForGroup(group)
                        items(
                            items = items,
                            key = { "item:${group.key}:${it.id}" },
                            contentType = { "library_list_item" },
                        ) { libraryItem ->
                            val manga = libraryItem.libraryManga.manga
                            MangaListItem(
                                isSelected = manga.id in selection,
                                title = manga.title,
                                coverData = tachiyomi.domain.manga.model.MangaCover(
                                    mangaId = manga.id,
                                    sourceId = manga.source,
                                    isMangaFavorite = manga.favorite,
                                    url = manga.thumbnailUrl,
                                    lastModified = manga.coverLastModified,
                                ),
                                badge = {
                                    DownloadsBadge(count = libraryItem.badges.downloadCount)
                                    UnreadBadge(count = libraryItem.badges.unreadCount)
                                    LanguageBadge(
                                        isLocal = libraryItem.badges.isLocal,
                                        sourceLanguage = libraryItem.badges.sourceLanguage,
                                    )
                                    LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
                                },
                                onLongClick = { onToggleRangeSelection(group, libraryItem.libraryManga) },
                                onClick = {
                                    if (selection.isNotEmpty()) {
                                        onToggleSelection(group, libraryItem.libraryManga)
                                    } else {
                                        onClickManga(manga.id)
                                    }
                                },
                                onClickContinueReading = if (onContinueReadingClicked != null && libraryItem.unreadCount > 0) {
                                    { onContinueReadingClicked(libraryItem.libraryManga) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }

        if (groups.isNotEmpty()) {
            CategoryHopper(
                groups = groupLabels,
                currentIndex = safeIndex,
                onJumpTo = { target -> onCurrentGroupIndexChanged(target.coerceIn(0, groups.lastIndex)) },
                onJumpNext = {
                    onCurrentGroupIndexChanged((safeIndex + 1).coerceAtMost(groups.lastIndex))
                },
                onJumpPrevious = {
                    onCurrentGroupIndexChanged((safeIndex - 1).coerceAtLeast(0))
                },
                onOpenJumpDialog = { showJumpSheet = true },
                onOpenSettings = onOpenHopperSettings,
                modifier = Modifier.align(
                    when (hopperPosition) {
                        HopperPosition.LEFT -> Alignment.CenterStart
                        HopperPosition.CENTER -> Alignment.Center
                        HopperPosition.RIGHT -> Alignment.CenterEnd
                    },
                ),
                position = hopperPosition,
            )
        }

        if (showJumpSheet) {
            HopperJumpSheet(
                groups = groupLabels,
                currentIndex = safeIndex,
                onJumpTo = { target ->
                    showJumpSheet = false
                    onCurrentGroupIndexChanged(target.coerceIn(0, groups.lastIndex))
                },
                onDismiss = { showJumpSheet = false },
            )
        }
    }
}

/**
 * 分组头吸顶。FastScrollLazyColumn 的 content lambda 是自定义 LazyListScope，
 * 这里统一走原生 stickyHeader 的扩展兼容写法。
 */
private fun LazyListScope.stickyHeaderGroup(
    key: String,
    content: @Composable () -> Unit,
) {
    stickyHeader(key = key) {
        content()
    }
}

/** 计算某个分组头在 LazyColumn 中的绝对索引（含全局搜索项）。 */
private fun groupHeaderIndex(
    groups: List<LibraryGroup>,
    index: Int,
    collapsedGroups: Set<String>,
    searchQuery: String?,
): Int {
    var absolute = 0
    if (!searchQuery.isNullOrEmpty()) absolute += 1 // 全局搜索项占位
    for (i in 0 until index) {
        absolute += 1 // 该组 sticky header
        if (groups[i].key !in collapsedGroups) {
            absolute += groups[i].items.size
        }
    }
    return absolute
}


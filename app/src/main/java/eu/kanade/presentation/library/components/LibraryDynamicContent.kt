package eu.kanade.presentation.library.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.tachiyomi.ui.library.LibraryGroup
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.presentation.core.components.FastScrollLazyColumn
import tachiyomi.presentation.core.components.material.PullRefresh
import kotlin.time.Duration.Companion.seconds

/**
 * 动态分组长列表视图：所有分组在一个可滚动列表里，分组头吸顶、可折叠。
 * 与 [LibraryContent] 一样支持四种显示模式（列表 / 紧凑网格 / 封面网格 / 松散网格）。
 */
@Composable
fun LibraryDynamicContent(
    groups: List<LibraryGroup>,
    collapsedGroups: Set<String>,
    searchQuery: String?,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    currentGroupIndex: Int,
    listState: LazyListState,
    hasRestoredPosition: Boolean,
    onPositionRestored: () -> Unit,
    onToggleGroupCollapsed: (String) -> Unit,
    onSortGroup: (String) -> Unit,
    onRefreshGroup: (String) -> Unit,
    onRefresh: suspend () -> Boolean,
    onCurrentGroupIndexChanged: (Int) -> Unit,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryGroup, LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryGroup, LibraryManga) -> Unit,
    onGlobalSearchClicked: () -> Unit,
    getItemsForGroup: (LibraryGroup) -> List<LibraryItem>,
    getItemCountForGroup: (LibraryGroup) -> Int?,
    getDisplayMode: () -> PreferenceMutableState<LibraryDisplayMode>,
    getColumnsForOrientation: (Boolean) -> PreferenceMutableState<Int>,
    // J2K 同款：按标签精确过滤后未见匹配时的空态与返回（带默认值兼容旧调用）。
    tagGroupNotFound: Boolean = false,
    onClearTagGroupJump: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    // 必须 remember：getDisplayMode() 每次调用都会 new 一个 PreferenceMutableState
    // 并注册一条 changes() 订阅。不缓存会让 state 实例在重组间漂移、订阅丢失，
    // 导致切换「松散网格 / 封面网格」后偏好已变但排版不刷新。
    val displayMode by remember { getDisplayMode() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns by if (displayMode != LibraryDisplayMode.List) {
        // 照 LibraryPager.kt:69-77 的范式：仅非列表模式读取列数偏好
        remember(isLandscape) { getColumnsForOrientation(isLandscape) }
    } else {
        remember { androidx.compose.runtime.mutableIntStateOf(0) }
    }

    val safeIndex = currentGroupIndex.coerceIn(0, groups.lastIndex.coerceAtLeast(0))

    // 上一次的 safeIndex：用来区分「页面重建」和「用户切分类」。
    // LaunchedEffect 在首次组合时也会跑一次——从详情页回来时页面会重建，
    // 那次绝不能滚动，位置由 listState（已提升到 ViewModel）保持。
    // V4.6.7 只修了 key，没拦住重建这次，所以 bug 还在。
    var prevSafeIndex by remember { mutableIntStateOf(-1) }

    LaunchedEffect(safeIndex) {
        if (groups.isEmpty()) return@LaunchedEffect
        val headerIndex = groupHeaderIndex(groups, safeIndex, collapsedGroups, searchQuery, displayMode, columns)
        // 先落标记再滚动：animateScrollToItem 是挂起调用，中途被取消
        // （比如用户还没等定位完就点进详情页）也不能让返回时再滚一次。
        // （DeepSeek review 2026-12-04：原来标记写在动画之后，取消就丢了。）
        val shouldScroll: Boolean
        if (prevSafeIndex == -1) {
            // 首次组合：只有 ViewModel 也是首次（刚进书架）时才定位到上次的分类；
            // 从详情页回来重建时不滚动。
            shouldScroll = !hasRestoredPosition
            prevSafeIndex = safeIndex
            onPositionRestored()
        } else {
            // 用户切换分类：滚到对应分组 header。
            shouldScroll = prevSafeIndex != safeIndex
            prevSafeIndex = safeIndex
        }
        if (shouldScroll && listState.firstVisibleItemIndex != headerIndex) {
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
                // J2K 同款：按标签过滤后没有匹配漫画时显示专门空态，跳过分组渲染。
                if (tagGroupNotFound) {
                    item(key = "tag_group_not_found") {
                        TagGroupNotFoundBanner(
                            onBack = onClearTagGroupJump,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    return@FastScrollLazyColumn
                }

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
                        when (displayMode) {
                            LibraryDisplayMode.List -> {
                                items(
                                    items = items,
                                    key = { "item:${group.key}:${it.id}" },
                                    contentType = { "library_list_item" },
                                ) { libraryItem ->
                                    LibraryListMangaItem(
                                        libraryItem = libraryItem,
                                        selection = selection,
                                        onClickManga = onClickManga,
                                        onContinueReadingClicked = onContinueReadingClicked,
                                        onToggleSelection = { onToggleSelection(group, it) },
                                        onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                    )
                                }
                            }
                            LibraryDisplayMode.CompactGrid, LibraryDisplayMode.CoverOnlyGrid -> {
                                val count = if (columns == 0) 3 else columns.coerceAtLeast(1)
                                val showTitle = displayMode is LibraryDisplayMode.CompactGrid
                                chunked(items, count).forEachIndexed { rowIndex, row ->
                                    item(key = "grid:${group.key}:$rowIndex") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp),
                                        ) {
                                            row.forEach { libraryItem ->
                                                Box(modifier = Modifier.weight(1f).padding(4.dp)) {
                                                    LibraryGridMangaItem(
                                                        libraryItem = libraryItem,
                                                        showTitle = showTitle,
                                                        comfortable = false,
                                                        selection = selection,
                                                        onClickManga = onClickManga,
                                                        onContinueReadingClicked = onContinueReadingClicked,
                                                        onToggleSelection = { onToggleSelection(group, it) },
                                                        onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                                    )
                                                }
                                            }
                                            // 不满一行补空占位格，避免末尾单个封面被 weight 撑满整行
                                            repeat(count - row.size) {
                                                Box(modifier = Modifier.weight(1f).padding(4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            LibraryDisplayMode.ComfortableGrid -> {
                                val count = if (columns == 0) 3 else columns.coerceAtLeast(1)
                                chunked(items, count).forEachIndexed { rowIndex, row ->
                                    item(key = "grid:${group.key}:$rowIndex") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp),
                                        ) {
                                            row.forEach { libraryItem ->
                                                Box(modifier = Modifier.weight(1f).padding(4.dp)) {
                                                    LibraryGridMangaItem(
                                                        libraryItem = libraryItem,
                                                        showTitle = true,
                                                        comfortable = true,
                                                        selection = selection,
                                                        onClickManga = onClickManga,
                                                        onContinueReadingClicked = onContinueReadingClicked,
                                                        onToggleSelection = { onToggleSelection(group, it) },
                                                        onToggleRangeSelection = { onToggleRangeSelection(group, it) },
                                                    )
                                                }
                                            }
                                            // 不满一行补空占位格，避免末尾单个封面被 weight 撑满整行
                                            repeat(count - row.size) {
                                                Box(modifier = Modifier.weight(1f).padding(4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单个列表条目，复用 LibraryContent 同款 MangaListItem 与角标。 */
@Composable
private fun LibraryListMangaItem(
    libraryItem: LibraryItem,
    selection: Set<Long>,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryManga) -> Unit,
) {
    val manga = libraryItem.libraryManga.manga
    MangaListItem(
        isSelected = manga.id in selection,
        title = manga.title,
        coverData = manga.asMangaCover(),
        badge = {
            DownloadsBadge(count = libraryItem.badges.downloadCount)
            UnreadBadge(count = libraryItem.badges.unreadCount)
            LanguageBadge(
                isLocal = libraryItem.badges.isLocal,
                sourceLanguage = libraryItem.badges.sourceLanguage,
            )
            LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
        },
        onLongClick = { onToggleRangeSelection(libraryItem.libraryManga) },
        onClick = {
            if (selection.isNotEmpty()) {
                onToggleSelection(libraryItem.libraryManga)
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

/** 单个网格条目，紧凑/封面网格用 MangaCompactGridItem，松散网格用 MangaComfortableGridItem。 */
@Composable
private fun LibraryGridMangaItem(
    libraryItem: LibraryItem,
    showTitle: Boolean,
    comfortable: Boolean,
    selection: Set<Long>,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (LibraryManga) -> Unit,
    onToggleRangeSelection: (LibraryManga) -> Unit,
) {
    val manga = libraryItem.libraryManga.manga
    val coverData = manga.asMangaCover()
    val badgesStart: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        DownloadsBadge(count = libraryItem.badges.downloadCount)
        UnreadBadge(count = libraryItem.badges.unreadCount)
    }
    val badgesEnd: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        LanguageBadge(
            isLocal = libraryItem.badges.isLocal,
            sourceLanguage = libraryItem.badges.sourceLanguage,
        )
        LastUpdatedBadge(epochMillis = libraryItem.badges.lastUpdated)
    }
    val click = {
        if (selection.isNotEmpty()) {
            onToggleSelection(libraryItem.libraryManga)
        } else {
            onClickManga(manga.id)
        }
    }
    val longClick = { onToggleRangeSelection(libraryItem.libraryManga) }
    val continueReading = if (onContinueReadingClicked != null && libraryItem.unreadCount > 0) {
        { onContinueReadingClicked(libraryItem.libraryManga) }
    } else {
        null
    }

    if (comfortable) {
        MangaComfortableGridItem(
            isSelected = manga.id in selection,
            title = manga.title,
            coverData = coverData,
            coverBadgeStart = badgesStart,
            coverBadgeEnd = badgesEnd,
            onLongClick = longClick,
            onClick = click,
            onClickContinueReading = continueReading,
        )
    } else {
        MangaCompactGridItem(
            isSelected = manga.id in selection,
            title = manga.title.takeIf { showTitle },
            coverData = coverData,
            coverBadgeStart = badgesStart,
            coverBadgeEnd = badgesEnd,
            onLongClick = longClick,
            onClick = click,
            onClickContinueReading = continueReading,
        )
    }
}

private fun <T> chunked(items: List<T>, size: Int): List<List<T>> =
    items.chunked(size.coerceAtLeast(1))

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
    displayMode: LibraryDisplayMode,
    columns: Int,
): Int {
    var absolute = 0
    if (!searchQuery.isNullOrEmpty()) absolute += 1 // 全局搜索项占位
    val perRow = if (displayMode == LibraryDisplayMode.List) 1 else (if (columns == 0) 3 else columns.coerceAtLeast(1))
    for (i in 0 until index) {
        absolute += 1 // 该组 sticky header
        if (groups[i].key !in collapsedGroups) {
            val count = groups[i].items.size
            absolute += if (perRow == 1) count else (count + perRow - 1) / perRow
        }
    }
    return absolute
}

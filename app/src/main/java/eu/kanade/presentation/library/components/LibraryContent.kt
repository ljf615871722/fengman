package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.presentation.core.components.material.PullRefresh
import kotlin.time.Duration.Companion.seconds

@Composable
fun LibraryContent(
    categories: List<Category>,
    searchQuery: String?,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    currentPage: Int,
    hasActiveFilters: Boolean,
    showPageTabs: Boolean,
    onChangeCurrentPage: (Int) -> Unit,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: ((LibraryManga) -> Unit)?,
    onToggleSelection: (Category, LibraryManga) -> Unit,
    onToggleRangeSelection: (Category, LibraryManga) -> Unit,
    onRefresh: suspend () -> Boolean,
    onGlobalSearchClicked: () -> Unit,
    getItemCountForCategory: (Category) -> Int?,
    getDisplayMode: (Int) -> PreferenceMutableState<LibraryDisplayMode>,
    getColumnsForOrientation: (Boolean) -> PreferenceMutableState<Int>,
    getItemsForCategory: (Category) -> List<LibraryItem>,
    // 以下为新增的可选参数：默认关闭，不改变现有调用方行为
    enableDragSort: Boolean = false,
    onReorder: ((Int, Int) -> Unit)? = null,
    // J2K 同款：跳标签分组未找到时的空态与返回（带默认值兼容旧调用）。
    tagGroupNotFound: Boolean = false,
    onClearTagGroupJump: () -> Unit = {},
    // V4.6.22: 空态返回到详情页的书（有来处漫画时）；没来处时仍只清筛选。
    tagReturnMangaTitle: String? = null,
    onReturnToManga: (() -> Unit)? = null,
    // V4.6.19：从详情页标签跳进来时，切到与标签同名的分类页。
    pendingTagGroupJump: String? = null,
    onTagGroupJumpConsumed: () -> Unit = {},
) {
    Column(
        modifier = Modifier.padding(
            top = contentPadding.calculateTopPadding(),
            start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
            end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
        ),
    ) {
        val pagerState = rememberPagerState(currentPage) { categories.size }

        val scope = rememberCoroutineScope()
        var isRefreshing by remember(pagerState.currentPage) { mutableStateOf(false) }
        // Fork (personal use, V2): "全部分组" quick-jump dialog state.
        var showCategoryJump by remember { mutableStateOf(false) }

        // 拖拽排序状态：from 为拖动开始时的目标索引，to 为当前估算索引。
        var dragFrom by remember { mutableIntStateOf(-1) }
        var dragTo by remember { mutableIntStateOf(-1) }

        if (showPageTabs && categories.isNotEmpty() && (categories.size > 1 || !categories.first().isSystemCategory)) {
            LaunchedEffect(categories) {
                if (categories.size <= pagerState.currentPage) {
                    pagerState.scrollToPage(categories.size - 1)
                }
            }
            LibraryTabs(
                categories = categories,
                pagerState = pagerState,
                getItemCountForCategory = getItemCountForCategory,
                onTabItemClick = { target ->
                    scope.launch {
                        // Fork V3.6: jumping across many categories used to
                        // animate through every intermediate page, composing
                        // each cover grid on the way (0 -> 20 = 20 grids) and
                        // causing heavy jank. Jump instantly when the distance
                        // is more than one page; keep the animation for neighbours.
                        if (kotlin.math.abs(target - pagerState.currentPage) > 1) {
                            pagerState.scrollToPage(target)
                        } else {
                            pagerState.animateScrollToPage(target)
                        }
                    }
                },
                onShowAllCategories = { showCategoryJump = true },
            )
        }

        if (showCategoryJump) {
            CategoryJumpDialog(
                categories = categories,
                getItemCountForCategory = getItemCountForCategory,
                onDismissRequest = { showCategoryJump = false },
                onCategorySelected = { index ->
                    showCategoryJump = false
                    scope.launch {
                        // Same V3.6 fix: distant jumps go instantly to avoid
                        // composing every intermediate cover grid.
                        if (kotlin.math.abs(index - pagerState.currentPage) > 1) {
                            pagerState.scrollToPage(index)
                        } else {
                            pagerState.animateScrollToPage(index)
                        }
                    }
                },
            )
        }

        // V4.6.19：标签跳分组（分页视图）——切到与标签同名的分类页；没有同名分类就不切。
        // 同长列表：先验全部的分页面都带该标签，验不过说明还是过滤前的数据，等下一轮。
        LaunchedEffect(pendingTagGroupJump, categories) {
            val target = pendingTagGroupJump?.trim().takeIf { !it.isNullOrEmpty() } ?: return@LaunchedEffect
            val categoriesReady = categories.all { category ->
                getItemsForCategory(category).all { item ->
                    item.libraryManga.manga.genre?.any { it.equals(target, ignoreCase = true) } == true
                }
            }
            if (!categoriesReady) return@LaunchedEffect
            val targetIndex = categories.indexOfFirst { it.name.trim().equals(target, ignoreCase = true) }
            if (targetIndex < 0) {
                // 没同名分类就不切；但 categories 为空且不是“确实没找到”时是数据还没到，
                // 等下一轮，免得冷启动时把待跳标记提前消费掉。
                if (categories.isNotEmpty() || tagGroupNotFound) {
                    onTagGroupJumpConsumed()
                }
                return@LaunchedEffect
            }
            if (targetIndex != pagerState.currentPage) {
                if (kotlin.math.abs(targetIndex - pagerState.currentPage) > 1) {
                    pagerState.scrollToPage(targetIndex)
                } else {
                    pagerState.animateScrollToPage(targetIndex)
                }
            }
            onTagGroupJumpConsumed()
        }

        // J2K 同款：跳标签分组未找到时显示专门空态并跳过 pager。
        if (tagGroupNotFound) {
            TagGroupNotFoundBanner(
                onBack = onClearTagGroupJump,
                returnMangaTitle = tagReturnMangaTitle,
                onReturnToManga = onReturnToManga,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
        Box(modifier = Modifier.fillMaxSize()) {
            PullRefresh(
                refreshing = isRefreshing,
                enabled = selection.isEmpty(),
                onRefresh = {
                    scope.launch {
                        if (!onRefresh()) return@launch
                        // Fake refresh status but hide it after a second as it's a long running task
                        isRefreshing = true
                        delay(1.seconds)
                        isRefreshing = false
                    }
                },
            ) {
                LibraryPager(
                    state = pagerState,
                    contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                    hasActiveFilters = hasActiveFilters,
                    selection = selection,
                    searchQuery = searchQuery,
                    onGlobalSearchClicked = onGlobalSearchClicked,
                    getCategoryForPage = { page -> categories[page] },
                    getDisplayMode = getDisplayMode,
                    getColumnsForOrientation = getColumnsForOrientation,
                    getItemsForCategory = getItemsForCategory,
                    onClickManga = { category, manga ->
                        if (selection.isNotEmpty()) {
                            onToggleSelection(category, manga)
                        } else {
                            onClickManga(manga.manga.id)
                        }
                    },
                    onLongClickManga = onToggleRangeSelection,
                    onClickContinueReading = onContinueReadingClicked,
                )
            }

            // 拖拽手柄仅在开启手排、提供回调、非多选模式下叠加；
            // 默认关闭时完全不渲染，不影响既有行为，也不与 LazyGrid 滚动/多选手势冲突。
            if (enableDragSort && onReorder != null && selection.isEmpty()) {
                val page = pagerState.currentPage.coerceIn(0, categories.lastIndex.coerceAtLeast(0))
                val itemCount = categories.getOrNull(page)?.let(getItemCountForCategory) ?: 0
                // 在组合期读取当前像素密度，供拖动回调把 dp 步长换算成 px。
                val density = LocalDensity.current.density
                if (itemCount > 0) {
                    LibraryDragHandle(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = contentPadding.calculateEndPadding(LocalLayoutDirection.current) + 8.dp),
                        onDragStart = {
                            // 拖动开始时记录当前可见页的首项作为 from 索引；
                            // 调用方如需精确到某一项，可在自己的条目上叠加手柄并传入具体索引。
                            dragFrom = 0
                            dragTo = 0
                        },
                        onDrag = { _, dy ->
                            // 以每条目约 72dp 为步长把竖直位移换算为目标索引，并夹在合法范围内。
                            val stepPx = 72f * density
                            val delta = (dy / stepPx).toInt()
                            dragTo = (dragFrom + delta).coerceIn(0, itemCount - 1)
                        },
                        onDragEnd = {
                            if (dragFrom >= 0 && dragTo >= 0 && dragFrom != dragTo) {
                                onReorder(dragFrom, dragTo)
                            }
                            dragFrom = -1
                            dragTo = -1
                        },
                    )
                }
            }
        }
        } // if (tagGroupNotFound) else

        LaunchedEffect(pagerState.currentPage) {
            onChangeCurrentPage(pagerState.currentPage)
        }
    }
}

/**
 * J2K 同款：按标签精确过滤但未找到匹配漫画时的空态提示与一键返回。
 * 与 [LibraryDynamicContent] 共用语义，颜色全部走 colorScheme。
 * V4.6.22: 有来处漫画时按钮回那本书（与顶部置顶条 / 系统返回一致），没来处时才回书架。
 */
@Composable
internal fun TagGroupNotFoundBanner(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    returnMangaTitle: String? = null,
    onReturnToManga: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "未找到匹配当前筛选的内容",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "书架里没有带这个标签的漫画",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        // V4.6.22: 有来处漫画时回那本书（与顶部置顶条 / 系统返回一致），没来处时才回书架。
        val hasReturnManga = returnMangaTitle != null && onReturnToManga != null
        TextButton(
            onClick = {
                if (hasReturnManga) {
                    onReturnToManga?.invoke()
                } else {
                    onBack()
                }
            },
            modifier = Modifier.padding(top = 12.dp),
        ) {
            Text(
                text = if (hasReturnManga) "返回《$returnMangaTitle》" else "返回书架",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

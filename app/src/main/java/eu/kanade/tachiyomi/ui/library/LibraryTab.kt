package eu.kanade.tachiyomi.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.core.preference.asState
import eu.kanade.presentation.category.components.CategoryRenameDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.library.DeleteLibraryMangaDialog
import eu.kanade.presentation.library.LibrarySettingsDialog
import eu.kanade.presentation.library.components.AuthorGridContent
import eu.kanade.presentation.library.components.CategoryPickerEntry
import eu.kanade.presentation.library.components.CategoryPickerSheet
import eu.kanade.presentation.library.components.GroupFilterDialog
import eu.kanade.presentation.library.components.GroupSortDialog
import eu.kanade.presentation.library.components.LibraryContent
import eu.kanade.presentation.library.components.LibraryDynamicContent
import eu.kanade.presentation.library.components.LibraryGlobalSearchSheet
import eu.kanade.presentation.library.components.SingleColumnListContent
import eu.kanade.presentation.library.components.LibraryToolbar
import eu.kanade.presentation.library.components.containsKana
import eu.kanade.presentation.library.components.toRomaji

import eu.kanade.presentation.manga.components.LibraryBottomActionMenu
import eu.kanade.presentation.more.onboarding.GETTING_STARTED_URL
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.library.LibraryUpdateWorker
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.home.BottomBarReservePadding
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import mihon.feature.migration.config.MigrationConfigScreen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.Help
import mihon.icons.materialsymbols.rounded.Close
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.EmptyScreenAction
import tachiyomi.presentation.core.screens.LoadingScreen
import tachiyomi.presentation.core.util.plus
import tachiyomi.source.local.isLocal

/** 从详情页标签跳书架的请求：标签 + 来处漫画（返回按钮用，可空）。 */
data class TagGroupJump(
    val tag: String,
    val mangaId: Long? = null,
    val mangaTitle: String? = null,
    // V4.6.27：来处图源 id——“返回《xxx》”要把图源列表页也恢复回来，
    // 否则详情页的上一级是书架，再点返回到不了图源。
    val sourceId: Long? = null,
)

data object LibraryTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.animated_library)
            return TabOptions(
                index = 0u,
                title = stringResource(MR.strings.label_library),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        requestOpenSettingsSheet()
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabNavigator = LocalTabNavigator.current
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current

        val viewModel = metroViewModel<LibraryViewModel>()
        val settingsViewModel = metroViewModel<LibrarySettingsViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()

        // V4.6.22: 回到详情页的书——顶部置顶条、空态按钮、系统返回共用同一份逻辑；
        // 没来处漫画时只清筛选。
        // V4.6.27：只推详情页不够——“搜索书架”那步把图源列表页也弹掉了，详情页的
        // 上一级会变成书架，再点返回到不了图源。有来处图源时先把图源列表页推回来，
        // 栈恢复成 [书架 → 图源列表 → 详情]，返回才一路对得上。
        val onReturnToManga = {
            val mangaId = state.tagReturnMangaId
            val sourceId = state.tagReturnMangaSourceId
            viewModel.clearTagGroupJump()
            if (mangaId != null) {
                if (sourceId != null) {
                    navigator.push(BrowseSourceScreen(sourceId, null))
                }
                navigator.push(MangaScreen(mangaId))
            }
        }

        val snackbarHostState = remember { SnackbarHostState() }

        // P0: 分组选择器弹层开关 + 置顶/最近分组 id（ViewModel 的 StateFlow 缓存）。
        var showCategoryPicker by remember { mutableStateOf(false) }
        val pinnedCategoryIds by viewModel.pinnedCategoryIds.collectAsStateWithLifecycle()
        val recentCategoryIds by viewModel.recentCategoryIds.collectAsStateWithLifecycle()

        // P1: 全局搜索弹层、组内筛选弹层、组内筛选与别名查询状态；作者网格开关（持久化）。
        var showGlobalSearch by remember { mutableStateOf(false) }
        var showGroupFilter by remember { mutableStateOf(false) }
        val globalSearchViewModel = metroViewModel<LibraryGlobalSearchViewModel>()
        val groupFilter by viewModel.groupFilter.collectAsStateWithLifecycle()
        val aliasLookupState by viewModel.aliasLookupState.collectAsStateWithLifecycle()
        val isAuthorGridView by settingsViewModel.libraryPreferences.authorGridView.asState(scope)
        // P3: 单列视图开关（持久化；与作者网格互斥，切换在显示设置里）。
        val isSingleColumnView by settingsViewModel.libraryPreferences.singleColumnListView.asState(scope)
        // 一键展开/折叠全部分组：只在能折叠分组的视图里显示（合并一列 + P3 单列）。
        val showAllCategoriesInOneList by settingsViewModel.libraryPreferences.showAllCategoriesInOneList.asState(scope)
        val showToggleAllGroups = isSingleColumnView || (!isAuthorGridView && showAllCategoriesInOneList)
        LaunchedEffect(showGlobalSearch) {
            if (showGlobalSearch) globalSearchViewModel.setQuery("")
        }

        val onClickRefresh: suspend (Category?) -> Boolean = { category ->
            val started = LibraryUpdateWorker.startNow(context.workManager, category)
            scope.launch {
                val msgRes = when {
                    !started -> MR.strings.update_already_running
                    category != null -> MR.strings.updating_category
                    else -> MR.strings.updating_library
                }
                snackbarHostState.showSnackbar(context.stringResource(msgRes))
            }
            started
        }

        Scaffold(
            topBar = { scrollBehavior ->
                val title = state.getToolbarTitle(
                    defaultTitle = stringResource(MR.strings.label_library),
                    defaultCategoryTitle = stringResource(MR.strings.label_default),
                    page = state.coercedActiveCategoryIndex,
                )
                LibraryToolbar(
                    hasActiveFilters = state.hasActiveFilters,
                    selectedCount = state.selection.size,
                    title = title,
                    // P0: 点书架顶栏分组名打开分组选择器。
                    onClickTitle = { showCategoryPicker = true },
                    onClickUnselectAll = viewModel::clearSelection,
                    onClickSelectAll = viewModel::selectAll,
                    onClickInvertSelection = viewModel::invertSelection,
                    onClickFilter = viewModel::showSettingsDialog,
                    onClickRefresh = { scope.launch { onClickRefresh(state.activeCategory) } },
                    onClickGlobalUpdate = { scope.launch { onClickRefresh(null) } },
                    onClickOpenRandomManga = {
                        scope.launch {
                            val randomItem = viewModel.getRandomLibraryItemForCurrentCategory()
                            if (randomItem != null) {
                                navigator.push(MangaScreen(randomItem.libraryManga.manga.id))
                            } else {
                                snackbarHostState.showSnackbar(
                                    context.stringResource(MR.strings.information_no_entries_found),
                                )
                            }
                        }
                    },
                    // Fork V4.6.11：原来的更多页，改名设置，从书架右上角 ⋮ 菜单进。
                    onClickSettings = { tabNavigator.current = MoreTab },
                    searchQuery = state.searchQuery,
                    onSearchQueryChange = viewModel::search,
                    // Fork V4.6.21：轮换搜索提示（书架真实数据随机挑，空时回落默认提示）。
                    searchHint = state.searchHint,
                    // P1: 全局搜索入口。
                    onClickGlobalSearch = { showGlobalSearch = true },
                    // P1: 网格视图开着时不显示组内筛选入口（网格不受筛选影响）。
                    // P3: 单列视图同样不显示（单列是全部分组总览，组内筛选只对当前分组生效）。
                    onClickGroupFilter = if (isAuthorGridView || isSingleColumnView) null else ({ showGroupFilter = true }),
                    // 一键展开/折叠全部：有折叠的就展开全部，全展开了就折叠全部。
                    onClickToggleAllGroups = if (showToggleAllGroups) {
                        { viewModel.setAllGroupsCollapsed(state.collapsedGroups.isEmpty()) }
                    } else {
                        null
                    },
                    hasCollapsedGroups = state.collapsedGroups.isNotEmpty(),
                    // For scroll overlay when no tab
                    scrollBehavior = scrollBehavior.takeIf { !state.showCategoryTabs },
                )
            },
            bottomBar = {
                LibraryBottomActionMenu(
                    visible = state.selectionMode,
                    onChangeCategoryClicked = viewModel::openChangeCategoryDialog,
                    onMarkAsReadClicked = { viewModel.markReadSelection(true) },
                    onMarkAsUnreadClicked = { viewModel.markReadSelection(false) },
                    onDownloadClicked = viewModel::performDownloadAction
                        .takeIf { state.selectedManga.fastAll { !it.isLocal() } },
                    onDeleteClicked = viewModel::openDeleteMangaDialog,
                    onMigrateClicked = {
                        val selection = state.selection
                        viewModel.clearSelection()
                        navigator.push(MigrationConfigScreen(selection))
                    },
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState, modifier = Modifier.padding(bottom = BottomBarReservePadding)) },
        ) { contentPadding ->
            when {
                state.isLoading -> {
                    LoadingScreen(Modifier.padding(contentPadding))
                }
                state.searchQuery.isNullOrEmpty() && state.tagFilter.isNullOrEmpty() &&
                    !state.hasActiveFilters && state.isLibraryEmpty -> {
                    val handler = LocalUriHandler.current
                    EmptyScreen(
                        stringRes = MR.strings.information_empty_library,
                        modifier = Modifier.padding(contentPadding),
                        actions = listOf(
                            EmptyScreenAction(
                                stringRes = MR.strings.getting_started_guide,
                                icon = MaterialSymbols.AutoMirroredRounded.Help,
                                onClick = { handler.openUri(GETTING_STARTED_URL) },
                            ),
                        ),
                    )
                }
                else -> {
                    // V4.6.19：标签筛选中的置顶条（标签名 + 返回《xxx》 + 清除），叠在列表上方；
                    // 列表顶部多留 56dp，免得第一行被条盖住。
                    val tagBarPadding = if (state.tagFilter != null) PaddingValues(top = 56.dp) else PaddingValues()
                    // P1: 组内筛选条与标签条同款叠加，同样在列表顶部留 56dp。
                    // 网格视图/单列视图开着时筛选条不显示，也不留这 56dp。
                    val groupFilterBarPadding = if (groupFilter != null && !isAuthorGridView && !isSingleColumnView) PaddingValues(top = 56.dp) else PaddingValues()
                    val topBarsPadding = tagBarPadding + groupFilterBarPadding
                    // P2: 动态视图字母轨的排序门——当前分组按标题排时才显示
                    // （currentGroupSort：单组覆盖优先，其次分类自身排序，最后全局偏好）。
                    val dynamicAzIsNameSorted = state.displayedGroups
                        .getOrNull(state.coercedActiveCategoryIndex)
                        ?.let { viewModel.currentGroupSort(it.key).type == LibrarySort.Type.Alphabetical }
                        ?: false
                    Box(modifier = Modifier.fillMaxSize()) {
                    // P1: 相册式作者网格（无搜索/标签筛选时才显示）；否则走原来的分组视图。
                    if (isAuthorGridView && state.searchQuery.isNullOrEmpty() && state.tagFilter.isNullOrEmpty()) {
                        val allLibraryManga by viewModel.allLibraryManga.collectAsStateWithLifecycle()
                        AuthorGridContent(
                            entries = viewModel.getAuthorGridEntries(allLibraryManga),
                            contentPadding = contentPadding + topBarsPadding + PaddingValues(bottom = BottomBarReservePadding),
                            onAuthorClick = { entry ->
                                when {
                                    entry.categoryIds.size == 1 -> viewModel.openCategory(entry.categoryIds.first())
                                    else -> navigator.push(AuthorScreen(entry.name))
                                }
                            },
                        )
                    } else if (isSingleColumnView && state.searchQuery.isNullOrEmpty() && state.tagFilter.isNullOrEmpty()) {
                        // P3: 单列可折叠列表（J2K 单列 MVP）：全部分组一列纵向排，区段头吸顶，
                        // 点头折叠/展开，右侧快滑条按区段头吸附。无搜索/标签筛选时才显示。
                        SingleColumnListContent(
                            categories = state.displayedCategories,
                            collapsedKeys = state.collapsedGroups,
                            selection = state.selection,
                            contentPadding = contentPadding + topBarsPadding + PaddingValues(bottom = BottomBarReservePadding),
                            listState = viewModel.singleColumnListState,
                            onToggleCollapse = viewModel::toggleGroupCollapsed,
                            onRefresh = { onClickRefresh(state.activeCategory) },
                            onClickManga = { navigator.push(MangaScreen(it)) },
                            onContinueReadingClicked = { it: LibraryManga ->
                                scope.launch {
                                    val chapter = viewModel.getNextUnreadChapter(it.manga)
                                    if (chapter != null) {
                                        context.startActivity(
                                            ReaderActivity.newIntent(context, chapter.mangaId, chapter.id),
                                        )
                                    } else {
                                        snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
                                    }
                                }
                                Unit
                            }.takeIf { state.showMangaContinueButton },
                            onToggleSelection = viewModel::toggleSelection,
                            onToggleRangeSelection = { category, manga ->
                                viewModel.toggleRangeSelection(category, manga)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            getItemsForCategory = viewModel::getItemsForCategory,
                            // 长按分组名改名。
                            canRenameGroup = viewModel::canRenameGroup,
                            onRenameGroup = viewModel::openRenameGroupDialog,
                            // 滚动位置记忆：上报区段布局。
                            onLayoutChanged = viewModel::onSingleColumnLayoutChanged,
                        )
                    } else if (state.displayedGroups.isNotEmpty() &&
                        settingsViewModel.libraryPreferences.showAllCategoriesInOneList.get()
                    ) {
                        LibraryDynamicContent(
                            groups = state.displayedGroups,
                            listState = viewModel.libraryListState,
                            collapsedGroups = state.collapsedGroups,
                            searchQuery = state.searchQuery,
                            selection = state.selection,
                            contentPadding = contentPadding + topBarsPadding + PaddingValues(bottom = BottomBarReservePadding),
                            currentGroupIndex = state.coercedActiveCategoryIndex,
                            onToggleGroupCollapsed = viewModel::toggleGroupCollapsed,
                            onRefresh = { onClickRefresh(state.activeCategory) },
                            onCurrentGroupIndexChanged = viewModel::updateActiveCategoryIndex,
                            onClickManga = { navigator.push(MangaScreen(it)) },
                            onContinueReadingClicked = { it: LibraryManga ->
                                scope.launch {
                                    val chapter = viewModel.getNextUnreadChapter(it.manga)
                                    if (chapter != null) {
                                        context.startActivity(
                                            ReaderActivity.newIntent(context, chapter.mangaId, chapter.id),
                                        )
                                    } else {
                                        snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
                                    }
                                }
                                Unit
                            }.takeIf { state.showMangaContinueButton },
                            onToggleSelection = { _: LibraryGroup, manga ->
                                state.activeCategory?.let { viewModel.toggleSelection(it, manga) }
                            },
                            onToggleRangeSelection = { _: LibraryGroup, manga ->
                                state.activeCategory?.let {
                                    viewModel.toggleRangeSelection(it, manga)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onGlobalSearchClicked = {
                                navigator.push(GlobalSearchScreen(viewModel.state.value.searchQuery ?: ""))
                            },
                            getItemsForGroup = { group -> viewModel.getItemsForGroup(group) },
                            getItemCountForGroup = { group -> state.getItemCountForGroup(group) },
                            getDisplayMode = { viewModel.getDisplayMode() },
                            getColumnsForOrientation = { viewModel.getColumnsForOrientation(it) },
                            // J2K 同款：按标签精确过滤后未见匹配时的空态与返回。
                            tagFilter = state.tagFilter,
                            pendingTagGroupJump = state.pendingTagGroupJump,
                            onTagGroupJumpConsumed = viewModel::consumeTagGroupJump,
                            tagGroupNotFound = state.tagGroupNotFound,
                            onClearTagGroupJump = viewModel::clearTagGroupJump,
                            // P2: A–Z 字母轨的排序门（当前分组按标题排时才显示）。
                            isNameSorted = dynamicAzIsNameSorted,
                            tagReturnMangaTitle = state.tagReturnMangaTitle,
                            onReturnToManga = onReturnToManga,
                            // 长按分组名改名。
                            canRenameGroup = viewModel::canRenameGroup,
                            onRenameGroup = viewModel::openRenameGroupDialog,
                            // 滚动位置记忆：上报分组布局。
                            onLayoutChanged = viewModel::onDynamicLayoutChanged,
                        )
                    } else {
                    LibraryContent(
                        categories = state.displayedCategories,
                        searchQuery = state.searchQuery,
                        selection = state.selection,
                        contentPadding = contentPadding + topBarsPadding + PaddingValues(bottom = BottomBarReservePadding),
                        currentPage = state.coercedActiveCategoryIndex,
                        hasActiveFilters = state.hasActiveFilters,
                        showPageTabs = state.showCategoryTabs || !state.searchQuery.isNullOrEmpty(),
                        onChangeCurrentPage = viewModel::updateActiveCategoryIndex,
                        onClickManga = { navigator.push(MangaScreen(it)) },
                        onContinueReadingClicked = { it: LibraryManga ->
                            scope.launch {
                                val chapter = viewModel.getNextUnreadChapter(it.manga)
                                if (chapter != null) {
                                    context.startActivity(
                                        ReaderActivity.newIntent(context, chapter.mangaId, chapter.id),
                                    )
                                } else {
                                    snackbarHostState.showSnackbar(context.stringResource(MR.strings.no_next_chapter))
                                }
                            }
                            Unit
                        }.takeIf { state.showMangaContinueButton },
                        onToggleSelection = viewModel::toggleSelection,
                        onToggleRangeSelection = { category, manga ->
                            viewModel.toggleRangeSelection(category, manga)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onRefresh = { onClickRefresh(state.activeCategory) },
                        onGlobalSearchClicked = {
                            navigator.push(GlobalSearchScreen(viewModel.state.value.searchQuery ?: ""))
                        },
                        getItemCountForCategory = { state.getItemCountForCategory(it) },
                        getDisplayMode = { viewModel.getDisplayMode() },
                        getColumnsForOrientation = { viewModel.getColumnsForOrientation(it) },
                        getItemsForCategory = { viewModel.getItemsForCategory(it) },
                        // 非长列表视图：标签过滤空态由状态条承载。
                        // V4.6.19：标签跳分组（分页视图切到同名分类页）。
                        pendingTagGroupJump = state.pendingTagGroupJump,
                        onTagGroupJumpConsumed = viewModel::consumeTagGroupJump,
                        tagGroupNotFound = state.tagGroupNotFound,
                        onClearTagGroupJump = viewModel::clearTagGroupJump,
                        tagReturnMangaTitle = state.tagReturnMangaTitle,
                        onReturnToManga = onReturnToManga,
                    )
                    }
                    state.tagFilter?.let { tag ->
                        TagFilterBar(
                            tag = tag,
                            returnMangaTitle = state.tagReturnMangaTitle,
                            onReturnToManga = onReturnToManga,
                            onClear = viewModel::clearTagGroupJump,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(
                                    top = contentPadding.calculateTopPadding() + 4.dp,
                                    start = 16.dp,
                                    end = 16.dp,
                                ),
                        )
                    }
                    // P1: 组内筛选条（筛了什么 + 筛后/总数 + × 清除）；标签条在上面时往下错开。
                    // 网格视图/单列视图开着时不显示（都不受筛选影响）。
                    if (!isAuthorGridView && !isSingleColumnView) {
                        groupFilter?.let { filter ->
                            val activeCategory = state.activeCategory
                            GroupFilterBar(
                                filter = filter,
                                filteredCount = activeCategory?.let { viewModel.getItemsForCategory(it).size } ?: 0,
                                totalCount = activeCategory?.let { state.getItemCountForCategory(it) } ?: 0,
                                onClear = { viewModel.setGroupFilter(null) },
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(
                                        top = contentPadding.calculateTopPadding() + 4.dp +
                                            if (state.tagFilter != null) 52.dp else 0.dp,
                                        start = 16.dp,
                                        end = 16.dp,
                                    ),
                            )
                        }
                    }
                    }
                }
            }
        }

        val onDismissRequest = viewModel::closeDialog
        when (val dialog = state.dialog) {
            is LibraryViewModel.Dialog.SettingsSheet -> run {
                LibrarySettingsDialog(
                    onDismissRequest = onDismissRequest,
                    viewModel = settingsViewModel,
                    category = state.activeCategory,
                    // 顶栏整理：作者网格 / 单列视图不看显示模式，那 4 个模式
                    // 在这两个视图里变灰、不可点。
                    isDisplayModeEnabled = !isAuthorGridView && !isSingleColumnView,
                )
            }
            is LibraryViewModel.Dialog.ChangeCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = {
                        viewModel.clearSelection()
                        navigator.push(CategoryScreen())
                    },
                    onConfirm = { include, exclude ->
                        viewModel.clearSelection()
                        viewModel.setMangaCategories(dialog.manga, include, exclude)
                    },
                    onCreateCategory = { name ->
                        viewModel.createCategoryAndAssign(name, dialog.manga)
                    },
                )
            }
            is LibraryViewModel.Dialog.DeleteManga -> {
                DeleteLibraryMangaDialog(
                    containsLocalManga = dialog.manga.any(Manga::isLocal),
                    onDismissRequest = onDismissRequest,
                    onConfirm = { deleteManga, deleteChapter ->
                        viewModel.removeMangas(dialog.manga, deleteManga, deleteChapter)
                        viewModel.clearSelection()
                    },
                )
            }
            is LibraryViewModel.Dialog.SortGroup -> {
                GroupSortDialog(
                    label = dialog.label,
                    currentSort = viewModel.currentGroupSort(dialog.key),
                    onSelect = { mode, direction -> viewModel.setGroupSort(dialog.key, mode, direction) },
                    onDismiss = onDismissRequest,
                )
            }
            is LibraryViewModel.Dialog.RenameGroup -> {
                CategoryRenameDialog(
                    onDismissRequest = onDismissRequest,
                    onRename = { name -> viewModel.renameGroup(dialog.categoryId, name) },
                    categories = state.displayedCategories.map { it.name },
                    category = dialog.currentName,
                )
            }
            null -> {}
        }

        // P0: 分组选择器弹层——每行带本数徽标 + 代表封面拼图 + 备注名/罗马音副标题；
        // 顶部置顶/最近两区；点一行跳到该分组（同一屏内直接设 activeCategoryIndex）。
        // 只在打开时组装行数据（getItemsForCategory 读的是已缓存的排序结果）。
        if (showCategoryPicker) {
            val pickerEntries = state.displayedCategories.map { category ->
                val romaji = category.name.toRomaji().takeIf { category.name.containsKana() }
                val displayName = category.alias?.takeIf { it.isNotBlank() } ?: category.visualName
                val subtitle = when {
                    category.alias != null && romaji != null -> "${category.visualName} · $romaji"
                    category.alias != null -> category.visualName
                    romaji != null -> romaji
                    else -> null
                }
                CategoryPickerEntry(
                    category = category,
                    displayName = displayName,
                    subtitle = subtitle,
                    romaji = romaji,
                    count = state.getItemCountForCategory(category),
                    covers = viewModel.getItemsForCategory(category)
                        .take(3)
                        .map { it.libraryManga.manga.asMangaCover() },
                )
            }
            CategoryPickerSheet(
                entries = pickerEntries,
                currentCategoryId = state.activeCategory?.id,
                pinnedCategoryIds = pinnedCategoryIds,
                recentCategoryIds = recentCategoryIds,
                onJumpToCategory = { categoryId ->
                    showCategoryPicker = false
                    viewModel.openCategory(categoryId)
                },
                onSetAlias = { category, alias -> viewModel.setCategoryAlias(category.id, alias) },
                onTogglePin = viewModel::toggleCategoryPinned,
                // P1: 从分组进作者页；备注弹层里的公共库查中文名。
                onOpenAuthorPage = { author ->
                    showCategoryPicker = false
                    navigator.push(AuthorScreen(author))
                },
                onLookupAlias = { authorName -> viewModel.lookupAlias(authorName) },
                aliasLookupState = aliasLookupState,
                onResetAliasLookup = viewModel::resetAliasLookup,
                onDismiss = { showCategoryPicker = false },
            )
        }

        // P1: 全局搜索弹层（命令面板式）。点结果先记一次最近搜索再直达。
        if (showGlobalSearch) {
            val globalSearchQuery by globalSearchViewModel.queryState.collectAsStateWithLifecycle()
            val globalSearchResults by globalSearchViewModel.results.collectAsStateWithLifecycle()
            val recentSearches by globalSearchViewModel.recentSearches.collectAsStateWithLifecycle()
            LibraryGlobalSearchSheet(
                query = globalSearchQuery,
                onQueryChange = globalSearchViewModel::setQuery,
                results = globalSearchResults,
                recentSearches = recentSearches,
                onSelectCategory = { categoryId ->
                    globalSearchViewModel.recordSearch(globalSearchQuery)
                    showGlobalSearch = false
                    viewModel.openCategory(categoryId)
                },
                onSelectAuthor = { author ->
                    globalSearchViewModel.recordSearch(globalSearchQuery)
                    showGlobalSearch = false
                    navigator.push(AuthorScreen(author))
                },
                onSelectManga = { mangaId ->
                    globalSearchViewModel.recordSearch(globalSearchQuery)
                    showGlobalSearch = false
                    navigator.push(MangaScreen(mangaId))
                },
                onSelectRecent = { recent -> globalSearchViewModel.setQuery(recent) },
                onClearRecent = globalSearchViewModel::clearRecentSearches,
                onDismiss = { showGlobalSearch = false },
            )
        }

        // P1: 组内筛选弹层（只对当前分组生效）。
        if (showGroupFilter) {
            GroupFilterDialog(
                initial = groupFilter,
                onConfirm = { filter ->
                    viewModel.setGroupFilter(filter)
                    showGroupFilter = false
                },
                onDismiss = { showGroupFilter = false },
            )
        }

        // V4.6.19：标签筛选中按返回——有来处漫画就回到那本书（清掉筛选再打开详情），
        // 没来处就只清筛选。顺序与搜索一致：多选 > 搜索 > 标签筛选。
        BackHandler(enabled = state.selectionMode || state.searchQuery != null || state.tagFilter != null || (groupFilter != null && !isAuthorGridView && !isSingleColumnView)) {
            when {
                state.selectionMode -> viewModel.clearSelection()
                state.searchQuery != null -> viewModel.search(null)
                state.tagFilter != null -> onReturnToManga()
                // P1: 组内筛选最后清（返回键先清更上层的选择/搜索/标签）；网格视图下筛选条是藏着的，返回键不碰它。
                (groupFilter != null && !isAuthorGridView && !isSingleColumnView) -> viewModel.setGroupFilter(null)
            }
        }

        LaunchedEffect(state.selectionMode, state.dialog) {
            HomeScreen.showBottomNav(!state.selectionMode)
        }

        LaunchedEffect(state.isLoading) {
            if (!state.isLoading) {
                (context as? MainActivity)?.ready = true
            }
        }
        // Lets startup be measured up to the library, not just its loading screen
        ReportDrawnWhen { !state.isLoading }

        LaunchedEffect(Unit) {
            launch { queryEvent.receiveAsFlow().collect(viewModel::search) }
            launch { tagGroupEvent.receiveAsFlow().collectLatest { viewModel.jumpToTagGroup(it.tag, it.mangaId, it.mangaTitle, it.sourceId) } }
            launch { categoryEvent.receiveAsFlow().collectLatest { viewModel.openCategory(it) } }
            launch { requestSettingsSheetEvent.receiveAsFlow().collectLatest { viewModel.showSettingsDialog() } }
        }
    }

    // For invoking search from other screen
    // CONFLATED：goToLibraryTab() 后本页收集协程未必已就绪，无缓冲 send 会挂起；
    // 合并通道 send 永不阻塞，只保留最新搜索意图（配合 HomeScreen 的 librarySearchEvent）。
    private val queryEvent = Channel<String>(Channel.CONFLATED)
    suspend fun search(query: String) = queryEvent.send(query)

    // J2K 同款：独立的标签跳分组通道（切 TAG 维度并定位标签组）。
    // V4.6.19：带上从哪本漫画来，书架顶部才能显示“返回《xxx》”。
    private val tagGroupEvent = Channel<TagGroupJump>(Channel.CONFLATED)
    suspend fun jumpToTagGroup(tag: String, mangaId: Long? = null, mangaTitle: String? = null, sourceId: Long? = null) =
        tagGroupEvent.send(TagGroupJump(tag, mangaId, mangaTitle, sourceId))

    // V4.3: 从漫画详情长按"在书架"按钮跳到某分类
    // 与 openCategoryEvent 同为两级串联，第二级也改 CONFLATED，避免 send 挂起。
    private val categoryEvent = Channel<Long>(Channel.CONFLATED)
    suspend fun openCategory(categoryId: Long) = categoryEvent.send(categoryId)

    // For opening settings sheet in LibraryController
    private val requestSettingsSheetEvent = Channel<Unit>()
    private suspend fun requestOpenSettingsSheet() = requestSettingsSheetEvent.send(Unit)
}

/**
 * V4.6.19：标签筛选中的置顶条——左：当前标签；中：从哪本漫画来就显示“返回《xxx》”；
 * 右：× 清掉筛选。样式走 4.6.17 菜单的磨砂卡片语言（surfaceContainerHigh @ 0.92f）。
 */
@Composable
private fun TagFilterBar(
    tag: String,
    returnMangaTitle: String?,
    onReturnToManga: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "标签：$tag",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (returnMangaTitle != null) {
                TextButton(
                    onClick = onReturnToManga,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        text = "返回《$returnMangaTitle》",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Close,
                    contentDescription = "清除标签筛选",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * P1: 组内筛选中的置顶条——左：筛了什么 + 筛后/总数；右：× 清掉筛选。
 * 与 TagFilterBar 同款磨砂卡片语言。
 */
@Composable
private fun GroupFilterBar(
    filter: GroupFilter,
    filteredCount: Int,
    totalCount: Int,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本组已筛选：${filter.describe()} · $filteredCount / $totalCount 本",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(
                onClick = onClear,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Close,
                    contentDescription = "清除组内筛选",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

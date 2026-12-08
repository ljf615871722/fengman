package eu.kanade.tachiyomi.ui.manga

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.assistedMetroViewModel
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.manga.model.hasCustomCover
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.presentation.browse.components.RemoveMangaDialog
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.components.NavigatorAdaptiveSheet
import eu.kanade.presentation.manga.ChapterSettingsDialog
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.presentation.manga.EditCoverAction
import eu.kanade.presentation.manga.MangaScreen
import eu.kanade.presentation.manga.components.DeleteChaptersDialog
import eu.kanade.presentation.manga.components.MangaCoverDialog
import eu.kanade.presentation.manga.components.ScanlatorFilterDialog
import eu.kanade.presentation.manga.components.SetIntervalDialog
import eu.kanade.presentation.util.AssistContentScreen
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.isLocalOrStub
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.home.HomeScreen
import eu.kanade.tachiyomi.ui.library.AuthorScreen
import eu.kanade.tachiyomi.ui.library.splitAuthorNames
import eu.kanade.tachiyomi.ui.manga.notes.MangaNotesScreen
import eu.kanade.tachiyomi.ui.manga.track.TrackInfoDialogHomeScreen
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.setting.SettingsScreen
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.toShareIntent
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.feature.migration.config.MigrationConfigScreen
import mihon.feature.migration.dialog.MigrateMangaDialog
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.screens.LoadingScreen

class MangaScreen(
    private val mangaId: Long,
    val fromSource: Boolean = false,
) : Screen(), AssistContentScreen {

    private var assistUrl: String? = null

    override fun onProvideAssistUrl() = assistUrl

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val viewModel =
            assistedMetroViewModel<MangaViewModel, MangaViewModel.Factory> {
                create(mangaId = mangaId, isFromSource = fromSource)
            }

        val state by viewModel.state.collectAsStateWithLifecycle()

        if (state is MangaViewModel.State.Loading) {
            LoadingScreen()
            return
        }

        val successState = state as MangaViewModel.State.Success
        val isHttpSource = remember { successState.source is HttpSource }

        // P2: 本地翻译（ML Kit 离线模型）——详情页的翻译状态机；只在用户点了“翻译”才翻。
        val translationViewModel = metroViewModel<MangaTranslationViewModel>()
        val translationState by translationViewModel.state.collectAsStateWithLifecycle()

        LaunchedEffect(successState.manga, viewModel.source) {
            if (isHttpSource) {
                try {
                    withContext(Dispatchers.IO) {
                        assistUrl = getMangaUrl(viewModel.manga, viewModel.source)
                    }
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to get manga URL" }
                }
            }
        }

        // P0: 从书跳作者分组——按作者名找到多个分组时，弹出候选让用户选。
        // 注意：这两个 state 必须声明在下面的 MangaScreen(...) 调用之前，
        // 它的 onViewAuthorBooks / onAuthorClick 回调里会给它们赋值；
        // Kotlin 的 lambda 在定义处解析变量，声明在后会编不过（Unresolved reference）。
        var authorCategoryCandidates by remember { mutableStateOf<List<Category>?>(null) }

        // P1: 详情页作者行合写多个人时，弹出候选让用户选一个作者再进作者页。
        var authorNameCandidates by remember { mutableStateOf<List<String>?>(null) }

        MangaScreen(
            state = successState,
            snackbarHostState = viewModel.snackbarHostState,
            nextUpdate = successState.manga.expectedNextUpdate,
            isTabletUi = isTabletUi(),
            chapterSwipeStartAction = viewModel.chapterSwipeStartAction,
            chapterSwipeEndAction = viewModel.chapterSwipeEndAction,
            navigateUp = navigator::pop,
            onChapterClicked = { openChapter(context, it) },
            onDownloadChapter = viewModel::runChapterDownloadActions.takeIf { !successState.source.isLocalOrStub() },
            downloadProgressProvider = viewModel::getDownloadProgress,
            onAddToLibraryClicked = {
                if (successState.manga.favorite) {
                    viewModel.showRemoveFromLibraryDialog()
                } else {
                    viewModel.toggleFavorite()
                }
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            },
            onWebViewClicked = {
                openMangaInWebView(
                    navigator,
                    viewModel.manga,
                    viewModel.source,
                )
            }.takeIf { isHttpSource },
            onWebViewLongClicked = {
                copyMangaUrl(
                    context,
                    viewModel.manga,
                    viewModel.source,
                )
            }.takeIf { isHttpSource },
            onTrackingClicked = {
                if (!successState.hasLoggedInTrackers) {
                    navigator.push(SettingsScreen(SettingsScreen.Destination.Tracking))
                } else {
                    viewModel.showTrackDialog()
                }
            },
            onTagSearch = { scope.launch { performGenreSearch(navigator, it, viewModel.source!!) } },
            // J2K 同款：标签菜单"搜索书架"回到书架，按该标签精确过滤（仍按用户自建分类分组）。
            // 从图源列表进详情时栈是 [书架 → 图源列表 → 详情]，只 pop 一次图源页仍盖在书架上，
            // 因此若上一屏是 BrowseSourceScreen 需再 pop 一次（照 performSearch 的逐层弹栈范式）。
            // 事件通道已改 CONFLATED，send 不会因收集协程未就绪而挂起。
            onLibraryTagSearch = { tag ->
                scope.launch {
                    val previous = navigator.items.getOrNull(navigator.size - 2)
                    navigator.pop()
                    if (previous is BrowseSourceScreen) {
                        navigator.pop()
                    }
                    // V4.6.19：带上这本书的 id + 标题，书架顶部显示“返回《xxx》”。
                    // V4.6.27：再带上图源 id——“返回《xxx》”要把图源列表页也推回来，
                    // 否则详情页的上一级是书架，再点返回到不了图源。
                    HomeScreen.jumpToTagGroup(tag, mangaId = viewModel.manga?.id, mangaTitle = viewModel.manga?.title, sourceId = viewModel.source?.id)
                }
            },
            // V4.4: 长按标签走全局搜索；同样先 pop 再 push，避免详情页盖在 HomeScreen 上时 channel 发送挂起
            onGlobalTagSearch = { tag ->
                scope.launch {
                    navigator.pop()
                    navigator.push(GlobalSearchScreen(tag))
                }
            },
            // V4.3: 长按"在书架"按钮——已在书架时跳到所在分类
            // V4.6.22: 先拿目标分类再 pop 详情页、再发事件——HomeScreen 的收集器只在
            // 书架在栈顶时运行；多分类时弹框已出，不 pop，等用户在框里选完再 pop + 跳。
            onJumpToCategory = {
                if (!successState.manga.favorite) {
                    context.toast(MR.strings.action_add_to_library_first)
                } else {
                    scope.launch {
                        val target = viewModel.jumpToMangaCategory()
                        if (target != null) {
                            // V4.6.27：从图源进详情时下面还有一层图源列表页，只弹一次
                            // 事件发不出去（收集器只在书架在栈顶时运行），跳分类会拖到
                            // 再按一次返回才触发；是图源页就再弹一次（同“搜索书架”）。
                            val previous = navigator.items.getOrNull(navigator.size - 2)
                            navigator.pop()
                            if (previous is BrowseSourceScreen) {
                                navigator.pop()
                            }
                            HomeScreen.openCategory(target)
                        }
                    }
                }
            },
            // P0: 看这个作者的全部书——按作者名找所属分组；0 个 toast，1 个直接跳，
            // 多个弹候选；跨屏跳转先 pop 再发事件（4.6.22 的教训）。作者为空时不显示入口。
            onViewAuthorBooks = if (successState.manga.author.isNullOrBlank()) {
                null
            } else {
                {
                    scope.launch {
                        val author = viewModel.manga?.author?.trim().orEmpty()
                        if (author.isBlank()) return@launch
                        val matches = viewModel.getAuthorCategories(author)
                        when {
                            matches.isEmpty() -> {
                                context.toast(
                                    context.stringResource(MR.strings.author_category_not_found, author),
                                )
                            }
                            matches.size == 1 -> {
                                // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                                // 否则跳分类的事件发不出去。
                                val previous = navigator.items.getOrNull(navigator.size - 2)
                                navigator.pop()
                                if (previous is BrowseSourceScreen) {
                                    navigator.pop()
                                }
                                HomeScreen.openCategory(matches.first().id)
                            }
                            else -> authorCategoryCandidates = matches
                        }
                    }
                }
            },
            onFilterButtonClicked = viewModel::showSettingsDialog,
            onRefresh = viewModel::fetchAllFromSource,
            onContinueReading = { continueReading(context, viewModel.getNextUnreadChapter()) },
            onSearch = { query, global -> scope.launch { performSearch(navigator, query, global) } },
            // P1: 点详情页作者行进作者页（直接 push，详情页本身就是栈顶，不走事件通道）。
            // 作者栏合写多个人时（“作者A, 作者B”）先弹候选让用户选一个再进。
            onAuthorClick = { author ->
                val names = splitAuthorNames(author)
                when {
                    names.size > 1 -> authorNameCandidates = names.toList()
                    names.size == 1 -> navigator.push(AuthorScreen(names.first()))
                    else -> Unit
                }
            },
            onCoverClicked = viewModel::showCoverDialog,
            onShareClicked = { shareManga(context, viewModel.manga, viewModel.source) }.takeIf { isHttpSource },
            onDownloadActionClicked = viewModel::runDownloadAction.takeIf { !successState.source.isLocalOrStub() },
            onEditCategoryClicked = viewModel::showChangeCategoryDialog.takeIf { successState.manga.favorite },
            onEditFetchIntervalClicked = viewModel::showSetFetchIntervalDialog.takeIf {
                successState.manga.favorite
            },
            onMigrateClicked = {
                navigator.push(MigrationConfigScreen(successState.manga.id))
            }.takeIf { successState.manga.favorite },
            onEditNotesClicked = { navigator.push(MangaNotesScreen(manga = successState.manga)) },
            onMultiBookmarkClicked = viewModel::bookmarkChapters,
            onMultiMarkAsReadClicked = viewModel::markChaptersRead,
            onMarkPreviousAsReadClicked = viewModel::markPreviousChapterRead,
            onMultiDeleteClicked = viewModel::showDeleteChapterDialog,
            onChapterSwipe = viewModel::chapterSwipe,
            onChapterSelected = viewModel::toggleSelection,
            onAllChapterSelected = viewModel::toggleAllSelection,
            onInvertSelection = viewModel::invertSelection,
            // V4.4 源站推荐：在章节列表上方显示相关推荐卡片行；点击后先关页再搜索
            showRelated = true,
            onRelatedClick = { related ->
                scope.launch {
                    // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                    // 否则搜书架的事件发不出去。
                    val previous = navigator.items.getOrNull(navigator.size - 2)
                    navigator.pop()
                    if (previous is BrowseSourceScreen) {
                        navigator.pop()
                    }
                    HomeScreen.search(related.title)
                }
            },
            // P2: 本地翻译（ML Kit 离线）——标题/简介/标签的译文与切换。
            translationState = translationState,
            onTranslateClick = { translationViewModel.translate(successState.manga) },
            onToggleTranslated = translationViewModel::toggleShowTranslated,
        )

        var showScanlatorsDialog by remember { mutableStateOf(false) }

        val onDismissRequest = { viewModel.dismissDialog() }
        when (val dialog = successState.dialog) {
            null -> {}
            MangaViewModel.Dialog.RemoveFromLibrary -> {
                RemoveMangaDialog(
                    onDismissRequest = onDismissRequest,
                    onConfirm = {
                        if (successState.manga.favorite) viewModel.toggleFavorite()
                    },
                    mangaToRemove = successState.manga,
                )
            }
            is MangaViewModel.Dialog.ChangeCategory -> {
                ChangeCategoryDialog(
                    initialSelection = dialog.initialSelection,
                    onDismissRequest = onDismissRequest,
                    onEditCategories = { navigator.push(CategoryScreen()) },
                    // Fork: 非跳转模式下右上角 + 直接新建分组；跳转模式只选已有分组，不新建。
                    onCreateCategory = if (dialog.jumpOnly) {
                        null
                    } else {
                        { name -> viewModel.createCategoryAndAssign(dialog.manga, name) }
                    },
                    // V4.3: 跳转模式下确认后只切到目标分类，不修改书的分类归属
                    // V4.6.22: 先 pop 详情页再发事件，理由同 onJumpToCategory。
                    onConfirm = { include, _ ->
                        if (dialog.jumpOnly) {
                            val target = include.firstOrNull()
                            scope.launch {
                                // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                                // 否则跳分类的事件发不出去。
                                val previous = navigator.items.getOrNull(navigator.size - 2)
                                navigator.pop()
                                if (previous is BrowseSourceScreen) {
                                    navigator.pop()
                                }
                                HomeScreen.openCategory(target ?: 0)
                            }
                        } else {
                            // V4.3: 记住本次勾选，下一本新书加入时自动预选
                            viewModel.rememberLastAddedCategories(include)
                            viewModel.moveMangaToCategoriesAndAddToLibrary(dialog.manga, include)
                        }
                    },
                )
            }
            is MangaViewModel.Dialog.DeleteChapters -> {
                DeleteChaptersDialog(
                    onDismissRequest = onDismissRequest,
                    onConfirm = {
                        viewModel.toggleAllSelection(false)
                        viewModel.deleteChapters(dialog.chapters)
                    },
                )
            }

            is MangaViewModel.Dialog.DuplicateManga -> {
                DuplicateMangaDialog(
                    duplicates = dialog.duplicates,
                    onDismissRequest = onDismissRequest,
                    onConfirm = { viewModel.toggleFavorite(onRemoved = {}, checkDuplicate = false) },
                    onOpenManga = { navigator.push(MangaScreen(it.id)) },
                    onMigrate = { viewModel.showMigrateDialog(it) },
                )
            }

            is MangaViewModel.Dialog.Migrate -> {
                MigrateMangaDialog(
                    current = dialog.current,
                    target = dialog.target,
                    // Initiated from the context of [dialog.target] so we show [dialog.current].
                    onClickTitle = { navigator.push(MangaScreen(dialog.current.id)) },
                    onDismissRequest = onDismissRequest,
                )
            }
            MangaViewModel.Dialog.SettingsSheet -> ChapterSettingsDialog(
                onDismissRequest = onDismissRequest,
                manga = successState.manga,
                onDownloadFilterChanged = viewModel::setDownloadedFilter,
                onUnreadFilterChanged = viewModel::setUnreadFilter,
                onBookmarkedFilterChanged = viewModel::setBookmarkedFilter,
                onSortModeChanged = viewModel::setSorting,
                onDisplayModeChanged = viewModel::setDisplayMode,
                onSetAsDefault = viewModel::setCurrentSettingsAsDefault,
                onResetToDefault = viewModel::resetToDefaultSettings,
                scanlatorFilterActive = successState.scanlatorFilterActive,
                onScanlatorFilterClicked = { showScanlatorsDialog = true },
            )
            MangaViewModel.Dialog.TrackSheet -> {
                NavigatorAdaptiveSheet(
                    screen = TrackInfoDialogHomeScreen(
                        mangaId = successState.manga.id,
                        mangaTitle = successState.manga.title,
                        sourceId = successState.source.id,
                    ),
                    enableSwipeDismiss = { it.lastItem is TrackInfoDialogHomeScreen },
                    onDismissRequest = onDismissRequest,
                )
            }
            MangaViewModel.Dialog.FullCover -> {
                val vm =
                    assistedMetroViewModel<MangaCoverViewModel, MangaCoverViewModel.Factory> {
                        create(mangaId = mangaId)
                    }
                val manga by vm.state.collectAsStateWithLifecycle()
                if (manga != null) {
                    val getContent = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
                        if (it == null) return@rememberLauncherForActivityResult
                        vm.editCover(context, it)
                    }
                    MangaCoverDialog(
                        manga = manga!!,
                        snackbarHostState = vm.snackbarHostState,
                        isCustomCover = remember(manga) { manga!!.hasCustomCover() },
                        onShareClick = { vm.shareCover(context) },
                        onSaveClick = { vm.saveCover(context) },
                        onEditClick = {
                            when (it) {
                                EditCoverAction.EDIT -> getContent.launch("image/*")
                                EditCoverAction.DELETE -> vm.deleteCustomCover(context)
                                EditCoverAction.ADD_TO_LIBRARY -> vm.addToLibraryWarning(context)
                            }
                        },
                        onDismissRequest = onDismissRequest,
                    )
                } else {
                    LoadingScreen(Modifier.systemBarsPadding())
                }
            }
            is MangaViewModel.Dialog.SetFetchInterval -> {
                SetIntervalDialog(
                    interval = dialog.manga.fetchInterval,
                    nextUpdate = dialog.manga.expectedNextUpdate,
                    onDismissRequest = onDismissRequest,
                    onValueChanged = { interval: Int -> viewModel.setFetchInterval(dialog.manga, interval) }
                        .takeIf { viewModel.isUpdateIntervalEnabled },
                )
            }
        }

        if (showScanlatorsDialog) {
            ScanlatorFilterDialog(
                availableScanlators = successState.availableScanlators,
                excludedScanlators = successState.excludedScanlators,
                onDismissRequest = { showScanlatorsDialog = false },
                onConfirm = viewModel::setExcludedScanlators,
            )
        }

        // P0: 作者名对应多个分组时，弹出候选让用户选；点一个先 pop 再发事件。
        authorCategoryCandidates?.let { candidates ->
            AlertDialog(
                // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                onDismissRequest = { authorCategoryCandidates = null },
                title = { Text(text = "选择分组") },
                text = {
                    LazyColumn {
                        items(candidates, key = { it.id }) { category ->
                            Text(
                                text = category.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        authorCategoryCandidates = null
                                        scope.launch {
                                            // V4.6.27：同上，图源进详情时下面一层图源列表页也要弹掉，
                                            // 否则跳分类的事件发不出去。
                                            val previous = navigator.items.getOrNull(navigator.size - 2)
                                            navigator.pop()
                                            if (previous is BrowseSourceScreen) {
                                                navigator.pop()
                                            }
                                            HomeScreen.openCategory(category.id)
                                        }
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { authorCategoryCandidates = null }) {
                        Text(text = "取消")
                    }
                },
            )
        }

        // P1: 详情页作者行合写多个人时，弹出候选让用户选一个作者再进作者页。
        authorNameCandidates?.let { candidates ->
            AlertDialog(
                // Fork V4.7 (4.6.34): frosted dialog — container 0.85 over the dim scrim.
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                onDismissRequest = { authorNameCandidates = null },
                title = { Text(text = "选择作者") },
                text = {
                    LazyColumn {
                        items(candidates, key = { it }) { name ->
                            Text(
                                text = name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        authorNameCandidates = null
                                        navigator.push(AuthorScreen(name))
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { authorNameCandidates = null }) {
                        Text(text = "取消")
                    }
                },
            )
        }
    }

    private fun continueReading(context: Context, unreadChapter: Chapter?) {
        if (unreadChapter != null) openChapter(context, unreadChapter)
    }

    private fun openChapter(context: Context, chapter: Chapter) {
        context.startActivity(ReaderActivity.newIntent(context, chapter.mangaId, chapter.id))
    }

    private fun getMangaUrl(manga_: Manga?, source_: Source?): String? {
        val manga = manga_ ?: return null
        val source = source_ as? HttpSource ?: return null

        return try {
            source.getMangaUrl(manga.toSManga())
        } catch (e: Exception) {
            null
        }
    }

    private fun openMangaInWebView(navigator: Navigator, manga_: Manga?, source_: Source?) {
        getMangaUrl(manga_, source_)?.let { url ->
            navigator.push(
                WebViewScreen(
                    url = url,
                    initialTitle = manga_?.title,
                    sourceId = source_?.id,
                ),
            )
        }
    }

    private fun shareManga(context: Context, manga_: Manga?, source_: Source?) {
        try {
            getMangaUrl(manga_, source_)?.let { url ->
                val intent = url.toUri().toShareIntent(context, type = "text/plain")
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            context.toast(e.message)
        }
    }

    /**
     * Perform a search using the provided query.
     *
     * @param query the search query to the parent controller
     */
    private suspend fun performSearch(navigator: Navigator, query: String, global: Boolean) {
        if (global) {
            navigator.push(GlobalSearchScreen(query))
            return
        }

        if (navigator.size < 2) {
            return
        }

        when (val previousController = navigator.items[navigator.size - 2]) {
            is HomeScreen -> {
                navigator.pop()
                previousController.search(query)
            }
            is BrowseSourceScreen -> {
                navigator.pop()
                previousController.search(query)
            }
            // V4.3: 从搜索结果进详情时，保留搜索页并一步步返回
            is GlobalSearchScreen -> {
                navigator.pop()
                navigator.push(GlobalSearchScreen(query))
            }
        }
    }

    /**
     * Performs a genre search using the provided genre name.
     *
     * @param genreName the search genre to the parent controller
     */
    private suspend fun performGenreSearch(navigator: Navigator, genreName: String, source: Source) {
        if (navigator.size < 2) {
            return
        }

        val previousController = navigator.items[navigator.size - 2]
        if (source is HttpSource) {
            val previousBrowse = previousController as? BrowseSourceScreen
            if (previousBrowse != null && previousBrowse.sourceId == source.id) {
                navigator.pop()
                previousBrowse.searchGenre(genreName)
            } else {
                // V4.6.21: 从书架/全局搜索等页面进详情时，之前退化成搜书架；
                // 现在直接打开该图源的浏览页并按标签搜。
                val browseScreen = BrowseSourceScreen(source.id, null)
                navigator.push(browseScreen)
                browseScreen.searchGenre(genreName)
            }
        } else {
            performSearch(navigator, genreName, global = false)
        }
    }

    /**
     * Copy Manga URL to Clipboard
     */
    private fun copyMangaUrl(context: Context, manga_: Manga?, source_: Source?) {
        val manga = manga_ ?: return
        val source = source_ as? HttpSource ?: return
        val url = source.getMangaUrl(manga.toSManga())
        context.copyToClipboard(url, url)
    }
}

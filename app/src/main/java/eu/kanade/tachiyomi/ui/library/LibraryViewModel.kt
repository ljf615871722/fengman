package eu.kanade.tachiyomi.ui.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastFilter
import androidx.compose.ui.util.fastMap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.core.preference.asState
import eu.kanade.core.util.fastFilterNot
import eu.kanade.domain.base.BasePreferences
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.presentation.library.components.AuthorGridEntry
import eu.kanade.tachiyomi.ui.reader.translate.MangaPageTranslator
import eu.kanade.presentation.library.components.LibraryToolbarTitle
import eu.kanade.presentation.library.components.containsKana
import eu.kanade.presentation.library.components.toRomaji
import eu.kanade.presentation.manga.DownloadAction
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.chapter.getNextUnread
import eu.kanade.tachiyomi.util.removeCovers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.common.utils.mutate
import mihon.core.metro.AppCoroutineScope
import mihon.domain.library.model.search.QueryNode
import mihon.feature.library.matches
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.util.system.logcat
import tachiyomi.core.common.util.lang.SubscriberGate
import tachiyomi.core.common.util.lang.compareToWithCollator
import tachiyomi.core.common.util.lang.pausedWhileUnsubscribed
import tachiyomi.data.authoralias.AuthorAliasLookup
import tachiyomi.domain.authoralias.model.AliasCandidate
import tachiyomi.domain.authoralias.model.AliasLookupResult
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.GroupLibraryByAuthor
import tachiyomi.domain.category.interactor.RenameCategory
import tachiyomi.domain.category.interactor.SetCategoryAlias
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.chapter.interactor.GetBookmarkedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.library.model.sort
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.HopperPosition as DomainHopperPosition
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.applyFilter
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracksPerManga
import tachiyomi.domain.track.model.Track
import tachiyomi.source.local.isLocal
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class LibraryViewModel(
    @AppCoroutineScope private val appScope: CoroutineScope,
    private val getLibraryManga: GetLibraryManga,
    private val getCategories: GetCategories,
    private val getTracksPerManga: GetTracksPerManga,
    private val getNextChapters: GetNextChapters,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val getBookmarkedChaptersByMangaId: GetBookmarkedChaptersByMangaId,
    private val setReadStatus: SetReadStatus,
    private val updateManga: UpdateManga,
    private val setMangaCategories: SetMangaCategories,
    private val createCategoryWithName: CreateCategoryWithName,
    private val groupLibraryByAuthor: GroupLibraryByAuthor,
    // P0: 设置分组中文备注名。
    private val setCategoryAlias: SetCategoryAlias,
    // 分组改名（长按分组名）：复用现成的 RenameCategory。
    private val renameCategory: RenameCategory,
    // P1: 公共库查中文名（备注名编辑弹层用）。
    private val authorAliasLookup: AuthorAliasLookup,
    private val preferences: BasePreferences,
    private val libraryPreferences: LibraryPreferences,
    private val coverCache: CoverCache,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val trackerManager: TrackerManager,
    private val mangaPageTranslator: MangaPageTranslator,
) : ViewModel() {

    private val subscriberGate = SubscriberGate()

    // Fork: opt-in auto-group by author. Runs once per session while the
    // preference is on (the interactor is idempotent and manual categories
    // win, so re-running is safe); turning the preference off resets the
    // guard so turning it back on regroups newly added manga.
    private var autoGroupByAuthorRan = false

    init {
        viewModelScope.launch {
            libraryPreferences.autoGroupByAuthor.changes().collect { enabled ->
                if (!enabled) {
                    autoGroupByAuthorRan = false
                    return@collect
                }
                if (autoGroupByAuthorRan) return@collect
                autoGroupByAuthorRan = true
                groupLibraryByAuthor()
            }
        }
    }

    private val searchQuery = MutableStateFlow<String?>(null)

    // Fork V4.6.21：书架搜索框轮换提示（J2K 同款思路，轻量版）。
    // 从书架自己的数据里随机挑一个图源名 / 标题 / 作者 / 标签，
    // 搜索框为空时作为 placeholder 显示；书架为空时不显示（null，
    // 回落默认 placeholder）。只放内存：打开书架（library 流首发）
    // 或书架数据变化时，若上次生成已超过约 2 小时就重新挑一个。
    // 不用 WorkManager，不用新 worker，也不写偏好——J2K 把提示存
    // 偏好是为了跨进程复用，这里每次打开书架重算一次就够了。
    private val searchHint = MutableStateFlow<String?>(null)

    @Volatile
    private var lastSearchHintTime = 0L

    // J2K 同款：点详情标签 → 按标签精确过滤书架（保持自建分类分组）。
    // 空态由 tagFilter + 过滤结果在 state 中派生，无需独立 flow。
    private val tagFilter = MutableStateFlow<String?>(null)

    // V4.6.19：标签跳分组的待处理目标 + 回到哪本漫画（从详情页点标签进来时记下）。
    // pending 由 UI 消费（滚到对应分组后清掉）；returnManga 由返回按钮 / 返回键消费。
    private val pendingTagJump = MutableStateFlow<String?>(null)
    private val tagReturnManga = MutableStateFlow<TagReturnManga?>(null)

    /** 从详情页标签跳进来时记下的来处书：id + 标题（标题只用来显示“返回《xxx》”）。 */
    private data class TagReturnManga(val mangaId: Long, val title: String, val sourceId: Long? = null)

    private val selection = MutableStateFlow(emptySet</* Manga */ Long>())

    private val dialog = MutableStateFlow<Dialog?>(null)

    // 单组排序覆盖：虚拟分组按组 key 记住用户为该组选的排序方式（仅内存，不写数据库）。
    private val groupSortOverrides = MutableStateFlow<Map<String, LibrarySort>>(emptyMap())

    private val activeCategoryIndex = MutableStateFlow(libraryPreferences.lastUsedCategory.get())

    // 滚动位置保存在 ViewModel 里：进详情页再回来时列表位置不丢失
    // （放 composable 里用 remember 的话，页面离开组合后状态就丢了）。
    // 2026-12-06 书架位置记忆（按分组锚定）：冷启动先按上次存的扁平行号瞬间定位
    // （无动画，不会像 V4.6.7 那样看着列表自己滑下去），分组还没加载时只能这么
    // 定；拿到布局上报后，再按分组锚点纠正一次（见 maybeRestoreDynamicScroll）。
    // 存的值越界时 LazyListState 会钳到有效范围。
    val libraryListState = LazyListState(
        firstVisibleItemIndex = libraryPreferences.libraryScrollFlatIndex.get().coerceAtLeast(0),
        firstVisibleItemScrollOffset = libraryPreferences.libraryScrollPixelOffset.get().coerceAtLeast(0),
    )

    // P3: 单列视图的滚动位置（与 libraryListState 同理，进详情页再回来不丢；位置记忆同款）。
    val singleColumnListState = LazyListState(
        firstVisibleItemIndex = libraryPreferences.singleColumnScrollFlatIndex.get().coerceAtLeast(0),
        firstVisibleItemScrollOffset = libraryPreferences.singleColumnScrollPixelOffset.get().coerceAtLeast(0),
    )

    // 书架滚动位置记忆（按分组锚定）：两个视图各自最新一次上报的分组布局
    // （组 key → 组头扁平行号 + 组内行数），由对应 composable 在组合时上报。
    // 存时用它把扁平行号换算成分组锚点，恢复时用它把分组锚点换算回扁平行号。
    private var dynamicGroupLayouts: List<LibraryGroupLayout> = emptyList()
    private var singleColumnGroupLayouts: List<LibraryGroupLayout> = emptyList()
    // 冷启动恢复只做一次：布局上报只在首次有数据时触发纠正，之后用户自己滚、
    // 折叠、排序都不再干预位置。
    private var dynamicScrollRestored = false
    private var singleColumnScrollRestored = false

    /**
     * 动态分组长列表上报当前分组布局（每次折叠/排序/显示模式变化都会重算重报）。
     * 存一份最新布局供保存时换算，并顺带做一次冷启动恢复纠正。
     */
    fun onDynamicLayoutChanged(layouts: List<LibraryGroupLayout>) {
        if (layouts != dynamicGroupLayouts) dynamicGroupLayouts = layouts
        maybeRestoreDynamicScroll()
    }

    /** P3 单列视图同款（布局结构不同，分开存）。 */
    fun onSingleColumnLayoutChanged(layouts: List<LibraryGroupLayout>) {
        if (layouts != singleColumnGroupLayouts) singleColumnGroupLayouts = layouts
        maybeRestoreSingleColumnScroll()
    }

    /**
     * 冷启动恢复纠正（只做一次）：按存的分组 key 在当前布局里找到组头行号，
     * 再加组内行偏移（钳在该组当前跨度内；折叠了跨度是 0，偏移钳成 0，就是组头）。
     * 分组找不到了（删了）就回顶部。布局还没上报（首次组合、分组还没加载）时
     * 不动，等下一次上报再试。布局没变过时算出的目标和初值一样，不滚动。
     */
    private fun maybeRestoreDynamicScroll() {
        if (dynamicScrollRestored) return
        val layouts = dynamicGroupLayouts
        if (layouts.isEmpty()) return
        dynamicScrollRestored = true
        val groupKey = libraryPreferences.libraryScrollGroupKey.get()
        if (groupKey.isBlank()) return
        val rowOffset = libraryPreferences.libraryScrollRowOffset.get().coerceAtLeast(0)
        val pixelOffset = libraryPreferences.libraryScrollPixelOffset.get().coerceAtLeast(0)
        val target = layouts.firstOrNull { it.key == groupKey }
            ?.let { it.headerIndex + rowOffset.coerceAtMost(it.rowCount) }
            ?: 0
        if (target != libraryListState.firstVisibleItemIndex ||
            pixelOffset != libraryListState.firstVisibleItemScrollOffset
        ) {
            viewModelScope.launch { libraryListState.scrollToItem(target, pixelOffset) }
        }
    }

    /** P3 单列视图同款。 */
    private fun maybeRestoreSingleColumnScroll() {
        if (singleColumnScrollRestored) return
        val layouts = singleColumnGroupLayouts
        if (layouts.isEmpty()) return
        singleColumnScrollRestored = true
        val groupKey = libraryPreferences.singleColumnScrollGroupKey.get()
        if (groupKey.isBlank()) return
        val rowOffset = libraryPreferences.singleColumnScrollRowOffset.get().coerceAtLeast(0)
        val pixelOffset = libraryPreferences.singleColumnScrollPixelOffset.get().coerceAtLeast(0)
        val target = layouts.firstOrNull { it.key == groupKey }
            ?.let { it.headerIndex + rowOffset.coerceAtMost(it.rowCount) }
            ?: 0
        if (target != singleColumnListState.firstVisibleItemIndex ||
            pixelOffset != singleColumnListState.firstVisibleItemScrollOffset
        ) {
            viewModelScope.launch { singleColumnListState.scrollToItem(target, pixelOffset) }
        }
    }

    init {
        // 书架滚动位置记忆（按分组锚定）：滚动停下 500ms 后把当前位置写偏好，
        // 下次冷启动按分组锚点恢复。只在普通书架视图下存——搜索、标签筛选、
        // 组内筛选时列表是过滤后的，锚点在完整列表里不通用，存了反而错位。
        // 两个视图分开存（条目排布不同，锚点不通用）；对应视图没显示时 state
        // 不动，不会误写。
        // 注意：这个 init 必须放在 libraryListState / singleColumnListState
        // 声明之后——viewModelScope 是 Main.immediate，launch 会立即开始执行，
        // snapshotFlow 第一次收集就读 state，放在前面的 init 里会在 state
        // 初始化之前读到空值而崩溃。
        viewModelScope.launch {
            snapshotFlow {
                libraryListState.firstVisibleItemIndex to libraryListState.firstVisibleItemScrollOffset
            }
                .debounce(500.milliseconds)
                .collect { (index, offset) ->
                    val state = state.value
                    if (!state.searchQuery.isNullOrEmpty() || state.tagFilter != null || groupFilter.value != null) {
                        return@collect
                    }
                    // 扁平行号 → 分组锚点：取不大于当前行号的最后一个分组头，
                    // 存“分组 key + 组内行偏移（当前行号 - 组头行号）+ 像素偏移”，
                    // 再把扁平行号也存一份（冷启动瞬间定位用）。布局还没上报
                    // （首次组合前）时跳过，等下一次停下再存。
                    val anchor = dynamicGroupLayouts.lastOrNull { it.headerIndex <= index }
                        ?: return@collect
                    libraryPreferences.libraryScrollGroupKey.set(anchor.key)
                    libraryPreferences.libraryScrollRowOffset.set(index - anchor.headerIndex)
                    libraryPreferences.libraryScrollPixelOffset.set(offset)
                    libraryPreferences.libraryScrollFlatIndex.set(index)
                }
        }
        viewModelScope.launch {
            snapshotFlow {
                singleColumnListState.firstVisibleItemIndex to singleColumnListState.firstVisibleItemScrollOffset
            }
                .debounce(500.milliseconds)
                .collect { (index, offset) ->
                    val state = state.value
                    if (!state.searchQuery.isNullOrEmpty() || state.tagFilter != null || groupFilter.value != null) {
                        return@collect
                    }
                    val anchor = singleColumnGroupLayouts.lastOrNull { it.headerIndex <= index }
                        ?: return@collect
                    libraryPreferences.singleColumnScrollGroupKey.set(anchor.key)
                    libraryPreferences.singleColumnScrollRowOffset.set(index - anchor.headerIndex)
                    libraryPreferences.singleColumnScrollPixelOffset.set(offset)
                    libraryPreferences.singleColumnScrollFlatIndex.set(index)
                }
        }
    }

    // 新增：隐藏分类集合。低频偏好用 MutableStateFlow 缓存，setter 同步更新，
    // 不进入顶层 combine，避免触及 Kotlin 1.11.0 的 5 flow 上限。
    private val hiddenCategoryIds = MutableStateFlow(libraryPreferences.hiddenCategoryIds.get())

    // P0: 置顶/最近分组 id 列表。沿用 hiddenCategoryIds 的写法：低频偏好用
    // MutableStateFlow 缓存，setter 同步更新，不进入顶层 combine。
    private val _pinnedCategoryIds = MutableStateFlow(libraryPreferences.pinnedCategoryIds.get())
    val pinnedCategoryIds: StateFlow<List<Long>> = _pinnedCategoryIds
    private val _recentCategoryIds = MutableStateFlow(libraryPreferences.recentCategoryIds.get())
    val recentCategoryIds: StateFlow<List<Long>> = _recentCategoryIds

    // P1: 组内筛选（只对当前分组生效；null 表示未筛选）。
    private val _groupFilter = MutableStateFlow<GroupFilter?>(null)
    val groupFilter: StateFlow<GroupFilter?> = _groupFilter

    fun setGroupFilter(filter: GroupFilter?) {
        // 查询关键词先 trim：尾空格会让“标题含关键词”搜不到。
        _groupFilter.value = filter?.copy(query = filter.query.trim())?.takeIf { it.isActive }
    }

    // P1: 书架全量漫画（不过顶栏搜索/标签/全局筛选），相册式作者网格用。
    val allLibraryManga: StateFlow<List<LibraryManga>> = getLibraryManga.subscribe()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // P1: 公共库查中文名的状态（备注名编辑弹层用）。
    private val _aliasLookupState = MutableStateFlow<AliasLookupState>(AliasLookupState.Idle)
    val aliasLookupState: StateFlow<AliasLookupState> = _aliasLookupState

    // P1: 查中文名只留最新一次。换作者重查时先取消旧任务，并记下这次查的作者，
    // 免得退避重试中的旧结果（最长 7 秒）覆写新作者的候选。
    private var lookupAliasJob: Job? = null
    private var lookupAliasAuthor: String? = null

    fun lookupAlias(authorName: String) {
        lookupAliasJob?.cancel()
        lookupAliasAuthor = authorName
        lookupAliasJob = viewModelScope.launch {
            _aliasLookupState.value = AliasLookupState.Loading
            val romaji = authorName.toRomaji().takeIf { authorName.containsKana() }
            val result = authorAliasLookup.lookup(authorName, romaji)
            // 旧任务被取消后不一定立刻停（网络请求是阻塞调用）；返回时再校验
            // 还是不是当前这次查询的作者，不是就丢弃。
            if (lookupAliasAuthor != authorName) return@launch
            _aliasLookupState.value = when (result) {
                is AliasLookupResult.Success -> AliasLookupState.Success(result.candidates, result.fromCache)
                AliasLookupResult.Empty -> AliasLookupState.Empty
                AliasLookupResult.Offline -> AliasLookupState.Offline
                is AliasLookupResult.Error -> AliasLookupState.Error
            }
        }
    }

    fun resetAliasLookup() {
        // 换作者时连同取消进行中的查询，否则旧任务完成后会把旧作者的候选
        // 写进新作者的弹层（lookupAliasAuthor 置空是第二道防线）。
        lookupAliasJob?.cancel()
        lookupAliasAuthor = null
        _aliasLookupState.value = AliasLookupState.Idle
    }

    // 书架固定按用户自建分类（CATEGORY）分组；折叠集合保留。
    private val collapsedGroupKeys = MutableStateFlow(libraryPreferences.collapsedGroupKeys.get())

    private val displayPreferences = combine(
        libraryPreferences.categoryTabs.changes(),
        libraryPreferences.categoryNumberOfItems.changes(),
        libraryPreferences.showContinueReadingButton.changes(),
        ::DisplayPreferences,
    )

    private val hasActiveFilters = combine(
        getLibraryItemPreferencesFlow(),
        getTrackingFiltersFlow(),
    ) { prefs, trackFilters ->
        listOf(
            prefs.filterDownloaded,
            prefs.filterUnread,
            prefs.filterStarted,
            prefs.filterBookmarked,
            prefs.filterCompleted,
            prefs.filterIntervalCustom,
            *trackFilters.values.toTypedArray(),
        )
            .any { it != TriState.DISABLED }
    }
        .distinctUntilChanged()

    // Tracks are only used by tracker filters and the tracker score sort, and loading every track is slow on
    // large libraries
    private val tracks = combine(getCategories.subscribe(), getTrackingFiltersFlow()) { categories, trackingFilters ->
        trackingFilters.values.any { it != TriState.DISABLED } ||
            categories.any { it.sort.type == LibrarySort.Type.TrackerMean }
    }
        .distinctUntilChanged()
        .flatMapLatest { needsTracks -> if (needsTracks) getTracksPerManga.subscribe() else flowOf(emptyMap()) }

    // Shared separately so search, selection and dialog changes still reach [state] before the
    // first query result
    // kotlinx.coroutines 的 combine 具名重载最多 5 个 flow，
    // 这里把多路输入打包成 5 路（一个 Pair + 一个 Triple），避免超出重载上限导致编译失败。
    private val library = combine(
        combine(searchQuery.debounce(0.25.seconds), tagFilter, ::Pair),
        getCategories.subscribe(),
        getFavoritesFlow(),
        combine(tracks, getTrackingFiltersFlow(), getLibraryItemPreferencesFlow(), ::Triple),
        collapsedGroupKeys,
    ) { (searchQuery, tagFilter), categories, favorites, (tracksMap, trackingFilters, itemPreferences), collapsed ->
        val showSystemCategory = favorites.any { it.libraryManga.categories.contains(0) }
        // 书架固定按用户自建分类分组；点标签只做精确标签过滤，仍落在分类分桶里。
        val baseItems = favorites.applyFilters(tracksMap, trackingFilters, itemPreferences)
        val filteredFavorites = baseItems
            .let { libraryItems ->
                var result = libraryItems
                if (!searchQuery.isNullOrEmpty()) {
                    val queryNode = QueryNode.from(searchQuery)
                    result = result.filter { queryNode.matches(it) }
                }
                if (!tagFilter.isNullOrBlank()) {
                    val target = tagFilter.trim()
                    result = result.filter { item ->
                        item.libraryManga.manga.genre?.any { it.equals(target, ignoreCase = true) } == true
                    }
                }
                result
            }

        val data = LibraryData(
            isInitialized = true,
            showSystemCategory = showSystemCategory,
            categories = categories,
            favorites = filteredFavorites,
            tracksMap = tracksMap,
            loggedInTrackerIds = trackingFilters.keys,
        )

        // 分类分组：原分类分桶保留，空分类是否显示沿用既有偏好。
        val dynamicGroups = LibraryDynamicGrouping.build(
            items = filteredFavorites,
            mode = LibraryGroupingMode.CATEGORY,
            categories = categories,
            collapsedGroupKeys = collapsed,
            dynamicGroupsAtBottom = true,
            includeEmptyCategories = true,
        )

        // Fork (personal use, V2): 数据变化使排序缓存失效。
        onLibraryDataChanged()
        // Fork V4.6.21：书架数据变化时按约 2 小时间隔轮换搜索提示。
        maybeRefreshSearchHint(baseItems)
        Library(
            data = data,
            groupedFavorites = filteredFavorites
                .applyGrouping(
                    categories = categories,
                    showSystemCategory = showSystemCategory,
                    hiddenCategoryIds = hiddenCategoryIds.value,
                ),
            groups = dynamicGroups,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope + subscriberGate, SharingStarted.Eagerly, null)

    // 6 路输入打包成 4 路（嵌套 Pair/Triple），避免超出 combine 5 参上限。
    val state: StateFlow<State> = combine(
        library,
        // 标签过滤与搜索/选择/弹窗一起打包（嵌套 Pair，避免超出 combine 5 参上限）。
        combine(
            combine(searchQuery, selection, ::Pair),
            combine(dialog, tagFilter, pendingTagJump, tagReturnManga, ::TagJumpState),
            ::Pair,
        ),
        combine(activeCategoryIndex, displayPreferences, hasActiveFilters, ::Triple),
        // 折叠集合必须直接进 state：CATEGORY 模式下 library.build 不因折叠改变分组内容，
        // 若只靠 library 间接带出，点箭头不会触发 state 重算，折叠/展开就没反应。
        combine(groupSortOverrides, libraryPreferences.hopperPosition.changes(), collapsedGroupKeys, ::Triple),
        searchHint,
    ) { library, searchState, indexState, sortAndHopper, hint ->
        // lambda 参数不支持嵌套解构，解构移到函数体内用 val 完成（Kotlin 解构不支持嵌套 pattern）。
        val (searchAndSelection, tagJumpState) = searchState
        val (searchQuery, selection) = searchAndSelection
        val (dialog, tagFilter, pendingTagJump, tagReturnManga) = tagJumpState
        val (activeCategoryIndex, display, hasActiveFilters) = indexState
        val (overrides, hopperPosition, collapsedGroupKeys) = sortAndHopper
        // 空态派生：正在按标签过滤但一个都没筛到。
        val tagGroupNotFound = !tagFilter.isNullOrBlank() && library?.data?.favorites?.isEmpty() == true
        State(
            isLoading = library == null,
            searchQuery = searchQuery,
            searchHint = hint,
            tagFilter = tagFilter,
            tagGroupNotFound = tagGroupNotFound,
            pendingTagGroupJump = pendingTagJump,
            tagReturnMangaId = tagReturnManga?.mangaId,
            tagReturnMangaTitle = tagReturnManga?.title,
            tagReturnMangaSourceId = tagReturnManga?.sourceId,
            selection = selection,
            hasActiveFilters = hasActiveFilters,
            showCategoryTabs = display.showCategoryTabs,
            showMangaCount = display.showMangaCount,
            showMangaContinueButton = display.showMangaContinueButton,
            dialog = dialog,
            libraryData = library?.data ?: LibraryData(),
            activeCategoryIndex = activeCategoryIndex,
            groupedFavorites = library?.groupedFavorites.orEmpty(),
            displayedGroups = library?.groups.orEmpty(),
            collapsedGroups = collapsedGroupKeys,
            hopperPosition = hopperPosition,
            groupSortOverrides = overrides,
        )
    }
        .stateIn(viewModelScope + subscriberGate, subscriberGate.whileSubscribed(5.seconds), State())

    private data class DisplayPreferences(
        val showCategoryTabs: Boolean,
        val showMangaCount: Boolean,
        val showMangaContinueButton: Boolean,
    )

    private data class Library(
        val data: LibraryData,
        val groupedFavorites: Map<Category, List</* LibraryItem */ Long>>,
        val groups: List<LibraryGroup>,
    )

    private fun List<LibraryItem>.applyFilters(
        trackMap: Map<Long, List<Track>>,
        trackingFilter: Map<Long, TriState>,
        preferences: ItemPreferences,
    ): List<LibraryItem> {
        val downloadedOnly = preferences.globalFilterDownloaded
        val skipOutsideReleasePeriod = preferences.skipOutsideReleasePeriod
        val filterDownloaded = if (downloadedOnly) TriState.ENABLED_IS else preferences.filterDownloaded
        val filterUnread = preferences.filterUnread
        val filterStarted = preferences.filterStarted
        val filterBookmarked = preferences.filterBookmarked
        val filterCompleted = preferences.filterCompleted
        val filterIntervalCustom = preferences.filterIntervalCustom

        val isNotLoggedInAnyTrack = trackingFilter.isEmpty()

        val excludedTracks = trackingFilter.mapNotNull { if (it.value == TriState.ENABLED_NOT) it.key else null }
        val includedTracks = trackingFilter.mapNotNull { if (it.value == TriState.ENABLED_IS) it.key else null }
        val trackFiltersIsIgnored = includedTracks.isEmpty() && excludedTracks.isEmpty()

        val filterFnDownloaded: (LibraryItem) -> Boolean = {
            applyFilter(filterDownloaded) { it.isLocal || it.downloadCount > 0 }
        }

        val filterFnUnread: (LibraryItem) -> Boolean = {
            applyFilter(filterUnread) { it.libraryManga.unreadCount > 0 }
        }

        val filterFnStarted: (LibraryItem) -> Boolean = {
            applyFilter(filterStarted) { it.libraryManga.hasStarted }
        }

        val filterFnBookmarked: (LibraryItem) -> Boolean = {
            applyFilter(filterBookmarked) { it.libraryManga.hasBookmarks }
        }

        val filterFnCompleted: (LibraryItem) -> Boolean = {
            applyFilter(filterCompleted) { it.libraryManga.manga.status.toInt() == SManga.COMPLETED }
        }

        val filterFnIntervalCustom: (LibraryItem) -> Boolean = {
            if (skipOutsideReleasePeriod) {
                applyFilter(filterIntervalCustom) { it.libraryManga.manga.fetchInterval < 0 }
            } else {
                true
            }
        }

        val filterFnTracking: (LibraryItem) -> Boolean = tracking@{ item ->
            if (isNotLoggedInAnyTrack || trackFiltersIsIgnored) return@tracking true

            val mangaTracks = trackMap[item.id].orEmpty().map { it.trackerId }

            val isExcluded = excludedTracks.isNotEmpty() && mangaTracks.fastAny { it in excludedTracks }
            val isIncluded = includedTracks.isEmpty() || mangaTracks.fastAny { it in includedTracks }

            !isExcluded && isIncluded
        }

        return fastFilter {
            filterFnDownloaded(it) &&
                filterFnUnread(it) &&
                filterFnStarted(it) &&
                filterFnBookmarked(it) &&
                filterFnCompleted(it) &&
                filterFnIntervalCustom(it) &&
                filterFnTracking(it)
        }
    }

    private fun List<LibraryItem>.applyGrouping(
        categories: List<Category>,
        showSystemCategory: Boolean,
        hiddenCategoryIds: Set<Long> = emptySet(),
    ): Map<Category, List</* LibraryItem */ Long>> {
        val groupCache = mutableMapOf</* Category */ Long, MutableList</* LibraryItem */ Long>>()
        forEach { item ->
            item.libraryManga.categories.forEach { categoryId ->
                groupCache.getOrPut(categoryId) { mutableListOf() }.add(item.id)
            }
        }
        // 隐藏分类过滤：沿用原 showSystemCategory 判断，再剔除偏好中标记隐藏的 id。
        return categories
            .filter { (showSystemCategory || !it.isSystemCategory) && it.id !in hiddenCategoryIds }
            .associateWith { groupCache[it.id]?.toList().orEmpty() }
    }

    // Fork (personal use, V2): per-category lazy sorting.
    //
    // Upstream sorted EVERY category on every library emission (one collator
    // sort per category over all 2055 items), which is what made switching
    // tabs feel laggy. Now grouping only buckets ids, and a category's ids
    // are sorted the first time that category is actually shown (or used by
    // selection), then cached. The cache is dropped whenever the library
    // data changes, so a new sort mode / new manga is always picked up.
    // The map is a ConcurrentHashMap and the version is volatile because the
    // cache is filled on the main thread (composition) and dropped on the
    // Default dispatcher (the library flow).
    private data class SortCacheKey(
        // 动态分组下为 group.key；CATEGORY 维度保留原数字 id 字符串以兼容既有调用点。
        val categoryId: String,
        val groupKey: String,
        val sortType: LibrarySort.Type,
        val ascending: Boolean,
        val randomSeed: Int,
        val dataVersion: Int,
    )

    private val sortedIdsCache = ConcurrentHashMap<SortCacheKey, List<Long>>()

    @Volatile
    private var libraryDataVersion = 0

    private fun onLibraryDataChanged() {
        libraryDataVersion++
        sortedIdsCache.clear()
    }

    /**
     * Fork V4.6.21：轮换搜索提示。书架为空 → 不显示（null，回落默认 placeholder）。
     * 提示为空（首次打开）或上次生成超过约 2 小时 → 从当前书架数据里重新随机挑一个。
     * 在 library 流的 combine 里调用（挂起上下文）；挑图源名时要查一次
     * sourceManager.getOrStub（挂起函数），只在需要轮换时才查。
     */
    private suspend fun maybeRefreshSearchHint(items: List<LibraryItem>) {
        val now = System.currentTimeMillis()
        if (items.isEmpty()) {
            searchHint.value = null
            lastSearchHintTime = now
            return
        }
        if (searchHint.value != null && now - lastSearchHintTime < SEARCH_HINT_ROTATE_INTERVAL_MS) return
        searchHint.value = pickSearchHint(items)?.let { "「$it」" }
        lastSearchHintTime = now
    }

    /**
     * J2K 同款随机挑法（轻量版）：图源名 / 标题 / 作者 / 标签四选一。
     * J2K 还会从最近漫画的标签里挑最热门的一个，标签多时拼两个短标签；
     * 这里只有书架数据的 genre 列表，就从全部标签里随机挑，标签多时
     * 一半概率拼两个短标签。标题截断 30 字（J2K 的 chopByWords 同等长度）。
     * 返回的都是书架里的真实数据，绝不是写死的示例。
     */
    private suspend fun pickSearchHint(items: List<LibraryItem>): String? {
        val mangas = items.map { it.libraryManga.manga }
        val candidates = listOfNotNull(
            // 图源名
            mangas.map { it.source }.distinct().randomOrNull()
                ?.let { sourceManager.getOrStub(it).name.takeIf { name -> name.isNotBlank() } },
            // 标题
            mangas.randomOrNull()?.title?.take(30)?.takeIf { it.isNotBlank() },
            // 作者
            mangas.mapNotNull { it.author?.takeIf { author -> author.isNotBlank() } }.randomOrNull(),
            // 标签
            pickHintTag(mangas.flatMap { it.genre.orEmpty() }.map { it.trim() }.filter { it.isNotBlank() }),
        )
        return candidates.randomOrNull()
    }

    private fun pickHintTag(tags: List<String>): String? {
        val distinct = tags.distinct()
        if (distinct.isEmpty()) return null
        if (distinct.size > 6 && Random.nextBoolean()) {
            val shortest = distinct.sortedBy { it.length }
            val first = shortest.randomOrNull() ?: return null
            val second = shortest.filter { it != first }.randomOrNull() ?: return null
            return "$first, $second"
        }
        return distinct.randomOrNull()
    }

    /**
     * V4.4 动态分组：为一个分组准备排序缓存键并走与分类一致的懒排序。
     * 分组 key 形如 "category:<id>" / "author:<name>" / "tag:<name>" / "source:<name>" /
     * "status:<n>" / "ungrouped:<id>"，保证不同维度同名 key 不串缓存。
     */
    private fun sortedIdsForGroup(
        group: LibraryGroup,
        ids: List<Long>,
        sort: LibrarySort,
        data: LibraryData,
    ): List<Long> {
        val key = SortCacheKey(
            categoryId = group.key,
            groupKey = group.key,
            sortType = sort.type,
            ascending = sort.isAscending,
            randomSeed = libraryPreferences.randomSortSeed.get(),
            dataVersion = libraryDataVersion,
        )
        sortedIdsCache[key]?.let { return it }
        val sorted = sortIdsWith(sort, ids, data.favoritesById, data.tracksMap, data.loggedInTrackerIds)
        sortedIdsCache[key] = sorted
        return sorted
    }

    /**
     * 对任意分组的 id 列表按 [sort] 排序。从原 sortCategoryIds 抽出共用 comparator，
     * 保证原分类排序行为逐字不变（仍调用同一实现）。
     */
    private fun sortIdsWith(
        sort: LibrarySort,
        ids: List<Long>,
        favoritesById: Map<Long, LibraryItem>,
        trackMap: Map<Long, List<Track>>,
        loggedInTrackerIds: Set<Long>,
    ): List<Long> {
        if (sort.type == LibrarySort.Type.Random) {
            return ids.shuffled(Random(libraryPreferences.randomSortSeed.get()))
        }

        // The collator already ignores case, and lowercasing on every comparison is slow on large libraries
        val sortAlphabetically: (LibraryItem, LibraryItem) -> Int = { manga1, manga2 ->
            manga1.libraryManga.manga.title.compareToWithCollator(manga2.libraryManga.manga.title)
        }

        val defaultTrackerScoreSortValue = -1.0
        val trackerScores by lazy {
            val trackerMap = trackerManager.getAll(loggedInTrackerIds).associateBy { e -> e.id }
            trackMap.mapValues { entry ->
                when {
                    entry.value.isEmpty() -> null
                    else ->
                        entry.value
                            .mapNotNull { trackerMap[it.trackerId]?.get10PointScore(it) }
                            .average()
                }
            }
        }

        fun LibrarySort.comparator(): Comparator<LibraryItem> = Comparator { manga1, manga2 ->
            when (this.type) {
                LibrarySort.Type.Alphabetical -> {
                    sortAlphabetically(manga1, manga2)
                }
                LibrarySort.Type.LastRead -> {
                    compareValues(manga1.libraryManga.lastRead, manga2.libraryManga.lastRead)
                }
                LibrarySort.Type.LastUpdate -> {
                    compareValues(manga1.libraryManga.manga.lastUpdate, manga2.libraryManga.manga.lastUpdate)
                }
                LibrarySort.Type.UnreadCount -> when {
                    manga1.libraryManga.unreadCount == manga2.libraryManga.unreadCount -> 0
                    manga1.libraryManga.unreadCount == 0L -> if (this.isAscending) 1 else -1
                    manga2.libraryManga.unreadCount == 0L -> if (this.isAscending) -1 else 1
                    else -> manga1.libraryManga.unreadCount.compareTo(manga2.libraryManga.unreadCount)
                }
                LibrarySort.Type.TotalChapters -> {
                    manga1.libraryManga.totalChapters.compareTo(manga2.libraryManga.totalChapters)
                }
                LibrarySort.Type.LatestChapter -> {
                    compareValues(manga1.libraryManga.latestUpload, manga2.libraryManga.latestUpload)
                }
                LibrarySort.Type.ChapterFetchDate -> {
                    compareValues(manga1.libraryManga.chapterFetchedAt, manga2.libraryManga.chapterFetchedAt)
                }
                LibrarySort.Type.DateAdded -> {
                    compareValues(manga1.libraryManga.manga.favoriteAt, manga2.libraryManga.manga.favoriteAt)
                }
                LibrarySort.Type.TrackerMean -> {
                    val item1Score = trackerScores[manga1.id] ?: defaultTrackerScoreSortValue
                    val item2Score = trackerScores[manga2.id] ?: defaultTrackerScoreSortValue
                    item1Score.compareTo(item2Score)
                }
                LibrarySort.Type.Random -> {
                    // Random handled above
                    0
                }
            }
        }

        val comparator = sort.comparator()
            .let { if (sort.isAscending) it else it.reversed() }

        return ids.mapNotNull { favoritesById[it] }
            .sortedWith(comparator)
            .map { it.id }
    }

    /**
     * Fork (personal use, V2): items of one category, in display order.
     * Only this category is sorted (and only once per library-data version);
     * other categories are untouched until they are shown.
     */
    fun getItemsForCategory(category: Category): List<LibraryItem> {
        val state = state.value
        val ids = state.getIdsForCategory(category)
        if (ids.isEmpty()) return emptyList()
        val sortedIds = sortedIdsForCategory(category, ids, state.libraryData)
        return sortedIds.mapNotNull { state.libraryData.favoritesById[it] }
            // P1: 组内筛选只对当前分组生效。
            .applyGroupFilterFor(category.id)
    }

    /**
     * V4.4 动态分组：取一个虚拟/真实分组的条目，按当前维度对应的排序键走 V2 懒排序缓存。
     * 非 CATEGORY 维度回退全局排序（LibrarySort），不修改数据库。
     */
    fun getItemsForGroup(group: LibraryGroup): List<LibraryItem> {
        val state = state.value
        val ids = state.getIdsForGroup(group)
        if (ids.isEmpty()) return emptyList()
        val sort = currentGroupSort(group.key)
        val sortedIds = sortedIdsForGroup(group, ids, sort, state.libraryData)
        // P1: 组内筛选只对当前分组生效；key 是 "category:<id>" 才有对应分组。
        val categoryId = group.key.removePrefix("category:").toLongOrNull()
        return sortedIds.mapNotNull { state.libraryData.favoritesById[it] }
            .applyGroupFilterFor(categoryId)
    }

    fun getItemsForCategoryId(categoryId: Long?): List<LibraryItem> {
        if (categoryId == null) return emptyList()
        val category = state.value.displayedCategories.find { it.id == categoryId }
            ?: return emptyList()
        return getItemsForCategory(category)
    }

    // P1: 组内筛选只对当前分组生效（其他分组原样返回）。
    private fun List<LibraryItem>.applyGroupFilterFor(categoryId: Long?): List<LibraryItem> {
        val filter = _groupFilter.value ?: return this
        if (categoryId == null || categoryId != state.value.activeCategory?.id) return this
        return fastFilter { it.matchesGroupFilter(filter) }
    }

    private fun LibraryItem.matchesGroupFilter(filter: GroupFilter): Boolean {
        if (filter.query.isNotBlank() &&
            !libraryManga.manga.title.contains(filter.query, ignoreCase = true)
        ) {
            return false
        }
        if (filter.unreadOnly && unreadCount <= 0) return false
        // 已下载沿用全局筛选语义：本地书或有下载章节都算。
        if (filter.downloadedOnly && !(isLocal || downloadCount > 0)) return false
        return true
    }

    /**
     * P1: 相册式作者网格的行数据。按 Manga.author 归组（多作者合写逐段归组，
     * 沿用 P0 逻辑）；显示名取分组备注名（有则用），封面取该作者第一本书；
     * categoryIds 供点格跳转（1 个直达分组，多个/0 个进作者页）。
     * 按罗马音（假名作者）或显示名排序。
     */
    fun getAuthorGridEntries(libraryManga: List<LibraryManga>): List<AuthorGridEntry> {
        val categories = state.value.libraryData.categories
        val byAuthor = linkedMapOf<String, MutableList<LibraryManga>>()
        libraryManga.forEach { item ->
            splitAuthorNames(item.manga.author.orEmpty()).forEach { name ->
                byAuthor.getOrPut(name) { mutableListOf() } += item
            }
        }
        return byAuthor.entries.map { (name, items) ->
            val matchedCategories = categories.filter { category ->
                splitAuthorNames(category.name).any { it == name }
            }
            val alias = matchedCategories.firstNotNullOfOrNull { category ->
                category.alias?.takeIf { it.isNotBlank() }
            }
            AuthorGridEntry(
                name = name,
                displayName = alias ?: name,
                romaji = name.toRomaji().takeIf { name.containsKana() },
                count = items.size,
                cover = items.firstOrNull()?.manga?.asMangaCover(),
                categoryIds = matchedCategories.map { it.id },
            )
        }.sortedBy { (it.romaji ?: it.displayName).lowercase() }
    }

    private fun sortedIdsForCategory(
        category: Category,
        ids: List<Long>,
        data: LibraryData,
    ): List<Long> {
        val key = SortCacheKey(
            categoryId = category.id.toString(),
            groupKey = "category:${category.id}",
            sortType = category.sort.type,
            ascending = category.sort.isAscending,
            randomSeed = libraryPreferences.randomSortSeed.get(),
            dataVersion = libraryDataVersion,
        )
        sortedIdsCache[key]?.let { return it }
        val sorted = sortCategoryIds(category, ids, data.favoritesById, data.tracksMap, data.loggedInTrackerIds)
        sortedIdsCache[key] = sorted
        return sorted
    }

    private fun sortCategoryIds(
        category: Category,
        ids: List<Long>,
        favoritesById: Map<Long, LibraryItem>,
        trackMap: Map<Long, List<Track>>,
        loggedInTrackerIds: Set<Long>,
    ): List<Long> {
        // 手动排序模式下直接返回手排顺序，避免按分类 sort flags 的懒排序覆盖手排结果。
        val manualOrder = libraryPreferences.libraryManualSortOrder.get()
        if (manualOrder.isNotEmpty()) {
            val orderIndex = manualOrder.withIndex().associate { it.value to it.index }
            val (known, unknown) = ids.partition { it in orderIndex }
            return known.sortedBy { orderIndex[it] } + unknown
        }

        if (category.sort.type == LibrarySort.Type.Random) {
            return ids.shuffled(Random(libraryPreferences.randomSortSeed.get()))
        }

        // The collator already ignores case, and lowercasing on every comparison is slow on large libraries
        val sortAlphabetically: (LibraryItem, LibraryItem) -> Int = { manga1, manga2 ->
            manga1.libraryManga.manga.title.compareToWithCollator(manga2.libraryManga.manga.title)
        }

        val defaultTrackerScoreSortValue = -1.0
        val trackerScores by lazy {
            val trackerMap = trackerManager.getAll(loggedInTrackerIds).associateBy { e -> e.id }
            trackMap.mapValues { entry ->
                when {
                    entry.value.isEmpty() -> null
                    else ->
                        entry.value
                            .mapNotNull { trackerMap[it.trackerId]?.get10PointScore(it) }
                            .average()
                }
            }
        }

        fun LibrarySort.comparator(): Comparator<LibraryItem> = Comparator { manga1, manga2 ->
            when (this.type) {
                LibrarySort.Type.Alphabetical -> {
                    sortAlphabetically(manga1, manga2)
                }
                LibrarySort.Type.LastRead -> {
                    compareValues(manga1.libraryManga.lastRead, manga2.libraryManga.lastRead)
                }
                LibrarySort.Type.LastUpdate -> {
                    compareValues(manga1.libraryManga.manga.lastUpdate, manga2.libraryManga.manga.lastUpdate)
                }
                LibrarySort.Type.UnreadCount -> when {
                    // Ensure unread content comes first
                    manga1.libraryManga.unreadCount == manga2.libraryManga.unreadCount -> 0
                    manga1.libraryManga.unreadCount == 0L -> if (this.isAscending) 1 else -1
                    manga2.libraryManga.unreadCount == 0L -> if (this.isAscending) -1 else 1
                    else -> manga1.libraryManga.unreadCount.compareTo(manga2.libraryManga.unreadCount)
                }
                LibrarySort.Type.TotalChapters -> {
                    manga1.libraryManga.totalChapters.compareTo(manga2.libraryManga.totalChapters)
                }
                LibrarySort.Type.LatestChapter -> {
                    compareValues(manga1.libraryManga.latestUpload, manga2.libraryManga.latestUpload)
                }
                LibrarySort.Type.ChapterFetchDate -> {
                    compareValues(manga1.libraryManga.chapterFetchedAt, manga2.libraryManga.chapterFetchedAt)
                }
                LibrarySort.Type.DateAdded -> {
                    compareValues(manga1.libraryManga.manga.favoriteAt, manga2.libraryManga.manga.favoriteAt)
                }
                LibrarySort.Type.TrackerMean -> {
                    val item1Score = trackerScores[manga1.id] ?: defaultTrackerScoreSortValue
                    val item2Score = trackerScores[manga2.id] ?: defaultTrackerScoreSortValue
                    item1Score.compareTo(item2Score)
                }
                LibrarySort.Type.Random -> {
                    error("Why Are We Still Here? Just To Suffer?")
                }
            }
        }

        val manga = ids.mapNotNull { favoritesById[it] }

        val comparator = category.sort.comparator()
            .let { if (category.sort.isAscending) it else it.reversed() }
            .thenComparator(sortAlphabetically)

        return manga.sortedWith(comparator).map { it.id }
    }

    private fun getLibraryItemPreferencesFlow(): Flow<ItemPreferences> {
        return combine(
            libraryPreferences.downloadBadge.changes(),
            libraryPreferences.unreadBadge.changes(),
            libraryPreferences.localBadge.changes(),
            libraryPreferences.languageBadge.changes(),
            // 新增：更新时间角标偏好流
            libraryPreferences.showLastUpdatedBadge.changes(),
            libraryPreferences.autoUpdateMangaRestrictions.changes(),

            preferences.downloadedOnly.changes(),
            libraryPreferences.filterDownloaded.changes(),
            libraryPreferences.filterUnread.changes(),
            libraryPreferences.filterStarted.changes(),
            libraryPreferences.filterBookmarked.changes(),
            libraryPreferences.filterCompleted.changes(),
            libraryPreferences.filterIntervalCustom.changes(),
        ) {
            ItemPreferences(
                downloadBadge = it[0] as Boolean,
                unreadBadge = it[1] as Boolean,
                localBadge = it[2] as Boolean,
                languageBadge = it[3] as Boolean,
                showLastUpdatedBadge = it[4] as Boolean,
                skipOutsideReleasePeriod = LibraryPreferences.MANGA_OUTSIDE_RELEASE_PERIOD in (it[5] as Set<*>),
                globalFilterDownloaded = it[6] as Boolean,
                filterDownloaded = it[7] as TriState,
                filterUnread = it[8] as TriState,
                filterStarted = it[9] as TriState,
                filterBookmarked = it[10] as TriState,
                filterCompleted = it[11] as TriState,
                filterIntervalCustom = it[12] as TriState,
            )
        }
    }

    private fun getFavoritesFlow(): Flow<List<LibraryItem>> {
        return combine(
            getLibraryManga.subscribe(),
            getLibraryItemPreferencesFlow(),
            downloadCache.changes.pausedWhileUnsubscribed(),
        ) { libraryManga, preferences, _ ->
            val sources = libraryManga
                .mapTo(mutableSetOf()) { it.manga.source }
                .associateWith { sourceManager.getOrStub(it) }
            // Fork: download counts are expensive on a ~1000-entry library
            // (one query per manga) and are only needed for the download badge
            // or the downloaded filter — same gating idea as tracks above.
            // When neither is on, every manga simply reports 0 downloads.
            val needsDownloadCounts = preferences.downloadBadge ||
                preferences.filterDownloaded != TriState.DISABLED ||
                preferences.globalFilterDownloaded
            // 日漫翻译角标：有译文缓存的书 id 集合（目录聚合，无 DB 字段）。
            val translatedMangaIds = mangaPageTranslator
                .translationCacheUsageByManga()
                .mapTo(mutableSetOf()) { it.mangaId }
            val downloadCounts = if (needsDownloadCounts) {
                downloadManager.getDownloadCounts(libraryManga.map { it.manga })
            } else {
                emptyMap()
            }
            libraryManga.map { manga ->
                val source = sources.getValue(manga.manga.source)
                val downloadCount = downloadCounts[manga.id] ?: 0
                LibraryItem(
                    libraryManga = manga,
                    downloadCount = downloadCount,
                    unreadCount = manga.unreadCount,
                    isLocal = manga.manga.isLocal(),
                    sourceName = source.name.lowercase(),
                    sourceLanguage = source.lang,
                    badges = LibraryItem.Badges(
                        downloadCount = if (preferences.downloadBadge) {
                            downloadCount
                        } else {
                            0
                        },
                        unreadCount = if (preferences.unreadBadge) {
                            manga.unreadCount
                        } else {
                            0
                        },
                        isLocal = if (preferences.localBadge) {
                            manga.manga.isLocal()
                        } else {
                            false
                        },
                        sourceLanguage = if (preferences.languageBadge) {
                            source.lang
                        } else {
                            ""
                        },
                        // 新增：更新时间取最近一次章节抓取时间，回退到最新上传时间；"x 小时前/昨天/日期"文本在渲染层用 relativeTimeSpanString 格式化
                        hasTranslation = manga.id in translatedMangaIds,
                        lastUpdated = if (preferences.showLastUpdatedBadge) {
                            (manga.chapterFetchedAt ?: manga.latestUpload)?.toEpochMilliseconds()
                        } else {
                            null
                        },
                    ),
                )
            }
        }
    }

    /**
     * Flow of tracking filter preferences
     *
     * @return map of track id with the filter value
     */
    private fun getTrackingFiltersFlow(): Flow<Map<Long, TriState>> {
        return trackerManager.loggedInTrackersFlow().flatMapLatest { loggedInTrackers ->
            if (loggedInTrackers.isEmpty()) {
                flowOf(emptyMap())
            } else {
                val filterFlows = loggedInTrackers.map { tracker ->
                    libraryPreferences.filterTracking(tracker.id.toInt()).changes().map { tracker.id to it }
                }
                combine(filterFlows) { it.toMap() }
            }
        }
    }

    private suspend fun getCategoryIds(manga: Manga): Set<Long> {
        return state.value.libraryData.favoritesById[manga.id]
            ?.libraryManga
            ?.categories
            // The library reports no category as 0
            ?.filterTo(mutableSetOf()) { it != 0L }
            ?: getCategories.await(manga.id).mapTo(mutableSetOf()) { it.id }
    }

    suspend fun getNextUnreadChapter(manga: Manga): Chapter? {
        val chapters = getChaptersByMangaId.await(manga.id, applyScanlatorFilter = true)
        return withContext(Dispatchers.Default) { chapters.getNextUnread(manga, downloadManager) }
    }

    /**
     * Queues the amount specified of unread chapters from the list of selected manga
     */
    fun performDownloadAction(action: DownloadAction) {
        when (action) {
            DownloadAction.NEXT_1_CHAPTER -> downloadNextChapters(1)
            DownloadAction.NEXT_5_CHAPTERS -> downloadNextChapters(5)
            DownloadAction.NEXT_10_CHAPTERS -> downloadNextChapters(10)
            DownloadAction.NEXT_25_CHAPTERS -> downloadNextChapters(25)
            DownloadAction.UNREAD_CHAPTERS -> downloadNextChapters(null)
            DownloadAction.BOOKMARKED_CHAPTERS -> downloadBookmarkedChapters()
        }
        clearSelection()
    }

    private fun downloadNextChapters(amount: Int?) {
        val mangas = selectedManga
        appScope.launch {
            mangas.forEach { manga ->
                val chapters = getNextChapters.await(manga.id)
                    .filterNotQueuedOrDownloaded(manga)
                    .let { if (amount != null) it.take(amount) else it }

                downloadManager.downloadChapters(manga, chapters)
            }
        }
    }

    private fun downloadBookmarkedChapters() {
        val mangas = selectedManga
        appScope.launch {
            mangas.forEach { manga ->
                val chapters = getBookmarkedChaptersByMangaId.await(manga.id)
                    .filterNotQueuedOrDownloaded(manga)
                downloadManager.downloadChapters(manga, chapters)
            }
        }
    }

    private fun List<Chapter>.filterNotQueuedOrDownloaded(manga: Manga): List<Chapter> {
        val queuedDownloads = downloadManager.getQueuedDownloadsByChapterId()
        val downloadedChapterIds = downloadManager.getDownloadedChapterIds(this, manga)
        return fastFilterNot { it.id in queuedDownloads || it.id in downloadedChapterIds }
    }

    /**
     * Marks mangas' chapters read status.
     */
    fun markReadSelection(read: Boolean) {
        val selection = selectedManga
        appScope.launch {
            selection.forEach { manga ->
                setReadStatus.await(
                    manga = manga,
                    read = read,
                )
            }
        }
        clearSelection()
    }

    /**
     * Remove the selected manga.
     *
     * @param mangas the list of manga to delete.
     * @param deleteFromLibrary whether to delete manga from library.
     * @param deleteChapters whether to delete downloaded chapters.
     */
    fun removeMangas(mangas: List<Manga>, deleteFromLibrary: Boolean, deleteChapters: Boolean) {
        appScope.launch {
            if (deleteFromLibrary) {
                val toDelete = mangas.map {
                    it.removeCovers(coverCache)
                    MangaUpdate(it.id) {
                        favoriteAt = null
                    }
                }
                updateManga.awaitAll(toDelete)
            }

            if (deleteChapters) {
                mangas.forEach { manga ->
                    val source = sourceManager.get(manga.source) as? HttpSource
                    if (source != null) {
                        downloadManager.deleteManga(manga, source)
                    }
                }
            }
        }
    }

    /**
     * Bulk update categories of manga using old and new common categories.
     *
     * Fork: the assignments are now written in a single database transaction
     * ([SetMangaCategories.awaitAll]) instead of one transaction per manga,
     * which is what made moving a large selection slow and churny.
     *
     * @param mangaList the list of manga to move.
     * @param addCategories the categories to add for all mangas.
     * @param removeCategories the categories to remove in all mangas.
     */
    fun setMangaCategories(mangaList: List<Manga>, addCategories: List<Long>, removeCategories: List<Long>) {
        appScope.launch {
            val assignments = mangaList.associate { manga ->
                val categoryIds = getCategoryIds(manga)
                    .subtract(removeCategories.toSet())
                    .plus(addCategories)
                    .toList()
                manga.id to categoryIds
            }
            setMangaCategories.awaitAll(assignments)
        }
    }

    /**
     * Fork: create a new category from inside the Change-Category dialog and
     * immediately assign the current selection to it, instead of forcing Boss
     * to leave the library, create the category in Settings, come back, and
     * re-select everything. The new category id is looked up by name after
     * creation (names are unique — the dialog already validates that).
     */
    fun createCategoryAndAssign(name: String, mangaList: List<Manga>) {
        if (name.isBlank() || mangaList.isEmpty()) return
        appScope.launch {
            when (createCategoryWithName.await(name)) {
                is CreateCategoryWithName.Result.InternalError -> return@launch
                else -> {}
            }
            val newCategoryId = getCategories.await().firstOrNull { it.name == name }?.id
                ?: return@launch
            val assignments = mangaList.associate { manga ->
                val categoryIds = (getCategoryIds(manga) + newCategoryId).toList()
                manga.id to categoryIds
            }
            setMangaCategories.awaitAll(assignments)
        }
        clearSelection()
    }

    /**
     * Fork: run the opt-in auto-group by author pass (see
     * [GroupLibraryByAuthor]). Called automatically once per session while
     * the "Auto-group by author" preference is on, and can be re-triggered by
     * toggling that preference off and on again.
     */
    fun groupLibraryByAuthor() {
        appScope.launch {
            val result = groupLibraryByAuthor.await()
            logcat(LogPriority.INFO) {
                "Auto-group by author: grouped=${result.grouped} " +
                    "categoriesCreated=${result.categoriesCreated} " +
                    "skippedManual=${result.skippedManual} skippedUnknown=${result.skippedUnknown}"
            }
        }
    }

    fun getDisplayMode(): PreferenceMutableState<LibraryDisplayMode> {
        return libraryPreferences.displayMode.asState(viewModelScope)
    }

    // 隐藏分类的读写。写入后立刻更新内存 flow，让分组结果随偏好变化刷新。
    fun setCategoryHidden(id: Long, hidden: Boolean) {
        val current = libraryPreferences.hiddenCategoryIds.get()
        val updated = if (hidden) current + id else current - id
        libraryPreferences.hiddenCategoryIds.set(updated)
        hiddenCategoryIds.value = updated
    }

    fun getHiddenCategoryIds(): Set<Long> = libraryPreferences.hiddenCategoryIds.get()

    // P0: 置顶分组切换（置顶时追加到列表尾部，取消置顶时移除）；不改原有分组顺序和数据。
    fun toggleCategoryPinned(id: Long) {
        val current = _pinnedCategoryIds.value
        val updated = if (id in current) current - id else current + id
        libraryPreferences.pinnedCategoryIds.set(updated)
        _pinnedCategoryIds.value = updated
    }

    fun isCategoryPinned(id: Long): Boolean = id in _pinnedCategoryIds.value

    // P0: 记录最近打开的分组：去重、最新在前、最多保留 MAX_RECENT_CATEGORIES 个；
    // 已是第一位时不重复写偏好。
    private fun recordRecentCategory(id: Long) {
        val current = _recentCategoryIds.value
        if (current.firstOrNull() == id) return
        val updated = (listOf(id) + current.filterNot { it == id }).take(MAX_RECENT_CATEGORIES)
        libraryPreferences.recentCategoryIds.set(updated)
        _recentCategoryIds.value = updated
    }

    // P0: 设置/清除分组的中文备注名（alias 为 null 或空字符串表示清除）。
    fun setCategoryAlias(categoryId: Long, alias: String?) {
        viewModelScope.launch {
            setCategoryAlias.await(categoryId, alias)
        }
    }

    // 书架漫画手动排序顺序的读写。顺序变化后必须让 libraryDataVersion 递增并清空缓存。
    fun setManualSortOrder(order: List<Long>) {
        libraryPreferences.libraryManualSortOrder.set(order)
        onLibraryDataChanged()
    }

    fun getManualSortOrder(): List<Long> = libraryPreferences.libraryManualSortOrder.get()

    fun getColumnsForOrientation(isLandscape: Boolean): PreferenceMutableState<Int> {
        return (if (isLandscape) libraryPreferences.landscapeColumns else libraryPreferences.portraitColumns)
            .asState(viewModelScope)
    }

    fun getRandomLibraryItemForCurrentCategory(): LibraryItem? {
        val state = state.value
        return getItemsForCategoryId(state.activeCategory?.id).randomOrNull()
    }

    fun showSettingsDialog() {
        dialog.update { Dialog.SettingsSheet }
    }

    private data class LastSelection(val categoryId: Long, val mangaId: Long)

    private var lastSelection: LastSelection? = null

    /**
     * Reads from [selection] rather than [state], which is derived asynchronously and can still
     * hold the previous selection immediately after a toggle.
     */
    private val selectedManga: List<Manga>
        get() {
            val favoritesById = state.value.libraryData.favoritesById
            return selection.value.mapNotNull { favoritesById[it]?.libraryManga?.manga }
        }

    fun clearSelection() {
        lastSelection = null
        selection.update { setOf() }
    }

    fun toggleSelection(category: Category, manga: LibraryManga) {
        selection.update { selection ->
            val newSelection = selection.mutate { set ->
                if (!set.remove(manga.id)) set.add(manga.id)
            }
            lastSelection = LastSelection(category.id, manga.id).takeIf { manga.id in newSelection }
            newSelection
        }
    }

    /**
     * Selects all mangas between and including the given manga and the last pressed manga from the
     * same category as the given manga
     */
    fun toggleRangeSelection(category: Category, manga: LibraryManga) {
        val state = state.value
        selection.update { selection ->
            val newSelection = selection.mutate { list ->
                val items = getItemsForCategoryId(category.id).fastMap { it.id }
                val lastMangaIndex = lastSelection
                    ?.takeIf { it.categoryId == category.id && it.mangaId in list }
                    ?.let { items.indexOf(it.mangaId) }
                    ?: -1
                val curMangaIndex = items.indexOf(manga.id)
                if (lastMangaIndex == -1 || curMangaIndex == -1) {
                    list.add(manga.id)
                    return@mutate
                }

                val selectionRange = when {
                    lastMangaIndex < curMangaIndex -> lastMangaIndex..curMangaIndex
                    else -> curMangaIndex..lastMangaIndex
                }
                list.addAll(items.subList(selectionRange.first, selectionRange.last + 1))
            }
            lastSelection = LastSelection(category.id, manga.id)
            newSelection
        }
    }

    fun selectAll() {
        lastSelection = null
        val state = state.value
        selection.update { selection ->
            selection.mutate { list ->
                getItemsForCategoryId(state.activeCategory?.id).map { it.id }.let(list::addAll)
            }
        }
    }

    fun invertSelection() {
        lastSelection = null
        val state = state.value
        selection.update { selection ->
            selection.mutate { list ->
                val itemIds = getItemsForCategoryId(state.activeCategory?.id).fastMap { it.id }
                val (toRemove, toAdd) = itemIds.partition { it in list }
                list.removeAll(toRemove)
                list.addAll(toAdd)
            }
        }
    }

    fun search(query: String?) {
        // 手动文本搜索时清掉标签过滤，避免两套筛选叠加。
        tagFilter.update { null }
        pendingTagJump.update { null }
        tagReturnManga.update { null }
        searchQuery.update { query }
    }

    /**
     * J2K 同款：点详情标签 → 跳书架按该标签精确过滤（仍按用户自建分类分组）。
     * 过滤在 library flow 中做，找不到匹配时由 state 派生空态提示。
     * 再点同一标签可重新进入；点其它标签替换过滤条件。
     * V4.6.19：同时记下待跳的分组名（UI 滚到对应分组后清掉）与来处漫画（返回按钮用）。
     */
    fun jumpToTagGroup(tag: String?, mangaId: Long? = null, mangaTitle: String? = null, sourceId: Long? = null) {
        if (tag.isNullOrBlank()) return
        searchQuery.update { null }
        tagFilter.update { tag.trim() }
        pendingTagJump.update { tag.trim() }
        tagReturnManga.update {
            if (mangaId != null && !mangaTitle.isNullOrBlank()) TagReturnManga(mangaId, mangaTitle, sourceId) else null
        }
        // 过滤后可能落在任意分类，重置到第一个分类避免停在前一次的空分类页。
        activeCategoryIndex.update { 0 }
    }

    /** UI 滚到目标分组（或确认没有同名分组）后清掉待处理标记，避免重复跳转。 */
    fun consumeTagGroupJump() {
        pendingTagJump.update { null }
    }

    /** 清除标签过滤空态，返回完整书架；同时清掉待跳标记与来处漫画。 */
    fun clearTagGroupJump() {
        tagFilter.update { null }
        pendingTagJump.update { null }
        tagReturnManga.update { null }
    }

    fun updateActiveCategoryIndex(index: Int) {
        activeCategoryIndex.update { index }
        // Coerce here rather than reading it back off [state], which is derived asynchronously
        // and would still hold the previous index at this point.
        val lastIndex = state.value.displayedCategories.lastIndex.coerceAtLeast(0)
        libraryPreferences.lastUsedCategory.set(index.coerceIn(0, lastIndex))
        libraryPreferences.lastUsedGroupIndex.set(index.coerceIn(0, lastIndex))
        // P0: 记录最近打开的分组（切页、点 tab、从详情跳分组都经过这里；
        // 滑动中途经过的分组也会记一次，属正常）。
        state.value.displayedCategories
            .getOrNull(index.coerceIn(0, lastIndex))
            ?.id
            ?.let { recordRecentCategory(it) }
        // P1: 切分组后清掉组内筛选——筛选只对原分组生效，留着会挂在新分组上。
        _groupFilter.value = null
    }

    // V4.3: 从漫画详情跳到指定分类（找不到时回退到第 0 页）
    fun openCategory(categoryId: Long) {
        // P1: 跳分组时关掉作者网格视图，否则网格还盖着，看不到目标分组。
        // P3: 单列视图同样关掉（单列是全部分组总览，跳分组要回到分组视图）。
        // 四条跳分组的路（网格点格、选择器、全局搜索、跨屏事件）都经过这里。
        libraryPreferences.authorGridView.set(false)
        libraryPreferences.singleColumnListView.set(false)
        val index = state.value.displayedCategories.indexOfFirst { it.id == categoryId }
        updateActiveCategoryIndex(if (index >= 0) index else 0)
    }

    // ---------- 分组折叠/排序接口 ----------

    /** 折叠/展开指定分组（按 key 持久化）。 */
    fun toggleGroupCollapsed(key: String) {
        val updated = collapsedGroupKeys.value.toMutableSet().apply {
            if (!add(key)) remove(key)
        }
        collapsedGroupKeys.update { updated }
        libraryPreferences.collapsedGroupKeys.set(updated)
    }

    /**
     * 一键展开/折叠所有分组：展开 = 清空折叠集合；折叠 = 把当前所有分组的 key 都加进去。
     * 只在能折叠分组的视图（合并一列、P3 单列）里提供入口。
     */
    fun setAllGroupsCollapsed(collapsed: Boolean) {
        val updated = if (collapsed) {
            state.value.displayedGroups.map { it.key }.toSet()
        } else {
            emptySet()
        }
        collapsedGroupKeys.update { updated }
        libraryPreferences.collapsedGroupKeys.set(updated)
    }

    /**
     * 单组刷新：仅使该组排序缓存失效并重新排序。
     * 由于排序缓存按 [SortCacheKey] 分键，这里丢掉整个数据版本缓存即可保证该组下次读取时重排。
     */
    fun refreshGroup(key: String) {
        if (state.value.displayedGroups.none { it.key == key }) return
        removeGroupFromSortCache(key)
    }

    private fun removeGroupFromSortCache(groupKey: String) {
        // 只清掉该组对应的键，避免刷新一组时把其他懒排序缓存全部作废。
        sortedIdsCache.keys.removeAll { key ->
            key.groupKey == groupKey || key.categoryId == groupKey
        }
    }

    /** 非 CATEGORY 维度用全局排序偏好；CATEGORY 维度沿用分类自身排序。 */
    private fun groupSort(category: Category?): LibrarySort =
        category?.sort ?: libraryPreferences.sortingMode.get()

    // ---- 单组排序（虚拟分组专用，覆盖只存内存，不写数据库） ----

    /** 取某分组当前生效的排序：用户为该组选过的覆盖优先，其次分类自身排序，最后全局偏好。 */
    fun currentGroupSort(key: String): LibrarySort {
        state.value.groupSortOverrides[key]?.let { return it }
        val categoryId = key.removePrefix("category:").toLongOrNull()
            .takeIf { key.startsWith("category:") }
        val category = categoryId?.let { id -> state.value.libraryData.categories.find { it.id == id } }
        return groupSort(category)
    }

    /** 打开某分组的排序对话框。 */
    fun openSortGroupDialog(key: String) {
        val group = state.value.displayedGroups.firstOrNull { it.key == key } ?: return
        dialog.update { Dialog.SortGroup(key, group.label) }
    }

    /** 为某分组设置排序（内存覆盖 + 清该组缓存触发立即重排），随后关闭对话框。 */
    fun setGroupSort(key: String, mode: LibrarySort.Type, direction: LibrarySort.Direction) {
        groupSortOverrides.update { current ->
            current + (key to LibrarySort(mode, direction))
        }
        refreshGroup(key)
        closeDialog()
    }

    /** 该分组是否可改名：真实分类才可改；“未分组”兜底组（无数据库行）与非分类组不可改。 */
    fun canRenameGroup(key: String): Boolean {
        val categoryId = key.removePrefix("category:").toLongOrNull()
            .takeIf { key.startsWith("category:") } ?: return false
        return state.value.libraryData.categories.any { it.id == categoryId }
    }

    /** 打开某分组的改名对话框（初值是分类本身的名字，不是备注名）。 */
    fun openRenameGroupDialog(key: String) {
        val categoryId = key.removePrefix("category:").toLongOrNull()
            .takeIf { key.startsWith("category:") } ?: return
        val category = state.value.libraryData.categories.find { it.id == categoryId } ?: return
        dialog.update { Dialog.RenameGroup(category.id, category.name) }
    }

    /** 分组改名：调现成的 RenameCategory 写库；分类流重发后书架自动刷新新名字。 */
    fun renameGroup(categoryId: Long, name: String) {
        viewModelScope.launch {
            renameCategory.await(categoryId, name)
        }
    }

    fun openChangeCategoryDialog() {
        viewModelScope.launch {
            // Create a copy of selected manga
            val mangaList = selectedManga

            // Hide the default category because it has a different behavior than the ones from db.
            val categories = state.value.displayedCategories.filter { it.id != 0L }

            val mangaCategoryIds = mangaList.map { getCategoryIds(it) }
            val common = mangaCategoryIds.reduceOrNull { set1, set2 -> set1 intersect set2 }.orEmpty()
            val mix = mangaCategoryIds.flatten().toSet() - common
            val preselected = categories
                .map {
                    when (it.id) {
                        in common -> CheckboxState.State.Checked(it)
                        in mix -> CheckboxState.TriState.Exclude(it)
                        else -> CheckboxState.State.None(it)
                    }
                }

            dialog.update { Dialog.ChangeCategory(mangaList, preselected) }
        }
    }

    fun openDeleteMangaDialog() {
        dialog.update { Dialog.DeleteManga(selectedManga) }
    }

    fun closeDialog() {
        dialog.update { null }
    }

    sealed interface Dialog {
        data object SettingsSheet : Dialog
        data class ChangeCategory(
            val manga: List<Manga>,
            val initialSelection: List<CheckboxState<Category>>,
        ) : Dialog

        data class DeleteManga(val manga: List<Manga>) : Dialog

        /** 单组排序对话框：key 定位分组，label 用于标题展示。 */
        data class SortGroup(val key: String, val label: String) : Dialog

        /** 分组改名对话框：categoryId 定位分类，currentName 是分类本身的名字（输入框初值）。 */
        data class RenameGroup(val categoryId: Long, val currentName: String) : Dialog
    }

    @Immutable
    private data class ItemPreferences(
        val downloadBadge: Boolean,
        val unreadBadge: Boolean,
        val localBadge: Boolean,
        val languageBadge: Boolean,
        val showLastUpdatedBadge: Boolean,
        val skipOutsideReleasePeriod: Boolean,

        val globalFilterDownloaded: Boolean,
        val filterDownloaded: TriState,
        val filterUnread: TriState,
        val filterStarted: TriState,
        val filterBookmarked: TriState,
        val filterCompleted: TriState,
        val filterIntervalCustom: TriState,
    )

    @Immutable
    data class LibraryData(
        val isInitialized: Boolean = false,
        val showSystemCategory: Boolean = false,
        val categories: List<Category> = emptyList(),
        val favorites: List<LibraryItem> = emptyList(),
        val tracksMap: Map</* Manga */ Long, List<Track>> = emptyMap(),
        val loggedInTrackerIds: Set<Long> = emptySet(),
    ) {
        val favoritesById by lazy { favorites.associateBy { it.id } }
    }

    /** combine 打包用：弹窗 + 标签过滤 + 待跳分组 + 来处漫画。 */
    private data class TagJumpState(
        val dialog: Dialog?,
        val tagFilter: String?,
        val pendingTagJump: String?,
        val tagReturnManga: TagReturnManga?,
    )

    @Immutable
    data class State(
        val isInitialized: Boolean = false,
        val isLoading: Boolean = true,
        val searchQuery: String? = null,
        // Fork V4.6.21：轮换搜索提示（书架真实数据随机挑，空为 null 时回落默认 placeholder）。
        val searchHint: String? = null,
        // J2K 同款：点标签按标签精确过滤（保持自建分类分组），空态由过滤结果派生。
        val tagFilter: String? = null,
        val tagGroupNotFound: Boolean = false,
        // V4.6.19：待跳的分组名（UI 消费后清掉）与来处漫画（返回按钮 / 返回键用）。
        val pendingTagGroupJump: String? = null,
        val tagReturnMangaId: Long? = null,
        val tagReturnMangaTitle: String? = null,
        val tagReturnMangaSourceId: Long? = null,
        val selection: Set</* Manga */ Long> = setOf(),
        val hasActiveFilters: Boolean = false,
        val showCategoryTabs: Boolean = false,
        val showMangaCount: Boolean = false,
        val showMangaContinueButton: Boolean = false,
        val dialog: Dialog? = null,
        val libraryData: LibraryData = LibraryData(),
        // 分组视图相关公开状态字段。
        val displayedGroups: List<LibraryGroup> = emptyList(),
        val collapsedGroups: Set<String> = emptySet(),
        val hopperPosition: DomainHopperPosition = DomainHopperPosition.RIGHT,
        // 单组排序覆盖（仅内存）：按分组 key 记录用户为该组选的排序，未覆盖组沿用分类/全局排序。
        val groupSortOverrides: Map<String, LibrarySort> = emptyMap(),
        private val activeCategoryIndex: Int = 0,
        private val groupedFavorites: Map<Category, List</* LibraryItem */ Long>> = emptyMap(),
    ) {
        val displayedCategories: List<Category> = groupedFavorites.keys.toList()

        val coercedActiveCategoryIndex = activeCategoryIndex.coerceIn(
            minimumValue = 0,
            maximumValue = displayedCategories.lastIndex.coerceAtLeast(0),
        )

        val activeCategory: Category? = displayedCategories.getOrNull(coercedActiveCategoryIndex)

        val isLibraryEmpty = libraryData.favorites.isEmpty()

        val selectionMode = selection.isNotEmpty()

        val selectedManga by lazy { selection.mapNotNull { libraryData.favoritesById[it]?.libraryManga?.manga } }

        // Fork (personal use, V2): the sorted per-category item lists live
        // on the ViewModel now (LibraryViewModel.getItemsForCategory), which
        // sorts a category lazily and caches it. These State helpers were
        // removed so nothing can accidentally read the raw, unsorted
        // groupedFavorites order.
        // Fork (personal use, V2): the ViewModel's lazy per-category sort
        // reads the raw ids through here so groupedFavorites can stay private.
        fun getIdsForCategory(category: Category): List<Long> {
            return groupedFavorites[category].orEmpty()
        }

        fun getItemCountForCategory(category: Category): Int? {
            return if (showMangaCount || !searchQuery.isNullOrEmpty()) groupedFavorites[category]?.size else null
        }

        /** 动态分组：按 group.key 取原始条目 id（排序由 ViewModel 负责）。 */
        fun getIdsForGroup(group: LibraryGroup): List<Long> = group.items.map { it.id }

        /** 动态分组：是否显示数量角标，沿用「显示 manga 数量」与搜索态偏好。 */
        fun getItemCountForGroup(group: LibraryGroup): Int? =
            if (showMangaCount || !searchQuery.isNullOrEmpty()) group.items.size else null

        fun getToolbarTitle(
            defaultTitle: String,
            defaultCategoryTitle: String,
            page: Int,
        ): LibraryToolbarTitle {
            val category = displayedCategories.getOrNull(page) ?: return LibraryToolbarTitle(defaultTitle)
            val categoryName = category.let {
                if (it.isSystemCategory) defaultCategoryTitle else it.name
            }
            val title = if (showCategoryTabs) defaultTitle else categoryName
            val count = when {
                !showMangaCount -> null
                !showCategoryTabs -> getItemCountForCategory(category)
                // Whole library count
                else -> libraryData.favorites.size
            }
            return LibraryToolbarTitle(title, count)
        }

    }

    private companion object {
        // Fork V4.6.21：搜索提示轮换间隔，约 2 小时（J2K 同款间隔）。
        const val SEARCH_HINT_ROTATE_INTERVAL_MS = 2 * 60 * 60 * 1000L

        // P0: 最近打开分组最多保留的个数。
        const val MAX_RECENT_CATEGORIES = 5
    }
}

/** P1: 组内筛选（只对当前分组生效）。 */
data class GroupFilter(
    val query: String = "",
    val unreadOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
) {
    val isActive: Boolean
        get() = query.isNotBlank() || unreadOnly || downloadedOnly

    fun describe(): String {
        return buildList {
            if (query.isNotBlank()) add("标题含“$query”")
            if (unreadOnly) add("仅未读")
            if (downloadedOnly) add("仅已下载")
        }.joinToString("、")
    }
}

/** P1: 公共库查中文名的 UI 状态（备注名编辑弹层用）。 */
sealed interface AliasLookupState {
    data object Idle : AliasLookupState
    data object Loading : AliasLookupState
    data class Success(val candidates: List<AliasCandidate>, val fromCache: Boolean) : AliasLookupState
    data object Empty : AliasLookupState
    data object Offline : AliasLookupState
    data object Error : AliasLookupState
}

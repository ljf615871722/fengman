package eu.kanade.tachiyomi.ui.library

import androidx.compose.runtime.Immutable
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
import eu.kanade.presentation.library.components.LibraryToolbarTitle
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
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.GroupLibraryByAuthor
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
import tachiyomi.domain.library.service.LibraryPreferences.LibraryGroupingMode as DomainGroupingMode
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.applyFilter
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.GetTracksPerManga
import tachiyomi.domain.track.model.Track
import tachiyomi.source.local.isLocal
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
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
    private val preferences: BasePreferences,
    private val libraryPreferences: LibraryPreferences,
    private val coverCache: CoverCache,
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val trackerManager: TrackerManager,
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

    private val selection = MutableStateFlow(emptySet</* Manga */ Long>())

    private val dialog = MutableStateFlow<Dialog?>(null)

    // 单组排序覆盖：虚拟分组按组 key 记住用户为该组选的排序方式（仅内存，不写数据库）。
    private val groupSortOverrides = MutableStateFlow<Map<String, LibrarySort>>(emptyMap())

    private val activeCategoryIndex = MutableStateFlow(libraryPreferences.lastUsedCategory.get())

    // 新增：隐藏分类集合。低频偏好用 MutableStateFlow 缓存，setter 同步更新，
    // 不进入顶层 combine，避免触及 Kotlin 1.11.0 的 5 flow 上限。
    private val hiddenCategoryIds = MutableStateFlow(libraryPreferences.hiddenCategoryIds.get())

    // 动态分组：维度与折叠集合是内存态，偏好变化后立即同步；切维度时索引归零。
    private val groupingMode = MutableStateFlow(
        libraryPreferences.libraryGroupingMode.get().toUi(),
    )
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
    // 动态分组：kotlinx.coroutines 的 combine 具名重载最多 5 个 flow，
    // 这里把 8 路输入打包成 5 路（两个 Triple），避免超出重载上限导致编译失败。
    private val library = combine(
        searchQuery.debounce(0.25.seconds),
        getCategories.subscribe(),
        getFavoritesFlow(),
        combine(tracks, getTrackingFiltersFlow(), getLibraryItemPreferencesFlow(), ::Triple),
        combine(
            groupingMode,
            collapsedGroupKeys,
            libraryPreferences.groupedCategoriesAtBottom.changes(),
            ::Triple,
        ),
    ) { searchQuery, categories, favorites, (tracksMap, trackingFilters, itemPreferences), (mode, collapsed, atBottom) ->
        val showSystemCategory = favorites.any { it.libraryManga.categories.contains(0) }
        val filteredFavorites = favorites
            .applyFilters(tracksMap, trackingFilters, itemPreferences)
            .let { libraryItems ->
                if (searchQuery.isNullOrEmpty()) {
                    libraryItems
                } else {
                    val queryNode = QueryNode.from(searchQuery)
                    libraryItems.filter { queryNode.matches(it) }
                }
            }

        val data = LibraryData(
            isInitialized = true,
            showSystemCategory = showSystemCategory,
            categories = categories,
            favorites = filteredFavorites,
            tracksMap = tracksMap,
            loggedInTrackerIds = trackingFilters.keys,
        )

        // 动态分组只构建内存视图：原分类分桶保留，额外产出按当前维度的虚拟组。
        val dynamicGroups = LibraryDynamicGrouping.build(
            items = filteredFavorites,
            mode = mode,
            categories = categories,
            collapsedGroupKeys = collapsed,
            dynamicGroupsAtBottom = atBottom,
            includeEmptyCategories = mode == LibraryGroupingMode.CATEGORY,
        )

        // Fork (personal use, V2): 数据变化使排序缓存失效。
        onLibraryDataChanged()
        Library(
            data = data,
            groupedFavorites = filteredFavorites
                .applyGrouping(
                    categories = categories,
                    showSystemCategory = showSystemCategory,
                    hiddenCategoryIds = hiddenCategoryIds.value,
                ),
            mode = mode,
            groups = dynamicGroups,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope + subscriberGate, SharingStarted.Eagerly, null)

    // 动态分组：6 路输入打包成 4 路（末三个合成一个 Triple），避免超出 combine 5 参上限。
    val state: StateFlow<State> = combine(
        library,
        combine(searchQuery, selection, dialog, ::Triple),
        combine(activeCategoryIndex, displayPreferences, hasActiveFilters, ::Triple),
        combine(
            groupingMode,
            collapsedGroupKeys,
            // 6 路输入打包：排序覆盖与 hopper 位置合成 Pair，仍走 ::Triple。
            combine(groupSortOverrides, libraryPreferences.hopperPosition.changes()) { overrides, hopper ->
                overrides to hopper
            },
            ::Triple,
        ),
    ) { library, searchState, indexState, groupingState ->
        // lambda 参数不支持嵌套解构，解构移到函数体内用 val 完成。
        val (searchQuery, selection, dialog) = searchState
        val (activeCategoryIndex, display, hasActiveFilters) = indexState
        val (mode, collapsed, sortAndHopper) = groupingState
        val (overrides, hopperPosition) = sortAndHopper
        State(
            isLoading = library == null,
            searchQuery = searchQuery,
            selection = selection,
            hasActiveFilters = hasActiveFilters,
            showCategoryTabs = display.showCategoryTabs,
            showMangaCount = display.showMangaCount,
            showMangaContinueButton = display.showMangaContinueButton,
            dialog = dialog,
            libraryData = library?.data ?: LibraryData(),
            activeCategoryIndex = activeCategoryIndex,
            groupedFavorites = library?.groupedFavorites.orEmpty(),
            groupingMode = library?.mode ?: mode,
            displayedGroups = library?.groups.orEmpty(),
            collapsedGroups = collapsed,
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
        val mode: LibraryGroupingMode,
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
        return sortedIds.mapNotNull { state.libraryData.favoritesById[it] }
    }

    fun getItemsForCategoryId(categoryId: Long?): List<LibraryItem> {
        if (categoryId == null) return emptyList()
        val category = state.value.displayedCategories.find { it.id == categoryId }
            ?: return emptyList()
        return getItemsForCategory(category)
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
        searchQuery.update { query }
    }

    fun updateActiveCategoryIndex(index: Int) {
        activeCategoryIndex.update { index }
        // Coerce here rather than reading it back off [state], which is derived asynchronously
        // and would still hold the previous index at this point.
        val lastIndex = state.value.displayedCategories.lastIndex.coerceAtLeast(0)
        libraryPreferences.lastUsedCategory.set(index.coerceIn(0, lastIndex))
        // 按维度分别记住上次位置；切维度后由 setGroupingMode 重置为 0。
        libraryPreferences.lastUsedGroupIndex.set(index.coerceIn(0, lastIndex))
    }

    // V4.3: 从漫画详情跳到指定分类（找不到时回退到第 0 页）
    fun openCategory(categoryId: Long) {
        val index = state.value.displayedCategories.indexOfFirst { it.id == categoryId }
        updateActiveCategoryIndex(if (index >= 0) index else 0)
    }

    // ---------- 动态分组新增接口 ----------

    /** 切换分组维度：重置当前组索引，并把维度持久化。 */
    fun setGroupingMode(mode: LibraryGroupingMode) {
        if (groupingMode.value == mode) return
        groupingMode.update { mode }
        libraryPreferences.libraryGroupingMode.set(mode.toDomain())
        activeCategoryIndex.update { 0 }
        libraryPreferences.lastUsedCategory.set(0)
        libraryPreferences.lastUsedGroupIndex.set(0)
    }

    /** 折叠/展开指定分组（按 key 持久化，跨维度互不覆盖）。 */
    fun toggleGroupCollapsed(key: String) {
        val updated = collapsedGroupKeys.value.toMutableSet().apply {
            if (!add(key)) remove(key)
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

    @Immutable
    data class State(
        val isInitialized: Boolean = false,
        val isLoading: Boolean = true,
        val searchQuery: String? = null,
        val selection: Set</* Manga */ Long> = setOf(),
        val hasActiveFilters: Boolean = false,
        val showCategoryTabs: Boolean = false,
        val showMangaCount: Boolean = false,
        val showMangaContinueButton: Boolean = false,
        val dialog: Dialog? = null,
        val libraryData: LibraryData = LibraryData(),
        // 动态分组新增的公开状态字段（原字段声明保持逐字不变）。
        val groupingMode: LibraryGroupingMode = LibraryGroupingMode.CATEGORY,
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
}

/** app 层与 domain 层枚举互转（值一一对应）。 */
private fun DomainGroupingMode.toUi(): LibraryGroupingMode = when (this) {
    DomainGroupingMode.CATEGORY -> LibraryGroupingMode.CATEGORY
    DomainGroupingMode.AUTHOR -> LibraryGroupingMode.AUTHOR
    DomainGroupingMode.TAG -> LibraryGroupingMode.TAG
    DomainGroupingMode.SOURCE -> LibraryGroupingMode.SOURCE
    DomainGroupingMode.STATUS -> LibraryGroupingMode.STATUS
    DomainGroupingMode.UNGROUPED -> LibraryGroupingMode.UNGROUPED
}

private fun LibraryGroupingMode.toDomain(): DomainGroupingMode = when (this) {
    LibraryGroupingMode.CATEGORY -> DomainGroupingMode.CATEGORY
    LibraryGroupingMode.AUTHOR -> DomainGroupingMode.AUTHOR
    LibraryGroupingMode.TAG -> DomainGroupingMode.TAG
    LibraryGroupingMode.SOURCE -> DomainGroupingMode.SOURCE
    LibraryGroupingMode.STATUS -> DomainGroupingMode.STATUS
    LibraryGroupingMode.UNGROUPED -> DomainGroupingMode.UNGROUPED
}


package tachiyomi.domain.library.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getEnum
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibrarySort
import tachiyomi.domain.manga.model.Manga

@Inject
@SingleIn(AppScope::class)
class LibraryPreferences(
    private val preferenceStore: PreferenceStore,
) {

    val displayMode: Preference<LibraryDisplayMode> = preferenceStore.getObjectFromString(
        "pref_display_mode_library",
        LibraryDisplayMode.default,
        LibraryDisplayMode.Serializer::serialize,
        LibraryDisplayMode.Serializer::deserialize,
    )

    val sortingMode: Preference<LibrarySort> = preferenceStore.getObjectFromString(
        "library_sorting_mode",
        LibrarySort.default,
        LibrarySort.Serializer::serialize,
        LibrarySort.Serializer::deserialize,
    )

    val randomSortSeed: Preference<Int> = preferenceStore.getInt("library_random_sort_seed", 0)

    val portraitColumns: Preference<Int> = preferenceStore.getInt("pref_library_columns_portrait_key", 0)

    val landscapeColumns: Preference<Int> = preferenceStore.getInt("pref_library_columns_landscape_key", 0)

    val lastUpdatedTimestamp: Preference<Long> = preferenceStore.getLong(
        Preference.appStateKey("library_update_last_timestamp"),
        0L,
    )
    val autoUpdateInterval: Preference<Int> = preferenceStore.getInt("pref_library_update_interval_key", 0)

    val autoUpdateDeviceRestrictions: Preference<Set<String>> = preferenceStore.getStringSet(
        "library_update_restriction",
        setOf(
            DEVICE_ONLY_ON_WIFI,
        ),
    )
    val autoUpdateMangaRestrictions: Preference<Set<String>> = preferenceStore.getStringSet(
        "library_update_manga_restriction",
        setOf(
            MANGA_HAS_UNREAD,
            MANGA_NON_COMPLETED,
            MANGA_NON_READ,
            MANGA_OUTSIDE_RELEASE_PERIOD,
        ),
    )

    val autoUpdateMetadata: Preference<Boolean> = preferenceStore.getBoolean("auto_update_metadata", false)

    val showContinueReadingButton: Preference<Boolean> = preferenceStore.getBoolean(
        "display_continue_reading_button",
        false,
    )

    val markDuplicateReadChapterAsRead: Preference<Set<String>> = preferenceStore.getStringSet(
        "mark_duplicate_read_chapter_read",
        emptySet(),
    )

    // region Filter

    val filterDownloaded: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_downloaded_v2",
        TriState.DISABLED,
    )

    val filterUnread: Preference<TriState> = preferenceStore.getEnum("pref_filter_library_unread_v2", TriState.DISABLED)

    val filterStarted: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_started_v2",
        TriState.DISABLED,
    )

    val filterBookmarked: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_bookmarked_v2",
        TriState.DISABLED,
    )

    val filterCompleted: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_completed_v2",
        TriState.DISABLED,
    )

    val filterIntervalCustom: Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_interval_custom",
        TriState.DISABLED,
    )

    fun filterTracking(id: Int): Preference<TriState> = preferenceStore.getEnum(
        "pref_filter_library_tracked_${id}_v2",
        TriState.DISABLED,
    )

    // endregion

    // region Badges

    val downloadBadge: Preference<Boolean> = preferenceStore.getBoolean("display_download_badge", false)

    val unreadBadge: Preference<Boolean> = preferenceStore.getBoolean("display_unread_badge", true)

    val localBadge: Preference<Boolean> = preferenceStore.getBoolean("display_local_badge", true)

    val languageBadge: Preference<Boolean> = preferenceStore.getBoolean("display_language_badge", false)

    // 新增：显示更新时间角标（默认开启）
    val showLastUpdatedBadge: Preference<Boolean> = preferenceStore.getBoolean("library_show_last_updated_badge", true)

    val newShowUpdatesCount: Preference<Boolean> = preferenceStore.getBoolean("library_show_updates_count", true)
    val newUpdatesCount: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_unseen_updates_count"),
        0,
    )

    // endregion

    // region Category

    val defaultCategory: Preference<Int> = preferenceStore.getInt(DEFAULT_CATEGORY_PREF_KEY, -1)

    val lastUsedCategory: Preference<Int> = preferenceStore.getInt(Preference.appStateKey("last_used_category"), 0)

    // V4.3: 记住上次"加入分类"时勾选的分类（跨重启保留），用字符串 id 集合避免 Long/Set 无现成 API
    val lastAddedCategoryIds: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("last_added_category_ids"),
        emptySet(),
    )

    val categoryTabs: Preference<Boolean> = preferenceStore.getBoolean("display_category_tabs", true)

    val categoryNumberOfItems: Preference<Boolean> = preferenceStore.getBoolean("display_number_of_items", false)

    /** 所有分类放进一个长列表（而非分页）；默认开启。 */
    val showAllCategoriesInOneList: Preference<Boolean> = preferenceStore.getBoolean(
        "library_show_all_categories_in_one_list",
        true,
    )

    /** Hopper 悬浮按钮停靠位置。默认贴右边缘，不再居中挡交互。 */
    val hopperPosition: Preference<HopperPosition> = preferenceStore.getEnum(
        "library_hopper_position",
        HopperPosition.RIGHT,
    )

    /** 记录各维度下用户折叠的分组 key（内存态之外做持久化）。 */
    val collapsedGroupKeys: Preference<Set<String>> = preferenceStore.getStringSet(
        Preference.appStateKey("library_collapsed_group_keys"),
        emptySet(),
    )

    /** 按维度保存上次选中的组索引，切维度后重置为 0。 */
    val lastUsedGroupIndex: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_last_used_group_index"),
        0,
    )

    // 书架滚动位置记忆（按分组锚定）：存“分组 key + 组内行偏移 + 像素偏移”，
    // 外加一个扁平行号——冷启动时 LazyListState 创建时分组还没加载，只能先按
    // 行号瞬间定位，等布局上报后再按分组锚点纠正一次。折叠状态变了行号就变了，
    // 单存行号会对不上，按分组记才对得上。只在普通书架视图下存：搜索、标签筛选、
    // 组内筛选时列表是过滤后的，锚点在完整列表里不通用，存了反而错位。
    val libraryScrollGroupKey: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("library_scroll_group_key"),
        "",
    )
    val libraryScrollRowOffset: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_scroll_row_offset"),
        0,
    )
    val libraryScrollPixelOffset: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_scroll_pixel_offset"),
        0,
    )
    val libraryScrollFlatIndex: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_scroll_flat_index"),
        0,
    )

    // P3 单列视图同款（与动态列表分开存：两边的条目排布不同，锚点不通用）。
    val singleColumnScrollGroupKey: Preference<String> = preferenceStore.getString(
        Preference.appStateKey("library_single_column_scroll_group_key"),
        "",
    )
    val singleColumnScrollRowOffset: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_single_column_scroll_row_offset"),
        0,
    )
    val singleColumnScrollPixelOffset: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_single_column_scroll_pixel_offset"),
        0,
    )
    val singleColumnScrollFlatIndex: Preference<Int> = preferenceStore.getInt(
        Preference.appStateKey("library_single_column_scroll_flat_index"),
        0,
    )

    // Fork (personal use): opt-in automatic grouping of the library by manga author.
    // When on, uncategorised favourites are moved into one category per author
    // (see GroupLibraryByAuthor); manga already in a manual category is left alone.
    val autoGroupByAuthor: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_library_auto_group_by_author",
        false,
    )

    // Fork (personal use): low-memory mode for very large libraries (~1000 entries).
    // When on, the image loader keeps a smaller cover cache and decodes covers as
    // RGB_565, trading a little cover quality for much lower memory use.
    val lowMemoryMode: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_library_low_memory_mode",
        false,
    )

    // 隐藏分类的 id 集合。LibraryViewModel.applyGrouping 会过滤这些分类，
    // 设置页可查看/编辑它们；getObjectSetFromStringSet 存 Long 集合。
    val hiddenCategoryIds: Preference<Set<Long>> = preferenceStore.getObjectSetFromStringSet(
        Preference.appStateKey("hidden_category_ids"),
        emptySet(),
        serializer = { it.toString() },
        deserializer = { it.toLongOrNull() },
    )

    // 手动排序：漫画 id 列表，顺序即书架显示顺序；空列表表示未设置。
    // 与 feat-tier2-a 的约定一致：sortCategoryIds 直接返回此顺序，可给未分类显示用。
    val libraryManualSortOrder: Preference<List<Long>> = preferenceStore.getObjectFromString(
        "library_manual_sort_order",
        emptyList(),
        serializer = { ids -> ids.joinToString(",") },
        deserializer = { serialized ->
            if (serialized.isEmpty()) emptyList()
            else serialized.split(",").mapNotNull { it.trim().toLongOrNull() }
        },
    )

    // P0: 置顶分组 id 列表，顺序即置顶区显示顺序；空列表表示未设置。
    val pinnedCategoryIds: Preference<List<Long>> = preferenceStore.getObjectFromString(
        "library_pinned_category_ids",
        emptyList(),
        serializer = { ids -> ids.joinToString(",") },
        deserializer = { serialized ->
            if (serialized.isEmpty()) emptyList()
            else serialized.split(",").mapNotNull { it.trim().toLongOrNull() }
        },
    )

    // P0: 最近打开分组 id 列表，最新在前，最多保留 5 个。
    val recentCategoryIds: Preference<List<Long>> = preferenceStore.getObjectFromString(
        "library_recent_category_ids",
        emptyList(),
        serializer = { ids -> ids.joinToString(",") },
        deserializer = { serialized ->
            if (serialized.isEmpty()) emptyList()
            else serialized.split(",").mapNotNull { it.trim().toLongOrNull() }
        },
    )

    // P1: 相册式作者网格开关（列表/网格切换，持久化）。
    val authorGridView: Preference<Boolean> = preferenceStore.getBoolean(
        "library_author_grid_view",
        false,
    )

    // P2: 本地翻译总开关（ML Kit 离线翻译）；关了就不翻，详情页恢复原文。
    val localTranslationEnabled: Preference<Boolean> = preferenceStore.getBoolean(
        "library_local_translation_enabled",
        true,
    )

    // P3: 单列视图开关（分组列表/作者网格/单列三态切换，持久化；
    // 与 authorGridView 互斥，同时为 true 时以作者网格为准，切换逻辑见 LibraryTab）。
    val singleColumnListView: Preference<Boolean> = preferenceStore.getBoolean(
        "library_single_column_list_view",
        false,
    )

    // P1: 全局搜索的最近搜索（最新在前，最多 8 条；用 \u001F 分隔，查询本身极少含此字符）。
    val recentGlobalSearches: Preference<List<String>> = preferenceStore.getObjectFromString(
        "library_recent_global_searches",
        emptyList(),
        serializer = { queries -> queries.joinToString("\u001F") },
        deserializer = { serialized ->
            if (serialized.isEmpty()) emptyList()
            else serialized.split("\u001F").filter { it.isNotEmpty() }
        },
    )

    val categorizedDisplaySettings: Preference<Boolean> = preferenceStore.getBoolean("categorized_display", false)

    val updateCategories: Preference<Set<String>> = preferenceStore.getStringSet(
        LIBRARY_UPDATE_CATEGORIES_PREF_KEY,
        emptySet(),
    )

    val updateCategoriesExclude: Preference<Set<String>> = preferenceStore.getStringSet(
        LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY,
        emptySet(),
    )

    // endregion

    // region Chapter

    val filterChapterByRead: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_read",
        Manga.SHOW_ALL,
    )

    val filterChapterByDownloaded: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_downloaded",
        Manga.SHOW_ALL,
    )

    val filterChapterByBookmarked: Preference<Long> = preferenceStore.getLong(
        "default_chapter_filter_by_bookmarked",
        Manga.SHOW_ALL,
    )

    // and upload date
    val sortChapterBySourceOrNumber: Preference<Long> = preferenceStore.getLong(
        "default_chapter_sort_by_source_or_number",
        Manga.CHAPTER_SORTING_SOURCE,
    )

    val displayChapterByNameOrNumber: Preference<Long> = preferenceStore.getLong(
        "default_chapter_display_by_name_or_number",
        Manga.CHAPTER_DISPLAY_NAME,
    )

    val sortChapterByAscendingOrDescending: Preference<Long> = preferenceStore.getLong(
        "default_chapter_sort_by_ascending_or_descending",
        Manga.CHAPTER_SORT_DESC,
    )

    fun setChapterSettingsDefault(manga: Manga) {
        filterChapterByRead.set(manga.unreadFilterRaw)
        filterChapterByDownloaded.set(manga.downloadedFilterRaw)
        filterChapterByBookmarked.set(manga.bookmarkedFilterRaw)
        sortChapterBySourceOrNumber.set(manga.sorting)
        displayChapterByNameOrNumber.set(manga.displayMode)
        sortChapterByAscendingOrDescending.set(
            if (manga.sortDescending()) Manga.CHAPTER_SORT_DESC else Manga.CHAPTER_SORT_ASC,
        )
    }

    val autoClearChapterCache: Preference<Boolean> = preferenceStore.getBoolean("auto_clear_chapter_cache", false)

    /**
     * Chapter page-image cache cap in bytes. 0 means automatic: a tenth of the free space,
     * between 256 MB and 1 GB (see ChapterCache). Set from Settings → Data.
     */
    val chapterImageCacheSize: Preference<Long> = preferenceStore.getLong("chapter_image_cache_size", 0L)

    val hideMissingChapters: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_hide_missing_chapter_indicators",
        false,
    )
    // endregion

    // region Swipe Actions

    val swipeToStartAction: Preference<ChapterSwipeAction> = preferenceStore.getEnum(
        "pref_chapter_swipe_end_action",
        ChapterSwipeAction.ToggleBookmark,
    )

    val swipeToEndAction: Preference<ChapterSwipeAction> = preferenceStore.getEnum(
        "pref_chapter_swipe_start_action",
        ChapterSwipeAction.ToggleRead,
    )

    val updateMangaTitles: Preference<Boolean> = preferenceStore.getBoolean("pref_update_library_manga_titles", false)

    val disallowNonAsciiFilenames: Preference<Boolean> = preferenceStore.getBoolean(
        "disallow_non_ascii_filenames",
        false,
    )
    val enableChapterNameHash: Preference<Boolean> = preferenceStore.getBoolean(
        "pref_enable_chapter_name_hash",
        false,
    )

    // endregion

    enum class ChapterSwipeAction {
        ToggleRead,
        ToggleBookmark,
        Download,
        Disabled,
    }

    /** Hopper 悬浮按钮停靠位置。 */
    enum class HopperPosition {
        LEFT,
        CENTER,
        RIGHT,
    }

    companion object {
        const val DEVICE_ONLY_ON_WIFI = "wifi"
        const val DEVICE_NETWORK_NOT_METERED = "network_not_metered"
        const val DEVICE_CHARGING = "ac"

        const val MANGA_NON_COMPLETED = "manga_ongoing"
        const val MANGA_HAS_UNREAD = "manga_fully_read"
        const val MANGA_NON_READ = "manga_started"
        const val MANGA_OUTSIDE_RELEASE_PERIOD = "manga_outside_release_period"

        const val MARK_DUPLICATE_CHAPTER_READ_NEW = "new"
        const val MARK_DUPLICATE_CHAPTER_READ_EXISTING = "existing"

        const val DEFAULT_CATEGORY_PREF_KEY = "default_category"
        private const val LIBRARY_UPDATE_CATEGORIES_PREF_KEY = "library_update_categories"
        private const val LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY = "library_update_categories_exclude"
        // 隐藏分类偏好 key，供设置页与 ViewModel 引用。
        // 此偏好 key 不与上面的 "library_manual_sort_order" 重叠，无需登记。
        const val HIDDEN_CATEGORY_IDS_PREF_KEY = "hidden_category_ids"
        val categoryPreferenceKeys = setOf(
            DEFAULT_CATEGORY_PREF_KEY,
            LIBRARY_UPDATE_CATEGORIES_PREF_KEY,
            LIBRARY_UPDATE_CATEGORIES_EXCLUDE_PREF_KEY,
            HIDDEN_CATEGORY_IDS_PREF_KEY,
        )
    }
}

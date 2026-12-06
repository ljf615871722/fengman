package eu.kanade.tachiyomi.ui.library

import eu.kanade.tachiyomi.source.model.SManga
import tachiyomi.domain.category.model.Category

/**
 * 一个动态分组。key 在同一维度内唯一，切换维度时用 [isDynamic] 区分是否虚拟组。
 * 本类只承载内存中的视图数据，不写数据库。
 */
data class LibraryGroup(
    val key: String,
    val label: String,
    val items: List<LibraryItem>,
    val isDynamic: Boolean,
)

/**
 * 书架滚动位置记忆的分组锚点：一个分组在长列表里的布局。
 * [headerIndex] 是组头在 LazyColumn 里的扁平行号，[rowCount] 是该组展开时占的行数
 * （列表模式 1 行 1 本，网格模式按列数折行；折叠时为 0）。
 * 由各长列表视图在组合时算好上报给 ViewModel：存时用它把扁平行号换算成分组锚点，
 * 冷启动恢复时用它把分组锚点换算回扁平行号——折叠状态变了行号就变了，单存行号会对不上。
 */
data class LibraryGroupLayout(
    val key: String,
    val headerIndex: Int,
    val rowCount: Int,
)

object LibraryDynamicGrouping {

    /** 未分组/无标签/未知作者等缺省分组的展示名。 */
    private const val UNGROUPED_LABEL = "未分组"
    private const val UNKNOWN_AUTHOR = "未知作者"
    private const val NO_TAG = "无标签"

    /**
     * 按 [mode] 把书架条目切成若干分组。
     *
     * @param items 已过滤、待展示的书架条目
     * @param categories 真实分类（仅 CATEGORY / UNGROUPED 维度使用）
     * @param collapsedGroupKeys 当前折叠的分组 key 集合（保留参数供 UI 判断，本函数只产出组）
     * @param dynamicGroupsAtBottom 动态组沉底（默认 true）
     * @param includeEmptyCategories 是否保留没有条目的真实分类（分类维度沿用原逻辑时传 true）
     */
    fun build(
        items: List<LibraryItem>,
        mode: LibraryGroupingMode,
        categories: List<Category> = emptyList(),
        collapsedGroupKeys: Set<String> = emptySet(),
        dynamicGroupsAtBottom: Boolean = true,
        includeEmptyCategories: Boolean = false,
    ): List<LibraryGroup> {
        val groups = when (mode) {
            LibraryGroupingMode.CATEGORY -> buildCategoryGroups(
                items = items,
                categories = categories,
                includeEmpty = includeEmptyCategories,
                // 动态分组改造约定：CATEGORY 维度只保留真实分类，未分类项进虚拟「未分组」组。
                keepSystemCategory = false,
            )
            LibraryGroupingMode.AUTHOR -> buildKeyedGroups(
                items = items,
                keyOf = { item ->
                    item.libraryManga.manga.author
                        ?.takeIf { it.isNotBlank() }
                        ?: item.libraryManga.manga.artist
                            ?.takeIf { it.isNotBlank() }
                },
                emptyLabel = UNKNOWN_AUTHOR,
                keyPrefix = "author",
            )
            // J2K 同款：TAG 维度按「每个标签」建组（一本书可进多个标签组），
            // 这样从详情点任意位置的标签都能定位到对应分组，而非只按第一个标签建组。
            LibraryGroupingMode.TAG -> buildTagGroups(items = items)
            LibraryGroupingMode.SOURCE -> buildKeyedGroups(
                items = items,
                keyOf = { it.sourceName.takeIf { it.isNotBlank() } },
                emptyLabel = UNGROUPED_LABEL,
                keyPrefix = "source",
            )
            LibraryGroupingMode.STATUS -> buildKeyedGroups(
                items = items,
                keyOf = { statusLabel(it.libraryManga.manga.status) },
                emptyLabel = UNGROUPED_LABEL,
                keyPrefix = "status",
            )
            LibraryGroupingMode.UNGROUPED -> listOf(
                LibraryGroup(
                    key = "ungrouped",
                    label = UNGROUPED_LABEL,
                    items = items.filter { item -> item.libraryManga.categories.none { it != Category.UNCATEGORIZED_ID } },
                    isDynamic = true,
                ),
            ).filter { includeEmptyCategories || it.items.isNotEmpty() }
        }

        return if (dynamicGroupsAtBottom && groups.any { !it.isDynamic }) {
            groups.filter { !it.isDynamic } + groups.filter { it.isDynamic }
        } else {
            groups
        }.also {
            // collapsedGroupKeys 仅用于调用方做受控折叠；这里不改组内容，也不写数据库。
            collapsedGroupKeys.hashCode()
        }
    }

    private fun buildCategoryGroups(
        items: List<LibraryItem>,
        categories: List<Category>,
        includeEmpty: Boolean,
        keepSystemCategory: Boolean = true,
    ): List<LibraryGroup> {
        val buckets = mutableMapOf<Long, MutableList<LibraryItem>>()
        items.forEach { item ->
            if (item.libraryManga.categories.isEmpty()) {
                buckets.getOrPut(Category.UNCATEGORIZED_ID) { mutableListOf() }.add(item)
            } else {
                item.libraryManga.categories.forEach { id ->
                    buckets.getOrPut(id) { mutableListOf() }.add(item)
                }
            }
        }
        val known = categories.filter { includeEmpty || buckets.containsKey(it.id) }
            .filter { keepSystemCategory || !it.isSystemCategory }
            .map { category ->
                LibraryGroup(
                    key = "category:${category.id}",
                    label = category.name,
                    items = buckets[category.id].orEmpty(),
                    isDynamic = false,
                )
            }
        val system = buckets[Category.UNCATEGORIZED_ID]
            ?.takeIf {
                it.isNotEmpty() &&
                    categories.none { category -> category.id == Category.UNCATEGORIZED_ID } &&
                    keepSystemCategory
            }
            ?.let {
                listOf(
                    LibraryGroup(
                        key = "category:${Category.UNCATEGORIZED_ID}",
                        label = "未分组",
                        items = it,
                        isDynamic = false,
                    ),
                )
            }
            .orEmpty()
        val ungrouped = if (!keepSystemCategory) {
            buckets[Category.UNCATEGORIZED_ID]
                ?.takeIf { it.isNotEmpty() }
                ?.let {
                    listOf(
                        LibraryGroup(
                            key = "ungrouped",
                            label = UNGROUPED_LABEL,
                            items = it,
                            isDynamic = true,
                        ),
                    )
                }
                .orEmpty()
        } else {
            emptyList()
        }
        return known + system + ungrouped
    }

    /**
     * J2K 同款标签分组：每本书的 genre 列表里每个非空标签都各建一组，
     * 同一本书会出现在它所有的标签分组下（虚拟视图，不改数据库、不动手建分类）。
     * 无标签的书进 NO_TAG 组。
     */
    private fun buildTagGroups(items: List<LibraryItem>): List<LibraryGroup> {
        val buckets = linkedMapOf<String, MutableList<LibraryItem>>()
        items.forEach { item ->
            val tags = item.libraryManga.manga.genre
                ?.mapNotNull { tag -> tag.trim().takeIf { it.isNotEmpty() } }
                .orEmpty()
            if (tags.isEmpty()) {
                buckets.getOrPut(NO_TAG) { mutableListOf() }.add(item)
            } else {
                // 去重：同一本书同一标签只进一次。
                tags.distinctBy { it.lowercase() }.forEach { tag ->
                    buckets.getOrPut(tag) { mutableListOf() }.add(item)
                }
            }
        }
        return buckets.map { (label, bucket) ->
            LibraryGroup(
                key = "tag:$label",
                label = label,
                items = bucket,
                isDynamic = true,
            )
        }
    }

    private fun buildKeyedGroups(
        items: List<LibraryItem>,
        keyOf: (LibraryItem) -> String?,
        emptyLabel: String,
        keyPrefix: String,
    ): List<LibraryGroup> {
        val buckets = linkedMapOf<String, MutableList<LibraryItem>>()
        items.forEach { item ->
            val label = keyOf(item) ?: emptyLabel
            buckets.getOrPut(label) { mutableListOf() }.add(item)
        }
        return buckets.map { (label, bucket) ->
            LibraryGroup(
                key = "$keyPrefix:$label",
                label = label,
                items = bucket,
                isDynamic = true,
            )
        }
    }

    /** 状态映射为直接展示的中文，不新增 i18n key。 */
    private fun statusLabel(status: Long): String = when (status) {
        SManga.ONGOING.toLong() -> "连载中"
        SManga.COMPLETED.toLong() -> "已完结"
        SManga.LICENSED.toLong() -> "已授权"
        SManga.PUBLISHING_FINISHED.toLong() -> "已完结出版"
        SManga.CANCELLED.toLong() -> "已取消"
        SManga.ON_HIATUS.toLong() -> "暂停更新"
        else -> "未知状态"
    }
}

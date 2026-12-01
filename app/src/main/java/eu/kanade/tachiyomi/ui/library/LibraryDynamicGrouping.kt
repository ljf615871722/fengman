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
            LibraryGroupingMode.TAG -> buildKeyedGroups(
                items = items,
                keyOf = { item ->
                    item.libraryManga.manga.genre
                        ?.firstOrNull { tag -> tag.isNotBlank() }
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                },
                emptyLabel = NO_TAG,
                keyPrefix = "tag",
            )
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

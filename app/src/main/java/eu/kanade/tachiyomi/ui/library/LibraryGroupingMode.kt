package eu.kanade.tachiyomi.ui.library

/**
 * 动态书架分组维度。纯 UI 视图概念，不对应数据库分类。
 */
enum class LibraryGroupingMode {
    CATEGORY,
    AUTHOR,
    TAG,
    SOURCE,
    STATUS,
    UNGROUPED;

    /** 直接用于界面显示的中文名称（不新增 i18n key）。 */
    val displayName: String
        get() = when (this) {
            CATEGORY -> "分类"
            AUTHOR -> "作者"
            TAG -> "标签"
            SOURCE -> "来源"
            STATUS -> "状态"
            UNGROUPED -> "未分组"
        }

    companion object
}

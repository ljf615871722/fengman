package eu.kanade.tachiyomi.ui.library

import tachiyomi.domain.library.model.LibraryManga

data class LibraryItem(
    val libraryManga: LibraryManga,
    val downloadCount: Int,
    val unreadCount: Long,
    val isLocal: Boolean,
    val sourceName: String,
    val sourceLanguage: String,
    val badges: Badges,
) {
    val id: Long = libraryManga.id

    data class Badges(
        val downloadCount: Int,
        val unreadCount: Long,
        val isLocal: Boolean,
        val sourceLanguage: String,
        // 新增：更新时间角标时间戳（epochMillis），null 表示不显示
        val lastUpdated: Long?,
        // 日漫翻译：本有译文缓存（自己汉化过）显示「译」角标。
        val hasTranslation: Boolean = false,
    )
}

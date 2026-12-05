package eu.kanade.tachiyomi.ui.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.presentation.category.visualName
import eu.kanade.presentation.library.components.containsKana
import eu.kanade.presentation.library.components.toRomaji
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetLibraryManga
import kotlin.time.Duration.Companion.milliseconds

/**
 * P1: 全局搜索（命令面板式）。一个入口，全局模糊搜分组、书名、作者、备注名，
 * 结果按类型分组，点一下直达；空查询时显示最近搜索。
 *
 * 匹配规则：分组比原名/备注名/罗马音；作者比原名/备注名/罗马音（多作者合写逐段
 * 比对，沿用 P0 逻辑）；漫画只比标题（作者命中走“作者”一组，避免重复）。
 * 搜的是书架全量数据，不受顶栏搜索/标签筛选影响。
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class LibraryGlobalSearchViewModel(
    private val context: Context,
    private val getLibraryManga: GetLibraryManga,
    private val getCategories: GetCategories,
    private val libraryPreferences: LibraryPreferences,
) : ViewModel() {

    data class CategoryHit(
        val category: Category,
        val displayName: String,
        val romaji: String?,
        val count: Int,
    )

    data class AuthorHit(
        val name: String,
        val displayName: String,
        val romaji: String?,
        val count: Int,
    )

    data class MangaHit(val manga: LibraryManga)

    data class Results(
        val categories: List<CategoryHit> = emptyList(),
        val authors: List<AuthorHit> = emptyList(),
        val manga: List<MangaHit> = emptyList(),
    ) {
        val isEmpty: Boolean
            get() = categories.isEmpty() && authors.isEmpty() && manga.isEmpty()
    }

    private val query = MutableStateFlow("")
    val queryState: StateFlow<String> = query

    fun setQuery(value: String) {
        query.value = value
    }

    private val _recentSearches = MutableStateFlow(libraryPreferences.recentGlobalSearches.get())
    val recentSearches: StateFlow<List<String>> = _recentSearches

    val results: StateFlow<Results> = combine(
        query.debounce(150.milliseconds),
        getLibraryManga.subscribe(),
        getCategories.subscribe(),
    ) { q, libraryManga, categories ->
        search(q, libraryManga, categories)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Results())

    /** 点中任一结果时记一次（去重、最新在前、最多 8 条，持久化）。 */
    fun recordSearch(rawQuery: String) {
        val value = rawQuery.trim()
        if (value.isEmpty()) return
        val updated = (listOf(value) + _recentSearches.value.filter { it != value }).take(MAX_RECENT)
        _recentSearches.value = updated
        libraryPreferences.recentGlobalSearches.set(updated)
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        libraryPreferences.recentGlobalSearches.set(emptyList())
    }

    private fun search(
        rawQuery: String,
        libraryManga: List<LibraryManga>,
        categories: List<Category>,
    ): Results {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return Results()

        val categoryHits = categories.mapNotNull { category ->
            val displayName = category.alias?.takeIf { it.isNotBlank() } ?: category.visualName(context)
            val romaji = category.name.toRomaji().takeIf { category.name.containsKana() }
            val hit = category.name.lowercase().contains(q) ||
                displayName.lowercase().contains(q) ||
                (romaji?.lowercase()?.contains(q) == true)
            if (!hit) {
                null
            } else {
                CategoryHit(
                    category = category,
                    displayName = displayName,
                    romaji = romaji,
                    count = libraryManga.count { it.categories.contains(category.id) },
                )
            }
        }.sortedByDescending { it.count }.take(5)

        val authorGroups = libraryManga
            .flatMap { item -> splitAuthorNames(item.manga.author.orEmpty()).map { it to item } }
            .groupBy({ it.first }, { it.second })
        val authorHits = authorGroups.mapNotNull { (name, items) ->
            val romaji = name.toRomaji().takeIf { name.containsKana() }
            val alias = categories.firstNotNullOfOrNull { category ->
                if (splitAuthorNames(category.name).any { it == name }) {
                    category.alias?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            }
            val hit = name.lowercase().contains(q) ||
                (alias?.lowercase()?.contains(q) == true) ||
                (romaji?.lowercase()?.contains(q) == true)
            if (!hit) null else AuthorHit(name, alias ?: name, romaji, items.size)
        }.sortedByDescending { it.count }.take(8)

        val mangaHits = libraryManga
            .filter { it.manga.title.lowercase().contains(q) }
            .sortedBy { it.manga.title }
            .take(20)
            .map { MangaHit(it) }

        return Results(categoryHits, authorHits, mangaHits)
    }

    companion object {
        private const val MAX_RECENT = 8
    }
}

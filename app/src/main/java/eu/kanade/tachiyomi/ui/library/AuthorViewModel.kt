package eu.kanade.tachiyomi.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import dev.zacsweers.metro.Assisted
import eu.kanade.presentation.library.components.containsKana
import eu.kanade.presentation.library.components.toRomaji
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import kotlin.time.Duration.Companion.seconds

/**
 * P1: 作者页。按 Manga.author 建页：该作者的全部作品、备注名、最近阅读、
 * 同标签作品。分组仍保留，导航以作者页为主；作者匹配沿用 P0 的切分/归一化逻辑
 * （多作者合写逐段比对），只比对 Manga.author，不含 artist。
 */
@AssistedInject
class AuthorViewModel(
    @Assisted private val author: String,
    private val getLibraryManga: GetLibraryManga,
    private val getCategories: GetCategories,
) : ViewModel() {

    data class State(
        val author: String = "",
        val displayName: String = "",
        val romaji: String? = null,
        val categories: List<Category> = emptyList(),
        val works: List<LibraryManga> = emptyList(),
        val recent: List<LibraryManga> = emptyList(),
        val sameTag: List<LibraryManga> = emptyList(),
        val isLoading: Boolean = true,
    )

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(author: String): AuthorViewModel
    }

    val state: StateFlow<State> = combine(
        getLibraryManga.subscribe(),
        getCategories.subscribe(),
    ) { libraryManga, categories ->
        val authorNames = splitAuthorNames(author)
        val works = libraryManga.filter { item ->
            authorNameMatches(item.manga.author.orEmpty(), authorNames)
        }
        val matchedCategories = categories.filter { category ->
            authorNameMatches(category.name, authorNames)
        }
        val alias = matchedCategories.firstNotNullOfOrNull { category ->
            category.alias?.takeIf { it.isNotBlank() }
        }
        val tags = works.flatMap { it.manga.genre.orEmpty() }.toSet()
        val workIds = works.map { it.id }.toSet()
        State(
            author = author,
            displayName = alias ?: author,
            romaji = author.toRomaji().takeIf { author.containsKana() },
            categories = matchedCategories,
            works = works,
            // 最近阅读：有最后阅读时间的作品，按时间倒序，最多 8 本。
            recent = works.filter { it.lastRead != null }
                .sortedByDescending { it.lastRead }
                .take(8),
            // 同标签作品：与作者作品共享任一标签的其他书，按共享标签数倒序，最多 10 本。
            sameTag = libraryManga.filter { item ->
                item.id !in workIds && item.manga.genre.orEmpty().any { it in tags }
            }.sortedByDescending { item ->
                item.manga.genre.orEmpty().count { it in tags }
            }.take(10),
            isLoading = false,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5.seconds.inWholeMilliseconds),
        State(author = author, displayName = author),
    )
}

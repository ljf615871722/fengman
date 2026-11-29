package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.repository.MangaRepository

@Inject
class SetMangaCategories(
    private val mangaRepository: MangaRepository,
) {

    suspend fun await(mangaId: Long, categoryIds: List<Long>) {
        try {
            mangaRepository.setMangaCategories(mangaId, categoryIds)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    /**
     * Fork: assign categories to many manga in a single database transaction.
     * Used by the library batch-move and by auto-grouping by author, where the
     * old code did one [await] (one transaction) per manga.
     */
    suspend fun awaitAll(assignments: Map<Long, List<Long>>) {
        try {
            mangaRepository.setMangaCategoriesBulk(assignments)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }
}

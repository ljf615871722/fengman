package tachiyomi.domain.category.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.repository.MangaRepository

/**
 * Fork (personal use): opt-in "Auto-group by author".
 *
 * Boss's library is ~1000 manga and his categories are one per author, so
 * creating them by hand is the painful part. This runs one bulk pass:
 * every favourite that is not already in a manual (non-system) category is
 * moved into a category named after its author ([Manga.author], falling back
 * to [Manga.artist], then to "Unknown"). Missing author categories are
 * created first, in a single transaction, and all assignments are then
 * written in a single transaction.
 *
 * Manual categories always win: a manga that already has a manual category
 * is never touched, so turning this on can never destroy Boss's existing
 * by-author layout. The operation is idempotent — running it again only
 * groups manga that are still uncategorised. Nothing is written to the
 * database for the grouping rule itself; the result is plain categories, so
 * backups (.tachibk) and restores keep working exactly as before.
 */
@Inject
class GroupLibraryByAuthor(
    private val categoryRepository: CategoryRepository,
    private val mangaRepository: MangaRepository,
    private val getLibraryManga: GetLibraryManga,
    private val preferences: LibraryPreferences,
) {

    data class Result(
        /** Manga newly assigned to an author category. */
        val grouped: Int,
        /** Author categories created by this run. */
        val categoriesCreated: Int,
        /** Manga skipped because they already have a manual category. */
        val skippedManual: Int,
        /** Manga skipped because they have no author/artist at all. */
        val skippedUnknown: Int,
    )

    suspend fun await(): Result {
        return try {
            run()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to auto-group library by author" }
            Result(grouped = 0, categoriesCreated = 0, skippedManual = 0, skippedUnknown = 0)
        }
    }

    private suspend fun run(): Result {
        val library = getLibraryManga.await()
        if (library.isEmpty()) {
            return Result(0, 0, 0, 0)
        }

        // Manual categories win: only manga with no manual category are grouped.
        // Category 0 is the system "uncategorised" category, not a manual one.
        val toGroup = mutableListOf<Pair<Long, String>>()
        var skippedManual = 0
        var skippedUnknown = 0
        for (entry in library) {
            if (entry.categories.any { it != 0L }) {
                skippedManual++
                continue
            }
            val author = normalizeAuthor(entry.manga.author ?: entry.manga.artist)
            if (author == null) {
                skippedUnknown++
                continue
            }
            toGroup.add(entry.manga.id to author)
        }
        if (toGroup.isEmpty()) {
            return Result(0, 0, skippedManual, skippedUnknown)
        }

        val existingByName = categoryRepository.getAll()
            .associateBy { it.name }
        val missingAuthors = toGroup.map { it.second }.toSet() - existingByName.keys
        var categoriesCreated = 0
        if (missingAuthors.isNotEmpty()) {
            // Same initial flags (sort mode) as creating a category by hand.
            val sort = preferences.sortingMode.get()
            val flags = sort.type.flag or sort.direction.flag
            categoryRepository.insertAll(missingAuthors.map { NewCategory(name = it, flags = flags) })
            categoriesCreated = missingAuthors.size
        }

        // Re-read so the newly created categories have their ids.
        val categoryIdsByName = categoryRepository.getAll()
            .associate { it.name to it.id }
        val assignments = toGroup.mapNotNull { (mangaId, author) ->
            categoryIdsByName[author]?.let { mangaId to listOf(it) }
        }.toMap()
        if (assignments.isNotEmpty()) {
            mangaRepository.setMangaCategoriesBulk(assignments)
        }
        return Result(
            grouped = assignments.size,
            categoriesCreated = categoriesCreated,
            skippedManual = skippedManual,
            skippedUnknown = skippedUnknown,
        )
    }

    companion object {
        /**
         * Normalise an author string into a category name: trim, collapse inner
         * whitespace, drop it if blank. Kept to 100 chars so a pathological
         * metadata value cannot create an absurdly long category name.
         */
        fun normalizeAuthor(raw: String?): String? {
            val cleaned = raw
                ?.trim()
                ?.replace(Regex("\\s+"), " ")
                ?.take(100)
                ?.trim()
            return cleaned.takeIf { !it.isNullOrEmpty() }
        }
    }
}

package tachiyomi.data.translation

import app.cash.sqldelight.async.coroutines.awaitAsList
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.data.Database
import tachiyomi.domain.translation.repository.TranslationRepository

/**
 * P2: ML Kit 本地翻译的缓存（SQLDelight，表见 translation_cache.sq，
 * 迁移见 migrations/22.sqm，两边建表语句保持一致；模式照抄 P1 的
 * AuthorAliasRepositoryImpl）。
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class TranslationRepositoryImpl(
    private val database: Database,
) : TranslationRepository {

    override suspend fun getCached(mangaId: Long, field: String, sourceText: String): String? {
        val row = database.translation_cacheQueries
            .getCached(mangaId, field) { cachedSourceText, translatedText ->
                cachedSourceText to translatedText
            }
            .awaitAsList()
            .firstOrNull()
            ?: return null
        // 原文变了（源站改了标题/简介）就当缓存失效，重翻。
        return row.second.takeIf { row.first == sourceText }
    }

    override suspend fun save(
        mangaId: Long,
        field: String,
        sourceLang: String,
        sourceText: String,
        translatedText: String,
    ) {
        database.translation_cacheQueries.save(
            mangaId = mangaId,
            field = field,
            sourceLang = sourceLang,
            sourceText = sourceText,
            translatedText = translatedText,
            cachedAt = System.currentTimeMillis(),
        )
    }
}

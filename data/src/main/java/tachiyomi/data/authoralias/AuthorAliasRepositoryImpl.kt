package tachiyomi.data.authoralias

import app.cash.sqldelight.async.coroutines.awaitAsList
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.data.Database
import tachiyomi.domain.authoralias.model.AliasCandidate
import tachiyomi.domain.authoralias.repository.AuthorAliasRepository

/**
 * P1: 公共库查中文别名的本地缓存（SQLDelight，表见 author_alias_cache.sq，
 * 迁移见 migrations/21.sqm，两边建表语句保持一致）。
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class AuthorAliasRepositoryImpl(
    private val database: Database,
) : AuthorAliasRepository {

    override suspend fun getCached(authorName: String): List<AliasCandidate> {
        return database.author_alias_cacheQueries
            .getCached(authorName, ::mapCandidate)
            .awaitAsList()
    }

    override suspend fun save(authorName: String, candidates: List<AliasCandidate>) {
        // 先清掉该作者的旧缓存再写，保证缓存里的就是这次查到的全部候选，
        // 不会留下上次已不在候选里的旧名字。
        database.author_alias_cacheQueries.deleteByAuthor(authorName)
        candidates.forEach { candidate ->
            database.author_alias_cacheQueries.save(
                authorName = authorName,
                chineseName = candidate.chineseName,
                source = candidate.source,
                note = candidate.note,
                cachedAt = System.currentTimeMillis(),
            )
        }
    }

    private fun mapCandidate(
        chineseName: String,
        source: String,
        note: String?,
    ): AliasCandidate {
        return AliasCandidate(
            chineseName = chineseName,
            source = source,
            note = note,
        )
    }
}

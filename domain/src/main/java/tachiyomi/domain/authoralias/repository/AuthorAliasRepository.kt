package tachiyomi.domain.authoralias.repository

import tachiyomi.domain.authoralias.model.AliasCandidate

/**
 * P1: 公共库查中文别名的本地缓存。只缓存查到的结果（Empty/Offline/Error 不缓存，
 * 免得一次没信号就把“没有”写死）。
 */
interface AuthorAliasRepository {

    /** 按作者原名（去空白后）取全部缓存候选；没有返回空列表。 */
    suspend fun getCached(authorName: String): List<AliasCandidate>

    /** 保存该作者的全部候选（先清掉旧的再写）。 */
    suspend fun save(authorName: String, candidates: List<AliasCandidate>)
}

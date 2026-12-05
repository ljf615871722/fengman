package tachiyomi.domain.translation.repository

/**
 * P2: ML Kit 本地翻译的缓存。只缓存翻出来的结果（没翻出东西不写，避免把“失败”
 * 写死）。按 (mangaId, field) 一行，原文一起存——源站改了标题/简介，原文对不上
 * 就当缓存失效重翻。
 */
interface TranslationRepository {

    /** 取一条缓存；没有或原文对不上返回 null。 */
    suspend fun getCached(mangaId: Long, field: String, sourceText: String): String?

    /** 写一条缓存（INSERT OR REPLACE）。 */
    suspend fun save(
        mangaId: Long,
        field: String,
        sourceLang: String,
        sourceText: String,
        translatedText: String,
    )
}

package tachiyomi.data.authoralias

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import logcat.LogPriority
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.authoralias.model.AliasCandidate
import tachiyomi.domain.authoralias.model.AliasLookupResult
import tachiyomi.domain.authoralias.repository.AuthorAliasRepository
import java.io.IOException
import java.net.ConnectException
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * P1: “从公共库查中文名”。
 *
 * 顺序：本地缓存 → Bangumi（优先，最可能有中文名）→ Wikidata（兜底）。
 * AniList 与 MangaUpdates 不参与：AniList 的 Staff 名字没有中文字段，
 * MangaUpdates 的 API 要先账号登录拿 JWT（见 NOTES）。
 *
 * Bangumi（官方 OpenAPI https://bangumi.github.io/api/dist.json，2026-07-24 版，
 * 2026-12-05 核实；搜索接口标“实验性 API”，行为可能改）：
 * POST /v0/search/persons（body {"keyword": "..."}，不鉴权），取前 5 条；
 * 再 GET /v0/persons/{id} 逐条读 infobox 里的“中文名”。
 * 注意 v0 的 Person / PersonDetail 都没有 name_cn 字段，中文名只能从 infobox 解析；
 * 不带 career 过滤——多值 career 在文档里是“且”关系，带 ["mangaka","artist"] 会
 * 要求同时满足，反而漏人；前 3 条详情都验，只收带中文名的，由用户确认。
 * Wikidata（实测通过）：GET wbsearchentities，uselang=zh 取中文标签。
 *
 * 失败：每次请求最多 3 次、指数退避（1s → 2s → 4s）；离线（DNS 不通/连不上）
 * 单独返回 Offline，不当成“没有”；只缓存查到的结果。
 */
@Inject
@SingleIn(AppScope::class)
class AuthorAliasLookup(
    private val networkHelper: NetworkHelper,
    private val repository: AuthorAliasRepository,
) {

    suspend fun lookup(authorName: String, romajiName: String? = null): AliasLookupResult {
        val query = authorName.trim()
        if (query.isEmpty()) return AliasLookupResult.Empty
        return withContext(Dispatchers.IO) {
            val cached = repository.getCached(query)
            if (cached.isNotEmpty()) {
                return@withContext AliasLookupResult.Success(cached, fromCache = true)
            }

            val candidates = mutableListOf<AliasCandidate>()
            var sawOffline = false
            var sawError = false
            fun noteFailure(e: IOException) {
                if (e is UnknownHostException || e is ConnectException) {
                    sawOffline = true
                } else {
                    sawError = true
                }
                logcat(LogPriority.WARN, e) { "Author alias lookup failed for $query" }
            }

            // Bangumi：先原名，再罗马音（假名作者常只有罗马音能命中）。
            val keywords = listOfNotNull(query, romajiName?.takeIf { it.isNotBlank() && it != query })
            for (keyword in keywords) {
                try {
                    val personIds = withBackoff { searchBangumiPersons(keyword) }
                    for (personId in personIds.take(MAX_DETAIL_FETCH)) {
                        val chineseName = try {
                            withBackoff { fetchBangumiChineseName(personId) }
                        } catch (e: IOException) {
                            noteFailure(e)
                            null
                        }
                        if (chineseName != null) {
                            candidates += AliasCandidate(chineseName, source = SOURCE_BANGUMI)
                        }
                        if (candidates.size >= MAX_CANDIDATES) break
                    }
                } catch (e: IOException) {
                    noteFailure(e)
                }
                if (candidates.isNotEmpty()) break
            }

            // Wikidata 兜底：原名（日文检索）再罗马音（英文检索）。
            if (candidates.isEmpty()) {
                val wikidataQueries = keywords.map { keyword ->
                    val language = if (keyword.any { it.isKanaOrKanji() }) "ja" else "en"
                    keyword to language
                }
                for ((keyword, language) in wikidataQueries) {
                    try {
                        candidates += withBackoff { searchWikidata(keyword, language) }
                    } catch (e: IOException) {
                        noteFailure(e)
                    }
                    if (candidates.isNotEmpty()) break
                }
            }

            val deduped = candidates.distinctBy { it.chineseName }.take(MAX_CANDIDATES)
            when {
                deduped.isNotEmpty() -> {
                    repository.save(query, deduped)
                    AliasLookupResult.Success(deduped)
                }
                sawOffline -> AliasLookupResult.Offline
                sawError -> AliasLookupResult.Error("查询失败")
                else -> AliasLookupResult.Empty
            }
        }
    }

    /** Bangumi 人物搜索：返回人物 id 列表（最多 5 条）。 */
    private fun searchBangumiPersons(keyword: String): List<Long> {
        val body = JSONObject().put("keyword", keyword).toString()
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("$BANGUMI_BASE/v0/search/persons?limit=5")
            .post(body)
            .build()
        networkHelper.client.newCall(request).execute().use { response ->
            val payload = readOrThrow(response.code, response.body?.string())
            if (payload.isBlank()) return emptyList()
            val data = try {
                JSONObject(payload).optJSONArray("data")
            } catch (e: JSONException) {
                logcat(LogPriority.WARN, e) { "Author alias lookup: bad Bangumi search payload" }
                return emptyList()
            } ?: return emptyList()
            return (0 until data.length()).mapNotNull { index ->
                data.optJSONObject(index)?.optLong("id")?.takeIf { it > 0 }
            }
        }
    }

    /** Bangumi 人物详情：读 infobox 里的“中文名”，没有返回 null。 */
    private fun fetchBangumiChineseName(personId: Long): String? {
        val request = Request.Builder()
            .url("$BANGUMI_BASE/v0/persons/$personId")
            .get()
            .build()
        networkHelper.client.newCall(request).execute().use { response ->
            val payload = readOrThrow(response.code, response.body?.string())
            if (payload.isBlank()) return null
            val infobox = try {
                JSONObject(payload).optJSONArray("infobox")
            } catch (e: JSONException) {
                logcat(LogPriority.WARN, e) { "Author alias lookup: bad Bangumi detail payload" }
                return null
            } ?: return null
            for (i in 0 until infobox.length()) {
                val item = infobox.optJSONObject(i) ?: continue
                if (item.optString("key") != "中文名") continue
                return firstCjkString(item.opt("value"))?.trim()?.takeIf { it.isNotEmpty() }
            }
            return null
        }
    }

    /** Wikidata：按中文标签查，返回去重后的候选（最多 2 条，附中文描述供区分同名）。 */
    private fun searchWikidata(keyword: String, language: String): List<AliasCandidate> {
        val encoded = URLEncoder.encode(keyword, Charsets.UTF_8.name())
        val url = "$WIKIDATA_API?action=wbsearchentities&search=$encoded" +
            "&language=$language&uselang=zh&format=json"
        val request = Request.Builder().url(url).get().build()
        networkHelper.client.newCall(request).execute().use { response ->
            val payload = readOrThrow(response.code, response.body?.string())
            if (payload.isBlank()) return emptyList()
            val results = try {
                JSONObject(payload).optJSONArray("search")
            } catch (e: JSONException) {
                logcat(LogPriority.WARN, e) { "Author alias lookup: bad Wikidata payload" }
                return emptyList()
            } ?: return emptyList()
            return (0 until results.length()).mapNotNull { index ->
                val item = results.optJSONObject(index) ?: return@mapNotNull null
                val label = item.optString("label").trim()
                val description = item.optString("description").trim().takeIf { it.isNotEmpty() }
                if (label.isEmpty() || label == keyword || !containsCjk(label)) {
                    return@mapNotNull null
                }
                AliasCandidate(chineseName = label, source = SOURCE_WIKIDATA, note = description)
            }.take(2)
        }
    }

    /**
     * 读响应体：2xx 正常返回；404 当本次没命中（返回空串，上层按空结果处理）；
     * 429/5xx 抛 IOException 走指数退避；其他 4xx（如 400/403）抛
     * HttpClientErrorException——不是“没有中文名”，不重试，上层按查询失败处理。
     */
    private fun readOrThrow(code: Int, body: String?): String {
        if (code in 200..299) return body.orEmpty()
        if (code == 404) return ""
        if (code == 429 || code >= 500) throw IOException("HTTP $code")
        throw HttpClientErrorException(code)
    }

    /** 最多 3 次、1s → 2s → 4s 退避；IOException 用完次数后原样抛出；
     * HttpClientErrorException（明确的客户端错误）不重试，直接抛出。 */
    private suspend fun <T> withBackoff(block: () -> T): T {
        var delayMs = 1000L
        repeat(MAX_ATTEMPTS - 1) {
            try {
                return block()
            } catch (e: HttpClientErrorException) {
                throw e
            } catch (e: IOException) {
                delay(delayMs)
                delayMs *= 2
            }
        }
        return block()
    }

    /** 从 infobox 的 value 里取第一个含中文的字符串（value 可能是字符串或数组）。 */
    private fun firstCjkString(value: Any?): String? {
        when (value) {
            is String -> return value.takeIf { containsCjk(it) }
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    firstCjkString(value.opt(i))?.let { return it }
                }
            }
            is JSONObject -> {
                firstCjkString(value.opt("v"))?.let { return it }
                firstCjkString(value.opt("value"))?.let { return it }
            }
        }
        return null
    }

    private fun containsCjk(text: String): Boolean {
        return text.any { it in '\u4E00'..'\u9FFF' || it in '\u3400'..'\u4DBF' }
    }

    private fun Char.isKanaOrKanji(): Boolean {
        return this in '\u3040'..'\u30FF' || this in '\u4E00'..'\u9FFF'
    }

    /**
     * 明确的客户端错误（400/401/403 等）：请求本身有问题，重试也不会成功；
     * 与 429/5xx 的临时性 IOException 区分开，不走指数退避。
     */
    private class HttpClientErrorException(code: Int) : IOException("HTTP $code")

    companion object {
        private const val BANGUMI_BASE = "https://api.bgm.tv"
        private const val WIKIDATA_API = "https://www.wikidata.org/w/api.php"
        private const val SOURCE_BANGUMI = "Bangumi"
        private const val SOURCE_WIKIDATA = "Wikidata"
        private const val MAX_ATTEMPTS = 3
        private const val MAX_DETAIL_FETCH = 3
        private const val MAX_CANDIDATES = 3
    }
}

package tachiyomi.domain.manga.interactor

import dev.zacsweers.metro.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.util.TitleNormalizer

/**
 * 同系列归集：纯本地规则实现，不接 LLM、不写数据库。
 *
 * 按规范化后的「作者 + 主标题」把书库里的漫画聚成同系列组，候选别名来自各成员
 * 标题与 memo 里的 "feature_aliases" 字段。本类只产出建议结果与需要写入的 memo，
 * 调用方自行决定是否持久化（例如写入 Manga.memo），因此不会触碰数据库结构、
 * 不新增列、也不创建 migration。
 */
@Inject
class GroupSameSeries {

    /**
     * @param library 书库条目列表（LibraryManga 是 domain 层模型，可直接访问 manga.title/author/memo）
     * @return groups 至少含两本的同系列分组；memoUpdates 仅在别名集合发生变化时给出待写入的 memo
     */
    suspend operator fun invoke(library: List<LibraryManga>): Result {
        val groups = mutableListOf<SeriesGroup>()
        val memoUpdates = mutableMapOf<Long, JsonObject>()

        // 先按系列键分桶；空键（标题与作者都为空）不参与归集。
        val byKey = library.groupBy { entry ->
            TitleNormalizer.seriesKey(entry.manga.title, entry.manga.author ?: entry.manga.artist)
        }

        for ((key, members) in byKey) {
            if (key.isEmpty() || members.size < 2) continue

            // 别名种子 = 每个成员的规范化标题 + 各成员 memo 里已有的 feature_aliases。
            val incoming = buildSet {
                members.forEach { entry ->
                    add(entry.manga.title)
                    addAll(decodeAliases(entry.manga.memo))
                }
            }
            val merged = TitleNormalizer.mergeAliases(emptySet(), incoming)
            if (merged.isEmpty()) continue

            val suggestedAlias = suggestAlias(members, merged, key)

            // 只有当成员的别名集合与合并结果不同时，才生成 memo 更新，避免无意义写入。
            members.forEach { entry ->
                val existing = decodeAliases(entry.manga.memo)
                if (existing != merged) {
                    memoUpdates[entry.id] = memoWithAliases(entry.manga.memo, merged)
                }
            }

            groups += SeriesGroup(
                key = key,
                members = members,
                suggestedAlias = suggestedAlias,
            )
        }

        return Result(
            groups = groups.sortedBy { it.key },
            memoUpdates = memoUpdates,
        )
    }

    /** 建议别名：取规范化标题中出现次数最多的别名；并列时优先更短、再按字典序，保证结果稳定。 */
    private fun suggestAlias(
        members: List<LibraryManga>,
        aliases: Set<String>,
        fallbackKey: String,
    ): String {
        val titles = members.mapNotNull { entry ->
            TitleNormalizer.normalize(entry.manga.title).takeIf { it.isNotEmpty() }
        }
        if (titles.isEmpty()) return fallbackKey
        return titles
            .groupingBy { it }
            .eachCount()
            .filterKeys { it in aliases }
            .entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key.length }
                .thenBy { it.key })
            .firstOrNull()
            ?.key
            ?: fallbackKey
    }

    data class Result(
        /** 同系列分组（每组至少两本）。 */
        val groups: List<SeriesGroup>,
        /** LibraryManga.id -> 待写入的 memo（只含更新后的别名，其余字段原样保留）。 */
        val memoUpdates: Map<Long, JsonObject>,
    )

    data class SeriesGroup(
        /** 规范化后的系列键（作者|主标题）。 */
        val key: String,
        /** 该系列的书库成员。 */
        val members: List<LibraryManga>,
        /** 由成员标题投票产生的建议展示名。 */
        val suggestedAlias: String,
    )

    companion object {
        private const val ALIAS_KEY = "feature_aliases"

        /** 把别名集合编码成可直接放进 Manga.memo 的 JsonObject，供 UI / 恢复流程共享。 */
        fun encodeAliases(aliases: Set<String>): JsonObject = buildJsonObject {
            put(
                ALIAS_KEY,
                buildJsonArray {
                    aliases.filter { it.isNotBlank() }.distinct().sorted().forEach { add(JsonPrimitive(it)) }
                },
            )
        }

        /** 从 memo 中读取别名集合；缺失或格式异常时返回空集合，不抛异常。 */
        fun decodeAliases(memo: JsonObject?): Set<String> {
            val array = memo?.get(ALIAS_KEY) as? JsonArray ?: return emptySet()
            return array.mapNotNull { element: JsonElement ->
                (element as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            }.toSet()
        }

        /** 在保留 memo 原有其他键的前提下替换别名数组。 */
        private fun memoWithAliases(memo: JsonObject?, aliases: Set<String>): JsonObject {
            val base = memo ?: JsonObject(emptyMap())
            return JsonObject(base.toMap() + (ALIAS_KEY to encodeAliases(aliases)[ALIAS_KEY]!!))
        }

        /** 供调用方直接解析外部传入的别名 JSON 文本（容错，失败返回空集合）。 */
        fun decodeAliasesFromString(raw: String?): Set<String> {
            if (raw.isNullOrBlank()) return emptySet()
            return runCatching {
                decodeAliases(Json.parseToJsonElement(raw) as? JsonObject)
            }.getOrDefault(emptySet())
        }
    }
}

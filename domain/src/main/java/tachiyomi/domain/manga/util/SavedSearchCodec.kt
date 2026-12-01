package tachiyomi.domain.manga.util

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 保存搜索条件：把 FilterList 按「类型 + 名称 + 序列化 state」编码成可持久化字符串。
 * 不引用具体源实现，也不依赖 Android 组件；源卸载或过滤器变更时解码会跳过不再存在的项。
 */
@Serializable
data class SavedSearchState(
    val key: String,
    val value: String,
)

object SavedSearchCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 把 FilterList 编码为字符串；空列表返回空串。 */
    fun encode(filters: FilterList?): String {
        if (filters.isNullOrEmpty()) return ""
        val states = filters.mapNotNull { filter ->
            val key = keyOf(filter) ?: return@mapNotNull null
            SavedSearchState(key, encodeState(filter))
        }
        return json.encodeToString(states)
    }

    /** 把字符串解码回 FilterList；按名称匹配并逐类型还原 state。 */
    fun decode(encoded: String?, filters: FilterList): FilterList {
        if (encoded.isNullOrBlank()) return filters
        val saved = try {
            json.decodeFromString<List<SavedSearchState>>(encoded)
        } catch (e: Throwable) {
            return filters
        }
        val byName = saved.associateBy { it.key.substringAfter(DELIMITER, it.key) }
        val restored = filters.mapNotNull { filter ->
            val state = byName[filter.name] ?: return@mapNotNull null
            val expected = keyOf(filter) ?: return@mapNotNull null
            if (!state.key.startsWith(expected + DELIMITER)) return@mapNotNull null
            restoreState(filter, state.value)
            filter
        }
        return FilterList(restored)
    }

    private fun keyOf(filter: Filter<*>): String? = when (filter) {
        is Filter.Select<*> -> "select"
        is Filter.Text -> "text"
        is Filter.CheckBox -> "checkbox"
        is Filter.TriState -> "tristate"
        is Filter.Sort -> "sort"
        is Filter.Group<*> -> "group"
        else -> null
    }?.let { "$it$DELIMITER${filter.name}" }

    private fun encodeState(filter: Filter<*>): String = when (filter) {
        is Filter.Select<*> -> filter.state.toString()
        is Filter.Text -> filter.state
        is Filter.CheckBox -> filter.state.toString()
        is Filter.TriState -> filter.state.toString()
        is Filter.Sort -> {
            val s = (filter.state as? Filter.Sort.Selection)
            if (s == null) "" else "${s.index},${s.ascending}"
        }
        is Filter.Group<*> -> filter.state?.let { json.encodeToString(it.map { item -> item.toString() }) } ?: ""
        else -> ""
    }

    private fun restoreState(filter: Filter<*>, value: String) {
        when (filter) {
            is Filter.Select<*> -> filter.state = value.toIntOrNull() ?: 0
            is Filter.Text -> filter.state = value
            is Filter.CheckBox -> filter.state = value.toBoolean()
            is Filter.TriState -> filter.state = value.toIntOrNull() ?: Filter.TriState.STATE_IGNORE
            is Filter.Sort -> {
                val parts = value.split(",")
                val index = parts.getOrNull(0)?.toIntOrNull()
                filter.state = if (index != null) {
                    Filter.Sort.Selection(index, parts.getOrNull(1)?.toBoolean() ?: false)
                } else null
            }
            is Filter.Group<*> -> Unit // 动态选项组无法无损还原，跳过
            else -> Unit
        }
    }

    private const val DELIMITER = "\u001F"
}

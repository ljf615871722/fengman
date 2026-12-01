package tachiyomi.domain.manga.util

/**
 * 标题/作者规范化工具：供「多源虚拟聚合」与「同系列本地规则归集」共用。
 * 完全离线、无数据库依赖；只做字符串处理，不接触任何偏好或存储。
 */
object TitleNormalizer {
    private val volumePattern = Regex(
        """[\s　]*(第?\s*\d+\s*[卷話话篇部册])|vol\.?\s*\d+|volume\s*\d+|part\s*\d+""",
        RegexOption.IGNORE_CASE,
    )
    private val seasonPattern = Regex(
        """[\s　]*(第?\s*[一二三四五六七八九十\d]+\s*季)|season\s*\d+|s\d+""",
        RegexOption.IGNORE_CASE,
    )
    private val punctuationPattern = Regex("""[!！?？,，.。:：;；'‘’"“”\[\]（）()\-—_·]""")

    /** 规范化：小写、去卷号/话数/季号、去标点与空白。 */
    fun normalize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var text = raw.trim().lowercase()
        text = volumePattern.replace(text, "")
        text = seasonPattern.replace(text, "")
        text = punctuationPattern.replace(text, "")
        return Regex("""\s+""").replace(text, "")
    }

    /** 系列键：作者 + 主标题，用于把散落的同系列作品聚在一起。 */
    fun seriesKey(title: String?, author: String?): String {
        val normalizedTitle = normalize(title)
        val normalizedAuthor = normalize(author)
        return if (normalizedAuthor.isEmpty()) normalizedTitle else "$normalizedAuthor|$normalizedTitle"
    }

    /** 别名并集：把新别名并入已有集合，返回规范化后的去重合集。 */
    fun mergeAliases(existing: Set<String>, incoming: Collection<String>): Set<String> =
        (existing + incoming)
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .toSet()
}

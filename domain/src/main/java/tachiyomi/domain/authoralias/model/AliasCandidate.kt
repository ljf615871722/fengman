package tachiyomi.domain.authoralias.model

/**
 * P1: 公共库查到的中文名候选。只当备注名候选，用户在弹层里点一下填进输入框，
 * 点“确定”才保存；绝不当正式译名。
 *
 * @param chineseName 查到的中文名。
 * @param source 来源（"Bangumi" / "Wikidata"），展示时标明。
 * @param note 补充说明（如 Wikidata 的中文描述，用于区分同名人物）。
 */
data class AliasCandidate(
    val chineseName: String,
    val source: String,
    val note: String? = null,
)

/**
 * P1: 查中文别名的结果。离线单独一档：不断言“没有”，只说当前查不了；
 * 查不到（各家都返回空）与查失败（网络/服务端异常）也分开。
 */
sealed interface AliasLookupResult {
    /** 查到候选。fromCache 为 true 表示来自本地缓存。 */
    data class Success(val candidates: List<AliasCandidate>, val fromCache: Boolean = false) : AliasLookupResult

    /** 各家都查过，确实没有中文名。 */
    data object Empty : AliasLookupResult

    /** 离线（DNS 不通/连不上），不是“没有”。 */
    data object Offline : AliasLookupResult

    /** 网络通但查询失败（重试后仍异常），message 仅作记录，不直接展示原文。 */
    data class Error(val message: String) : AliasLookupResult
}

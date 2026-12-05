package eu.kanade.tachiyomi.ui.library

/**
 * P1: 作者名匹配工具。实现与 MangaViewModel 的 P0 逻辑逐字一致（多作者合写时按
 * 分隔符切分后逐段比对），抽出来供作者页与全局搜索复用；MangaViewModel 仍保留
 * 自己的副本，不动已核对过的 P0 代码。
 */
fun normalizeAuthorName(name: String): String? {
    return name.trim().replace(Regex("\\s+"), " ").takeIf { it.isNotEmpty() }
}

/**
 * Splits a possibly multi-author name into individual normalized names.
 * Sources often join several authors in one field, e.g. "作者A, 作者B" or
 * "作者A、作者B", while categories hold a single author each. Splitting both
 * sides and matching any segment keeps author matching working on
 * multi-author manga. Separators: , ， 、 & / ・ ; ；. Empty segments are dropped.
 */
fun splitAuthorNames(name: String): Set<String> {
    return name.split(Regex("[,，、&/・;；]")).mapNotNull { normalizeAuthorName(it) }.toSet()
}

/** 作者名 [name] 是否与任一给定名字匹配（多作者合写时逐段比对）。 */
fun authorNameMatches(name: String, candidates: Set<String>): Boolean {
    if (candidates.isEmpty()) return false
    return splitAuthorNames(name).any { it in candidates }
}

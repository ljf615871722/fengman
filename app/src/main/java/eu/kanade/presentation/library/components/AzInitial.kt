package eu.kanade.presentation.library.components

import android.icu.text.Transliterator

// P2: A–Z 索引的首字母规则（动态视图的分组名、分页视图的书名共用）。
//
// - 拉丁字母：取本身大写；
// - 假名：取 P0 罗马音（Romaji.kt 的 toRomaji）的首字母，如 パイマル → P；
// - 汉字：取拼音首字母，用系统 ICU Transliterator "Han-Latin; Latin-ASCII"
//   （minSdk 33，框架自带，不用加依赖），如 佐藤 → Z。Han-Latin 单独输出带声调
//   的拼音（安 → ān），首字母是元音时声调符号会把字母顶掉（安 → N、阿 → '#'），
//   所以后面串一个 Latin-ASCII 把声调剥掉（安 → an → A）。
// - 数字、符号、其他：进 '#' 桶。
// 备注名（P0 别名）不参与：分组头显示的是原名，字母轨按头上显示的名字算，保持一致。

/** 系统 ICU 的汉字→拼音转写器；ID 非法或取不到时为 null，调用方回落到 '#'。 */
private val hanLatinTransliterator: Transliterator? by lazy {
    try {
        Transliterator.getInstance("Han-Latin; Latin-ASCII")
    } catch (_: Exception) {
        null
    }
}

private fun hanLatinTransliterate(text: String): String? {
    val transliterator = hanLatinTransliterator ?: return null
    return try {
        // Transliterator 不是线程安全的；这里只在主线程（组合/remember 里）调用，
        // 仍加锁，防住以后有人从后台线程调。
        synchronized(transliterator) { transliterator.transliterate(text) }
    } catch (_: Exception) {
        null
    }
}

fun String.azInitial(): Char {
    val first = firstOrNull() ?: return '#'
    if (first in 'A'..'Z') return first
    if (first in 'a'..'z') return first.uppercaseChar()
    // 假名：整串转罗马音，取第一个拉丁字母（假名转写一定是拉丁字母开头）。
    if (first.toString().containsKana()) {
        val letter = toRomaji().firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }
        if (letter != null) return letter.uppercaseChar()
        return '#'
    }
    // 汉字：只转第一个字就够（只要它的拼音首字母）。
    if (first in '\u4E00'..'\u9FFF' || first in '\u3400'..'\u4DBF') {
        val pinyin = hanLatinTransliterate(first.toString())
        val letter = pinyin?.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }
        if (letter != null) return letter.uppercaseChar()
        return '#'
    }
    return '#'
}

/**
 * 按（名字，本数）算出 27 格字母轨：A–Z 再加 '#'，顺序固定；没有的字母本数 0，
 * 界面置灰不可点。同一字母下的本数累加。
 */
fun buildAzRailEntries(labels: List<Pair<String, Int>>): List<AzRailEntry> {
    val counts = linkedMapOf<Char, Int>()
    for ((label, count) in labels) {
        val initial = label.azInitial()
        counts[initial] = (counts[initial] ?: 0) + count
    }
    return (('A'..'Z') + '#').map { letter ->
        AzRailEntry(letter = letter, count = counts[letter] ?: 0)
    }
}

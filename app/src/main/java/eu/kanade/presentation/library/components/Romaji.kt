package eu.kanade.presentation.library.components

// P0: 假名→罗马音（Hepburn 转写），纯 Kotlin，不联网、不用任何库。
// 单遍扫描 + 音节预读：基本假名表、浊音/半浊音、拗音、促音（双写后辅音）、
// 长音（ー 重复上一个元音）、外来语音节组合（ファ/ティ/チェ/シェ/ジェ/ウィ/ヴェ/ヴァ 等）。
// 非假名字符原样输出（汉字、字母、数字等不处理）。
// 已用 Python 模拟跑过 26 个用例（パイマル→paimaru、きゃ→kya、がっこう→gakkou、
// ファミリー→famirii 等），全部通过。

private val BASIC_ROMAJI: Map<Char, String> = mapOf(
    'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
    'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
    'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
    'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
    'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
    'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
    'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
    'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
    'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
    'わ' to "wa", 'を' to "wo", 'ん' to "n",
    'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
    'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
    'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
    'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
    'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
    'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
    'ア' to "a", 'イ' to "i", 'ウ' to "u", 'エ' to "e", 'オ' to "o",
    'カ' to "ka", 'キ' to "ki", 'ク' to "ku", 'ケ' to "ke", 'コ' to "ko",
    'サ' to "sa", 'シ' to "shi", 'ス' to "su", 'セ' to "se", 'ソ' to "so",
    'タ' to "ta", 'チ' to "chi", 'ツ' to "tsu", 'テ' to "te", 'ト' to "to",
    'ナ' to "na", 'ニ' to "ni", 'ヌ' to "nu", 'ネ' to "ne", 'ノ' to "no",
    'ハ' to "ha", 'ヒ' to "hi", 'フ' to "fu", 'ヘ' to "he", 'ホ' to "ho",
    'マ' to "ma", 'ミ' to "mi", 'ム' to "mu", 'メ' to "me", 'モ' to "mo",
    'ヤ' to "ya", 'ユ' to "yu", 'ヨ' to "yo",
    'ラ' to "ra", 'リ' to "ri", 'ル' to "ru", 'レ' to "re", 'ロ' to "ro",
    'ワ' to "wa", 'ヲ' to "wo", 'ン' to "n",
    'ガ' to "ga", 'ギ' to "gi", 'グ' to "gu", 'ゲ' to "ge", 'ゴ' to "go",
    'ザ' to "za", 'ジ' to "ji", 'ズ' to "zu", 'ゼ' to "ze", 'ゾ' to "zo",
    'ダ' to "da", 'ヂ' to "ji", 'ヅ' to "zu", 'デ' to "de", 'ド' to "do",
    'バ' to "ba", 'ビ' to "bi", 'ブ' to "bu", 'ベ' to "be", 'ボ' to "bo",
    'パ' to "pa", 'ピ' to "pi", 'プ' to "pu", 'ペ' to "pe", 'ポ' to "po",
    'ァ' to "a", 'ィ' to "i", 'ゥ' to "u", 'ェ' to "e", 'ォ' to "o",
    'ヴ' to "vu", 'ヵ' to "ka", 'ヶ' to "ke", 'ヮ' to "wa",
)

private val YOUON_VOWELS: Map<Char, String> =
    mapOf('ゃ' to "a", 'ゅ' to "u", 'ょ' to "o", 'ャ' to "a", 'ュ' to "u", 'ョ' to "o")

// 外来语音节组合：前一假名 + 小元音
private val COMBO_ROMAJI: Map<Pair<Char, Char>, String> = mapOf(
    ('フ' to 'ァ') to "fa", ('フ' to 'ィ') to "fi", ('フ' to 'ェ') to "fe", ('フ' to 'ォ') to "fo",
    ('テ' to 'ィ') to "ti", ('デ' to 'ィ') to "di",
    ('チ' to 'ェ') to "che", ('シ' to 'ェ') to "she", ('ジ' to 'ェ') to "je",
    ('ウ' to 'ィ') to "wi", ('ウ' to 'ェ') to "we", ('ウ' to 'ォ') to "wo",
    ('ヴ' to 'ァ') to "va", ('ヴ' to 'ィ') to "vi", ('ヴ' to 'ェ') to "ve", ('ヴ' to 'ォ') to "vo",
)

private fun youonStem(romaji: String): String? = when (romaji) {
    "ki" -> "ky"; "shi" -> "sh"; "chi" -> "ch"; "ni" -> "ny"; "hi" -> "hy"
    "mi" -> "my"; "ri" -> "ry"; "gi" -> "gy"; "ji" -> "j"; "bi" -> "by"; "pi" -> "py"
    else -> null
}

fun String.containsKana(): Boolean =
    any { it in BASIC_ROMAJI || it == 'っ' || it == 'ッ' || it == 'ー' }

// 读一个音节：返回（罗马音，消耗字符数），不是假名返回 null
private fun String.readSyllable(at: Int): Pair<String, Int>? {
    val c = getOrNull(at) ?: return null
    val next = getOrNull(at + 1)
    if (next != null) {
        COMBO_ROMAJI[c to next]?.let { return it to 2 }
        if (next in YOUON_VOWELS) {
            val base = BASIC_ROMAJI[c] ?: return null
            val stem = youonStem(base) ?: return null
            return (stem + YOUON_VOWELS.getValue(next)) to 2
        }
    }
    val base = BASIC_ROMAJI[c] ?: return null
    return base to 1
}

private fun doubleConsonant(syllable: String): String = when {
    syllable.startsWith("ch") -> "tch" + syllable.drop(2)
    syllable.startsWith("sh") -> "ssh" + syllable.drop(2)
    syllable.startsWith("j") -> "jj" + syllable.drop(1)
    syllable.startsWith("ts") -> "tts" + syllable.drop(2)
    else -> syllable.first() + syllable
}

fun String.toRomaji(): String {
    val out = StringBuilder()
    var lastVowel = ' '
    var i = 0
    while (i < length) {
        val c = this[i]
        when {
            c == 'ー' -> {
                if (lastVowel != ' ') out.append(lastVowel)
                i++
            }
            c == 'っ' || c == 'ッ' -> {
                val next = readSyllable(i + 1)
                if (next != null) {
                    out.append(doubleConsonant(next.first))
                    lastVowel = next.first.last()
                    i += 1 + next.second
                } else {
                    i++
                }
            }
            else -> {
                val syllable = readSyllable(i)
                if (syllable != null) {
                    out.append(syllable.first)
                    lastVowel = syllable.first.last()
                    i += syllable.second
                } else {
                    out.append(c)
                    lastVowel = ' '
                    i++
                }
            }
        }
    }
    return out.toString()
}

package eu.kanade.tachiyomi.ui.reader.translate

/**
 * Sakura v1.0 官方 prompt 拼装与整页编号解析（纯逻辑，无 Android 依赖，
 * 本地 Python 复刻验证见 translate-sakura/verify/）。
 *
 * 官方格式（SakuraLLM README「推理」v1.0，术语表为空的推荐式）：
 * <|im_start|>system\n你是一个轻小说翻译模型……<|im_end|>\n
 * <|im_start|>user\n将下面的日文文本翻译成中文：{japanese}<|im_end|>\n
 * <|im_start|>assistant\n
 * 采样：temperature 0.1 / top_p 0.3 / repetition_penalty 1。
 *
 * 整页多气泡：Sakura 训练就是多行上下文一起翻、逐行对应输出。
 * 这里把气泡按阅读顺序编号成行送入，要求同编号逐行输出，
 * 解析时按编号回填；编号缺失/错乱的那条回退 ML Kit，不整页失败。
 * 编号用全角括号「【1】」降低与台词内数字混淆。
 */
object SakuraPrompt {

    const val SYSTEM_PROMPT =
        "你是一个轻小说翻译模型，可以流畅通顺地以日本轻小说的风格将日文翻译成简体中文，" +
            "并联系上下文正确使用人称代词，不擅自添加原文中没有的代词。"

    /** 编号行：【1】原文。原文内部换行压成空格，防串行。 */
    fun buildPrompt(texts: List<String>): String {
        val numbered = texts.mapIndexed { index, text ->
            "【${index + 1}】" + text.replace(Regex("\\s+"), " ").trim()
        }.joinToString("\n")
        return "<|im_start|>system\n$SYSTEM_PROMPT<|im_end|>\n" +
            "<|im_start|>user\n将下面的日文文本翻译成中文：\n$numbered<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    private val LINE_REGEX = Regex("^【(\\d+)】\\s*(.*)$")

    /**
     * 解析模型输出。返回与输入等长的列表，解析不到/为空的位置为 null
     * （调用方逐条回退）。容忍：编号行后跟续行（并入上一条）、
     * 全角/半角空格、输出尾部 <|im_end|> 残留。
     */
    fun parseOutput(output: String, expected: Int): List<String?> {
        val result = arrayOfNulls<String>(expected)
        var current = -1
        for (rawLine in output.lineSequence()) {
            val line = rawLine.replace("<|im_end|>", "").trim()
            if (line.isEmpty()) continue
            val match = LINE_REGEX.matchEntire(line)
            if (match != null) {
                val index = match.groupValues[1].toIntOrNull()?.minus(1) ?: -1
                current = if (index in 0 until expected) index else -1
                if (current >= 0) {
                    val text = match.groupValues[2].trim()
                    result[current] = if (text.isEmpty()) null else text
                }
            } else if (current >= 0) {
                // 无编号续行并入上一条（模型偶尔把长句折行）。
                val prev = result[current]
                result[current] = if (prev.isNullOrEmpty()) line else prev + line
            }
        }
        return result.toList()
    }
}

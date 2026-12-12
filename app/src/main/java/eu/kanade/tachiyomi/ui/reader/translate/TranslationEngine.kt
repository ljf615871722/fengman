package eu.kanade.tachiyomi.ui.reader.translate

/**
 * 日漫本地翻译的翻译引擎接口（P0，2026-12-12）。
 *
 * Boss 铁律：只用本地翻译，图片和文字不出手机。实现类只能用端侧模型，
 * 不许接任何联网翻译 API。
 *
 * 引擎做成可插拔：P0 用 [MlKitTranslationEngine] 验证 OCR+嵌字地基；
 * 质量不够时换 SakuraLLM 本地大模型（整页带上下文翻），管线不用动。
 */
interface TranslationEngine {

    /** 模型状态（供设置页显示和翻译前检查）。 */
    enum class ModelState {
        /** 模型已下载，可离线翻译。 */
        Downloaded,

        /** 正在下载。 */
        Downloading,

        /** 未下载（且当前可以下载）。 */
        NotDownloaded,

        /** 未下载且当前不能下载（例如没连 Wi-Fi，遵循仅 Wi-Fi 下载规则）。 */
        NeedsWifi,

        /** 设备不支持（例如没有 Google Play 服务）。 */
        Unavailable,
    }

    /** 查当前模型状态，不触发下载。 */
    suspend fun modelState(): ModelState

    /**
     * 确保模型可用：已下载直接返回 true；未下载则按规则下载
     * （ML Kit 实现只在 Wi-Fi 下下，与 LocalTranslator 同一规则）。
     * 返回 false 表示现在翻不了（没 Wi-Fi / 下载失败 / 设备不支持），
     * 调用方给用户中文提示，不抛异常。
     */
    suspend fun ensureModel(): Boolean

    /**
     * 批量翻译。输入输出一一对应、同序；某条翻失败时该条回退原文，
     * 不整批失败。空串原样返回。
     */
    suspend fun translate(texts: List<String>): List<String>
}

package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

/**
 * 翻译引擎复合层（Sakura 阶段）：[TranslationEngine] 的正式绑定。
 *
 * 策略（Boss 定：译文自然优先，但不能翻不了）：
 * - 设置选 Sakura 且模型已下载 → Sakura 整页编号批量翻，
 *   解析失败/空串的气泡逐条回退 ML Kit；
 * - Sakura 模型没下好 → ensureModel 先尝试 Wi-Fi 下载，
 *   下不了则 ML Kit 兜底（不整页报 ModelNotReady）；
 * - 设置选 ML Kit → 直走 ML Kit，并释放 Sakura native 内存。
 *
 * 引擎选择存 SharedPreferences（key: translation_engine），
 * 设置页读写见 ReaderSettingsViewModel。
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class CompositeTranslationEngine(
    private val context: Context,
    private val sakura: SakuraTranslationEngine,
    private val mlKit: MlKitTranslationEngine,
) : TranslationEngine {

    enum class EngineChoice { Sakura, MlKit }

    /** 最近一页实际用的翻译引擎，进诊断小字（p7）。 */
    @Volatile
    var lastEngineUsed: String = ""
        private set

    var choice: EngineChoice
        get() = if (prefs().getString(KEY_ENGINE, CHOICE_SAKURA) == CHOICE_MLKIT) {
            EngineChoice.MlKit
        } else {
            EngineChoice.Sakura
        }
        set(value) {
            prefs().edit()
                .putString(
                    KEY_ENGINE,
                    if (value == EngineChoice.MlKit) CHOICE_MLKIT else CHOICE_SAKURA,
                )
                .apply()
            if (value == EngineChoice.MlKit) sakura.releaseModel()
        }

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override suspend fun modelState(): TranslationEngine.ModelState =
        if (choice == EngineChoice.Sakura) sakura.modelState() else mlKit.modelState()

    override suspend fun ensureModel(): Boolean {
        if (choice == EngineChoice.MlKit) return mlKit.ensureModel()
        // p6：翻译途中绝不触发 1.26GB 模型下载（无超时，
        // 转圈根源之一）；下载只走设置页。模型已就绪则后台
        // 预载，下一页不现付加载时间；没下好直接 ML Kit 兜底。
        if (sakura.isDownloaded()) {
            sakura.preload()
            return true
        }
        return mlKit.ensureModel()
    }

    override suspend fun translate(texts: List<String>): List<String> {
        if (choice == EngineChoice.MlKit) {
            lastEngineUsed = "MLKit(设置)"
            return mlKit.translate(texts)
        }
        val sakuraResults = try {
            // 第二道熔断：Sakura 等锁+推理内部有界，这里兜底防挂起。
            // 预算给足 Sakura（Boss 只要自然），VM 15s 总封顶兜 UI。
            withTimeoutOrNull(12_500L) { sakura.translate(texts) }
                ?: texts.map { "" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura translate failed, ML Kit fallback" }
            texts.map { "" }
        }
        // 罗马音泄漏（soko 类）按失败条目逐条回退，不上屏（p7）。
        val cleaned = sakuraResults.map {
            if (hasRomanLeak(it)) "" else it
        }
        val missing = cleaned.indices.filter { cleaned[it].isBlank() }
        if (missing.isEmpty()) {
            lastEngineUsed = "Sakura"
            return cleaned
        }
        val fallback = withTimeoutOrNull(2_500L) {
            mlKit.translate(missing.map { texts[it] })
        } ?: missing.map { texts[it] }
        val merged = cleaned.toMutableList()
        missing.forEachIndexed { i, index ->
            merged[index] = fallback.getOrElse(i) { texts[index] }
        }
        lastEngineUsed = if (missing.size == texts.size) {
            "MLKit(回退:${sakura.lastFailureReason.ifEmpty { "Sakura无结果" }})"
        } else {
            "Sakura+MLKit(部分回退)"
        }
        return merged
    }

    /** 后台预载 Sakura（已下载才载，不触发下载）。 */
    fun preloadSakura() {
        if (choice == EngineChoice.Sakura && sakura.isDownloaded()) sakura.preload()
    }

    /** 设置页下载按钮：按当前选择下对应模型。 */
    suspend fun downloadSelectedModel(): Boolean =
        if (choice == EngineChoice.Sakura) sakura.ensureModel() else mlKit.ensureModel()

    /** Sakura 下载进度（设置页显示），-1 = 未在下载。 */
    val sakuraDownloadProgress get() = sakura.downloadProgress

    companion object {
        private const val PREFS_NAME = "manga_translation"
        private const val KEY_ENGINE = "translation_engine"
        private const val CHOICE_SAKURA = "sakura"
        private const val CHOICE_MLKIT = "mlkit"

        /** 连续拉丁字母 ≥2 视为罗马音泄漏（UE Ku 也抓）。 */
        val ROMAN_LEAK_REGEX = Regex("[A-Za-z]{2,}")

        /** 常见拉丁短标识，判泄漏前先剔除。 */
        val LATIN_WHITELIST_REGEX = Regex("(?i)(?<![A-Za-z])(OK|NG|AI|H)(?![A-Za-z])")

        /** 整框罗马音判定：剔白名单后仍有拉丁串即泄漏。 */
        fun hasRomanLeak(text: String): Boolean =
            ROMAN_LEAK_REGEX.containsMatchIn(LATIN_WHITELIST_REGEX.replace(text, ""))
    }
}

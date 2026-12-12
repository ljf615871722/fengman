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
        if (choice == EngineChoice.MlKit) return mlKit.translate(texts)
        val sakuraResults = try {
            // 第二道熔断：Sakura 内部已有 15s 超时，这里 20s 兜底防任何挂起。
            withTimeoutOrNull(11_000L) { sakura.translate(texts) } ?: texts.map { "" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura translate failed, ML Kit fallback" }
            texts.map { "" }
        }
        val missing = sakuraResults.indices.filter { sakuraResults[it].isBlank() }
        if (missing.isEmpty()) return sakuraResults
        val fallback = mlKit.translate(missing.map { texts[it] })
        val merged = sakuraResults.toMutableList()
        missing.forEachIndexed { i, index ->
            merged[index] = fallback.getOrElse(i) { texts[index] }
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
    }
}

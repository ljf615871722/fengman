package tachiyomi.data.translation

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.Translation
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.suspendCancellableCoroutine
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.translation.repository.TranslationRepository
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * P2: ML Kit 离线翻译（只翻漫画的标题/简介/标签，日文/英文→中文；作者名不翻，
 * 作者名只做 P0 的音译+备注名）。
 *
 * 依赖与 API（2026-12-05 按官方文档 developers.google.com/ml-kit/language/translation/android
 * 核实）：com.google.mlkit:translate:17.0.3；TranslatorOptions.Builder()
 * .setSourceLanguage()/.setTargetLanguage()；Translation.getClient(options)；
 * translator.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())；
 * translator.translate(text)。Task 用 suspendCancellableCoroutine 桥成挂起函数，
 * 不另加 kotlinx-coroutines-play-services 依赖。
 *
 * 规则（Boss 定的）：
 * - 模型按需下载、仅 Wi-Fi（先查本机是不是 Wi-Fi，再让 DownloadConditions
 *   requireWifi 兜底），绝不打包进 APK；
 * - 翻一次就存数据库缓存（translation_cache），以后直接读缓存不再翻；原文变了
 *   缓存失效重翻；
 * - 只翻当前这本漫画（用户点了“翻译”才翻），绝不在启动时全库翻；
 * - 没装 Google Play 服务或模型下不了时，调用方把翻译入口直接隐藏/显示提示，
 *   这里不抛、不报错（isPlayServicesAvailable 供 ViewModel 在开详情页时查一次）。
 * - 不碰任何联网翻译（百度、DeepSeek 都已取消）。
 *
 * 语种判定（启发式，不另下一个语言识别模型）：含假名 → 日文；只有汉字（无假名）
 * → 按日文翻（书架是日漫，汉字串默认当作日文；真中文串翻出来基本原样，不会翻坏）；
 * 只有拉丁字母 → 英文；其余（纯数字/符号）不翻。
 * Translator 实例按语种缓存，进程内复用（官方建议用完 close；这里是常驻单例，
 * 反复翻译同一对语种，关了反而每次重建——进程结束即释放）。
 */
@Inject
@SingleIn(AppScope::class)
class LocalTranslator(
    private val context: Context,
    private val repository: TranslationRepository,
) {

    /** 缓存字段名。 */
    companion object {
        const val FIELD_TITLE = "title"
        const val FIELD_DESCRIPTION = "description"
        const val FIELD_TAGS = "tags"
    }

    /** 翻完的一本漫画；哪个字段是 null，界面就显示哪个字段的原文。 */
    data class TranslatedManga(
        val title: String?,
        val description: String?,
        val tags: List<String>?,
        /** 有字段因没 Wi-Fi 下不了模型（其余字段可能已从缓存翻出）。 */
        val needsWifi: Boolean,
        /** 是否真动手翻过（全是“不用翻”时为 false，调用方保持原状、不报失败）。 */
        val attempted: Boolean,
    )

    /** 翻译进行到哪一步（供 ViewModel 更新“正在下载模型 / 正在翻译”）。 */
    enum class Phase {
        DownloadingModel,
        Translating,
    }

    private sealed interface FieldResult {
        data class Done(val text: String) : FieldResult
        data object Skipped : FieldResult
        data object NeedsWifi : FieldResult
        data object Failed : FieldResult
    }

    private sealed interface ModelResult {
        data object Ready : ModelResult
        data object NeedsWifi : ModelResult
        data object Failed : ModelResult
    }

    private val translators = mutableMapOf<String, Translator>()

    /** 本进程内已确认下好的模型（省得每次都走一次 Task；Task 本身是最终依据）。 */
    private val downloadedLanguages = mutableSetOf<String>()

    private var playServicesAvailable: Boolean? = null

    /**
     * 手机有没有 Google Play 服务（ML Kit 模型要靠它下载）。只查包名在不在、
     * 启用没有——不拉 play-services-base 依赖（它未必在 classpath 上）。
     * 结果进程内缓存一次。
     */
    fun isPlayServicesAvailable(): Boolean {
        playServicesAvailable?.let { return it }
        val available = try {
            val info = context.packageManager.getPackageInfo(
                "com.google.android.gms",
                PackageManager.PackageInfoFlags.of(0),
            )
            info.applicationInfo?.enabled == true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        playServicesAvailable = available
        return available
    }

    /** 翻一本漫画的三个字段；每个字段先读缓存，缓存没有才走模型。 */
    suspend fun translateManga(
        manga: Manga,
        onPhaseChanged: (Phase) -> Unit = {},
    ): TranslatedManga {
        val tags = manga.genre?.filter { it.isNotBlank() }.orEmpty()
        val titleResult = translateField(manga.id, FIELD_TITLE, manga.title, onPhaseChanged)
        val descriptionResult = manga.description
            ?.let { translateField(manga.id, FIELD_DESCRIPTION, it, onPhaseChanged) }
            ?: FieldResult.Skipped
        val tagsResult = if (tags.isEmpty()) {
            FieldResult.Skipped
        } else {
            translateField(manga.id, FIELD_TAGS, tags.joinToString("\n"), onPhaseChanged)
        }

        val results = listOf(titleResult, descriptionResult, tagsResult)
        // 标签是一次翻完、按行拆回来的；行数对不上（模型吞/吐了换行）就丢弃整组译文，防串行。
        val translatedTags = (tagsResult as? FieldResult.Done)?.text
            ?.split("\n")
            .takeIf { it?.size == tags.size }
            .also {
                if (it == null && tagsResult is FieldResult.Done) {
                    logcat(LogPriority.WARN) { "Translated tags line count mismatch for manga ${manga.id}" }
                }
            }

        return TranslatedManga(
            title = (titleResult as? FieldResult.Done)?.text,
            description = (descriptionResult as? FieldResult.Done)?.text,
            tags = translatedTags,
            needsWifi = results.any { it is FieldResult.NeedsWifi },
            attempted = results.any { it !is FieldResult.Skipped },
        )
    }

    private suspend fun translateField(
        mangaId: Long,
        field: String,
        sourceText: String,
        onPhaseChanged: (Phase) -> Unit,
    ): FieldResult {
        if (sourceText.isBlank()) return FieldResult.Skipped
        repository.getCached(mangaId, field, sourceText)?.let { return FieldResult.Done(it) }

        val sourceLang = detectSourceLanguage(sourceText) ?: return FieldResult.Skipped
        when (ensureModelDownloaded(sourceLang, onPhaseChanged)) {
            ModelResult.NeedsWifi -> return FieldResult.NeedsWifi
            ModelResult.Failed -> return FieldResult.Failed
            ModelResult.Ready -> Unit
        }
        onPhaseChanged(Phase.Translating)
        return try {
            val translated = getTranslator(sourceLang).translate(sourceText).awaitTask()
            repository.save(mangaId, field, sourceLang, sourceText, translated)
            FieldResult.Done(translated)
        } catch (e: Exception) {
            // 模型可能被系统清掉：下次重下，不把“已下好”记死。
            if (e is MlKitException) downloadedLanguages.remove(sourceLang)
            logcat(LogPriority.WARN, e) { "ML Kit translate failed ($field, $sourceLang)" }
            FieldResult.Failed
        }
    }

    private fun getTranslator(sourceLang: String): Translator {
        return translators.getOrPut(sourceLang) {
            val options = TranslatorOptions.Builder()
                .setSourceLanguage(sourceLang)
                .setTargetLanguage(TranslateLanguage.CHINESE)
                .build()
            Translation.getClient(options)
        }
    }

    private suspend fun ensureModelDownloaded(
        sourceLang: String,
        onPhaseChanged: (Phase) -> Unit,
    ): ModelResult {
        if (downloadedLanguages.contains(sourceLang)) return ModelResult.Ready
        if (!isWifiConnected()) return ModelResult.NeedsWifi
        onPhaseChanged(Phase.DownloadingModel)
        return try {
            getTranslator(sourceLang)
                .downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())
                .awaitTask()
            downloadedLanguages.add(sourceLang)
            ModelResult.Ready
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "ML Kit model download failed ($sourceLang)" }
            ModelResult.Failed
        }
    }

    private fun isWifiConnected(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun detectSourceLanguage(text: String): String? {
        if (text.isBlank()) return null
        return when {
            // 假名（平假名 U+3040–U+309F、片假名 U+30A0–U+30FF）→ 日文。
            text.any { it in '\u3040'..'\u309F' || it in '\u30A0'..'\u30FF' } ->
                TranslateLanguage.JAPANESE
            // 只有汉字 → 按日文翻（见文件头注释）。
            text.any { it in '\u4E00'..'\u9FFF' || it in '\u3400'..'\u4DBF' } ->
                TranslateLanguage.JAPANESE
            // 只有拉丁字母 → 英文。
            text.any { it.isLetter() } -> TranslateLanguage.ENGLISH
            else -> null
        }
    }

    /** Task → 挂起函数（不另加 play-services 协程依赖）。Task 被取消时也要结束协程，
     * 否则调用方永远挂在 Downloading/Translating 状态；协程被取消时 Task 继续跑，结果忽略。 */
    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }
}

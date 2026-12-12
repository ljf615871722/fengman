package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import logcat.LogPriority
import net.ladenthin.llama.LlamaModel
import net.ladenthin.llama.parameters.InferenceParameters
import net.ladenthin.llama.parameters.ModelParameters
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * SakuraLLM 1.5B（Qwen2.5-1.5B 微调日译中）端侧翻译引擎。
 *
 * Boss 唯一要求：译文自然不生硬。ML Kit 逐句机翻做不到，Sakura 是
 * 轻小说/Galgame 领域微调模型，整页多气泡带上下文一次翻，人称和语气
 * 连贯。模型 CC BY-NC-SA 4.0（禁商用，个人自用无碍），不打包进 APK，
 * 首次 Wi-Fi 下载约 1.26GB 到 app 私有目录，之后完全离线。
 *
 * 推理走 llama.cpp 的 Android AAR（net.ladenthin:llama-android，
 * Maven Central，arm64-v8a，consumer R8 规则随 AAR 分发）。
 * 注意 4.6.47 ORT 教训：app/proguard-rules.pro 仍显式 keep
 * net.ladenthin.llama.**，不只信 AAR 自带规则。
 *
 * 模型文件：官方仓库 SakuraLLM/Sakura-1.5B-Qwen2.5-v1.0-GGUF 只有
 * fp16（3.56GB，手机太重）；量化版用社区 imatrix Q5_K_S
 * （shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX，1.26GB）。
 * 下载后校验文件大小 + GGUF 魔数；SHA-256 需首次实测后钉死
 * （见 NOTES 未验证项），校验不过删文件不加载。
 */
@Inject
@SingleIn(AppScope::class)
class SakuraTranslationEngine(
    private val context: Context,
) : TranslationEngine {

    /** 下载进度 0..1，-1 = 未在下载。设置页显示用。 */
    private val mutableDownloadProgress = MutableStateFlow(-1f)
    val downloadProgress: StateFlow<Float> = mutableDownloadProgress

    @Volatile
    private var downloading = false

    private val inferenceMutex = Mutex()

    /**
     * 熔断标记：一次推理超时后置 true，后续直接回退 ML Kit，
     * 不再排队等可能卡死的 native 调用（真机实锤：全局转圈）。
     * 后台 native 若最终返回，自动解除熔断。
     */
    @Volatile
    private var inferencePoisoned = false

    /** 熔断到期时刻：过期自动重试，不永久退 ML Kit（p7）。 */
    @Volatile
    private var poisonedUntilMs = 0L

    /** 最近一次没跑上/失败原因，进诊断小字定位（p7）。 */
    @Volatile
    var lastFailureReason: String = ""
        private set

    private fun isPoisoned(): Boolean {
        if (!inferencePoisoned) return false
        if (System.currentTimeMillis() >= poisonedUntilMs) {
            inferencePoisoned = false
            return false
        }
        return true
    }

    /** 推理跑在独立 scope，超时取消等待但不假装能停 native。 */
    private val inferenceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var model: LlamaModel? = null

    private val modelFile: File
        get() = File(context.filesDir, "sakura/$MODEL_FILE_NAME")

    override suspend fun modelState(): TranslationEngine.ModelState {
        if (downloading) return TranslationEngine.ModelState.Downloading
        if (isModelReady()) return TranslationEngine.ModelState.Downloaded
        return if (isWifiConnected()) {
            TranslationEngine.ModelState.NotDownloaded
        } else {
            TranslationEngine.ModelState.NeedsWifi
        }
    }

    override suspend fun ensureModel(): Boolean {
        if (isModelReady()) return true
        if (!isWifiConnected()) return false
        return downloadModel()
    }

    /**
     * 整页编号批量翻译。解析不到的气泡返回原文占位，
     * 由 [CompositeTranslationEngine] 逐条回退 ML Kit
     * （这里无法区分「译文恰好等于原文」与失败，故失败条目
     * 用空串标记，复合引擎见空串即回退）。
     */
    override suspend fun translate(texts: List<String>): List<String> {
        if (texts.isEmpty()) return texts
        if (!isModelReady()) {
            lastFailureReason = "模型未下载"
            return texts.map { "" }
        }
        if (isPoisoned()) {
            lastFailureReason = "熔断中"
            return texts.map { "" }
        }
        // p7：等锁而不是 tryLock 立退。预载占锁加载模型时旧逻辑
        // 直接退 ML Kit 出生硬译文（真机彩页实锤）；等预载/上一页
        // 推理结束（上限 LOCK_WAIT）再跑 Sakura，Boss 只要自然。
        // 等不到才退 ML Kit 并标明原因。
        val locked = withTimeoutOrNull(LOCK_WAIT_MS) {
            inferenceMutex.lock()
            true
        } ?: false
        if (!locked) {
            lastFailureReason = "忙(等锁超时)"
            logcat(LogPriority.WARN) { "Sakura busy, ML Kit fallback" }
            return texts.map { "" }
        }
        val deferred = inferenceScope.async {
            try {
                val llama = loadModel() ?: return@async texts.map { "" }
                val prompt = SakuraPrompt.buildPrompt(texts)
                val params = InferenceParameters(prompt)
                    .withTemperature(0.1f)
                    .withTopP(0.3f)
                    .withNPredict(maxPredictTokens(texts))
                    .withStopStrings("<|im_end|>", "<|endoftext|>")
                val output = llama.complete(params)
                val parsed = SakuraPrompt.parseOutput(output, texts.size)
                    .map { it ?: "" }
                if (parsed.all { it.isBlank() }) lastFailureReason = "输出解析空"
                parsed
            } catch (e: Throwable) {
                lastFailureReason = "推理异常"
                logcat(LogPriority.WARN, e) { "Sakura inference failed" }
                texts.map { "" }
            } finally {
                inferenceMutex.unlock()
                // native 最终返回（哪怕超时后）说明没真卡死，解除熔断。
                inferencePoisoned = false
            }
        }
        return try {
            withTimeoutOrNull(INFERENCE_TIMEOUT_MS) { deferred.await() }
                ?: run {
                    // 超时：模型可能复读生成到上限或 native 卡住。
                    // 熔断 Sakura，本页逐条回退 ML Kit，绝不无限转圈。
                    inferencePoisoned = true
                    poisonedUntilMs = System.currentTimeMillis() + POISON_MS
                    lastFailureReason = "推理超时"
                    logcat(LogPriority.WARN) {
                        "Sakura inference timeout ${INFERENCE_TIMEOUT_MS}ms, circuit open"
                    }
                    texts.map { "" }
                }
        } catch (e: CancellationException) {
            // 用户翻页/退出取消等待；native 后台继续，锁由 finally 释放，
            // 期间新请求 tryLock 失败走 ML Kit，不死锁。
            throw e
        }
    }

    private fun maxPredictTokens(texts: List<String>): Int =
        (texts.sumOf { it.length } * 3 / 2 + 64).coerceIn(256, 1024)

    private fun loadModel(): LlamaModel? {
        model?.let { return it }
        return try {
            val params = ModelParameters()
                .setModel(modelFile.absolutePath)
                .setCtxSize(2048)
            LlamaModel(params).also { model = it }
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura model load failed" }
            null
        }
    }

    /**
     * 后台预载模型（p6）：缓存命中秒出时模型还没加载，
     * 下一页实时翻译要现付 1.26GB 加载+ctx 分配的几秒。
     * 预载与推理共用 inferenceMutex（tryLock，忙则跳过），
     * 不阻塞当前页。loadModel 内部已缓存，重复调用无成本。
     */
    fun preload() {
        if (model != null || !isModelReady() || isPoisoned()) return
        if (!inferenceMutex.tryLock()) return
        inferenceScope.launch {
            try {
                loadModel()
            } finally {
                inferenceMutex.unlock()
            }
        }
    }

    /** 模型文件是否已下载就绪（不触发下载）。 */
    fun isDownloaded(): Boolean = isModelReady()

    /** 释放 native 内存（约 1.5GB）。切回 ML Kit 或内存紧张时调用。 */
    fun releaseModel() {
        if (inferenceMutex.isLocked) {
            // native 推理进行中关闭模型可能崩溃；本次不释放，
            // 进程内常驻约 1.5GB，下次空闲再释放。不置熔断，
            // 免得切引擎动作把后续 Sakura 全打退 ML Kit（p7）。
            logcat(LogPriority.WARN) { "Sakura busy, skip releaseModel" }
            return
        }
        try {
            model?.close()
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura model close failed" }
        }
        model = null
    }

    private fun isModelReady(): Boolean {
        val file = modelFile
        if (!file.isFile || file.length() < MIN_MODEL_BYTES) return false
        return try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
            }
        } catch (e: Throwable) {
            false
        }
    }

    /**
     * Wi-Fi 下载，断点续传（Range），下到 .part 校验后改名。
     * 主源 HuggingFace，失败换 hf-mirror（官方 README 推荐镜像）。
     */
    private suspend fun downloadModel(): Boolean = withContext(Dispatchers.IO) {
        if (downloading) return@withContext false
        downloading = true
        mutableDownloadProgress.value = 0f
        try {
            val dir = modelFile.parentFile
            dir?.mkdirs()
            val part = File(dir, "$MODEL_FILE_NAME.part")
            var ok = false
            for (url in MODEL_URLS) {
                if (downloadFrom(url, part)) {
                    ok = true
                    break
                }
                logcat(LogPriority.WARN) { "Sakura download failed from $url" }
            }
            if (!ok) return@withContext false
            if (part.length() < MIN_MODEL_BYTES || !hasGgufMagic(part)) {
                part.delete()
                return@withContext false
            }
            // 记录实际 SHA-256 到日志，首次真机下载后钉死 EXPECTED_SHA256。
            logcat(LogPriority.INFO) { "Sakura model sha256=${sha256(part)}" }
            if (EXPECTED_SHA256.isNotEmpty() && sha256(part) != EXPECTED_SHA256) {
                part.delete()
                return@withContext false
            }
            if (modelFile.exists()) modelFile.delete()
            part.renameTo(modelFile)
        } catch (e: Throwable) {
            logcat(LogPriority.WARN, e) { "Sakura download failed" }
            false
        } finally {
            downloading = false
            mutableDownloadProgress.value = -1f
        }
    }

    private fun downloadFrom(url: String, part: File): Boolean {
        val client = OkHttpClient()
        var downloaded = if (part.isFile) part.length() else 0L
        val request = Request.Builder().url(url).apply {
            if (downloaded > 0) header("Range", "bytes=$downloaded-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 206) return false
            val body = response.body ?: return false
            // 服务器忽略 Range 返回 200 时从头下。
            if (response.code == 200) downloaded = 0L
            val total = downloaded + body.contentLength().coerceAtLeast(0)
            FileOutputStream(part, downloaded > 0).use { out ->
                val buffer = ByteArray(64 * 1024)
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            mutableDownloadProgress.value =
                                (downloaded.toFloat() / total).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        }
        return part.length() >= MIN_MODEL_BYTES
    }

    private fun hasGgufMagic(file: File): Boolean = try {
        file.inputStream().use { input ->
            val magic = ByteArray(4)
            input.read(magic) == 4 && String(magic, Charsets.US_ASCII) == "GGUF"
        }
    } catch (e: Throwable) {
        false
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    companion object {
        /** 整页推理超时熔断（正常一页约 4-6 秒，含模型现加载）。 */
        const val INFERENCE_TIMEOUT_MS = 9_000L

        /** 等预载/上一页推理释放锁的上限，宁等 Sakura 不轻易退 ML Kit。 */
        const val LOCK_WAIT_MS = 3_500L

        /** 熔断时长：过期自动重试 Sakura，不永久生硬。 */
        const val POISON_MS = 45_000L

        const val MODEL_FILE_NAME = "sakura-1.5b-qwen2.5-v1.0-Q5KS.gguf"

        /** Q5_K_S 约 1.26GB；下限留余量防截断文件误判就绪。 */
        const val MIN_MODEL_BYTES = 1_100_000_000L

        /** 首次真机下载实测后填入钉死（见 NOTES）。 */
        const val EXPECTED_SHA256 = ""

        val MODEL_URLS = listOf(
            "https://huggingface.co/shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX/" +
                "resolve/main/$MODEL_FILE_NAME",
            "https://hf-mirror.com/shing3232/Sakura-1.5B-Qwen2.5-v1.0-GGUF-IMX/" +
                "resolve/main/$MODEL_FILE_NAME",
        )
    }
}

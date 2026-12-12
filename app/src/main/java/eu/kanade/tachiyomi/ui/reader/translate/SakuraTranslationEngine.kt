package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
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
        if (!isModelReady()) return texts.map { "" }
        return withContext(Dispatchers.Default) {
            inferenceMutex.withLock {
                try {
                    val llama = loadModel() ?: return@withLock texts.map { "" }
                    val prompt = SakuraPrompt.buildPrompt(texts)
                    val params = InferenceParameters(prompt)
                        .withTemperature(0.1f)
                        // TODO(编译验证): withTopP 为 kherud 系 API 惯例名，
                        // 官方 README 只实证 withTemperature/withStopStrings/
                        // withNPredict；构建时若无此方法删掉本行，
                        // temperature 0.1 已足够压随机性。
                        .withTopP(0.3f)
                        .withNPredict(maxPredictTokens(texts))
                        .withStopStrings("<|im_end|>")
                    val output = llama.complete(params)
                    SakuraPrompt.parseOutput(output, texts.size)
                        .map { it ?: "" }
                } catch (e: Throwable) {
                    // native 加载/推理 Error 也兜住，整批回退 ML Kit，
                    // 不带崩阅读器（4.6.47 教训）。
                    logcat(LogPriority.WARN, e) { "Sakura inference failed" }
                    texts.map { "" }
                }
            }
        }
    }

    private fun maxPredictTokens(texts: List<String>): Int =
        (texts.sumOf { it.length } * 2 + 64).coerceIn(128, 1024)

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

    /** 释放 native 内存（约 1.5GB）。切回 ML Kit 或内存紧张时调用。 */
    fun releaseModel() {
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

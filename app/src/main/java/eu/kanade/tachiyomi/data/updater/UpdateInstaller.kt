package eu.kanade.tachiyomi.data.updater

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import eu.kanade.tachiyomi.extension.util.ExtensionInstaller
import eu.kanade.tachiyomi.util.storage.getUriCompat
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File

/**
 * 应用更新安装器：封装「下载完成后拉起系统安装确认」的纯逻辑。
 *
 * 重要说明（非静默安装）：
 * 1. 本类只用 Intent.ACTION_VIEW 把 APK 交给系统的 Package Installer，
 *    用户仍必须在系统界面点击「安装」才会真正安装，不是静默安装、也没有提权。
 * 2. 不改动签名校验逻辑：Android 系统自身会做签名与未知来源校验。
 * 3. URI 通过 FileProvider（原项目 AndroidManifest.xml:237-245 已声明 authority
 *    "${applicationId}.provider"）授权，跨进程读取 APK 时加 FLAG_GRANT_READ_URI_PERMISSION。
 * 4. 与原 NewUpdateScreenModel.kt:106-112 的 ACTION_VIEW 路径等价，只是抽成可复用对象。
 */
object UpdateInstaller {

    /**
     * 拉起系统安装确认界面。
     * @param context 用于 startActivity 的 Context
     * @param apkFile 已下载完成的 APK 文件
     */
    fun installApk(context: Context, apkFile: File) {
        if (!apkFile.exists()) {
            // 文件被 externalCacheDir 清理时给出日志，调用方仍可提示用户重新下载
            logcat(LogPriority.WARN) { "更新 APK 不存在：${apkFile.absolutePath}" }
            return
        }

        // FileProvider 生成 content:// URI，避免 file:// 暴露导致的 FileUriExposedException
        val apkUri = FileProvider.getUriForFile(
            context.applicationContext,
            "${context.packageName}.provider",
            apkFile,
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, ExtensionInstaller.APK_MIME)
            // 系统安装界面在独立 task 中显示，并临时授予 APK 读取权限
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            // 没有可处理 APK 的应用等异常情况交给调用方感知，这里只记录
            logcat(LogPriority.ERROR, e) { "无法拉起系统安装确认界面" }
        }
    }
}

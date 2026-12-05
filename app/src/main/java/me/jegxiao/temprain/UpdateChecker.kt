package me.jegxiao.temprain

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * App 内 GitHub Release 自更新（分册规范）：
 *  - 公开仓库直接 GET releases/latest（带 User-Agent；未登录限 60 次/小时）
 *  - 用 versionName 语义化比较（tag 去 v），完整版本号以 versionCode 为准
 *  - APK 只下载到 cacheDir/updates，PackageManager 校验包名
 *  - 安装走系统安装器（ACTION_VIEW + FileProvider），需 REQUEST_INSTALL_PACKAGES
 */
object UpdateChecker {
    private const val OWNER = "JegXiao"
    private const val REPO = "temprain"
    private const val API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val UA = "TempRain-Android"

    /** 浏览器兜底入口：GitHub 在部分网络下不可达时，直接交给浏览器 */
    const val RELEASES_PAGE_URL = "https://github.com/$OWNER/$REPO/releases/latest"
    const val APK_DIRECT_URL = "https://github.com/$OWNER/$REPO/releases/latest/download/TempRain.apk"

    data class ReleaseInfo(
        val tag: String,
        val version: String,
        val apkUrl: String,
        val pageUrl: String
    )

    class UpdateException(message: String) : Exception(message)

    /** 查询最新 Release，失败抛 UpdateException（带 HTTP 状态） */
    fun fetchLatest(): ReleaseInfo {
        val conn = URL(API_URL).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val code = conn.responseCode
            if (code != 200) throw UpdateException("GitHub API HTTP $code")
            parse(conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(body: String): ReleaseInfo {
        val json = JSONObject(body)
        val tag = json.optString("tag_name")
        if (tag.isBlank()) throw UpdateException("Release 缺少 tag_name")
        val pageUrl = json.optString("html_url")
        val apkUrl = json.optJSONArray("assets")?.let { arr ->
            (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?.optString("browser_download_url")
        }
        if (apkUrl.isNullOrBlank()) throw UpdateException("该 Release 没有 APK 附件")
        return ReleaseInfo(tag, tag.removePrefix("v"), apkUrl, pageUrl)
    }

    /** 语义化版本比较：a 高于 b 返回正数，相等 0 */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".", "-").mapNotNull { it.toIntOrNull() }
        val pb = b.split(".", "-").mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x - y
        }
        return 0
    }

    fun isNewer(latest: String, current: String): Boolean = compareVersions(latest, current) > 0

    /** 下载 APK 到 cacheDir/updates 并校验包名 */
    fun download(
        context: Context,
        info: ReleaseInfo,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(dir, "TempRain-${info.version}.apk")
        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            val code = conn.responseCode
            if (code !in 200..299) throw UpdateException("APK 下载 HTTP $code")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        val pm = context.packageManager
        val archive = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(out.absolutePath, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(out.absolutePath, 0)
        }
        if (archive?.packageName != context.packageName) {
            out.delete()
            throw UpdateException("下载的 APK 包名不匹配：${archive?.packageName ?: "无法解析"}")
        }
        return out
    }

    /** Android 8.0+ 需要用户授予「安装未知应用」 */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** 拉起系统安装器（现代 Android 不允许静默安装） */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    /** 清理已下载的更新包 */
    fun clearCache(context: Context) {
        File(context.cacheDir, "updates").deleteRecursively()
    }
}
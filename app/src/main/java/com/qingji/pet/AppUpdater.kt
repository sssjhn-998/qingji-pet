package com.qingji.pet

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile

/**
 * 远程升级接口（软件内自动检测 + 软件内直连下载 + FileProvider 原地安装，绝不跳转浏览器）。
 */
object UpdateConfig {
    const val GITHUB_OWNER = "sssjhn-998"
    const val GITHUB_REPO = "qingji-pet"
    const val REPO_FULL_NAME = "$GITHUB_OWNER/$GITHUB_REPO"
    const val REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
    const val RELEASES_PAGE_URL = "$REPO_URL/releases"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    /** 国内实时检测清单源（优先香港高速零缓存节点，再兜底 GitHub API 与 CDN） */
    val FEED_CANDIDATES = listOf(
        "https://hk.gh-proxy.com/https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/main/version.json",
        LATEST_RELEASE_API,
        "https://gh-proxy.org/https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/main/version.json",
        "https://testingcf.jsdelivr.net/gh/$GITHUB_OWNER/$GITHUB_REPO@main/version.json",
    )

    /** 国内 GitHub Release 多节点加速前缀（优先实测最快的香港节点，失败自动切换） */
    val CHINA_DOWNLOAD_PROXIES = listOf(
        "https://hk.gh-proxy.com/",
        "https://gh-proxy.org/",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
    )

    const val CHINA_DOWNLOAD_PROXY = "https://hk.gh-proxy.com/"
}

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val latestVersion: String,
        val releaseNotes: String,
        val chinaDownloadUrl: String,
        val directDownloadUrl: String,
        val releasePageUrl: String,
    ) : UpdateCheckResult()
    data class NoReleaseYet(val releasePageUrl: String) : UpdateCheckResult()
    data class Error(val message: String, val releasePageUrl: String) : UpdateCheckResult()
}

interface UpdateChecker {
    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult
}

/**
 * 默认实现：国内实时清单 + GitHub Releases API 多源容灾（无需内置任何 Token）。
 */
class GitHubReleaseUpdateChecker(
    private val feedUrls: List<String> = UpdateConfig.FEED_CANDIDATES,
    private val releasesPageUrl: String = UpdateConfig.RELEASES_PAGE_URL,
) : UpdateChecker {

    override suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        var saw404 = false
        var lastError = "网络不可用或超时，请稍后重试"

        for (feedUrl in feedUrls) {
            var conn: HttpURLConnection? = null
            try {
                val urlWithBust = if ("version.json" in feedUrl) "$feedUrl?t=${System.currentTimeMillis() / 60_000}" else feedUrl
                conn = (URL(urlWithBust).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 6_000
                    readTimeout = 6_000
                    setRequestProperty("Accept", "application/vnd.github+json, application/json")
                    setRequestProperty("User-Agent", "QingJiPet/$currentVersion")
                }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    saw404 = true
                    continue
                }
                if (code !in 200..299) {
                    lastError = "检查失败（HTTP $code）"
                    continue
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    .trimStart('\uFEFF')
                    .trim()
                val parsed = parseFeed(JSONObject(body), currentVersion) ?: continue
                return@withContext parsed
            } catch (_: Exception) {
                lastError = "网络不可用或超时，请稍后重试"
            } finally {
                conn?.disconnect()
            }
        }

        if (saw404) {
            UpdateCheckResult.NoReleaseYet(releasesPageUrl)
        } else {
            UpdateCheckResult.Error(lastError, releasesPageUrl)
        }
    }

    private fun parseFeed(json: JSONObject, currentVersion: String): UpdateCheckResult? {
        if (json.has("versionName")) {
            val latest = json.optString("versionName").trim().removePrefix("v").removePrefix("V")
            if (latest.isBlank()) return null
            val notes = json.optString("releaseNotes", "优化体验并修复已知问题").trim()
            val directUrl = json.optString("apkUrl").trim().ifBlank { releasesPageUrl }
            val chinaUrl = json.optString("chinaMirrorUrl").trim().ifBlank { toChinaMirrorUrl(directUrl) }
            return if (isNewerVersion(latest, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    latestVersion = latest,
                    releaseNotes = notes,
                    chinaDownloadUrl = chinaUrl,
                    directDownloadUrl = directUrl,
                    releasePageUrl = releasesPageUrl,
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestVersion = latest)
            }
        }

        if (json.has("tag_name")) {
            val latest = json.optString("tag_name").trim().removePrefix("v").removePrefix("V")
                .ifBlank { currentVersion }
            val notes = json.optString("body", "新版本已发布").trim()
            val htmlUrl = json.optString("html_url").ifBlank { releasesPageUrl }
            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        break
                    }
                }
            }
            val directUrl = apkUrl ?: htmlUrl
            val chinaUrl = if (apkUrl != null) toChinaMirrorUrl(apkUrl) else htmlUrl
            return if (isNewerVersion(latest, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    latestVersion = latest,
                    releaseNotes = notes,
                    chinaDownloadUrl = chinaUrl,
                    directDownloadUrl = directUrl,
                    releasePageUrl = htmlUrl,
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestVersion = latest)
            }
        }
        return null
    }

    companion object {
        fun toChinaMirrorUrl(url: String): String {
            return if (url.startsWith("https://github.com/")) {
                UpdateConfig.CHINA_DOWNLOAD_PROXY + url
            } else {
                url
            }
        }

        fun isNewerVersion(latest: String, current: String): Boolean {
            val lParts = latest.removePrefix("v").removePrefix("V").split(".").mapNotNull { it.toIntOrNull() }
            val cParts = current.removePrefix("v").removePrefix("V").split(".").mapNotNull { it.toIntOrNull() }
            val maxLen = maxOf(lParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val l = lParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (l != c) return l > c
            }
            return false
        }
    }
}

object AppUpdater {
    private val checker: UpdateChecker = GitHubReleaseUpdateChecker()

    fun getCurrentVersionName(context: Context): String {
        return try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    suspend fun check(context: Context): UpdateCheckResult {
        return checker.checkForUpdate(getCurrentVersionName(context))
    }

    /**
     * 软件内流式下载 APK（多国内代理节点 + GitHub 直连自动容灾，自动处理 302 重定向，校验 APK 头魔数）。
     */
    suspend fun downloadApk(
        context: Context,
        update: UpdateCheckResult.UpdateAvailable,
        preferDirect: Boolean = false,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val candidates = buildCandidateDownloadUrls(update, preferDirect)
        val dir = File(context.cacheDir, "ota_updates").apply { mkdirs() }
        val targetFile = File(dir, "qingji-pet-v${update.latestVersion}.apk")
        val tempFile = File(dir, "qingji-pet-v${update.latestVersion}.apk.part")

        var lastError = "下载失败，请检查网络后重试"

        for (candidate in candidates) {
            try {
                if (tempFile.exists()) tempFile.delete()
                val conn = openFollowingRedirects(candidate, getCurrentVersionName(context))
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        lastError = "下载节点返回 HTTP $code"
                        continue
                    }
                    val total = conn.contentLengthLong
                    val startMs = System.currentTimeMillis()
                    var downloaded = 0L
                    var lastEmit = 0L
                    var checkedHeader = false
                    var validApk = true
                    var tooSlow = false

                    conn.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                if (!checkedHeader) {
                                    checkedHeader = true
                                    // APK 是 ZIP 容器，前两字节必为 'P' 'K'，防止代理返回 HTML 错误页
                                    if (n < 2 || buf[0] != 0x50.toByte() || buf[1] != 0x4B.toByte()) {
                                        validApk = false
                                        break
                                    }
                                }
                                output.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                // 若持续超过 8 秒且均速低于 25 KB/s，主动放弃该慢节点切换下一节点
                                val elapsed = now - startMs
                                if (elapsed >= 8_000L && downloaded * 1000L / elapsed < 25 * 1024L) {
                                    tooSlow = true
                                    break
                                }
                                if (now - lastEmit >= 120L || (total > 0L && downloaded >= total)) {
                                    lastEmit = now
                                    val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                    withContext(Dispatchers.Main) {
                                        onProgress(frac, downloaded, total)
                                    }
                                }
                            }
                        }
                    }

                    val truncated = total > 0L && downloaded != total
                    val zipIntact = !tooSlow && validApk && !truncated && downloaded >= 200_000L && isValidApkZip(tempFile)
                    if (!zipIntact) {
                        tempFile.delete()
                        lastError = when {
                            tooSlow -> "当前镜像节点过慢，已自动切换备用节点"
                            truncated -> "下载中途断开导致文件不完整，已自动切换备用节点"
                            else -> "下载节点返回异常文件，已自动切换备用节点"
                        }
                        continue
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                    withContext(Dispatchers.Main) {
                        onProgress(1f, downloaded, if (total > 0L) total else downloaded)
                    }
                    return@withContext Result.success(targetFile)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                tempFile.delete()
                lastError = e.message?.takeIf { it.isNotBlank() } ?: "网络波动，下载中断"
            }
        }
        Result.failure(IllegalStateException(lastError))
    }

    private fun isValidApkZip(file: File): Boolean {
        return try {
            ZipFile(file).use { z ->
                z.getEntry("AndroidManifest.xml") != null && z.getEntry("classes.dex") != null
            }
        } catch (_: Exception) {
            false
        }
    }

    /** 通过 FileProvider 在软件内直接拉起系统安装器覆盖安装（不跳转浏览器）。 */
    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildCandidateDownloadUrls(
        update: UpdateCheckResult.UpdateAvailable,
        preferDirect: Boolean,
    ): List<String> {
        val list = LinkedHashSet<String>()
        if (preferDirect) {
            if (update.directDownloadUrl.isNotBlank()) list.add(update.directDownloadUrl)
            if (update.chinaDownloadUrl.isNotBlank()) list.add(update.chinaDownloadUrl)
        } else {
            if (update.chinaDownloadUrl.isNotBlank()) list.add(update.chinaDownloadUrl)
            if (update.directDownloadUrl.startsWith("https://github.com/")) {
                UpdateConfig.CHINA_DOWNLOAD_PROXIES.forEach { proxy ->
                    list.add(proxy + update.directDownloadUrl)
                }
            }
            if (update.directDownloadUrl.isNotBlank()) list.add(update.directDownloadUrl)
        }
        return list.toList()
    }

    private fun openFollowingRedirects(startUrl: String, version: String): HttpURLConnection {
        var current = startUrl
        repeat(6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "QingJiPet/$version")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("重定向地址为空")
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("下载重定向次数过多")
    }

    fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "未找到可用的浏览器打开链接", Toast.LENGTH_SHORT).show()
        }
    }
}

package com.qingji.pet

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 远程升级接口（已预填 GitHub 仓库 + 国内多节点高速容灾）。
 *
 * 以后发版只需：
 *  1. 在 GitHub 发布新 Release（如 v1.0.1）并上传 APK 附件；
 *  2. 同步更新仓库根目录 version.json（可选，不更新也会自动走 GitHub Releases API 兜底）。
 * App 打开时会自动静默检测更新，发现新版本后直接提供“国内高速下载”与“GitHub 直连”。
 */
object UpdateConfig {
    const val GITHUB_OWNER = "sssjhn-998"
    const val GITHUB_REPO = "qingji-pet"
    const val REPO_FULL_NAME = "$GITHUB_OWNER/$GITHUB_REPO"
    const val REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
    const val RELEASES_PAGE_URL = "$REPO_URL/releases"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    /** 国内实时检测清单源（优先零缓存实时源，再兜底 CDN，彻底解决 jsDelivr 缓存延迟） */
    val FEED_CANDIDATES = listOf(
        "https://gh-proxy.com/https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/main/version.json",
        LATEST_RELEASE_API,
        "https://testingcf.jsdelivr.net/gh/$GITHUB_OWNER/$GITHUB_REPO@main/version.json",
        "https://cdn.jsdelivr.net/gh/$GITHUB_OWNER/$GITHUB_REPO@main/version.json",
    )

    /** 国内 GitHub Release 加速前缀 */
    const val CHINA_DOWNLOAD_PROXY = "https://gh-proxy.com/"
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
 * 默认实现：jsDelivr 国内 CDN 清单 + GitHub Releases API 多源容灾（无需内置任何 Token）。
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
        // 1) version.json 格式（jsDelivr 国内秒开）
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

        // 2) GitHub Releases API 格式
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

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
 * 远程升级接口（预留并已预填 GitHub 仓库信息）。
 *
 * 后续发版只需在 GitHub 仓库创建 Release（tag 如 v1.0.1）并上传新 APK 附件，
 * App 点击“检查更新”即可自动比对版本号并引导下载安装。
 */
object UpdateConfig {
    const val GITHUB_OWNER = "sssjhn-998"
    const val GITHUB_REPO = "qingji-pet"
    const val REPO_FULL_NAME = "$GITHUB_OWNER/$GITHUB_REPO"
    const val REPO_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
    const val RELEASES_PAGE_URL = "$REPO_URL/releases"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
}

sealed class UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class UpdateAvailable(
        val latestVersion: String,
        val releaseNotes: String,
        val apkDownloadUrl: String?,
        val releasePageUrl: String,
    ) : UpdateCheckResult()
    data class NoReleaseYet(val releasePageUrl: String) : UpdateCheckResult()
    data class Error(val message: String, val releasePageUrl: String) : UpdateCheckResult()
}

interface UpdateChecker {
    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult
}

/**
 * 默认实现：直接查询 GitHub Releases API（无需内置任何 Token/密钥）。
 * 后续如需接入国内高速镜像或自建 OTA 服务，实现 [UpdateChecker] 接口替换即可。
 */
class GitHubReleaseUpdateChecker(
    private val apiUrl: String = UpdateConfig.LATEST_RELEASE_API,
    private val releasesPageUrl: String = UpdateConfig.RELEASES_PAGE_URL,
) : UpdateChecker {

    override suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "QingJiPet/$currentVersion")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.NoReleaseYet(releasesPageUrl)
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("检查失败（HTTP $code）", releasesPageUrl)
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            val latest = tagName.removePrefix("v").removePrefix("V").ifBlank { currentVersion }
            val notes = json.optString("body").trim()
            val htmlUrl = json.optString("html_url").ifBlank { releasesPageUrl }

            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        break
                    }
                }
            }

            if (isNewerVersion(latest, currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    latestVersion = latest,
                    releaseNotes = notes,
                    apkDownloadUrl = apkUrl,
                    releasePageUrl = htmlUrl,
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion = currentVersion, latestVersion = latest)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("网络不可用或超时，请稍后重试", releasesPageUrl)
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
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

package com.dayvbrowser.app.engine

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val latestTag: String,
    val releaseUrl: String,
    val error: String = ""
)

object UpdateChecker {
    const val GITHUB_REPO_URL = "https://github.com/RaceAnime/day-vbrowser"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/RaceAnime/day-vbrowser/releases/latest"

    fun checkForUpdates(currentVersion: String): UpdateCheckResult {
        return try {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "DayVBrowserAndroid/1.0")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()

            if (code !in 200..299) {
                return UpdateCheckResult(false, "", GITHUB_REPO_URL, "HTTP $code from GitHub")
            }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim()
            val htmlUrl = json.optString("html_url", GITHUB_REPO_URL).ifBlank { GITHUB_REPO_URL }
            val newer = compareSemver(tag.removePrefix("v"), currentVersion.removePrefix("v")) > 0
            UpdateCheckResult(newer, tag, htmlUrl)
        } catch (e: Exception) {
            UpdateCheckResult(false, "", GITHUB_REPO_URL, e.localizedMessage ?: "Offline / network error")
        }
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }
}

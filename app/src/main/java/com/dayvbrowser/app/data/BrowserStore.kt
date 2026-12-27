package com.dayvbrowser.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class SearchEngine(val label: String, val searchUrl: String) {
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    GOOGLE("Google", "https://www.google.com/search?q=%s"),
    BRAVE("Brave", "https://search.brave.com/search?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?query=%s")
}

enum class DohProvider(val label: String, val mode: Int, val uri: String) {
    CLOUDFLARE("Cloudflare 1.1.1.1", 2, "https://mozilla.cloudflare-dns.com/dns-query"),
    ADGUARD("AdGuard DNS (AdBlock)", 2, "https://dns.adguard-dns.com/dns-query"),
    QUAD9("Quad9 (Malware Shield)", 2, "https://dns.quad9.net/dns-query"),
    OFF("System Default", 0, "")
}

enum class ProxyType(val label: String) {
    HTTP("HTTP"),
    SOCKS5("SOCKS5")
}

data class BrowserSettings(
    val darkMode: Boolean = true, // Royal Gold Dark default
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,
    val dohProvider: DohProvider = DohProvider.CLOUDFLARE,
    val proxyEnabled: Boolean = false,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 9050, // Orbot default
    val adBlockEnabled: Boolean = true,
    val cookieBlockerEnabled: Boolean = true,
    val mediaGrabberEnabled: Boolean = true,
    val downloadThreads: Int = 8,
    val wifiOnlyDownloads: Boolean = false,
    val autoRemuxHls: Boolean = true,
    val totalBlocked: Long = 0L
)

data class BookmarkEntry(
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class HistoryEntry(
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

data class GrabbedMedia(
    val url: String,
    val mime: String,
    val sizeBytes: Long,
    val pageUrl: String,
    val title: String,
    val qualityLabel: String = "",
    val referer: String = "",
    val origin: String = "",
    val cookie: String = "",
    val thumbnailUrl: String = "",
    val durationSec: Long = -1L,
    val bandwidthBps: Long = 0L,
    val tabId: Int = -1,
    val audioUrl: String = "",
    val audioMime: String = "",
    val category: String = "", // "video", "audio", "image", "file"
    val detectedAt: Long = System.currentTimeMillis()
) {
    val isHls: Boolean get() = url.contains(".m3u8", ignoreCase = true) || mime.contains("mpegurl", ignoreCase = true)
    val isDash: Boolean get() = url.contains(".mpd", ignoreCase = true) || mime.contains("dash", ignoreCase = true)
    val isImage: Boolean
        get() = category == "image" ||
            mime.startsWith("image/", ignoreCase = true) ||
            Regex("\\.(jpe?g|png|webp|gif|svg|avif|bmp|tiff?|heic)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    val isAudio: Boolean
        get() = category == "audio" ||
            mime.startsWith("audio/", ignoreCase = true) ||
            Regex("\\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    val isVideo: Boolean
        get() = category == "video" ||
            isHls || isDash ||
            mime.startsWith("video/", ignoreCase = true) ||
            Regex("\\.(mp4|m4v|webm|mkv|mov|avi|flv|wmv|3gp)(\\?|#|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)
    val isStreamable: Boolean get() = isVideo || isAudio
    val isFile: Boolean get() = category == "file" || (!isStreamable && !isImage)
    val isPreview: Boolean get() = qualityLabel.contains("preview", true) || url.contains("preview", true)
    val rankScore: Int
        get() {
            var s = 0
            if (isPreview) s -= 500
            if (isHls && qualityLabel.contains("Master", true)) s += 1200
            else if (isHls) s += 900
            else if (isVideo) s += 400
            else if (isAudio) s += 300
            else if (isFile) s += 200
            else if (isImage) s += 100
            if (qualityLabel.contains("2160p") || qualityLabel.contains("4K")) s += 800
            else if (qualityLabel.contains("1440p")) s += 700
            else if (qualityLabel.contains("1080p")) s += 600
            else if (qualityLabel.contains("720p")) s += 500
            else if (qualityLabel.contains("480p")) s += 350
            else if (qualityLabel.contains("360p")) s += 250
            if (sizeBytes > 10 * 1024 * 1024L) s += 120
            else if (sizeBytes > 1024 * 1024L) s += 60
            return s
        }
    val displayName: String
        get() {
            val fromPath = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            if (fromPath.isNotBlank() && fromPath.contains('.') && !fromPath.equals("videoplayback", true) && fromPath.length <= 72) {
                return fromPath
            }
            val safeTitle = title.replace(Regex("[^A-Za-z0-9._ -]"), "").trim().take(42)
            val qShort = qualityLabel.substringBefore(' ').replace(Regex("[^A-Za-z0-9]"), "").take(10)
            val ext = when {
                isHls -> "ts"
                isImage && mime.contains("png", true) -> "png"
                isImage && mime.contains("webp", true) -> "webp"
                isImage && mime.contains("gif", true) -> "gif"
                isImage && mime.contains("svg", true) -> "svg"
                isImage -> "jpg"
                isFile -> when {
                    mime.contains("pdf", true) -> "pdf"
                    mime.contains("zip", true) -> "zip"
                    mime.contains("android.package", true) -> "apk"
                    mime.contains("epub", true) -> "epub"
                    mime.contains("json", true) -> "json"
                    mime.contains("csv", true) -> "csv"
                    mime.contains("plain", true) -> "txt"
                    mime.contains("html", true) -> "html"
                    mime.contains("xml", true) -> "xml"
                    mime.contains("torrent", true) -> "torrent"
                    mime.contains("openvpn", true) -> "ovpn"
                    else -> "bin"
                }
                mime.contains("webm", ignoreCase = true) -> "webm"
                isAudio && mime.contains("mp4", ignoreCase = true) -> "m4a"
                isAudio -> "mp3"
                else -> "mp4"
            }
            val tagPart = if (isStreamable && qShort.isNotBlank() && (qShort.contains('p') || qShort.contains('k'))) " [$qShort]" else ""
            val fallbackPrefix = when {
                isImage -> "image"
                isFile -> "file"
                isAudio -> "audio"
                else -> "media"
            }
            return if (safeTitle.isNotEmpty()) "$safeTitle$tagPart.$ext" else "${fallbackPrefix}_${detectedAt % 100000}$tagPart.$ext"
        }
}

class BrowserStore(context: Context) {
    private val prefs = context.getSharedPreferences("day_browser_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): BrowserSettings = BrowserSettings(
        darkMode = prefs.getBoolean("dark_mode", true),
        searchEngine = runCatching {
            SearchEngine.valueOf(prefs.getString("search_engine", SearchEngine.DUCKDUCKGO.name)!!)
        }.getOrDefault(SearchEngine.DUCKDUCKGO),
        dohProvider = runCatching {
            DohProvider.valueOf(prefs.getString("doh", DohProvider.CLOUDFLARE.name)!!)
        }.getOrDefault(DohProvider.CLOUDFLARE),
        proxyEnabled = prefs.getBoolean("proxy_enabled", false),
        proxyType = runCatching {
            ProxyType.valueOf(prefs.getString("proxy_type", ProxyType.SOCKS5.name)!!)
        }.getOrDefault(ProxyType.SOCKS5),
        proxyHost = prefs.getString("proxy_host", "127.0.0.1").orEmpty().ifBlank { "127.0.0.1" },
        proxyPort = prefs.getInt("proxy_port", 9050).coerceIn(1, 65535),
        adBlockEnabled = prefs.getBoolean("ad_block", true),
        cookieBlockerEnabled = prefs.getBoolean("cookie_block", true),
        mediaGrabberEnabled = prefs.getBoolean("media_grab", true),
        downloadThreads = prefs.getInt("dl_threads", 8).coerceIn(1, 16),
        wifiOnlyDownloads = prefs.getBoolean("wifi_only", false),
        autoRemuxHls = prefs.getBoolean("auto_remux_hls", true),
        totalBlocked = prefs.getLong("total_blocked", 0L)
    )

    fun saveSettings(s: BrowserSettings) {
        prefs.edit()
            .putBoolean("dark_mode", s.darkMode)
            .putString("search_engine", s.searchEngine.name)
            .putString("doh", s.dohProvider.name)
            .putBoolean("proxy_enabled", s.proxyEnabled)
            .putString("proxy_type", s.proxyType.name)
            .putString("proxy_host", s.proxyHost)
            .putInt("proxy_port", s.proxyPort)
            .putBoolean("ad_block", s.adBlockEnabled)
            .putBoolean("cookie_block", s.cookieBlockerEnabled)
            .putBoolean("media_grab", s.mediaGrabberEnabled)
            .putInt("dl_threads", s.downloadThreads)
            .putBoolean("wifi_only", s.wifiOnlyDownloads)
            .putBoolean("auto_remux_hls", s.autoRemuxHls)
            .putLong("total_blocked", s.totalBlocked)
            .apply()
    }

    fun loadBookmarks(): List<BookmarkEntry> {
        val raw = prefs.getString("bookmarks_json", null) ?: return defaultBookmarks()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BookmarkEntry(o.optString("title"), o.optString("url"), o.optLong("createdAt"))
            }
        }.getOrDefault(defaultBookmarks())
    }

    fun saveBookmarks(list: List<BookmarkEntry>) {
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().put("title", b.title).put("url", b.url).put("createdAt", b.createdAt))
        }
        prefs.edit().putString("bookmarks_json", arr.toString()).apply()
    }

    fun loadHistory(): List<HistoryEntry> {
        val raw = prefs.getString("history_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryEntry(o.optString("title"), o.optString("url"), o.optLong("visitedAt"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveHistory(list: List<HistoryEntry>) {
        val arr = JSONArray()
        list.take(200).forEach { h ->
            arr.put(JSONObject().put("title", h.title).put("url", h.url).put("visitedAt", h.visitedAt))
        }
        prefs.edit().putString("history_json", arr.toString()).apply()
    }

    private fun defaultBookmarks() = listOf(
        BookmarkEntry("Firefox Add-ons", "https://addons.mozilla.org/en-US/android/"),
        BookmarkEntry("uBlock Origin", "https://addons.mozilla.org/en-US/android/addon/ublock-origin/"),
        BookmarkEntry("Dark Reader", "https://addons.mozilla.org/en-US/android/addon/darkreader/"),
        BookmarkEntry("Wikipedia", "https://www.wikipedia.org"),
        BookmarkEntry("GitHub", "https://github.com/RaceAnime/day-vbrowser")
    )
}

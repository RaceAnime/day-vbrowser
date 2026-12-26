package com.dayvbrowser.app.engine

import com.dayvbrowser.app.data.GrabbedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class HlsProbeInfo(
    val durationSec: Long = -1L,
    val variants: List<GrabbedMedia> = emptyList()
)

/**
 * Lightweight HLS (.m3u8) inspector:
 * - Expands master playlists into individual selectable quality rows (1080p, 720p, 480p, 360p…)
 * - Sums #EXTINF durations so users immediately see real runtime (e.g. "4h 02m", "12:34")
 */
object HlsProbe {
    private const val UA = "Mozilla/5.0 (Android 15; Mobile; rv:136.0) Gecko/136.0 Firefox/136.0"

    suspend fun inspect(master: GrabbedMedia): HlsProbeInfo? = withContext(Dispatchers.IO) {
        if (!master.isHls) return@withContext null
        val text = fetchText(master.url, master) ?: return@withContext null
        if (!text.trimStart().startsWith("#EXTM3U")) return@withContext null

        val base = URL(master.url)
        if (text.contains("#EXT-X-STREAM-INF")) {
            val variants = mutableListOf<GrabbedMedia>()
            val lines = text.lines()
            for (i in lines.indices) {
                val l = lines[i].trim()
                if (!l.startsWith("#EXT-X-STREAM-INF")) continue
                val res = Regex("""RESOLUTION=(\d+)x(\d+)""").find(l)?.groupValues?.get(2)?.toIntOrNull()
                val bw = Regex("""BANDWIDTH=(\d+)""").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val next = lines.getOrNull(i + 1)?.trim().orEmpty()
                if (next.isEmpty() || next.startsWith("#")) continue
                val varUrl = runCatching { URL(base, next).toString() }.getOrNull() ?: continue
                val qLabel = when {
                    res != null -> "${res}p HLS"
                    bw >= 4_000_000 -> "1080p HLS"
                    bw >= 2_000_000 -> "720p HLS"
                    bw >= 900_000 -> "480p HLS"
                    else -> "360p HLS"
                }
                val estMb = if (bw > 0) bw else 0L
                variants.add(
                    master.copy(
                        url = varUrl,
                        qualityLabel = qLabel,
                        bandwidthBps = estMb
                    )
                )
            }
            // Also probe the first variant quickly to learn total duration!
            var dur = -1L
            variants.firstOrNull()?.let { firstVar ->
                fetchText(firstVar.url, firstVar)?.let { vTxt ->
                    dur = parseDuration(vTxt)
                }
            }
            val withDur = variants.map { it.copy(durationSec = dur) }
            HlsProbeInfo(durationSec = dur, variants = withDur.distinctBy { it.url })
        } else {
            HlsProbeInfo(durationSec = parseDuration(text), variants = emptyList())
        }
    }

    private fun parseDuration(playlistText: String): Long {
        var total = 0.0
        for (line in playlistText.lines()) {
            if (line.startsWith("#EXTINF:")) {
                val sec = line.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull()
                if (sec != null && sec > 0) total += sec
            }
        }
        return if (total >= 1.0) total.toLong() else -1L
    }

    private fun fetchText(url: String, media: GrabbedMedia): String? = runCatching {
        var cur = url
        var hops = 0
        while (hops < 6) {
            val raw = URL(cur)
            val conn = (raw.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
                val ref = media.referer.ifBlank { media.pageUrl }
                if (ref.isNotBlank()) setRequestProperty("Referer", ref)
                if (media.origin.isNotBlank()) setRequestProperty("Origin", media.origin)
                if (media.cookie.isNotBlank()) setRequestProperty("Cookie", media.cookie)
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return@runCatching null
                cur = URL(raw, loc).toString()
                hops++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val txt = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            return@runCatching txt
        }
        null
    }.getOrNull()

    fun formatDuration(sec: Long): String {
        if (sec <= 0L) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return when {
            h > 0 -> "${h}h %02dm".format(m)
            else -> "%d:%02d".format(m, s)
        }
    }
}

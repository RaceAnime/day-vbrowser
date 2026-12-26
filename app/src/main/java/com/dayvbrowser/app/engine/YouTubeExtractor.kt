package com.dayvbrowser.app.engine

import com.dayvbrowser.app.data.GrabbedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.net.HttpURLConnection
import java.net.URL

data class StreamExtractionResult(
    val streams: List<GrabbedMedia> = emptyList(),
    val error: String = ""
)

/**
 * High-speed pure-Java YouTube (+ SoundCloud/Bandcamp/PeerTube) HD stream extractor
 * powered by NewPipeExtractor v0.26.5.
 *
 * Extracts ALL qualities (2160p, 1440p, 1080p60, 1080p, 720p60, 720p, 480p, 360p, 240p, 144p,
 * and Audio M4A), pairing adaptive HD video-only MP4 with the best AAC M4A audio track so
 * DownloadEngine losslessly merges them into a single playable MP4 via Android MediaMuxer!
 */
object YouTubeExtractor {

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; rv:136.0) Gecko/20100101 Firefox/136.0"

    @Volatile
    private var initialized = false

    private object SimpleHttpDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val conn = (URL(request.url()).openConnection() as HttpURLConnection).apply {
                requestMethod = request.httpMethod()
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", UA)
                request.headers().forEach { (key, values) ->
                    values.forEach { v -> addRequestProperty(key, v) }
                }
            }
            val data = request.dataToSend()
            if (data != null && data.isNotEmpty()) {
                conn.doOutput = true
                conn.outputStream.use { it.write(data) }
            }
            val code = conn.responseCode
            if (code == 429) {
                conn.disconnect()
                throw ReCaptchaException("Rate limited (HTTP 429)", request.url())
            }
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val headers = mutableMapOf<String, List<String>>()
            conn.headerFields.forEach { (k, v) -> if (k != null && v != null) headers[k] = v }
            val finalUrl = conn.url?.toString() ?: request.url()
            val msg = conn.responseMessage.orEmpty()
            conn.disconnect()
            return Response(code, msg, headers, body, finalUrl)
        }
    }

    @Synchronized
    private fun ensureInit() {
        if (!initialized) {
            NewPipe.init(SimpleHttpDownloader)
            initialized = true
        }
    }

    fun isSupportedUrl(url: String): Boolean {
        if (url.isBlank() || !url.startsWith("http")) return false
        val low = url.lowercase()
        return (low.contains("youtube.com/watch") ||
            low.contains("youtu.be/") ||
            low.contains("youtube.com/shorts/") ||
            low.contains("music.youtube.com/watch") ||
            low.contains("soundcloud.com/") ||
            low.contains("bandcamp.com/track/"))
    }

    suspend fun extract(pageUrl: String): StreamExtractionResult = withContext(Dispatchers.IO) {
        if (!isSupportedUrl(pageUrl)) return@withContext StreamExtractionResult()
        try {
            ensureInit()
            val info = StreamInfo.getInfo(pageUrl)
            val title = info.name.orEmpty().trim()
            val duration = info.duration.coerceAtLeast(-1L)
            val thumb = info.thumbnails
                .sortedByDescending { it.width }
                .firstOrNull { it.width in 200..1280 }?.url
                ?: info.thumbnails.firstOrNull()?.url.orEmpty()

            val results = mutableListOf<GrabbedMedia>()

            // Pick best AAC M4A audio stream for lossless MP4 muxing (widest player compatibility!)
            val bestM4a = info.audioStreams
                .filter { (it.format?.suffix.orEmpty().equals("m4a", true) || it.format?.mimeType.orEmpty().contains("mp4", true)) && !it.content.isNullOrBlank() }
                .maxByOrNull { it.averageBitrate }
                ?: info.audioStreams.filter { !it.content.isNullOrBlank() }.maxByOrNull { it.averageBitrate }

            val audioEstBytes = if (bestM4a != null && bestM4a.averageBitrate > 0 && duration > 0) {
                (bestM4a.averageBitrate.toLong() * 1000L / 8L) * duration
            } else -1L

            // 1. Adaptive HD Video-Only MP4/H.264 streams (2160p, 1440p, 1080p60, 1080p, 720p60, 720p, 480p, 360p, 240p, 144p)
            //    Paired with bestM4a so DownloadEngine merges them into a single playable MP4 with full audio!
            val seenRes = mutableSetOf<String>()
            val mp4VideoOnly = info.videoOnlyStreams
                .filter { !it.content.isNullOrBlank() && it.format?.suffix.orEmpty().equals("mp4", true) }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> { it.height }
                        .thenByDescending { it.fps }
                        .thenByDescending { it.bitrate }
                )

            for (vs in mp4VideoOnly) {
                val resKey = "${vs.resolution.ifBlank { "${vs.height}p" }}_${if (vs.fps >= 50) "60" else "30"}"
                if (!seenRes.add(resKey)) continue
                val vidEst = if (vs.bitrate > 0 && duration > 0) (vs.bitrate.toLong() / 8L) * duration else -1L
                val totalEst = when {
                    vidEst > 0 && audioEstBytes > 0 -> vidEst + audioEstBytes
                    vidEst > 0 -> vidEst
                    else -> -1L
                }
                val label = if (bestM4a != null) "${vs.resolution} MP4 + Audio" else "${vs.resolution} Video"
                results.add(
                    GrabbedMedia(
                        url = vs.content,
                        mime = "video/mp4",
                        sizeBytes = totalEst,
                        pageUrl = pageUrl,
                        title = title,
                        qualityLabel = label,
                        thumbnailUrl = thumb,
                        durationSec = duration,
                        bandwidthBps = vs.bitrate.toLong(),
                        audioUrl = bestM4a?.content.orEmpty(),
                        audioMime = bestM4a?.format?.mimeType ?: "audio/mp4"
                    )
                )
            }

            // 2. Direct Muxed Video+Audio streams (e.g. 360p MP4 — instant single-file download!)
            for (vs in info.videoStreams) {
                if (vs.content.isNullOrBlank()) continue
                val est = if (vs.bitrate > 0 && duration > 0) (vs.bitrate.toLong() / 8L) * duration else -1L
                val suffix = vs.format?.suffix?.uppercase() ?: "MP4"
                results.add(
                    GrabbedMedia(
                        url = vs.content,
                        mime = vs.format?.mimeType ?: "video/mp4",
                        sizeBytes = est,
                        pageUrl = pageUrl,
                        title = title,
                        qualityLabel = "${vs.resolution} $suffix (Direct)",
                        thumbnailUrl = thumb,
                        durationSec = duration,
                        bandwidthBps = vs.bitrate.toLong()
                    )
                )
            }

            // 3. Best Audio-Only M4A stream
            if (bestM4a != null) {
                val suffix = bestM4a.format?.suffix?.uppercase() ?: "M4A"
                results.add(
                    GrabbedMedia(
                        url = bestM4a.content,
                        mime = bestM4a.format?.mimeType ?: "audio/mp4",
                        sizeBytes = audioEstBytes,
                        pageUrl = pageUrl,
                        title = title,
                        qualityLabel = "${bestM4a.averageBitrate}k Audio $suffix",
                        thumbnailUrl = thumb,
                        durationSec = duration,
                        bandwidthBps = bestM4a.averageBitrate.toLong() * 1000L
                    )
                )
            }

            StreamExtractionResult(
                streams = results,
                error = if (results.isEmpty()) "No downloadable non-DRM streams found" else ""
            )
        } catch (e: Exception) {
            StreamExtractionResult(error = e.localizedMessage ?: "YouTube extraction failed")
        }
    }
}

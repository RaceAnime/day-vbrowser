package com.dayvbrowser.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import com.dayvbrowser.app.data.BrowserSettings
import com.dayvbrowser.app.data.ProxyType
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class DownloadStatus {
    QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED
}

data class DownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val fileName: String,
    val referer: String = "",
    val origin: String = "",
    val cookie: String = "",
    val mimeType: String = "application/octet-stream",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val threads: Int = 8,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val savedUri: Uri? = null,
    val error: String = "",
    val isHls: Boolean = false,
    val hlsBytes: Long = 0L,
    val thumbnailUrl: String = "",
    val audioUrl: String = "",
    val audioMime: String = "",
    val statusNote: String = "",
    val autoExtractMp3: Boolean = false,
    val allowHtml: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * 100% original multi-threaded HTTP Range & HLS (.m3u8) download engine for Day VBrowser.
 * Supports up to 16 parallel chunks, pause/resume via .part files, retry backoff,
 * real-time speed/ETA, proxy routing, and MediaStore Downloads/DayVBrowser saving.
 */
object DownloadEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()
    private val pauseFlags = mutableMapOf<String, AtomicBoolean>()
    private val recentBlobUrls = mutableMapOf<String, Long>()
    private var appPrefsContext: Context? = null

    fun claimBlobUrl(sourceUrl: String): Boolean {
        if (sourceUrl.isBlank()) return true
        val now = System.currentTimeMillis()
        synchronized(recentBlobUrls) {
            recentBlobUrls.entries.removeAll { now - it.value > 8_000L }
            if (recentBlobUrls.containsKey(sourceUrl)) return false
            recentBlobUrls[sourceUrl] = now
            return true
        }
    }
    private var initialized = false

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks

    private const val PREFS_NAME = "day_browser_downloads"
    private const val PREFS_KEY = "tasks_json"
    private const val MAX_PERSISTED = 80
    private const val UA = "Mozilla/5.0 (Android 15; Mobile; rv:136.0) Gecko/136.0 Firefox/136.0"

    fun init(context: Context) {
        appPrefsContext = context.applicationContext
        if (initialized) return
        initialized = true
        val prefs = appPrefsContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        val raw = prefs.getString(PREFS_KEY, null) ?: return
        val loaded = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val rawStatus = runCatching { DownloadStatus.valueOf(o.optString("status")) }
                    .getOrDefault(DownloadStatus.PAUSED)
                val restoredStatus = if (rawStatus == DownloadStatus.DOWNLOADING || rawStatus == DownloadStatus.QUEUED) {
                    DownloadStatus.PAUSED
                } else rawStatus
                val uriStr = o.optString("savedUri")
                DownloadTask(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    url = o.optString("url"),
                    fileName = o.optString("fileName", "download.bin"),
                    referer = o.optString("referer"),
                    origin = o.optString("origin"),
                    cookie = o.optString("cookie"),
                    mimeType = o.optString("mimeType", "application/octet-stream"),
                    totalBytes = o.optLong("totalBytes", -1L),
                    downloadedBytes = o.optLong("downloadedBytes", 0L),
                    threads = o.optInt("threads", 8).coerceIn(1, 16),
                    status = restoredStatus,
                    savedUri = uriStr.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() },
                    error = if (restoredStatus == DownloadStatus.PAUSED && rawStatus == DownloadStatus.DOWNLOADING) {
                        "Interrupted — tap resume"
                    } else o.optString("error"),
                    isHls = o.optBoolean("isHls", false),
                    hlsBytes = o.optLong("hlsBytes", 0L),
                    thumbnailUrl = o.optString("thumbnailUrl"),
                    audioUrl = o.optString("audioUrl"),
                    audioMime = o.optString("audioMime"),
                    autoExtractMp3 = o.optBoolean("autoExtractMp3", false),
                    allowHtml = o.optBoolean("allowHtml", false),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
        if (loaded.isNotEmpty() && _tasks.value.isEmpty()) {
            _tasks.value = loaded
        }
    }

    private fun persistHistory() {
        val ctx = appPrefsContext ?: return
        val snapshot = _tasks.value.take(MAX_PERSISTED)
        val arr = JSONArray()
        snapshot.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("url", t.url.take(4096))
                    .put("fileName", t.fileName)
                    .put("referer", t.referer.take(1024))
                    .put("origin", t.origin.take(512))
                    .put("cookie", t.cookie.take(2048))
                    .put("mimeType", t.mimeType)
                    .put("totalBytes", t.totalBytes)
                    .put("downloadedBytes", t.downloadedBytes)
                    .put("threads", t.threads)
                    .put("status", t.status.name)
                    .put("savedUri", t.savedUri?.toString().orEmpty())
                    .put("error", t.error.take(256))
                    .put("isHls", t.isHls)
                    .put("hlsBytes", t.hlsBytes)
                    .put("thumbnailUrl", t.thumbnailUrl.take(1024))
                    .put("audioUrl", t.audioUrl.take(2048))
                    .put("audioMime", t.audioMime)
                    .put("autoExtractMp3", t.autoExtractMp3)
                    .put("allowHtml", t.allowHtml)
                    .put("createdAt", t.createdAt)
            )
        }
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREFS_KEY, arr.toString())
            .apply()
    }

    fun enqueue(
        context: Context,
        url: String,
        suggestedName: String,
        referer: String = "",
        mimeType: String = "application/octet-stream",
        settings: BrowserSettings,
        origin: String = "",
        cookie: String = "",
        thumbnailUrl: String = "",
        audioUrl: String = "",
        audioMime: String = "",
        autoExtractMp3: Boolean = false,
        allowHtml: Boolean = false
    ): String {
        appPrefsContext = context.applicationContext
        if (url.startsWith("data:", ignoreCase = true)) {
            return saveDataUriDownload(context, url, suggestedName, settings)
        }
        val cleanName = ensureReasonableExtension(
            sanitizeName(suggestedName.ifBlank { guessFileName(url, null) }),
            mimeType
        )
        val isHls = url.contains(".m3u8", ignoreCase = true) || mimeType.contains("mpegurl", ignoreCase = true)
        val task = DownloadTask(
            url = url,
            fileName = cleanName,
            referer = referer,
            origin = origin,
            cookie = cookie,
            mimeType = mimeType.ifBlank { "application/octet-stream" },
            threads = settings.downloadThreads.coerceIn(1, 16),
            isHls = isHls,
            thumbnailUrl = thumbnailUrl,
            audioUrl = audioUrl,
            audioMime = audioMime,
            autoExtractMp3 = autoExtractMp3,
            allowHtml = allowHtml
        )
        _tasks.update { listOf(task) + it }
        persistHistory()
        startTask(context.applicationContext, task.id, settings)
        return task.id
    }

    /** Saves a `data:` URI (base64 or URL-encoded) directly to Downloads/DayVBrowser. */
    fun saveDataUriDownload(
        context: Context,
        dataUri: String,
        suggestedName: String,
        settings: BrowserSettings
    ): String {
        appPrefsContext = context.applicationContext
        val commaIdx = dataUri.indexOf(',')
        val meta = if (commaIdx > 5) dataUri.substring(5, commaIdx) else ""
        val isBase64 = meta.contains(";base64", ignoreCase = true)
        val mime = meta.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        val payload = if (commaIdx >= 0) dataUri.substring(commaIdx + 1) else ""
        val fallbackName = "data_${System.currentTimeMillis() % 100000}${extensionForMime(mime)}"
        val cleanName = ensureReasonableExtension(sanitizeName(suggestedName.ifBlank { fallbackName }), mime)
        val task = DownloadTask(
            url = "data:$mime",
            fileName = cleanName,
            mimeType = mime,
            threads = 1,
            status = DownloadStatus.DOWNLOADING
        )
        _tasks.update { listOf(task) + it }
        persistHistory()

        jobs[task.id] = scope.launch {
            runCatching {
                val bytes = if (isBase64) {
                    Base64.decode(payload.replace("\\s".toRegex(), ""), Base64.DEFAULT)
                } else {
                    URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
                }
                val saved = saveToDownloads(context.applicationContext, cleanName, mime) { out ->
                    out.write(bytes)
                }
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = bytes.size.toLong(),
                        totalBytes = bytes.size.toLong(),
                        speedBytesPerSec = 0L,
                        savedUri = saved
                    )
                }
            }.onFailure { err ->
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        error = err.localizedMessage ?: "Invalid data URI"
                    )
                }
            }
        }
        return task.id
    }

    /** Saves a `blob:` file intercepted inside GeckoView via WebExtension FileReader dataUrl. */
    fun saveBase64Download(
        context: Context,
        fileName: String,
        mime: String,
        dataUrlOrBase64: String,
        sourceUrl: String = "",
        onSaved: ((String) -> Unit)? = null
    ): String {
        if (sourceUrl.isNotBlank() && !claimBlobUrl(sourceUrl)) {
            return ""
        }
        appPrefsContext = context.applicationContext
        val rawMime: String
        val b64: String
        if (dataUrlOrBase64.startsWith("data:", ignoreCase = true) && dataUrlOrBase64.contains(',')) {
            val comma = dataUrlOrBase64.indexOf(',')
            rawMime = mime.ifBlank {
                dataUrlOrBase64.substring(5, comma).substringBefore(';').trim().ifBlank { "application/octet-stream" }
            }
            b64 = dataUrlOrBase64.substring(comma + 1)
        } else {
            rawMime = mime.ifBlank { "application/octet-stream" }
            b64 = dataUrlOrBase64
        }
        val fallbackName = "blob_${System.currentTimeMillis() % 100000}${extensionForMime(rawMime)}"
        val cleanName = ensureReasonableExtension(sanitizeName(fileName.ifBlank { fallbackName }), rawMime)
        val task = DownloadTask(
            url = "blob://$cleanName",
            fileName = cleanName,
            mimeType = rawMime,
            threads = 1,
            status = DownloadStatus.DOWNLOADING
        )
        _tasks.update { listOf(task) + it }
        persistHistory()

        jobs[task.id] = scope.launch {
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val saved = saveToDownloads(context.applicationContext, cleanName, rawMime) { out ->
                    out.write(bytes)
                }
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = bytes.size.toLong(),
                        totalBytes = bytes.size.toLong(),
                        speedBytesPerSec = 0L,
                        savedUri = saved
                    )
                }
                onSaved?.invoke(cleanName)
            }.onFailure { err ->
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        error = err.localizedMessage ?: "Blob decode failed"
                    )
                }
            }
        }
        return task.id
    }

    /** Streams an already-authenticated GeckoView WebResponse.body straight into Downloads/DayVBrowser. */
    fun enqueueFromStream(
        context: Context,
        url: String,
        suggestedName: String,
        mimeType: String,
        bodyStream: InputStream,
        totalBytes: Long,
        referer: String = "",
        settings: BrowserSettings
    ): String {
        appPrefsContext = context.applicationContext
        val cleanMime = mimeType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        val cleanName = ensureReasonableExtension(
            sanitizeName(suggestedName.ifBlank { guessFileName(url, null) }),
            cleanMime
        )
        val task = DownloadTask(
            url = url,
            fileName = cleanName,
            referer = referer,
            mimeType = cleanMime,
            totalBytes = totalBytes,
            threads = 1,
            status = DownloadStatus.DOWNLOADING,
            statusNote = "Authenticated stream…"
        )
        _tasks.update { listOf(task) + it }
        persistHistory()
        val flag = AtomicBoolean(false)
        pauseFlags[task.id] = flag

        jobs[task.id] = scope.launch {
            val workDir = File(context.applicationContext.cacheDir, "day_dl/${task.id}").apply { mkdirs() }
            val tempFile = File(workDir, "stream.bin")
            try {
                var done = 0L
                var lastTime = System.currentTimeMillis()
                var lastBytes = 0L
                BufferedInputStream(bodyStream, 64 * 1024).use { ins ->
                    FileOutputStream(tempFile).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        while (!flag.get()) {
                            val n = ins.read(buf)
                            if (n == -1) break
                            fos.write(buf, 0, n)
                            done += n.toLong()
                            val now = System.currentTimeMillis()
                            if (now - lastTime >= 350L) {
                                val spd = ((done - lastBytes) * 1000L) / (now - lastTime).coerceAtLeast(1L)
                                lastTime = now; lastBytes = done
                                updateTask(task.id) {
                                    it.copy(downloadedBytes = done, speedBytesPerSec = spd.coerceAtLeast(0L))
                                }
                            }
                        }
                    }
                }
                if (flag.get()) {
                    workDir.deleteRecursively()
                    updateTask(task.id, persist = true) { it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L, statusNote = "") }
                    return@launch
                }
                val finalSize = tempFile.length()
                val saved = saveToDownloads(context.applicationContext, cleanName, cleanMime) { out ->
                    FileInputStream(tempFile).use { ins -> ins.copyTo(out, 64 * 1024) }
                }
                workDir.deleteRecursively()
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = finalSize,
                        totalBytes = finalSize,
                        speedBytesPerSec = 0L,
                        statusNote = "",
                        savedUri = saved
                    )
                }
            } catch (e: Exception) {
                workDir.deleteRecursively()
                // If GeckoView stream failed on an http(s) URL, fall back automatically to HTTP downloader
                if (!flag.get() && url.startsWith("http")) {
                    updateTask(task.id, persist = true) { it.copy(statusNote = "Retrying direct…", error = "") }
                    startTask(context.applicationContext, task.id, settings)
                } else {
                    updateTask(task.id, persist = true) {
                        it.copy(
                            status = if (flag.get()) DownloadStatus.PAUSED else DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            statusNote = "",
                            error = if (flag.get()) "" else (e.localizedMessage ?: "Stream read failed")
                        )
                    }
                }
            } finally {
                runCatching { bodyStream.close() }
            }
        }
        return task.id
    }

    fun pause(id: String) {
        pauseFlags[id]?.set(true)
        jobs[id]?.cancel()
        updateTask(id, persist = true) { it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L, statusNote = "") }
    }

    fun resume(context: Context, id: String, settings: BrowserSettings) {
        appPrefsContext = context.applicationContext
        val existing = _tasks.value.firstOrNull { it.id == id } ?: return
        if (!existing.url.startsWith("http")) return
        startTask(context.applicationContext, id, settings)
    }

    fun retryAllFailed(context: Context, settings: BrowserSettings) {
        appPrefsContext = context.applicationContext
        val failed = _tasks.value.filter { it.status == DownloadStatus.FAILED && it.url.startsWith("http") }
        failed.forEach { startTask(context.applicationContext, it.id, settings) }
    }

    fun clearCompleted() {
        _tasks.update { list -> list.filterNot { it.status == DownloadStatus.COMPLETED } }
        persistHistory()
    }

    fun remove(context: Context, id: String) {
        appPrefsContext = context.applicationContext
        pauseFlags[id]?.set(true)
        jobs[id]?.cancel()
        jobs.remove(id)
        pauseFlags.remove(id)
        File(context.cacheDir, "day_dl/$id").deleteRecursively()
        _tasks.update { list -> list.filterNot { it.id == id } }
        persistHistory()
    }

    private fun startTask(context: Context, id: String, settings: BrowserSettings) {
        val existing = _tasks.value.firstOrNull { it.id == id } ?: return
        if (settings.wifiOnlyDownloads && !isOnWifi(context)) {
            updateTask(id, persist = true) { it.copy(status = DownloadStatus.PAUSED, error = "Waiting for Wi-Fi (Wi-Fi-only mode)") }
            return
        }
        val flag = AtomicBoolean(false)
        pauseFlags[id] = flag
        updateTask(id, persist = true) { it.copy(status = DownloadStatus.DOWNLOADING, error = "") }

        jobs[id] = scope.launch {
            try {
                when {
                    existing.isHls -> downloadHls(context, existing, settings, flag)
                    existing.audioUrl.isNotBlank() -> downloadAndMuxAdaptive(context, existing, settings, flag)
                    else -> downloadHttp(context, existing, settings, flag)
                }
            } catch (e: Exception) {
                if (flag.get()) {
                    updateTask(id, persist = true) { it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L, statusNote = "") }
                } else {
                    updateTask(id, persist = true) {
                        it.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            statusNote = "",
                            error = e.localizedMessage ?: "Download error"
                        )
                    }
                }
            }
        }
    }

    private suspend fun downloadAndMuxAdaptive(
        context: Context,
        task: DownloadTask,
        settings: BrowserSettings,
        paused: AtomicBoolean
    ) = coroutineScope {
        val proxy = buildProxy(settings)
        val workDir = File(context.cacheDir, "day_dl/${task.id}").apply { mkdirs() }
        val videoFile = File(workDir, "video.mp4")
        val audioFile = File(workDir, "audio.m4a")
        val muxedFile = File(workDir, "muxed.mp4")

        val vProbe = probeRemote(task, proxy)
        val aTask = task.copy(url = task.audioUrl, mimeType = task.audioMime.ifBlank { "audio/mp4" })
        val aProbe = probeRemote(aTask, proxy)
        val combinedTotal = (if (vProbe.contentLength > 0) vProbe.contentLength else 0L) +
            (if (aProbe.contentLength > 0) aProbe.contentLength else 0L)

        updateTask(task.id) {
            it.copy(
                totalBytes = if (combinedTotal > 0) combinedTotal else -1L,
                statusNote = "Downloading HD video…"
            )
        }

        val downloaded = AtomicLong(0L)
        var lastTime = System.currentTimeMillis()
        var lastBytes = 0L

        fun tick(delta: Long) {
            val nowB = downloaded.addAndGet(delta)
            val now = System.currentTimeMillis()
            if (now - lastTime >= 350L) {
                val spd = ((nowB - lastBytes) * 1000L) / (now - lastTime).coerceAtLeast(1L)
                lastTime = now; lastBytes = nowB
                updateTask(task.id) { it.copy(downloadedBytes = nowB, speedBytesPerSec = spd.coerceAtLeast(0L)) }
            }
        }

        // 1. Download HD video stream (multi-threaded Range up to 16x!)
        val vThreads = if (vProbe.supportsRange && vProbe.contentLength > 512 * 1024L) task.threads.coerceIn(2, 16) else 1
        if (vThreads > 1) {
            val chunkSize = (vProbe.contentLength + vThreads - 1L) / vThreads
            val parts = (0 until vThreads).map { File(workDir, "vp_$it.bin") }
            parts.mapIndexed { idx, pf ->
                async(Dispatchers.IO) {
                    val s = idx * chunkSize
                    val e = minOf(s + chunkSize - 1L, vProbe.contentLength - 1L)
                    if (s > e) return@async
                    val done = if (pf.exists()) pf.length() else 0L
                    if (done > 0) tick(done.coerceAtMost(e - s + 1L))
                    if (done >= e - s + 1L) return@async
                    downloadRangeWithRetry(task, proxy, pf, s + done, e, done > 0, paused, ::tick)
                }
            }.awaitAll()
            if (paused.get()) return@coroutineScope
            FileOutputStream(videoFile).use { out ->
                val buf = ByteArray(64 * 1024)
                parts.forEach { pf ->
                    if (pf.exists()) FileInputStream(pf).use { ins ->
                        var n: Int; while (ins.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                    }
                    pf.delete()
                }
            }
        } else {
            val conn = openConnWithRedirects(task.url, task, proxy)
            if (conn.responseCode !in 200..299) { conn.disconnect(); error("Video HTTP ${conn.responseCode}") }
            FileOutputStream(videoFile).use { fos ->
                BufferedInputStream(conn.inputStream, 64 * 1024).use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (!paused.get()) {
                        val n = ins.read(buf); if (n == -1) break
                        fos.write(buf, 0, n); tick(n.toLong())
                    }
                }
            }
            conn.disconnect()
            if (paused.get()) return@coroutineScope
        }

        // 2. Download AAC audio stream
        updateTask(task.id) { it.copy(statusNote = "Downloading audio track…") }
        val aConn = openConnWithRedirects(aTask.url, aTask, proxy)
        if (aConn.responseCode !in 200..299) { aConn.disconnect(); error("Audio HTTP ${aConn.responseCode}") }
        FileOutputStream(audioFile).use { fos ->
            BufferedInputStream(aConn.inputStream, 64 * 1024).use { ins ->
                val buf = ByteArray(64 * 1024)
                while (!paused.get()) {
                    val n = ins.read(buf); if (n == -1) break
                    fos.write(buf, 0, n); tick(n.toLong())
                }
            }
        }
        aConn.disconnect()
        if (paused.get()) return@coroutineScope

        // 3. Losslessly merge video + audio using Android hardware MediaMuxer!
        updateTask(task.id) { it.copy(statusNote = "Muxing HD video + audio…", speedBytesPerSec = 0L) }
        val isWebm = task.mimeType.contains("webm", true)
        Mp4AudioVideoMuxer.mux(videoFile, audioFile, muxedFile, isWebm = isWebm)

        var readyFile = muxedFile
        var finalName = sanitizeName(task.fileName.substringBeforeLast('.') + if (isWebm) ".webm" else ".mp4")
        var finalMime = if (isWebm) "video/webm" else "video/mp4"
        if (task.autoExtractMp3) {
            updateTask(task.id) { it.copy(statusNote = "Converting to MP3 with FFmpeg…", speedBytesPerSec = 0L) }
            val mp3Out = File(workDir, "audio_out.mp3")
            if (FfmpegStudioEngine.extractAudioMp3(muxedFile, mp3Out)) {
                readyFile = mp3Out
                finalName = sanitizeName(task.fileName.substringBeforeLast('.') + ".mp3")
                finalMime = "audio/mpeg"
            }
        }
        val finalSize = readyFile.length()
        val saved = saveToDownloads(context, finalName, finalMime) { out ->
            FileInputStream(readyFile).use { ins -> ins.copyTo(out, 64 * 1024) }
        }
        workDir.deleteRecursively()
        updateTask(task.id, persist = true) {
            it.copy(
                fileName = finalName,
                mimeType = finalMime,
                status = DownloadStatus.COMPLETED,
                downloadedBytes = finalSize,
                totalBytes = finalSize,
                speedBytesPerSec = 0L,
                statusNote = "",
                savedUri = saved
            )
        }
    }

    private suspend fun downloadHttp(
        context: Context,
        task: DownloadTask,
        settings: BrowserSettings,
        paused: AtomicBoolean
    ) = coroutineScope {
        val proxy = buildProxy(settings)
        val probe = probeRemote(task, proxy)
        val total = probe.contentLength
        val finalName = sanitizeName(probe.fileName ?: task.fileName)
        val finalMime = probe.contentType ?: task.mimeType
        val workDir = File(context.cacheDir, "day_dl/${task.id}").apply { mkdirs() }

        updateTask(task.id) {
            it.copy(fileName = finalName, mimeType = finalMime, totalBytes = total)
        }

        val canMulti = probe.supportsRange && total > 512 * 1024L && task.threads > 1
        val threadCount = if (canMulti) task.threads.coerceIn(2, 16) else 1
        val downloaded = AtomicLong(0L)
        var lastTickTime = System.currentTimeMillis()
        var lastTickBytes = 0L

        fun reportProgress(delta: Long) {
            val nowBytes = downloaded.addAndGet(delta)
            val now = System.currentTimeMillis()
            val dt = now - lastTickTime
            if (dt >= 350L) {
                val speed = ((nowBytes - lastTickBytes) * 1000L) / dt.coerceAtLeast(1L)
                lastTickTime = now
                lastTickBytes = nowBytes
                updateTask(task.id) {
                    it.copy(downloadedBytes = nowBytes, speedBytesPerSec = speed.coerceAtLeast(0L))
                }
            }
        }

        if (canMulti) {
            val chunkSize = (total + threadCount - 1L) / threadCount
            val partFiles = (0 until threadCount).map { idx -> File(workDir, "part_$idx.bin") }
            val jobs = (0 until threadCount).map { idx ->
                async(Dispatchers.IO) {
                    val start = idx * chunkSize
                    val end = minOf(start + chunkSize - 1L, total - 1L)
                    if (start > end) return@async
                    val part = partFiles[idx]
                    val already = if (part.exists()) part.length() else 0L
                    val expected = (end - start) + 1L
                    if (already > 0L) reportProgress(already.coerceAtMost(expected))
                    if (already >= expected) return@async

                    downloadRangeWithRetry(
                        task = task,
                        proxy = proxy,
                        target = part,
                        rangeStart = start + already,
                        rangeEnd = end,
                        append = already > 0L,
                        paused = paused,
                        onBytes = ::reportProgress
                    )
                }
            }
            jobs.awaitAll()
            if (paused.get()) return@coroutineScope

            if (task.autoExtractMp3 && !finalName.endsWith(".mp3", true)) {
                val merged = File(workDir, "merged_multi.bin")
                FileOutputStream(merged).use { out ->
                    val buf = ByteArray(64 * 1024)
                    partFiles.forEach { pf ->
                        if (pf.exists()) FileInputStream(pf).use { ins ->
                            var n: Int; while (ins.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                        }
                    }
                }
                updateTask(task.id) { it.copy(statusNote = "Converting to MP3 with FFmpeg…", speedBytesPerSec = 0L) }
                val mp3Out = File(workDir, "out.mp3")
                val ok = FfmpegStudioEngine.extractAudioMp3(merged, mp3Out)
                val outFile = if (ok) mp3Out else merged
                val outName = if (ok) sanitizeName(finalName.substringBeforeLast('.') + ".mp3") else finalName
                val outMime = if (ok) "audio/mpeg" else finalMime
                val outSize = outFile.length()
                val saved = saveToDownloads(context, outName, outMime) { out ->
                    FileInputStream(outFile).use { ins -> ins.copyTo(out, 64 * 1024) }
                }
                workDir.deleteRecursively()
                updateTask(task.id, persist = true) {
                    it.copy(
                        fileName = outName,
                        mimeType = outMime,
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = outSize,
                        totalBytes = outSize,
                        speedBytesPerSec = 0L,
                        statusNote = "",
                        savedUri = saved
                    )
                }
            } else {
                val saved = saveToDownloads(context, finalName, finalMime) { out ->
                    val buf = ByteArray(64 * 1024)
                    partFiles.forEach { pf ->
                        if (pf.exists()) {
                            FileInputStream(pf).use { ins ->
                                var n: Int
                                while (ins.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                            }
                        }
                    }
                }
                workDir.deleteRecursively()
                updateTask(task.id, persist = true) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloadedBytes = total,
                        totalBytes = total,
                        speedBytesPerSec = 0L,
                        statusNote = "",
                        savedUri = saved
                    )
                }
            }
        } else {
            val single = File(workDir, "single.part")
            val already = if (single.exists() && probe.supportsRange) single.length() else 0L
            if (!probe.supportsRange && single.exists()) single.delete()
            if (already > 0L) reportProgress(already)

            val conn = openConnWithRedirects(task.url, task, proxy, extraHeaders = if (already > 0L) mapOf("Range" to "bytes=$already-") else emptyMap())
            val code = conn.responseCode
            if (code !in 200..299 && code != 206) {
                conn.disconnect()
                error("Server returned HTTP $code")
            }
            val ct = conn.contentType.orEmpty().lowercase(Locale.US)
            if (ct.contains("text/html") && !task.allowHtml && !isHtmlExpected(finalName, task.url, finalMime)) {
                conn.disconnect()
                error("Server returned an HTML page instead of file (expired link or login required)")
            }
            val append = code == 206 && already > 0L
            FileOutputStream(single, append).use { fos ->
                BufferedInputStream(conn.inputStream, 64 * 1024).use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (!paused.get()) {
                        val n = ins.read(buf)
                        if (n == -1) break
                        fos.write(buf, 0, n)
                        reportProgress(n.toLong())
                    }
                }
            }
            conn.disconnect()
            if (paused.get()) return@coroutineScope

            var outFile = single
            var outName = ensureReasonableExtension(finalName, finalMime)
            var outMime = finalMime
            if (task.autoExtractMp3 && !finalName.endsWith(".mp3", true)) {
                updateTask(task.id) { it.copy(statusNote = "Converting to MP3 with FFmpeg…", speedBytesPerSec = 0L) }
                val mp3Out = File(workDir, "out.mp3")
                if (FfmpegStudioEngine.extractAudioMp3(single, mp3Out)) {
                    outFile = mp3Out
                    outName = sanitizeName(finalName.substringBeforeLast('.') + ".mp3")
                    outMime = "audio/mpeg"
                }
            }
            val finalSize = outFile.length()
            val saved = saveToDownloads(context, outName, outMime) { out ->
                FileInputStream(outFile).use { ins -> ins.copyTo(out, 64 * 1024) }
            }
            workDir.deleteRecursively()
            updateTask(task.id, persist = true) {
                it.copy(
                    fileName = outName,
                    mimeType = outMime,
                    status = DownloadStatus.COMPLETED,
                    downloadedBytes = finalSize,
                    totalBytes = finalSize,
                    speedBytesPerSec = 0L,
                    statusNote = "",
                    savedUri = saved
                )
            }
        }
    }

    private suspend fun downloadHls(
        context: Context,
        task: DownloadTask,
        settings: BrowserSettings,
        paused: AtomicBoolean
    ) = coroutineScope {
        val proxy = buildProxy(settings)
        val mediaPlaylistUrl = resolveBestHlsPlaylist(task.url, task, proxy)
        val playlistText = fetchText(mediaPlaylistUrl, task, proxy)
        if (!playlistText.trimStart().startsWith("#EXTM3U")) {
            error("Invalid HLS playlist (server returned HTML or expired token)")
        }
        val base = URL(mediaPlaylistUrl)

        var aesKeyBytes: ByteArray? = null
        var mediaSeq = 0L
        var explicitIv: ByteArray? = null
        var initMapUrl: String? = null
        val segments = mutableListOf<String>()

        for (rawLine in playlistText.lines()) {
            val l = rawLine.trim()
            if (l.isEmpty()) continue
            when {
                l.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    mediaSeq = l.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                l.startsWith("#EXT-X-KEY:") -> {
                    if (l.contains("METHOD=SAMPLE-AES", true) || l.contains("urn:uuid:", true)) {
                        error("DRM-protected HLS stream — cannot download")
                    }
                    if (l.contains("METHOD=AES-128", true)) {
                        val keyUri = Regex("""URI="([^"]+)"""").find(l)?.groupValues?.get(1)
                        if (!keyUri.isNullOrBlank()) {
                            aesKeyBytes = fetchBytes(URL(base, keyUri).toString(), task, proxy)
                        }
                        val ivHex = Regex("""IV=0x([0-9a-fA-F]+)""").find(l)?.groupValues?.get(1)
                        explicitIv = ivHex?.let { hexToBytes(it.padStart(32, '0')) }
                    } else if (l.contains("METHOD=NONE", true)) {
                        aesKeyBytes = null
                        explicitIv = null
                    }
                }
                l.startsWith("#EXT-X-MAP:") -> {
                    val mapUri = Regex("""URI="([^"]+)"""").find(l)?.groupValues?.get(1)
                    if (!mapUri.isNullOrBlank()) initMapUrl = URL(base, mapUri).toString()
                }
                !l.startsWith("#") -> {
                    segments.add(URL(base, l).toString())
                }
            }
        }

        if (segments.isEmpty()) error("No HLS video segments found in playlist")

        val workDir = File(context.cacheDir, "day_dl/${task.id}").apply { mkdirs() }
        val initFile = initMapUrl?.let { File(workDir, "init.mp4") }
        if (initMapUrl != null && initFile != null) {
            runCatching { initFile.writeBytes(fetchBytes(initMapUrl!!, task, proxy)) }
        }

        val segFiles = segments.indices.map { File(workDir, "seg_%05d.ts".format(it)) }
        val doneCount = AtomicLong(0L)
        val bytesCount = AtomicLong(0L)
        var lastTime = System.currentTimeMillis()
        var lastBytes = 0L
        val sem = Semaphore(task.threads.coerceIn(4, 16))

        updateTask(task.id) { it.copy(totalBytes = segments.size.toLong(), downloadedBytes = 0L, hlsBytes = 0L) }

        val jobs = segments.mapIndexed { idx, segUrl ->
            async(Dispatchers.IO) {
                sem.withPermit {
                    if (paused.get()) return@withPermit
                    val f = segFiles[idx]
                    if (!f.exists() || f.length() == 0L) {
                        var attempt = 0
                        while (true) {
                            try {
                                val raw = fetchBytes(segUrl, task, proxy)
                                val data = if (aesKeyBytes != null) {
                                    val iv = explicitIv ?: seqToIv(mediaSeq + idx)
                                    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKeyBytes, "AES"), IvParameterSpec(iv))
                                    cipher.doFinal(raw)
                                } else raw
                                f.writeBytes(data)
                                bytesCount.addAndGet(data.size.toLong())
                                break
                            } catch (e: Exception) {
                                if (++attempt >= 3 || paused.get()) throw e
                                Thread.sleep(500L * attempt)
                            }
                        }
                    } else {
                        bytesCount.addAndGet(f.length())
                    }
                    val d = doneCount.incrementAndGet()
                    val now = System.currentTimeMillis()
                    if (now - lastTime >= 350L || d == segments.size.toLong()) {
                        val bNow = bytesCount.get()
                        val spd = ((bNow - lastBytes) * 1000L) / (now - lastTime).coerceAtLeast(1L)
                        lastTime = now; lastBytes = bNow
                        updateTask(task.id) {
                            it.copy(
                                downloadedBytes = d,
                                totalBytes = segments.size.toLong(),
                                hlsBytes = bNow,
                                speedBytesPerSec = spd.coerceAtLeast(0L)
                            )
                        }
                    }
                }
            }
        }
        jobs.awaitAll()
        if (paused.get()) return@coroutineScope

        val ext = if (initFile != null && initFile.exists()) ".mp4" else ".ts"
        var outMime = if (ext == ".mp4") "video/mp4" else "video/mp2t"
        var outName = sanitizeName(task.fileName.substringBeforeLast('.') + ext)
        val totalWritten = bytesCount.get() + (initFile?.takeIf { it.exists() }?.length() ?: 0L)
        if (totalWritten < 1024L) {
            workDir.deleteRecursively()
            error("Downloaded HLS stream was empty ($totalWritten B) — link may require login or expired")
        }
        val mergedFile = File(workDir, "merged$ext")
        FileOutputStream(mergedFile).use { out ->
            val buf = ByteArray(64 * 1024)
            if (initFile != null && initFile.exists()) {
                FileInputStream(initFile).use { ins ->
                    var n: Int
                    while (ins.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                }
            }
            segFiles.forEach { sf ->
                if (sf.exists()) {
                    FileInputStream(sf).use { ins ->
                        var n: Int
                        while (ins.read(buf).also { n = it } != -1) out.write(buf, 0, n)
                    }
                    sf.delete()
                }
            }
        }

        var readyFile = mergedFile
        if (task.autoExtractMp3) {
            updateTask(task.id) { it.copy(statusNote = "Converting HLS to MP3…", speedBytesPerSec = 0L) }
            val mp3Out = File(workDir, "hls_out.mp3")
            if (FfmpegStudioEngine.extractAudioMp3(mergedFile, mp3Out)) {
                readyFile = mp3Out
                outName = sanitizeName(task.fileName.substringBeforeLast('.') + ".mp3")
                outMime = "audio/mpeg"
            }
        } else if (settings.autoRemuxHls && ext == ".ts") {
            updateTask(task.id) { it.copy(statusNote = "Remuxing HLS → MP4…", speedBytesPerSec = 0L) }
            val mp4Out = File(workDir, "hls_out.mp4")
            if (FfmpegStudioEngine.remuxTsToMp4(mergedFile, mp4Out)) {
                readyFile = mp4Out
                outName = sanitizeName(task.fileName.substringBeforeLast('.') + ".mp4")
                outMime = "video/mp4"
            }
        }

        val finalOutSize = readyFile.length()
        val saved = saveToDownloads(context, outName, outMime) { out ->
            FileInputStream(readyFile).use { ins -> ins.copyTo(out, 64 * 1024) }
        }
        workDir.deleteRecursively()
        updateTask(task.id, persist = true) {
            it.copy(
                fileName = outName,
                mimeType = outMime,
                status = DownloadStatus.COMPLETED,
                downloadedBytes = segments.size.toLong(),
                totalBytes = segments.size.toLong(),
                hlsBytes = finalOutSize,
                speedBytesPerSec = 0L,
                statusNote = "",
                savedUri = saved
            )
        }
    }

    private fun resolveBestHlsPlaylist(url: String, task: DownloadTask, proxy: Proxy?): String {
        val text = fetchText(url, task, proxy)
        if (!text.contains("#EXT-X-STREAM-INF")) return url
        val base = URL(url)
        var bestBw = -1L
        var bestUrl = url
        val lines = text.lines()
        for (i in lines.indices) {
            val l = lines[i].trim()
            if (l.startsWith("#EXT-X-STREAM-INF")) {
                val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val next = lines.getOrNull(i + 1)?.trim().orEmpty()
                if (next.isNotEmpty() && !next.startsWith("#") && bw >= bestBw) {
                    bestBw = bw
                    bestUrl = URL(base, next).toString()
                }
            }
        }
        return bestUrl
    }

    private fun downloadRangeWithRetry(
        task: DownloadTask,
        proxy: Proxy?,
        target: File,
        rangeStart: Long,
        rangeEnd: Long,
        append: Boolean,
        paused: AtomicBoolean,
        onBytes: (Long) -> Unit
    ) {
        var cur = rangeStart
        var attempt = 0
        while (cur <= rangeEnd && !paused.get()) {
            try {
                val conn = openConnWithRedirects(task.url, task, proxy, mapOf("Range" to "bytes=$cur-$rangeEnd"))
                val code = conn.responseCode
                if (code != 206 && code != 200) {
                    conn.disconnect()
                    error("HTTP $code on chunk")
                }
                FileOutputStream(target, append || cur > rangeStart).use { fos ->
                    BufferedInputStream(conn.inputStream, 64 * 1024).use { ins ->
                        val buf = ByteArray(64 * 1024)
                        while (!paused.get()) {
                            val n = ins.read(buf)
                            if (n == -1) break
                            val remaining = (rangeEnd - cur) + 1L
                            val toWrite = minOf(n.toLong(), remaining).toInt()
                            fos.write(buf, 0, toWrite)
                            cur += toWrite
                            onBytes(toWrite.toLong())
                            if (cur > rangeEnd) break
                        }
                    }
                }
                conn.disconnect()
                break
            } catch (e: Exception) {
                if (paused.get() || ++attempt >= 3) throw e
                Thread.sleep(600L * attempt)
            }
        }
    }

    private data class ProbeResult(
        val contentLength: Long,
        val supportsRange: Boolean,
        val contentType: String?,
        val fileName: String?
    )

    private fun probeRemote(task: DownloadTask, proxy: Proxy?): ProbeResult {
        return try {
            val conn = openConnWithRedirects(task.url, task, proxy, method = "HEAD")
            val len = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val accept = conn.getHeaderField("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
            val disp = conn.getHeaderField("Content-Disposition")
            val ctype = conn.contentType?.substringBefore(';')?.trim()
            conn.disconnect()
            if (len > 0 && accept) {
                ProbeResult(len, true, ctype, guessFileName(task.url, disp))
            } else {
                val c2 = openConnWithRedirects(task.url, task, proxy, mapOf("Range" to "bytes=0-0"))
                val cr = c2.getHeaderField("Content-Range")
                val totalFromRange = cr?.substringAfter('/')?.trim()?.toLongOrNull() ?: -1L
                val is206 = c2.responseCode == 206
                val d2 = c2.getHeaderField("Content-Disposition") ?: disp
                val ct2 = c2.contentType?.substringBefore(';')?.trim() ?: ctype
                c2.disconnect()
                ProbeResult(
                    if (totalFromRange > 0) totalFromRange else len,
                    is206 && totalFromRange > 0,
                    ct2,
                    guessFileName(task.url, d2)
                )
            }
        } catch (_: Exception) {
            ProbeResult(-1L, false, null, guessFileName(task.url, null))
        }
    }

    private fun openConnWithRedirects(
        startUrl: String,
        task: DownloadTask,
        proxy: Proxy?,
        extraHeaders: Map<String, String> = emptyMap(),
        method: String = "GET"
    ): HttpURLConnection {
        var cur = startUrl
        var hops = 0
        while (hops < 8) {
            val raw = URL(cur)
            val conn = (if (proxy != null) raw.openConnection(proxy) else raw.openConnection()) as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 25_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "*/*")
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            if (task.referer.isNotBlank()) conn.setRequestProperty("Referer", task.referer)
            if (task.origin.isNotBlank()) conn.setRequestProperty("Origin", task.origin)
            if (task.cookie.isNotBlank()) conn.setRequestProperty("Cookie", task.cookie)
            extraHeaders.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.connect()
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("Redirect without Location header")
                cur = URL(raw, loc).toString()
                hops++
                continue
            }
            return conn
        }
        error("Too many HTTP redirects")
    }

    private fun fetchText(url: String, task: DownloadTask, proxy: Proxy?): String {
        val conn = openConnWithRedirects(url, task, proxy)
        val txt = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return txt
    }

    private fun fetchBytes(url: String, task: DownloadTask, proxy: Proxy?): ByteArray {
        val conn = openConnWithRedirects(url, task, proxy)
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            error("Segment HTTP ${conn.responseCode}")
        }
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        return bytes
    }

    private fun seqToIv(seq: Long): ByteArray {
        val iv = ByteArray(16)
        var v = seq
        for (i in 15 downTo 8) {
            iv[i] = (v and 0xff).toByte()
            v = v ushr 8
        }
        return iv
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun buildProxy(settings: BrowserSettings): Proxy? {
        if (!settings.proxyEnabled || settings.proxyHost.isBlank()) return null
        val type = if (settings.proxyType == ProxyType.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(type, InetSocketAddress(settings.proxyHost, settings.proxyPort))
    }

    private fun saveToDownloads(context: Context, name: String, mime: String, writer: (OutputStream) -> Unit): Uri? {
        val lower = name.lowercase(Locale.US)
        val keepRawExt = listOf(".conf", ".ovpn", ".cfg", ".ini", ".yaml", ".yml", ".md", ".torrent", ".xapk", ".apks", ".aab", ".sql")
            .any { lower.endsWith(it) }
        val safeMime = if (keepRawExt) "application/octet-stream" else mime.ifBlank { "application/octet-stream" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, safeMime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DayVBrowser")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            context.contentResolver.openOutputStream(uri)?.use(writer)
            uri
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DayVBrowser").apply { mkdirs() }
            val out = File(dir, name)
            FileOutputStream(out).use(writer)
            Uri.fromFile(out)
        }
    }

    fun parseContentDispositionFileName(disposition: String?): String? {
        if (disposition.isNullOrBlank()) return null
        val rfc5987 = Regex("""filename\*\s*=\s*(?:UTF-8|utf-8)''([^;\s"]+)""", RegexOption.IGNORE_CASE).find(disposition)
        if (rfc5987 != null) {
            val decoded = runCatching { URLDecoder.decode(rfc5987.groupValues[1], "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded.trim()
        }
        val plain = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(disposition)
        val n = plain?.groupValues?.get(1)?.trim()
        return n?.takeIf { it.isNotBlank() }
    }

    private fun isHtmlExpected(fileName: String, url: String, mime: String): Boolean {
        val lower = fileName.lowercase(Locale.US)
        val u = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val m = mime.lowercase(Locale.US)
        return lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".xhtml") ||
            lower.endsWith(".svg") || lower.endsWith(".xml") || lower.endsWith(".txt") ||
            u.endsWith(".html") || u.endsWith(".htm") || u.endsWith(".xhtml") ||
            m == "text/html" || m == "application/xhtml+xml"
    }

    private fun extensionForMime(mime: String): String {
        val clean = mime.substringBefore(';').trim().lowercase(Locale.US)
        if (clean.isBlank() || clean == "application/octet-stream") return ".bin"
        val mapExt = when (clean) {
            "application/x-openvpn-profile" -> "ovpn"
            "application/x-wireguard-config" -> "conf"
            "application/vnd.android.package-archive" -> "apk"
            "application/epub+zip" -> "epub"
            "application/x-mobipocket-ebook" -> "mobi"
            "application/x-bittorrent" -> "torrent"
            "application/x-rar-compressed", "application/vnd.rar" -> "rar"
            "application/x-7z-compressed" -> "7z"
            "application/gzip", "application/x-gzip" -> "gz"
            "application/x-tar" -> "tar"
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
            "text/csv" -> "csv"
            "text/markdown" -> "md"
            "application/json" -> "json"
            "text/plain" -> "txt"
            "text/html" -> "html"
            "image/svg+xml" -> "svg"
            "image/webp" -> "webp"
            "image/png" -> "png"
            "image/jpeg" -> "jpg"
            "image/gif" -> "gif"
            "application/pdf" -> "pdf"
            "application/zip", "application/x-zip-compressed" -> "zip"
            "audio/mpeg" -> "mp3"
            "audio/mp4" -> "m4a"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(clean)
        }
        return if (!mapExt.isNullOrBlank()) ".$mapExt" else ".bin"
    }

    private fun ensureReasonableExtension(name: String, mime: String): String {
        if (name.contains('.') && name.substringAfterLast('.').length in 1..6) return name
        val ext = extensionForMime(mime)
        return if (ext != ".bin") "$name$ext" else name
    }

    private fun guessFileName(url: String, disposition: String?): String {
        parseContentDispositionFileName(disposition)?.let { return it }
        val fromPath = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
        return if (fromPath.isNotBlank() && fromPath.length <= 80) fromPath else "dayvbrowser_${System.currentTimeMillis() % 100000}.bin"
    }

    private fun sanitizeName(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._() -]"), "_").trim().ifBlank { "download.bin" }

    private fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun updateTask(id: String, persist: Boolean = false, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
        if (persist) persistHistory()
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(kb)
        val mb = kb / 1024.0
        if (mb < 1024) return "%.2f MB".format(mb)
        return "%.2f GB".format(mb / 1024.0)
    }
}

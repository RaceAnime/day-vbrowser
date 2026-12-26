package com.dayvbrowser.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class StudioOperation(val label: String, val subtitle: String, val outExt: String, val outMime: String) {
    EXTRACT_MP3("To MP3", "Extract high-quality MP3 audio", "mp3", "audio/mpeg"),
    EXTRACT_M4A("To M4A", "Extract AAC audio (.m4a)", "m4a", "audio/mp4"),
    REMUX_MP4("To MP4", "Fast remux TS/MKV/WEBM → MP4", "mp4", "video/mp4"),
    TRIM("Trim", "Fast lossless clip (start → end)", "mp4", "video/mp4"),
    MAKE_GIF("To GIF", "Animated GIF with palette optimization", "gif", "image/gif"),
    SAVE_FRAME("Snapshot", "Save crisp JPG frame at timestamp", "jpg", "image/jpeg"),
    MUTE("Mute", "Remove audio track losslessly", "mp4", "video/mp4"),
    BOOST_AUDIO("Boost", "Increase audio volume (150% / 200%)", "mp4", "video/mp4")
}

data class StudioParams(
    val startSec: Double = 0.0,
    val endSec: Double = 10.0,
    val gifDurationSec: Double = 5.0,
    val gifFps: Int = 12,
    val volumeMultiplier: Double = 1.75
)

data class StudioResult(
    val savedUri: Uri?,
    val displayPath: String,
    val fileName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val elapsedMs: Long
)

object FfmpegStudioEngine {
    suspend fun probeMedia(context: Context, inputUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        val tempIn = copyUriToTemp(context, inputUri, "probe") ?: return@withContext Result.failure(
            IllegalStateException("Could not read input file")
        )
        try {
            val info = FFprobeKit.getMediaInformation(tempIn.absolutePath)?.mediaInformation
                ?: return@withContext Result.failure(IllegalStateException("Unsupported or unreadable media file"))
            val dur = info.duration?.toDoubleOrNull()?.let { formatDuration(it) } ?: "—"
            val br = info.bitrate?.toLongOrNull()?.let { "${it / 1000} kbps" } ?: "—"
            val streams = info.streams.orEmpty().joinToString(" · ") { st ->
                val type = st.type.orEmpty().uppercase(Locale.US)
                val codec = st.codec.orEmpty().uppercase(Locale.US)
                val extra = if (type == "VIDEO" && st.width != null && st.height != null) " ${st.width}×${st.height}" else ""
                "$type: $codec$extra"
            }
            Result.success("Duration: $dur · Bitrate: $br\n${streams.ifBlank { "No stream metadata" }}")
        } finally {
            runCatching { tempIn.delete() }
        }
    }

    /** Fast local file remux (.ts/.mkv/.webm → .mp4) used automatically by DownloadEngine after HLS merge. */
    suspend fun remuxTsToMp4(inputFile: File, outputFile: File): Boolean = withContext(Dispatchers.IO) {
        if (!inputFile.exists() || inputFile.length() == 0L) return@withContext false
        runCatching { outputFile.delete() }
        val copyArgs = arrayOf(
            "-y", "-i", inputFile.absolutePath,
            "-c", "copy", "-bsf:a", "aac_adtstoasc",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        var session = FFmpegKit.executeWithArguments(copyArgs)
        if (!ReturnCode.isSuccess(session.returnCode) || !outputFile.exists() || outputFile.length() == 0L) {
            runCatching { outputFile.delete() }
            // Retry without bitstream filter in case audio is MP3/AC3/Opus
            val plainCopyArgs = arrayOf(
                "-y", "-i", inputFile.absolutePath,
                "-c", "copy", "-movflags", "+faststart",
                outputFile.absolutePath
            )
            session = FFmpegKit.executeWithArguments(plainCopyArgs)
        }
        if (!ReturnCode.isSuccess(session.returnCode) || !outputFile.exists() || outputFile.length() == 0L) {
            runCatching { outputFile.delete() }
            val fallbackArgs = arrayOf(
                "-y", "-i", inputFile.absolutePath,
                "-c:v", "mpeg4", "-q:v", "4",
                "-c:a", "aac", "-b:a", "192k",
                "-movflags", "+faststart",
                outputFile.absolutePath
            )
            session = FFmpegKit.executeWithArguments(fallbackArgs)
        }
        ReturnCode.isSuccess(session.returnCode) && outputFile.exists() && outputFile.length() > 0L
    }

    /** Fast local audio extraction to MP3 used by Media Grabber "MP3" button. */
    suspend fun extractAudioMp3(inputFile: File, outputFile: File): Boolean = withContext(Dispatchers.IO) {
        if (!inputFile.exists() || inputFile.length() == 0L) return@withContext false
        runCatching { outputFile.delete() }
        val args = arrayOf(
            "-y", "-i", inputFile.absolutePath,
            "-vn", "-acodec", "libmp3lame", "-q:a", "2",
            outputFile.absolutePath
        )
        val session = FFmpegKit.executeWithArguments(args)
        ReturnCode.isSuccess(session.returnCode) && outputFile.exists() && outputFile.length() > 0L
    }

    fun isMediaFile(name: String, mime: String): Boolean {
        val lower = name.lowercase(Locale.US)
        val m = mime.lowercase(Locale.US)
        return m.startsWith("video/") || m.startsWith("audio/") ||
            lower.endsWith(".mp4") || lower.endsWith(".m4v") || lower.endsWith(".mkv") ||
            lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".avi") ||
            lower.endsWith(".flv") || lower.endsWith(".ts") || lower.endsWith(".3gp") ||
            lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac") ||
            lower.endsWith(".ogg") || lower.endsWith(".opus") || lower.endsWith(".wav") ||
            lower.endsWith(".flac")
    }

    fun isVideoFile(name: String, mime: String): Boolean {
        val lower = name.lowercase(Locale.US)
        val m = mime.lowercase(Locale.US)
        return m.startsWith("video/") ||
            lower.endsWith(".mp4") || lower.endsWith(".m4v") || lower.endsWith(".mkv") ||
            lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".avi") ||
            lower.endsWith(".flv") || lower.endsWith(".ts") || lower.endsWith(".3gp")
    }

    fun isRemuxableVideo(name: String, mime: String): Boolean {
        val lower = name.lowercase(Locale.US)
        val m = mime.lowercase(Locale.US)
        return lower.endsWith(".ts") || lower.endsWith(".mkv") || lower.endsWith(".webm") ||
            lower.endsWith(".flv") || lower.endsWith(".avi") || lower.endsWith(".mov") ||
            m == "video/mp2t" || m == "video/x-matroska" || m == "video/webm" || m == "video/x-flv"
    }

    fun isArchiveFile(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower.endsWith(".zip") || lower.endsWith(".tar") ||
            lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".gz")
    }

    suspend fun runOperation(
        context: Context,
        inputUri: Uri,
        operation: StudioOperation,
        params: StudioParams = StudioParams()
    ): Result<StudioResult> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val origName = queryDisplayName(context, inputUri).substringBeforeLast('.').ifBlank { "media" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(36)
        val tempIn = copyUriToTemp(context, inputUri, "in")
            ?: return@withContext Result.failure(IllegalStateException("Cannot read selected file"))
        val tempOut = File(context.cacheDir, "ff_out_${System.currentTimeMillis()}.${operation.outExt}")

        try {
            val cmdArgs = buildCommand(tempIn.absolutePath, tempOut.absolutePath, operation, params)
            var session = FFmpegKit.executeWithArguments(cmdArgs)

            // Fallback for REMUX_MP4 if input codec isn't MP4-copyable (e.g. VP9/Vorbis inside WEBM)
            if (!ReturnCode.isSuccess(session.returnCode) && operation == StudioOperation.REMUX_MP4) {
                runCatching { tempOut.delete() }
                val fallbackArgs = arrayOf(
                    "-y", "-i", tempIn.absolutePath,
                    "-c:v", "mpeg4", "-q:v", "4",
                    "-c:a", "aac", "-b:a", "192k",
                    "-movflags", "+faststart",
                    tempOut.absolutePath
                )
                session = FFmpegKit.executeWithArguments(fallbackArgs)
            }

            if (!ReturnCode.isSuccess(session.returnCode) || !tempOut.exists() || tempOut.length() == 0L) {
                val tail = session.output.orEmpty().lines().takeLast(6).joinToString("\n")
                return@withContext Result.failure(
                    IllegalStateException("FFmpeg failed: ${tail.ifBlank { "rc=${session.returnCode}" }}")
                )
            }

            val suffix = when (operation) {
                StudioOperation.TRIM -> "trim"
                StudioOperation.MAKE_GIF -> "gif"
                StudioOperation.SAVE_FRAME -> "frame"
                StudioOperation.MUTE -> "muted"
                StudioOperation.BOOST_AUDIO -> "boost"
                else -> operation.outExt
            }
            val finalName = "${origName}_${suffix}_${System.currentTimeMillis() % 10000}.${operation.outExt}"
            val (savedUri, pathLabel) = saveToDownloadsStudio(context, tempOut, finalName, operation.outMime)
            Result.success(
                StudioResult(
                    savedUri = savedUri,
                    displayPath = pathLabel,
                    fileName = finalName,
                    sizeBytes = tempOut.length(),
                    mimeType = operation.outMime,
                    elapsedMs = System.currentTimeMillis() - t0
                )
            )
        } finally {
            runCatching { tempIn.delete() }
            runCatching { tempOut.delete() }
        }
    }

    private fun buildCommand(
        inPath: String,
        outPath: String,
        op: StudioOperation,
        p: StudioParams
    ): Array<String> = when (op) {
        StudioOperation.EXTRACT_MP3 -> arrayOf(
            "-y", "-i", inPath, "-vn", "-acodec", "libmp3lame", "-q:a", "2", outPath
        )
        StudioOperation.EXTRACT_M4A -> arrayOf(
            "-y", "-i", inPath, "-vn", "-c:a", "aac", "-b:a", "192k", outPath
        )
        StudioOperation.REMUX_MP4 -> arrayOf(
            "-y", "-i", inPath, "-c", "copy", "-movflags", "+faststart", outPath
        )
        StudioOperation.TRIM -> {
            val start = p.startSec.coerceAtLeast(0.0)
            val end = p.endSec.coerceAtLeast(start + 1.0)
            arrayOf(
                "-y", "-ss", String.format(Locale.US, "%.2f", start),
                "-to", String.format(Locale.US, "%.2f", end),
                "-i", inPath, "-c", "copy", "-avoid_negative_ts", "make_zero", outPath
            )
        }
        StudioOperation.MAKE_GIF -> {
            val start = p.startSec.coerceAtLeast(0.0)
            val dur = p.gifDurationSec.coerceIn(1.0, 20.0)
            val fps = p.gifFps.coerceIn(5, 24)
            arrayOf(
                "-y", "-ss", String.format(Locale.US, "%.2f", start),
                "-t", String.format(Locale.US, "%.2f", dur),
                "-i", inPath,
                "-vf", "fps=$fps,scale=480:-1:flags=lanczos,split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse",
                "-loop", "0", outPath
            )
        }
        StudioOperation.SAVE_FRAME -> arrayOf(
            "-y", "-ss", String.format(Locale.US, "%.2f", p.startSec.coerceAtLeast(0.0)),
            "-i", inPath, "-frames:v", "1", "-q:v", "2", outPath
        )
        StudioOperation.MUTE -> arrayOf(
            "-y", "-i", inPath, "-c:v", "copy", "-an", "-movflags", "+faststart", outPath
        )
        StudioOperation.BOOST_AUDIO -> arrayOf(
            "-y", "-i", inPath, "-c:v", "copy",
            "-af", String.format(Locale.US, "volume=%.2f", p.volumeMultiplier.coerceIn(0.5, 4.0)),
            "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", outPath
        )
    }

    private fun copyUriToTemp(context: Context, uri: Uri, tag: String): File? = runCatching {
        val name = queryDisplayName(context, uri)
        val ext = name.substringAfterLast('.', "mp4").replace(Regex("[^A-Za-z0-9]"), "").take(8).ifBlank { "mp4" }
        val dst = File(context.cacheDir, "ff_${tag}_${System.currentTimeMillis()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { input ->
            dst.outputStream().use { out -> input.copyTo(out) }
        } ?: return null
        if (dst.length() == 0L) {
            dst.delete()
            return null
        }
        dst
    }.getOrNull()

    private fun saveToDownloadsStudio(
        context: Context,
        src: File,
        fileName: String,
        mime: String
    ): Pair<Uri?, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DayVBrowser/Studio")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    return uri to "Downloads/DayVBrowser/Studio/$fileName"
                }
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DayVBrowser/Studio").apply { mkdirs() }
        val dst = File(dir, fileName)
        src.copyTo(dst, overwrite = true)
        return Uri.fromFile(dst) to "DayVBrowser/Studio/$fileName"
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty().ifBlank { "media" }
    }

    private fun formatDuration(sec: Double): String {
        val total = sec.toLong().coerceAtLeast(0L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }
}

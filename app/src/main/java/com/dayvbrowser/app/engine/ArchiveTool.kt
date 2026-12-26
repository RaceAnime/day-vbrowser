package com.dayvbrowser.app.engine

import android.content.Context
import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.util.Locale

data class ArchiveExtractResult(
    val fileCount: Int,
    val totalBytes: Long,
    val outputDirLabel: String,
    val outputDirPath: String
)

object ArchiveTool {
    suspend fun extract(context: Context, archiveUri: Uri): Result<ArchiveExtractResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val fileName = FfmpegStudioEngine.queryDisplayName(context, archiveUri)
                val lower = fileName.lowercase(Locale.US)
                val folderName = fileName
                    .replace(Regex("\\.(tar\\.gz|tgz|zip|tar|gz)$", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "archive_${System.currentTimeMillis() % 10000}" }
                    .take(40)

                val baseDir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    "DayVBrowser/Extracted/$folderName"
                ).apply { mkdirs() }
                val canonicalBase = baseDir.canonicalPath + File.separator

                var count = 0
                var bytes = 0L

                fun safeTarget(entryName: String): File? {
                    val clean = entryName.replace('\\', '/').trimStart('/')
                    if (clean.isBlank()) return null
                    val out = File(baseDir, clean)
                    if (!out.canonicalPath.startsWith(canonicalBase) && out.canonicalPath != baseDir.canonicalPath) {
                        return null // Zip-Slip protection
                    }
                    return out
                }

                context.contentResolver.openInputStream(archiveUri)?.use { raw ->
                    val bis = BufferedInputStream(raw)
                    when {
                        lower.endsWith(".zip") -> {
                            ZipArchiveInputStream(bis).use { zis ->
                                var entry = zis.nextEntry
                                while (entry != null) {
                                    val target = safeTarget(entry.name)
                                    if (target != null) {
                                        if (entry.isDirectory) target.mkdirs()
                                        else {
                                            target.parentFile?.mkdirs()
                                            target.outputStream().use { out -> bytes += zis.copyTo(out) }
                                            count++
                                        }
                                    }
                                    entry = zis.nextEntry
                                }
                            }
                        }
                        lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                            GzipCompressorInputStream(bis).use { gz ->
                                TarArchiveInputStream(gz).use { tis ->
                                    var entry = tis.nextEntry
                                    while (entry != null) {
                                        val target = safeTarget(entry.name)
                                        if (target != null) {
                                            if (entry.isDirectory) target.mkdirs()
                                            else {
                                                target.parentFile?.mkdirs()
                                                target.outputStream().use { out -> bytes += tis.copyTo(out) }
                                                count++
                                            }
                                        }
                                        entry = tis.nextEntry
                                    }
                                }
                            }
                        }
                        lower.endsWith(".tar") -> {
                            TarArchiveInputStream(bis).use { tis ->
                                var entry = tis.nextEntry
                                while (entry != null) {
                                    val target = safeTarget(entry.name)
                                    if (target != null) {
                                        if (entry.isDirectory) target.mkdirs()
                                        else {
                                            target.parentFile?.mkdirs()
                                            target.outputStream().use { out -> bytes += tis.copyTo(out) }
                                            count++
                                        }
                                    }
                                    entry = tis.nextEntry
                                }
                            }
                        }
                        lower.endsWith(".gz") -> {
                            val outName = fileName.removeSuffix(".gz").ifBlank { "output" }
                            val target = safeTarget(outName) ?: error("Invalid output name")
                            GzipCompressorInputStream(bis).use { gz ->
                                target.outputStream().use { out -> bytes += gz.copyTo(out) }
                                count = 1
                            }
                        }
                        else -> error("Supported formats: .zip, .tar, .tar.gz, .tgz, .gz")
                    }
                } ?: error("Cannot open selected archive")

                if (count == 0) error("Archive was empty or unsupported")
                ArchiveExtractResult(
                    fileCount = count,
                    totalBytes = bytes,
                    outputDirLabel = "DayVBrowser/Extracted/$folderName",
                    outputDirPath = baseDir.absolutePath
                )
            }
        }
}

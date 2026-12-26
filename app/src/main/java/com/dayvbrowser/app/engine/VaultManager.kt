package com.dayvbrowser.app.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

data class VaultItem(
    val id: String,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val addedAt: Long
)

object VaultManager {
    private const val PREFS_NAME = "day_browser_vault"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_ITEMS = "vault_items_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun vaultDir(context: Context): File =
        File(context.applicationContext.filesDir, "vault").apply {
            mkdirs()
            // Prevent media scanners from indexing vault files
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        }

    fun hasPin(context: Context): Boolean =
        !prefs(context).getString(KEY_PIN_HASH, null).isNullOrBlank()

    fun setPin(context: Context, pin: String): Boolean {
        val clean = pin.trim()
        if (clean.length < 4) return false
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
        val hash = hashPin(clean, saltHex)
        prefs(context).edit()
            .putString(KEY_PIN_SALT, saltHex)
            .putString(KEY_PIN_HASH, hash)
            .apply()
        return true
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val p = prefs(context)
        val salt = p.getString(KEY_PIN_SALT, null) ?: return false
        val expected = p.getString(KEY_PIN_HASH, null) ?: return false
        return hashPin(pin.trim(), salt) == expected
    }

    fun listItems(context: Context): List<VaultItem> {
        val raw = prefs(context).getString(KEY_ITEMS, null) ?: return emptyList()
        val dir = vaultDir(context)
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val id = o.optString("id")
                val f = File(dir, "$id.bin")
                if (id.isBlank() || !f.exists()) null
                else VaultItem(
                    id = id,
                    originalName = o.optString("originalName").ifBlank { "file" },
                    mimeType = o.optString("mimeType").ifBlank { "*/*" },
                    sizeBytes = f.length(),
                    addedAt = o.optLong("addedAt")
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun importFromUri(context: Context, uri: Uri): Result<VaultItem> = withContext(Dispatchers.IO) {
        runCatching {
            val name = FfmpegStudioEngine.queryDisplayName(context, uri)
            val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { "*/*" }
            val id = UUID.randomUUID().toString()
            val dst = File(vaultDir(context), "$id.bin")
            context.contentResolver.openInputStream(uri)?.use { inp ->
                dst.outputStream().use { out -> inp.copyTo(out) }
            } ?: error("Cannot read selected file")
            if (dst.length() == 0L) {
                dst.delete()
                error("File is empty")
            }
            val item = VaultItem(
                id = id,
                originalName = name,
                mimeType = mime,
                sizeBytes = dst.length(),
                addedAt = System.currentTimeMillis()
            )
            saveItems(context, listOf(item) + listItems(context))
            item
        }
    }

    suspend fun restoreToDownloads(context: Context, item: VaultItem): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(vaultDir(context), "${item.id}.bin")
            if (!src.exists()) error("Vault file missing")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, item.originalName)
                    put(MediaStore.Downloads.MIME_TYPE, item.mimeType.ifBlank { "application/octet-stream" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DayVBrowser")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        src.inputStream().use { inp -> inp.copyTo(out) }
                    }
                    return@runCatching "Downloads/DayVBrowser/${item.originalName}"
                }
            }
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DayVBrowser").apply { mkdirs() }
            val dst = File(dir, item.originalName)
            src.copyTo(dst, overwrite = true)
            "DayVBrowser/${item.originalName}"
        }
    }

    fun deleteItem(context: Context, item: VaultItem) {
        runCatching { File(vaultDir(context), "${item.id}.bin").delete() }
        saveItems(context, listItems(context).filterNot { it.id == item.id })
    }

    fun getFileUri(context: Context, item: VaultItem): Uri {
        val f = File(vaultDir(context), "${item.id}.bin")
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
    }

    private fun saveItems(context: Context, list: List<VaultItem>) {
        val arr = JSONArray()
        list.forEach { it ->
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("originalName", it.originalName)
                    .put("mimeType", it.mimeType)
                    .put("sizeBytes", it.sizeBytes)
                    .put("addedAt", it.addedAt)
            )
        }
        prefs(context).edit().putString(KEY_ITEMS, arr.toString()).apply()
    }

    private fun hashPin(pin: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

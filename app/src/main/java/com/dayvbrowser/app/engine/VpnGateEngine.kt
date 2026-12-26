package com.dayvbrowser.app.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class VpnGateServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val pingMs: Int,
    val speedBps: Long,
    val countryLong: String,
    val countryShort: String,
    val numSessions: Int,
    val uptimeMs: Long,
    val totalUsers: Long,
    val operator: String,
    val message: String,
    val ovpnBase64: String
) {
    val speedMbps: Double get() = speedBps / 1_000_000.0
    val flagEmoji: String get() = VpnGateEngine.countryFlag(countryShort)
    val uptimeLabel: String
        get() {
            val mins = uptimeMs / 60_000L
            val hrs = mins / 60L
            val days = hrs / 24L
            return when {
                days > 0 -> "${days}d ${hrs % 24}h"
                hrs > 0 -> "${hrs}h ${mins % 60}m"
                mins > 0 -> "${mins}m"
                else -> "new"
            }
        }
}

enum class VpnGateSort(val label: String) {
    SPEED("Speed"),
    PING("Ping"),
    COUNTRY("Country")
}

sealed class OvpnLaunchResult {
    data class Launched(val appName: String, val savedFile: String) : OvpnLaunchResult()
    data class NeedsOpenVpnApp(val savedFile: String) : OvpnLaunchResult()
    data class Failed(val error: String) : OvpnLaunchResult()
}

object VpnGateEngine {
    const val DEFAULT_API_URL = "https://www.vpngate.net/api/iphone/"
    const val OPENVPN_FDROID_URL = "https://f-droid.org/packages/de.blinkt.openvpn/"
    const val OPENVPN_PLAY_URL = "https://play.google.com/store/apps/details?id=de.blinkt.openvpn"

    private const val PREFS_NAME = "day_browser_vpn"
    private const val KEY_MIRROR_URL = "vpngate_mirror_url"
    private const val KEY_CACHE_JSON = "vpngate_cache_json"
    private const val KEY_CACHE_TIME = "vpngate_cache_time"

    private val FALLBACK_URLS = listOf(
        "https://www.vpngate.net/api/iphone/",
        "https://vpngate.net/api/iphone/"
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadMirrorUrl(context: Context): String =
        prefs(context).getString(KEY_MIRROR_URL, DEFAULT_API_URL).orEmpty().ifBlank { DEFAULT_API_URL }

    fun saveMirrorUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_MIRROR_URL, url.trim().ifBlank { DEFAULT_API_URL }).apply()
    }

    fun loadCacheTime(context: Context): Long = prefs(context).getLong(KEY_CACHE_TIME, 0L)

    fun loadCachedServers(context: Context): List<VpnGateServer> {
        val raw = prefs(context).getString(KEY_CACHE_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                VpnGateServer(
                    hostName = o.optString("hostName"),
                    ip = o.optString("ip"),
                    score = o.optLong("score"),
                    pingMs = o.optInt("pingMs", 9999),
                    speedBps = o.optLong("speedBps"),
                    countryLong = o.optString("countryLong"),
                    countryShort = o.optString("countryShort"),
                    numSessions = o.optInt("numSessions"),
                    uptimeMs = o.optLong("uptimeMs"),
                    totalUsers = o.optLong("totalUsers"),
                    operator = o.optString("operator"),
                    message = o.optString("message"),
                    ovpnBase64 = o.optString("ovpnBase64")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCachedServers(context: Context, servers: List<VpnGateServer>) {
        val arr = JSONArray()
        servers.take(120).forEach { s ->
            arr.put(
                JSONObject()
                    .put("hostName", s.hostName)
                    .put("ip", s.ip)
                    .put("score", s.score)
                    .put("pingMs", s.pingMs)
                    .put("speedBps", s.speedBps)
                    .put("countryLong", s.countryLong)
                    .put("countryShort", s.countryShort)
                    .put("numSessions", s.numSessions)
                    .put("uptimeMs", s.uptimeMs)
                    .put("totalUsers", s.totalUsers)
                    .put("operator", s.operator)
                    .put("message", s.message)
                    .put("ovpnBase64", s.ovpnBase64)
            )
        }
        prefs(context).edit()
            .putString(KEY_CACHE_JSON, arr.toString())
            .putLong(KEY_CACHE_TIME, System.currentTimeMillis())
            .apply()
    }

    suspend fun fetchServers(context: Context, mirrorUrl: String): Result<List<VpnGateServer>> =
        withContext(Dispatchers.IO) {
            val trimmed = mirrorUrl.trim()
            saveMirrorUrl(context, trimmed)
            val candidates = buildList {
                if (trimmed.isNotBlank()) add(trimmed)
                FALLBACK_URLS.forEach { if (it !in this) add(it) }
            }

            var lastErr: String = "Unable to reach VPNGate"
            for (endpoint in candidates) {
                if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
                    lastErr = "Mirror URL must start with http:// or https://"
                    continue
                }
                val attempt = runCatching {
                    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 10_000
                        readTimeout = 15_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 DayVBrowser/1.0")
                    }
                    try {
                        val code = conn.responseCode
                        if (code !in 200..299) error("HTTP $code from mirror")
                        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val parsed = parseCsv(body)
                        if (parsed.isEmpty()) error("No valid OpenVPN servers found in CSV")
                        parsed
                    } finally {
                        conn.disconnect()
                    }
                }
                if (attempt.isSuccess) {
                    val list = attempt.getOrThrow()
                    saveCachedServers(context, list)
                    return@withContext Result.success(list)
                } else {
                    lastErr = attempt.exceptionOrNull()?.message ?: "Request failed"
                }
            }
            Result.failure(
                IllegalStateException(
                    "$lastErr. If your ISP blocks vpngate.net, enable a WireGuard/VPN connection, enter a working mirror URL, or import a VPNGate CSV file."
                )
            )
        }

    fun importCsv(context: Context, rawCsv: String): Result<List<VpnGateServer>> {
        val parsed = parseCsv(rawCsv)
        if (parsed.isEmpty()) {
            return Result.failure(IllegalArgumentException("No valid VPNGate OpenVPN servers found in the CSV data."))
        }
        saveCachedServers(context, parsed)
        return Result.success(parsed)
    }

    fun parseCsv(raw: String): List<VpnGateServer> {
        val seenIps = HashSet<String>()
        val result = ArrayList<VpnGateServer>()
        for (line in raw.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("*vpn_servers") || t.startsWith("#")) continue
            if (t == "*") break
            val cols = t.split(',', limit = 15)
            if (cols.size < 15) continue
            val ip = cols[1].trim()
            val ovpnB64 = cols[14].trim()
            if (ip.isBlank() || ovpnB64.length < 100) continue
            if (!seenIps.add(ip)) continue
            val ping = cols[3].trim().toIntOrNull() ?: 9999
            val speed = cols[4].trim().toLongOrNull() ?: 0L
            result.add(
                VpnGateServer(
                    hostName = cols[0].trim(),
                    ip = ip,
                    score = cols[2].trim().toLongOrNull() ?: 0L,
                    pingMs = if (ping <= 0) 9999 else ping,
                    speedBps = speed,
                    countryLong = cols[5].trim().ifBlank { "Unknown" },
                    countryShort = cols[6].trim().uppercase(),
                    numSessions = cols[7].trim().toIntOrNull() ?: 0,
                    uptimeMs = cols[8].trim().toLongOrNull() ?: 0L,
                    totalUsers = cols[9].trim().toLongOrNull() ?: 0L,
                    operator = cols[12].trim(),
                    message = cols[13].trim(),
                    ovpnBase64 = ovpnB64
                )
            )
        }
        return result.sortedByDescending { it.speedBps }
    }

    fun countryFlag(shortCode: String): String {
        val cc = shortCode.trim().uppercase()
        if (cc.length != 2 || !cc[0].isLetter() || !cc[1].isLetter()) return "🌐"
        val first = Character.codePointAt(cc, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(cc, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun isOpenVpnInstalled(context: Context): String? {
        val pm = context.packageManager
        val candidates = listOf("de.blinkt.openvpn", "net.openvpn.openvpn")
        return candidates.firstOrNull { pkg ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
        }
    }

    suspend fun saveAndLaunchOvpn(context: Context, server: VpnGateServer): OvpnLaunchResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = Base64.decode(server.ovpnBase64, Base64.DEFAULT)
                val safeCc = server.countryShort.replace(Regex("[^A-Za-z0-9]"), "").ifBlank { "VPN" }
                val safeIp = server.ip.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val fileName = "VPNGate_${safeCc}_${safeIp}.ovpn"

                // 1) Save permanent copy to Downloads/DayVBrowser
                val savedLabel = saveToDownloads(context, fileName, bytes)

                // 2) Prepare FileProvider URI for reliable OpenVPN Intent handoff
                val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
                val shareFile = File(shareDir, fileName)
                shareFile.writeBytes(bytes)
                val contentUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    shareFile
                )

                val openVpnPkg = isOpenVpnInstalled(context)
                if (openVpnPkg == null) {
                    // Still try any installed handler for application/x-openvpn-profile
                    val generic = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(contentUri, "application/x-openvpn-profile")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val resolved = context.packageManager.queryIntentActivities(generic, 0)
                    if (resolved.isEmpty()) {
                        return@withContext OvpnLaunchResult.NeedsOpenVpnApp(savedLabel)
                    }
                    withContext(Dispatchers.Main) {
                        context.startActivity(Intent.createChooser(generic, "Import into OpenVPN").apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                    return@withContext OvpnLaunchResult.Launched("OpenVPN handler", savedLabel)
                }

                val targetIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, "application/x-openvpn-profile")
                    setPackage(openVpnPkg)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val label = if (openVpnPkg == "de.blinkt.openvpn") "OpenVPN for Android" else "OpenVPN Connect"
                withContext(Dispatchers.Main) {
                    runCatching {
                        context.startActivity(targetIntent)
                    }.onFailure {
                        val fallback = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(contentUri, "application/x-openvpn-profile")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(Intent.createChooser(fallback, "Open .ovpn profile").apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
                OvpnLaunchResult.Launched(label, savedLabel)
            }.getOrElse { err ->
                OvpnLaunchResult.Failed(err.message ?: "Failed to decode .ovpn config")
            }
        }

    private fun saveToDownloads(context: Context, fileName: String, bytes: ByteArray): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/x-openvpn-profile")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DayVBrowser")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    return "Downloads/DayVBrowser/$fileName"
                }
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DayVBrowser").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        return file.name
    }
}

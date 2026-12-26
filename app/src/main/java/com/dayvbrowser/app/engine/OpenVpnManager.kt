package com.dayvbrowser.app.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import de.blinkt.openvpn.VpnProfile
import de.blinkt.openvpn.core.ConfigParser
import de.blinkt.openvpn.core.ConnectionStatus
import de.blinkt.openvpn.core.LogItem
import de.blinkt.openvpn.core.OpenVPNService
import de.blinkt.openvpn.core.ProfileManager
import de.blinkt.openvpn.core.VpnStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class OvpnState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class OpenVpnProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val configText: String,
    val username: String = "",
    val password: String = "",
    val remoteHint: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

object OpenVpnManager : VpnStatus.StateListener, VpnStatus.ByteCountListener, VpnStatus.LogListener {
    private const val PREFS_NAME = "day_browser_vpn"
    private const val KEY_OVPN_PROFILES = "ovpn_profiles_json"
    private const val KEY_USE_OVPN3 = "ovpn_use_v3"
    private const val KEY_LAST_LABEL = "ovpn_last_label"
    private const val KEY_LAST_IP = "ovpn_last_ip"
    private const val KEY_LAST_CONFIG = "ovpn_last_config"
    private const val KEY_LAST_USER = "ovpn_last_user"
    private const val KEY_LAST_PASS = "ovpn_last_pass"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _profiles = MutableStateFlow<List<OpenVpnProfile>>(emptyList())
    val profiles: StateFlow<List<OpenVpnProfile>> = _profiles.asStateFlow()

    private val _state = MutableStateFlow(OvpnState.DISCONNECTED)
    val state: StateFlow<OvpnState> = _state.asStateFlow()

    private val _statusText = MutableStateFlow("Disconnected")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _activeName = MutableStateFlow("")
    val activeName: StateFlow<String> = _activeName.asStateFlow()

    private val _activeIp = MutableStateFlow("")
    val activeIp: StateFlow<String> = _activeIp.asStateFlow()

    private val _trafficBytes = MutableStateFlow(0L to 0L) // rx to tx
    val trafficBytes: StateFlow<Pair<Long, Long>> = _trafficBytes.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    private val _recentLog = MutableStateFlow("")
    val recentLog: StateFlow<String> = _recentLog.asStateFlow()

    private val _logLines = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _logLines.asStateFlow()

    private val _useOpenVpn3 = MutableStateFlow(false)
    val useOpenVpn3: StateFlow<Boolean> = _useOpenVpn3.asStateFlow()

    private var appContextRef: Context? = null
    private var listenersAttached = false
    private var loaded = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        val appCtx = context.applicationContext
        appContextRef = appCtx
        ensureNotificationChannels(appCtx)
        if (!listenersAttached) {
            listenersAttached = true
            runCatching {
                VpnStatus.addStateListener(this)
                VpnStatus.addByteCountListener(this)
                VpnStatus.addLogListener(this)
            }
        }
        if (!loaded) {
            loaded = true
            val p = prefs(appCtx)
            _profiles.value = loadProfiles(appCtx)
            _useOpenVpn3.value = p.getBoolean(KEY_USE_OVPN3, false)
        }
    }

    fun clearLogs() {
        _logLines.value = emptyList()
    }

    /**
     * Critical fix: embedded OpenVPNService calls startForeground() on these two channels
     * without creating them first, which crashes Android 8-16 unless created beforehand.
     */
    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            val statusChannel = NotificationChannel(
                OpenVPNService.NOTIFICATION_CHANNEL_NEWSTATUS_ID,
                "Day VBrowser VPN Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live OpenVPN connection status"
                setShowBadge(false)
            }
            val bgChannel = NotificationChannel(
                OpenVPNService.NOTIFICATION_CHANNEL_BG_ID,
                "Day VBrowser VPN Background",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Background OpenVPN service channel"
                setShowBadge(false)
            }
            nm.createNotificationChannel(statusChannel)
            nm.createNotificationChannel(bgChannel)
        }
    }

    fun setUseOpenVpn3(context: Context, enabled: Boolean) {
        _useOpenVpn3.value = enabled
        prefs(context).edit().putBoolean(KEY_USE_OVPN3, enabled).apply()
    }

    fun prepareVpn(context: Context): Intent? {
        return runCatching { VpnService.prepare(context) }.getOrNull()
    }

    fun clearError() {
        _lastError.value = ""
    }

    fun addProfile(
        context: Context,
        rawName: String,
        rawConfig: String,
        username: String = "",
        password: String = ""
    ): Result<OpenVpnProfile> {
        ensureLoaded(context)
        val cleaned = sanitizeOvpnConfig(rawConfig)
        if (!cleaned.contains("remote ", ignoreCase = true) || cleaned.length < 40) {
            return Result.failure(IllegalArgumentException("Invalid .ovpn config (missing remote directive)"))
        }
        val remote = extractRemote(cleaned)
        val displayName = rawName.trim().removeSuffix(".ovpn").ifBlank {
            remote.substringBefore(' ').ifBlank { "OpenVPN Profile" }
        }.take(40)
        val profile = OpenVpnProfile(
            name = displayName,
            configText = cleaned,
            username = username.trim(),
            password = password,
            remoteHint = remote
        )
        val updated = listOf(profile) + _profiles.value
        _profiles.value = updated
        saveProfiles(context, updated)
        return Result.success(profile)
    }

    fun removeProfile(context: Context, profileId: String) {
        ensureLoaded(context)
        val updated = _profiles.value.filterNot { it.id == profileId }
        _profiles.value = updated
        saveProfiles(context, updated)
    }

    fun connectRaw(
        context: Context,
        configText: String,
        displayName: String,
        serverIp: String = "",
        username: String = "",
        password: String = "",
        onDone: (Result<Unit>) -> Unit = {}
    ) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        ensureNotificationChannels(appCtx)

        _lastError.value = ""
        _logLines.value = listOf("Starting $displayName${if (serverIp.isNotBlank()) " ($serverIp)" else ""}…")
        _recentLog.value = "Preparing OpenVPN tunnel…"
        _activeName.value = displayName
        _activeIp.value = serverIp
        _state.value = OvpnState.CONNECTING
        _statusText.value = "Connecting…"

        // Save last-used target for Home screen 1-tap reconnect
        prefs(appCtx).edit()
            .putString(KEY_LAST_LABEL, displayName)
            .putString(KEY_LAST_IP, serverIp)
            .putString(KEY_LAST_CONFIG, configText)
            .putString(KEY_LAST_USER, username)
            .putString(KEY_LAST_PASS, password)
            .apply()

        scope.launch {
            // Only one Android VpnService can run at a time: disconnect WireGuard first if up.
            if (WireGuardManager.tunnelState.value == com.wireguard.android.backend.Tunnel.State.UP) {
                runCatching { WireGuardManager.disconnectSync(appCtx) }
            }
            val result = runCatching {
                var sanitized = sanitizeOvpnConfig(configText)
                val hasAuthUserPass = sanitized.lineSequence().any {
                    it.trim().startsWith("auth-user-pass", ignoreCase = true)
                }
                // CRITICAL VPNGATE FIX:
                // VPNGate's raw .ovpn omits `auth-user-pass`, so OpenVPN sent auth_user_pass_file=[UNDEF]
                // and SoftEther replied AUTH_FAILED right after PUSH_REQUEST. Adding `auth-user-pass`
                // makes ConfigParser select TYPE_USERPASS_CERTIFICATES and send `vpn` / `vpn`.
                if (username.isNotBlank() && !hasAuthUserPass) {
                    sanitized = "auth-user-pass\n$sanitized"
                }
                val cp = ConfigParser()
                cp.parseConfig(java.io.StringReader(sanitized))
                val vp = cp.convertProfile()
                vp.mName = displayName
                // VPNGate / SoftEther legacy OpenSSL 3 compatibility:
                if (sanitized.contains("AES-128-CBC", ignoreCase = true) ||
                    sanitized.contains("auth SHA1", ignoreCase = true)
                ) {
                    vp.mUseLegacyProvider = true
                    if (vp.mTlSCertProfile.isNullOrBlank()) vp.mTlSCertProfile = "insecure"
                    if (vp.mCompatMode == 0) vp.mCompatMode = 20400
                    if (vp.mDataCiphers.isNullOrBlank()) vp.mDataCiphers = "AES-128-CBC"
                    if (vp.mCipher.isNullOrBlank()) vp.mCipher = "AES-128-CBC"
                }
                val checkRes = vp.checkProfile(appCtx, _useOpenVpn3.value)
                if (checkRes != de.blinkt.openvpn.R.string.no_error_found) {
                    error(appCtx.getString(checkRes))
                }
                vp.mProfileCreator = appCtx.packageName
                if (username.isNotBlank()) vp.mUsername = username
                if (password.isNotBlank()) vp.mPassword = password
                VpnProfile.mDoUseOpenVPN3 = _useOpenVpn3.value
                ProfileManager.setTemporaryProfile(appCtx, vp)

                // CRITICAL FIX for Android 8-16: FleetVPN's OpenVPNService.showNotification() skips
                // startForeground() until LEVEL_CONNECTED. Calling startService() on Main while our
                // app is foreground avoids ForegroundServiceDidNotStartInTimeException, and the
                // service promotes itself to foreground automatically upon LEVEL_CONNECTED.
                withContext(Dispatchers.Main) {
                    val startIntent = vp.getStartServiceIntent(appCtx, "DayVBrowser", true)
                    appCtx.startService(startIntent)
                }
                Unit
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "Failed to start OpenVPN engine"
                _lastError.value = msg
                _recentLog.value = msg
                _state.value = OvpnState.ERROR
                _statusText.value = "Error"
            }
            withContext(Dispatchers.Main) { onDone(result) }
        }
    }

    fun connectLast(context: Context, onDone: (Result<Unit>) -> Unit = {}): Boolean {
        val p = prefs(context)
        val cfg = p.getString(KEY_LAST_CONFIG, null) ?: return false
        val label = p.getString(KEY_LAST_LABEL, "VPNGate").orEmpty().ifBlank { "VPNGate" }
        val ip = p.getString(KEY_LAST_IP, "").orEmpty()
        val user = p.getString(KEY_LAST_USER, "vpn").orEmpty()
        val pass = p.getString(KEY_LAST_PASS, "vpn").orEmpty()
        connectRaw(context, cfg, label, ip, user, pass, onDone)
        return true
    }

    fun getLastLabel(context: Context): String = prefs(context).getString(KEY_LAST_LABEL, "").orEmpty()

    fun disconnect(context: Context) {
        val appCtx = context.applicationContext
        _lastError.value = ""
        runCatching {
            val stopIntent = Intent(appCtx, OpenVPNService::class.java).apply {
                action = OpenVPNService.DISCONNECT_VPN
            }
            appCtx.startService(stopIntent)
        }
        _state.value = OvpnState.DISCONNECTED
        _statusText.value = "Disconnected"
        _trafficBytes.value = 0L to 0L
        _recentLog.value = "Disconnected"
    }

    /**
     * Fixes the #1 reason VPNGate .ovpn configs fail on modern OpenVPN 2.5/2.6 engines:
     * - Normalizes line endings & strips BOM
     * - Removes Windows-only directives (block-outside-dns, register-dns, etc.)
     * - Ensures data-ciphers + data-ciphers-fallback explicitly include AES-128-CBC
     * - Preserves embedded <ca>, <cert>, <key>, <tls-auth>, <tls-crypt> blocks verbatim
     */
    fun sanitizeOvpnConfig(raw: String): String {
        val normalized = raw.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n")
        val out = ArrayList<String>()
        var inXmlBlock = false
        var hasDataCiphers = false
        var hasFallback = false
        var hasCipher = false
        var usesAes128Cbc = false
        var hasAuth = false
        var hasConnectTimeout = false
        var hasConnectRetryMax = false

        for (line in normalized.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("<") && !t.startsWith("</")) {
                inXmlBlock = true
                out.add(line)
                continue
            }
            if (t.startsWith("</")) {
                inXmlBlock = false
                out.add(line)
                continue
            }
            if (inXmlBlock) {
                out.add(line)
                continue
            }
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(";")) continue

            val low = t.lowercase()
            // Strip Windows/desktop-only or Android-hostile directives
            if (low.startsWith("block-outside-dns") ||
                low.startsWith("setenv opt block-outside-dns") ||
                low.startsWith("register-dns") ||
                low.startsWith("win-sys") ||
                low.startsWith("route-method") ||
                low.startsWith("route-delay") ||
                low.startsWith("mute-replay-warnings")
            ) {
                continue
            }
            if (low.startsWith("data-ciphers-fallback ")) {
                hasFallback = true
                out.add(t)
                continue
            }
            if (low.startsWith("data-ciphers ") || low.startsWith("ncp-ciphers ")) {
                hasDataCiphers = true
                // Preserve exact server-declared data-ciphers (e.g. AES-128-CBC for VPNGate SoftEther).
                // Overwriting with GCM-first breaks negotiation on older SoftEther relays!
                out.add("data-ciphers " + t.substringAfter(' ').trim())
                continue
            }
            if (low.startsWith("cipher ")) {
                hasCipher = true
                if (low.contains("aes-128-cbc")) usesAes128Cbc = true
                out.add(t)
                continue
            }
            if (low.startsWith("auth ")) {
                hasAuth = true
                out.add(t)
                continue
            }
            if (low.startsWith("connect-timeout ")) hasConnectTimeout = true
            if (low.startsWith("connect-retry-max ")) hasConnectRetryMax = true
            out.add(t)
        }

        // Only inject fallback data-ciphers when the original config omitted data-ciphers completely.
        if (!hasDataCiphers) {
            if (usesAes128Cbc) {
                out.add(0, "data-ciphers AES-128-CBC")
            } else {
                out.add(0, "data-ciphers AES-256-GCM:AES-128-GCM:CHACHA20-POLY1305:AES-128-CBC")
            }
        }
        if (!hasFallback && usesAes128Cbc) {
            out.add(0, "data-ciphers-fallback AES-128-CBC")
        }
        if (!hasAuth && usesAes128Cbc) {
            out.add(0, "auth SHA1")
        }
        if (!hasConnectTimeout) out.add(0, "connect-timeout 15")
        if (!hasConnectRetryMax) out.add(0, "connect-retry-max 2")

        return out.joinToString("\n")
    }

    private fun extractRemote(config: String): String {
        return config.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("remote ", ignoreCase = true) }
            ?.substringAfter(' ')
            ?.trim()
            .orEmpty()
    }

    override fun updateState(
        state: String?,
        logmessage: String?,
        localizedResId: Int,
        level: ConnectionStatus?,
        intent: Intent?
    ) {
        val st = state.orEmpty().uppercase()
        if (!logmessage.isNullOrBlank()) {
            _recentLog.value = logmessage.take(140)
        }
        when (st) {
            "CONNECTED" -> {
                _state.value = OvpnState.CONNECTED
                _statusText.value = "Connected"
                _lastError.value = ""
            }
            "WAIT", "WAIT_CONNECTION" -> {
                _state.value = OvpnState.CONNECTING
                _statusText.value = "Waiting for server…"
            }
            "AUTH", "GET_CONFIG", "ASSIGN_IP", "ADD_ROUTES", "CONNECTING", "RESOLVE", "TCP_CONNECT", "RECONNECTING" -> {
                _state.value = OvpnState.CONNECTING
                _statusText.value = when (st) {
                    "RESOLVE" -> "Resolving host…"
                    "TCP_CONNECT" -> "TCP handshake…"
                    "AUTH" -> "Authenticating…"
                    "GET_CONFIG" -> "Fetching config…"
                    "ASSIGN_IP" -> "Assigning IP…"
                    "RECONNECTING" -> "Reconnecting…"
                    else -> "Connecting…"
                }
            }
            "NONETWORK" -> {
                _state.value = OvpnState.ERROR
                _statusText.value = "No network"
                _lastError.value = "No active internet connection"
            }
            "AUTH_FAILED", "DENIED", "ERROR" -> {
                _state.value = OvpnState.ERROR
                _statusText.value = "Failed"
                _lastError.value = logmessage?.takeIf { it.isNotBlank() } ?: "Server rejected or unreachable ($st)"
            }
            "DISCONNECTED", "NOPROCESS", "EXITING" -> {
                if (_state.value != OvpnState.ERROR) {
                    _state.value = OvpnState.DISCONNECTED
                    _statusText.value = "Disconnected"
                }
                _trafficBytes.value = 0L to 0L
            }
        }
    }

    override fun setConnectedVPN(uuid: String?) {
        // Optional hook; we track active display name directly
    }

    override fun updateByteCount(inBytes: Long, outBytes: Long, diffIn: Long, diffOut: Long) {
        _trafficBytes.value = inBytes.coerceAtLeast(0L) to outBytes.coerceAtLeast(0L)
    }

    override fun newLog(logItem: LogItem?) {
        val ctx = appContextRef ?: return
        val msg = runCatching { logItem?.getString(ctx) }.getOrNull()?.trim().orEmpty()
        if (msg.isBlank()) return
        val short = msg.take(160)
        _recentLog.value = short
        val updated = (_logLines.value + short).takeLast(40)
        _logLines.value = updated
    }

    private fun loadProfiles(context: Context): List<OpenVpnProfile> {
        val raw = prefs(context).getString(KEY_OVPN_PROFILES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val cfg = o.optString("configText")
                if (cfg.isBlank()) null
                else OpenVpnProfile(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name").ifBlank { "OpenVPN Profile" },
                    configText = cfg,
                    username = o.optString("username"),
                    password = o.optString("password"),
                    remoteHint = o.optString("remoteHint"),
                    addedAt = o.optLong("addedAt")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveProfiles(context: Context, list: List<OpenVpnProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("configText", p.configText)
                    .put("username", p.username)
                    .put("password", p.password)
                    .put("remoteHint", p.remoteHint)
                    .put("addedAt", p.addedAt)
            )
        }
        prefs(context).edit().putString(KEY_OVPN_PROFILES, arr.toString()).apply()
    }
}

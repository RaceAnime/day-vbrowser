package com.dayvbrowser.app.engine

import android.content.Context
import android.content.Intent
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID

data class WireGuardProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val configText: String,
    val endpoint: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

object WireGuardManager {
    private const val PREFS_NAME = "day_browser_vpn"
    private const val KEY_PROFILES = "wg_profiles_json"
    private const val KEY_ACTIVE_ID = "wg_active_profile_id"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var backend: GoBackend? = null
    private var currentTunnel: DayWgTunnel? = null
    private var statsJob: Job? = null

    private val _profiles = MutableStateFlow<List<WireGuardProfile>>(emptyList())
    val profiles: StateFlow<List<WireGuardProfile>> = _profiles.asStateFlow()

    private val _tunnelState = MutableStateFlow(Tunnel.State.DOWN)
    val tunnelState: StateFlow<Tunnel.State> = _tunnelState.asStateFlow()

    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    private val _trafficBytes = MutableStateFlow(0L to 0L) // rx to tx
    val trafficBytes: StateFlow<Pair<Long, Long>> = _trafficBytes.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    private var loaded = false

    private class DayWgTunnel(
        private val tunnelName: String,
        private val onChange: (Tunnel.State) -> Unit
    ) : Tunnel {
        override fun getName(): String = tunnelName
        override fun onStateChange(newState: Tunnel.State) {
            onChange(newState)
        }
    }

    private fun getBackend(context: Context): GoBackend {
        return backend ?: synchronized(this) {
            backend ?: GoBackend(context.applicationContext).also { backend = it }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun ensureLoaded(context: Context) {
        if (!loaded) {
            loaded = true
            _profiles.value = loadProfiles(context)
        }
        syncRunningState(context)
    }

    fun syncRunningState(context: Context) {
        scope.launch {
            runCatching {
                val b = getBackend(context)
                val running = b.runningTunnelNames
                if (running.isNotEmpty()) {
                    val savedId = prefs(context).getString(KEY_ACTIVE_ID, null)
                    val matched = _profiles.value.firstOrNull {
                        it.id == savedId || sanitizeTunnelName(it.id) in running
                    }
                    if (matched != null) {
                        _activeProfileId.value = matched.id
                        _tunnelState.value = Tunnel.State.UP
                        if (currentTunnel?.name != sanitizeTunnelName(matched.id)) {
                            currentTunnel = makeTunnel(matched.id)
                        }
                        startStatsPolling(context)
                    }
                } else if (_tunnelState.value == Tunnel.State.UP && !_isBusy.value) {
                    _tunnelState.value = Tunnel.State.DOWN
                    _activeProfileId.value = null
                    _trafficBytes.value = 0L to 0L
                    stopStatsPolling()
                }
            }
        }
    }

    fun prepareVpn(context: Context): Intent? {
        return runCatching { GoBackend.VpnService.prepare(context) }.getOrNull()
    }

    fun clearError() {
        _lastError.value = ""
    }

    fun addProfile(context: Context, rawName: String, rawConfig: String): Result<WireGuardProfile> {
        ensureLoaded(context)
        val cleaned = rawConfig.trim()
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("Config is empty"))
        }
        return runCatching {
            // Validate strictly using WireGuard's official parser
            Config.parse(ByteArrayInputStream(cleaned.toByteArray(Charsets.UTF_8)))
            val ep = extractEndpoint(cleaned)
            val displayName = rawName.trim().removeSuffix(".conf").ifBlank {
                ep.substringBefore(':').ifBlank { "WireGuard Profile" }
            }.take(40)
            val profile = WireGuardProfile(
                name = displayName,
                configText = cleaned,
                endpoint = ep
            )
            val updated = listOf(profile) + _profiles.value
            _profiles.value = updated
            saveProfiles(context, updated)
            _lastError.value = ""
            profile
        }.onFailure { err ->
            _lastError.value = err.message ?: "Invalid WireGuard .conf format"
        }
    }

    fun removeProfile(context: Context, profileId: String) {
        ensureLoaded(context)
        if (_activeProfileId.value == profileId && _tunnelState.value == Tunnel.State.UP) {
            disconnect(context)
        }
        val updated = _profiles.value.filterNot { it.id == profileId }
        _profiles.value = updated
        saveProfiles(context, updated)
    }

    /**
     * Generates a fresh Curve25519 WireGuard keypair and ready-to-edit .conf template
     * so users can create configs directly inside Day VBrowser without external tools.
     */
    fun generateStarterTemplate(): Pair<String, String> {
        val kp = KeyPair()
        val pub = kp.publicKey.toBase64()
        val priv = kp.privateKey.toBase64()
        val conf = """
            [Interface]
            PrivateKey = $priv
            Address = 10.66.66.2/32
            DNS = 1.1.1.1, 1.0.0.1

            [Peer]
            # Share your PublicKey with your VPN server/router:
            # $pub
            PublicKey = REPLACE_WITH_SERVER_PUBLIC_KEY
            Endpoint = vpn.example.com:51820
            AllowedIPs = 0.0.0.0/0, ::/0
            PersistentKeepalive = 25
        """.trimIndent()
        return pub to conf
    }

    fun disconnectSync(context: Context) {
        runCatching {
            val b = getBackend(context)
            val tunnel = currentTunnel ?: _activeProfileId.value?.let { makeTunnel(it) }
            if (tunnel != null) {
                b.setState(tunnel, Tunnel.State.DOWN, null)
            }
            prefs(context).edit().remove(KEY_ACTIVE_ID).apply()
            _tunnelState.value = Tunnel.State.DOWN
            _activeProfileId.value = null
            _trafficBytes.value = 0L to 0L
            stopStatsPolling()
        }
    }

    fun connect(context: Context, profile: WireGuardProfile, onDone: (Result<Unit>) -> Unit = {}) {
        ensureLoaded(context)
        _isBusy.value = true
        _lastError.value = ""
        scope.launch {
            // Only one Android VpnService can run at a time: stop OpenVPN cleanly first.
            if (OpenVpnManager.state.value != OvpnState.DISCONNECTED) {
                withContext(Dispatchers.Main) { OpenVpnManager.disconnect(context) }
            }
            val result = runCatching {
                val b = getBackend(context)
                // Tear down previous tunnel cleanly if switching profiles
                val prevTunnel = currentTunnel
                if (prevTunnel != null && _tunnelState.value == Tunnel.State.UP) {
                    runCatching { b.setState(prevTunnel, Tunnel.State.DOWN, null) }
                }
                val config = Config.parse(ByteArrayInputStream(profile.configText.toByteArray(Charsets.UTF_8)))
                val tunnel = makeTunnel(profile.id)
                currentTunnel = tunnel
                b.setState(tunnel, Tunnel.State.UP, config)
                prefs(context).edit().putString(KEY_ACTIVE_ID, profile.id).apply()
                _activeProfileId.value = profile.id
                _tunnelState.value = Tunnel.State.UP
                startStatsPolling(context)
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "Failed to start WireGuard tunnel"
                _lastError.value = msg
                _tunnelState.value = Tunnel.State.DOWN
                _activeProfileId.value = null
                stopStatsPolling()
            }
            _isBusy.value = false
            withContext(Dispatchers.Main) { onDone(result) }
        }
    }

    fun disconnect(context: Context, onDone: (Result<Unit>) -> Unit = {}) {
        _isBusy.value = true
        _lastError.value = ""
        scope.launch {
            val result = runCatching {
                val b = getBackend(context)
                val tunnel = currentTunnel ?: _activeProfileId.value?.let { makeTunnel(it) }
                if (tunnel != null) {
                    b.setState(tunnel, Tunnel.State.DOWN, null)
                }
                prefs(context).edit().remove(KEY_ACTIVE_ID).apply()
                _tunnelState.value = Tunnel.State.DOWN
                _activeProfileId.value = null
                _trafficBytes.value = 0L to 0L
                stopStatsPolling()
            }.onFailure { err ->
                _lastError.value = err.message ?: "Failed to stop WireGuard tunnel"
            }
            _isBusy.value = false
            withContext(Dispatchers.Main) { onDone(result) }
        }
    }

    private fun makeTunnel(profileId: String): DayWgTunnel {
        return DayWgTunnel(sanitizeTunnelName(profileId)) { newState ->
            _tunnelState.value = newState
            if (newState == Tunnel.State.DOWN) {
                _trafficBytes.value = 0L to 0L
                stopStatsPolling()
            }
        }
    }

    private fun startStatsPolling(context: Context) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && _tunnelState.value == Tunnel.State.UP) {
                runCatching {
                    val t = currentTunnel ?: return@runCatching
                    val stats = getBackend(context).getStatistics(t)
                    _trafficBytes.value = stats.totalRx() to stats.totalTx()
                }
                delay(2000)
            }
        }
    }

    private fun stopStatsPolling() {
        statsJob?.cancel()
        statsJob = null
    }

    private fun sanitizeTunnelName(id: String): String {
        val clean = id.replace(Regex("[^A-Za-z0-9_=+.-]"), "")
        return ("day" + clean).take(15).ifBlank { "daywg0" }
    }

    private fun extractEndpoint(configText: String): String {
        return configText.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("Endpoint", ignoreCase = true) && it.contains('=') }
            ?.substringAfter('=')
            ?.trim()
            .orEmpty()
    }

    private fun loadProfiles(context: Context): List<WireGuardProfile> {
        val raw = prefs(context).getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val cfg = o.optString("configText")
                if (cfg.isBlank()) null
                else WireGuardProfile(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name").ifBlank { "WireGuard Profile" },
                    configText = cfg,
                    endpoint = o.optString("endpoint"),
                    addedAt = o.optLong("addedAt")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveProfiles(context: Context, list: List<WireGuardProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("configText", p.configText)
                    .put("endpoint", p.endpoint)
                    .put("addedAt", p.addedAt)
            )
        }
        prefs(context).edit().putString(KEY_PROFILES, arr.toString()).apply()
    }
}

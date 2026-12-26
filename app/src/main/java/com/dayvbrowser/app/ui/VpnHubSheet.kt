package com.dayvbrowser.app.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayvbrowser.app.engine.OpenVpnManager
import com.dayvbrowser.app.engine.OpenVpnProfile
import com.dayvbrowser.app.engine.OvpnState
import com.dayvbrowser.app.engine.VpnGateEngine
import com.dayvbrowser.app.engine.VpnGateServer
import com.dayvbrowser.app.engine.VpnGateSort
import com.dayvbrowser.app.engine.WireGuardManager
import com.dayvbrowser.app.engine.WireGuardProfile
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private sealed class PendingVpnAction {
    data class ConnectWireGuard(val profile: WireGuardProfile) : PendingVpnAction()
    data class ConnectOpenVpnServer(val server: VpnGateServer) : PendingVpnAction()
    data class ConnectOpenVpnProfile(val profile: OpenVpnProfile) : PendingVpnAction()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnHubSheet(
    palette: DayPalette,
    onDismiss: () -> Unit,
    onOpenShield: () -> Unit,
    onNavigateUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTab by remember { mutableIntStateOf(0) } // 0=VPNGate (1-tap), 1=OpenVPN, 2=WireGuard

    // OpenVPN state
    val ovpnState by OpenVpnManager.state.collectAsState()
    val ovpnStatusText by OpenVpnManager.statusText.collectAsState()
    val ovpnActiveName by OpenVpnManager.activeName.collectAsState()
    val ovpnActiveIp by OpenVpnManager.activeIp.collectAsState()
    val ovpnTraffic by OpenVpnManager.trafficBytes.collectAsState()
    val ovpnError by OpenVpnManager.lastError.collectAsState()
    val ovpnLog by OpenVpnManager.recentLog.collectAsState()
    val ovpnLogLines by OpenVpnManager.logLines.collectAsState()
    val ovpnProfiles by OpenVpnManager.profiles.collectAsState()
    val useOvpn3 by OpenVpnManager.useOpenVpn3.collectAsState()

    // WireGuard state
    val wgProfiles by WireGuardManager.profiles.collectAsState()
    val wgState by WireGuardManager.tunnelState.collectAsState()
    val wgActiveId by WireGuardManager.activeProfileId.collectAsState()
    val wgTraffic by WireGuardManager.trafficBytes.collectAsState()
    val wgBusy by WireGuardManager.isBusy.collectAsState()
    val wgError by WireGuardManager.lastError.collectAsState()

    val isWgUp = wgState == Tunnel.State.UP
    val isOvpnUp = ovpnState == OvpnState.CONNECTED
    val isOvpnBusy = ovpnState == OvpnState.CONNECTING
    val anyConnected = isWgUp || isOvpnUp

    var pendingAction by remember { mutableStateOf<PendingVpnAction?>(null) }

    // Dialog states
    var showPasteWgDialog by remember { mutableStateOf(false) }
    var wgTemplateInitial by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showPasteOvpnDialog by remember { mutableStateOf(false) }
    var showPasteCsvDialog by remember { mutableStateOf(false) }

    // VPNGate state (auto-loads bundled starter seed immediately on first launch!)
    var mirrorUrl by remember { mutableStateOf(VpnGateEngine.loadMirrorUrl(context)) }
    var servers by remember { mutableStateOf(VpnGateEngine.loadServersOrSeed(context)) }
    var cacheTime by remember { mutableStateOf(VpnGateEngine.loadCacheTime(context)) }
    var loadingServers by remember { mutableStateOf(false) }
    var vpnGateError by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(VpnGateSort.SPEED) }

    LaunchedEffect(Unit) {
        WireGuardManager.ensureLoaded(context)
        OpenVpnManager.ensureLoaded(context)
    }

    fun executeAction(action: PendingVpnAction) {
        when (action) {
            is PendingVpnAction.ConnectWireGuard -> {
                WireGuardManager.connect(context, action.profile) { res ->
                    res.onSuccess {
                        Toast.makeText(context, "WireGuard connected: ${action.profile.name}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "WireGuard failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
            is PendingVpnAction.ConnectOpenVpnServer -> {
                val s = action.server
                runCatching {
                    val cfg = s.decodeOvpn()
                    OpenVpnManager.connectRaw(
                        context = context,
                        configText = cfg,
                        displayName = "${s.flagEmoji} ${s.countryLong}",
                        serverIp = s.ip,
                        username = "vpn",
                        password = "vpn"
                    ) { res ->
                        res.onFailure { err ->
                            Toast.makeText(context, err.message ?: "OpenVPN failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }.onFailure { err ->
                    Toast.makeText(context, "Failed to decode .ovpn: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            is PendingVpnAction.ConnectOpenVpnProfile -> {
                val p = action.profile
                OpenVpnManager.connectRaw(
                    context = context,
                    configText = p.configText,
                    displayName = p.name,
                    serverIp = p.remoteHint,
                    username = p.username,
                    password = p.password
                ) { res ->
                    res.onFailure { err ->
                        Toast.makeText(context, err.message ?: "OpenVPN failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val action = pendingAction
        pendingAction = null
        if (result.resultCode == Activity.RESULT_OK && action != null) {
            executeAction(action)
        } else if (action != null) {
            Toast.makeText(context, "VPN permission is required to connect", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestConnect(action: PendingVpnAction) {
        val permIntent = when (action) {
            is PendingVpnAction.ConnectWireGuard -> WireGuardManager.prepareVpn(context)
            else -> OpenVpnManager.prepareVpn(context)
        }
        if (permIntent != null) {
            pendingAction = action
            vpnPermissionLauncher.launch(permIntent)
        } else {
            executeAction(action)
        }
    }

    val wgFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) { readTextFromUri(context, uri) }
                .onSuccess { (fileName, content) ->
                    WireGuardManager.addProfile(context, fileName, content)
                        .onSuccess { p -> Toast.makeText(context, "Imported ${p.name}", Toast.LENGTH_SHORT).show() }
                        .onFailure { e -> Toast.makeText(context, "Invalid .conf: ${e.message}", Toast.LENGTH_LONG).show() }
                }
                .onFailure { e -> Toast.makeText(context, "Read failed: ${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val ovpnFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) { readTextFromUri(context, uri) }
                .onSuccess { (fileName, content) ->
                    OpenVpnManager.addProfile(context, fileName, content)
                        .onSuccess { p -> Toast.makeText(context, "Imported ${p.name}", Toast.LENGTH_SHORT).show() }
                        .onFailure { e -> Toast.makeText(context, "Invalid .ovpn: ${e.message}", Toast.LENGTH_LONG).show() }
                }
                .onFailure { e -> Toast.makeText(context, "Read failed: ${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    val csvFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) { readTextFromUri(context, uri) }
                .onSuccess { (_, content) ->
                    VpnGateEngine.importCsv(context, content)
                        .onSuccess { list ->
                            servers = list
                            cacheTime = System.currentTimeMillis()
                            vpnGateError = ""
                            Toast.makeText(context, "Loaded ${list.size} servers", Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { e -> vpnGateError = e.message ?: "Invalid CSV" }
                }
                .onFailure { e -> vpnGateError = e.message ?: "Read failed" }
        }
    }

    fun fetchVpnGate() {
        if (loadingServers) return
        loadingServers = true
        vpnGateError = ""
        scope.launch {
            val res = VpnGateEngine.fetchServers(context, mirrorUrl)
            loadingServers = false
            res.onSuccess { list ->
                servers = list
                cacheTime = System.currentTimeMillis()
                Toast.makeText(context, "Updated ${list.size} live VPNGate relays", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                vpnGateError = err.message ?: "Failed to refresh mirrors"
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.VpnKey, null, tint = if (anyConnected) palette.success else palette.gold)
                    Text("Day VPN Hub", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = palette.ink)
                }
                val badgeText = when {
                    isOvpnUp -> "OVPN LIVE"
                    isWgUp -> "WG LIVE"
                    isOvpnBusy -> "CONNECTING"
                    else -> "BUILT-IN READY"
                }
                val badgeColor = when {
                    anyConnected -> palette.success
                    isOvpnBusy -> palette.gold
                    else -> palette.muted
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.7f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(badgeColor))
                        Text(badgeText, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = badgeColor)
                    }
                }
            }

            // Segmented Tabs
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("VPNGate 1-Tap", "OpenVPN", "WireGuard").forEachIndexed { idx, label ->
                    val sel = selectedTab == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { selectedTab = idx }
                    ) {
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) palette.gold else palette.muted,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp)
                        )
                    }
                }
            }

            when (selectedTab) {
                0 -> VpnGateNativeTab(
                    palette = palette,
                    ovpnState = ovpnState,
                    ovpnStatusText = ovpnStatusText,
                    ovpnActiveName = ovpnActiveName,
                    ovpnActiveIp = ovpnActiveIp,
                    ovpnTraffic = ovpnTraffic,
                    ovpnError = ovpnError,
                    ovpnLog = ovpnLog,
                    ovpnLogLines = ovpnLogLines,
                    servers = servers,
                    cacheTime = cacheTime,
                    mirrorUrl = mirrorUrl,
                    onMirrorChange = { mirrorUrl = it },
                    onFetch = { fetchVpnGate() },
                    onImportCsv = { csvFilePicker.launch(arrayOf("*/*")) },
                    onOpenPasteCsv = { showPasteCsvDialog = true },
                    loading = loadingServers,
                    errorText = vpnGateError,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    sortMode = sortMode,
                    onSortChange = { sortMode = it },
                    onConnectServer = { srv -> requestConnect(PendingVpnAction.ConnectOpenVpnServer(srv)) },
                    onDisconnect = { OpenVpnManager.disconnect(context) },
                    onCheckIp = {
                        onDismiss()
                        onNavigateUrl("https://ipinfo.io")
                    }
                )

                1 -> CustomOpenVpnTab(
                    palette = palette,
                    profiles = ovpnProfiles,
                    ovpnState = ovpnState,
                    ovpnActiveName = ovpnActiveName,
                    ovpnStatusText = ovpnStatusText,
                    ovpnTraffic = ovpnTraffic,
                    ovpnError = ovpnError,
                    useOpenVpn3 = useOvpn3,
                    onToggleOpenVpn3 = { OpenVpnManager.setUseOpenVpn3(context, it) },
                    onImportFile = { ovpnFilePicker.launch(arrayOf("*/*")) },
                    onOpenPaste = { showPasteOvpnDialog = true },
                    onConnect = { requestConnect(PendingVpnAction.ConnectOpenVpnProfile(it)) },
                    onDisconnect = { OpenVpnManager.disconnect(context) },
                    onDelete = { OpenVpnManager.removeProfile(context, it.id) },
                    onOpenShield = {
                        onDismiss()
                        onOpenShield()
                    }
                )

                2 -> WireGuardTabContent(
                    palette = palette,
                    profiles = wgProfiles,
                    activeProfileId = wgActiveId,
                    isUp = isWgUp,
                    isBusy = wgBusy,
                    trafficBytes = wgTraffic,
                    errorText = wgError,
                    onClearError = { WireGuardManager.clearError() },
                    onImportFile = { wgFilePicker.launch(arrayOf("*/*")) },
                    onOpenPaste = {
                        wgTemplateInitial = null
                        showPasteWgDialog = true
                    },
                    onGenerateTemplate = {
                        val (pub, conf) = WireGuardManager.generateStarterTemplate()
                        wgTemplateInitial = "Generated WG" to conf
                        showPasteWgDialog = true
                        Toast.makeText(context, "Generated Curve25519 keypair! PubKey in comment.", Toast.LENGTH_LONG).show()
                    },
                    onConnect = { requestConnect(PendingVpnAction.ConnectWireGuard(it)) },
                    onDisconnect = {
                        WireGuardManager.disconnect(context) {
                            Toast.makeText(context, "WireGuard disconnected", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = { WireGuardManager.removeProfile(context, it.id) },
                    onNavigateUrl = { url ->
                        onDismiss()
                        onNavigateUrl(url)
                    },
                    onOpenPreset = { presetName, template ->
                        wgTemplateInitial = presetName to template
                        showPasteWgDialog = true
                    }
                )
            }
        }
    }

    if (showPasteWgDialog) {
        PasteWireGuardDialog(
            palette = palette,
            initialName = wgTemplateInitial?.first.orEmpty(),
            initialConfig = wgTemplateInitial?.second.orEmpty(),
            onDismiss = {
                showPasteWgDialog = false
                wgTemplateInitial = null
            },
            onSave = { name, conf ->
                WireGuardManager.addProfile(context, name, conf)
                    .onSuccess { p ->
                        showPasteWgDialog = false
                        wgTemplateInitial = null
                        Toast.makeText(context, "Saved ${p.name}", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e -> Toast.makeText(context, "Invalid .conf: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        )
    }

    if (showPasteOvpnDialog) {
        PasteOpenVpnDialog(
            palette = palette,
            onDismiss = { showPasteOvpnDialog = false },
            onSave = { name, conf, user, pass ->
                OpenVpnManager.addProfile(context, name, conf, user, pass)
                    .onSuccess { p ->
                        showPasteOvpnDialog = false
                        Toast.makeText(context, "Saved ${p.name}", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e -> Toast.makeText(context, "Invalid .ovpn: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        )
    }

    if (showPasteCsvDialog) {
        PasteCsvDialog(
            palette = palette,
            onDismiss = { showPasteCsvDialog = false },
            onImport = { raw ->
                VpnGateEngine.importCsv(context, raw)
                    .onSuccess { list ->
                        servers = list
                        cacheTime = System.currentTimeMillis()
                        vpnGateError = ""
                        showPasteCsvDialog = false
                        Toast.makeText(context, "Loaded ${list.size} servers", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e -> Toast.makeText(context, e.message ?: "Invalid CSV", Toast.LENGTH_LONG).show() }
            }
        )
    }
}

@Composable
private fun VpnGateNativeTab(
    palette: DayPalette,
    ovpnState: OvpnState,
    ovpnStatusText: String,
    ovpnActiveName: String,
    ovpnActiveIp: String,
    ovpnTraffic: Pair<Long, Long>,
    ovpnError: String,
    ovpnLog: String,
    ovpnLogLines: List<String>,
    servers: List<VpnGateServer>,
    cacheTime: Long,
    mirrorUrl: String,
    onMirrorChange: (String) -> Unit,
    onFetch: () -> Unit,
    onImportCsv: () -> Unit,
    onOpenPasteCsv: () -> Unit,
    loading: Boolean,
    errorText: String,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sortMode: VpnGateSort,
    onSortChange: (VpnGateSort) -> Unit,
    onConnectServer: (VpnGateServer) -> Unit,
    onDisconnect: () -> Unit,
    onCheckIp: () -> Unit
) {
    val filtered = remember(servers, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) servers else servers.filter {
            it.countryLong.lowercase().contains(q) ||
                it.countryShort.lowercase().contains(q) ||
                it.ip.contains(q)
        }
        when (sortMode) {
            VpnGateSort.SPEED -> matched.sortedByDescending { it.speedBps }
            VpnGateSort.PING -> matched.sortedBy { it.pingMs }
            VpnGateSort.COUNTRY -> matched.sortedBy { it.countryLong }
        }
    }

    val isUp = ovpnState == OvpnState.CONNECTED
    val isBusy = ovpnState == OvpnState.CONNECTING
    var showLogs by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Active Connection Card
        if (isUp || isBusy || ovpnState == OvpnState.ERROR) {
            val accent = when (ovpnState) {
                OvpnState.CONNECTED -> palette.success
                OvpnState.ERROR -> palette.danger
                else -> palette.gold
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                ovpnActiveName.ifBlank { "OpenVPN" },
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "$ovpnStatusText${if (ovpnActiveIp.isNotBlank()) " · $ovpnActiveIp" else ""}",
                                fontSize = 11.sp,
                                color = accent,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (isBusy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, color = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.danger.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, palette.danger),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onDisconnect)
                        ) {
                            Text("Stop", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = palette.danger, modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                        }
                    }
                    if (isUp) {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("↓ ${formatBytes(ovpnTraffic.first)}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
                            Text("↑ ${formatBytes(ovpnTraffic.second)}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.gold)
                        }
                    }
                    if (ovpnError.isNotBlank()) {
                        Text(ovpnError, fontSize = 10.5.sp, color = palette.danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else if (isBusy && ovpnLog.isNotBlank()) {
                        Text(ovpnLog, fontSize = 10.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (showLogs) "Hide Log" else "View Log (${ovpnLogLines.size})",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.gold,
                            modifier = Modifier.clickable { showLogs = !showLogs }
                        )
                        if (ovpnState == OvpnState.ERROR || isBusy) {
                            Text(
                                "Try Next Server →",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.success,
                                modifier = Modifier.clickable {
                                    val pool = filtered.ifEmpty { servers }
                                    val idx = pool.indexOfFirst { it.ip == ovpnActiveIp }
                                    val next = pool.getOrNull((idx + 1) % pool.size.coerceAtLeast(1))
                                    next?.let(onConnectServer)
                                }
                            )
                        }
                    }
                    if (showLogs && ovpnLogLines.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.bg,
                            border = BorderStroke(0.5.dp, palette.border),
                            modifier = Modifier.fillMaxWidth().height(120.dp)
                        ) {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                                ovpnLogLines.takeLast(25).reversed().forEach { line ->
                                    Text(line, fontFamily = FontFamily.Monospace, fontSize = 9.5.sp, color = palette.ink, lineHeight = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Quick 1-Tap Action Row (prefers low-load, low-ping relays instead of maxed-out 200-user servers!)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.gold,
                modifier = Modifier
                    .weight(1.3f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = servers.isNotEmpty()) {
                        val lowLoad = servers.filter { it.numSessions in 1..110 && it.pingMs in 1..150 }
                        val best = (lowLoad.ifEmpty { servers }).minByOrNull { it.pingMs }
                            ?: servers.maxByOrNull { it.speedBps }
                        best?.let(onConnectServer)
                    }
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, null, tint = palette.onGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Quick Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onCheckIp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Public, null, tint = palette.gold, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Check IP", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.ink)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !loading, onClick = onFetch)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    if (loading) CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(16.dp))
                    else Icon(Icons.Rounded.Refresh, "Refresh", tint = palette.gold, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Compact info & honesty pill
        Text(
            "Built-in OpenVPN engine (zero external apps) · Auto-fixes VPNGate ciphers. Public volunteer relays: avoid for banking.",
            fontSize = 10.sp,
            color = palette.muted
        )

        if (errorText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.danger.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(errorText, fontSize = 10.5.sp, color = palette.danger, modifier = Modifier.padding(8.dp))
            }
        }

        // Search & Sort + CSV tools
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.size(18.dp)) },
            placeholder = { Text("Search country or IP…", fontSize = 12.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VpnGateSort.entries.forEach { m ->
                    val sel = sortMode == m
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onSortChange(m) }
                    ) {
                        Text(
                            m.label,
                            fontSize = 10.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) palette.gold else palette.muted,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onImportCsv)
                ) {
                    Text("+ CSV", fontSize = 10.5.sp, color = palette.ink, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onOpenPasteCsv)
                ) {
                    Text("Paste", fontSize = 10.5.sp, color = palette.ink, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                }
            }
            val stamp = if (cacheTime > 0L) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(cacheTime)) else "seed"
            Text("${filtered.size} · $stamp", fontSize = 10.sp, color = palette.muted)
        }

        // Server list (1-tap native connect!)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(filtered, key = { it.ip }) { srv ->
                val activeThis = ovpnActiveIp == srv.ip && (isUp || isBusy)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (activeThis) palette.success.copy(alpha = 0.12f) else palette.surfaceElevated,
                    border = BorderStroke(1.dp, if (activeThis) palette.success else palette.border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (activeThis) onDisconnect() else onConnectServer(srv)
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(srv.flagEmoji, fontSize = 24.sp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                srv.countryLong,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${srv.ip} · ${srv.numSessions} users · up ${srv.uptimeLabel}",
                                fontSize = 10.5.sp,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    String.format(Locale.US, "%.1f Mbps", srv.speedMbps),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.success
                                )
                                Text(
                                    if (srv.pingMs >= 9999) "ping —" else "${srv.pingMs} ms",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (srv.pingMs <= 80) palette.success else palette.gold
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (activeThis) palette.danger.copy(alpha = 0.16f) else palette.goldSoft,
                            border = BorderStroke(1.dp, if (activeThis) palette.danger else palette.gold)
                        ) {
                            Text(
                                when {
                                    activeThis && isUp -> "Stop"
                                    activeThis && isBusy -> "Cancel"
                                    else -> "Connect"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (activeThis) palette.danger else palette.gold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomOpenVpnTab(
    palette: DayPalette,
    profiles: List<OpenVpnProfile>,
    ovpnState: OvpnState,
    ovpnActiveName: String,
    ovpnStatusText: String,
    ovpnTraffic: Pair<Long, Long>,
    ovpnError: String,
    useOpenVpn3: Boolean,
    onToggleOpenVpn3: (Boolean) -> Unit,
    onImportFile: () -> Unit,
    onOpenPaste: () -> Unit,
    onConnect: (OpenVpnProfile) -> Unit,
    onDisconnect: () -> Unit,
    onDelete: (OpenVpnProfile) -> Unit,
    onOpenShield: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Engine Toggle Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Built-in OpenVPN Core", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(false to "OpenVPN 2.x (VPNGate)", true to "OpenVPN 3 (Modern)").forEach { (isV3, label) ->
                        val sel = useOpenVpn3 == isV3
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) palette.goldSoft else palette.surface,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { onToggleOpenVpn3(isV3) }
                        ) {
                            Text(
                                label,
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) palette.gold else palette.muted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Import / Paste buttons
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.gold,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onImportFile)
            ) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 11.dp)) {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.onGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .ovpn", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenPaste)
            ) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 11.dp)) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.gold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste .ovpn", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.gold)
                }
            }
        }

        if (ovpnError.isNotBlank()) {
            Surface(shape = RoundedCornerShape(10.dp), color = palette.danger.copy(alpha = 0.12f), border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
                Text(ovpnError, fontSize = 11.sp, color = palette.danger, modifier = Modifier.padding(10.dp))
            }
        }

        if (profiles.isEmpty()) {
            Surface(shape = RoundedCornerShape(14.dp), color = palette.goldSoft, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("No custom .ovpn profiles saved", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                    Text(
                        "Import any OpenVPN config (Proton VPN free, Windscribe, Hide.me, or your own server). It runs natively inside Day VBrowser — zero external apps required. Or switch to VPNGate 1-Tap for instant free relays!",
                        fontSize = 11.sp,
                        color = palette.muted
                    )
                }
            }
        } else {
            profiles.forEach { p ->
                val connected = ovpnActiveName == p.name && (ovpnState == OvpnState.CONNECTED || ovpnState == OvpnState.CONNECTING)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (connected) palette.success.copy(alpha = 0.1f) else palette.surfaceElevated,
                    border = BorderStroke(1.dp, if (connected) palette.success else palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (connected) "$ovpnStatusText · ↓${formatBytes(ovpnTraffic.first)} ↑${formatBytes(ovpnTraffic.second)}"
                                else p.remoteHint.ifBlank { "OpenVPN profile" },
                                fontSize = 11.sp,
                                color = if (connected) palette.success else palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (connected) palette.danger.copy(alpha = 0.15f) else palette.goldSoft,
                            border = BorderStroke(1.dp, if (connected) palette.danger else palette.gold),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                if (connected) onDisconnect() else onConnect(p)
                            }
                        ) {
                            Text(if (connected) "Stop" else "Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (connected) palette.danger else palette.gold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                        IconButton(onClick = { onDelete(p) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Delete, "Delete", tint = palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Shortcut to DoH & Proxy
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.surfaceElevated,
            border = BorderStroke(1.dp, palette.border),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenShield)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(12.dp)) {
                Icon(Icons.Rounded.Shield, null, tint = palette.gold)
                Column(modifier = Modifier.weight(1f)) {
                    Text("DNS-over-HTTPS & SOCKS5 Proxy", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = palette.ink)
                    Text("Pair with VPN to prevent DNS leaks", fontSize = 11.sp, color = palette.muted)
                }
            }
        }
    }
}

@Composable
private fun WireGuardTabContent(
    palette: DayPalette,
    profiles: List<WireGuardProfile>,
    activeProfileId: String?,
    isUp: Boolean,
    isBusy: Boolean,
    trafficBytes: Pair<Long, Long>,
    errorText: String,
    onClearError: () -> Unit,
    onImportFile: () -> Unit,
    onOpenPaste: () -> Unit,
    onGenerateTemplate: () -> Unit,
    onConnect: (WireGuardProfile) -> Unit,
    onDisconnect: () -> Unit,
    onDelete: (WireGuardProfile) -> Unit,
    onNavigateUrl: (String) -> Unit,
    onOpenPreset: (String, String) -> Unit
) {
    val activeProfile = profiles.firstOrNull { it.id == activeProfileId }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isUp) palette.success.copy(alpha = 0.12f) else palette.surfaceElevated,
            border = BorderStroke(1.dp, if (isUp) palette.success.copy(alpha = 0.6f) else palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isUp) (activeProfile?.name ?: "WireGuard Active") else "Built-in WireGuard Engine",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = palette.ink
                        )
                        Text(
                            if (isUp) (activeProfile?.endpoint?.ifBlank { "Tunnel encrypted" } ?: "Tunnel encrypted")
                            else "Native Curve25519 VpnService · Fastest battery-friendly protocol",
                            fontSize = 11.sp,
                            color = palette.muted
                        )
                    }
                    if (isBusy) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(22.dp))
                    } else if (isUp) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.danger.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, palette.danger),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onDisconnect)
                        ) {
                            Text("Stop", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.danger, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                    }
                }
                if (isUp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("↓ ${formatBytes(trafficBytes.first)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.success)
                        Text("↑ ${formatBytes(trafficBytes.second)}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.gold)
                    }
                }
            }
        }

        // Actions
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(shape = RoundedCornerShape(12.dp), color = palette.gold, modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onImportFile)) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.onGold, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Import", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.border), modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenPaste)) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.gold, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Paste", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.ink)
                }
            }
            Surface(shape = RoundedCornerShape(12.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.border), modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onGenerateTemplate)) {
                Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                    Icon(Icons.Rounded.Key, null, tint = palette.gold, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("New Key", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.ink)
                }
            }
        }

        if (errorText.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = palette.danger.copy(alpha = 0.12f), border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Icon(Icons.Rounded.Warning, null, tint = palette.danger, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(errorText, fontSize = 11.sp, color = palette.danger, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClearError, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, "Dismiss", tint = palette.danger, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        if (profiles.isEmpty()) {
            Surface(shape = RoundedCornerShape(14.dp), color = palette.goldSoft, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ready for any WireGuard .conf", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                    Text(
                        "Tap New Key to generate a real Curve25519 template inside Day VBrowser, or import your own .conf from Proton VPN (Free), Cloudflare WARP, Mullvad, or a VPS/router.",
                        fontSize = 11.sp,
                        color = palette.muted
                    )
                }
            }
        } else {
            Text("Saved Tunnels (${profiles.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.gold)
            profiles.forEach { profile ->
                val connected = isUp && activeProfileId == profile.id
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (connected) palette.success.copy(alpha = 0.1f) else palette.surfaceElevated,
                    border = BorderStroke(1.dp, if (connected) palette.success else palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(profile.endpoint.ifBlank { "WireGuard tunnel" }, fontSize = 11.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (connected) palette.danger.copy(alpha = 0.15f) else palette.goldSoft,
                            border = BorderStroke(1.dp, if (connected) palette.danger else palette.gold),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !isBusy) {
                                if (connected) onDisconnect() else onConnect(profile)
                            }
                        ) {
                            Text(if (connected) "Stop" else "Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (connected) palette.danger else palette.gold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
                        }
                        IconButton(onClick = { onDelete(profile) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Delete, "Delete", tint = palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Official Provider Config Presets & Quick Links (no account keys bundled)
        Text("Provider Config Templates & Official Portals", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.gold)
        Text(
            "Download your personal .conf / .ovpn from any official provider below, then tap Import to connect natively in 1 tap (account keys can't be pre-bundled).",
            fontSize = 10.5.sp,
            color = palette.muted
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                    onNavigateUrl("https://account.protonvpn.com/downloads")
                }
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Proton VPN Free", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink)
                    Text("Unlimited data · NL/JP/US", fontSize = 10.sp, color = palette.success)
                    Text("Open portal →", fontSize = 10.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                    val (_, tmpl) = WireGuardManager.generateStarterTemplate()
                    val warp = tmpl
                        .replace("10.66.66.2/32", "172.16.0.2/32")
                        .replace("vpn.example.com:51820", "engage.cloudflareclient.com:2408")
                        .replace("REPLACE_WITH_SERVER_PUBLIC_KEY", "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=")
                        .plus("\nMTU = 1280")
                    onOpenPreset("Cloudflare WARP", warp)
                }
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Cloudflare WARP", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink)
                    Text("Preset endpoint & MTU 1280", fontSize = 10.sp, color = palette.gold)
                    Text("Load template →", fontSize = 10.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                    onNavigateUrl("https://mullvad.net/en/account/wireguard-config")
                }
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Mullvad WireGuard", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink)
                    Text("Fast EU/US nodes", fontSize = 10.sp, color = palette.muted)
                    Text("Open portal →", fontSize = 10.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                    onNavigateUrl("https://windscribe.com/getconfig/wireguard")
                }
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Windscribe Config", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink)
                    Text("WireGuard & OpenVPN", fontSize = 10.sp, color = palette.muted)
                    Text("Open portal →", fontSize = 10.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PasteWireGuardDialog(
    palette: DayPalette,
    initialName: String = "",
    initialConfig: String = "",
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var configText by remember { mutableStateOf(initialConfig) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("WireGuard .conf Profile", color = palette.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Profile Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    label = { Text("[Interface] ... [Peer] ...") },
                    minLines = 6,
                    maxLines = 10,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, configText) }) { Text("Save", color = palette.gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.muted) } }
    )
}

@Composable
private fun PasteOpenVpnDialog(
    palette: DayPalette,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var configText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Paste OpenVPN (.ovpn)", color = palette.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Profile Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("User (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Pass (opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    label = { Text("client / dev tun / remote ...") },
                    minLines = 5,
                    maxLines = 9,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 10.5.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, configText, user, pass) }) { Text("Save", color = palette.gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.muted) } }
    )
}

@Composable
private fun PasteCsvDialog(
    palette: DayPalette,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var raw by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Paste VPNGate CSV", color = palette.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Paste raw output from vpngate.net/api/iphone/ or any mirror:", fontSize = 11.sp, color = palette.muted)
                OutlinedTextField(value = raw, onValueChange = { raw = it }, label = { Text("*vpn_servers ...") }, minLines = 6, maxLines = 10, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onImport(raw) }) { Text("Import", color = palette.gold, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.muted) } }
    )
}

private fun readTextFromUri(context: Context, uri: Uri): Result<Pair<String, String>> = runCatching {
    var name = "profile"
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) name = c.getString(0)?.takeIf { it.isNotBlank() } ?: "profile"
    }
    val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        ?: error("Unable to open file")
    name to text
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

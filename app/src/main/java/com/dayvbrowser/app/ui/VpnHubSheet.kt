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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInNew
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayvbrowser.app.engine.OvpnLaunchResult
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnHubSheet(
    palette: DayPalette,
    onDismiss: () -> Unit,
    onOpenShield: () -> Unit,
    onOpenExternalUrl: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTab by remember { mutableIntStateOf(0) } // 0=WireGuard, 1=VPNGate, 2=Info

    // WireGuard state
    val wgProfiles by WireGuardManager.profiles.collectAsState()
    val wgState by WireGuardManager.tunnelState.collectAsState()
    val wgActiveId by WireGuardManager.activeProfileId.collectAsState()
    val wgTraffic by WireGuardManager.trafficBytes.collectAsState()
    val wgBusy by WireGuardManager.isBusy.collectAsState()
    val wgError by WireGuardManager.lastError.collectAsState()
    val isWgUp = wgState == Tunnel.State.UP

    var pendingConnectProfile by remember { mutableStateOf<WireGuardProfile?>(null) }
    var showPasteWgDialog by remember { mutableStateOf(false) }

    // VPNGate state
    var mirrorUrl by remember { mutableStateOf(VpnGateEngine.loadMirrorUrl(context)) }
    var servers by remember { mutableStateOf(VpnGateEngine.loadCachedServers(context)) }
    var cacheTime by remember { mutableStateOf(VpnGateEngine.loadCacheTime(context)) }
    var loadingServers by remember { mutableStateOf(false) }
    var vpnGateError by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(VpnGateSort.SPEED) }
    var showPasteCsvDialog by remember { mutableStateOf(false) }
    var needsOpenVpnFile by remember { mutableStateOf<String?>(null) }
    var launchingServerIp by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        WireGuardManager.ensureLoaded(context)
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val profile = pendingConnectProfile
        pendingConnectProfile = null
        if (result.resultCode == Activity.RESULT_OK && profile != null) {
            WireGuardManager.connect(context, profile) { res ->
                res.onSuccess {
                    Toast.makeText(context, "WireGuard connected: ${profile.name}", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "WireGuard failed", Toast.LENGTH_LONG).show()
                }
            }
        } else if (profile != null) {
            Toast.makeText(context, "VPN permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    val wgFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) { readTextFromUri(context, uri) }
            read.onSuccess { (fileName, content) ->
                WireGuardManager.addProfile(context, fileName, content)
                    .onSuccess { p -> Toast.makeText(context, "Imported ${p.name}", Toast.LENGTH_SHORT).show() }
                    .onFailure { e -> Toast.makeText(context, "Invalid .conf: ${e.message}", Toast.LENGTH_LONG).show() }
            }.onFailure { e ->
                Toast.makeText(context, "Read failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val csvFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) { readTextFromUri(context, uri) }
            read.onSuccess { (_, content) ->
                VpnGateEngine.importCsv(context, content)
                    .onSuccess { list ->
                        servers = list
                        cacheTime = System.currentTimeMillis()
                        vpnGateError = ""
                        Toast.makeText(context, "Loaded ${list.size} VPNGate servers", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e ->
                        vpnGateError = e.message ?: "Invalid CSV"
                    }
            }.onFailure { e ->
                vpnGateError = e.message ?: "Could not read CSV file"
            }
        }
    }

    fun startWireGuard(profile: WireGuardProfile) {
        val permIntent = WireGuardManager.prepareVpn(context)
        if (permIntent != null) {
            pendingConnectProfile = profile
            vpnPermissionLauncher.launch(permIntent)
        } else {
            WireGuardManager.connect(context, profile) { res ->
                res.onSuccess {
                    Toast.makeText(context, "WireGuard connected: ${profile.name}", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "WireGuard failed", Toast.LENGTH_LONG).show()
                }
            }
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
                Toast.makeText(context, "Loaded ${list.size} live servers", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                vpnGateError = err.message ?: "Failed to fetch VPNGate servers"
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
                .fillMaxHeight(0.88f)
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
                    Icon(Icons.Rounded.VpnKey, null, tint = if (isWgUp) palette.success else palette.gold)
                    Text("Day VPN Hub", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = palette.ink)
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isWgUp) palette.success.copy(alpha = 0.16f) else palette.surfaceElevated,
                    border = BorderStroke(1.dp, if (isWgUp) palette.success else palette.border)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isWgUp) palette.success else palette.muted)
                        )
                        Text(
                            if (isWgUp) "WG ACTIVE" else "DISCONNECTED",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isWgUp) palette.success else palette.muted
                        )
                    }
                }
            }

            // Segmented Tabs
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf("WireGuard", "VPNGate", "Engines").forEachIndexed { idx, label ->
                    val sel = selectedTab == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedTab = idx }
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) palette.gold else palette.muted,
                            maxLines = 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 9.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            when (selectedTab) {
                0 -> WireGuardTabContent(
                    palette = palette,
                    profiles = wgProfiles,
                    activeProfileId = wgActiveId,
                    isUp = isWgUp,
                    isBusy = wgBusy,
                    trafficBytes = wgTraffic,
                    errorText = wgError,
                    onClearError = { WireGuardManager.clearError() },
                    onImportFile = { wgFilePicker.launch(arrayOf("*/*")) },
                    onOpenPaste = { showPasteWgDialog = true },
                    onConnect = { startWireGuard(it) },
                    onDisconnect = {
                        WireGuardManager.disconnect(context) {
                            Toast.makeText(context, "WireGuard disconnected", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = { WireGuardManager.removeProfile(context, it.id) }
                )

                1 -> VpnGateTabContent(
                    palette = palette,
                    mirrorUrl = mirrorUrl,
                    onMirrorChange = { mirrorUrl = it },
                    onFetch = { fetchVpnGate() },
                    onImportCsv = { csvFilePicker.launch(arrayOf("*/*")) },
                    onOpenPasteCsv = { showPasteCsvDialog = true },
                    loading = loadingServers,
                    errorText = vpnGateError,
                    servers = servers,
                    cacheTime = cacheTime,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    sortMode = sortMode,
                    onSortChange = { sortMode = it },
                    launchingIp = launchingServerIp,
                    onSelectServer = { srv ->
                        launchingServerIp = srv.ip
                        scope.launch {
                            val res = VpnGateEngine.saveAndLaunchOvpn(context, srv)
                            launchingServerIp = null
                            when (res) {
                                is OvpnLaunchResult.Launched -> {
                                    Toast.makeText(
                                        context,
                                        "Opening in ${res.appName} (saved ${res.savedFile})",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                                is OvpnLaunchResult.NeedsOpenVpnApp -> {
                                    needsOpenVpnFile = res.savedFile
                                }
                                is OvpnLaunchResult.Failed -> {
                                    Toast.makeText(context, res.error, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                )

                2 -> VpnEnginesInfoTab(
                    palette = palette,
                    onOpenShield = {
                        onDismiss()
                        onOpenShield()
                    }
                )
            }
        }
    }

    if (showPasteWgDialog) {
        PasteWireGuardDialog(
            palette = palette,
            onDismiss = { showPasteWgDialog = false },
            onSave = { name, conf ->
                WireGuardManager.addProfile(context, name, conf)
                    .onSuccess { p ->
                        showPasteWgDialog = false
                        Toast.makeText(context, "Saved ${p.name}", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e ->
                        Toast.makeText(context, "Invalid .conf: ${e.message}", Toast.LENGTH_LONG).show()
                    }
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
                        Toast.makeText(context, "Loaded ${list.size} VPNGate servers", Toast.LENGTH_SHORT).show()
                    }
                    .onFailure { e ->
                        Toast.makeText(context, e.message ?: "Invalid CSV", Toast.LENGTH_LONG).show()
                    }
            }
        )
    }

    needsOpenVpnFile?.let { savedFile ->
        AlertDialog(
            onDismissRequest = { needsOpenVpnFile = null },
            containerColor = palette.surface,
            title = { Text("OpenVPN App Needed", color = palette.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Saved profile to:\n$savedFile\n\nInstall the free, open-source OpenVPN for Android app to connect with 1 tap.",
                    color = palette.muted,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    needsOpenVpnFile = null
                    onOpenExternalUrl(VpnGateEngine.OPENVPN_PLAY_URL)
                }) { Text("Play Store", color = palette.gold, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        needsOpenVpnFile = null
                        onOpenExternalUrl(VpnGateEngine.OPENVPN_FDROID_URL)
                    }) { Text("F-Droid", color = palette.ink) }
                    TextButton(onClick = { needsOpenVpnFile = null }) { Text("Close", color = palette.muted) }
                }
            }
        )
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
    onConnect: (WireGuardProfile) -> Unit,
    onDisconnect: () -> Unit,
    onDelete: (WireGuardProfile) -> Unit
) {
    val activeProfile = profiles.firstOrNull { it.id == activeProfileId }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Active Tunnel Status Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isUp) palette.success.copy(alpha = 0.12f) else palette.surfaceElevated,
            border = BorderStroke(1.dp, if (isUp) palette.success.copy(alpha = 0.6f) else palette.border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isUp) (activeProfile?.name ?: "WireGuard Active") else "Built-in WireGuard Engine",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = palette.ink
                        )
                        Text(
                            if (isUp) (activeProfile?.endpoint?.ifBlank { "Tunnel encrypted" } ?: "Tunnel encrypted")
                            else "Native Android VpnService · Runs directly inside Day VBrowser",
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
                            Text(
                                "Disconnect",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.danger,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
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

        // Action Buttons
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.gold,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onImportFile)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.onGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import .conf", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpenPaste)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 11.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.gold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste .conf", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.gold)
                }
            }
        }

        if (errorText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.danger.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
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
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.goldSoft,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("No WireGuard profiles yet", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                    Text(
                        "Import or paste a free WireGuard .conf from Proton VPN (free tier), Cloudflare WARP, Mullvad, Oracle/AWS VPS, or your home router. Everything encrypts natively inside Day VBrowser.",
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(profile.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                profile.endpoint.ifBlank { "WireGuard tunnel" },
                                fontSize = 11.sp,
                                color = palette.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (connected) palette.danger.copy(alpha = 0.15f) else palette.goldSoft,
                            border = BorderStroke(1.dp, if (connected) palette.danger else palette.gold),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isBusy) {
                                    if (connected) onDisconnect() else onConnect(profile)
                                }
                        ) {
                            Text(
                                if (connected) "Stop" else "Connect",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (connected) palette.danger else palette.gold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                        IconButton(onClick = { onDelete(profile) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Delete, "Delete", tint = palette.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnGateTabContent(
    palette: DayPalette,
    mirrorUrl: String,
    onMirrorChange: (String) -> Unit,
    onFetch: () -> Unit,
    onImportCsv: () -> Unit,
    onOpenPasteCsv: () -> Unit,
    loading: Boolean,
    errorText: String,
    servers: List<VpnGateServer>,
    cacheTime: Long,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    sortMode: VpnGateSort,
    onSortChange: (VpnGateSort) -> Unit,
    launchingIp: String?,
    onSelectServer: (VpnGateServer) -> Unit
) {
    val filtered = remember(servers, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) servers else servers.filter {
            it.countryLong.lowercase().contains(q) ||
                it.countryShort.lowercase().contains(q) ||
                it.ip.contains(q) ||
                it.hostName.lowercase().contains(q)
        }
        when (sortMode) {
            VpnGateSort.SPEED -> matched.sortedByDescending { it.speedBps }
            VpnGateSort.PING -> matched.sortedBy { it.pingMs }
            VpnGateSort.COUNTRY -> matched.sortedBy { it.countryLong }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Honest volunteer relay notice
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.goldSoft,
            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Icon(Icons.Rounded.Warning, null, tint = palette.gold, modifier = Modifier.size(16.dp))
                Text(
                    "VPNGate servers are public volunteer relays — avoid for banking or sensitive logins. Tap any server to open its .ovpn in OpenVPN.",
                    fontSize = 10.5.sp,
                    color = palette.ink
                )
            }
        }

        // Mirror URL + Fetch
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = mirrorUrl,
                onValueChange = onMirrorChange,
                label = { Text("VPNGate CSV / Mirror URL", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.gold,
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !loading, onClick = onFetch)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                    if (loading) CircularProgressIndicator(strokeWidth = 2.dp, color = palette.onGold, modifier = Modifier.size(18.dp))
                    else Icon(Icons.Rounded.Refresh, "Fetch", tint = palette.onGold)
                }
            }
        }

        // Fallback import buttons (crucial when ISP blocks vpngate.net)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onImportCsv)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.gold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Import CSV", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpenPasteCsv)
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, null, tint = palette.gold, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Paste CSV", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
                }
            }
        }

        if (errorText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.danger.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(errorText, fontSize = 11.sp, color = palette.danger, modifier = Modifier.padding(10.dp))
            }
        }

        // Search & Sort row
        if (servers.isNotEmpty()) {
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
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                                fontSize = 11.sp,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                color = if (sel) palette.gold else palette.muted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                val stamp = if (cacheTime > 0L) {
                    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(cacheTime))
                } else ""
                Text("${filtered.size} servers${if (stamp.isNotBlank()) " · $stamp" else ""}", fontSize = 10.5.sp, color = palette.muted)
            }
        }

        // Server List
        if (filtered.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Public, null, tint = palette.muted, modifier = Modifier.size(34.dp))
                    Text(
                        if (servers.isEmpty()) "Tap Fetch to load VPNGate relays\n(or import a CSV if blocked by ISP)"
                        else "No servers match \"$searchQuery\"",
                        fontSize = 12.sp,
                        color = palette.muted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(filtered, key = { it.ip }) { srv ->
                    val busy = launchingIp == srv.ip
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = launchingIp == null) { onSelectServer(srv) }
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
                                    "${srv.ip} · ${srv.numSessions} sessions · up ${srv.uptimeLabel}",
                                    fontSize = 10.5.sp,
                                    color = palette.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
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
                            if (busy) {
                                CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(18.dp))
                            } else {
                                Icon(Icons.Rounded.OpenInNew, "Open in OpenVPN", tint = palette.gold, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VpnEnginesInfoTab(
    palette: DayPalette,
    onOpenShield: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        InfoRowCard(
            palette = palette,
            title = "1. WireGuard (Built-in)",
            badge = "NATIVE",
            body = "Runs directly inside Day VBrowser using the official wireguard-android VpnService engine (Apache 2.0). Modern ChaCha20 encryption, low battery drain, live Rx/Tx counters, and multi-profile switching."
        )
        InfoRowCard(
            palette = palette,
            title = "2. VPNGate Live Picker (OpenVPN Handoff)",
            badge = "1-TAP",
            body = "Parses live VPNGate CSV relays (or fallback mirrors / imported CSV), lets you sort by Speed, Ping, or Country, decodes the Base64 .ovpn profile, saves it to Downloads/DayVBrowser, and hands it straight to OpenVPN for Android or OpenVPN Connect."
        )
        InfoRowCard(
            palette = palette,
            title = "3. Why OpenVPN Uses Handoff",
            badge = "CLEAN",
            body = "Embedded OpenVPN (ics-openvpn) isn't published as a Maven AAR — bundling it requires compiling an OpenSSL/CMake NDK fork (+25 MB, GPLv2). Handing .ovpn files to OpenVPN for Android keeps Day VBrowser lean, safe, and easy to update."
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.goldSoft,
            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpenShield)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(14.dp)
            ) {
                Icon(Icons.Rounded.Shield, null, tint = palette.gold)
                Column(modifier = Modifier.weight(1f)) {
                    Text("DoH & Custom Proxy (SOCKS5 / Orbot)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.ink)
                    Text("Open Day Shield to configure Cloudflare/AdGuard/Quad9 DoH or local proxy routing.", fontSize = 11.sp, color = palette.muted)
                }
                Icon(Icons.Rounded.Info, null, tint = palette.gold, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun InfoRowCard(palette: DayPalette, title: String, badge: String, body: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.ink, modifier = Modifier.weight(1f))
                Surface(shape = RoundedCornerShape(6.dp), color = palette.goldSoft) {
                    Text(badge, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = palette.gold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Text(body, fontSize = 11.5.sp, color = palette.muted, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun PasteWireGuardDialog(
    palette: DayPalette,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var configText by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Paste WireGuard .conf", color = palette.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Profile Name (e.g. Proton NL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = configText,
                    onValueChange = { configText = it },
                    label = { Text("[Interface] ... [Peer] ...") },
                    minLines = 6,
                    maxLines = 10,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, configText) }) {
                Text("Save Profile", color = palette.gold, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.muted) }
        }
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
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    label = { Text("*vpn_servers ...") },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onImport(raw) }) {
                Text("Import", color = palette.gold, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = palette.muted) }
        }
    )
}

private fun readTextFromUri(context: Context, uri: Uri): Result<Pair<String, String>> = runCatching {
    var name = "profile"
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            name = c.getString(0)?.takeIf { it.isNotBlank() } ?: "profile"
        }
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

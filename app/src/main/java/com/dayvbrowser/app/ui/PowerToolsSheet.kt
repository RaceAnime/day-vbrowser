package com.dayvbrowser.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.dayvbrowser.app.engine.ArchiveExtractResult
import com.dayvbrowser.app.engine.ArchiveTool
import com.dayvbrowser.app.engine.FfmpegStudioEngine
import com.dayvbrowser.app.engine.LanShareServer
import com.dayvbrowser.app.engine.StudioOperation
import com.dayvbrowser.app.engine.StudioParams
import com.dayvbrowser.app.engine.StudioResult
import com.dayvbrowser.app.engine.VaultItem
import com.dayvbrowser.app.engine.VaultManager
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PowerToolsSheet(
    palette: DayPalette,
    initialTab: Int = 0,
    initialUri: Uri? = null,
    onDismiss: () -> Unit,
    onPlayMedia: (String, Uri) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember(initialTab, initialUri) { mutableIntStateOf(initialTab) } // 0=FFmpeg Studio, 1=Vault, 2=Wi-Fi Share, 3=Archive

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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Build, null, tint = palette.gold)
                Text("Power Tools", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = palette.ink)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("FFmpeg", "Vault", "Wi-Fi Share", "Archive").forEachIndexed { idx, label ->
                    val sel = tab == idx
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { tab = idx }
                    ) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = if (sel) palette.gold else palette.muted,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp)
                        )
                    }
                }
            }

            when (tab) {
                0 -> FfmpegStudioTab(palette = palette, initialUri = initialUri, onPlayMedia = onPlayMedia)
                1 -> VaultTab(palette = palette, onPlayMedia = onPlayMedia)
                2 -> LanShareTab(palette = palette)
                3 -> ArchiveExtractorTab(palette = palette)
            }
        }
    }
}

@Composable
private fun FfmpegStudioTab(
    palette: DayPalette,
    initialUri: Uri? = null,
    onPlayMedia: (String, Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pickedUri by remember(initialUri) { mutableStateOf(initialUri) }
    var pickedName by remember(initialUri) { mutableStateOf("") }
    var probeInfo by remember(initialUri) { mutableStateOf("") }
    var selectedOp by remember { mutableStateOf(StudioOperation.EXTRACT_MP3) }
    var startSecText by remember { mutableStateOf("0") }
    var endSecText by remember { mutableStateOf("10") }
    var gifDurText by remember { mutableStateOf("5") }
    var boostFactor by remember { mutableStateOf(1.75) }
    var running by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var lastResult by remember { mutableStateOf<StudioResult?>(null) }

    LaunchedEffect(initialUri) {
        if (initialUri != null) {
            pickedUri = initialUri
            pickedName = FfmpegStudioEngine.queryDisplayName(context, initialUri)
            probeInfo = "Inspecting media…"
            FfmpegStudioEngine.probeMedia(context, initialUri)
                .onSuccess { probeInfo = it }
                .onFailure { probeInfo = "Ready (no probe details)" }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        pickedUri = uri
        pickedName = FfmpegStudioEngine.queryDisplayName(context, uri)
        probeInfo = "Inspecting media…"
        errorMsg = ""
        lastResult = null
        scope.launch {
            FfmpegStudioEngine.probeMedia(context, uri)
                .onSuccess { probeInfo = it }
                .onFailure { probeInfo = "Ready (no probe details)" }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.goldSoft,
            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                picker.launch(arrayOf("video/*", "audio/*", "*/*"))
            }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(14.dp)
            ) {
                Icon(Icons.Rounded.Movie, null, tint = palette.gold, modifier = Modifier.size(26.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        pickedName.ifBlank { "Pick Video or Audio File" },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        probeInfo.ifBlank { "Tap to choose any MP4, TS, MKV, WEBM, MP3, or M4A" },
                        fontSize = 11.sp,
                        color = palette.muted
                    )
                }
                Icon(Icons.Rounded.FileOpen, null, tint = palette.gold)
            }
        }

        // Operation grid (2 per row)
        Text("Operation", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.gold)
        StudioOperation.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                pair.forEach { op ->
                    val sel = selectedOp == op
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { selectedOp = op }
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(op.label, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (sel) palette.gold else palette.ink)
                            Text(op.subtitle, fontSize = 10.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Context-sensitive parameters
        when (selectedOp) {
            StudioOperation.TRIM -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startSecText,
                    onValueChange = { startSecText = it },
                    label = { Text("Start (sec)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = endSecText,
                    onValueChange = { endSecText = it },
                    label = { Text("End (sec)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            StudioOperation.MAKE_GIF -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startSecText,
                    onValueChange = { startSecText = it },
                    label = { Text("Start (sec)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = gifDurText,
                    onValueChange = { gifDurText = it },
                    label = { Text("Length (1-20s)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            StudioOperation.SAVE_FRAME -> OutlinedTextField(
                value = startSecText,
                onValueChange = { startSecText = it },
                label = { Text("Frame Timestamp (sec)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            StudioOperation.BOOST_AUDIO -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.5 to "150%", 1.75 to "175%", 2.0 to "200%", 2.5 to "250%").forEach { (valNum, lbl) ->
                    val sel = boostFactor == valNum
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) palette.goldSoft else palette.surfaceElevated,
                        border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { boostFactor = valNum }
                    ) {
                        Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) palette.gold else palette.ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    }
                }
            }
            else -> {}
        }

        // Run button
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (pickedUri != null && !running) palette.gold else palette.surfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = pickedUri != null && !running) {
                    val uri = pickedUri ?: return@clickable
                    running = true
                    errorMsg = ""
                    lastResult = null
                    scope.launch {
                        val params = StudioParams(
                            startSec = startSecText.toDoubleOrNull() ?: 0.0,
                            endSec = endSecText.toDoubleOrNull() ?: 10.0,
                            gifDurationSec = gifDurText.toDoubleOrNull() ?: 5.0,
                            volumeMultiplier = boostFactor
                        )
                        FfmpegStudioEngine.runOperation(context, uri, selectedOp, params)
                            .onSuccess { res ->
                                lastResult = res
                                Toast.makeText(context, "Saved ${res.fileName}", Toast.LENGTH_LONG).show()
                            }
                            .onFailure { err -> errorMsg = err.message ?: "FFmpeg failed" }
                        running = false
                    }
                }
        ) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 13.dp)
            ) {
                if (running) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Processing with FFmpeg…", fontWeight = FontWeight.Bold, color = palette.gold)
                } else {
                    Text(
                        if (pickedUri == null) "Select a File First" else "Run ${selectedOp.label}",
                        fontWeight = FontWeight.Bold,
                        color = if (pickedUri != null) palette.onGold else palette.muted
                    )
                }
            }
        }

        if (errorMsg.isNotBlank()) {
            Surface(shape = RoundedCornerShape(10.dp), color = palette.danger.copy(alpha = 0.12f), border = BorderStroke(1.dp, palette.danger.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
                Text(errorMsg, fontSize = 11.sp, color = palette.danger, modifier = Modifier.padding(10.dp))
            }
        }

        lastResult?.let { res ->
            Surface(shape = RoundedCornerShape(14.dp), color = palette.success.copy(alpha = 0.12f), border = BorderStroke(1.dp, palette.success), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Done in ${String.format(Locale.US, "%.1f", res.elapsedMs / 1000.0)}s", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.success)
                    Text("${res.displayPath} (${formatSize(res.sizeBytes)})", fontSize = 11.sp, color = palette.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (res.savedUri != null && (res.mimeType.startsWith("video/") || res.mimeType.startsWith("audio/"))) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.success,
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                    onPlayMedia(res.fileName, res.savedUri)
                                }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                    Text("Play", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.Black)
                                }
                            }
                        }
                        if (res.savedUri != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = palette.surfaceElevated,
                                border = BorderStroke(1.dp, palette.border),
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                    runCatching {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = res.mimeType
                                            putExtra(Intent.EXTRA_STREAM, res.savedUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share output"))
                                    }
                                }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Icon(Icons.Rounded.Share, null, tint = palette.gold, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultTab(
    palette: DayPalette,
    onPlayMedia: (String, Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasPin by remember { mutableStateOf(VaultManager.hasPin(context)) }
    var unlocked by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var items by remember { mutableStateOf(if (unlocked) VaultManager.listItems(context) else emptyList()) }
    var errorMsg by remember { mutableStateOf("") }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            VaultManager.importFromUri(context, uri)
                .onSuccess {
                    items = VaultManager.listItems(context)
                    Toast.makeText(context, "Locked in Vault: ${it.originalName}", Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(context, it.message ?: "Import failed", Toast.LENGTH_LONG).show() }
        }
    }

    fun tryBiometric() {
        val activity = context as? FragmentActivity ?: return
        val bm = BiometricManager.from(context)
        if (bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(context, "Biometric unlock not available on this device", Toast.LENGTH_SHORT).show()
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked = true
                    items = VaultManager.listItems(context)
                    errorMsg = ""
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Vault")
            .setSubtitle("Verify to view hidden Day VBrowser files")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }

    if (!unlocked) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp)
        ) {
            Icon(Icons.Rounded.Lock, null, tint = palette.gold, modifier = Modifier.size(44.dp))
            Text(
                if (hasPin) "Private Vault Locked" else "Create Vault PIN",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = palette.ink
            )
            Text(
                "Files stored here live inside hidden app storage (.nomedia) and stay invisible to Gallery & file managers.",
                fontSize = 12.sp,
                color = palette.muted,
                textAlign = TextAlign.Center
            )
            OutlinedTextField(
                value = pinInput,
                onValueChange = { if (it.length <= 8) pinInput = it },
                label = { Text(if (hasPin) "Enter PIN" else "Set 4–8 digit PIN") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(0.75f)
            )
            if (errorMsg.isNotBlank()) {
                Text(errorMsg, fontSize = 12.sp, color = palette.danger)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.gold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                        if (!hasPin) {
                            if (VaultManager.setPin(context, pinInput)) {
                                hasPin = true
                                unlocked = true
                                items = VaultManager.listItems(context)
                                pinInput = ""
                                errorMsg = ""
                            } else {
                                errorMsg = "PIN must be at least 4 digits"
                            }
                        } else {
                            if (VaultManager.verifyPin(context, pinInput)) {
                                unlocked = true
                                items = VaultManager.listItems(context)
                                pinInput = ""
                                errorMsg = ""
                            } else {
                                errorMsg = "Incorrect PIN"
                            }
                        }
                    }
                ) {
                    Text(if (hasPin) "Unlock" else "Create & Unlock", fontWeight = FontWeight.Bold, color = palette.onGold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp))
                }
                if (hasPin) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { tryBiometric() }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Icon(Icons.Rounded.Fingerprint, null, tint = palette.gold, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Bio", fontWeight = FontWeight.Bold, color = palette.ink)
                        }
                    }
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.gold,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { importPicker.launch(arrayOf("*/*")) }
                ) {
                    Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
                        Icon(Icons.Rounded.Lock, null, tint = palette.onGold, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add File to Vault", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.onGold)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = palette.surfaceElevated,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                        unlocked = false
                        items = emptyList()
                    }
                ) {
                    Text("Lock Now", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }
            if (items.isEmpty()) {
                Text("Vault is empty. Add any file to hide it safely inside Day VBrowser.", fontSize = 12.sp, color = palette.muted, modifier = Modifier.padding(vertical = 20.dp))
            } else {
                items.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.surfaceElevated,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.originalName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatSize(item.sizeBytes), fontSize = 10.5.sp, color = palette.muted)
                            }
                            if (item.mimeType.startsWith("video/") || item.mimeType.startsWith("audio/")) {
                                IconButton(onClick = { onPlayMedia(item.originalName, VaultManager.getFileUri(context, item)) }) {
                                    Icon(Icons.Rounded.PlayArrow, "Play", tint = palette.gold)
                                }
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    VaultManager.restoreToDownloads(context, item)
                                        .onSuccess { Toast.makeText(context, "Restored to $it", Toast.LENGTH_SHORT).show() }
                                        .onFailure { Toast.makeText(context, it.message ?: "Failed", Toast.LENGTH_SHORT).show() }
                                }
                            }) {
                                Icon(Icons.Rounded.Download, "Restore", tint = palette.success)
                            }
                            IconButton(onClick = {
                                VaultManager.deleteItem(context, item)
                                items = VaultManager.listItems(context)
                            }) {
                                Icon(Icons.Rounded.Delete, "Delete", tint = palette.danger)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanShareTab(palette: DayPalette) {
    val context = LocalContext.current
    val isRunning by LanShareServer.isRunning.collectAsState()
    val url by LanShareServer.activeUrl.collectAsState()
    val fileName by LanShareServer.activeFileName.collectAsState()
    val servedCount by LanShareServer.servedCount.collectAsState()
    var errorMsg by remember { mutableStateOf("") }

    val qrBitmap = remember(url) {
        if (url.isNotBlank()) LanShareServer.generateQrBitmap(url, 480) else null
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        LanShareServer.startSharing(context, uri)
            .onSuccess { errorMsg = "" }
            .onFailure { errorMsg = it.message ?: "Failed to start share server" }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Rounded.Wifi, null, tint = if (isRunning) palette.success else palette.gold, modifier = Modifier.size(38.dp))
        Text("Local Wi-Fi File Share (QR)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.ink)
        Text(
            "Send any file directly to your phone, PC, or tablet on the same Wi-Fi / Hotspot — zero cloud, zero cables.",
            fontSize = 12.sp,
            color = palette.muted,
            textAlign = TextAlign.Center
        )

        if (!isRunning) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.gold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { picker.launch(arrayOf("*/*")) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.onGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Choose File to Share", fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceElevated,
                border = BorderStroke(1.dp, palette.success),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(fileName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (qrBitmap != null) {
                        Box(modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(8.dp)) {
                            Image(bitmap = qrBitmap.asImageBitmap(), contentDescription = "Share QR", modifier = Modifier.size(190.dp))
                        }
                    }
                    Text(url, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                    Text("Downloaded $servedCount time(s)", fontSize = 11.sp, color = palette.success)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.goldSoft,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("LAN Share URL", url))
                                Toast.makeText(context, "Copied URL", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Icon(Icons.Rounded.ContentCopy, null, tint = palette.gold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Copy URL", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.gold)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.danger.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, palette.danger),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { LanShareServer.stop() }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Icon(Icons.Rounded.Stop, null, tint = palette.danger, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop Server", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.danger)
                            }
                        }
                    }
                }
            }
        }
        if (errorMsg.isNotBlank()) {
            Text(errorMsg, fontSize = 12.sp, color = palette.danger)
        }
    }
}

@Composable
private fun ArchiveExtractorTab(palette: DayPalette) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<ArchiveExtractResult?>(null) }
    var errorMsg by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        running = true
        errorMsg = ""
        lastResult = null
        scope.launch {
            ArchiveTool.extract(context, uri)
                .onSuccess { lastResult = it }
                .onFailure { errorMsg = it.message ?: "Extraction failed" }
            running = false
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Rounded.Archive, null, tint = palette.gold, modifier = Modifier.size(40.dp))
        Text("Archive Extractor", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = palette.ink)
        Text(
            "Extract .zip, .tar, .tar.gz, .tgz, and .gz archives securely with Zip-Slip path protection.",
            fontSize = 12.sp,
            color = palette.muted,
            textAlign = TextAlign.Center
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.gold,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !running) { picker.launch(arrayOf("*/*")) }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                if (running) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = palette.onGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Extracting…", fontWeight = FontWeight.Bold, color = palette.onGold)
                } else {
                    Icon(Icons.Rounded.FileOpen, null, tint = palette.onGold, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pick Archive to Extract", fontWeight = FontWeight.Bold, color = palette.onGold)
                }
            }
        }
        if (errorMsg.isNotBlank()) {
            Text(errorMsg, fontSize = 12.sp, color = palette.danger, textAlign = TextAlign.Center)
        }
        lastResult?.let { res ->
            Surface(shape = RoundedCornerShape(14.dp), color = palette.success.copy(alpha = 0.12f), border = BorderStroke(1.dp, palette.success), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Extracted ${res.fileCount} files (${formatSize(res.totalBytes)})", fontWeight = FontWeight.Bold, color = palette.success)
                    Text("Saved to: ${res.outputDirLabel}", fontSize = 11.sp, color = palette.ink)
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

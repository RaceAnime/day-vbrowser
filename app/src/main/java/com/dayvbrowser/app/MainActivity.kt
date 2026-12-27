package com.dayvbrowser.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.dayvbrowser.app.data.BookmarkEntry
import com.dayvbrowser.app.data.BrowserSettings
import com.dayvbrowser.app.data.BrowserStore
import com.dayvbrowser.app.data.DohProvider
import com.dayvbrowser.app.data.HistoryEntry
import com.dayvbrowser.app.data.ProxyType
import com.dayvbrowser.app.data.SearchEngine
import com.dayvbrowser.app.engine.ArchiveTool
import com.dayvbrowser.app.engine.DayGeckoEngine
import com.dayvbrowser.app.engine.DownloadEngine
import com.dayvbrowser.app.engine.DownloadStatus
import com.dayvbrowser.app.engine.FfmpegStudioEngine
import com.dayvbrowser.app.engine.HlsProbe
import com.dayvbrowser.app.engine.LanShareServer
import com.dayvbrowser.app.engine.OpenVpnManager
import com.dayvbrowser.app.engine.OvpnState
import com.dayvbrowser.app.engine.StudioOperation
import com.dayvbrowser.app.engine.ThumbnailLoader
import com.dayvbrowser.app.engine.UpdateCheckResult
import com.dayvbrowser.app.engine.UpdateChecker
import com.dayvbrowser.app.engine.VaultManager
import com.dayvbrowser.app.engine.WireGuardManager
import com.dayvbrowser.app.ui.DayPalette
import com.dayvbrowser.app.ui.DayTheme
import com.dayvbrowser.app.ui.MediaPlayerDialog
import com.dayvbrowser.app.ui.PowerToolsSheet
import com.dayvbrowser.app.ui.VpnHubSheet
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse
import java.net.URLEncoder
import java.util.UUID

private const val HOME_URL = "about:blank"

private data class PlayingMediaItem(
    val title: String,
    val uri: Uri,
    val headers: Map<String, String> = emptyMap()
)

private data class ContextMenuTarget(
    val type: Int,
    val linkUri: String?,
    val srcUri: String?,
    val title: String?,
    val textContent: String?,
    val linkText: String?,
    val altText: String?,
    val pageUrl: String
)

private data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val session: GeckoSession,
    val isPrivate: Boolean = false,
    val desktopMode: Boolean = false,
    val url: String = HOME_URL,
    val title: String = "New Tab",
    val progress: Int = 0,
    val loading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false
)

private data class PopularAddon(
    val name: String,
    val desc: String,
    val pageUrl: String,
    val xpiUrl: String
)

private val POPULAR_ADDONS = listOf(
    PopularAddon(
        "uBlock Origin",
        "Best-in-class ad & tracker blocker",
        "https://addons.mozilla.org/en-US/android/addon/ublock-origin/",
        "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    ),
    PopularAddon(
        "Dark Reader",
        "Force elegant dark mode on any site",
        "https://addons.mozilla.org/en-US/android/addon/darkreader/",
        "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi"
    ),
    PopularAddon(
        "Privacy Badger",
        "Auto-blocks invisible trackers",
        "https://addons.mozilla.org/en-US/android/addon/privacy-badger17/",
        "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi"
    ),
    PopularAddon(
        "SponsorBlock",
        "Auto-skip sponsored video segments",
        "https://addons.mozilla.org/en-US/android/addon/sponsorblock/",
        "https://addons.mozilla.org/firefox/downloads/latest/sponsorblock/latest.xpi"
    ),
    PopularAddon(
        "Violentmonkey",
        "Run custom userscripts",
        "https://addons.mozilla.org/en-US/android/addon/violentmonkey/",
        "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi"
    )
)

private fun resolveInputToUrl(raw: String, engine: SearchEngine): String {
    val t = raw.trim()
    if (t.isEmpty()) return HOME_URL
    if (t.startsWith("http://", true) || t.startsWith("https://", true) || t.startsWith("about:", true)) return t
    if (!t.contains(" ") && t.contains(".") && !t.startsWith(".")) return "https://$t"
    return engine.searchUrl.format(URLEncoder.encode(t, "UTF-8"))
}

private fun hostLabel(url: String): String {
    if (url.isBlank() || url == HOME_URL) return ""
    return runCatching { Uri.parse(url).host?.removePrefix("www.") ?: url }.getOrDefault(url)
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}

private fun openDownloadedUri(context: Context, uri: Uri, mime: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Saved in Downloads/DayVBrowser", Toast.LENGTH_SHORT).show()
    }
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadEngine.init(applicationContext)
        val store = BrowserStore(this)
        val incomingUrl = extractIncomingUrl(intent)

        setContent {
            var settings by remember { mutableStateOf(store.loadSettings()) }
            var bookmarks by remember { mutableStateOf(store.loadBookmarks()) }
            var history by remember { mutableStateOf(store.loadHistory()) }

            LaunchedEffect(settings.darkMode) {
                val style = if (settings.darkMode) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            // Ask POST_NOTIFICATIONS politely on Android 13+
            val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            MaterialTheme(colorScheme = DayTheme.colorScheme(settings.darkMode)) {
                DayVBrowserRoot(
                    initialUrl = incomingUrl,
                    settings = settings,
                    palette = if (settings.darkMode) DayTheme.RoyalDark else DayTheme.SovereignLight,
                    bookmarks = bookmarks,
                    history = history,
                    onUpdateSettings = { next ->
                        settings = next
                        store.saveSettings(next)
                        DayGeckoEngine.applySettingsLive(this@MainActivity, next)
                    },
                    onSaveBookmarks = { next ->
                        bookmarks = next
                        store.saveBookmarks(next)
                    },
                    onAddHistory = { title, url ->
                        if (url.startsWith("http")) {
                            val updated = (listOf(HistoryEntry(title.ifBlank { hostLabel(url) }, url)) +
                                history.filterNot { it.url == url }).take(200)
                            history = updated
                            store.saveHistory(updated)
                        }
                    },
                    onClearHistory = {
                        history = emptyList()
                        store.saveHistory(emptyList())
                    }
                )
            }
        }
    }

    private fun extractIncomingUrl(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
            else -> null
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun DayVBrowserRoot(
    initialUrl: String?,
    settings: BrowserSettings,
    palette: DayPalette,
    bookmarks: List<BookmarkEntry>,
    history: List<HistoryEntry>,
    onUpdateSettings: (BrowserSettings) -> Unit,
    onSaveBookmarks: (List<BookmarkEntry>) -> Unit,
    onAddHistory: (String, String) -> Unit,
    onClearHistory: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val mediaList by DayGeckoEngine.mediaList.collectAsState()
    val sessionBlocked by DayGeckoEngine.blockedSessionCount.collectAsState()
    val installedAddons by DayGeckoEngine.addons.collectAsState()
    val addonMessage by DayGeckoEngine.addonMessage.collectAsState()
    val addonStatus by DayGeckoEngine.addonStatus.collectAsState()
    val pendingInstall by DayGeckoEngine.pendingInstall.collectAsState()
    val extractingStreams by DayGeckoEngine.extracting.collectAsState()
    val extractError by DayGeckoEngine.extractError.collectAsState()
    val downloads by DownloadEngine.tasks.collectAsState()
    var allowPrivateAddon by remember { mutableStateOf(true) }

    val tabs = remember { mutableStateListOf<BrowserTab>() }
    var activeTabId by remember { mutableStateOf("") }
    var addressInput by remember { mutableStateOf("") }
    var geckoViewRef by remember { mutableStateOf<GeckoView?>(null) }

    // Modal sheets
    var showTabs by remember { mutableStateOf(false) }
    var showMedia by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showAddons by remember { mutableStateOf(false) }
    var showShield by remember { mutableStateOf(false) }
    var showVpn by remember { mutableStateOf(false) }
    var showPowerTools by remember { mutableStateOf(false) }
    var powerToolsTab by remember { mutableIntStateOf(0) }
    var powerToolsInitialUri by remember { mutableStateOf<Uri?>(null) }
    var playingMedia by remember { mutableStateOf<PlayingMediaItem?>(null) }
    var busyToolTaskId by remember { mutableStateOf<String?>(null) }
    var showLibrary by remember { mutableStateOf(false) }
    val wgState by WireGuardManager.tunnelState.collectAsState()
    val ovpnState by OpenVpnManager.state.collectAsState()
    val ovpnActiveName by OpenVpnManager.activeName.collectAsState()
    val ovpnStatusText by OpenVpnManager.statusText.collectAsState()
    val isWgUp = wgState == Tunnel.State.UP
    val isOvpnUp = ovpnState == OvpnState.CONNECTED
    val isOvpnBusy = ovpnState == OvpnState.CONNECTING
    val anyVpnUp = isWgUp || isOvpnUp
    val vpnLabel = when {
        isOvpnUp -> "OpenVPN · ${ovpnActiveName.ifBlank { "Connected" }}"
        isWgUp -> "WireGuard · Encrypted"
        isOvpnBusy -> ovpnStatusText.ifBlank { "Connecting…" }
        else -> "VPN Off · Tap to connect"
    }
    LaunchedEffect(Unit) {
        WireGuardManager.ensureLoaded(context)
        OpenVpnManager.ensureLoaded(context)
        DownloadEngine.init(context)
        DayGeckoEngine.onBlobDownloaded = { savedName ->
            Toast.makeText(context, "Saved $savedName", Toast.LENGTH_SHORT).show()
            showDownloads = true
        }
    }
    var showSettings by remember { mutableStateOf(false) }
    var showAddDownloadDialog by remember { mutableStateOf(false) }
    var newDlUrl by remember { mutableStateOf("") }
    var libraryTab by remember { mutableIntStateOf(0) }
    var mediaFilterTab by remember { mutableIntStateOf(0) } // 0 = This Page, 1 = All
    var grabCategoryTab by remember { mutableIntStateOf(0) } // 0=All, 1=Media, 2=Files, 3=Images
    var contextTarget by remember { mutableStateOf<ContextMenuTarget?>(null) }

    // Update checker state
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateCheckResult?>(null) }

    // Proxy editor draft inside Shield sheet
    var proxyHostDraft by remember(settings.proxyHost) { mutableStateOf(settings.proxyHost) }
    var proxyPortDraft by remember(settings.proxyPort) { mutableStateOf(settings.proxyPort.toString()) }

    LaunchedEffect(addonMessage) {
        if (!addonMessage.isNullOrBlank()) {
            Toast.makeText(context, addonMessage, Toast.LENGTH_SHORT).show()
            DayGeckoEngine.clearAddonMessage()
        }
    }

    val xpiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) DayGeckoEngine.installAddonFromContentUri(context, uri)
    }

    fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) tabs[idx] = transform(tabs[idx])
    }

    fun createTab(startUrl: String = HOME_URL, isPrivate: Boolean = false, desktop: Boolean = false): BrowserTab {
        val session = DayGeckoEngine.createSession(isPrivate, desktop)
        val tabId = UUID.randomUUID().toString()
        val tab = BrowserTab(
            id = tabId,
            session = session,
            isPrivate = isPrivate,
            desktopMode = desktop,
            url = startUrl,
            title = if (startUrl == HOME_URL) "New Tab" else hostLabel(startUrl)
        )

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                s: GeckoSession,
                url: String?,
                perms: MutableList<org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                val safeUrl = url ?: HOME_URL
                updateTab(tabId) { it.copy(url = safeUrl) }
                if (activeTabId == tabId) {
                    addressInput = if (safeUrl == HOME_URL) "" else safeUrl
                }
                if (!isPrivate && safeUrl.startsWith("http")) {
                    val curTitle = tabs.firstOrNull { it.id == tabId }?.title.orEmpty()
                    onAddHistory(curTitle, safeUrl)
                }
                // Automatically extract ALL YouTube/SoundCloud/Bandcamp HD qualities BEFORE pressing Play!
                if (safeUrl.startsWith("http")) {
                    DayGeckoEngine.extractRichStreams(safeUrl, force = false)
                }
            }

            override fun onCanGoBack(s: GeckoSession, canGoBack: Boolean) {
                updateTab(tabId) { it.copy(canGoBack = canGoBack) }
            }

            override fun onCanGoForward(s: GeckoSession, canGoForward: Boolean) {
                updateTab(tabId) { it.copy(canGoForward = canGoForward) }
            }

            override fun onLoadRequest(
                s: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val u = request.uri
                // Intercept Firefox .xpi add-on install links directly!
                if (u.contains(".xpi", ignoreCase = true) && (u.startsWith("https://") || u.startsWith("http://"))) {
                    DayGeckoEngine.installAddonFromUri(u)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) {
                updateTab(tabId) { it.copy(loading = true, progress = 12) }
            }

            override fun onProgressChange(s: GeckoSession, progress: Int) {
                updateTab(tabId) { it.copy(progress = progress, loading = progress in 1..99) }
            }

            override fun onPageStop(s: GeckoSession, success: Boolean) {
                updateTab(tabId) { it.copy(loading = false, progress = 100) }
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(s: GeckoSession, title: String?) {
                val clean = title?.takeIf { it.isNotBlank() } ?: return
                updateTab(tabId) { it.copy(title = clean) }
            }

            override fun onContextMenu(
                s: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement
            ) {
                val pageUrl = tabs.firstOrNull { it.id == tabId }?.url.orEmpty()
                val link = element.linkUri?.takeIf { it.isNotBlank() }
                val src = element.srcUri?.takeIf { it.isNotBlank() }
                val txt = element.textContent?.takeIf { it.isNotBlank() }
                val lt = if (!link.isNullOrBlank()) txt else null
                // Open rich context sheet on ANY link, image, video, audio, or element
                contextTarget = ContextMenuTarget(
                    type = element.type,
                    linkUri = link,
                    srcUri = src,
                    title = element.title?.takeIf { it.isNotBlank() },
                    textContent = txt,
                    linkText = lt,
                    altText = element.altText?.takeIf { it.isNotBlank() },
                    pageUrl = pageUrl
                )
            }

            override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
                val dlUrl = response.uri
                if (dlUrl.contains(".xpi", ignoreCase = true) && dlUrl.startsWith("http")) {
                    DayGeckoEngine.installAddonFromUri(dlUrl)
                    return
                }
                val disp = response.headers.entries.firstOrNull { it.key.equals("Content-Disposition", true) }?.value
                val parsedName = DownloadEngine.parseContentDispositionFileName(disp)
                val mime = (response.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
                    ?: "application/octet-stream").substringBefore(';').trim()
                val contentLength = response.headers.entries.firstOrNull { it.key.equals("Content-Length", true) }
                    ?.value?.toLongOrNull() ?: -1L
                val referer = tabs.firstOrNull { it.id == tabId }?.url.orEmpty()

                if (dlUrl.startsWith("blob:", ignoreCase = true)) {
                    val blobHintName = DayGeckoEngine.popBlobName(dlUrl)
                    val blobSuggested = blobHintName ?: parsedName ?: "download_${System.currentTimeMillis() % 100000}"
                    val blobBody = response.body
                    if (blobBody != null) {
                        if (DownloadEngine.claimBlobUrl(dlUrl)) {
                            DownloadEngine.enqueueFromStream(
                                context = context,
                                url = dlUrl,
                                suggestedName = blobSuggested,
                                mimeType = mime,
                                bodyStream = blobBody,
                                totalBytes = contentLength,
                                referer = referer,
                                settings = settings
                            )
                            Toast.makeText(context, "Saving $blobSuggested…", Toast.LENGTH_SHORT).show()
                            showDownloads = true
                        } else {
                            runCatching { blobBody.close() }
                        }
                    } else {
                        // CSP-proof WebExtension FileReader bridge will deliver bytes momentarily!
                        Toast.makeText(context, "Saving $blobSuggested…", Toast.LENGTH_SHORT).show()
                    }
                    return
                }

                val suggested = parsedName
                    ?: dlUrl.substringBefore('?').substringBefore('#').substringAfterLast('/').takeIf { it.isNotBlank() && it.length <= 80 }
                    ?: "download.bin"

                if (dlUrl.startsWith("data:", ignoreCase = true)) {
                    DownloadEngine.saveDataUriDownload(context, dlUrl, suggested, settings)
                    Toast.makeText(context, "Saving $suggested…", Toast.LENGTH_SHORT).show()
                    showDownloads = true
                    return
                }

                // Prefer GeckoView's already-authenticated live response.body for files <= 50 MB
                // or unknown size (fixes one-time tokens, session cookies, .conf, .pdf, .html, etc.)
                val liveBody = response.body
                if (liveBody != null && (contentLength <= 0L || contentLength <= 50L * 1024L * 1024L)) {
                    DownloadEngine.enqueueFromStream(
                        context = context,
                        url = dlUrl,
                        suggestedName = suggested,
                        mimeType = mime,
                        bodyStream = liveBody,
                        totalBytes = contentLength,
                        referer = referer,
                        settings = settings
                    )
                    Toast.makeText(context, "Downloading $suggested…", Toast.LENGTH_SHORT).show()
                } else {
                    runCatching { liveBody?.close() }
                    DownloadEngine.enqueue(context, dlUrl, suggested, referer, mime, settings)
                    Toast.makeText(context, "Downloading with ${settings.downloadThreads}x threads…", Toast.LENGTH_SHORT).show()
                }
                showDownloads = true
            }
        }

        tabs.add(tab)
        activeTabId = tabId
        addressInput = if (startUrl == HOME_URL) "" else startUrl
        if (startUrl != HOME_URL) {
            session.loadUri(startUrl)
        }
        return tab
    }

    // Boot GeckoRuntime & initial tab once
    LaunchedEffect(Unit) {
        DayGeckoEngine.getOrCreateRuntime(context, settings) {
            onUpdateSettings(settings.copy(totalBlocked = settings.totalBlocked + 1L))
        }
        if (tabs.isEmpty()) {
            createTab(initialUrl ?: HOME_URL)
        }
    }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()

    // Attach active tab's GeckoSession to GeckoView whenever user switches tabs
    LaunchedEffect(activeTab?.id, geckoViewRef) {
        val gv = geckoViewRef ?: return@LaunchedEffect
        val tab = activeTab ?: return@LaunchedEffect
        if (gv.session !== tab.session) {
            gv.setSession(tab.session)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tabs.forEach { runCatching { it.session.close() } }
        }
    }

    fun navigate(input: String) {
        focusManager.clearFocus()
        val dest = resolveInputToUrl(input, settings.searchEngine)
        val tab = activeTab ?: createTab(dest)
        updateTab(tab.id) { it.copy(url = dest) }
        addressInput = if (dest == HOME_URL) "" else dest
        if (dest != HOME_URL) {
            tab.session.loadUri(dest)
        }
    }

    BackHandler(enabled = activeTab != null && activeTab.url != HOME_URL && activeTab.canGoBack) {
        activeTab?.session?.goBack()
    }

    val isHome = activeTab == null || activeTab.url == HOME_URL || activeTab.url.isBlank()
    val isBookmarked = activeTab != null && bookmarks.any { it.url == activeTab.url }
    val activeDlCount = downloads.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }

    Box(modifier = Modifier.fillMaxSize().background(palette.bgBrush).statusBarsPadding().navigationBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // === TOP ROYAL OMNIBOX BAR ===
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Shield / Blocker button with live count badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (settings.adBlockEnabled) palette.goldSoft else palette.surface)
                        .border(1.dp, if (settings.adBlockEnabled) palette.gold.copy(alpha = 0.6f) else palette.border, RoundedCornerShape(12.dp))
                        .clickable { showShield = true }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            Icons.Rounded.Shield,
                            "Day Shield",
                            tint = if (settings.adBlockEnabled) palette.gold else palette.muted,
                            modifier = Modifier.size(18.dp)
                        )
                        if (sessionBlocked > 0) {
                            Text(
                                if (sessionBlocked > 99) "99+" else "$sessionBlocked",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.gold
                            )
                        }
                    }
                }

                // 1-Tap VPN Hub button (emerald glow when OpenVPN or WireGuard is connected)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                anyVpnUp -> palette.success.copy(alpha = 0.2f)
                                isOvpnBusy -> palette.goldSoft
                                else -> palette.surface
                            }
                        )
                        .border(
                            1.dp,
                            when {
                                anyVpnUp -> palette.success
                                isOvpnBusy -> palette.gold
                                else -> palette.border
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { showVpn = true }
                        .padding(horizontal = 7.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(
                            Icons.Rounded.VpnKey,
                            "VPN Hub",
                            tint = if (anyVpnUp) palette.success else palette.gold,
                            modifier = Modifier.size(16.dp)
                        )
                        if (anyVpnUp) {
                            Text("ON", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = palette.success)
                        }
                    }
                }

                // Address / Search pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(palette.surface)
                        .border(1.dp, if (activeTab?.isPrivate == true) palette.shieldPurple else palette.border, RoundedCornerShape(21.dp))
                        .padding(horizontal = 12.dp)
                ) {
                    when {
                        activeTab?.isPrivate == true -> Icon(Icons.Rounded.VisibilityOff, null, tint = palette.shieldPurple, modifier = Modifier.size(15.dp))
                        activeTab?.url?.startsWith("https://") == true -> Icon(Icons.Rounded.Lock, null, tint = palette.success, modifier = Modifier.size(14.dp))
                        else -> Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(7.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (addressInput.isEmpty()) {
                            Text(
                                if (activeTab?.isPrivate == true) "Private search or URL…" else "Search or enter URL…",
                                color = palette.muted,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = addressInput,
                            onValueChange = { addressInput = it },
                            singleLine = true,
                            textStyle = TextStyle(color = palette.ink, fontSize = 13.sp),
                            cursorBrush = SolidColor(palette.gold),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { navigate(addressInput) }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (!isHome && activeTab != null) {
                        Icon(
                            if (activeTab.loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                            "Reload",
                            tint = palette.muted,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    if (activeTab.loading) activeTab.session.stop() else activeTab.session.reload()
                                }
                        )
                    }
                }

                // Media Grabber button — shows STRICTLY the active tab's count badge!
                val activePageUrl = activeTab?.url.orEmpty()
                val activeHost = hostLabel(activePageUrl)
                val tabMediaCount = if (activePageUrl.isBlank() || activePageUrl == HOME_URL) {
                    0
                } else {
                    mediaList.count { m ->
                        m.pageUrl == activePageUrl || (m.pageUrl.isNotBlank() && hostLabel(m.pageUrl) == activeHost && activePageUrl.contains(m.pageUrl.substringBefore('?').substringAfterLast('/')))
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (tabMediaCount > 0) palette.gold else palette.surface)
                        .border(1.dp, if (tabMediaCount > 0) palette.gold else palette.border, RoundedCornerShape(12.dp))
                        .clickable {
                            if (activePageUrl.startsWith("http")) {
                                DayGeckoEngine.rescanActivePage(activePageUrl)
                            }
                            mediaFilterTab = 0
                            showMedia = true
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            Icons.Rounded.VideoLibrary,
                            "Media Grabber",
                            tint = if (tabMediaCount > 0) palette.onGold else palette.muted,
                            modifier = Modifier.size(18.dp)
                        )
                        if (tabMediaCount > 0) {
                            Text(
                                if (tabMediaCount > 99) "99+" else "$tabMediaCount",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.onGold
                            )
                        }
                    }
                }

                // Tab switcher pill
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surface)
                        .border(1.5.dp, palette.gold.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .clickable { showTabs = true }
                ) {
                    Text(
                        "${tabs.size.coerceAtLeast(1)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.gold
                    )
                }
            }

            // Gold loading progress bar
            if (activeTab?.loading == true && activeTab.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeTab.progress / 100f },
                    color = palette.gold,
                    trackColor = palette.goldSoft,
                    modifier = Modifier.fillMaxWidth().height(2.5.dp)
                )
            }

            // === MAIN CONTENT (Home Start Page OR Live GeckoView) ===
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // Keep GeckoView mounted so switching back from Home is instant
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).also { gv ->
                            geckoViewRef = gv
                            activeTab?.session?.let { gv.setSession(it) }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isHome) {
                    DayHomeScreen(
                        palette = palette,
                        settings = settings,
                        bookmarks = bookmarks,
                        totalBlocked = settings.totalBlocked + sessionBlocked,
                        addonCount = installedAddons.size,
                        vpnConnected = anyVpnUp,
                        vpnConnecting = isOvpnBusy,
                        vpnStatusLabel = vpnLabel,
                        onOpenVpn = { showVpn = true },
                        onDisconnectVpn = {
                            if (isOvpnUp || isOvpnBusy) OpenVpnManager.disconnect(context)
                            if (isWgUp) WireGuardManager.disconnect(context)
                        },
                        onNavigate = { navigate(it) },
                        onOpenAddons = { showAddons = true },
                        onOpenShield = { showShield = true },
                        onOpenDownloads = { showDownloads = true }
                    )
                }
            }

            // === BOTTOM ERGONOMIC NAVIGATION BAR ===
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.surface)
                    .border(0.5.dp, palette.border)
                    .padding(vertical = 4.dp)
            ) {
                IconButton(
                    onClick = { activeTab?.session?.goBack() },
                    enabled = activeTab?.canGoBack == true
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack, "Back",
                        tint = if (activeTab?.canGoBack == true) palette.ink else palette.muted.copy(alpha = 0.4f)
                    )
                }
                IconButton(
                    onClick = { activeTab?.session?.goForward() },
                    enabled = activeTab?.canGoForward == true
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward, "Forward",
                        tint = if (activeTab?.canGoForward == true) palette.ink else palette.muted.copy(alpha = 0.4f)
                    )
                }
                IconButton(onClick = { navigate(HOME_URL) }) {
                    Icon(Icons.Rounded.Home, "Home", tint = if (isHome) palette.gold else palette.ink)
                }
                IconButton(onClick = { showDownloads = true }) {
                    Box {
                        Icon(
                            Icons.Rounded.Download, "Downloads",
                            tint = if (activeDlCount > 0) palette.gold else palette.ink
                        )
                        if (activeDlCount > 0) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(palette.gold)
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    powerToolsTab = 0
                    powerToolsInitialUri = null
                    showPowerTools = true
                }) {
                    Icon(Icons.Rounded.Build, "Power Tools", tint = palette.gold)
                }
                IconButton(onClick = {
                    DayGeckoEngine.refreshAddons()
                    showAddons = true
                }) {
                    Icon(Icons.Rounded.Extension, "Add-ons", tint = palette.ink)
                }
                IconButton(onClick = { showLibrary = true }) {
                    Icon(
                        if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        "Bookmarks & History",
                        tint = if (isBookmarked) palette.gold else palette.ink
                    )
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Rounded.Settings, "Settings", tint = palette.ink)
                }
            }
        }
    }

    // === TABS SHEET ===
    if (showTabs) {
        ModalBottomSheet(onDismissRequest = { showTabs = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Tabs (${tabs.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.ink)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            createTab(HOME_URL, isPrivate = true)
                            showTabs = false
                        }) {
                            Icon(Icons.Rounded.VisibilityOff, null, tint = palette.shieldPurple, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Private", color = palette.shieldPurple)
                        }
                        TextButton(onClick = {
                            createTab(HOME_URL, isPrivate = false)
                            showTabs = false
                        }) {
                            Icon(Icons.Rounded.Add, null, tint = palette.gold, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("New Tab", color = palette.gold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxHeight(0.5f)) {
                    items(tabs, key = { it.id }) { t ->
                        val sel = t.id == activeTabId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (sel) palette.goldSoft else palette.surfaceElevated)
                                .border(1.dp, if (sel) palette.gold else palette.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    activeTabId = t.id
                                    addressInput = if (t.url == HOME_URL) "" else t.url
                                    showTabs = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            if (t.isPrivate) Icon(Icons.Rounded.VisibilityOff, null, tint = palette.shieldPurple, modifier = Modifier.size(18.dp))
                            else Icon(Icons.Rounded.Home, null, tint = if (sel) palette.gold else palette.muted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(t.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(hostLabel(t.url).ifBlank { "Start Page" }, fontSize = 11.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (tabs.size > 1) {
                                IconButton(onClick = {
                                    val idx = tabs.indexOfFirst { it.id == t.id }
                                    if (idx >= 0) {
                                        runCatching { tabs[idx].session.close() }
                                        tabs.removeAt(idx)
                                        if (activeTabId == t.id) {
                                            activeTabId = tabs.lastOrNull()?.id.orEmpty()
                                        }
                                    }
                                }) {
                                    Icon(Icons.Rounded.Close, "Close tab", tint = palette.muted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // === MEDIA GRABBER SHEET (Strict per-tab isolation + thumbnails + HLS qualities + duration!) ===
    if (showMedia) {
        val curPageUrl = activeTab?.url.orEmpty()
        val curHost = hostLabel(curPageUrl)
        val pageMatches = if (curPageUrl.isBlank() || curPageUrl == HOME_URL) {
            emptyList()
        } else {
            mediaList.filter { m ->
                m.pageUrl == curPageUrl ||
                    (curHost.isNotBlank() && hostLabel(m.pageUrl) == curHost && m.pageUrl.substringBefore('?') == curPageUrl.substringBefore('?'))
            }
        }
        val baseList = if (mediaFilterTab == 0) pageMatches else mediaList
        val mediaOnlyCount = baseList.count { it.isStreamable }
        val fileOnlyCount = baseList.count { it.isFile }
        val imageOnlyCount = baseList.count { it.isImage }
        val displayedMedia = when (grabCategoryTab) {
            1 -> baseList.filter { it.isStreamable }
            2 -> baseList.filter { it.isFile }
            3 -> baseList.filter { it.isImage }
            else -> baseList
        }

        ModalBottomSheet(onDismissRequest = { showMedia = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VideoLibrary, null, tint = palette.gold)
                        Text("Grabber (${displayedMedia.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.ink)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (curPageUrl.startsWith("http")) {
                            TextButton(onClick = {
                                val fallback = activeTab?.title?.replace(Regex("[^A-Za-z0-9._ -]"), "")?.trim()?.take(42).orEmpty()
                                DownloadEngine.enqueue(
                                    context = context,
                                    url = curPageUrl,
                                    suggestedName = fallback,
                                    referer = curPageUrl,
                                    mimeType = "application/octet-stream",
                                    settings = settings,
                                    allowHtml = true
                                )
                                Toast.makeText(context, "Downloading current page / file…", Toast.LENGTH_SHORT).show()
                                showMedia = false
                                showDownloads = true
                            }) {
                                Text("Save Page", color = palette.success, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = {
                            if (curPageUrl.startsWith("http")) {
                                DayGeckoEngine.rescanActivePage(curPageUrl)
                                Toast.makeText(context, "Scanning videos, files & images…", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Open a webpage first", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Text("Rescan", color = palette.gold, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        if (baseList.isNotEmpty()) {
                            TextButton(onClick = {
                                if (mediaFilterTab == 0) DayGeckoEngine.clearForPage(curPageUrl)
                                else DayGeckoEngine.clearGrabbedMedia()
                            }) {
                                Text("Clear", color = palette.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    listOf("This Tab (${pageMatches.size})", "All Tabs (${mediaList.size})").forEachIndexed { idx, label ->
                        val sel = mediaFilterTab == idx
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) palette.goldSoft else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { mediaFilterTab = idx }
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) palette.gold else palette.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)
                ) {
                    listOf(
                        "All (${baseList.size})",
                        "Video/Audio ($mediaOnlyCount)",
                        "Files ($fileOnlyCount)",
                        "Images ($imageOnlyCount)"
                    ).forEachIndexed { idx, label ->
                        val sel = grabCategoryTab == idx
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) palette.gold else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { grabCategoryTab = idx }
                        ) {
                            Text(
                                label,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) palette.onGold else palette.muted,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                if (extractingStreams) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(bottom = 8.dp)
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(15.dp))
                        Text("Extracting 4K / 1080p / 720p / Audio qualities…", fontSize = 12.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                    }
                } else if (!extractError.isNullOrBlank()) {
                    Text(extractError!!, fontSize = 11.sp, color = palette.danger, modifier = Modifier.padding(bottom = 6.dp))
                }
                Spacer(Modifier.height(4.dp))
                if (displayedMedia.isEmpty()) {
                    Text(
                        if (mediaFilterTab == 0) {
                            "No items detected in this category yet.\n\nDay VBrowser scans videos, audio, HLS, PDFs, APKs, ZIPs, docs, ebooks, configs & images automatically! Tap Rescan, Save Page, or long-press any link/image on the page."
                        } else {
                            "No items grabbed in any tab yet."
                        },
                        fontSize = 13.sp,
                        color = palette.muted,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxHeight(0.55f)) {
                        items(displayedMedia, key = { "${it.pageUrl}|${it.url}" }) { m ->
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceElevated)
                                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                    .padding(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    MediaThumbnail(
                                        url = m.thumbnailUrl,
                                        referer = m.referer.ifBlank { m.pageUrl },
                                        isAudio = m.isAudio,
                                        isImage = m.isImage,
                                        isFile = m.isFile,
                                        palette = palette
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(m.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val qTag = m.qualityLabel.ifBlank {
                                            when {
                                                m.isHls -> "HLS Master"
                                                m.isDash -> "DASH"
                                                m.isImage -> "Image"
                                                m.isFile -> "File"
                                                m.isAudio -> "Audio"
                                                else -> "Video"
                                            }
                                        }
                                        val durTag = if (m.isStreamable) HlsProbe.formatDuration(m.durationSec) else ""
                                        val sizeTag = if (m.sizeBytes > 0) DownloadEngine.formatBytes(m.sizeBytes) else ""
                                        val metaLine = listOf(qTag, durTag, sizeTag, hostLabel(m.url)).filter { it.isNotBlank() }.joinToString(" · ")
                                        Text(
                                            metaLine,
                                            fontSize = 11.sp,
                                            color = if (m.isPreview) palette.muted else if (m.isFile) palette.success else palette.gold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.gold)
                                            .clickable {
                                                DownloadEngine.enqueue(
                                                    context = context,
                                                    url = m.url,
                                                    suggestedName = m.displayName,
                                                    referer = m.referer.ifBlank { m.pageUrl },
                                                    mimeType = m.mime,
                                                    settings = settings,
                                                    origin = m.origin,
                                                    cookie = m.cookie,
                                                    thumbnailUrl = m.thumbnailUrl,
                                                    audioUrl = m.audioUrl,
                                                    audioMime = m.audioMime,
                                                    allowHtml = m.isFile
                                                )
                                                showMedia = false
                                                showDownloads = true
                                            }
                                            .padding(horizontal = 11.dp, vertical = 8.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Icon(Icons.Rounded.Download, "Download", tint = palette.onGold, modifier = Modifier.size(16.dp))
                                            Text("DL", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.onGold)
                                        }
                                    }
                                }
                                // Quick Action Chips tailored to resource type!
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                ) {
                                    if (m.isStreamable) {
                                        ActionChip(
                                            label = "Play Now",
                                            accent = palette.success,
                                            palette = palette
                                        ) {
                                            val hdrs = buildMap {
                                                val ref = m.referer.ifBlank { m.pageUrl }
                                                if (ref.isNotBlank()) put("Referer", ref)
                                                if (m.origin.isNotBlank()) put("Origin", m.origin)
                                                if (m.cookie.isNotBlank()) put("Cookie", m.cookie)
                                            }
                                            showMedia = false
                                            playingMedia = PlayingMediaItem(m.displayName, Uri.parse(m.url), hdrs)
                                        }
                                        if (m.isVideo) {
                                            ActionChip(
                                                label = "Grab MP3",
                                                accent = palette.gold,
                                                palette = palette
                                            ) {
                                                DownloadEngine.enqueue(
                                                    context = context,
                                                    url = m.url,
                                                    suggestedName = m.displayName.substringBeforeLast('.') + ".mp3",
                                                    referer = m.referer.ifBlank { m.pageUrl },
                                                    mimeType = m.mime,
                                                    settings = settings,
                                                    origin = m.origin,
                                                    cookie = m.cookie,
                                                    thumbnailUrl = m.thumbnailUrl,
                                                    audioUrl = m.audioUrl,
                                                    audioMime = m.audioMime,
                                                    autoExtractMp3 = true
                                                )
                                                Toast.makeText(context, "Downloading & converting to MP3…", Toast.LENGTH_SHORT).show()
                                                showMedia = false
                                                showDownloads = true
                                            }
                                        }
                                    } else {
                                        ActionChip(
                                            label = if (m.isImage) "View Image" else "Open Link",
                                            accent = palette.success,
                                            palette = palette
                                        ) {
                                            showMedia = false
                                            createTab(m.url, isPrivate = activeTab?.isPrivate == true)
                                        }
                                    }
                                    ActionChip(
                                        label = "Copy URL",
                                        accent = palette.muted,
                                        palette = palette
                                    ) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("URL", m.url))
                                        Toast.makeText(context, "Copied URL", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // === LONG-PRESS ELEMENT CONTEXT MENU (Links, Images, Video, Audio, Page) ===
    contextTarget?.let { target ->
        val isImage = target.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE
        val isVideo = target.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO
        val isAudio = target.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        ModalBottomSheet(onDismissRequest = { contextTarget = null }, containerColor = palette.surface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val heading = when {
                    isVideo -> target.title ?: "Video Element"
                    isAudio -> target.title ?: "Audio Element"
                    isImage -> target.altText ?: target.title ?: "Image"
                    !target.linkUri.isNullOrBlank() -> target.linkText ?: target.title ?: hostLabel(target.linkUri.orEmpty())
                    else -> target.title ?: "Element Options"
                }
                val previewUrl = target.linkUri ?: target.srcUri ?: target.pageUrl
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isImage && !target.srcUri.isNullOrBlank()) {
                        MediaThumbnail(
                            url = target.srcUri.orEmpty(),
                            referer = target.pageUrl,
                            isAudio = false,
                            isImage = true,
                            palette = palette,
                            widthDp = 52,
                            heightDp = 52
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(heading, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = palette.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (previewUrl.isNotBlank()) {
                            Text(previewUrl, fontSize = 11.sp, color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // LINK ACTIONS
                target.linkUri?.let { link ->
                    Text("Link", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.gold, modifier = Modifier.padding(top = 4.dp))
                    ContextActionRow("Open in New Tab", Icons.AutoMirrored.Rounded.OpenInNew, palette.ink, palette) {
                        contextTarget = null
                        createTab(link, isPrivate = false)
                    }
                    ContextActionRow("Open in Private Tab", Icons.Rounded.VisibilityOff, palette.shieldPurple, palette) {
                        contextTarget = null
                        createTab(link, isPrivate = true)
                    }
                    ContextActionRow("Download Link (Any File)", Icons.Rounded.Download, palette.success, palette) {
                        contextTarget = null
                        val name = target.linkText?.replace(Regex("[^A-Za-z0-9._ -]"), "")?.trim()?.take(42).orEmpty()
                        val pathName = link.substringBefore('?').substringBefore('#').substringAfterLast('/')
                        val suggested = if (pathName.contains('.') && pathName.length <= 72) pathName else name
                        DownloadEngine.enqueue(
                            context = context,
                            url = link,
                            suggestedName = suggested,
                            referer = target.pageUrl,
                            mimeType = "application/octet-stream",
                            settings = settings,
                            allowHtml = true
                        )
                        Toast.makeText(context, "Downloading link…", Toast.LENGTH_SHORT).show()
                        showDownloads = true
                    }
                    ContextActionRow("Copy Link Address", Icons.Rounded.ContentCopy, palette.ink, palette) {
                        cm.setPrimaryClip(ClipData.newPlainText("Link", link))
                        Toast.makeText(context, "Copied link", Toast.LENGTH_SHORT).show()
                        contextTarget = null
                    }
                    if (!target.linkText.isNullOrBlank()) {
                        ContextActionRow("Copy Link Text", Icons.Rounded.ContentCopy, palette.muted, palette) {
                            cm.setPrimaryClip(ClipData.newPlainText("Text", target.linkText))
                            Toast.makeText(context, "Copied text", Toast.LENGTH_SHORT).show()
                            contextTarget = null
                        }
                    }
                    ContextActionRow("Share Link", Icons.Rounded.Share, palette.gold, palette) {
                        contextTarget = null
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, link)
                            }, "Share link"))
                        }
                    }
                }

                // IMAGE / VIDEO / AUDIO ACTIONS
                target.srcUri?.let { src ->
                    val label = when {
                        isVideo -> "Video"
                        isAudio -> "Audio"
                        else -> "Image"
                    }
                    Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = palette.gold, modifier = Modifier.padding(top = 4.dp))
                    if (isVideo || isAudio) {
                        ContextActionRow("Play in Built-in Player", Icons.Rounded.PlayArrow, palette.success, palette) {
                            contextTarget = null
                            playingMedia = PlayingMediaItem(heading, Uri.parse(src), mapOf("Referer" to target.pageUrl))
                        }
                    }
                    ContextActionRow("Download $label", Icons.Rounded.Download, palette.success, palette) {
                        contextTarget = null
                        val extMime = when {
                            isVideo -> "video/mp4"
                            isAudio -> "audio/mpeg"
                            else -> "image/jpeg"
                        }
                        DownloadEngine.enqueue(
                            context = context,
                            url = src,
                            suggestedName = "",
                            referer = target.pageUrl,
                            mimeType = extMime,
                            settings = settings,
                            thumbnailUrl = if (isImage) src else "",
                            allowHtml = false
                        )
                        Toast.makeText(context, "Downloading $label…", Toast.LENGTH_SHORT).show()
                        showDownloads = true
                    }
                    if (isVideo) {
                        ContextActionRow("Grab as MP3 (FFmpeg)", Icons.Rounded.MusicNote, palette.gold, palette) {
                            contextTarget = null
                            DownloadEngine.enqueue(
                                context = context,
                                url = src,
                                suggestedName = "",
                                referer = target.pageUrl,
                                mimeType = "video/mp4",
                                settings = settings,
                                autoExtractMp3 = true
                            )
                            Toast.makeText(context, "Downloading & converting to MP3…", Toast.LENGTH_SHORT).show()
                            showDownloads = true
                        }
                    }
                    ContextActionRow("Open $label in New Tab", Icons.AutoMirrored.Rounded.OpenInNew, palette.ink, palette) {
                        contextTarget = null
                        createTab(src, isPrivate = activeTab?.isPrivate == true)
                    }
                    ContextActionRow("Copy $label URL", Icons.Rounded.ContentCopy, palette.ink, palette) {
                        cm.setPrimaryClip(ClipData.newPlainText("$label URL", src))
                        Toast.makeText(context, "Copied $label URL", Toast.LENGTH_SHORT).show()
                        contextTarget = null
                    }
                    ContextActionRow("Share $label URL", Icons.Rounded.Share, palette.gold, palette) {
                        contextTarget = null
                        runCatching {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, src)
                            }, "Share $label"))
                        }
                    }
                }

                // FALLBACK PAGE ACTIONS when long-pressing empty element
                if (target.linkUri.isNullOrBlank() && target.srcUri.isNullOrBlank()) {
                    if (!target.textContent.isNullOrBlank()) {
                        ContextActionRow("Copy Element Text", Icons.Rounded.ContentCopy, palette.ink, palette) {
                            cm.setPrimaryClip(ClipData.newPlainText("Text", target.textContent))
                            Toast.makeText(context, "Copied text", Toast.LENGTH_SHORT).show()
                            contextTarget = null
                        }
                    }
                    if (target.pageUrl.startsWith("http")) {
                        ContextActionRow("Download Current Page / File", Icons.Rounded.Download, palette.success, palette) {
                            contextTarget = null
                            DownloadEngine.enqueue(
                                context = context,
                                url = target.pageUrl,
                                suggestedName = "",
                                referer = target.pageUrl,
                                mimeType = "application/octet-stream",
                                settings = settings,
                                allowHtml = true
                            )
                            showDownloads = true
                        }
                        ContextActionRow("Scan Page in Grabber", Icons.Rounded.VideoLibrary, palette.gold, palette) {
                            contextTarget = null
                            DayGeckoEngine.rescanActivePage(target.pageUrl)
                            mediaFilterTab = 0
                            grabCategoryTab = 0
                            showMedia = true
                        }
                    }
                }
            }
        }
    }

    // === ULTRA-FAST DOWNLOADS SHEET ===
    if (showDownloads) {
        ModalBottomSheet(onDismissRequest = { showDownloads = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Downloads (${downloads.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.ink)
                        Text("${settings.downloadThreads}x engine · Auto-remux HLS: ${if (settings.autoRemuxHls) "ON" else "OFF"}", fontSize = 11.sp, color = palette.gold)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val hasFailed = downloads.any { it.status == DownloadStatus.FAILED && it.url.startsWith("http") }
                        val hasDone = downloads.any { it.status == DownloadStatus.COMPLETED }
                        if (hasFailed) {
                            TextButton(onClick = { DownloadEngine.retryAllFailed(context, settings) }) {
                                Text("Retry", color = palette.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (hasDone) {
                            TextButton(onClick = { DownloadEngine.clearCompleted() }) {
                                Text("Clear", color = palette.muted, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                            newDlUrl = if (clip.startsWith("http")) clip else ""
                            showAddDownloadDialog = true
                        }) {
                            Icon(Icons.Rounded.Add, null, tint = palette.gold, modifier = Modifier.size(18.dp))
                            Text("URL", color = palette.gold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (downloads.isEmpty()) {
                    Text(
                        "No downloads yet. Tap a link, grab a stream from Media Grabber, or hit + Add URL.",
                        fontSize = 13.sp,
                        color = palette.muted,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxHeight(0.55f)) {
                        items(downloads, key = { it.id }) { d ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.surfaceElevated)
                                    .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val dlIsImg = d.mimeType.startsWith("image/") ||
                                        Regex("\\.(jpe?g|png|webp|gif|svg|avif|bmp)$", RegexOption.IGNORE_CASE).containsMatchIn(d.fileName)
                                    val dlIsMedia = FfmpegStudioEngine.isMediaFile(d.fileName, d.mimeType)
                                    MediaThumbnail(
                                        url = d.thumbnailUrl,
                                        referer = d.referer,
                                        isAudio = d.mimeType.startsWith("audio/") || d.fileName.endsWith(".mp3", true) || d.fileName.endsWith(".m4a", true),
                                        isImage = dlIsImg,
                                        isFile = !dlIsMedia && !dlIsImg,
                                        palette = palette,
                                        widthDp = 52,
                                        heightDp = 38
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(d.fileName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val statusLabel = when (d.status) {
                                            DownloadStatus.DOWNLOADING -> {
                                                if (d.statusNote.isNotBlank() && (d.statusNote.contains("Muxing") || d.statusNote.contains("Converting") || d.statusNote.contains("Remuxing"))) d.statusNote
                                                else {
                                                    val spd = if (d.speedBytesPerSec > 0) "${DownloadEngine.formatBytes(d.speedBytesPerSec)}/s" else "Connecting…"
                                                    val prefix = if (d.statusNote.isNotBlank()) "${d.statusNote} · " else ""
                                                    if (d.isHls) "HLS ${d.downloadedBytes}/${d.totalBytes} segs · ${DownloadEngine.formatBytes(d.hlsBytes)} · $spd"
                                                    else "$prefix${DownloadEngine.formatBytes(d.downloadedBytes)} / ${DownloadEngine.formatBytes(d.totalBytes)} · $spd"
                                                }
                                            }
                                            DownloadStatus.COMPLETED -> if (d.isHls) "Done · ${DownloadEngine.formatBytes(d.hlsBytes)}" else "Done · ${DownloadEngine.formatBytes(d.totalBytes)}"
                                            DownloadStatus.PAUSED -> d.error.ifBlank { "Paused" }
                                            DownloadStatus.FAILED -> d.error.ifBlank { "Failed" }
                                            else -> "Queued"
                                        }
                                        Text(statusLabel, fontSize = 11.sp, color = if (d.status == DownloadStatus.FAILED) palette.danger else palette.muted, maxLines = 1)
                                    }
                                    when (d.status) {
                                        DownloadStatus.DOWNLOADING -> IconButton(onClick = { DownloadEngine.pause(d.id) }) {
                                            Icon(Icons.Rounded.Pause, "Pause", tint = palette.gold)
                                        }
                                        DownloadStatus.PAUSED, DownloadStatus.FAILED -> IconButton(onClick = { DownloadEngine.resume(context, d.id, settings) }) {
                                            Icon(Icons.Rounded.PlayArrow, "Resume", tint = palette.gold)
                                        }
                                        DownloadStatus.COMPLETED -> IconButton(onClick = { d.savedUri?.let { openDownloadedUri(context, it, d.mimeType) } }) {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open", tint = palette.success)
                                        }
                                        else -> {}
                                    }
                                    IconButton(onClick = { DownloadEngine.remove(context, d.id) }) {
                                        Icon(Icons.Rounded.Delete, "Delete", tint = palette.muted, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (d.status == DownloadStatus.COMPLETED && d.savedUri != null) {
                                    val savedUri = d.savedUri
                                    val isMedia = FfmpegStudioEngine.isMediaFile(d.fileName, d.mimeType)
                                    val isVideo = FfmpegStudioEngine.isVideoFile(d.fileName, d.mimeType)
                                    val isRemuxable = FfmpegStudioEngine.isRemuxableVideo(d.fileName, d.mimeType)
                                    val isArchive = FfmpegStudioEngine.isArchiveFile(d.fileName)
                                    val isBusy = busyToolTaskId == d.id
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(18.dp).padding(end = 4.dp))
                                        }
                                        if (isMedia) {
                                            ActionChip("Play", palette.success, palette) {
                                                playingMedia = PlayingMediaItem(d.fileName, savedUri)
                                            }
                                        }
                                        if (isVideo && !d.fileName.endsWith(".mp3", true)) {
                                            ActionChip(if (isBusy) "Working…" else "MP3", palette.gold, palette) {
                                                if (!isBusy) {
                                                    busyToolTaskId = d.id
                                                    Toast.makeText(context, "Extracting MP3…", Toast.LENGTH_SHORT).show()
                                                    scope.launch {
                                                        FfmpegStudioEngine.runOperation(context, savedUri, StudioOperation.EXTRACT_MP3)
                                                            .onSuccess { res -> Toast.makeText(context, "Saved ${res.fileName}", Toast.LENGTH_LONG).show() }
                                                            .onFailure { err -> Toast.makeText(context, err.message ?: "MP3 failed", Toast.LENGTH_LONG).show() }
                                                        busyToolTaskId = null
                                                    }
                                                }
                                            }
                                        }
                                        if (isRemuxable) {
                                            ActionChip("To MP4", palette.gold, palette) {
                                                if (!isBusy) {
                                                    busyToolTaskId = d.id
                                                    Toast.makeText(context, "Remuxing to MP4…", Toast.LENGTH_SHORT).show()
                                                    scope.launch {
                                                        FfmpegStudioEngine.runOperation(context, savedUri, StudioOperation.REMUX_MP4)
                                                            .onSuccess { res -> Toast.makeText(context, "Saved ${res.fileName}", Toast.LENGTH_LONG).show() }
                                                            .onFailure { err -> Toast.makeText(context, err.message ?: "Remux failed", Toast.LENGTH_LONG).show() }
                                                        busyToolTaskId = null
                                                    }
                                                }
                                            }
                                        }
                                        if (isMedia) {
                                            ActionChip("Trim/GIF", palette.ink, palette) {
                                                powerToolsTab = 0
                                                powerToolsInitialUri = savedUri
                                                showDownloads = false
                                                showPowerTools = true
                                            }
                                        }
                                        if (isArchive) {
                                            ActionChip("Unzip", palette.gold, palette) {
                                                if (!isBusy) {
                                                    busyToolTaskId = d.id
                                                    scope.launch {
                                                        ArchiveTool.extract(context, savedUri)
                                                            .onSuccess { res -> Toast.makeText(context, "Extracted ${res.fileCount} files to ${res.outputDirLabel}", Toast.LENGTH_LONG).show() }
                                                            .onFailure { err -> Toast.makeText(context, err.message ?: "Unzip failed", Toast.LENGTH_LONG).show() }
                                                        busyToolTaskId = null
                                                    }
                                                }
                                            }
                                        }
                                        ActionChip("Vault", palette.shieldPurple, palette) {
                                            scope.launch {
                                                VaultManager.importFromUri(context, savedUri)
                                                    .onSuccess { Toast.makeText(context, "Locked in Vault: ${it.originalName}", Toast.LENGTH_SHORT).show() }
                                                    .onFailure { Toast.makeText(context, it.message ?: "Vault import failed", Toast.LENGTH_SHORT).show() }
                                            }
                                        }
                                        ActionChip("QR Share", palette.muted, palette) {
                                            LanShareServer.startSharing(context, savedUri)
                                                .onSuccess {
                                                    powerToolsTab = 2
                                                    powerToolsInitialUri = null
                                                    showDownloads = false
                                                    showPowerTools = true
                                                }
                                                .onFailure { Toast.makeText(context, it.message ?: "Share failed", Toast.LENGTH_SHORT).show() }
                                        }
                                    }
                                }
                                if (d.status == DownloadStatus.DOWNLOADING && d.totalBytes > 0) {
                                    LinearProgressIndicator(
                                        progress = { d.progress },
                                        color = palette.gold,
                                        trackColor = palette.goldSoft,
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDownloadDialog) {
        AlertDialog(
            onDismissRequest = { showAddDownloadDialog = false },
            containerColor = palette.surface,
            title = { Text("New Download", color = palette.ink) },
            text = {
                OutlinedTextField(
                    value = newDlUrl,
                    onValueChange = { newDlUrl = it },
                    label = { Text("Direct or HLS (.m3u8) URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = newDlUrl.trim()
                    if (u.startsWith("http")) {
                        DownloadEngine.enqueue(context, u, "", "", "application/octet-stream", settings)
                        showAddDownloadDialog = false
                        showDownloads = true
                    }
                }) { Text("Download", color = palette.gold, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAddDownloadDialog = false }) { Text("Cancel", color = palette.muted) } }
        )
    }

    // === FIREFOX ADD-ONS (.XPI) SHEET ===
    if (showAddons) {
        ModalBottomSheet(onDismissRequest = { showAddons = false }, containerColor = palette.surface) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Extension, null, tint = palette.gold)
                        Text("Firefox Add-ons", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.ink)
                    }
                    TextButton(onClick = { xpiPicker.launch(arrayOf("application/x-xpinstall", "application/zip", "*/*")) }) {
                        Text("Install .xpi", color = palette.gold, fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    "Powered by Mozilla GeckoView — tap Install for 1-click setup, browse addons.mozilla.org, or pick a local .xpi file.",
                    fontSize = 12.sp,
                    color = palette.muted
                )
                if (!addonStatus.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.goldSoft,
                        border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(addonStatus!!, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.gold, modifier = Modifier.padding(10.dp))
                    }
                }
                if (installedAddons.isNotEmpty()) {
                    Text("Installed (${installedAddons.size})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                    installedAddons.forEach { a ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.surfaceElevated)
                                .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                                .clickable {
                                    val optUrl = a.extension.metaData.optionsPageUrl
                                    if (!optUrl.isNullOrBlank()) {
                                        navigate(optUrl)
                                        showAddons = false
                                    } else {
                                        Toast.makeText(context, "${a.name} has no options page", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${a.name} ${a.version}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink)
                                val hint = if (!a.extension.metaData.optionsPageUrl.isNullOrBlank()) "Tap to open dashboard / settings" else a.description
                                if (hint.isNotBlank()) Text(hint, fontSize = 11.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Switch(checked = a.enabled, onCheckedChange = { DayGeckoEngine.toggleAddon(a, it) })
                            IconButton(onClick = { DayGeckoEngine.uninstallAddon(a) }) {
                                Icon(Icons.Rounded.Delete, "Remove", tint = palette.danger, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                Text("Recommended Add-ons", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                POPULAR_ADDONS.forEach { addon ->
                    val already = installedAddons.any { it.name.equals(addon.name, ignoreCase = true) }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.surfaceElevated)
                            .border(1.dp, palette.border, RoundedCornerShape(14.dp))
                            .clickable {
                                navigate(addon.pageUrl)
                                showAddons = false
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(addon.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink)
                            Text(addon.desc, fontSize = 11.sp, color = palette.muted)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (already) palette.goldSoft else palette.gold)
                                .clickable(enabled = !already) {
                                    DayGeckoEngine.installAddonFromUri(addon.xpiUrl)
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                if (already) "Added" else "Install",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (already) palette.gold else palette.onGold
                            )
                        }
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.gold)
                        .clickable {
                            navigate("https://addons.mozilla.org/en-US/android/")
                            showAddons = false
                        }
                        .padding(vertical = 12.dp)
                ) {
                    Text("Browse All Firefox Add-ons", color = palette.onGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }

    // === ROYAL GOLD ADD-ON PERMISSION DIALOG ===
    pendingInstall?.let { req ->
        LaunchedEffect(req.name) { allowPrivateAddon = true }
        AlertDialog(
            onDismissRequest = { DayGeckoEngine.resolveInstallPrompt(false, false) },
            containerColor = palette.surface,
            title = {
                Text("Install ${req.name}?", fontWeight = FontWeight.Bold, color = palette.ink)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (req.version.isNotBlank()) {
                        Text("Version ${req.version}", fontSize = 12.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                    }
                    val permsSummary = (req.permissions + req.origins).distinct().take(12)
                    if (permsSummary.isNotEmpty()) {
                        Text("Requested permissions:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
                        Text(
                            permsSummary.joinToString("\n") { "• $it" },
                            fontSize = 11.sp,
                            color = palette.muted,
                            maxLines = 8,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow in Private Tabs", fontSize = 13.sp, color = palette.ink, modifier = Modifier.weight(1f))
                        Switch(checked = allowPrivateAddon, onCheckedChange = { allowPrivateAddon = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { DayGeckoEngine.resolveInstallPrompt(true, allowPrivateAddon) }) {
                    Text("Install", color = palette.gold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { DayGeckoEngine.resolveInstallPrompt(false, false) }) {
                    Text("Cancel", color = palette.muted)
                }
            }
        )
    }

    // === DAY SHIELD & PRIVACY (BLOCKERS + DoH + PROXY) SHEET ===
    if (showShield) {
        ModalBottomSheet(onDismissRequest = { showShield = false }, containerColor = palette.surface) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Shield, null, tint = palette.gold)
                    Text("Day Shield & Privacy", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = palette.ink)
                }
                Surface(shape = RoundedCornerShape(14.dp), color = palette.goldSoft, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.padding(12.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$sessionBlocked", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = palette.gold)
                            Text("This Session", fontSize = 11.sp, color = palette.muted)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${settings.totalBlocked + sessionBlocked}", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = palette.gold)
                            Text("Lifetime Blocked", fontSize = 11.sp, color = palette.muted)
                        }
                    }
                }
                SettingSwitch("Ad, Tracker & Popup Blocker", "Strict tracking protection + request blocker", settings.adBlockEnabled, palette) {
                    onUpdateSettings(settings.copy(adBlockEnabled = it))
                }
                SettingSwitch("Cookie-Banner Suppressor", "Hides annoying GDPR / cookie popups", settings.cookieBlockerEnabled, palette) {
                    onUpdateSettings(settings.copy(cookieBlockerEnabled = it))
                }
                SettingSwitch("Real-Time Media Grabber", "Detects videos, audio & HLS streams", settings.mediaGrabberEnabled, palette) {
                    onUpdateSettings(settings.copy(mediaGrabberEnabled = it))
                }
                SettingSwitch("Desktop Site (Active Tab)", "Requests desktop layout & UA", activeTab?.desktopMode == true, palette) { desktop ->
                    activeTab?.let { t ->
                        t.session.settings.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                        updateTab(t.id) { it.copy(desktopMode = desktop) }
                        if (!isHome) t.session.reload()
                    }
                }

                Text("DNS-over-HTTPS (Encrypted DNS)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DohProvider.entries.forEach { d ->
                        val sel = settings.dohProvider == d
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) palette.goldSoft else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                onUpdateSettings(settings.copy(dohProvider = d))
                                Toast.makeText(context, "DoH set to ${d.label} (restart app to apply in browser)", Toast.LENGTH_SHORT).show()
                            }
                        ) { Text(d.label, fontSize = 11.sp, color = if (sel) palette.gold else palette.ink, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)) }
                    }
                }

                Text("Custom Proxy (HTTP / SOCKS5 / Orbot)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                SettingSwitch("Enable Proxy Routing", "Downloader uses live; restart applies to browser", settings.proxyEnabled, palette) {
                    onUpdateSettings(settings.copy(proxyEnabled = it))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    ProxyType.entries.forEach { pt ->
                        val sel = settings.proxyType == pt
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) palette.goldSoft else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clickable { onUpdateSettings(settings.copy(proxyType = pt)) }
                        ) { Text(pt.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) palette.gold else palette.ink, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) }
                    }
                    OutlinedTextField(value = proxyHostDraft, onValueChange = { proxyHostDraft = it }, label = { Text("Host") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = proxyPortDraft, onValueChange = { proxyPortDraft = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.width(82.dp))
                }
                TextButton(onClick = {
                    val port = proxyPortDraft.toIntOrNull()?.coerceIn(1, 65535) ?: 9050
                    onUpdateSettings(settings.copy(proxyHost = proxyHostDraft.trim().ifBlank { "127.0.0.1" }, proxyPort = port))
                    Toast.makeText(context, "Saved proxy (restart app to apply in GeckoView)", Toast.LENGTH_SHORT).show()
                }) { Text("Save Proxy Settings", color = palette.gold, fontWeight = FontWeight.Bold) }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (anyVpnUp) palette.success.copy(alpha = 0.14f) else palette.goldSoft,
                    border = BorderStroke(1.dp, if (anyVpnUp) palette.success else palette.gold.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                        showShield = false
                        showVpn = true
                    }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Icon(Icons.Rounded.VpnKey, null, tint = if (anyVpnUp) palette.success else palette.gold)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (anyVpnUp) "VPN Hub ($vpnLabel)" else "Open VPN Hub (Built-in OpenVPN & WireGuard)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = palette.ink
                            )
                            Text("Zero external apps · 1-tap VPNGate + WireGuard", fontSize = 11.sp, color = palette.muted)
                        }
                    }
                }
            }
        }
    }

    // === DAY VPN HUB (BUILT-IN OPENVPN + WIREGUARD + VPNGATE) SHEET ===
    if (showVpn) {
        VpnHubSheet(
            palette = palette,
            onDismiss = { showVpn = false },
            onOpenShield = { showShield = true },
            onNavigateUrl = { url -> navigate(url) }
        )
    }

    // === POWER TOOLS (FFMPEG STUDIO + VAULT + WI-FI QR SHARE + ARCHIVE) ===
    if (showPowerTools) {
        PowerToolsSheet(
            palette = palette,
            initialTab = powerToolsTab,
            initialUri = powerToolsInitialUri,
            onDismiss = {
                showPowerTools = false
                powerToolsInitialUri = null
            },
            onPlayMedia = { title, uri ->
                showPowerTools = false
                powerToolsInitialUri = null
                playingMedia = PlayingMediaItem(title, uri)
            }
        )
    }

    // === BUILT-IN MEDIA3 / EXOPLAYER FULLSCREEN PLAYER ===
    playingMedia?.let { pm ->
        MediaPlayerDialog(
            title = pm.title,
            uri = pm.uri,
            headers = pm.headers,
            palette = palette,
            onDismiss = { playingMedia = null }
        )
    }

    // === BOOKMARKS & HISTORY SHEET ===
    if (showLibrary) {
        ModalBottomSheet(onDismissRequest = { showLibrary = false }, containerColor = palette.surface) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Bookmarks",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = if (libraryTab == 0) palette.gold else palette.muted,
                            modifier = Modifier.clickable { libraryTab = 0 }
                        )
                        Text(
                            "History",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = if (libraryTab == 1) palette.gold else palette.muted,
                            modifier = Modifier.clickable { libraryTab = 1 }
                        )
                    }
                    if (libraryTab == 0 && !isHome && activeTab != null) {
                        TextButton(onClick = {
                            if (isBookmarked) onSaveBookmarks(bookmarks.filterNot { it.url == activeTab.url })
                            else onSaveBookmarks(listOf(BookmarkEntry(activeTab.title, activeTab.url)) + bookmarks)
                        }) { Text(if (isBookmarked) "Remove" else "Bookmark Page", color = palette.gold, fontWeight = FontWeight.Bold) }
                    } else if (libraryTab == 1 && history.isNotEmpty()) {
                        TextButton(onClick = { onClearHistory() }) { Text("Clear", color = palette.muted) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxHeight(0.55f)) {
                    if (libraryTab == 0) {
                        items(bookmarks, key = { it.url }) { b ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated)
                                    .clickable { navigate(b.url); showLibrary = false }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.Bookmark, null, tint = palette.gold, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(b.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(hostLabel(b.url), fontSize = 11.sp, color = palette.muted, maxLines = 1)
                                }
                                IconButton(onClick = { onSaveBookmarks(bookmarks.filterNot { it.url == b.url }) }) {
                                    Icon(Icons.Rounded.Delete, "Delete", tint = palette.muted, modifier = Modifier.size(17.dp))
                                }
                            }
                        }
                    } else {
                        items(history, key = { it.url + it.visitedAt }) { h ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surfaceElevated)
                                    .clickable { navigate(h.url); showLibrary = false }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Rounded.History, null, tint = palette.muted, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(h.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(hostLabel(h.url), fontSize = 11.sp, color = palette.muted, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // === SETTINGS, GITHUB, UPDATES & GREAT LOVE SOVEREIGN BRANDING ===
    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }, containerColor = palette.surface) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Day VBrowser Settings", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = palette.ink)
                Text("Version ${BuildConfig.VERSION_NAME} · GeckoView 136 (arm64)", fontSize = 12.sp, color = palette.gold)

                SettingSwitch(
                    if (settings.darkMode) "Obsidian Cyber Cyan (Dark)" else "Arctic Frost Cyan (Light)",
                    "Distinct Day VBrowser theme · Instant toggle",
                    settings.darkMode,
                    palette
                ) { onUpdateSettings(settings.copy(darkMode = it)) }

                Text("Search Engine", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchEngine.entries.forEach { se ->
                        val sel = settings.searchEngine == se
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sel) palette.goldSoft else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onUpdateSettings(settings.copy(searchEngine = se)) }
                        ) { Text(se.label, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, color = if (sel) palette.gold else palette.ink, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) }
                    }
                }

                Text("Download Speed Threads (${settings.downloadThreads}x)", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 4, 8, 12, 16).forEach { th ->
                        val sel = settings.downloadThreads == th
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (sel) palette.gold else palette.surfaceElevated,
                            border = BorderStroke(1.dp, if (sel) palette.gold else palette.border),
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onUpdateSettings(settings.copy(downloadThreads = th)) }
                        ) { Text("${th}x", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (sel) palette.onGold else palette.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                    }
                }

                SettingSwitch("Wi-Fi Only Downloads", "Pause downloads when on mobile data", settings.wifiOnlyDownloads, palette) {
                    onUpdateSettings(settings.copy(wifiOnlyDownloads = it))
                }

                SettingSwitch(
                    "Auto-remux HLS (.ts → .mp4)",
                    "Automatically convert HLS streams to fast-seek MP4 via FFmpeg",
                    settings.autoRemuxHls,
                    palette
                ) {
                    onUpdateSettings(settings.copy(autoRemuxHls = it))
                }

                // GitHub & Check for Updates
                Surface(shape = RoundedCornerShape(16.dp), color = palette.surfaceElevated, border = BorderStroke(1.dp, palette.border), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { openExternalUrl(context, UpdateChecker.GITHUB_REPO_URL) }
                        ) {
                            Icon(Icons.Rounded.OpenInBrowser, null, tint = palette.gold)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Open GitHub Repository", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.ink)
                                Text("github.com/RaceAnime/day-vbrowser", fontSize = 11.sp, color = palette.muted)
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !checkingUpdate) {
                                checkingUpdate = true
                                updateInfo = null
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { UpdateChecker.checkForUpdates(BuildConfig.VERSION_NAME) }
                                    updateInfo = res
                                    checkingUpdate = false
                                }
                            }
                        ) {
                            if (checkingUpdate) CircularProgressIndicator(strokeWidth = 2.dp, color = palette.gold, modifier = Modifier.size(20.dp))
                            else Icon(Icons.Rounded.SystemUpdate, null, tint = palette.gold)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Check for Updates", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.ink)
                                val msg = when {
                                    checkingUpdate -> "Checking GitHub Releases…"
                                    updateInfo == null -> "Tap to check latest version"
                                    updateInfo!!.error.isNotEmpty() -> updateInfo!!.error
                                    updateInfo!!.hasUpdate -> "Update ${updateInfo!!.latestTag} available!"
                                    else -> "You're on the latest version (${updateInfo!!.latestTag.ifBlank { "v${BuildConfig.VERSION_NAME}" }})"
                                }
                                Text(msg, fontSize = 11.sp, color = if (updateInfo?.hasUpdate == true) palette.success else palette.muted)
                            }
                        }

                        if (updateInfo?.hasUpdate == true) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.gold)
                                    .clickable { openExternalUrl(context, updateInfo!!.releaseUrl) }
                                    .padding(vertical = 10.dp)
                            ) { Text("Download ${updateInfo!!.latestTag} on GitHub", color = palette.onGold, fontWeight = FontWeight.Bold) }
                        }
                    }
                }

                // Great Love Sovereign Branding Crest
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = palette.goldSoft,
                    border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp).fillMaxWidth()) {
                        Text("👑  GREAT LOVE SOVEREIGN", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = palette.gold, letterSpacing = 1.2.sp)
                        Spacer(Modifier.height(4.dp))
                        Text("Made with \uD83D\uDC95 by Great Love Sovereign", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.ink, textAlign = TextAlign.Center)
                        Text("Independent clean-room browser · Zero tracking", fontSize = 11.sp, color = palette.muted, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHomeScreen(
    palette: DayPalette,
    settings: BrowserSettings,
    bookmarks: List<BookmarkEntry>,
    totalBlocked: Long,
    addonCount: Int,
    vpnConnected: Boolean,
    vpnConnecting: Boolean,
    vpnStatusLabel: String,
    onOpenVpn: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onNavigate: (String) -> Unit,
    onOpenAddons: () -> Unit,
    onOpenShield: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgBrush)
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(28.dp))
        // Aesthetic Sovereign Portrait Medallion (Cyan -> Emerald gradient ring)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(104.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(palette.gold, palette.goldDeep)))
                .padding(3.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.sovereign_avatar),
                contentDescription = "Great Love Sovereign",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(2.dp, palette.bg, CircleShape)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("Day VBrowser", fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, color = palette.ink)
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = palette.goldSoft,
            border = BorderStroke(1.dp, palette.gold.copy(alpha = 0.5f))
        ) {
            Text(
                "GREAT LOVE SOVEREIGN",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.6.sp,
                color = palette.gold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(16.dp))

        // Live 1-Tap VPN Status Hero Card
        val vpnAccent = when {
            vpnConnected -> palette.success
            vpnConnecting -> palette.gold
            else -> palette.gold.copy(alpha = 0.75f)
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (vpnConnected) palette.success.copy(alpha = 0.14f) else palette.surface,
            border = BorderStroke(1.dp, if (vpnConnected) palette.success else palette.border),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onOpenVpn)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(vpnAccent.copy(alpha = 0.18f))
                ) {
                    if (vpnConnecting) {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = vpnAccent, modifier = Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Rounded.VpnKey, null, tint = vpnAccent, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        when {
                            vpnConnected -> "VPN Protected"
                            vpnConnecting -> "Connecting VPN…"
                            else -> "Built-in VPN Ready"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = palette.ink
                    )
                    Text(
                        vpnStatusLabel,
                        fontSize = 11.sp,
                        color = if (vpnConnected) palette.success else palette.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (vpnConnected || vpnConnecting) palette.danger.copy(alpha = 0.16f) else palette.gold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                        if (vpnConnected || vpnConnecting) onDisconnectVpn() else onOpenVpn()
                    }
                ) {
                    Text(
                        when {
                            vpnConnected -> "Stop"
                            vpnConnecting -> "Cancel"
                            else -> "Open"
                        },
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (vpnConnected || vpnConnecting) palette.danger else palette.onGold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Live Stats Row
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("Blocked", "$totalBlocked", palette, Modifier.weight(1f), onOpenShield)
            StatCard("Add-ons", "$addonCount", palette, Modifier.weight(1f), onOpenAddons)
            StatCard("Speed", "${settings.downloadThreads}x", palette, Modifier.weight(1f), onOpenDownloads)
        }

        Spacer(Modifier.height(22.dp))

        Text("Quick Access", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.gold, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            bookmarks.take(6).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { b ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { onNavigate(b.url) }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(b.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(2.dp))
                                Text(hostLabel(b.url), fontSize = 11.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            "Made with \uD83D\uDC95 by Great Love Sovereign",
            fontSize = 11.sp,
            color = palette.muted
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun MediaThumbnail(
    url: String,
    referer: String,
    isAudio: Boolean,
    palette: DayPalette,
    isImage: Boolean = false,
    isFile: Boolean = false,
    widthDp: Int = 64,
    heightDp: Int = 44
) {
    var bmp by remember(url) { mutableStateOf(ThumbnailLoader.peek(url)) }
    LaunchedEffect(url) {
        if (url.isNotBlank() && bmp == null) {
            bmp = ThumbnailLoader.load(url, referer)
        }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = widthDp.dp, height = heightDp.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFile) palette.success.copy(alpha = 0.14f) else palette.goldSoft)
            .border(0.5.dp, palette.border, RoundedCornerShape(10.dp))
    ) {
        val loaded = bmp
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                when {
                    isFile -> Icons.Rounded.Description
                    isImage -> Icons.Rounded.Image
                    isAudio -> Icons.Rounded.MusicNote
                    else -> Icons.Rounded.VideoLibrary
                },
                contentDescription = null,
                tint = if (isFile) palette.success else palette.gold,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ContextActionRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    palette: DayPalette,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(19.dp))
            Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = palette.ink)
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, palette: DayPalette, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable { onClick() }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 12.dp)) {
            Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = palette.gold)
            Text(label, fontSize = 11.sp, color = palette.muted)
        }
    }
}

@Composable
private fun ActionChip(label: String, accent: Color, palette: DayPalette, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.55f)),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick)
    ) {
        Text(
            label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, palette: DayPalette, onToggle: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = palette.ink)
            Text(subtitle, fontSize = 11.sp, color = palette.muted)
        }
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

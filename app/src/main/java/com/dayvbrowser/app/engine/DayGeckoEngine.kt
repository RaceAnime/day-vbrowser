package com.dayvbrowser.app.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.dayvbrowser.app.data.BrowserSettings
import com.dayvbrowser.app.data.GrabbedMedia
import com.dayvbrowser.app.data.ProxyType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

data class PendingAddonInstall(
    val name: String,
    val version: String,
    val permissions: List<String>,
    val origins: List<String>,
    val result: GeckoResult<WebExtension.PermissionPromptResponse>
)

data class InstalledAddon(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean,
    val extension: WebExtension
)

/**
 * Clean-room Mozilla GeckoView singleton powering Day VBrowser:
 * - Real Firefox WebExtensions (.xpi) add-on support
 * - Built-in Day Shield & Media Grabber native messaging bridge
 * - Strict Enhanced Tracking Protection + DoH + HTTP/SOCKS5 Proxy config YAML
 */
object DayGeckoEngine {
    private const val SHIELD_ASSET = "resource://android/assets/extensions/day-shield/"
    const val SHIELD_ID = "day-shield@dayvbrowser.app"
    private const val NATIVE_APP = "day_shield"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val probedHlsUrls = mutableSetOf<String>()
    private val blobFileNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var runtime: GeckoRuntime? = null
    private var appContext: Context? = null
    private var shieldPort: WebExtension.Port? = null
    private var currentSettings: BrowserSettings = BrowserSettings()
    var onBlobDownloaded: ((String) -> Unit)? = null

    fun popBlobName(url: String): String? = blobFileNames.remove(url)?.takeIf { it.isNotBlank() }

    private val _mediaList = MutableStateFlow<List<GrabbedMedia>>(emptyList())
    val mediaList: StateFlow<List<GrabbedMedia>> = _mediaList

    private val _blockedSessionCount = MutableStateFlow(0L)
    val blockedSessionCount: StateFlow<Long> = _blockedSessionCount

    private val _addons = MutableStateFlow<List<InstalledAddon>>(emptyList())
    val addons: StateFlow<List<InstalledAddon>> = _addons

    private val _addonMessage = MutableStateFlow<String?>(null)
    val addonMessage: StateFlow<String?> = _addonMessage

    private val _addonStatus = MutableStateFlow<String?>(null)
    val addonStatus: StateFlow<String?> = _addonStatus

    private val _extracting = MutableStateFlow(false)
    val extracting: StateFlow<Boolean> = _extracting

    private val _extractError = MutableStateFlow<String?>(null)
    val extractError: StateFlow<String?> = _extractError

    private val extractedPages = mutableSetOf<String>()

    private val _pendingInstall = MutableStateFlow<PendingAddonInstall?>(null)
    val pendingInstall: StateFlow<PendingAddonInstall?> = _pendingInstall

    private var onTotalBlockedInc: (() -> Unit)? = null

    fun getOrCreateRuntime(
        context: Context,
        settings: BrowserSettings,
        onBlockedIncrement: () -> Unit
    ): GeckoRuntime {
        appContext = context.applicationContext
        currentSettings = settings
        onTotalBlockedInc = onBlockedIncrement
        runtime?.let { return it }

        val configFile = writeGeckoConfig(context.applicationContext, settings)

        val cbSettings = ContentBlocking.Settings.Builder()
            .antiTracking(ContentBlocking.AntiTracking.DEFAULT or ContentBlocking.AntiTracking.STP)
            .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
            .enhancedTrackingProtectionLevel(
                if (settings.adBlockEnabled) ContentBlocking.EtpLevel.STRICT
                else ContentBlocking.EtpLevel.NONE
            )
            .build()

        val rtSettings = GeckoRuntimeSettings.Builder()
            .configFilePath(configFile.absolutePath)
            .contentBlocking(cbSettings)
            .javaScriptEnabled(true)
            .automaticFontSizeAdjustment(true)
            .preferredColorScheme(
                if (settings.darkMode) GeckoRuntimeSettings.COLOR_SCHEME_DARK
                else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            )
            .aboutConfigEnabled(true)
            .build()

        val created = GeckoRuntime.create(context.applicationContext, rtSettings)
        runtime = created
        setupAddonPromptDelegate(created)
        installDayShield(created)
        refreshAddons()
        return created
    }

    private fun setupAddonPromptDelegate(rt: GeckoRuntime) {
        rt.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                val res = GeckoResult<WebExtension.PermissionPromptResponse>()
                _pendingInstall.value = PendingAddonInstall(
                    name = extension.metaData.name ?: extension.id,
                    version = extension.metaData.version ?: "",
                    permissions = permissions.toList(),
                    origins = origins.toList(),
                    result = res
                )
                return res
            }

            override fun onUpdatePrompt(
                currentlyInstalled: WebExtension,
                updatedExtension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }
    }

    fun resolveInstallPrompt(allow: Boolean, allowPrivate: Boolean) {
        val pending = _pendingInstall.value ?: return
        _pendingInstall.value = null
        pending.result.complete(
            WebExtension.PermissionPromptResponse(allow, allow && allowPrivate)
        )
        if (!allow) {
            _addonStatus.value = "Cancelled ${pending.name}"
        }
    }

    /**
     * Writes GeckoView's official YAML startup config for DoH, HTTP/SOCKS5 proxy,
     * and popup suppression. Network routing changes take effect on next app restart.
     */
    fun writeGeckoConfig(context: Context, settings: BrowserSettings): File {
        val file = File(context.filesDir, "day-gecko-config.yaml")
        val sb = StringBuilder()
        sb.appendLine("prefs:")
        sb.appendLine("  dom.disable_open_during_load: true")
        sb.appendLine("  privacy.trackingprotection.enabled: ${settings.adBlockEnabled}")
        sb.appendLine("  privacy.donottrackheader.enabled: true")
        sb.appendLine("  browser.tabs.warnOnClose: false")
        sb.appendLine("  extensions.webextensions.remote: true")
        sb.appendLine("  network.trr.mode: ${settings.dohProvider.mode}")
        if (settings.dohProvider.uri.isNotBlank()) {
            sb.appendLine("  network.trr.uri: \"${settings.dohProvider.uri}\"")
        }
        if (settings.proxyEnabled && settings.proxyHost.isNotBlank()) {
            sb.appendLine("  network.proxy.type: 1")
            if (settings.proxyType == ProxyType.SOCKS5) {
                sb.appendLine("  network.proxy.socks: \"${settings.proxyHost}\"")
                sb.appendLine("  network.proxy.socks_port: ${settings.proxyPort}")
                sb.appendLine("  network.proxy.socks_version: 5")
                sb.appendLine("  network.proxy.socks_remote_dns: true")
            } else {
                sb.appendLine("  network.proxy.http: \"${settings.proxyHost}\"")
                sb.appendLine("  network.proxy.http_port: ${settings.proxyPort}")
                sb.appendLine("  network.proxy.ssl: \"${settings.proxyHost}\"")
                sb.appendLine("  network.proxy.ssl_port: ${settings.proxyPort}")
            }
        } else {
            sb.appendLine("  network.proxy.type: 0")
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun applySettingsLive(context: Context, settings: BrowserSettings) {
        currentSettings = settings
        writeGeckoConfig(context.applicationContext, settings)
        runtime?.settings?.let { rs ->
            rs.preferredColorScheme = if (settings.darkMode) {
                GeckoRuntimeSettings.COLOR_SCHEME_DARK
            } else {
                GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            }
            rs.contentBlocking.setEnhancedTrackingProtectionLevel(
                if (settings.adBlockEnabled) ContentBlocking.EtpLevel.STRICT
                else ContentBlocking.EtpLevel.NONE
            )
        }
        pushShieldConfig()
    }

    fun createSession(isPrivate: Boolean, desktopMode: Boolean): GeckoSession {
        val rt = checkNotNull(runtime) { "GeckoRuntime not initialized" }
        val ss = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .useTrackingProtection(currentSettings.adBlockEnabled)
            .userAgentMode(
                if (desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .build()
        return GeckoSession(ss).apply { open(rt) }
    }

    private fun handleShieldMessage(message: Any) {
        val json = when (message) {
            is JSONObject -> message
            is Map<*, *> -> runCatching { JSONObject(message) }.getOrNull()
            else -> null
        } ?: return

        when (json.optString("type")) {
            "blocked" -> {
                _blockedSessionCount.update { it + 1L }
                mainHandler.post { onTotalBlockedInc?.invoke() }
            }
            "blob_meta" -> {
                val u = json.optString("url")
                val n = json.optString("name")
                if (u.isNotBlank() && n.isNotBlank()) {
                    if (blobFileNames.size > 60) blobFileNames.clear()
                    blobFileNames[u] = n
                }
            }
            "blob_download" -> {
                val ctx = appContext ?: return
                val dataUrl = json.optString("dataUrl")
                val sourceUrl = json.optString("url")
                if (dataUrl.isNotBlank()) {
                    val name = json.optString("name").ifBlank { blobFileNames.remove(sourceUrl).orEmpty() }
                    val mime = json.optString("mime")
                    val id = DownloadEngine.saveBase64Download(ctx, name, mime, dataUrl, sourceUrl = sourceUrl) { savedName ->
                        mainHandler.post { onBlobDownloaded?.invoke(savedName) }
                    }
                    if (id.isNotBlank() && name.isNotBlank()) {
                        blobFileNames.remove(sourceUrl)
                    }
                }
            }
            "page_thumb" -> {
                val pg = json.optString("page")
                val th = json.optString("thumb")
                val ti = json.optString("title")
                if (pg.isNotBlank() && th.isNotBlank()) {
                    _mediaList.update { old ->
                        old.map { m ->
                            if (m.pageUrl == pg) {
                                m.copy(
                                    thumbnailUrl = m.thumbnailUrl.ifBlank { th },
                                    title = m.title.ifBlank { ti }
                                )
                            } else m
                        }
                    }
                }
            }
            "media" -> {
                val url = json.optString("url")
                if (url.isNotBlank()) {
                    val entry = GrabbedMedia(
                        url = url,
                        mime = json.optString("mime"),
                        sizeBytes = json.optLong("size", -1L),
                        pageUrl = json.optString("page"),
                        title = json.optString("title"),
                        qualityLabel = json.optString("label"),
                        referer = json.optString("referer"),
                        origin = json.optString("origin"),
                        cookie = json.optString("cookie"),
                        thumbnailUrl = json.optString("thumb"),
                        tabId = json.optInt("tabId", -1),
                        category = json.optString("category")
                    )
                    mergeMediaEntries(listOf(entry))
                    // Auto-expand HLS master playlists into real qualities (1080p/720p/480p) + runtime duration!
                    if (entry.isHls && probedHlsUrls.add(entry.url)) {
                        probeScope.launch {
                            val info = HlsProbe.inspect(entry) ?: return@launch
                            val enriched = if (info.variants.isNotEmpty()) {
                                info.variants
                            } else if (info.durationSec > 0L) {
                                listOf(entry.copy(durationSec = info.durationSec))
                            } else emptyList()
                            if (enriched.isNotEmpty()) {
                                mergeMediaEntries(enriched)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun mergeMediaEntries(entries: List<GrabbedMedia>) {
        if (entries.isEmpty()) return
        _mediaList.update { old ->
            val map = old.associateBy { "${it.pageUrl}|${it.url}" }.toMutableMap()
            for (entry in entries) {
                val key = "${entry.pageUrl}|${entry.url}"
                val prev = map[key]
                map[key] = if (prev != null) {
                    prev.copy(
                        mime = entry.mime.ifBlank { prev.mime },
                        sizeBytes = if (entry.sizeBytes > prev.sizeBytes) entry.sizeBytes else prev.sizeBytes,
                        title = entry.title.ifBlank { prev.title },
                        qualityLabel = entry.qualityLabel.ifBlank { prev.qualityLabel },
                        referer = entry.referer.ifBlank { prev.referer },
                        origin = entry.origin.ifBlank { prev.origin },
                        cookie = entry.cookie.ifBlank { prev.cookie },
                        thumbnailUrl = entry.thumbnailUrl.ifBlank { prev.thumbnailUrl },
                        durationSec = if (entry.durationSec > 0L) entry.durationSec else prev.durationSec,
                        bandwidthBps = if (entry.bandwidthBps > 0L) entry.bandwidthBps else prev.bandwidthBps,
                        audioUrl = entry.audioUrl.ifBlank { prev.audioUrl },
                        audioMime = entry.audioMime.ifBlank { prev.audioMime },
                        category = entry.category.ifBlank { prev.category }
                    )
                } else entry
            }
            map.values.sortedWith(
                compareByDescending<GrabbedMedia> { it.rankScore }
                    .thenByDescending { it.bandwidthBps }
                    .thenByDescending { it.sizeBytes }
                    .thenByDescending { it.detectedAt }
            ).take(250)
        }
    }

    private fun installDayShield(rt: GeckoRuntime) {
        val messageDelegate = object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                shieldPort = port
                pushShieldConfig()
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        handleShieldMessage(message)
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (shieldPort === port) shieldPort = null
                    }
                })
            }

            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                handleShieldMessage(message)
                return null
            }
        }

        rt.webExtensionController
            .ensureBuiltIn(SHIELD_ASSET, SHIELD_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        ext.setMessageDelegate(messageDelegate, NATIVE_APP)
                    }
                },
                { /* Ignore silently on first boot */ }
            )
    }

    fun extractRichStreams(pageUrl: String, force: Boolean = false) {
        if (!YouTubeExtractor.isSupportedUrl(pageUrl)) return
        if (!force && !extractedPages.add(pageUrl)) return
        if (force) extractedPages.add(pageUrl)

        _extracting.value = true
        _extractError.value = null
        probeScope.launch {
            val res = YouTubeExtractor.extract(pageUrl)
            if (res.streams.isNotEmpty()) {
                mergeMediaEntries(res.streams)
                _extractError.value = null
            } else if (res.error.isNotBlank()) {
                _extractError.value = res.error
            }
            _extracting.value = false
        }
    }

    fun rescanActivePage(pageUrl: String = "") {
        probedHlsUrls.clear()
        if (YouTubeExtractor.isSupportedUrl(pageUrl)) {
            extractRichStreams(pageUrl, force = true)
        }
        runCatching {
            shieldPort?.postMessage(JSONObject().put("type", "rescan").put("pageUrl", pageUrl))
        }
    }

    fun clearForPage(pageUrl: String) {
        if (pageUrl.isBlank()) return
        _mediaList.update { old -> old.filterNot { it.pageUrl == pageUrl } }
    }

    private fun pushShieldConfig() {
        val p = shieldPort ?: return
        runCatching {
            val payload = JSONObject()
                .put("type", "config")
                .put("adBlockEnabled", currentSettings.adBlockEnabled)
                .put("mediaGrabberEnabled", currentSettings.mediaGrabberEnabled)
                .put("cookieBlockerEnabled", currentSettings.cookieBlockerEnabled)
            p.postMessage(payload)
        }
    }

    fun clearGrabbedMedia() {
        _mediaList.value = emptyList()
        probedHlsUrls.clear()
        extractedPages.clear()
        _extractError.value = null
        runCatching {
            shieldPort?.postMessage(JSONObject().put("type", "clear_media"))
        }
    }

    fun refreshAddons() {
        val rt = runtime ?: return
        rt.webExtensionController.list().accept(
            { list ->
                val mapped = (list ?: emptyList())
                    .filter { it.id != SHIELD_ID }
                    .map { ext ->
                        InstalledAddon(
                            id = ext.id,
                            name = ext.metaData.name ?: ext.id,
                            version = ext.metaData.version ?: "",
                            description = ext.metaData.description ?: "",
                            enabled = ext.metaData.enabled,
                            extension = ext
                        )
                    }
                _addons.value = mapped
            },
            { /* ignore */ }
        )
    }

    fun installAddonFromUri(uri: String) {
        val rt = runtime ?: return
        _addonStatus.value = "Downloading & verifying add-on…"
        _addonMessage.value = "Installing add-on…"
        rt.webExtensionController.install(uri).accept(
            { ext ->
                val name = ext?.metaData?.name ?: "add-on"
                val ver = ext?.metaData?.version.orEmpty()
                val msg = "Installed $name $ver!"
                _addonStatus.value = msg
                _addonMessage.value = msg
                refreshAddons()
            },
            { err ->
                val msg = "Install failed: ${err?.localizedMessage ?: "Unsupported or cancelled .xpi"}"
                _addonStatus.value = msg
                _addonMessage.value = msg
            }
        )
    }

    fun installAddonFromContentUri(context: Context, uri: Uri) {
        val localFile = runCatching {
            val dir = File(context.cacheDir, "addons").apply { mkdirs() }
            val dst = File(dir, "addon_${System.currentTimeMillis()}.xpi")
            context.contentResolver.openInputStream(uri)?.use { ins ->
                dst.outputStream().use { fos -> ins.copyTo(fos) }
            }
            dst
        }.getOrNull()
        if (localFile == null || !localFile.exists()) {
            _addonMessage.value = "Could not read selected .xpi file"
            return
        }
        installAddonFromUri(Uri.fromFile(localFile).toString())
    }

    fun toggleAddon(addon: InstalledAddon, enabled: Boolean) {
        val rt = runtime ?: return
        val op = if (enabled) {
            rt.webExtensionController.enable(addon.extension, WebExtensionController.EnableSource.USER)
        } else {
            rt.webExtensionController.disable(addon.extension, WebExtensionController.EnableSource.USER)
        }
        op.accept({ refreshAddons() }, { _addonMessage.value = "Could not toggle add-on" })
    }

    fun uninstallAddon(addon: InstalledAddon) {
        val rt = runtime ?: return
        rt.webExtensionController.uninstall(addon.extension).accept(
            {
                _addonMessage.value = "Removed ${addon.name}"
                refreshAddons()
            },
            { _addonMessage.value = "Could not remove add-on" }
        )
    }

    fun clearAddonMessage() {
        _addonMessage.value = null
    }
}

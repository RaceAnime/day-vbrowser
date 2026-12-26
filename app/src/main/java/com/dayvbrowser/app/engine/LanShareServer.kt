package com.dayvbrowser.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder

object LanShareServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var sharedFile: File? = null
    @Volatile
    private var sharedName: String = ""
    @Volatile
    private var sharedMime: String = "application/octet-stream"

    private val _activeUrl = MutableStateFlow("")
    val activeUrl: StateFlow<String> = _activeUrl.asStateFlow()

    private val _activeFileName = MutableStateFlow("")
    val activeFileName: StateFlow<String> = _activeFileName.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _servedCount = MutableStateFlow(0)
    val servedCount: StateFlow<Int> = _servedCount.asStateFlow()

    fun startSharing(context: Context, uri: Uri): Result<String> {
        stop()
        val ip = getLocalIpv4()
            ?: return Result.failure(IllegalStateException("Connect to Wi-Fi or Hotspot first to share on LAN."))

        val name = FfmpegStudioEngine.queryDisplayName(context, uri)
        val mime = context.contentResolver.getType(uri).orEmpty().ifBlank { "application/octet-stream" }
        val shareCache = File(context.cacheDir, "lan_share").apply {
            mkdirs()
            listFiles()?.forEach { runCatching { it.delete() } }
        }
        val tempFile = File(shareCache, "payload.bin")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { inp ->
                tempFile.outputStream().use { out -> inp.copyTo(out) }
            } ?: error("Cannot read selected file")
        }
        if (copied.isFailure || !tempFile.exists() || tempFile.length() == 0L) {
            return Result.failure(IllegalStateException("Failed to prepare file for Wi-Fi share"))
        }

        return runCatching {
            val socket = ServerSocket(0)
            val port = socket.localPort
            serverSocket = socket
            sharedFile = tempFile
            sharedName = name
            sharedMime = mime
            val url = "http://$ip:$port/"
            _activeUrl.value = url
            _activeFileName.value = name
            _servedCount.value = 0
            _isRunning.value = true

            scope.launch {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    scope.launch { handleClient(client) }
                }
            }
            url
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { sharedFile?.delete() }
        sharedFile = null
        _activeUrl.value = ""
        _activeFileName.value = ""
        _isRunning.value = false
    }

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp.setPixel(x, y, if (bitMatrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        bmp
    }.getOrNull()

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 10_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val reqLine = reader.readLine().orEmpty()
            val path = reqLine.split(' ').getOrNull(1).orEmpty()
            val out = socket.getOutputStream()
            val file = sharedFile ?: return

            if (path.startsWith("/download")) {
                val safeName = URLEncoder.encode(sharedName.ifBlank { "file" }, "UTF-8").replace("+", "%20")
                val header = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $sharedMime\r\n")
                    append("Content-Length: ${file.length()}\r\n")
                    append("Content-Disposition: attachment; filename=\"${sharedName.replace("\"", "")}\"; filename*=UTF-8''$safeName\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(header.toByteArray(Charsets.UTF_8))
                file.inputStream().use { inp -> inp.copyTo(out) }
                out.flush()
                _servedCount.value += 1
            } else {
                val sizeMb = String.format(java.util.Locale.US, "%.2f MB", file.length() / (1024.0 * 1024.0))
                val escName = sharedName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                val html = """
                    <!DOCTYPE html>
                    <html><head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1"/>
                    <title>Day VBrowser Share</title>
                    <style>
                      body{margin:0;background:#060D19;color:#F1F5F9;font-family:system-ui,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:20px;box-sizing:border-box}
                      .card{background:#0D192B;border:1px solid #22D3EE55;border-radius:20px;padding:28px;max-width:380px;width:100%;text-align:center}
                      .badge{display:inline-block;padding:4px 12px;border-radius:99px;background:#22D3EE24;color:#22D3EE;font-size:11px;font-weight:700;letter-spacing:1px}
                      h2{font-size:18px;margin:14px 0 6px;word-break:break-word}
                      p{color:#94A3B8;font-size:13px;margin:0 0 20px}
                      a{display:block;background:linear-gradient(90deg,#22D3EE,#10B981);color:#03151F;text-decoration:none;font-weight:800;padding:13px;border-radius:12px}
                    </style></head>
                    <body><div class="card"><span class="badge">DAY VBROWSER · LAN SHARE</span>
                    <h2>$escName</h2><p>$sizeMb · Direct Wi-Fi Transfer</p>
                    <a href="/download">Download File</a></div></body></html>
                """.trimIndent().toByteArray(Charsets.UTF_8)
                val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n"
                out.write(header.toByteArray(Charsets.UTF_8))
                out.write(html)
                out.flush()
            }
        } catch (_: Exception) {
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun getLocalIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return@runCatching ip
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }
}

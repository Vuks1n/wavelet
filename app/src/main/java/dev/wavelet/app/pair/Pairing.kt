package dev.wavelet.app.pair

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.wavelet.app.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/*
 * QR login for Android TV.
 *
 * 1. The TV runs PairServer, a tiny HTTP server on the local network, and shows a QR code for
 *    http://<tv-ip>:8787/pair?c=<code>.
 * 2. A phone with Wavelet logged in scans it (Settings > Log in a TV). PairClient POSTs the
 *    phone's sp_dc cookie and the code to the TV.
 * 3. A phone without Wavelet can open the same link in its browser and paste an sp_dc value.
 * The TV checks the one-time code, stores sp_dc in its cookie jar and is logged in.
 * The code only lives while the TV login screen is open.
 */

/**
 * Which of the device's networks is the home network (Wi-Fi or cable) and whether a VPN is on.
 *
 * With a VPN connected a device has two addresses: the VPN's, which nobody at home can reach, and
 * its own on the home network. QR login is between a phone and a TV in the same home, so it uses
 * the home network on both sides, and everything else (Spotify, music) keeps going through the VPN.
 */
object Lan {
    private fun manager(ctx: Context) = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Suppress("DEPRECATION")
    private fun networks(ctx: Context): List<Pair<Network, NetworkCapabilities>> = try {
        val cm = manager(ctx)
        cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
    } catch (e: Exception) {
        emptyList()
    }

    fun vpnOn(ctx: Context): Boolean = networks(ctx).any { it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }

    /** The Wi-Fi or cable network itself, never the VPN on top of it. Null when there is none. */
    fun home(ctx: Context): Network? = networks(ctx).firstOrNull { (_, caps) ->
        !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }?.first

    /** This device's address on the home network. */
    fun address(ctx: Context): InetAddress? {
        try {
            val net = home(ctx)
            val found = net?.let { manager(ctx).getLinkProperties(it) }?.linkAddresses?.map { it.address }
                ?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            if (found != null) return found
        } catch (e: Exception) {
            // ask the interfaces instead
        }
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                // Not a tunnel: that is the VPN's address, which the phone can't reach.
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !TUNNEL.containsMatchIn(it.name) }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
        } catch (e: Exception) {
            null
        }
    }

    private val TUNNEL = Regex("^(tun|tap|ppp|wg|ipsec|utun|vpn)")
}

object Qr {
    fun bitmap(text: String, size: Int): Bitmap {
        val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}

class PairServer(private val onLogin: (String) -> Unit) {
    companion object {
        private const val TAG = "PairServer"
        const val PORT = 8787
        private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    }

    val code: String = SecureRandom().let { r -> (1..6).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("") }
    private var server: ServerSocket? = null
    @Volatile private var running = false
    private val main = Handler(Looper.getMainLooper())

    /**
     * Starts listening on the TV's home-network address (also with a VPN on, see [Lan]). Returns
     * the URL to put in the QR code, or null when the TV has no home network.
     */
    fun start(ctx: Context): String? {
        val addr = Lan.address(ctx) ?: return null
        val ip = addr.hostAddress ?: return null
        val s = try {
            ServerSocket(PORT, 16, addr)
        } catch (e: IOException) {
            try { ServerSocket(PORT) } catch (e2: IOException) { ServerSocket(0) }
        }
        server = s
        running = true
        thread(name = "pair-server", isDaemon = true) {
            while (running) {
                val client = try { s.accept() } catch (e: IOException) { break }
                thread(isDaemon = true) {
                    try { handle(client) } catch (e: Exception) { Log.w(TAG, "request failed", e) }
                }
            }
        }
        return "http://$ip:${s.localPort}/pair?c=$code"
    }

    fun stop() {
        running = false
        try { server?.close() } catch (e: IOException) { }
    }

    private fun handle(sock: Socket) = sock.use {
        it.soTimeout = 10_000
        val input = BufferedInputStream(it.getInputStream())
        val requestLine = readLine(input) ?: return@use
        val parts = requestLine.split(" ")
        if (parts.size < 2) return@use
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        var length = 0
        while (true) {
            val h = readLine(input) ?: break
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0 && h.substring(0, i).trim().equals("content-length", ignoreCase = true)) {
                length = h.substring(i + 1).trim().toIntOrNull() ?: 0
            }
        }
        length = length.coerceIn(0, 16_384)
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) break
            read += n
        }
        val out = it.getOutputStream()
        when {
            method == "GET" && (path == "/pair" || path == "/") -> respond(out, 200, "text/html; charset=utf-8", page())
            method == "POST" && path == "/pair" -> {
                val form = parseForm(String(body, 0, read, Charsets.UTF_8))
                val sp = form["sp_dc"].orEmpty().trim()
                when {
                    form["c"] != code -> respond(out, 403, "application/json", """{"ok":false,"error":"wrong code"}""")
                    !Session.valid(sp) -> respond(out, 400, "application/json", """{"ok":false,"error":"bad sp_dc"}""")
                    else -> {
                        respond(out, 200, "application/json", """{"ok":true}""")
                        main.post { onLogin(sp) }
                    }
                }
            }
            else -> respond(out, 404, "text/plain", "Not found")
        }
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) return buf.toString("UTF-8").trimEnd('\r')
            if (buf.size() > 8192) return null
            buf.write(b)
        }
    }

    private fun parseForm(s: String): Map<String, String> = s.split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }.toMap()

    private fun respond(out: OutputStream, status: Int, type: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (status) { 200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; else -> "Not Found" }
        val head = "HTTP/1.1 $status $reason\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    /** Page for phones that open the QR link in a normal browser instead of the Wavelet app. */
    private fun page(): String = """
        <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>Log in your TV</title>
        <style>
        body{margin:0;min-height:100vh;background:#0b0912;color:#f5f5f7;font:16px/1.5 system-ui,sans-serif;display:flex;align-items:center;justify-content:center;padding:20px;box-sizing:border-box}
        .c{max-width:440px;width:100%;background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.18);border-radius:28px;padding:26px}
        h1{font-size:24px;margin:0 0 8px}p,li{color:rgba(255,255,255,.72);font-size:14px}
        textarea{width:100%;box-sizing:border-box;height:96px;border-radius:14px;border:1px solid rgba(255,255,255,.25);background:rgba(0,0,0,.3);color:#fff;padding:12px;font:13px ui-monospace,monospace}
        button{margin-top:12px;width:100%;height:50px;border:0;border-radius:25px;background:#fff;color:#111;font-weight:600;font-size:16px}
        #m{margin-top:12px;min-height:20px;font-size:14px}
        </style></head><body><div class="c">
        <h1>Log in your TV</h1>
        <p>Easiest: open Wavelet on your phone, go to Settings › Log in a TV and scan the code. Or paste your <b>sp_dc</b> cookie here.</p>
        <ol><li>On a computer, log in at open.spotify.com.</li><li>Open developer tools › Application › Cookies › open.spotify.com.</li><li>Copy the value of <b>sp_dc</b>.</li></ol>
        <form id="f"><textarea id="v" placeholder="AQBx7..." autocomplete="off"></textarea><button type="submit">Send to TV</button></form>
        <div id="m"></div></div>
        <script>
        var CODE='$code';
        document.getElementById('f').onsubmit=function(e){e.preventDefault();
          var v=document.getElementById('v').value.trim().replace(/^sp_dc=/,'');var m=document.getElementById('m');
          if(v.length<40){m.textContent="That doesn't look like an sp_dc value. It's usually over 100 characters.";return;}
          m.textContent='Sending...';
          fetch('/pair',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'c='+encodeURIComponent(CODE)+'&sp_dc='+encodeURIComponent(v)})
          .then(function(r){m.textContent=r.ok?'Sent. Your TV is logging in.':'Your TV refused it. Reopen the login screen on the TV and try again.';})
          .catch(function(){m.textContent="Couldn't reach your TV.";});};
        </script></body></html>
    """.trimIndent()

}

object PairClient {
    /** Sends this phone's sp_dc to the TV whose QR code was scanned. Returns an error message, or null on success. */
    suspend fun send(ctx: Context, scanned: String, spDc: String): String? = withContext(Dispatchers.IO) {
        val uri = Uri.parse(scanned.trim())
        val code = uri.getQueryParameter("c")
        if (uri.scheme != "http" || uri.host.isNullOrEmpty() || uri.path != "/pair" || code.isNullOrEmpty()) {
            return@withContext "That isn't a Wavelet TV code."
        }
        val port = if (uri.port > 0) uri.port else 80
        val url = URL("http://${uri.host}:$port/pair")
        val vpn = Lan.vpnOn(ctx)
        // With a VPN on, the phone's normal route to the TV leads into the VPN and nowhere. Go
        // straight over Wi-Fi first; a VPN that doesn't let apps do that gets the normal way after.
        val ways = ArrayList<() -> HttpURLConnection>()
        if (vpn) Lan.home(ctx)?.let { wifi -> ways += { wifi.openConnection(url) as HttpURLConnection } }
        ways += { url.openConnection() as HttpURLConnection }
        var answer: String? = null
        for ((i, open) in ways.withIndex()) {
            try {
                answer = post(open(), code, spDc)
                break
            } catch (e: IOException) {
                if (i < ways.size - 1) continue
                answer = if (vpn) {
                    "Couldn't reach your TV. A VPN is on: allow local network (LAN) access in the VPN app or pause it for a moment, and keep phone and TV on the same Wi-Fi."
                } else {
                    "Couldn't reach your TV. Make sure your phone and TV are on the same network."
                }
            } catch (e: SecurityException) {
                if (i < ways.size - 1) continue
                answer = "Couldn't reach your TV."
            }
        }
        answer
    }

    /** Null when the TV took the login, else what to tell the user. */
    private fun post(c: HttpURLConnection, code: String, spDc: String): String? {
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 6_000
            c.readTimeout = 8_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = "c=" + URLEncoder.encode(code, "UTF-8") + "&sp_dc=" + URLEncoder.encode(spDc, "UTF-8")
            c.outputStream.use { it.write(body.toByteArray()) }
            return when (c.responseCode) {
                200 -> null
                403 -> "That code has expired. Open the login screen on your TV again."
                else -> "Your TV refused the login (${c.responseCode})."
            }
        } finally {
            c.disconnect()
        }
    }
}

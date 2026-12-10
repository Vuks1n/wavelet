package dev.wavelet.app.web

import android.media.DeniedByServerException
import android.media.MediaCrypto
import android.media.MediaDrm
import android.media.NotProvisionedException
import android.os.Build
import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * This device's Widevine, looked at from outside of the WebView.
 *
 * Every Spotify song is encrypted with Widevine, and the WebView makes the keys through Android's
 * MediaDrm. When the page says "MediaCrypto not available" the WebView gives no reason, and there
 * are several: the device has no certificate for this site yet and Google's server won't hand one
 * out (an old or revoked device), that server can't be reached, or MediaDrm itself fails.
 * [diagnose] does the same steps the WebView does, by hand, and writes each result to the log
 * behind "Copy details". It changes nothing for the WebView: this is only for finding out.
 *
 * Nothing here is sent anywhere but to Google's certificate server, which is where Android itself
 * says to send it (the standard step of every app that plays protected media).
 */
internal object Widevine {
    private val SCHEME = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")

    /** A made-up site name for the "like a WebView" run. Always the same, so the device is asked for one certificate, once. */
    private const val CHECK_ORIGIN = "5741564554434845434B303030303031"

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    }

    @Volatile private var running = false
    private var lastRun = 0L

    /**
     * What the last check concluded about why a WebView can't make keys here, in words for the
     * user. Null while nothing is known (no check yet, or the check found nothing wrong).
     */
    @Volatile var verdict: String? = null
        private set

    /** One line for the head of the report. */
    fun summary(): String = try {
        val drm = MediaDrm(SCHEME)
        try {
            "Widevine ${prop(drm, MediaDrm.PROPERTY_VERSION)}, security level ${prop(drm, "securityLevel")}, system ${prop(drm, "systemId")}"
        } finally {
            release(drm)
        }
    } catch (e: Throwable) {
        "Widevine: not available (${e.javaClass.simpleName})"
    }

    /**
     * Runs the check on a thread of its own, [delayMs] from now, and logs what it finds.
     * Once per start of the app unless [again] (the user asked in Settings), and never twice at a time.
     */
    fun diagnose(delayMs: Long = 0, again: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        synchronized(this) {
            if (running || (!again && lastRun != 0L) || (again && lastRun != 0L && now - lastRun < 30_000)) return
            running = true
            lastRun = now
        }
        thread(name = "widevine-check", isDaemon = true) {
            try {
                if (delayMs > 0) Thread.sleep(delayMs)
                // First what the WebView itself wrote while it failed: it is the one that knows.
                systemLog()
                describe()
                session("widevine check, as an app", origin = null)
                session("widevine check, the way the WebView asks", origin = CHECK_ORIGIN)
            } catch (e: Throwable) {
                log("widevine check: stopped (${what(e)})")
            } finally {
                running = false
            }
        }
    }

    private fun log(text: String) = PlayerEngine.log(text)

    private fun what(e: Throwable): String = (e.javaClass.simpleName + ": " + clean(e.message.orEmpty())).take(160)

    private fun prop(drm: MediaDrm, name: String): String = try {
        drm.getPropertyString(name).ifBlank { "?" }
    } catch (e: Throwable) {
        "?"
    }

    private fun release(drm: MediaDrm) {
        try {
            if (Build.VERSION.SDK_INT >= 28) drm.close() else @Suppress("DEPRECATION") drm.release()
        } catch (e: Throwable) {
            // already gone
        }
    }

    private fun describe() {
        val drm = try {
            MediaDrm(SCHEME)
        } catch (e: Throwable) {
            log("widevine check: this device has no Widevine (${what(e)})")
            return
        }
        try {
            val names = listOf("vendor", "version", "description", "securityLevel", "systemId", "hdcpLevel", "maxHdcpLevel", "maxNumberOfSessions", "numberOfOpenSessions", "oemCryptoApiVersion")
            log("widevine check: " + names.joinToString(", ") { "$it ${prop(drm, it)}" })
        } finally {
            release(drm)
        }
    }

    /**
     * Opens a session, gets the certificate from Google when the device has none, makes a MediaCrypto
     * and a licence request: everything a player needs before it can ask Spotify for a song's key.
     * With an [origin] the certificate is one per site, at the software level, which is what a WebView
     * on Android 6 and later asks for.
     */
    private fun session(label: String, origin: String?) {
        val drm = try {
            MediaDrm(SCHEME)
        } catch (e: Throwable) {
            log("$label: no Widevine (${what(e)})")
            return
        }
        var sid: ByteArray? = null
        try {
            if (origin != null) {
                for ((k, v) in listOf("privacyMode" to "enable", "sessionSharing" to "enable")) {
                    try { drm.setPropertyString(k, v) } catch (e: Throwable) { log("$label: $k can't be set (${what(e)})") }
                }
                if (prop(drm, "securityLevel") != "L3") {
                    try { drm.setPropertyString("securityLevel", "L3") } catch (e: Throwable) { log("$label: the software level can't be chosen (${what(e)})") }
                }
                try {
                    drm.setPropertyString("origin", origin)
                } catch (e: Throwable) {
                    log("$label: this Widevine can't keep a certificate per site (${what(e)}): a WebView can't use it")
                    return
                }
            }
            sid = try {
                drm.openSession()
            } catch (e: NotProvisionedException) {
                log("$label: no certificate on this device yet, asking Google for one")
                if (!provision(drm, label)) return
                drm.openSession()
            }
            log("$label: session opened, level ${prop(drm, "securityLevel")}")

            if (!MediaCrypto.isCryptoSchemeSupported(SCHEME)) {
                log("$label: MediaCrypto says it doesn't support Widevine")
            } else {
                val crypto = MediaCrypto(SCHEME, sid!!)
                log("$label: MediaCrypto made (secure decoder for audio: ${crypto.requiresSecureDecoderComponent("audio/mp4")})")
                crypto.release()
            }
            val request = drm.getKeyRequest(sid!!, pssh(), "audio/mp4", MediaDrm.KEY_TYPE_STREAMING, null)
            log("$label: licence request made (${request.data.size} bytes). This part of Widevine works.")
        } catch (e: Throwable) {
            log("$label: failed (${what(e)})")
        } finally {
            try { sid?.let { drm.closeSession(it) } } catch (e: Throwable) { }
            release(drm)
        }
    }

    /** Fetches this device's certificate from Google's server, the way Android documents it. False when that didn't work. */
    private fun provision(drm: MediaDrm, label: String): Boolean {
        val ask = drm.provisionRequest
        val base = ask.defaultUrl.orEmpty()
        val host = try { java.net.URI(base).host.orEmpty() } catch (e: Exception) { "" }
        if (!base.startsWith("https://") || !(host == "googleapis.com" || host.endsWith(".googleapis.com"))) {
            log("$label: the certificate server Android names is not Google's (${host.take(40)}): not asking")
            return false
        }
        val request = Request.Builder()
            .url(base + (if ('?' in base) "&" else "?") + "signedRequest=" + String(ask.data, Charsets.UTF_8))
            .header("User-Agent", "Widevine CDM v1.0")
            .header("Accept", "*/*")
            .post(ByteArray(0).toRequestBody(null))
            .build()
        val answer = try {
            http.newCall(request).execute().use { r -> r.code to (r.body?.bytes() ?: ByteArray(0)) }
        } catch (e: Throwable) {
            log("$label: Google's certificate server ($host) could not be reached (${what(e)})")
            return false
        }
        if (answer.first != 200) {
            log("$label: Google's certificate server answered ${answer.first}: ${said(answer.second)}")
            // The same answer for two reasons that call for different things: Google turns this device
            // down, or Google turns down everything from this network. Ask it something harmless too.
            val plain = ask(base)
            val other = ask("https://www.googleapis.com/discovery/v1/apis?fields=kind")
            log("$label: the same address without a request in it: $plain; another Google service: $other")
            val blocked = !other.startsWith("200")
            verdict = if (blocked) {
                "Google's servers refuse this network (answer ${answer.first}), and the WebView needs a one-time certificate from them " +
                    "before it can play. Connect this device through a VPN once; the player then tries again by itself."
            } else {
                "Google's server refuses this device the certificate a WebView needs for protected audio (answer ${answer.first}). " +
                    "Most likely the device is too old for it. The one thing left to try is a VPN on this device. " +
                    "Android's own Widevine still works here, but Spotify's web player can't use it."
            }
            log(
                "$label: " + if (blocked) "Google refuses other requests from this network too: it is the network, not this device"
                else "Google answers other requests from this network: most likely it is this device's request that is refused",
            )
            return false
        }
        return try {
            drm.provideProvisionResponse(answer.second)
            log("$label: certificate received and stored (${answer.second.size} bytes)")
            verdict = null
            true
        } catch (e: DeniedByServerException) {
            log("$label: Google refused this device a certificate (${what(e)})")
            verdict = "Google refuses this device the certificate a WebView needs for protected audio. " +
                "Android's own Widevine still works here, but Spotify's web player can't use it."
            false
        } catch (e: Throwable) {
            log("$label: the certificate could not be stored (${what(e)})")
            false
        }
    }

    /** What a server's answer says, as text: no tags, no style sheet, nothing long enough to be a key. */
    private fun said(body: ByteArray): String {
        val text = String(body, Charsets.UTF_8)
            .replace(Regex("<(style|script)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ").trim()
        return clean(text).take(220).ifEmpty { "(nothing)" }
    }

    /** "200", "403, a web page", "unreachable (…)": how a server answers a plain GET. */
    private fun ask(url: String): String = try {
        http.newCall(Request.Builder().url(url).header("Accept", "*/*").build()).execute().use { r ->
            val type = r.header("Content-Type").orEmpty()
            "${r.code}" + if ("html" in type) ", a web page" else ""
        }
    } catch (e: Throwable) {
        "unreachable (${e.javaClass.simpleName})"
    }

    /** The smallest Widevine "pssh" box: one made-up key id. Enough to ask the device for a licence request. */
    private fun pssh(): ByteArray {
        val data = byteArrayOf(0x12, 0x10) + ByteArray(16) { (it + 1).toByte() }
        val size = 32 + data.size
        val head = byteArrayOf(0, 0, 0, size.toByte(), 'p'.code.toByte(), 's'.code.toByte(), 's'.code.toByte(), 'h'.code.toByte(), 0, 0, 0, 0)
        val system = java.nio.ByteBuffer.allocate(16).putLong(SCHEME.mostSignificantBits).putLong(SCHEME.leastSignificantBits).array()
        return head + system + byteArrayOf(0, 0, 0, data.size.toByte()) + data
    }

    private val WANTED = Regex("cr_media|cr_Media|cr_Drm|MediaDrm|MediaCrypto|rovision|Widevine|WVCdm|WVDrm|DrmSession|CdmEngine", RegexOption.IGNORE_CASE)
    private val LONG_RUN = Regex("[A-Za-z0-9+/_=%-]{28,}")

    /** Takes out anything that could be a key, a request or an id: long runs of letters and digits. */
    private fun clean(line: String): String = LONG_RUN.replace(line, "…")

    /**
     * The lines the WebView and Android's media code wrote to the system log about protected media.
     * An app can only read its own lines, and the WebView's key handling runs inside the app, so its
     * reason for giving up ("Provision failed", "Cannot create MediaCrypto"…) is among them.
     */
    private fun systemLog() {
        val lines = try {
            val p = ProcessBuilder("logcat", "-d", "-v", "brief", "-t", "4000").redirectErrorStream(true).start()
            val guard = thread(isDaemon = true) {
                try { Thread.sleep(6_000); p.destroy() } catch (e: InterruptedException) { }
            }
            val found = p.inputStream.bufferedReader().useLines { all ->
                all.filter { WANTED.containsMatchIn(it) && "PlayerEngine" !in it }.toList()
            }
            guard.interrupt()
            p.destroy()
            found
        } catch (e: Throwable) {
            log("widevine check: the system log can't be read (${what(e)})")
            return
        }
        if (lines.isEmpty()) {
            log("widevine check: the system log has no line about protected media from the WebView")
            return
        }
        log("widevine check: what the WebView and Android logged (${lines.size} lines, the last ${minOf(lines.size, 25)}):")
        lines.takeLast(25).forEach { log("  " + clean(it.trim()).take(230)) }
    }
}

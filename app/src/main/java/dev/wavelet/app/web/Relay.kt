package dev.wavelet.app.web

import android.os.Build
import android.os.LocaleList
import android.util.Base64
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.brotli.dec.BrotliInputStream
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/**
 * Sends the web player's Spotify Connect requests in place of the WebView.
 *
 * Why: a WebView adds "X-Requested-With: dev.wavelet.app" to every request it makes, and current
 * WebViews ignore the setting that should switch it off. Spotify answers Connect requests that
 * carry that header with "ok" and then never acts on them, so the page registers its player, sends
 * play, is told all is well, and stays silent. That was the "play does nothing" of earlier builds.
 *
 * How: wavelet.js wraps the page's fetch(). Requests to the Connect endpoints (register this
 * device, join Connect, commands, playback state) and the play reports that follow are posted here
 * instead of being sent by the WebView. This object sends them with the page's own token and
 * headers plus the ones a desktop Chrome adds itself, without cookies, and gives the answer back.
 * [PlayerEngine] hands it to the page, which sees an ordinary Response.
 *
 * Nothing else goes through here: pages, images, audio, licences and GraphQL stay in the WebView.
 * The app never reads the token; it only passes on the headers the page chose to send.
 */
internal object Relay {
    /** Who the requests say they are from. The same story the WebView tells (see [Spoof]). */
    class Identity(val userAgent: String, val secChUa: String, val deviceName: String)

    /** [status] 0: the request could not be sent. [body] is base64 when [base64] is set. */
    class Answer(val doc: String, val id: Int, val status: Int, val headers: String, val body: String, val base64: Boolean)

    /** The only addresses the page may send through here. */
    private val ALLOWED = Regex("^https://(?:[a-z0-9-]+\\.)*spotify\\.com/(?:connect-state|track-playback|melody)/v1/\\S*$")
    private val METHODS = setOf("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH")

    /** Headers the page doesn't get to set here: the sender or this object writes them. */
    private val NOT_FROM_PAGE = setOf(
        "host", "content-length", "connection", "accept-encoding", "x-requested-with", "cookie",
        "origin", "referer", "user-agent", "accept", "content-type", "accept-language", "priority",
        "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform", "sec-fetch-site", "sec-fetch-mode", "sec-fetch-dest",
    )

    /** Headers of the answer that describe the connection, not the content the page gets. */
    private val NOT_FOR_PAGE = setOf(
        "content-encoding", "content-length", "transfer-encoding", "connection", "keep-alive", "set-cookie", "set-cookie2",
    )

    private val REGISTER = Regex("/track-playback/v1/devices$")
    private val JOIN = Regex("/connect-state/v1/devices/hobs_[^/]+$")
    private val COMMAND = Regex("/connect-state/v1/(?:player/command|connect/transfer)/")
    private val WEB_PLAYER_NAME = Regex("\"name\"\\s*:\\s*\"Web Player[^\"\\\\]*\"")
    private val LONG_ID = Regex("[0-9A-Za-z_]{16,}")

    private const val MAX_ANSWER = 8 * 1024 * 1024

    // Short waits and a ping on idle connections: after a switch between Wi-Fi and mobile data a
    // request on the old connection would otherwise hang for its whole timeout, and play or pause
    // with it.
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }

    /** The phone moved to another network: connections made on the old one are dead, drop them. */
    fun networkChanged() {
        try {
            client.connectionPool.evictAll()
        } catch (e: Exception) {
            // nothing to drop
        }
    }

    /**
     * Sends the request of one 'net' message from the page ({id, doc, method, url, headers, body})
     * and calls [done] with the answer, on a background thread. Never throws.
     */
    fun send(m: JSONObject, who: Identity, log: (String) -> Unit, done: (Answer) -> Unit) {
        val doc = m.optString("doc")
        val id = m.optInt("id")
        val failed = { done(Answer(doc, id, 0, "{}", "", false)) }
        val url = m.optString("url")
        val method = m.optString("method").uppercase(Locale.US)
        val path = url.substringBefore('?').substringBefore('#')
        // Dots and backslashes in a path could lead out of the three allowed folders once the address is tidied up.
        val wanders = "/." in path || '\\' in path || path.contains("%2e", ignoreCase = true) || path.contains("%2f", ignoreCase = true) || path.contains("%5c", ignoreCase = true)
        if (!ALLOWED.matches(url) || wanders || method !in METHODS) {
            log("relay: refused to send $method ${brief(url)}")
            failed()
            return
        }
        val request = try {
            build(m, method, url, path, who)
        } catch (e: Exception) {
            log("relay: couldn't build $method ${brief(url)} (${e.javaClass.simpleName}: ${e.message})")
            failed()
            return
        }
        val notable = method != "GET" && (REGISTER.containsMatchIn(path) || JOIN.containsMatchIn(path) || COMMAND.containsMatchIn(path))
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                log("relay: $method ${brief(url)} failed (${e.javaClass.simpleName}: ${e.message})")
                failed()
            }

            override fun onResponse(call: Call, response: Response) {
                val answer = try {
                    response.use { read(doc, id, it) }
                } catch (e: Exception) {
                    log("relay: $method ${brief(url)}: the answer couldn't be read (${e.javaClass.simpleName}: ${e.message})")
                    failed()
                    return
                }
                if (notable || answer.status >= 400) log("relay: $method ${brief(url)} -> ${answer.status}")
                done(answer)
            }
        })
    }

    private fun build(m: JSONObject, method: String, url: String, path: String, who: Identity): Request {
        val fromPage = m.optJSONObject("headers") ?: JSONObject()
        var body: String? = if (m.isNull("body")) null else m.optString("body")
        // In the account's device list this page is "Web Player (Chrome)". Say which phone it is.
        if (body != null && method == "POST" && REGISTER.containsMatchIn(path) && who.deviceName.isNotBlank()) {
            body = WEB_PLAYER_NAME.replaceFirst(body, Regex.escapeReplacement("\"name\":" + JSONObject.quote(who.deviceName)))
        }

        val b = Request.Builder().url(url)
        // A value this sender can't carry (not plain ASCII) is left out instead of failing the request.
        fun add(name: String, value: String) {
            try {
                b.addHeader(name, value)
            } catch (e: IllegalArgumentException) {
                // left out
            }
        }
        // About the order a desktop Chrome sends them in.
        add("sec-ch-ua-platform", "\"Linux\"")
        val names = fromPage.keys()
        while (names.hasNext()) {
            val name = names.next()
            val low = name.lowercase(Locale.US)
            if (low !in NOT_FROM_PAGE && !low.startsWith("proxy-") && !low.startsWith(":")) add(low, fromPage.optString(name))
        }
        add("sec-ch-ua", who.secChUa)
        add("sec-ch-ua-mobile", "?0")
        add("User-Agent", who.userAgent)
        add("Accept", header(fromPage, "accept") ?: "*/*")
        // A browser labels a text body it wasn't given a type for like this.
        val type = header(fromPage, "content-type") ?: if (body != null) "text/plain;charset=UTF-8" else null
        if (type != null) add("Content-Type", type)
        add("Origin", "https://open.spotify.com")
        add("Sec-Fetch-Site", "same-site")
        add("Sec-Fetch-Mode", "cors")
        add("Sec-Fetch-Dest", "empty")
        add("Referer", "https://open.spotify.com/")
        // Not zstd, which a new Chrome also offers: there is nothing in the app to unpack it.
        add("Accept-Encoding", "gzip, deflate, br")
        add("Accept-Language", acceptLanguage())
        add("Priority", "u=1, i")

        val bytes = body?.toByteArray(Charsets.UTF_8)
        when {
            method == "GET" -> b.get()
            method == "HEAD" -> b.head()
            // No media type on the body: the Content-Type header above is sent exactly as written.
            bytes != null -> b.method(method, bytes.toRequestBody(null))
            method == "DELETE" -> b.delete()
            else -> b.method(method, ByteArray(0).toRequestBody(null))
        }
        return b.build()
    }

    private fun header(o: JSONObject, wanted: String): String? {
        val names = o.keys()
        while (names.hasNext()) {
            val name = names.next()
            if (name.equals(wanted, ignoreCase = true)) return o.optString(name).takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun read(doc: String, id: Int, r: Response): Answer {
        val headers = JSONObject()
        for (i in 0 until r.headers.size) {
            val name = r.headers.name(i).lowercase(Locale.US)
            if (name in NOT_FOR_PAGE) continue
            val value = r.headers.value(i)
            headers.put(name, if (headers.has(name)) headers.optString(name) + ", " + value else value)
        }
        val raw = r.body?.byteStream()
        val packed = if (raw == null) ByteArray(0) else raw.use { readAll(it) }
        // An empty answer can still name an encoding; there's nothing to unpack then.
        val bytes = if (packed.isEmpty()) packed else unpack(packed.inputStream(), r.header("Content-Encoding").orEmpty()).use { readAll(it) }
        val type = r.header("Content-Type").orEmpty().lowercase(Locale.US)
        val text = bytes.isEmpty() || type.isEmpty() || type.startsWith("text/") || "json" in type || "xml" in type || "javascript" in type
        return if (text) {
            Answer(doc, id, r.code, headers.toString(), String(bytes, Charsets.UTF_8), false)
        } else {
            Answer(doc, id, r.code, headers.toString(), Base64.encodeToString(bytes, Base64.NO_WRAP), true)
        }
    }

    private fun unpack(raw: InputStream, encoding: String): InputStream {
        var stream = raw
        // Listed in the order they were applied, so they come off last first.
        encoding.lowercase(Locale.US).split(',').map { it.trim() }.filter { it.isNotEmpty() }.reversed().forEach { e ->
            stream = when (e) {
                "gzip", "x-gzip" -> GZIPInputStream(stream)
                "deflate" -> InflaterInputStream(stream)
                "br" -> BrotliInputStream(stream)
                "identity" -> stream
                else -> throw IOException("can't unpack \"$e\"")
            }
        }
        return stream
    }

    private fun readAll(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = stream.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_ANSWER) throw IOException("the answer is too big")
        }
        return out.toByteArray()
    }

    /** The device's languages the way Chrome lists them: "en-US,en;q=0.9,de;q=0.8". */
    fun acceptLanguage(): String {
        val locales = if (Build.VERSION.SDK_INT >= 24) {
            val all = LocaleList.getDefault()
            (0 until all.size()).map { all.get(it) }
        } else {
            listOf(Locale.getDefault())
        }
        val tags = LinkedHashSet<String>()
        for (l in locales) {
            val lang = l.language.takeIf { it.matches(Regex("[A-Za-z]{2,3}")) } ?: continue
            val country = l.country.takeIf { it.matches(Regex("[A-Za-z]{2}|[0-9]{3}")) }
            if (country != null) tags += "$lang-$country"
            tags += lang
        }
        if (tags.isEmpty()) tags += listOf("en-US", "en")
        return tags.take(8).mapIndexed { i, tag -> if (i == 0) tag else "$tag;q=0.${(10 - i).coerceAtLeast(1)}" }.joinToString(",")
    }

    /** A request's address for the log: no query, long ids cut out. */
    private fun brief(url: String): String {
        val noQuery = url.substringBefore('?').substringBefore('#')
        val host = noQuery.removePrefix("https://").substringBefore('/')
        val path = noQuery.removePrefix("https://").substringAfter('/', "")
        return (host.substringBefore('.') + "/" + LONG_ID.replace(path, "…")).take(90)
    }
}

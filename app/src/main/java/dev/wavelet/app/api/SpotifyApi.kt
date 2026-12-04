package dev.wavelet.app.api

import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(val code: Int, message: String) : Exception(message)

/**
 * Spotify Web API calls made with the hidden web player's own access token (captured by the
 * JS bridge), so no developer app or client id is needed. The token refreshes itself as the
 * web player refreshes it.
 */
object SpotifyApi {
    private const val BASE = "https://api.spotify.com/v1"
    private var me: Me? = null

    private suspend fun token(): String = withTimeout(45_000) { PlayerEngine.token.filterNotNull().first() }

    private class Raw(val code: Int, val text: String?, val retryAfter: Long?)

    private fun raw(method: String, path: String, token: String, body: JSONObject?): Raw {
        val c = URL(if (path.startsWith("https://")) path else BASE + path).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", "application/json")
            if (method == "PUT" || method == "POST") {
                val bytes = body?.toString()?.toByteArray() ?: ByteArray(0)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() }
            return Raw(code, text, c.getHeaderField("Retry-After")?.toLongOrNull())
        } finally {
            c.disconnect()
        }
    }

    suspend fun call(method: String, path: String, body: JSONObject? = null): String? {
        var attempt = 0
        while (true) {
            val t = token()
            val r = withContext(Dispatchers.IO) { raw(method, path, t, body) }
            when {
                r.code in 200..299 -> return r.text
                // Token expired: the web player refreshes it on its own and the bridge picks it up.
                r.code == 401 && attempt < 2 -> { attempt++; delay(2500) }
                r.code == 429 && attempt < 2 -> { attempt++; delay((r.retryAfter ?: 2).coerceAtMost(10) * 1000) }
                r.code >= 500 && attempt < 1 -> { attempt++; delay(1000) }
                else -> throw ApiException(r.code, errorText(r))
            }
        }
    }

    private fun errorText(r: Raw): String {
        val msg = try { JSONObject(r.text ?: "").optJSONObject("error")?.optString("message") } catch (e: Exception) { null }
        return "Spotify returned ${r.code}" + (if (msg.isNullOrBlank()) "" else ": $msg")
    }

    private suspend fun get(path: String): JSONObject = JSONObject(call("GET", path) ?: "{}")

    // ---------- JSON helpers ----------
    private fun JSONObject.s(k: String): String = if (isNull(k)) "" else optString(k)

    private fun JSONObject.image(): String? {
        val a = optJSONArray("images") ?: return null
        for (i in 0 until a.length()) {
            val u = a.optJSONObject(i)?.s("url")
            if (!u.isNullOrEmpty()) return u
        }
        return null
    }

    private fun JSONObject.objects(k: String): List<JSONObject> {
        val a = optJSONArray(k) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun artistsOf(o: JSONObject) = o.objects("artists").joinToString(", ") { it.s("name") }

    private fun track(o: JSONObject?, fallbackImage: String? = null): Item? {
        if (o == null) return null
        val id = o.s("id")
        if (id.isEmpty() || o.s("type").let { it.isNotEmpty() && it != "track" }) return null
        return Item(id, o.s("uri"), Kind.TRACK, o.s("name"), artistsOf(o), o.optJSONObject("album")?.image() ?: fallbackImage)
    }

    private fun album(o: JSONObject?): Item? {
        if (o == null || o.s("id").isEmpty()) return null
        return Item(o.s("id"), o.s("uri"), Kind.ALBUM, o.s("name"), "Album · " + artistsOf(o), o.image())
    }

    private fun artist(o: JSONObject?): Item? {
        if (o == null || o.s("id").isEmpty()) return null
        return Item(o.s("id"), o.s("uri"), Kind.ARTIST, o.s("name"), "Artist", o.image())
    }

    private fun playlist(o: JSONObject?): Item? {
        if (o == null || o.s("id").isEmpty()) return null
        val owner = o.optJSONObject("owner")?.s("display_name").orEmpty()
        return Item(o.s("id"), o.s("uri"), Kind.PLAYLIST, o.s("name"), if (owner.isEmpty()) "Playlist" else "Playlist · $owner", o.image())
    }

    // ---------- Library and discovery ----------
    suspend fun me(): Me {
        me?.let { return it }
        val o = get("/me")
        return Me(o.s("id"), o.s("display_name").ifEmpty { o.s("id") }).also { me = it }
    }

    fun forget() {
        me = null
    }

    suspend fun playlists(): List<Item> = get("/me/playlists?limit=50").objects("items").mapNotNull { playlist(it) }

    suspend fun recent(): List<Item> =
        get("/me/player/recently-played?limit=30").objects("items").mapNotNull { track(it.optJSONObject("track")) }.distinctBy { it.id }

    suspend fun topArtists(): List<Item> = get("/me/top/artists?limit=12&time_range=short_term").objects("items").mapNotNull { artist(it) }

    suspend fun topTracks(): List<Item> = get("/me/top/tracks?limit=20&time_range=short_term").objects("items").mapNotNull { track(it) }

    suspend fun newReleases(): List<Item> =
        get("/browse/new-releases?limit=20").optJSONObject("albums")?.objects("items")?.mapNotNull { album(it) }.orEmpty()

    suspend fun categories(): List<Category> =
        get("/browse/categories?limit=24").optJSONObject("categories")?.objects("items")?.map {
            Category(it.s("id"), it.s("name"), it.optJSONArray("icons")?.optJSONObject(0)?.s("url"))
        }.orEmpty()

    suspend fun savedAlbums(): List<Item> = get("/me/albums?limit=50").objects("items").mapNotNull { album(it.optJSONObject("album")) }

    suspend fun followedArtists(): List<Item> =
        get("/me/following?type=artist&limit=50").optJSONObject("artists")?.objects("items")?.mapNotNull { artist(it) }.orEmpty()

    suspend fun search(q: String): SearchData {
        val o = get("/search?type=track,artist,album,playlist&limit=8&q=" + URLEncoder.encode(q, "UTF-8"))
        return SearchData(
            tracks = o.optJSONObject("tracks")?.objects("items")?.mapNotNull { track(it) }.orEmpty(),
            artists = o.optJSONObject("artists")?.objects("items")?.mapNotNull { artist(it) }.orEmpty(),
            albums = o.optJSONObject("albums")?.objects("items")?.mapNotNull { album(it) }.orEmpty(),
            playlists = o.optJSONObject("playlists")?.objects("items")?.mapNotNull { playlist(it) }.orEmpty(),
        )
    }

    /** Songs inside a playlist, album, artist (top tracks) or Liked songs. */
    suspend fun tracksOf(item: Item): List<Item> = when (item.kind) {
        Kind.PLAYLIST -> get("/playlists/${item.id}/tracks?limit=100").objects("items")
            .mapNotNull { track(it.optJSONObject("track") ?: it.optJSONObject("item")) }
        Kind.ALBUM -> get("/albums/${item.id}/tracks?limit=50").objects("items").mapNotNull { track(it, item.image) }
        Kind.ARTIST -> get("/artists/${item.id}/top-tracks?market=from_token").objects("tracks").mapNotNull { track(it) }
        Kind.COLLECTION -> get("/me/tracks?limit=50").objects("items").mapNotNull { track(it.optJSONObject("track")) }
        Kind.TRACK -> listOf(item)
    }.distinctBy { it.id }

    // ---------- Playback ----------
    /** The hidden web player's Connect device id. Captured by the bridge, or found in the device list. */
    private suspend fun device(force: Boolean = false): String? {
        if (!force) PlayerEngine.deviceId?.let { return it }
        val list = get("/me/player/devices").objects("devices")
        val web = list.filter { it.s("name").startsWith("Web Player") }
        val d = web.firstOrNull { it.optBoolean("is_active") } ?: web.firstOrNull()
        return d?.s("id")?.takeIf { it.isNotEmpty() }?.also { PlayerEngine.deviceId = it }
    }

    /** Start playback on the hidden player: a context (album/playlist/artist) or a list of track URIs. */
    suspend fun play(contextUri: String?, uris: List<String>?, offsetUri: String?) {
        val body = JSONObject()
        if (contextUri != null) body.put("context_uri", contextUri)
        else if (uris != null) body.put("uris", JSONArray(uris.take(100)))
        if (offsetUri != null) body.put("offset", JSONObject().put("uri", offsetUri))
        val dev = device()
        try {
            call("PUT", "/me/player/play" + (dev?.let { "?device_id=$it" } ?: ""), body)
        } catch (e: ApiException) {
            if (e.code != 404) throw e
            // Device id went stale (player reloaded). Look it up again once.
            PlayerEngine.deviceId = null
            val fresh = device(force = true) ?: throw e
            call("PUT", "/me/player/play?device_id=$fresh", body)
        }
    }

    suspend fun seek(ms: Long) {
        val dev = device()
        call("PUT", "/me/player/seek?position_ms=$ms" + (dev?.let { "&device_id=$it" } ?: ""))
    }

    suspend fun isLiked(trackId: String): Boolean =
        JSONArray(call("GET", "/me/tracks/contains?ids=$trackId") ?: "[]").optBoolean(0)

    suspend fun setLiked(trackId: String, liked: Boolean) {
        call(if (liked) "PUT" else "DELETE", "/me/tracks?ids=$trackId")
    }
}

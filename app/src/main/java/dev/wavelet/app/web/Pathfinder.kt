package dev.wavelet.app.web

import android.util.Log
import dev.wavelet.app.api.ApiException
import dev.wavelet.app.api.Category
import dev.wavelet.app.api.Item
import dev.wavelet.app.api.Kind
import dev.wavelet.app.api.Shelf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Talks to the web player's own GraphQL API (api-partner.spotify.com/pathfinder) through the hidden page.
 *
 * Why: the public Web API (api.spotify.com/v1) rate-limits the web player's token hard (HTTP 429), while
 * pathfinder is what the web player itself uses for every page. Requests run inside the page with the
 * page's own headers (see `__wv.gql` in assets/wavelet.js), so they look exactly like the web player.
 *
 * Operation names and variables are Spotify internals and change now and then. Nothing here depends on
 * the exact response shape: [Gql] walks any JSON and picks out songs, albums, artists and playlists.
 */
object Pathfinder {
    private const val TAG = "Pathfinder"

    class Page(val op: String, val vars: JSONObject, val body: JSONObject)

    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<Pair<Int, String>>>()
    private val latest = ConcurrentHashMap<String, Page>()
    private val pages = MutableSharedFlow<Page>(extraBufferCapacity = 32)

    /** Called by the bridge for every pathfinder response the page fetched on its own. */
    fun onPageResponse(op: String, vars: String, body: String) {
        val page = try {
            Page(op, JSONObject(vars), JSONObject(body))
        } catch (e: Exception) {
            return
        }
        if (page.body.optJSONObject("data") == null) return
        latest[op] = page
        pages.tryEmit(page)
    }

    fun onResult(id: Int, status: Int, body: String) {
        pending.remove(id)?.complete(status to body)
    }

    fun forget() = latest.clear()

    /** The page's most recent response for one of [ops], if it fetched one. */
    fun cached(vararg ops: String): JSONObject? = ops.firstNotNullOfOrNull { latest[it]?.body }

    /** Waits up to [ms] for the page to fetch one of [ops] by itself (it loads Home and Your Library on start). */
    suspend fun await(ms: Long, vararg ops: String): JSONObject? =
        cached(*ops) ?: withTimeoutOrNull(ms) { pages.first { it.op in ops }.body }

    /**
     * Runs [op] with the page's credentials. [vars] are merged over the variables the page last used for it.
     * Returns null if the page doesn't know the operation yet or the call failed; throws on 429.
     */
    suspend fun direct(op: String, vars: JSONObject): JSONObject? {
        val id = ids.getAndIncrement()
        val d = CompletableDeferred<Pair<Int, String>>()
        pending[id] = d
        PlayerEngine.js("__wv.gql($id, ${JSONObject.quote(op)}, $vars)")
        val (status, body) = withTimeoutOrNull(15_000) { d.await() } ?: run {
            pending.remove(id)
            return null
        }
        if (status == 429) throw ApiException(429, "Spotify is limiting requests")
        if (status != 200) {
            if (status != 0) Log.w(TAG, "$op -> $status ${body.take(200)}")
            return null
        }
        val o = try { JSONObject(body) } catch (e: Exception) { return null }
        return if (o.optJSONObject("data") != null) o else null
    }

    /** Opens [path] in the web player and waits for the page to fetch a matching operation by itself. */
    suspend fun viaPage(path: String, ms: Long = 12_000, match: (Page) -> Boolean): JSONObject? = coroutineScope {
        val wait = async(start = CoroutineStart.UNDISPATCHED) { pages.first(match).body }
        PlayerEngine.go(path)
        val r = withTimeoutOrNull(ms) { wait.await() }
        wait.cancel()
        r
    }

    /** Tries each operation name directly, then falls back to opening [path] in the page. */
    suspend fun query(ops: List<String>, vars: JSONObject, path: String?, match: (Page) -> Boolean): JSONObject? {
        for (op in ops) direct(op, vars)?.let { return it }
        return path?.let { viaPage(it, match = match) }
    }

    // ---------------- What the screens need ----------------

    class Home(val greeting: String?, val shelves: List<Shelf>)

    fun home(o: JSONObject): Home {
        val greeting = Gql.find(o, "greeting", 6)?.let { Gql.label(it) }
        val sections = Gql.findArray(o, "sections") ?: JSONArray()
        val shelves = (0 until sections.length()).mapNotNull { i ->
            val s = sections.optJSONObject(i) ?: return@mapNotNull null
            val title = (s.optJSONObject("data")?.let { Gql.label(it.opt("title")) }).orEmpty()
            val items = Gql.items(s.optJSONObject("sectionItems") ?: s)
            if (items.isEmpty()) null else Shelf(title, items)
        }
        return Home(greeting, shelves.ifEmpty { listOf(Shelf("", Gql.items(o))) })
    }

    fun categories(o: JSONObject): List<Category> {
        val out = LinkedHashMap<String, Category>()
        Gql.walk(o) { node ->
            val uri = node.optString("uri")
            if (uri.startsWith("spotify:page:") || uri.startsWith("spotify:genre:")) {
                val title = Gql.label(Gql.find(node, "title", 5)) ?: return@walk true
                if (uri !in out) out[uri] = Category(uri.substringAfterLast(':'), title, Gql.image(node))
                false
            } else true
        }
        return out.values.toList()
    }

    private val searchOps = listOf("searchDesktop", "searchTopResultsList")

    fun searchVars(q: String): JSONObject = JSONObject()
        .put("searchTerm", q).put("offset", 0).put("limit", 10).put("numberOfTopResults", 5)
        .put("includeAudiobooks", false).put("includeArtistHasConcertsField", false)
        .put("includePreReleases", true).put("includeLocalConcertsField", false)

    suspend fun search(q: String): List<Item>? {
        val o = query(searchOps, searchVars(q), "/search/" + android.net.Uri.encode(q)) {
            it.op.startsWith("search") && it.op != "searchSuggestions" && it.vars.optString("searchTerm") == q
        } ?: return null
        return Gql.items(o)
    }

    /** Songs in a playlist, album, artist (top songs) or Liked songs. */
    suspend fun tracksOf(item: Item): List<Item>? {
        val path = PlayerEngine.pathOf(item.uri) ?: return null
        val sameUri = { p: Page -> p.vars.optString("uri") == item.uri }
        val o = when (item.kind) {
            Kind.PLAYLIST -> query(
                listOf("fetchPlaylist", "fetchPlaylistContents"),
                JSONObject().put("uri", item.uri).put("offset", 0).put("limit", 100), path,
            ) { it.op.startsWith("fetchPlaylist") && sameUri(it) }
            Kind.ALBUM -> query(
                listOf("getAlbum"),
                JSONObject().put("uri", item.uri).put("locale", "").put("offset", 0).put("limit", 50), path,
            ) { it.op.contains("Album") && sameUri(it) }
            Kind.ARTIST -> query(
                listOf("queryArtistOverview"),
                JSONObject().put("uri", item.uri).put("locale", "").put("includePrerelease", true), path,
            ) { it.op.contains("Artist") && sameUri(it) }
            Kind.COLLECTION -> query(
                listOf("fetchLibraryTracks"),
                JSONObject().put("offset", 0).put("limit", 100), path,
            ) { it.op == "fetchLibraryTracks" }
            Kind.TRACK -> return listOf(item)
        } ?: return null
        return Gql.items(o, skipUri = item.uri)
            .filter { it.kind == Kind.TRACK }
            .map { if (it.image == null) it.copy(image = item.image) else it }
    }
}

/** Shape-agnostic helpers for pathfinder JSON. */
object Gql {
    private val URI = Regex("^spotify:(track|album|artist|playlist):([A-Za-z0-9]+)$")
    private val IMAGE_KEYS = listOf("coverArt", "albumOfTrack", "images", "visuals", "avatarImage", "image", "artwork", "cardRepresentation", "data", "items")

    /** Depth-first walk. [visit] returns false to skip a node's children. */
    fun walk(node: Any?, visit: (JSONObject) -> Boolean) {
        when (node) {
            is JSONObject -> if (visit(node)) node.keys().forEach { walk(node.opt(it), visit) }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }

    fun find(node: Any?, key: String, depth: Int): Any? {
        if (depth < 0) return null
        when (node) {
            is JSONObject -> {
                if (node.has(key) && !node.isNull(key)) return node.opt(key)
                node.keys().forEach { k -> find(node.opt(k), key, depth - 1)?.let { return it } }
            }
            is JSONArray -> for (i in 0 until node.length()) find(node.opt(i), key, depth - 1)?.let { return it }
        }
        return null
    }

    /** First array under a key named [key] (or under [key].items). */
    fun findArray(node: Any?, key: String): JSONArray? {
        var out: JSONArray? = null
        walk(node) { o ->
            if (out != null) return@walk false
            val v = o.opt(key)
            out = (v as? JSONArray) ?: (v as? JSONObject)?.optJSONArray("items")
            out == null
        }
        return out
    }

    /** Text of a title-like value: a string, or {transformedLabel|text|translatedBaseText|name}. */
    fun label(v: Any?): String? = when (v) {
        is String -> v.takeIf { it.isNotBlank() }
        is JSONObject -> listOf("transformedLabel", "text", "translatedBaseText", "name", "value")
            .firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotBlank() && !v.isNull(k) } }
        else -> null
    }

    /** Best image url near this entity (cover art, avatar, playlist image). */
    fun image(node: JSONObject, depth: Int = 4): String? {
        node.optJSONArray("sources")?.let { a ->
            // Prefer the biggest image up to ~700px wide; sizes are often missing, then take the first.
            var best: String? = null
            var bestW = -1
            for (i in 0 until a.length()) {
                val s = a.optJSONObject(i) ?: continue
                val url = s.optString("url")
                val w = s.optInt("width", 0)
                if (url.startsWith("http") && (best == null || (w in (bestW + 1)..700))) {
                    best = url
                    bestW = w
                }
            }
            if (best != null) return best
        }
        node.optString("url").takeIf { it.startsWith("http") }?.let { return it }
        if (depth == 0) return null
        for (k in IMAGE_KEYS) {
            when (val v = node.opt(k)) {
                is JSONObject -> image(v, depth - 1)?.let { return it }
                is JSONArray -> v.optJSONObject(0)?.let { first -> image(first, depth - 1)?.let { return it } }
            }
        }
        return null
    }

    private fun names(v: Any?): List<String> {
        val a = (v as? JSONObject)?.optJSONArray("items") ?: (v as? JSONArray) ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            label(o.optJSONObject("profile")?.opt("name")) ?: label(o.opt("name"))
                ?: o.optJSONObject("data")?.let { d -> label(d.optJSONObject("profile")?.opt("name")) ?: label(d.opt("name")) }
        }
    }

    /** Turns one JSON node into an [Item] if it is a song, album, artist or playlist. */
    fun entity(node: JSONObject): Item? {
        val rawUri = node.optString("uri").ifEmpty { node.optString("_uri") }
        val m = URI.matchEntire(rawUri) ?: return null
        val f = if (node.has("name") || node.has("profile")) node else node.optJSONObject("data") ?: node
        val title = label(f.opt("name")) ?: label(f.optJSONObject("profile")?.opt("name")) ?: return null
        val kind = when (m.groupValues[1]) {
            "track" -> Kind.TRACK
            "album" -> Kind.ALBUM
            "artist" -> Kind.ARTIST
            else -> Kind.PLAYLIST
        }
        val artists = names(f.opt("artists")).ifEmpty { names(f.opt("firstArtist")) }
        val subtitle = when (kind) {
            Kind.TRACK -> artists.joinToString(", ")
            Kind.ALBUM -> {
                val type = when (f.optString("type").uppercase()) {
                    "SINGLE" -> "Single"
                    "EP" -> "EP"
                    "COMPILATION" -> "Compilation"
                    else -> "Album"
                }
                if (artists.isEmpty()) type else "$type · " + artists.joinToString(", ")
            }
            Kind.ARTIST -> "Artist"
            else -> {
                val owner = label(f.optJSONObject("ownerV2")?.optJSONObject("data")?.opt("name"))
                    ?: label(f.optJSONObject("owner")?.opt("name"))
                if (owner == null) "Playlist" else "Playlist · $owner"
            }
        }
        return Item(m.groupValues[2], rawUri, kind, title, subtitle, image(f))
    }

    /** Every song/album/artist/playlist in [root], in order, without duplicates. Doesn't look inside an entity. */
    fun items(root: Any?, skipUri: String? = null): List<Item> {
        val out = LinkedHashMap<String, Item>()
        walk(root) { node ->
            val uri = node.optString("uri").ifEmpty { node.optString("_uri") }
            if (uri.isNotEmpty() && uri == skipUri) return@walk true
            val e = entity(node)
            if (e != null) {
                if (e.uri !in out) out[e.uri] = e
                false
            } else true
        }
        return out.values.toList()
    }
}

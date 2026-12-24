package dev.wavelet.app.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.wavelet.app.HistoryEntry
import dev.wavelet.app.Prefs
import dev.wavelet.app.ScreenCache
import dev.wavelet.app.Session
import dev.wavelet.app.api.Category
import dev.wavelet.app.api.Item
import dev.wavelet.app.api.Kind
import dev.wavelet.app.api.SearchData
import dev.wavelet.app.api.Shelf
import dev.wavelet.app.pair.PairClient
import dev.wavelet.app.service.PlaybackService
import dev.wavelet.app.web.AccountPage
import dev.wavelet.app.web.EngineEvent
import dev.wavelet.app.web.Phase
import dev.wavelet.app.web.PlayerEngine
import dev.wavelet.app.web.PlayerException
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Loading state for one screen section. */
data class Section<T>(val loading: Boolean = true, val data: T? = null, val error: String? = null)

/** [quick] fills the tile grid at the top; empty means "use the library's playlists". */
data class HomeData(val greeting: String?, val quick: List<Item>, val shelves: List<Shelf>)
data class DiscoverData(val shelves: List<Shelf>, val categories: List<Category>)
data class LibraryData(val playlists: List<Item>, val albums: List<Item>, val artists: List<Item>)
data class QualityOption(val value: String, val label: String)

/** What Spotify's own quality menu offers this account. [asked]: the page has answered at least once. */
data class QualityState(
    val loading: Boolean = false,
    val asked: Boolean = false,
    val options: List<QualityOption> = emptyList(),
    val current: String = "",
    val label: String = "",
)

data class ToastMsg(val text: String, val icon: ImageVector?, val id: Long = System.nanoTime())

enum class LibFilter(val label: String) { PLAYLISTS("Playlists"), ALBUMS("Albums"), ARTISTS("Artists") }

@OptIn(FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    enum class Tab { HOME, DISCOVER, SEARCH, LIBRARY, SETTINGS }

    companion object {
        private const val TAG = "MainViewModel"
        private const val HOME_SHELVES = 5
        val LIKED = Item("liked", "spotify:collection:tracks", Kind.COLLECTION, "Liked songs", "Playlist", null)
    }

    // ---- Navigation (Compose state) ----
    var tab by mutableStateOf(Tab.HOME)
        private set
    var detail by mutableStateOf<Item?>(null)
        private set
    var showNow by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    /** The phone's "Play on TV" card. */
    var showShare by mutableStateOf(false)
    var accountPage by mutableStateOf<AccountPage?>(null)
    var libFilter by mutableStateOf(LibFilter.PLAYLISTS)
    var liked by mutableStateOf(false)
        private set
    var toast by mutableStateOf<ToastMsg?>(null)
        private set

    // ---- Data ----
    val home = MutableStateFlow(Section<HomeData>())
    val discover = MutableStateFlow(Section<DiscoverData>())
    val library = MutableStateFlow(Section<LibraryData>())
    val detailState = MutableStateFlow(Section<List<Item>>())
    val query = MutableStateFlow("")
    val results = MutableStateFlow(Section<SearchData>(loading = false))

    private var detailJob: Job? = null
    private var searchJob: Job? = null

    init {
        viewModelScope.launch { dev.wavelet.app.share.ShareService.messages.collect { showToast(it) } }
        viewModelScope.launch {
            Prefs.loggedIn.collectLatest { loggedIn ->
                if (loggedIn) {
                    accountPage = null
                    refreshAll()
                }
            }
        }
        viewModelScope.launch {
            PlayerEngine.events.collect { e ->
                when (e) {
                    EngineEvent.LoggedOut -> if (Prefs.loggedIn.value) {
                        logout()
                        showToast("Spotify says nobody is logged in. The login expired or wasn't accepted: log in again.")
                    }
                    EngineEvent.AdBlocked -> showToast("Skipping an audio ad", Icons.Rounded.Shield)
                }
            }
        }
        viewModelScope.launch {
            // The web player's library says if the current song is saved.
            PlayerEngine.state.map { it.trackId to it.liked }.distinctUntilChanged().collect { (id, saved) ->
                liked = id.isNotEmpty() && saved == 1
            }
        }
        viewModelScope.launch {
            query.debounce(350).distinctUntilChanged().collect { runSearch(it) }
        }
        viewModelScope.launch {
            // The player came back (it retries by itself, and when the network returns): fill the
            // screens that failed while it was down.
            PlayerEngine.status.map { it.phase }.distinctUntilChanged().collect { phase ->
                if (phase == Phase.READY && Prefs.loggedIn.value) {
                    if (home.value.failed()) loadHome()
                    if (discover.value.failed()) loadDiscover()
                    if (library.value.failed()) loadLibrary()
                    if (detail != null && detailState.value.failed()) reloadDetail()
                }
            }
        }
    }

    private fun Section<*>.failed() = !loading && error != null

    // ---- Navigation ----
    fun selectTab(t: Tab) {
        tab = t
        closeDetail()
    }

    fun open(item: Item) {
        if (item.kind == Kind.TRACK) {
            playTrack(item)
            return
        }
        detail = item
        reloadDetail()
    }

    fun closeDetail() {
        detail = null
        detailJob?.cancel()
    }

    fun reloadDetail() {
        val d = detail ?: return
        detailJob?.cancel()
        detailState.value = Section()
        detailJob = load(detailState, "tracks:" + d.uri, { page("tracks", JSONObject().put("uri", d.uri)) }) { items(it.optJSONArray("items")) }
    }

    // ---- Loading ----
    // Every screen is filled by wavelet.js inside the hidden web player, which asks Spotify with the
    // web player's own client and hands back plain lists (see api.* in that file).

    private suspend fun page(name: String, args: JSONObject = JSONObject()): JSONObject =
        JSONObject(PlayerEngine.call(name, args, 45_000))

    private fun items(a: JSONArray?): List<Item> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Item.fromJson(it) } }

    /** Home shows the first few shelves of Spotify's home feed; Discover gets the rest. */
    private var moreShelves: List<Shelf> = emptyList()

    fun refreshAll() {
        loadHome()
        loadDiscover()
        loadLibrary()
    }

    fun loadHome(): Job = load(home, "home", { page("home", JSONObject().put("timeZone", TimeZone.getDefault().id)) }) { o ->
        val arr = o.optJSONArray("shelves") ?: JSONArray()
        val shelves = (0 until arr.length()).mapNotNull { i ->
            val sh = arr.optJSONObject(i) ?: return@mapNotNull null
            Shelf(sh.optString("title"), items(sh.optJSONArray("items"))).takeIf { it.items.isNotEmpty() }
        }
        // Spotify's first shelf is usually the untitled shortcuts grid.
        val first = shelves.firstOrNull()
        val quick = if (first != null && first.title.isBlank()) first.items else emptyList()
        val rest = shelves.filter { it.title.isNotBlank() }
        moreShelves = rest.drop(HOME_SHELVES)
        // Discover shows the shelves Home has no room for: keep it in step.
        discover.value.data?.let { d -> if (d.shelves != moreShelves) discover.value = discover.value.copy(data = d.copy(shelves = moreShelves)) }
        HomeData(o.optString("greeting").ifBlank { null }, quick, rest.take(HOME_SHELVES))
    }

    fun loadDiscover() = load(discover, "browse", { page("browse") }) { o ->
        val arr = o.optJSONArray("categories") ?: JSONArray()
        val categories = (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            Category(c.optString("id"), c.optString("name"), c.optString("image").ifEmpty { null })
        }
        DiscoverData(moreShelves, categories)
    }

    fun loadLibrary() = load(library, "library", { page("library") }) { o ->
        LibraryData(items(o.optJSONArray("playlists")), items(o.optJSONArray("albums")), items(o.optJSONArray("artists")))
    }

    /**
     * Fills one screen. What was saved the last time ([ScreenCache], under [key]) is shown at once,
     * so the app has something on screen before Spotify's page has even started; the fresh answer
     * from [fetch] replaces it when it arrives and is saved for the next time. [parse] turns either
     * into what the screen shows.
     */
    private fun <T> load(flow: MutableStateFlow<Section<T>>, key: String, fetch: suspend () -> JSONObject, parse: (JSONObject) -> T): Job =
        viewModelScope.launch {
            flow.value = flow.value.copy(loading = true, error = null)
            if (flow.value.data == null) {
                val saved = withContext(Dispatchers.IO) { ScreenCache.read(key) }
                val old = saved?.let { text -> try { parse(JSONObject(text)) } catch (e: Exception) { null } }
                if (old != null && flow.value.data == null) flow.value = Section(true, old, null)
            }
            flow.value = try {
                val fresh = fetch()
                val data = parse(fresh)
                // Not after a log-out that happened meanwhile: the next account must not see it.
                if (Prefs.loggedIn.value) withContext(Dispatchers.IO) { ScreenCache.write(key, fresh.toString()) }
                Section(false, data, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "load failed", e)
                Section(false, flow.value.data, friendly(e))
            }
        }

    private fun friendly(e: Exception): String = when (e) {
        is PlayerException -> e.message ?: "Spotify's player didn't answer."
        else -> "Something went wrong (${e.javaClass.simpleName}). Try again."
    }

    // ---- Search ----
    fun setQuery(q: String) {
        query.value = q
    }

    fun submitSearch() {
        val q = query.value.trim()
        if (q.isNotEmpty()) Prefs.addHistory(HistoryEntry(query = q))
    }

    fun retrySearch() = runSearch(query.value)

    private fun runSearch(q: String) {
        searchJob?.cancel()
        if (q.isBlank()) {
            results.value = Section(false, null)
            return
        }
        searchJob = viewModelScope.launch {
            results.value = Section(true, results.value.data)
            results.value = try {
                val o = page("search", JSONObject().put("q", q))
                Section(
                    false,
                    SearchData(
                        tracks = items(o.optJSONArray("tracks")),
                        artists = items(o.optJSONArray("artists")),
                        albums = items(o.optJSONArray("albums")),
                        playlists = items(o.optJSONArray("playlists")),
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Section(false, null, friendly(e))
            }
        }
    }

    fun openFromSearch(item: Item) {
        Prefs.addHistory(HistoryEntry(item = item))
        open(item)
    }

    fun openHistory(e: HistoryEntry) {
        Prefs.addHistory(e)
        if (e.query != null) query.value = e.query else e.item?.let { open(it) }
    }

    fun searchFor(text: String) {
        selectTab(Tab.SEARCH)
        query.value = text
        Prefs.addHistory(HistoryEntry(query = text))
    }

    fun clearHistory() {
        Prefs.clearHistory()
        showToast("Search history cleared", Icons.Rounded.History)
    }

    // ---- Playback ----
    private var playJob: Job? = null

    /**
     * Asks the web player to play. [context] is a list (playlist, album, artist, Liked songs) or a
     * single song; [track] is the song to start at inside the list. If no sound starts, the user
     * is told why (see started() in wavelet.js).
     */
    private fun startPlayback(context: String, track: Item?) {
        playJob?.cancel()
        playJob = viewModelScope.launch {
            if (PlayerEngine.status.value.phase != Phase.READY) showToast("Spotify's player is still starting…", Icons.Rounded.PlayArrow)
            val args = JSONObject().put("context", context)
            if (track != null && track.uri != context) args.put("track", track.uri)
            try {
                val r = JSONObject(PlayerEngine.call("play", args, 60_000))
                if (!r.optBoolean("started")) {
                    PlayerEngine.log("play did not start: $r")
                    showToast(whyNotPlaying(r))
                } else if (args.has("track") && !r.optBoolean("picked", true)) {
                    showToast("Spotify wouldn't start at that song, so the list plays in its own order.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlayerEngine.log("play failed: ${e.message}")
                showToast("Couldn't play: " + friendly(e))
            }
        }
    }

    private fun whyNotPlaying(r: JSONObject): String {
        val drm = r.optJSONObject("drm")
        val device = r.optJSONObject("device")
        val relay = r.optJSONObject("relay")
        val refused = r.optInt("refused")
        return when {
            // The page's player is off because the keys for protected audio can't be made: no command was sent.
            r.optBoolean("off") ->
                PlayerEngine.protectedAudioNote
                    ?: ("This device can't make the keys for Spotify's protected audio, so nothing can play here yet. " +
                        "Settings › Player › Copy details says why.")
            // The device has Widevine, but the page couldn't open it: updating WebView doesn't help there.
            drm != null && !drm.optBoolean("ok", true) && "MediaCrypto" in drm.optString("error") ->
                "Protected audio couldn't start on this device (${drm.optString("error").take(80)}). " +
                    "Restart the player in Settings › Player; if it keeps happening, send Copy details."
            drm != null && !drm.optBoolean("ok", true) ->
                "This device can't play Spotify's protected audio (${drm.optString("error").take(80)}). " +
                    "Update Android System WebView in the Play Store."
            r.optBoolean("ad") -> "Spotify is playing an ad first. Your music starts right after."
            refused != 0 -> "Spotify refused to play that on this account (code $refused). Try another song or list."
            device != null && device.optBoolean("disabled") ->
                "Spotify's player switched itself off on this device, so nothing can play. See Settings › Player."
            device != null && device.optString("elsewhere").isNotEmpty() ->
                "Spotify is still playing on ${device.optString("elsewhere")}. Tap play again to move it here."
            r.optBoolean("lost") || (relay != null && relay.optString("mode") == "on" && !relay.optBoolean("joined")) ->
                "Spotify doesn't know this device yet. Try again in a few seconds, or restart the player in Settings."
            r.optBoolean("playing") -> "Spotify accepted it, but no sound has started yet. Check your connection."
            else -> "Spotify didn't start playing. See Settings › Player for details."
        }
    }

    fun playTrack(t: Item) = startPlayback(t.uri, null)

    /** Songs that don't share a list (search results, a shelf): start the picked one. */
    fun playList(list: List<Item>, start: Item) = startPlayback(start.uri, null)

    fun playContext(ctx: Item, tracks: List<Item>, start: Item?) = startPlayback(ctx.uri, start)

    fun seek(sec: Int) {
        viewModelScope.launch {
            try {
                PlayerEngine.call("seek", JSONObject().put("ms", sec * 1000L), 10_000)
            } catch (e: PlayerException) {
                Log.w(TAG, "seek failed", e)
            }
        }
    }

    fun toggleLike() {
        val id = PlayerEngine.state.value.trackId
        if (id.isEmpty()) return
        val on = !liked
        liked = on
        viewModelScope.launch {
            try {
                PlayerEngine.call("like", JSONObject().put("uri", "spotify:track:$id").put("on", on), 15_000)
                showToast(if (on) "Added to Liked songs" else "Removed from Liked songs", Icons.Rounded.Favorite)
            } catch (e: PlayerException) {
                liked = !on
                showToast("Couldn't update Liked songs: ${e.message}")
            }
        }
    }

    // ---- Player status (Settings) ----
    /** Result of the last "Test playback" in Settings. */
    var playerCheck by mutableStateOf<String?>(null)
        private set

    fun checkPlayer() {
        playerCheck = "Checking…"
        viewModelScope.launch {
            playerCheck = try {
                val o = JSONObject(PlayerEngine.call("status", timeoutMs = 20_000))
                PlayerEngine.log("status: $o")
                val drm = o.optJSONObject("drm")
                val relay = o.optJSONObject("relay")
                when {
                    o.optBoolean("anonymous") -> "Spotify's page isn't logged in."
                    drm != null && !drm.optBoolean("ok", true) -> {
                        // Looks at the device's Widevine outside of the WebView; the findings land in Copy details.
                        PlayerEngine.checkWidevine()
                        PlayerEngine.protectedAudioNote
                            ?: "Protected audio doesn't work here: ${drm.optString("error").take(100)}. Copy details has more in a few seconds."
                    }
                    o.optJSONObject("device")?.optBoolean("disabled") == true -> "Spotify's player switched itself off on this device."
                    relay != null && relay.optString("mode") == "on" && !relay.optBoolean("registered") ->
                        "The page is up, but Spotify hasn't registered it as a device yet. Try again in a moment."
                    else -> "Working. Spotify web player ${o.optString("version")}, ${o.optInt("operations")} operations known."
                }
            } catch (e: PlayerException) {
                e.message
            }
        }
    }

    fun retryPlayer() {
        PlayerEngine.reload()
        refreshAll()
    }

    // ---- Audio quality ----
    // The choices are Spotify's own (its web player's Settings page, read by wavelet.js): the app
    // shows what the account is offered and picks there. Free accounts are offered nothing.
    var quality by mutableStateOf(QualityState())
        private set
    var qualityOpen by mutableStateOf(false)

    private fun qualityFrom(o: JSONObject): QualityState {
        val arr = o.optJSONArray("available") ?: JSONArray()
        val options = (0 until arr.length()).mapNotNull { i ->
            val x = arr.optJSONObject(i) ?: return@mapNotNull null
            QualityOption(x.optString("value"), x.optString("label").ifBlank { x.optString("value") })
        }
        return QualityState(false, true, options, o.optString("current"), o.optString("label"))
    }

    fun loadQuality() {
        if (quality.loading) return
        quality = quality.copy(loading = true)
        viewModelScope.launch {
            quality = try {
                qualityFrom(JSONObject(PlayerEngine.call("quality", JSONObject(), 30_000)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlayerEngine.log("quality: ${e.message}")
                quality.copy(loading = false)
            }
        }
    }

    fun pickQuality(option: QualityOption) {
        if (quality.loading) return
        quality = quality.copy(loading = true)
        viewModelScope.launch {
            try {
                val o = JSONObject(PlayerEngine.call("setQuality", JSONObject().put("value", option.value), 30_000))
                quality = qualityFrom(o)
                qualityOpen = false
                showToast(
                    if (o.optBoolean("ok")) "Audio quality: ${option.label}. It applies from the next song."
                    else "Spotify's player didn't take that choice.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                quality = quality.copy(loading = false)
                showToast("Couldn't change the quality: " + friendly(e))
            }
        }
    }

    // ---- Settings ----
    fun setAdblock(on: Boolean) {
        Prefs.setAdblock(on)
        PlayerEngine.setAdblock(on)
        showToast(if (on) "Ad blocker on" else "Ad blocker off", if (on) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator)
    }

    fun setDynamicColor(on: Boolean) {
        Prefs.setDynamicColor(on)
        showToast(if (on) "Dynamic color on" else "Dynamic color off", Icons.Rounded.Palette)
    }

    fun logout() {
        PlaybackService.stop(getApplication())
        PlayerEngine.reset()
        Session.clear()
        ScreenCache.clear()
        moreShelves = emptyList()
        selectTab(Tab.HOME)
        showNow = false
        showSettings = false
        accountPage = null
        home.value = Section()
        discover.value = Section()
        library.value = Section()
        query.value = ""
        playerCheck = null
        quality = QualityState()
        qualityOpen = false
    }

    /** Phone side of QR login: scan the TV's code and send it this phone's sp_dc. */
    fun scanTv(ctx: Context) {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, opts).startScan()
            .addOnSuccessListener { code -> code.rawValue?.let { sendToTv(it) } }
            .addOnFailureListener {
                showToast("The scanner isn't available. Open the link shown under the TV's code in your phone's browser instead.")
            }
    }

    private fun sendToTv(raw: String) {
        val sp = Session.current()
        if (sp == null) {
            showToast("Log in on this phone first.")
            return
        }
        viewModelScope.launch {
            val error = PairClient.send(getApplication(), raw, sp)
            showToast(error ?: "Your TV is logged in", if (error == null) Icons.Rounded.Tv else null)
        }
    }

    fun showToast(text: String, icon: ImageVector? = null) {
        val m = ToastMsg(text, icon)
        toast = m
        viewModelScope.launch {
            delay(if (text.length > 110) 7000 else if (text.length > 60) 4200 else 2600)
            if (toast?.id == m.id) toast = null
        }
    }
}

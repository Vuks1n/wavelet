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
import dev.wavelet.app.Session
import dev.wavelet.app.api.ApiException
import dev.wavelet.app.api.Category
import dev.wavelet.app.api.Item
import dev.wavelet.app.api.Kind
import dev.wavelet.app.api.SearchData
import dev.wavelet.app.api.Shelf
import dev.wavelet.app.api.SpotifyApi
import dev.wavelet.app.pair.PairClient
import dev.wavelet.app.service.PlaybackService
import dev.wavelet.app.web.EngineEvent
import dev.wavelet.app.web.Gql
import dev.wavelet.app.web.Pathfinder
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import java.util.TimeZone

/** Loading state for one screen section. */
data class Section<T>(val loading: Boolean = true, val data: T? = null, val error: String? = null)

/** [quick] fills the tile grid at the top; empty means "use the library's playlists". */
data class HomeData(val greeting: String?, val quick: List<Item>, val shelves: List<Shelf>)
data class DiscoverData(val shelves: List<Shelf>, val categories: List<Category>)
data class LibraryData(val playlists: List<Item>, val albums: List<Item>, val artists: List<Item>)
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
    var webLogin by mutableStateOf(false)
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
        viewModelScope.launch {
            Prefs.loggedIn.collectLatest { loggedIn ->
                if (loggedIn) refreshAll()
            }
        }
        viewModelScope.launch {
            PlayerEngine.events.collect { e ->
                when (e) {
                    EngineEvent.LoggedOut -> if (Prefs.loggedIn.value) {
                        logout()
                        showToast("Your session expired. Log in again.")
                    }
                    EngineEvent.AdBlocked -> showToast("Skipped an audio ad", Icons.Rounded.Shield)
                }
            }
        }
        viewModelScope.launch {
            // The web player's own heart button says if the song is saved; ask the Web API only if it isn't there.
            PlayerEngine.state.map { it.trackId to it.liked }.distinctUntilChanged().collectLatest { (id, saved) ->
                liked = when {
                    id.isEmpty() -> false
                    saved >= 0 -> saved == 1
                    else -> soft(false) { SpotifyApi.isLiked(id) }
                }
            }
        }
        viewModelScope.launch {
            query.debounce(350).distinctUntilChanged().collect { runSearch(it) }
        }
    }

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
        detailJob = load(detailState) { Pathfinder.tracksOf(d) ?: SpotifyApi.tracksOf(d) }
    }

    // ---- Loading ----
    // Screens come from the web player's own API (Pathfinder), mostly from responses the hidden page
    // already fetched for itself, so opening the app costs Spotify almost no extra requests.
    // The public Web API is only a fallback: it rate-limits the web player's token (429).

    /** Home shows the first few shelves of Spotify's home feed; Discover gets the rest. */
    private var moreShelves: List<Shelf> = emptyList()

    fun refreshAll() {
        viewModelScope.launch {
            loadHome().join()
            loadDiscover()
        }
        loadLibrary()
    }

    private val homeVars get() = JSONObject().put("timeZone", TimeZone.getDefault().id)

    fun loadHome(): Job = load(home) {
        val o = Pathfinder.await(25_000, "home") ?: Pathfinder.direct("home", homeVars)
        if (o != null) {
            val h = Pathfinder.home(o)
            // Spotify's first shelf is usually the untitled shortcuts grid.
            val first = h.shelves.firstOrNull()
            val quick = if (first != null && first.title.isBlank()) first.items else emptyList()
            val rest = h.shelves.filter { it.title.isNotBlank() }
            moreShelves = rest.drop(HOME_SHELVES)
            HomeData(h.greeting, quick, rest.take(HOME_SHELVES))
        } else {
            moreShelves = emptyList()
            val recent = SpotifyApi.recent()
            HomeData(null, emptyList(), listOf(Shelf("Recently played", recent)))
        }
    }

    fun loadDiscover() = load(discover) {
        val browse = Pathfinder.query(listOf("browseAll"), browseVars(), "/search") { it.op == "browseAll" }
        val data = DiscoverData(moreShelves, browse?.let { Pathfinder.categories(it) }.orEmpty())
        if (data.shelves.isEmpty() && data.categories.isEmpty()) throw IOException("Couldn't load Discover")
        data
    }

    private fun browseVars() = JSONObject()
        .put("pagePagination", JSONObject().put("offset", 0).put("limit", 10))
        .put("sectionPagination", JSONObject().put("offset", 0).put("limit", 99))

    fun loadLibrary() = load(library) {
        var o = Pathfinder.await(20_000, "libraryV3")
        // The page's sidebar loads the first page only; ask for more if it looks cut off.
        if (o == null || Gql.items(o).size >= 45) {
            o = soft<JSONObject?>(null) { Pathfinder.direct("libraryV3", JSONObject().put("offset", 0).put("limit", 300)) } ?: o
        }
        if (o != null) {
            val all = Gql.items(o)
            LibraryData(all.filter { it.kind == Kind.PLAYLIST }, all.filter { it.kind == Kind.ALBUM }, all.filter { it.kind == Kind.ARTIST })
        } else {
            LibraryData(SpotifyApi.playlists(), soft(emptyList()) { SpotifyApi.savedAlbums() }, soft(emptyList()) { SpotifyApi.followedArtists() })
        }
    }

    private fun <T> load(flow: MutableStateFlow<Section<T>>, block: suspend () -> T): Job = viewModelScope.launch {
        flow.value = flow.value.copy(loading = true, error = null)
        flow.value = try {
            Section(false, block(), null)
        } catch (e: TimeoutCancellationException) {
            Section(false, flow.value.data, "The player is taking too long to start. Check your connection and try again.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "load failed", e)
            Section(false, flow.value.data, friendly(e))
        }
    }

    /** Runs a call that's allowed to fail without failing the whole screen. */
    private suspend fun <T> soft(default: T, f: suspend () -> T): T = try {
        f()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "optional call failed", e)
        default
    }

    private fun friendly(e: Exception): String = when {
        e is ApiException && (e.code == 401 || e.code == 403) -> "Spotify rejected the request (${e.code}). Try logging out and back in."
        e is ApiException && e.code == 429 -> "Spotify is limiting requests right now. Try again " +
            (if (e.retryAfter > 90) "in ${(e.retryAfter + 59) / 60} minutes." else "in a minute.")
        e is ApiException -> e.message ?: "Spotify returned an error."
        e is IOException -> "Couldn't connect. Check your internet and try again."
        else -> e.message ?: "Something went wrong. Try again."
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
                val found = Pathfinder.search(q)
                Section(false, if (found != null) SearchData(
                    tracks = found.filter { it.kind == Kind.TRACK },
                    artists = found.filter { it.kind == Kind.ARTIST },
                    albums = found.filter { it.kind == Kind.ALBUM },
                    playlists = found.filter { it.kind == Kind.PLAYLIST },
                ) else SpotifyApi.search(q))
            } catch (e: TimeoutCancellationException) {
                Section(false, null, "The player is taking too long to start. Try again.")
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
    /**
     * Three ways to start playback, best first:
     * 1. the web player's own player service (any song inside any list, no Web API request),
     * 2. the Web API (rate limited, but works when the page's services aren't reachable),
     * 3. open the item's page in the web player and press play there.
     * [context] is the list (or the song itself), [track] the song to start at inside it.
     */
    private fun startPlayback(context: String, track: Item?, webApi: suspend () -> Unit) = viewModelScope.launch {
        val args = JSONObject().put("context", context)
        if (track != null && track.uri != context) args.put("track", track.uri)
        if (PlayerEngine.call("play", args)) return@launch
        try {
            webApi()
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            Log.w(TAG, "Web API playback failed, using the web player page", e)
            PlayerEngine.openAndPlay(context, track?.id)
            showToast("Starting playback…", Icons.Rounded.PlayArrow)
        }
    }

    fun playTrack(t: Item) = startPlayback(t.uri, null) { SpotifyApi.play(null, listOf(t.uri), null) }

    /** Songs that don't share a list (search results, a shelf): start the picked one. */
    fun playList(list: List<Item>, start: Item) = startPlayback(start.uri, null) {
        SpotifyApi.play(null, list.filter { it.kind == Kind.TRACK }.map { it.uri }, start.uri)
    }

    fun playContext(ctx: Item, tracks: List<Item>, start: Item?) = startPlayback(ctx.uri, start) {
        when (ctx.kind) {
            Kind.PLAYLIST, Kind.ALBUM -> SpotifyApi.play(ctx.uri, null, start?.uri)
            Kind.ARTIST ->
                if (start == null) SpotifyApi.play(ctx.uri, null, null)
                else SpotifyApi.play(null, tracks.map { it.uri }, start.uri)
            else -> {
                if (tracks.isEmpty()) throw IOException("Nothing to play")
                SpotifyApi.play(null, tracks.map { it.uri }, (start ?: tracks.first()).uri)
            }
        }
    }

    fun seek(sec: Int) {
        viewModelScope.launch {
            if (!PlayerEngine.call("seek", JSONObject().put("ms", sec * 1000L))) soft(Unit) { SpotifyApi.seek(sec * 1000L) }
        }
    }

    fun toggleLike() {
        val id = PlayerEngine.state.value.trackId
        if (id.isEmpty()) return
        val on = !liked
        liked = on
        viewModelScope.launch {
            try {
                if (!PlayerEngine.call("like", JSONObject().put("uri", "spotify:track:$id").put("on", on))) {
                    SpotifyApi.setLiked(id, on)
                }
                showToast(if (on) "Added to Liked songs" else "Removed from Liked songs", Icons.Rounded.Favorite)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Web API refused (often rate limited): press the web player's own heart instead.
                // Only for saving: on newer web players the saved button opens a menu instead of unsaving.
                if (on) {
                    PlayerEngine.js("var b=__wv.likeButton();if(b)b.click()")
                    showToast("Added to Liked songs", Icons.Rounded.Favorite)
                } else {
                    liked = true
                    showToast("Couldn't update Liked songs. Try again later.")
                }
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
        Pathfinder.forget()
        Session.clear()
        selectTab(Tab.HOME)
        showNow = false
        showSettings = false
        webLogin = false
        home.value = Section()
        discover.value = Section()
        library.value = Section()
        query.value = ""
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
            val error = PairClient.send(raw, sp)
            showToast(error ?: "Your TV is logged in", if (error == null) Icons.Rounded.Tv else null)
        }
    }

    fun showToast(text: String, icon: ImageVector? = null) {
        val m = ToastMsg(text, icon)
        toast = m
        viewModelScope.launch {
            delay(if (text.length > 60) 4200 else 2600)
            if (toast?.id == m.id) toast = null
        }
    }
}

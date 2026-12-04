package dev.wavelet.app.web

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.wavelet.app.BuildConfig
import dev.wavelet.app.Prefs
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** What the hidden web player is doing right now. Times are in seconds. */
data class NowPlaying(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val art: String = "",
    val trackId: String = "",
    val playing: Boolean = false,
    val pos: Int = 0,
    val dur: Int = 0,
    val ad: Boolean = false,
    /** 1 saved in Liked songs, 0 not saved, -1 unknown (read from the web player's heart button). */
    val liked: Int = -1,
    val shuffle: Boolean = false,
    val repeat: Boolean = false,
) {
    val hasTrack: Boolean get() = title.isNotEmpty() || ad
}

sealed interface EngineEvent {
    data object LoggedOut : EngineEvent
    data object AdBlocked : EngineEvent
}

/** Pretend to be desktop Chrome on Linux (the SpotiDuck/Spotifuck approach). The JS half is in assets/wavelet.js. */
object Spoof {
    const val UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
}

/**
 * Owns the single hidden WebView that runs open.spotify.com and actually plays the audio.
 *
 * The WebView lives for the whole process (created with a MutableContextWrapper) so playback
 * keeps going when the activity is gone; [dev.wavelet.app.service.PlaybackService] keeps the
 * process alive. The native UI never shows this WebView: it is attached invisibly behind the UI.
 */
@SuppressLint("SetJavaScriptEnabled", "StaticFieldLeak")
object PlayerEngine {
    private const val TAG = "PlayerEngine"
    const val HOME = "https://open.spotify.com/"

    private lateinit var app: Application
    lateinit var script: String
        private set
    private val wrapper by lazy { MutableContextWrapper(app) }
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var loaded = false
    private var docStart = false
    private var playPageAfterLoad = false
    private var playTrackAfterLoad: String? = null

    val state = MutableStateFlow(NowPlaying())
    val token = MutableStateFlow<String?>(null)
    /** Bumped when the WebView renderer dies and a new WebView must be attached. */
    val generation = MutableStateFlow(0)
    val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
    @Volatile var deviceId: String? = null

    fun init(a: Application) {
        app = a
        script = a.assets.open("wavelet.js").bufferedReader().use { it.readText() }
    }

    /** Returns the hidden WebView, detached from any old parent, ready to be added to [host]'s view tree. */
    fun obtain(host: Context): WebView {
        wrapper.baseContext = host
        val w = web ?: create().also { web = it }
        (w.parent as? ViewGroup)?.removeView(w)
        return w
    }

    /** The activity let go of the WebView; stop holding on to that activity. */
    fun released() {
        wrapper.baseContext = app
    }

    fun start() {
        val w = web ?: return
        if (!loaded) {
            loaded = true
            w.loadUrl(HOME)
        }
    }

    /** Log out: forget the session and unload the player. Call on the main thread. */
    fun reset() {
        token.value = null
        deviceId = null
        state.value = NowPlaying()
        loaded = false
        web?.loadUrl("about:blank")
    }

    // ---- Controls (clicks inside the web player) ----
    fun js(code: String) {
        main.post { web?.evaluateJavascript("try{$code}catch(e){}", null) }
    }

    private val callIds = java.util.concurrent.atomic.AtomicInteger(1)
    private val calls = java.util.concurrent.ConcurrentHashMap<Int, kotlinx.coroutines.CompletableDeferred<Boolean>>()

    /**
     * Asks the web player's own services (player, library) to do something; see `__wv.call` in wavelet.js.
     * Returns false if they aren't reachable or refused, so the caller can fall back.
     */
    suspend fun call(name: String, args: JSONObject, timeoutMs: Long = 8_000): Boolean {
        val id = callIds.getAndIncrement()
        val d = kotlinx.coroutines.CompletableDeferred<Boolean>()
        calls[id] = d
        js("__wv.call($id, ${JSONObject.quote(name)}, $args)")
        val ok = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { d.await() } ?: false
        calls.remove(id)
        return ok
    }

    internal fun onCall(id: Int, ok: Boolean, value: String) {
        if (!ok) Log.w(TAG, "page call $id failed: ${value.take(200)}")
        calls.remove(id)?.complete(ok)
    }

    fun toggle() = js("__wv.toggle()")
    fun play() = js("__wv.play()")
    fun pause() = js("__wv.pause()")
    fun next() = js("__wv.next()")
    fun prev() = js("__wv.prev()")
    fun shuffle() = js("__wv.shuffle()")
    fun repeat() = js("__wv.repeat()")
    fun setAdblock(on: Boolean) = js("__wv.adblock=$on")

    /** Web path for a spotify: URI, e.g. spotify:album:x -> /album/x. */
    fun pathOf(uri: String): String? {
        val p = uri.split(":")
        return when {
            uri.contains(":collection") -> "/collection/tracks"
            p.size >= 3 && p[1] in setOf("track", "album", "artist", "playlist") -> "/${p[1]}/${p[2]}"
            else -> null
        }
    }

    /** Move the web player to [path] without reloading it (playback continues). */
    fun go(path: String) = js("__wv.go(${JSONObject.quote(path)})")

    /** Full page load of [path]. Stops playback, so only use it when nothing is playing. */
    fun load(path: String) {
        main.post {
            val w = web ?: return@post
            loaded = true
            w.loadUrl(HOME + path.removePrefix("/"))
        }
    }

    /**
     * Start playback without the Web API: open the item's page inside the web player and press play there
     * (the row for [trackId] if given, otherwise the big play button). If the page doesn't react, reload it.
     */
    fun openAndPlay(uri: String, trackId: String? = null) {
        val path = pathOf(uri) ?: return
        val before = state.value
        js("__wv.playPage(${JSONObject.quote(path)}, ${if (trackId == null) "null" else JSONObject.quote(trackId)})")
        main.postDelayed({
            val now = state.value
            val started = now.playing && (now.trackId != before.trackId || !before.playing)
            if (!started && !now.playing) {
                val w = web ?: return@postDelayed
                playPageAfterLoad = true
                playTrackAfterLoad = trackId
                loaded = true
                w.loadUrl(HOME + path.removePrefix("/"))
            }
        }, 12_000)
    }

    /** Adds the spoof script at document start when the WebView supports it. Returns false on old WebViews. */
    fun installDocumentStartScript(w: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return try {
            WebViewCompat.addDocumentStartJavaScript(w, script, setOf("https://*.spotify.com"))
            true
        } catch (e: Exception) {
            Log.w(TAG, "document start script failed", e)
            false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun create(): WebView {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val w = WebView(wrapper)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = Spoof.UA
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)

        // Invisible and untouchable: the native UI is drawn on top and the remote must never focus it.
        w.isFocusable = false
        w.isFocusableInTouchMode = false
        w.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        w.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        w.setOnTouchListener { _, _ -> true }

        w.addJavascriptInterface(JsBridge(), "WaveletBridge")
        docStart = installDocumentStartScript(w)

        w.webChromeClient = object : WebChromeClient() {
            // Widevine DRM: Spotify needs protected media to play anything.
            override fun onPermissionRequest(request: PermissionRequest) {
                val ok = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (ok.isEmpty()) request.deny() else request.grant(ok.toTypedArray())
            }
        }
        w.webViewClient = Client()
        return w
    }

    private class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            val host = url.host ?: return null
            // Backup token capture in case the JS fetch hook was installed too late.
            if (host.endsWith("spotify.com")) {
                request.requestHeaders?.forEach { (k, v) ->
                    if (k.equals("authorization", ignoreCase = true) && v.startsWith("Bearer ")) {
                        val t = v.substring(7)
                        if (t.isNotEmpty() && t != token.value) token.value = t
                    }
                }
            }
            if (Prefs.adblock.value && AdBlock.isAd(url)) return AdBlock.blocked()
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val host = request.url.host ?: return true
            return !(host == "spotify.com" || host.endsWith(".spotify.com"))
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (!docStart) view.evaluateJavascript(script, null)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript(script, null)
            if (playPageAfterLoad && url != null && Uri.parse(url).host == "open.spotify.com") {
                playPageAfterLoad = false
                val t = playTrackAfterLoad?.let { JSONObject.quote(it) } ?: "null"
                playTrackAfterLoad = null
                view.evaluateJavascript("try{__wv.playPage(null, $t)}catch(e){}", null)
            }
        }

        @TargetApi(26)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "WebView renderer gone (crash=${detail.didCrash()}), recreating")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            if (web === view) {
                web = null
                loaded = false
            }
            generation.value = generation.value + 1
            return true
        }
    }
}

/** Methods the injected script calls. Runs on a WebView background thread. */
class JsBridge {
    @JavascriptInterface
    fun onToken(t: String?) {
        if (!t.isNullOrBlank() && t != PlayerEngine.token.value) PlayerEngine.token.value = t
    }

    @JavascriptInterface
    fun onDevice(id: String?) {
        if (!id.isNullOrBlank()) PlayerEngine.deviceId = id
    }

    @JavascriptInterface
    fun onState(json: String?) {
        val o = try { JSONObject(json ?: return) } catch (e: Exception) { return }
        PlayerEngine.state.value = NowPlaying(
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            art = o.optString("art"),
            trackId = o.optString("trackId"),
            playing = o.optBoolean("playing"),
            pos = o.optInt("pos"),
            dur = o.optInt("dur"),
            ad = o.optBoolean("ad"),
            liked = o.optInt("liked", -1),
            shuffle = o.optBoolean("shuffle"),
            repeat = o.optBoolean("repeat"),
        )
    }

    @JavascriptInterface
    fun onAdBlocked() {
        Prefs.addBlocked()
        PlayerEngine.events.tryEmit(EngineEvent.AdBlocked)
    }

    @JavascriptInterface
    fun onLoggedOut() {
        PlayerEngine.events.tryEmit(EngineEvent.LoggedOut)
    }

    @JavascriptInterface
    fun onCall(id: Int, ok: Boolean, value: String?) {
        PlayerEngine.onCall(id, ok, value.orEmpty())
    }

    /** A pathfinder response the page fetched by itself. */
    @JavascriptInterface
    fun onGql(op: String?, vars: String?, body: String?) {
        if (op != null && body != null) Pathfinder.onPageResponse(op, vars ?: "{}", body)
    }

    /** Result of a pathfinder call we asked for with __wv.gql. */
    @JavascriptInterface
    fun onGqlResult(id: Int, status: Int, body: String?) {
        Pathfinder.onResult(id, status, body.orEmpty())
    }

    @JavascriptInterface
    fun adblockEnabled(): Boolean = Prefs.adblock.value
}

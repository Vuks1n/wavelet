package dev.wavelet.app.web

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.media.MediaDrm
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.wavelet.app.BuildConfig
import dev.wavelet.app.Prefs
import dev.wavelet.app.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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
    /** 1 saved in Liked songs, 0 not saved, -1 not known yet. */
    val liked: Int = -1,
    val shuffle: Boolean = false,
    val repeat: Boolean = false,
) {
    val hasTrack: Boolean get() = title.isNotEmpty() || ad
}

sealed interface EngineEvent {
    /** Spotify's page says nobody is logged in, although the app thought so. */
    data object LoggedOut : EngineEvent
    data object AdBlocked : EngineEvent
}

/** The web player couldn't do what was asked. The message is written for the user. */
class PlayerException(message: String) : Exception(message)

enum class Phase {
    /** No page loaded. */
    IDLE,
    /** A page is loading, or it loaded and the script inside hasn't found Spotify's player yet. */
    LOADING,
    /** The script found Spotify's player: calls work. */
    READY,
    /** The page didn't load or the player never appeared. [EngineStatus.error] says why. */
    FAILED,
}

/** Where the WebView is at. Shown on the login page and under Settings > Player. */
data class EngineStatus(
    val phase: Phase = Phase.IDLE,
    val url: String = "",
    /** Page load progress, 0 to 100. */
    val progress: Int = 0,
    /** The current page has drawn something. */
    val painted: Boolean = false,
    val error: String? = null,
    /** From Spotify's page: true when nobody is logged in there. Null until the player is ready. */
    val anonymous: Boolean? = null,
    /** Version of Spotify's web player. */
    val spotify: String = "",
)

/**
 * Pretend to be desktop Chrome on Linux, so Spotify serves its full web player and not the
 * "get the app" page. Three places have to tell the same story: the User-Agent string, the
 * client hint headers (Sec-CH-UA...), and what JavaScript sees (that part is in assets/wavelet.js).
 * The Chrome version is the real version of this device's WebView, because Spotify can see what
 * the engine is able to do.
 */
object Spoof {
    /** Full version of the WebView on this device, like "131.0.6778.135". Empty if unknown. */
    fun engineVersion(ctx: Context): String {
        val fromPackage = try { WebViewCompat.getCurrentWebViewPackage(ctx)?.versionName } catch (e: Exception) { null }
        if (!fromPackage.isNullOrBlank()) return fromPackage
        val ua = try { WebSettings.getDefaultUserAgent(ctx) } catch (e: Exception) { "" }
        return Regex("Chrome/([0-9.]+)").find(ua)?.groupValues?.get(1).orEmpty()
    }

    /** Major version of the WebView, like 131. 0 if unknown. */
    fun engineMajor(ctx: Context): Int = engineVersion(ctx).substringBefore('.').toIntOrNull() ?: 0

    fun userAgent(major: Int): String =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Safari/537.36"

    /** Sets the User-Agent, the client hints and drops the X-Requested-With header. Returns what could not be set. */
    fun applyTo(settings: WebSettings, major: Int): List<String> {
        val missing = mutableListOf<String>()
        settings.userAgentString = userAgent(major)
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val full = "$major.0.0.0"
                fun brand(name: String, m: String, f: String) =
                    UserAgentMetadata.BrandVersion.Builder().setBrand(name).setMajorVersion(m).setFullVersion(f).build()
                WebSettingsCompat.setUserAgentMetadata(
                    settings,
                    UserAgentMetadata.Builder()
                        .setBrandVersionList(
                            listOf(
                                brand("Chromium", "$major", full),
                                brand("Google Chrome", "$major", full),
                                brand("Not=A?Brand", "24", "24.0.0.0"),
                            ),
                        )
                        .setFullVersion(full)
                        .setPlatform("Linux")
                        .setPlatformVersion("6.8.0")
                        .setArchitecture("x86")
                        .setModel("")
                        .setMobile(false)
                        .setBitness(64)
                        .setWow64(false)
                        .build(),
                )
            } else {
                missing += "client hints"
            }
        } catch (e: Exception) {
            missing += "client hints (${e.message})"
        }
        try {
            // By default every request carries "X-Requested-With: dev.wavelet.app", which gives the WebView away.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
            } else {
                missing += "X-Requested-With removal"
            }
        } catch (e: Exception) {
            missing += "X-Requested-With removal (${e.message})"
        }
        return missing
    }
}

/**
 * Owns the one WebView of the app. It runs open.spotify.com and plays the audio; the same WebView
 * shows Spotify's login page when the user logs in with the web page. Otherwise it is never seen:
 * it sits behind the native UI, fully transparent.
 *
 * The WebView lives for the whole process (created with a MutableContextWrapper) so playback
 * keeps going when the activity is gone; [dev.wavelet.app.service.PlaybackService] keeps the
 * process alive.
 *
 * Everything the app wants from Spotify goes through [call], which runs a function of
 * assets/wavelet.js inside the page. That script talks to the web player's own services.
 */
@SuppressLint("SetJavaScriptEnabled", "StaticFieldLeak")
object PlayerEngine {
    private const val TAG = "PlayerEngine"
    const val PLAYER_HOST = "open.spotify.com"
    const val HOME = "https://open.spotify.com/"
    const val LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"

    /** WebViews older than this are unlikely to run today's Spotify web player. */
    const val MIN_WEBVIEW = 110

    /** Sites the WebView may open as a page: Spotify, and the companies Spotify offers for login. */
    private val NAV_HOSTS = listOf(
        "spotify.com", "spotify.net", "scdn.co", "google.com", "youtube.com", "recaptcha.net", "facebook.com", "apple.com",
    )

    private lateinit var app: Application
    private lateinit var script: String
    private val wrapper by lazy { MutableContextWrapper(app) }
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var docStart = false
    private var loadSeq = 0
    private var drmAsked = false
    @Volatile private var onPlayerPage = false

    val state = MutableStateFlow(NowPlaying())
    val status = MutableStateFlow(EngineStatus())
    /** Bumped when the WebView renderer dies and a new WebView must be attached. */
    val generation = MutableStateFlow(0)
    val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)

    /** Full version of this device's WebView, like "131.0.6778.135". */
    val webViewVersion: String by lazy { Spoof.engineVersion(app) }
    val webViewMajor: Int get() = webViewVersion.substringBefore('.').toIntOrNull() ?: 0
    val webViewTooOld: Boolean get() = webViewMajor in 1 until MIN_WEBVIEW

    fun init(a: Application) {
        app = a
        script = a.assets.open("wavelet.js").bufferedReader().use { it.readText() }
    }

    // ---- Log: the last things that happened, for Settings > Player > Copy details ----
    private val logLines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(msg: String) {
        Log.i(TAG, msg)
        synchronized(logLines) {
            logLines.addLast(clock.format(Date()) + " " + msg.take(300))
            while (logLines.size > 150) logLines.removeFirst()
        }
    }

    /** Everything needed to work out why something doesn't play. No cookie, no token, no account name. */
    fun report(): String {
        val s = status.value
        val n = state.value
        val lines = synchronized(logLines) { logLines.toList() }
        return buildString {
            appendLine("Wavelet ${BuildConfig.VERSION_NAME}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("WebView $webViewVersion")
            appendLine(widevine())
            appendLine("Player: ${s.phase}${s.error?.let { " ($it)" } ?: ""}")
            appendLine("Page: ${s.url.substringBefore('?')} ${s.progress}%")
            appendLine("Spotify web player: ${s.spotify.ifEmpty { "?" }}, logged in there: ${s.anonymous?.let { !it } ?: "?"}")
            appendLine("Now: ${if (n.hasTrack) "a track" else "nothing"}, playing ${n.playing}, ad ${n.ad}")
            appendLine("Protected audio permission asked: $drmAsked")
            appendLine("--- log ---")
            lines.forEach { appendLine(it) }
        }
    }

    /** The device's DRM for protected audio. Spotify plays nothing without it. Only read for the report. */
    private fun widevine(): String = try {
        val drm = MediaDrm(UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"))
        val text = "Widevine ${drm.getPropertyString(MediaDrm.PROPERTY_VERSION)}, security level ${drm.getPropertyString("securityLevel")}"
        if (Build.VERSION.SDK_INT >= 28) drm.close() else @Suppress("DEPRECATION") drm.release()
        text
    } catch (e: Exception) {
        "Widevine: not available (${e.javaClass.simpleName})"
    }

    // ---- The WebView ----

    /** Returns the WebView, detached from any old parent, ready to be added to [host]'s view tree. */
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

    /** Hidden player: load Spotify's web player unless it is already there. */
    fun start() {
        main.post {
            val w = web ?: return@post
            val phase = status.value.phase
            if (hostOf(w.url) != PLAYER_HOST || phase == Phase.IDLE || phase == Phase.FAILED) load(HOME)
        }
    }

    /** Loads the web player again, for "Try again" buttons. */
    fun reload() {
        main.post { load(HOME) }
    }

    /** Shows Spotify's login page. After a login Spotify sends the page on to the web player. */
    fun openLogin() {
        main.post { load(LOGIN_URL) }
    }

    private fun load(url: String) {
        val w = web ?: return
        log("loading ${url.substringBefore('?')}")
        status.update { it.copy(phase = Phase.LOADING, error = null, painted = false, progress = 0) }
        w.loadUrl(url)
    }

    fun canGoBack(): Boolean = web?.canGoBack() == true

    fun goBack() {
        web?.goBack()
    }

    /**
     * [on]: the user is looking at the WebView (login page) and may touch and type in it.
     * Off: nothing may reach it, not touches and not the TV remote's focus.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun setInteractive(on: Boolean) {
        val w = web ?: return
        w.isFocusable = on
        w.isFocusableInTouchMode = on
        w.descendantFocusability = if (on) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        w.importantForAccessibility =
            if (on) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (on) {
            w.setOnTouchListener(null)
            w.requestFocus()
        } else {
            w.setOnTouchListener { _, _ -> true }
            w.clearFocus()
        }
    }

    /** Log out: forget the session and unload the player. Call on the main thread. */
    fun reset() {
        failCalls("Logged out.")
        loadSeq++
        state.value = NowPlaying()
        status.value = EngineStatus()
        onPlayerPage = false
        web?.loadUrl("about:blank")
    }

    // ---- Talking to the page ----

    fun js(code: String) {
        main.post { web?.evaluateJavascript("try{$code}catch(e){}", null) }
    }

    private val callIds = AtomicInteger(1)
    private val calls = ConcurrentHashMap<Int, CompletableDeferred<Result<String>>>()

    /**
     * Runs `api.<name>(args)` of wavelet.js inside the web player and returns its answer as JSON text.
     * Waits for the player to be ready first. Throws [PlayerException] with a message for the user.
     */
    suspend fun call(name: String, args: JSONObject = JSONObject(), timeoutMs: Long = 30_000): String {
        if (status.value.phase == Phase.FAILED) {
            status.update { it.copy(phase = Phase.LOADING, error = null) }
            reload()
        }
        val s = withTimeoutOrNull(timeoutMs) { status.first { it.phase == Phase.READY || it.phase == Phase.FAILED } }
            ?: throw PlayerException(
                if (webViewTooOld) "Spotify's player isn't starting. Android System WebView on this device is old (version $webViewMajor): update it in the Play Store."
                else "Spotify's player is taking too long to start. Check your connection and try again.",
            )
        if (s.phase == Phase.FAILED) throw PlayerException(s.error ?: "Spotify's player didn't start.")

        val id = callIds.getAndIncrement()
        val answer = CompletableDeferred<Result<String>>()
        calls[id] = answer
        try {
            val json = args.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
            main.post {
                web?.evaluateJavascript(
                    "try{__wv.call($id,${JSONObject.quote(name)},$json)}" +
                        "catch(e){WaveletBridge.onCall($id,false,'The player page is not ready ('+e+')')}",
                    null,
                )
            }
            val r = withTimeoutOrNull(timeoutMs) { answer.await() }
                ?: throw PlayerException("Spotify didn't answer in time. Try again.")
            return r.getOrThrow()
        } finally {
            calls.remove(id)
        }
    }

    internal fun onCall(id: Int, ok: Boolean, value: String) {
        if (!ok) log("call $id failed: $value")
        calls.remove(id)?.complete(if (ok) Result.success(value) else Result.failure(PlayerException(value)))
    }

    private fun failCalls(why: String) {
        val pending = calls.keys.toList()
        pending.forEach { id -> calls.remove(id)?.complete(Result.failure(PlayerException(why))) }
    }

    fun toggle() = js("__wv.toggle()")
    fun play() = js("__wv.play()")
    fun pause() = js("__wv.pause()")
    fun next() = js("__wv.next()")
    fun prev() = js("__wv.prev()")
    fun shuffle() = js("__wv.shuffle()")
    fun repeat() = js("__wv.repeat()")
    fun setAdblock(on: Boolean) = js("__wv.adblock=$on")

    // ---- Called by the page (JsBridge), on a background thread ----

    internal fun onBoot(ok: Boolean, info: JSONObject) {
        if (ok) {
            val anonymous = if (info.isNull("anonymous")) null else info.optBoolean("anonymous")
            log("player ready: Spotify ${info.optString("version")}, logged in ${anonymous?.let { !it } ?: "?"}, operations cached ${info.optBoolean("cached")}")
            status.update { it.copy(phase = Phase.READY, error = null, anonymous = anonymous, spotify = info.optString("version")) }
            when {
                anonymous == false -> noticeLogin(HOME)
                anonymous == true && Prefs.loggedIn.value -> events.tryEmit(EngineEvent.LoggedOut)
            }
        } else {
            val what = info.optString("title").ifBlank { info.optString("text") }.take(80)
            fail("Spotify's page loaded, but its player never appeared" + if (what.isBlank()) "." else " (the page says: $what).")
        }
    }

    private fun fail(why: String) {
        log("failed: $why")
        status.update { it.copy(phase = Phase.FAILED, error = why) }
        failCalls(why)
    }

    /** The web login worked once Spotify's session cookie exists and the web player is open. */
    private fun noticeLogin(url: String?) {
        if (Prefs.loggedIn.value || hostOf(url) != PLAYER_HOST) return
        val cookie = Session.cookieSpDc() ?: return
        log("login: Spotify's session cookie is there")
        Prefs.spDc = cookie
    }

    private fun hostOf(url: String?): String = try {
        Uri.parse(url.orEmpty()).host.orEmpty().lowercase()
    } catch (e: Exception) {
        ""
    }

    // ---- Building the WebView ----

    private fun create(): WebView {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val w = EngineWebView(wrapper)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
        }
        val major = webViewMajor.takeIf { it > 0 } ?: 140
        val missing = Spoof.applyTo(w.settings, major)
        log("WebView $webViewVersion, acting as Chrome $major on Linux" + if (missing.isEmpty()) "" else ", not available: " + missing.joinToString())
        if (Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)

        w.addJavascriptInterface(JsBridge(), "WaveletBridge")
        docStart = installDocumentStartScript(w)
        if (!docStart) log("this WebView can't run scripts at document start: the script is added when pages load")

        w.webChromeClient = Chrome()
        w.webViewClient = Client()
        web = w
        setInteractive(false)
        return w
    }

    /** Adds wavelet.js at document start when the WebView supports it. Returns false on old WebViews. */
    private fun installDocumentStartScript(w: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return try {
            WebViewCompat.addDocumentStartJavaScript(w, script, setOf("https://*.spotify.com"))
            true
        } catch (e: Exception) {
            Log.w(TAG, "document start script failed", e)
            false
        }
    }

    private class Chrome : WebChromeClient() {
        // Widevine DRM: Spotify's audio is protected, the page has to be allowed to use the device's DRM.
        override fun onPermissionRequest(request: PermissionRequest) {
            val ok = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
            if (ok.isEmpty()) {
                request.deny()
            } else {
                if (!drmAsked) log("the page asked for protected audio (DRM): allowed")
                drmAsked = true
                request.grant(ok.toTypedArray())
            }
        }

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            status.update { it.copy(progress = newProgress) }
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            // Page errors help when a page stays blank. Once the player runs, Spotify's own noise isn't interesting.
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && status.value.phase != Phase.READY) {
                log("page error: " + message.message().take(160))
            }
            return true
        }
    }

    private class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (onPlayerPage && Prefs.adblock.value && AdBlock.isAd(request.url)) return AdBlock.blocked()
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url
            val host = url.host.orEmpty().lowercase()
            val allowed = url.scheme == "https" && NAV_HOSTS.any { host == it || host.endsWith(".$it") }
            if (!allowed) log("didn't open ${url.scheme}://$host (not a Spotify or login site)")
            return !allowed
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            val seq = ++loadSeq
            val host = hostOf(url)
            onPlayerPage = host == PLAYER_HOST
            failCalls("The player page was reloaded.")
            if (url == null || url.startsWith("about:")) return
            status.update { it.copy(phase = Phase.LOADING, url = url, painted = false, error = null, anonymous = null) }
            if (!docStart) view.evaluateJavascript(script, null)
            if (onPlayerPage) {
                // If the script inside never reports back (it does within 60 seconds), say so instead of loading forever.
                main.postDelayed({
                    if (seq == loadSeq && status.value.phase == Phase.LOADING) {
                        fail("Spotify's player didn't start within 90 seconds.")
                    }
                }, 90_000)
            }
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            status.update { it.copy(painted = true) }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (url != null && !url.startsWith("about:")) status.update { it.copy(url = url) }
            noticeLogin(url)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (url == null || url.startsWith("about:")) return
            log("page loaded: ${url.substringBefore('?')}")
            // Both parts of the script are guarded, so running it again is harmless.
            view.evaluateJavascript(script, null)
            status.update { it.copy(painted = true) }
            noticeLogin(url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            fail("Couldn't load ${request.url.host}: ${error.description} (${error.errorCode}). Check your connection.")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (!request.isForMainFrame) return
            // A login or challenge page can answer with an error code and still be usable: only note it there.
            val what = "${request.url.host} answered with an error (HTTP ${response.statusCode})."
            if (hostOf(request.url.toString()) == PLAYER_HOST) fail(what) else log(what)
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            log("secure connection refused for ${hostOf(error.url)} (is the date on this device right?)")
        }

        @TargetApi(26)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            log("the WebView's process ended (crashed: ${detail.didCrash()}): starting a new one")
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
            if (web === view) web = null
            failCalls("The player restarted.")
            state.value = NowPlaying()
            status.value = EngineStatus()
            generation.value = generation.value + 1
            return true
        }
    }
}

/**
 * A WebView that Chromium keeps treating as on screen. The page is never visible, the app goes to
 * the background, the activity can be closed while music plays: a normal WebView would tell the
 * page each time, and Chromium then slows the page down or stops drawing and timing it.
 */
private class EngineWebView(context: Context) : WebView(context) {
    private var detachHeld = false

    override fun getWindowVisibility(): Int = View.VISIBLE

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(View.VISIBLE)
    }

    // Don't tell Chromium that the view left its window (activity closed, music still playing).
    // Tell it only right before the view joins a window again, so each attach has its detach.
    @SuppressLint("MissingSuperCall")
    override fun onDetachedFromWindow() {
        detachHeld = true
    }

    override fun onAttachedToWindow() {
        if (detachHeld) {
            detachHeld = false
            super.onDetachedFromWindow()
        }
        super.onAttachedToWindow()
    }
}

/** Methods wavelet.js calls. They run on a WebView background thread. */
class JsBridge {
    @JavascriptInterface
    fun onLog(msg: String?) {
        PlayerEngine.log("page: " + msg.orEmpty())
    }

    @JavascriptInterface
    fun onBoot(ok: Boolean, json: String?) {
        val info = try { JSONObject(json ?: "{}") } catch (e: Exception) { JSONObject() }
        PlayerEngine.onBoot(ok, info)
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
    fun onCall(id: Int, ok: Boolean, value: String?) {
        PlayerEngine.onCall(id, ok, value.orEmpty())
    }

    @JavascriptInterface
    fun onAdBlocked() {
        Prefs.addBlocked()
        PlayerEngine.events.tryEmit(EngineEvent.AdBlocked)
    }

    /** The GraphQL operation hashes the script read from Spotify's files, kept for the next start. */
    @JavascriptInterface
    fun saveOps(json: String?) {
        if (json != null && json.length < 200_000) Prefs.opsCache = json
    }

    @JavascriptInterface
    fun opsCache(): String = Prefs.opsCache

    @JavascriptInterface
    fun adblockEnabled(): Boolean = Prefs.adblock.value
}

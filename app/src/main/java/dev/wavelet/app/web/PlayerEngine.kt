package dev.wavelet.app.web

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Application
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dev.wavelet.app.BuildConfig
import dev.wavelet.app.Prefs
import dev.wavelet.app.Session
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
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
    /** 1 saved in Liked songs, 0 not saved, -1 not known yet. */
    val liked: Int = -1,
    val shuffle: Boolean = false,
    val repeat: Boolean = false,
) {
    // Excluded from equality so an unchanged, stuck sample eventually expires.
    val sampledAt: Long = android.os.SystemClock.elapsedRealtime()
    val hasTrack: Boolean get() = title.isNotEmpty() || ad
}

sealed interface EngineEvent {
    /** Spotify's page says nobody is logged in, although the app thought so (checked twice). */
    data object LoggedOut : EngineEvent
    data object AdBlocked : EngineEvent
}

/** The web player couldn't do what was asked. The message is written for the user. */
open class PlayerException(message: String) : Exception(message)

/** The page went away while a call was waiting. [PlayerEngine.call] asks again on the new page. */
private class PageReloaded : PlayerException("The player page was reloaded.")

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

enum class AccountPage(val url: String) {
    LOGIN("https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"),
    SIGN_UP("https://accounts.spotify.com/login/signup?continue=https%3A%2F%2Fopen.spotify.com%2F"),
}

/** Where a login with Spotify's web page is at. */
enum class LoginStage {
    /** Not logging in with the web page. */
    NONE,
    /** A login page is loading, or it loaded and nothing is on it yet. */
    LOADING,
    /** A login page with something on it: the user sees it. */
    SHOWN,
    /** Spotify sent the page on to the web player. Waiting for the player to say who is logged in. */
    CONFIRMING,
    /** It didn't work. [EngineStatus.error] says why. */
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
    val login: LoginStage = LoginStage.NONE,
)

/**
 * Pretend to be desktop Chrome on Linux, so Spotify serves its full web player and not the
 * "get the app" page. Three places have to tell the same story: the User-Agent string, the
 * client hint headers (Sec-CH-UA...), and what JavaScript sees (that part is in assets/wavelet.js).
 * [Relay] tells it too, for the requests it sends in place of the WebView.
 * The Chrome version is the real version of this device's WebView, because Spotify can see what
 * the engine is able to do.
 */
object Spoof {
    class Brand(val name: String, val major: String)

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

    /**
     * The three "brands" a Chrome of this version names in its client hints: Chromium, Google
     * Chrome and a made-up one. Chromium derives the made-up name, its version and the order of
     * the three from the version number; this is the same rule, so the list is the one a real
     * Chrome of that version sends (131: "Google Chrome", "Chromium", "Not_A Brand" 24).
     */
    fun brands(major: Int): List<Brand> {
        val marks = listOf(" ", "(", ":", "-", ".", "/", ")", ";", "=", "?", "_")
        val odd = Brand("Not" + marks[major % 11] + "A" + marks[(major + 1) % 11] + "Brand", listOf("8", "99", "24")[major % 3])
        val orders = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
        val order = orders[major % 6]
        val out = arrayOfNulls<Brand>(3)
        out[order[0]] = odd
        out[order[1]] = Brand("Chromium", "$major")
        out[order[2]] = Brand("Google Chrome", "$major")
        return out.filterNotNull()
    }

    /** The Sec-CH-UA header of that Chrome. */
    fun secChUa(major: Int): String = brands(major).joinToString(", ") { "\"${it.name}\";v=\"${it.major}\"" }

    /** Sets the User-Agent and the client hints, and asks for no X-Requested-With header. Returns what could not be set. */
    fun applyTo(settings: WebSettings, major: Int): List<String> {
        val missing = mutableListOf<String>()
        settings.userAgentString = userAgent(major)
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val list = brands(major).map {
                    UserAgentMetadata.BrandVersion.Builder().setBrand(it.name).setMajorVersion(it.major).setFullVersion(it.major + ".0.0.0").build()
                }
                WebSettingsCompat.setUserAgentMetadata(
                    settings,
                    UserAgentMetadata.Builder()
                        .setBrandVersionList(list)
                        .setFullVersion("$major.0.0.0")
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
            // Every request of a WebView carries "X-Requested-With: dev.wavelet.app". This asks for none,
            // but current WebViews accept the call and keep sending the header. It is kept for the
            // WebViews that honour it; the requests where the header does harm go through Relay.
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
            }
        } catch (e: Exception) {
            // nothing to do about it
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
 * assets/wavelet.js inside the page. That script talks to the web player's own services, and
 * talks back with messages (see [onPageMessage]).
 *
 * Unless said otherwise, everything in here runs on the main thread.
 */
@SuppressLint("SetJavaScriptEnabled", "StaticFieldLeak")
object PlayerEngine {
    private const val TAG = "PlayerEngine"
    const val PLAYER_HOST = "open.spotify.com"
    const val HOME = "https://open.spotify.com/"

    /**
     * Spotify builds its web player for browsers of the last 30 months. A WebView older than this
     * is outside of that: wavelet.js fills in the functions it lacks ("Part 0") and the page is told
     * a newer Chrome ([CLAIMED_CHROME]), because a page that reads "Chrome 107" may not even try.
     * Raise both about once a year.
     */
    const val MIN_WEBVIEW = 125
    private const val CLAIMED_CHROME = 150

    /** The last WebView an Android 6 device can get is 106/107, an Android 7 device 119: no update will help there. */
    val webViewCanUpdate: Boolean get() = Build.VERSION.SDK_INT >= 26

    /** Name of the object wavelet.js posts its messages to. */
    private const val BRIDGE = "WaveletBridge"

    /** Sites the WebView may open as a page: Spotify, and the companies Spotify offers for login. */
    private val NAV_HOSTS = listOf(
        "spotify.com", "spotify.net", "scdn.co", "google.com", "youtube.com", "recaptcha.net", "facebook.com", "apple.com",
    )

    /** A player page that didn't load is tried again by itself after these waits. */
    private val RETRY_MS = longArrayOf(2_000, 5_000, 15_000, 30_000, 60_000)

    private const val START_TIMEOUT_MS = 30_000L
    private const val BOOT_TIMEOUT_MS = 120_000L
    private const val LOGIN_PAGE_TIMEOUT_MS = 30_000L

    /** How long a fresh player page gets to set up protected audio or register its device. */
    private const val DRM_WATCH_MS = 20_000L
    private const val REBUILD_WINDOW_MS = 600_000L
    private const val REBUILDS_MAX = 2

    private val SIGNUP_PATH = Regex("/(?:[a-z]{2,3}(?:-[a-z]{2,4})?/)?signup/?", RegexOption.IGNORE_CASE)

    /** Read the account page's visible content and Spotify's regional sign-up link. */
    private const val ACCOUNT_PAGE_PROBE =
        "(function(){var b=document.body;" +
            "var link=document.querySelector('#market-mismatch-dialog a[href]');" +
            "return [!!(b&&((b.innerText||'').trim()||b.querySelector('input,button,a,select,iframe')))," +
            "link?link.href:'']})()"

    private lateinit var app: Application
    private lateinit var script: String
    private lateinit var key: String
    private val wrapper by lazy { MutableContextWrapper(app) }
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var docStart = false
    private var listener = false
    private var defaultUserAgentMetadata: UserAgentMetadata? = null
    private var playerBrowser = false

    /** Counts page starts. A timer that remembers the number it was set at knows if its page is still there. */
    private var loadSeq = 0
    /** Counts load requests, for timers that belong to "the last thing asked for". */
    private var loadAsk = 0
    private var wanted = ""
    private var retries = 0
    @Volatile private var onPlayerPage = false

    /** The WebView is being used to log in with Spotify's page. */
    private var loginMode = false
    private var accountPage = AccountPage.LOGIN
    private var loginBounces = 0
    private var initialLoginCookie: String? = null
    private var followedSignupMarket = false
    private var accountDocumentReady = false
    private var probing = -1
    /** Times in a row the page said "nobody is logged in" although the app is. */
    private var sessionDoubts = 0
    private var sessionAsk = 0
    private var sessionAnswer: ((Boolean?) -> Unit)? = null

    private var drmAsked = false
    /** The page load ([loadSeq]) on which the page could not make keys for protected audio, or -1. */
    private var drmFailedSeq = -1
    private var lastDrmReload = 0L
    /** Page errors and missing files logged for the page that is loading (capped, see [Chrome.onConsoleMessage]). */
    private var pageNotes = 0
    private var pageRegistered = false
    private var pageJoined = false
    private var relayMode = "?"
    private val rebuilds = ArrayList<Long>()
    private var lastStaleReload = 0L

    val state = MutableStateFlow(NowPlaying())
    val status = MutableStateFlow(EngineStatus())
    /** Bumped when the WebView was replaced by a new one that has to be attached. */
    val generation = MutableStateFlow(0)
    val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)

    /** Full version of this device's WebView, like "131.0.6778.135". */
    val webViewVersion: String by lazy { Spoof.engineVersion(app) }
    val webViewMajor: Int get() = webViewVersion.substringBefore('.').toIntOrNull() ?: 0
    val webViewTooOld: Boolean get() = webViewMajor in 1 until MIN_WEBVIEW
    private val chromeMajor: Int get() = webViewMajor.takeIf { it >= MIN_WEBVIEW } ?: CLAIMED_CHROME

    /** What to tell the user about an old WebView, or null when it is recent enough. */
    val oldWebViewNote: String?
        get() = when {
            !webViewTooOld -> null
            webViewCanUpdate -> "Android System WebView on this device is old (version $webViewMajor). Update it in the Play Store."
            else -> "This device's Android can't get a WebView newer than version $webViewMajor, which is older than Spotify supports. Wavelet fills in what it can."
        }

    private val identity: Relay.Identity by lazy {
        val model = Build.MODEL.orEmpty().filter { it.code in 32..126 && it != '"' && it != '\\' }.trim().take(30)
        Relay.Identity(
            userAgent = Spoof.userAgent(chromeMajor),
            secChUa = Spoof.secChUa(chromeMajor),
            deviceName = if (model.isEmpty()) "Wavelet" else "Wavelet ($model)",
        )
    }

    fun init(a: Application) {
        app = a
        val bytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        key = bytes.joinToString("") { "%02x".format(it) }
        script = a.assets.open("wavelet.js").bufferedReader().use { it.readText() }.replace("__WAVELET_KEY__", key)
        watchNetwork()
    }

    // ---- Log: the last things that happened, for Settings > Player > Copy details ----
    private val logLines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** Any thread. */
    fun log(msg: String) {
        Log.i(TAG, msg)
        synchronized(logLines) {
            logLines.addLast(clock.format(Date()) + " " + msg.take(300))
            while (logLines.size > 200) logLines.removeFirst()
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
            appendLine("WebView $webViewVersion, script at document start: $docStart, message channel: ${if (listener) "listener" else "interface"}")
            appendLine(Widevine.summary())
            appendLine("Player: ${s.phase}${s.error?.let { " ($it)" } ?: ""}")
            appendLine("Page: ${hostOf(s.url)} ${s.progress}%" + if (s.login != LoginStage.NONE) ", login ${s.login}" else "")
            appendLine("Spotify web player: ${s.spotify.ifEmpty { "?" }}, logged in there: ${s.anonymous?.let { !it } ?: "?"}")
            appendLine("Now: ${if (n.hasTrack) "a track" else "nothing"}, playing ${n.playing}, ad ${n.ad}")
            appendLine("Protected audio permission asked: $drmAsked")
            appendLine("Relay: $relayMode, device registered: $pageRegistered, joined Connect: $pageJoined")
            appendLine("--- log ---")
            lines.forEach { appendLine(it) }
        }
    }

    /** Looks at this device's Widevine outside of the WebView and logs what it finds (Settings > Player). */
    fun checkWidevine() = Widevine.diagnose(again = true)

    /** Why protected audio doesn't work in the WebView here, once that is known (see [Widevine.verdict]). */
    val protectedAudioNote: String? get() = Widevine.verdict

    // ---- The WebView ----

    /** Returns the WebView, detached from any old parent, ready to be added to [host]'s view tree. */
    fun obtain(host: Context): WebView {
        wrapper.baseContext = host
        val w = web ?: create()
        (w.parent as? ViewGroup)?.removeView(w)
        return w
    }

    /** The activity let go of [view]; stop holding on to that activity. */
    fun released(view: View) {
        // After the WebView was replaced, the old one is released late: the new one keeps its activity.
        if (view === web || web == null) wrapper.baseContext = app
    }

    /** Hidden player: load Spotify's web player unless it is already there or on its way. */
    fun start() {
        main.post {
            val w = web ?: return@post
            loginMode = false
            initialLoginCookie = null
            if (status.value.login != LoginStage.NONE) status.update { it.copy(login = LoginStage.NONE) }
            val phase = status.value.phase
            val there = hostOf(w.url) == PLAYER_HOST && phase != Phase.IDLE && phase != Phase.FAILED
            val coming = hostOf(wanted) == PLAYER_HOST && phase == Phase.LOADING
            if (!there && !coming) {
                retries = 0
                load(HOME)
            }
        }
    }

    /** Loads the web player again, for "Try again" buttons. */
    fun reload() {
        main.post {
            retries = 0
            loginMode = false
            load(HOME)
        }
    }

    /** Keep the current account page if the activity is recreated during sign-in. */
    fun showAccount(page: AccountPage) {
        if (!loginMode || accountPage != page) openLogin(page)
    }

    /**
     * Opens Spotify's account page and remembers the current session before navigating.
     * [clean]: forget every cookie and stored page first, for a new try after one that failed.
     */
    fun openLogin(page: AccountPage, clean: Boolean = false) {
        // A close or a second choice may arrive before the first navigation reaches the UI queue.
        val request = ++loadAsk
        main.post {
            if (request != loadAsk) return@post
            loginMode = true
            accountPage = page
            loginBounces = 0
            followedSignupMarket = false
            initialLoginCookie = Session.cookieSpDc()
            if (clean) {
                log("login: starting over with a clean page")
                val ask = ++loadAsk
                loadSeq++
                web?.stopLoading()
                status.update { it.copy(phase = Phase.LOADING, error = null, painted = false, progress = 0, login = LoginStage.LOADING) }
                try { web?.clearCache(true) } catch (e: Exception) { }
                Session.wipeWeb {
                    if (loginMode && ask == loadAsk) {
                        initialLoginCookie = null
                        load(page.url)
                    }
                }
            } else {
                load(page.url)
            }
        }
    }

    fun closeLogin() {
        loadAsk++
        if (!loginMode) return
        loginMode = false
        initialLoginCookie = null
        loadSeq++
        web?.stopLoading()
        status.value = EngineStatus()
    }

    private fun load(url: String) {
        val w = web ?: return
        log("loading ${hostOf(url)}")
        wanted = url
        val ask = ++loadAsk
        val seq = loadSeq
        status.update {
            it.copy(
                phase = Phase.LOADING, url = url, error = null, painted = false, progress = 0,
                login = if (loginMode) LoginStage.LOADING else LoginStage.NONE,
            )
        }
        configureBrowser(w, hostOf(url) == PLAYER_HOST)
        w.loadUrl(url)
        // A load that never starts would otherwise leave everything waiting for good.
        main.postDelayed({
            if (ask == loadAsk && seq == loadSeq && status.value.phase == Phase.LOADING) pageFailed("The page didn't start loading.")
        }, START_TIMEOUT_MS)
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

    /** Log out: forget the session and unload the player. */
    fun reset() {
        failCalls(PlayerException("Logged out."))
        loadSeq++
        loadAsk++
        wanted = ""
        retries = 0
        loginMode = false
        initialLoginCookie = null
        sessionDoubts = 0
        pageRegistered = false
        pageJoined = false
        state.value = NowPlaying()
        status.value = EngineStatus()
        onPlayerPage = false
        web?.loadUrl("about:blank")
    }

    /** Writes the cookies to disk now. The system does it on its own time, which an app swiped away doesn't get. */
    fun flushCookies() {
        try { CookieManager.getInstance().flush() } catch (e: Exception) { }
    }

    // ---- Talking to the page ----

    /** Text that is safe inside a script handed to evaluateJavascript. */
    private fun forScript(json: String): String = json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

    /** Any thread. */
    fun js(code: String) {
        main.post { web?.evaluateJavascript("try{$code}catch(e){}", null) }
    }

    private val callIds = AtomicInteger(1)
    private val calls = ConcurrentHashMap<Int, CompletableDeferred<Result<String>>>()

    /**
     * Runs `api.<name>(args)` of wavelet.js inside the web player and returns its answer as JSON text.
     * Waits for the player to be ready first, and asks again when the page was reloaded meanwhile.
     * Throws [PlayerException] with a message for the user. Any thread.
     */
    suspend fun call(name: String, args: JSONObject = JSONObject(), timeoutMs: Long = 30_000): String {
        var again = 0
        while (true) {
            try {
                return callOnce(name, args, timeoutMs)
            } catch (e: PageReloaded) {
                if (++again > 2) throw PlayerException("Spotify's player keeps restarting. Try again in a moment.")
                log("call $name: the page was reloaded, asking again")
            }
        }
    }

    private suspend fun callOnce(name: String, args: JSONObject, timeoutMs: Long): String {
        if (status.value.phase == Phase.FAILED) {
            status.update { it.copy(phase = Phase.LOADING, error = null) }
            reload()
        }
        val s = withTimeoutOrNull(timeoutMs) { status.first { it.phase == Phase.READY || it.phase == Phase.FAILED } }
            ?: throw PlayerException(
                if (webViewTooOld) "Spotify's player isn't starting. $oldWebViewNote"
                else "Spotify's player is taking too long to start. Check your connection and try again.",
            )
        if (s.phase == Phase.FAILED) throw PlayerException(s.error ?: "Spotify's player didn't start.")

        val id = callIds.getAndIncrement()
        val answer = CompletableDeferred<Result<String>>()
        calls[id] = answer
        try {
            val json = forScript(args.toString())
            main.post {
                web?.evaluateJavascript(
                    "(function(){try{__wv.call($id,${JSONObject.quote(name)},$json);return ''}catch(e){return String(e)}})()",
                ) { r ->
                    val problem = r.orEmpty().trim('"')
                    if (problem.isNotEmpty() && problem != "null") onCall(id, false, "The player page is not ready ($problem)")
                }
            }
            val r = withTimeoutOrNull(timeoutMs) { answer.await() }
                ?: throw PlayerException("Spotify didn't answer in time. Try again.")
            return r.getOrThrow()
        } finally {
            calls.remove(id)
        }
    }

    private fun onCall(id: Int, ok: Boolean, value: String) {
        if (!ok) log("call $id failed: $value")
        calls.remove(id)?.complete(if (ok) Result.success(value) else Result.failure(PlayerException(value)))
    }

    private fun failCalls(why: PlayerException) {
        val waiting = calls.keys.toList()
        waiting.forEach { id -> calls.remove(id)?.complete(Result.failure(why)) }
    }

    fun toggle() = js("__wv.toggle()")
    fun play() = js("__wv.play()")
    fun pause() = js("__wv.pause()")
    fun next() = js("__wv.next()")
    fun prev() = js("__wv.prev()")
    fun shuffle() = js("__wv.shuffle()")
    fun repeat() = js("__wv.repeat()")
    fun setAdblock(on: Boolean) = js("__wv.adblock=$on")

    // ---- Messages from the page ----

    /**
     * One message of wavelet.js: JSON text {t: type, k: key, ...}. Only the script Kotlin injected
     * into the web player's own page knows the key.
     */
    private fun onPageMessage(text: String?) {
        val m = try { JSONObject(text ?: return) } catch (e: Exception) { return }
        if (m.optString("k") != key) return
        when (m.optString("t")) {
            "log" -> {
                val text = m.optString("m")
                log("page: $text")
                // The WebView gives no reason for this. Look at the device's Widevine ourselves, once,
                // a few seconds later so that whatever the WebView wrote to the system log is there.
                // (Not for a hardware level that failed and is being tried again at the software level: phones do that every start.)
                if (text.startsWith("drm: the keys could not be made (") || text.startsWith("drm: the software level failed")) {
                    drmFailedSeq = loadSeq
                    Widevine.diagnose(delayMs = 4_000)
                }
            }
            "hello" -> sendConfig()
            "boot" -> onBoot(m.optBoolean("ok"), m.optJSONObject("info") ?: JSONObject())
            "state" -> m.optJSONObject("s")?.let { onState(it) }
            "call" -> onCall(m.optInt("id"), m.optBoolean("ok"), m.optString("v"))
            "ad" -> {
                Prefs.addBlocked()
                events.tryEmit(EngineEvent.AdBlocked)
            }
            // The GraphQL operation hashes the script read from Spotify's files, kept for the next start.
            "ops" -> m.optJSONObject("v")?.toString()?.let { if (it.length < 200_000) Prefs.opsCache = it }
            "net" -> Relay.send(m, identity, ::log, ::deliver)
            "dev" -> onDevice(m)
            "stale" -> onStaleToken()
            "session" -> if (m.optInt("n") == sessionAsk) {
                val answer = sessionAnswer
                sessionAnswer = null
                answer?.invoke(if (m.isNull("anonymous")) null else m.optBoolean("anonymous"))
            }
        }
    }

    /** The page said hello: give it the settings it used to read from Kotlin directly. */
    private fun sendConfig() {
        val ops = try { JSONObject(Prefs.opsCache) } catch (e: Exception) { null }
        val ghost = try { Prefs.lastDevice?.let { JSONObject(it) } } catch (e: Exception) { null }
        val cfg = JSONObject()
            .put("adblock", Prefs.adblock.value)
            .put("ops", ops ?: JSONObject.NULL)
            .put("ghost", ghost ?: JSONObject.NULL)
            .put("relay", true)
        js("__wv.cfg(${forScript(cfg.toString())})")
    }

    private fun onState(o: JSONObject) {
        state.value = NowPlaying(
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

    /** A relayed request was answered. Runs on a network thread. */
    private fun deliver(a: Relay.Answer) {
        val code = "window.__wv&&__wv.net(${JSONObject.quote(a.doc)},${a.id},${a.status}," +
            "${forScript(JSONObject.quote(a.headers))},${forScript(JSONObject.quote(a.body))},${a.base64})"
        main.post { web?.evaluateJavascript(code, null) }
    }

    /** The page's player registered as a Spotify device, or joined Connect (seen by the relay). */
    private fun onDevice(m: JSONObject) {
        if (m.optBoolean("registered")) pageRegistered = true
        if (m.optBoolean("joined")) pageJoined = true
        val id = m.optString("id")
        val url = m.optString("url")
        if (id.isNotEmpty() && url.isNotEmpty()) {
            // Remembered so the next start can sign this device off if the app is killed (see goodbye() in wavelet.js).
            Prefs.lastDevice = JSONObject().put("id", id).put("url", url.substringBefore('?')).put("seq", m.optLong("seq")).toString()
        }
    }

    /** Spotify keeps answering 401 to the page's requests: its token went stale. A reload gets a new one. */
    private fun onStaleToken() {
        val now = SystemClock.elapsedRealtime()
        if (loginMode || !onPlayerPage || now - lastStaleReload < 120_000) return
        lastStaleReload = now
        log("Spotify keeps answering 401: loading the player page again for a fresh token")
        load(HOME)
    }

    private fun onBoot(ok: Boolean, info: JSONObject) {
        if (!ok) {
            // Everything the page can say about itself goes to the log; the message stays short.
            val text = info.optString("text")
            log("player page: ${info.optString("why").ifBlank { "no player" }}; ${info.optString("dom")}; title: ${info.optString("title").take(60)}")
            log("player page says: ${text.ifBlank { "(no text at all)" }}")
            val what = text.ifBlank { info.optString("title") }.take(80)
            bootFailed(
                "Spotify's page loaded, but its player never appeared" + (if (what.isBlank()) "." else " (the page says: $what).") +
                    (oldWebViewNote?.let { " $it" } ?: ""),
            )
            return
        }
        val anonymous = if (info.isNull("anonymous")) null else info.optBoolean("anonymous")
        val version = info.optString("version")
        relayMode = info.optJSONObject("relay")?.optString("mode").orEmpty().ifEmpty { "?" }
        log("player ready: Spotify $version, logged in ${anonymous?.let { !it } ?: "?"}, operations cached ${info.optBoolean("cached")}, relay $relayMode")

        if (loginMode) {
            if (!onPlayerPage || status.value.login != LoginStage.CONFIRMING) return
            // A session was not confirmed at navigation time. Wait for the player to confirm it.
            status.update { it.copy(anonymous = anonymous, spotify = version) }
            if (anonymous == false) established() else confirmLogin(loadSeq, 0)
            return
        }
        if (anonymous == true && Prefs.loggedIn.value) {
            if (sessionDoubts == 0) {
                // One "nobody is logged in" is not a logout: a page that loaded badly says the same.
                sessionDoubts = 1
                status.update { it.copy(anonymous = true, spotify = version) }
                reloadWithSession()
                return
            }
            log("the page still says nobody is logged in: the login is gone")
            status.update { it.copy(phase = Phase.READY, error = null, anonymous = true, spotify = version) }
            events.tryEmit(EngineEvent.LoggedOut)
            return
        }
        if (anonymous == false) sessionDoubts = 0
        retries = 0
        status.update { it.copy(phase = Phase.READY, error = null, anonymous = anonymous, spotify = version) }
        if (anonymous == false) {
            Session.syncFromCookies()
            watchProtectedAudio(loadSeq)
        }
    }

    /** The app is logged in, the page says it isn't. Put the cookie back if it was lost and load the page once more. */
    private fun reloadWithSession() {
        val stored = Prefs.spDc
        val again = { main.postDelayed({ if (!loginMode && Prefs.loggedIn.value) load(HOME) }, 800) }
        if (stored != null && Session.cookieSpDc() == null) {
            log("the page says nobody is logged in and the session cookie is gone: putting it back")
            Session.restoreCookie(stored) { again() }
        } else {
            log("the page says nobody is logged in: loading it once more before believing that")
            again()
        }
    }

    // ---- Logging in with Spotify's page ----

    /** A fresh cookie on Spotify's return to the player lets the UI open while the player starts. */
    private fun acceptNewLoginCookie(url: String) {
        if (!loginMode || status.value.login != LoginStage.CONFIRMING) return
        if (Uri.parse(url).let { it.scheme != "https" || it.encodedAuthority != PLAYER_HOST }) return
        val cookie = Session.cookieSpDc() ?: return
        if (cookie == initialLoginCookie) return
        log("login: Spotify returned a new session")
        loginMode = false
        initialLoginCookie = null
        sessionDoubts = 0
        retries = 0
        status.update { it.copy(login = LoginStage.NONE) }
        flushCookies()
        Prefs.signIn(cookie)
    }

    private fun established() {
        val cookie = Session.cookieSpDc()
        log("login: the web player has a session" + if (cookie == null) " (its cookie can't be read)" else "")
        loginMode = false
        initialLoginCookie = null
        sessionDoubts = 0
        retries = 0
        status.update { it.copy(phase = Phase.READY, error = null, anonymous = false, login = LoginStage.NONE) }
        flushCookies()
        Prefs.signIn(cookie)
        watchProtectedAudio(loadSeq)
    }

    /**
     * The web player is open but its token is anonymous. That can be a moment in between, so ask a
     * few more times; then show the login page again, once; then say it failed.
     */
    private fun confirmLogin(seq: Int, n: Int) {
        main.postDelayed({
            if (seq != loadSeq || !loginMode) return@postDelayed
            val ask = ++sessionAsk
            sessionAnswer = { anonymous ->
                if (seq == loadSeq && loginMode) {
                    when {
                        anonymous == false -> established()
                        // The page can't say who is logged in (Spotify renamed something, or the page
                        // is stuck): the session cookie is the next best sign.
                        anonymous == null && n >= 2 && Session.cookieSpDc()?.let { it != initialLoginCookie } == true -> established()
                        n < 3 -> confirmLogin(seq, n + 1)
                        loginBounces < 1 -> {
                            loginBounces++
                            log("login: the web player came back without a session: showing the account page again")
                            load(accountPage.url)
                        }
                        else -> failLogin("Spotify sent the page back without logging in. Try again starts over with a clean page.")
                    }
                }
            }
            js("__wv.session($ask)")
            // No answer (the page is gone or broken): treat it as "still anonymous".
            main.postDelayed({
                if (ask == sessionAsk && sessionAnswer != null) {
                    val answer = sessionAnswer
                    sessionAnswer = null
                    answer?.invoke(null)
                }
            }, 4_000)
        }, 1_500)
    }

    private fun failLogin(why: String) {
        log("login failed: $why")
        failCalls(PlayerException(why))
        status.update { it.copy(phase = Phase.FAILED, error = why, login = LoginStage.FAILED) }
    }

    /** Reveal the account page as soon as it can be used. */
    private fun watchLoginPage(seq: Int, url: String) {
        if (probing == seq) return
        probing = seq
        probeLoginPage(seq, loadAsk, marketSignupUri(url), 0)
    }

    private fun marketSignupUri(url: String): Uri? = Uri.parse(url).takeIf {
        it.scheme == "https" && it.encodedAuthority == "www.spotify.com" &&
            SIGNUP_PATH.matches(it.path.orEmpty())
    }

    private fun probeLoginPage(seq: Int, ask: Int, signup: Uri?, attempt: Int) {
        fun current(): Boolean {
            val stage = status.value.login
            return seq == loadSeq && ask == loadAsk && loginMode && !onPlayerPage &&
                (stage == LoginStage.LOADING || stage == LoginStage.SHOWN)
        }

        if (!current()) return
        web?.evaluateJavascript(ACCOUNT_PAGE_PROBE) { raw ->
            if (!current()) return@evaluateJavascript
            val result = runCatching { JSONArray(raw) }.getOrNull()
            if (signup != null && !followedSignupMarket) {
                val suggested = marketSignupUri(result?.optString(1).orEmpty())
                if (suggested != null && suggested.path != signup.path) {
                    followedSignupMarket = true
                    log("signup: following Spotify's regional page")
                    load(suggested.toString())
                    return@evaluateJavascript
                }
            }
            if (accountDocumentReady && result?.optBoolean(0) == true) {
                status.update { it.copy(painted = true, error = null, login = LoginStage.SHOWN) }
            }
            val shown = status.value.login == LoginStage.SHOWN
            if (!shown && attempt >= 24) {
                failLogin("Spotify's account page stayed blank.")
            } else if (!shown || signup != null && !followedSignupMarket && attempt < 8) {
                main.postDelayed({ probeLoginPage(seq, ask, signup, attempt + 1) }, if (attempt < 8) 250L else 750L)
            }
        }
    }

    // ---- When a page doesn't load ----

    private fun fail(why: String) {
        log("failed: $why")
        status.update { it.copy(phase = Phase.FAILED, error = why) }
        failCalls(PlayerException(why))
    }

    /** A page didn't load. The login page says so; the player page says so and is tried again by itself. */
    private fun pageFailed(why: String) {
        if (loginMode) {
            failLogin(why)
            return
        }
        fail(why)
        if (!Prefs.loggedIn.value || retries >= RETRY_MS.size) return
        val wait = RETRY_MS[retries++]
        val ask = ++loadAsk
        main.postDelayed({
            if (ask == loadAsk && !loginMode && Prefs.loggedIn.value && status.value.phase == Phase.FAILED) {
                log("trying the player page again")
                load(HOME)
            }
        }, wait)
    }

    /** The page loaded but Spotify's player never appeared in it. */
    private fun bootFailed(why: String) {
        if (loginMode) {
            val cookie = Session.cookieSpDc()
            if (cookie == null || cookie == initialLoginCookie || status.value.login != LoginStage.CONFIRMING) {
                failLogin(why)
            } else {
                // The login itself worked. Go into the app, where Settings > Player shows what is wrong with the player.
                log("login: the session cookie is there, but the player didn't start")
                loginMode = false
                initialLoginCookie = null
                status.update { it.copy(login = LoginStage.NONE) }
                flushCookies()
                Prefs.signIn(cookie)
                fail(why)
            }
            return
        }
        pageFailed(why)
    }

    private fun watchNetwork() {
        try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val watcher = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Connections the relay opened on the previous network would only time out.
                    Relay.networkChanged()
                    main.post { onNetworkChanged() }
                }
            }
            if (Build.VERSION.SDK_INT >= 24) {
                cm.registerDefaultNetworkCallback(watcher)
            } else {
                // Android 6: every network that comes up, a VPN included (left out unless asked for).
                cm.registerNetworkCallback(
                    NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), watcher,
                )
            }
        } catch (e: Exception) {
            log("can't watch the network (${e.javaClass.simpleName})")
        }
    }

    private fun onNetworkChanged() {
        if (web == null || loginMode || !Prefs.loggedIn.value) return
        val now = SystemClock.elapsedRealtime()
        if (status.value.phase == Phase.FAILED) {
            log("the network is back: loading the player page")
            retries = 0
            load(HOME)
        } else if (drmFailedSeq == loadSeq && status.value.phase == Phase.READY && !state.value.playing && now - lastDrmReload > 60_000) {
            // The keys for protected audio need a certificate from Google the first time, and some
            // networks are refused by Google. Another network (a VPN that just came up) may not be.
            lastDrmReload = now
            log("the network changed and protected audio wasn't working: loading the player page to try again")
            load(HOME)
        }
    }

    // ---- Protected audio ----

    /**
     * A healthy player page asks for the device's DRM and registers itself as a Spotify device in
     * its first seconds. A page that does neither never will, and every play ends in "No such
     * device" (seen right after a login). Only a new WebView gets out of that.
     */
    private fun watchProtectedAudio(seq: Int) {
        main.postDelayed({
            if (seq != loadSeq || loginMode || status.value.phase != Phase.READY) return@postDelayed
            if (drmAsked || pageRegistered) return@postDelayed
            // Something plays: whatever the signs say, the page works. And with the relay off for this
            // page nobody sees the device register, so one sign alone is not enough to start over.
            if (state.value.playing || relayMode != "on") return@postDelayed
            val now = SystemClock.elapsedRealtime()
            rebuilds.removeAll { now - it > REBUILD_WINDOW_MS }
            if (rebuilds.size >= REBUILDS_MAX) {
                log("the page still hasn't set up protected audio or its device. Not starting over again for now.")
                return@postDelayed
            }
            rebuilds.add(now)
            log("the page never set up protected audio or its device: starting over with a new WebView")
            replaceWebView()
        }, DRM_WATCH_MS)
    }

    /** Throws the WebView away and makes a new one that loads what the old one was for. */
    private fun replaceWebView() {
        val old = web
        web = null
        if (old != null) {
            (old.parent as? ViewGroup)?.removeView(old)
            try { old.destroy() } catch (e: Exception) { }
        }
        failCalls(PageReloaded())
        loadSeq++
        loadAsk++
        wanted = ""
        onPlayerPage = false
        pageRegistered = false
        pageJoined = false
        state.value = NowPlaying()
        status.value = EngineStatus()
        // Made right away, also with no activity around; the UI attaches it when it next draws.
        create()
        generation.value = generation.value + 1
        if (loginMode) load(accountPage.url) else if (Prefs.loggedIn.value) load(HOME)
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
            loadWithOverviewMode = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
        }
        playerBrowser = false
        defaultUserAgentMetadata = if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            runCatching { WebSettingsCompat.getUserAgentMetadata(w.settings) }.getOrNull()
        } else null
        log("WebView $webViewVersion")
        if (Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)

        listener = installBridge(w)
        docStart = installDocumentStartScript(w)
        if (!docStart) log("this WebView can't run scripts at document start: the script is added when pages load")

        w.webChromeClient = Chrome()
        w.webViewClient = Client()
        drmAsked = false
        web = w
        setInteractive(false)
        return w
    }

    /** Use the standard WebView profile for credentials and the desktop profile for playback. */
    private fun configureBrowser(w: WebView, forPlayer: Boolean) {
        if (playerBrowser == forPlayer) return
        playerBrowser = forPlayer
        w.settings.loadWithOverviewMode = forPlayer
        if (forPlayer) {
            val missing = Spoof.applyTo(w.settings, chromeMajor)
            log("player browser: Chrome $chromeMajor on Linux" +
                if (missing.isEmpty()) "" else ", not available: " + missing.joinToString())
        } else {
            w.settings.userAgentString = null
            defaultUserAgentMetadata?.let {
                runCatching { WebSettingsCompat.setUserAgentMetadata(w.settings, it) }
            }
        }
    }

    /**
     * Gives the page the object it posts its messages to. On current WebViews that object only
     * exists in pages of open.spotify.com, and only the top page is listened to. Old WebViews get
     * a classic JavaScript interface, which every page and frame can see; there the key inside
     * each message is what keeps other pages out (see [onPageMessage]).
     * Returns true for the first kind.
     */
    private fun installBridge(w: WebView): Boolean {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            try {
                WebViewCompat.addWebMessageListener(
                    w, BRIDGE, setOf("https://$PLAYER_HOST"),
                    object : WebViewCompat.WebMessageListener {
                        override fun onPostMessage(
                            view: WebView,
                            message: WebMessageCompat,
                            sourceOrigin: Uri,
                            isMainFrame: Boolean,
                            replyProxy: JavaScriptReplyProxy,
                        ) {
                            if (isMainFrame) onPageMessage(message.data)
                        }
                    },
                )
                return true
            } catch (e: Exception) {
                Log.w(TAG, "message listener failed", e)
            }
        }
        w.addJavascriptInterface(LegacyBridge(), BRIDGE)
        return false
    }

    /** The message channel of old WebViews. Its method runs on a WebView background thread. */
    private class LegacyBridge {
        @JavascriptInterface
        fun postMessage(text: String?) {
            main.post { onPageMessage(text) }
        }
    }

    /** Adds wavelet.js at document start when the WebView supports it. Returns false on old WebViews. */
    private fun installDocumentStartScript(w: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return try {
            WebViewCompat.addDocumentStartJavaScript(w, script, setOf("https://$PLAYER_HOST"))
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
            if (onPlayerPage && !loginMode && message.messageLevel() == ConsoleMessage.MessageLevel.ERROR && status.value.phase != Phase.READY && pageNotes++ < 30) {
                // With the file and line: on an old WebView that is what names the function it lacks.
                val file = message.sourceId().orEmpty().substringBefore('?').substringAfterLast('/').take(50)
                log("page error: " + message.message().take(200) + if (file.isEmpty()) "" else " ($file:${message.lineNumber()})")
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
            return handleNavigation(view, request.url)
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
            handleNavigation(view, Uri.parse(url))

        private fun handleNavigation(view: WebView, url: Uri): Boolean {
            val host = url.host.orEmpty().lowercase()
            val allowed = url.scheme == "https" && NAV_HOSTS.any { host == it || host.endsWith(".$it") }
            if (!allowed) {
                log("didn't open ${url.scheme}://$host (not a Spotify or login site)")
                return true
            }
            if (view === web && loginMode && playerBrowser != (host == PLAYER_HOST)) {
                // Changing the user agent during a load can restart that load. Start the new page
                // with the right browser profile after stopping the navigation in progress.
                view.stopLoading()
                load(url.toString())
                return true
            }
            return false
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            if (view !== web) return
            val seq = ++loadSeq
            val host = hostOf(url)
            onPlayerPage = host == PLAYER_HOST
            pageRegistered = false
            pageJoined = false
            pageNotes = 0
            if (onPlayerPage) drmAsked = false
            accountDocumentReady = false
            sessionAnswer = null
            failCalls(PageReloaded())
            if (url == null || url.startsWith("about:")) return
            status.update {
                it.copy(
                    phase = Phase.LOADING, url = url, painted = false, error = null, anonymous = null,
                    login = when {
                        !loginMode -> LoginStage.NONE
                        onPlayerPage -> LoginStage.CONFIRMING
                        else -> LoginStage.LOADING
                    },
                )
            }
            if (!docStart && onPlayerPage) view.evaluateJavascript(script, null)
            if (onPlayerPage) {
                // If the script inside never reports back (it does within 90 seconds), say so instead of loading forever.
                main.postDelayed({
                    if (seq == loadSeq && status.value.phase == Phase.LOADING) bootFailed("Spotify's player didn't start within two minutes.")
                }, BOOT_TIMEOUT_MS)
            } else if (loginMode) {
                main.postDelayed({
                    if (seq == loadSeq && loginMode && status.value.login == LoginStage.LOADING) failLogin("The account page didn't load in time.")
                }, LOGIN_PAGE_TIMEOUT_MS)
            }
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            if (view !== web || url == null || hostOf(url) != hostOf(view.url)) return
            if (onPlayerPage) acceptNewLoginCookie(url)
            if (loginMode && !onPlayerPage) {
                accountDocumentReady = true
                watchLoginPage(loadSeq, url)
            } else {
                status.update { it.copy(painted = true) }
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (view !== web) return
            if (url != null && !url.startsWith("about:")) status.update { it.copy(url = url) }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (view !== web || url == null || url.startsWith("about:")) return
            log("page loaded: ${hostOf(url)}")
            if (onPlayerPage && hostOf(url) == PLAYER_HOST && hostOf(view.url) == PLAYER_HOST) {
                if (url == view.url) acceptNewLoginCookie(url)
                view.evaluateJavascript(script, null)
            }
            if (loginMode && !onPlayerPage && url == view.url) {
                // Some older WebViews report a completed document without a visual callback.
                accountDocumentReady = true
                watchLoginPage(loadSeq, url)
            } else if (!loginMode || onPlayerPage) {
                status.update { it.copy(painted = true) }
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (view !== web) return
            if (!request.isForMainFrame) {
                // One of the page's own files didn't arrive. Worth a line while the player isn't up yet.
                val what = error.description?.toString().orEmpty()
                if (!loginMode && status.value.phase != Phase.READY && "ERR_ABORTED" !in what && "BLOCKED_BY_CLIENT" !in what && pageNotes++ < 30) {
                    log("didn't load: ${request.url.host}/${request.url.lastPathSegment.orEmpty().take(50)}: $what")
                }
                return
            }
            val what = error.description?.toString().orEmpty()
            // A load that was replaced by another one (a redirect, a second loadUrl) is not a failure.
            if ("ERR_ABORTED" in what) return
            pageFailed("Couldn't load ${request.url.host}: $what (${error.errorCode}). Check your connection.")
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (view !== web || !request.isForMainFrame) return
            val code = response.statusCode
            val what = "${request.url.host} answered with an error (HTTP $code)."
            when {
                // A login or challenge page can answer with an error code and still be usable: only note it there.
                hostOf(request.url.toString()) != PLAYER_HOST -> log(what)
                // Spotify is busy or down for a moment: worth trying again.
                code >= 500 || code == 429 || loginMode -> pageFailed(what)
                else -> fail(what)
            }
        }

        @SuppressLint("WebViewClientOnReceivedSslError")
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            log("secure connection refused for ${hostOf(error.url)} (is the date on this device right?)")
        }

        @TargetApi(26)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view !== web) {
                try { view.destroy() } catch (e: Exception) { }
                return true
            }
            log("the WebView's process ended (crashed: ${detail.didCrash()}): starting a new one")
            replaceWebView()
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

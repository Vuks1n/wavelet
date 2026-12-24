package dev.wavelet.app

import android.app.Application
import android.net.Uri
import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import dev.wavelet.app.ui.PlayerViewport
import dev.wavelet.app.web.AccountPage
import dev.wavelet.app.web.LoginStage
import dev.wavelet.app.web.PlayerEngine
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** No network, stored credentials or player. Exercise real account routing with a shadow WebView. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AccountTest {
    private lateinit var app: Application
    private lateinit var browser: WebView
    private val looper get() = shadowOf(Looper.getMainLooper())
    private val shadow get() = shadowOf(browser)

    @Before fun init() {
        app = RuntimeEnvironment.getApplication()
        Prefs.init(app)
        PlayerEngine.init(app)
        browser = PlayerEngine.obtain(app)
        shadow.performNoPageLoadClientCallbacks()
        PlayerEngine.reset()
    }

    private fun start(page: AccountPage) {
        PlayerEngine.showAccount(page)
        looper.idle()
        assertEquals(page.url, shadow.lastLoadedUrl)
        assertFalse(browser.settings.loadWithOverviewMode)
        assertEquals(LoginStage.LOADING, PlayerEngine.status.value.login)
        assertFalse(Prefs.loggedIn.value)
    }

    private fun finishDocument(url: String, suggestion: String = "") {
        browser.loadUrl(url)
        val client = shadow.webViewClient
        client.onPageStarted(browser, url, null)
        client.onPageFinished(browser, url)
        shadow.lastEvaluatedJavascriptCallback.onReceiveValue("""[true,"$suggestion"]""")
    }

    @Test fun closingBeforeNavigationStartsCancelsThePendingLoad() {
        val before = shadow.lastLoadedUrl
        PlayerEngine.openLogin(AccountPage.SIGN_UP)
        PlayerEngine.closeLogin()
        looper.idle()
        assertEquals(before, shadow.lastLoadedUrl)
        assertEquals(LoginStage.NONE, PlayerEngine.status.value.login)
    }

    @Test fun diagnosticsExcludeAccountParametersAndPaths() {
        start(AccountPage.LOGIN)
        finishDocument("https://accounts.spotify.com/login/test-private-path?state=test-private-state")
        val report = PlayerEngine.report()
        assertFalse(report.contains("test-private-state"))
        assertFalse(report.contains("test-private-path"))
    }

    @Test fun loginAndSignupStaySeparate() {
        start(AccountPage.LOGIN)
        assertEquals("/login", Uri.parse(shadow.lastLoadedUrl).path)
        finishDocument(AccountPage.LOGIN.url)
        assertEquals(LoginStage.SHOWN, PlayerEngine.status.value.login)
        start(AccountPage.SIGN_UP)
        val uri = Uri.parse(shadow.lastLoadedUrl)
        assertEquals("accounts.spotify.com", uri.host)
        assertEquals("/login/signup", uri.path)
        assertEquals(PlayerEngine.HOME, uri.getQueryParameter("continue"))
        finishDocument(AccountPage.SIGN_UP.url)
        assertEquals(LoginStage.SHOWN, PlayerEngine.status.value.login)
        PlayerEngine.closeLogin()
        assertEquals(LoginStage.NONE, PlayerEngine.status.value.login)
        assertFalse(Prefs.loggedIn.value)
    }

    @Test fun regionalSignUpOnlyFollowsSpotifyOnce() {
        start(AccountPage.SIGN_UP)
        val initial = "https://www.spotify.com/us/signup/"
        val suggested = "https://www.spotify.com/ca-en/signup/"
        finishDocument(initial, suggested)
        assertEquals(suggested, shadow.lastLoadedUrl)
        finishDocument(suggested, initial)
        assertEquals(suggested, shadow.lastLoadedUrl)
        assertEquals(LoginStage.SHOWN, PlayerEngine.status.value.login)
        PlayerEngine.showAccount(AccountPage.SIGN_UP)
        looper.idle()
        assertEquals(suggested, shadow.lastLoadedUrl)
    }

    @Test fun unsafeOrUnrelatedDestinationsStayClosed() {
        start(AccountPage.SIGN_UP)
        val original = "https://www.spotify.com/us/signup/"
        listOf("https://www.spotify.com.example.org/de/signup/", "http://www.spotify.com/de/signup/",
            "https://www.spotify.com/account/", "https://www.spotify.com@invalid.example/de/signup/").forEach {
            finishDocument(original, it)
            assertEquals(original, shadow.lastLoadedUrl)
        }
    }

    @Test fun blankAccountAndLateCallbackCannotOverwriteClose() {
        start(AccountPage.LOGIN)
        val url = AccountPage.LOGIN.url
        shadow.webViewClient.onPageStarted(browser, url, null)
        shadow.webViewClient.onPageFinished(browser, url)
        val delayed = shadow.lastEvaluatedJavascriptCallback
        delayed.onReceiveValue("""[false,""]""")
        assertEquals(LoginStage.LOADING, PlayerEngine.status.value.login)
        PlayerEngine.closeLogin()
        delayed.onReceiveValue("""[true,""]""")
        looper.idleFor(60, TimeUnit.SECONDS)
        assertEquals(LoginStage.NONE, PlayerEngine.status.value.login)
        assertFalse(Prefs.loggedIn.value)
    }

    @Test fun toolbarAndKeyboardKeepNativePageInBounds() {
        val root = FrameLayout(app)
        val ui = View(app)
        val player = PlayerViewport(app)
        root.addView(player)
        root.addView(ui)
        player.addView(browser)
        player.display(account = true, shown = true)
        PlayerEngine.setInteractive(true)
        assertSame(player, root.getChildAt(1))
        assertTrue(browser.isFocusable)
        fun insets(ime: Int) = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(5, 65, 5, 41))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0,0,0,ime)).build()
        player.updateInsets(insets(417))
        val layout = player.layoutParams as FrameLayout.LayoutParams
        assertEquals(417, layout.bottomMargin)
        assertTrue(layout.topMargin > 65)
        assertEquals(5, layout.leftMargin)
        player.updateInsets(insets(0))
        assertEquals(41, (player.layoutParams as FrameLayout.LayoutParams).bottomMargin)
        player.display(account = false, shown = false)
        PlayerEngine.setInteractive(false)
        assertSame(ui, root.getChildAt(1))
        assertFalse(browser.isFocusable)
        assertEquals(0f, player.alpha)
    }
}

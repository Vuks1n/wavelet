package dev.wavelet.app.ui

import android.content.Context
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.zIndex
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.wavelet.app.Prefs
import dev.wavelet.app.share.ShareReceiver
import dev.wavelet.app.web.AccountPage
import dev.wavelet.app.web.LoginStage
import dev.wavelet.app.web.PlayerEngine

@Composable
fun WaveletRoot(tv: Boolean, player: PlayerViewport) {
    val vm: MainViewModel = viewModel()
    val loggedIn by Prefs.loggedIn.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    // A TV that a phone is playing on shows the phone's song, in its colors.
    val incoming by ShareReceiver.session.collectAsState()
    val colors = rememberAppColors(incoming?.now?.art?.takeIf { it.isNotEmpty() } ?: now.art, dynamic)
    val accountPage = vm.accountPage.takeUnless { loggedIn }

    WaveletTheme(colors, if (tv) TvDims else PhoneDims) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // One call site for both uses, so logging in with the web page keeps the same WebView
            // (and the page Spotify sent it to) as the hidden player.
            if (loggedIn || accountPage != null) EngineHost(player, accountPage, !tv || incoming == null)
            val sent = incoming
            when {
                tv && sent != null -> TvShareScreen(sent)
                accountPage != null -> WebLoginScreen(vm, accountPage)
                !loggedIn -> if (tv) TvLoginScreen(vm) else PhoneLoginScreen(vm)
                tv -> TvShell(vm)
                else -> PhoneShell(vm)
            }
            Box(Modifier.fillMaxSize().zIndex(3f)) { ToastHost(vm.toast) }
        }
    }
}

/**
 * The app's one WebView (see [PlayerEngine]).
 *
 * Normally it is the hidden Spotify web player: attached behind the native UI and fully
 * transparent. Nothing in the app depends on how the page is laid out, the size only has to be a
 * normal desktop window so Spotify shows its regular player.
 *
 * With an account page it shows Spotify under the bar of [WebLoginScreen]. It is in front of
 * that screen only while a login page with something on it is there ([LoginStage.SHOWN]). While a
 * page loads, after it failed, and while the web player confirms the login, the user sees that
 * screen's message instead of a blank page or Spotify's player.
 */
@Composable
private fun EngineHost(viewport: PlayerViewport, accountPage: AccountPage?, showAccount: Boolean) {
    val generation by PlayerEngine.generation.collectAsState()
    val status by PlayerEngine.status.collectAsState()
    val login = accountPage != null
    val shown = login && showAccount && status.login == LoginStage.SHOWN && status.error == null
    DisposableEffect(viewport, generation) {
        val view = PlayerEngine.obtain(viewport.context)
        viewport.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        onDispose {
            if (view.parent === viewport) {
                viewport.display(account = false, shown = false)
                viewport.removeView(view)
                PlayerEngine.released(view)
            }
        }
    }
    SideEffect { viewport.display(login, shown) }
    LaunchedEffect(generation, shown) {
        PlayerEngine.setInteractive(shown)
    }
    LaunchedEffect(accountPage) {
        if (accountPage != null) PlayerEngine.showAccount(accountPage) else PlayerEngine.start()
    }
}

/** The account WebView is a native sibling of Compose and sits in a window below the toolbar. */
class PlayerViewport(context: Context) : FrameLayout(context) {
    private var bars = Insets.NONE
    private var account = false
    private var inFront = false
    private val density get() = resources.displayMetrics.density

    init {
        layoutParams = LayoutParams((1100 * density).toInt(), (720 * density).toInt())
        alpha = 0f
    }

    fun updateInsets(insets: WindowInsetsCompat) {
        val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
        val next = insets.getInsets(types)
        if (next == bars) return
        bars = next
        if (account) resize()
    }

    fun display(account: Boolean, shown: Boolean) {
        if (this.account != account) {
            this.account = account
            alpha = if (account) 1f else 0f
            resize()
        }
        if (inFront == shown) return
        inFront = shown
        val root = parent as? FrameLayout ?: return
        if (shown) {
            bringToFront()
            getChildAt(0)?.postInvalidateOnAnimation()
        } else {
            root.getChildAt(0)?.bringToFront()
        }
    }

    private fun resize() {
        layoutParams = if (account) {
            LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                val toolbar = (LoginBarHeight.value * density).toInt()
                setMargins(bars.left, bars.top + toolbar, bars.right, bars.bottom)
            }
        } else {
            LayoutParams((1100 * density).toInt(), (720 * density).toInt())
        }
    }
}

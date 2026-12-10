package dev.wavelet.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.wavelet.app.Prefs
import dev.wavelet.app.share.ShareReceiver
import dev.wavelet.app.web.LoginStage
import dev.wavelet.app.web.PlayerEngine

@Composable
fun WaveletRoot(tv: Boolean) {
    val vm: MainViewModel = viewModel()
    val loggedIn by Prefs.loggedIn.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    // A TV that a phone is playing on shows the phone's song, in its colors.
    val incoming by ShareReceiver.session.collectAsState()
    val colors = rememberAppColors(incoming?.now?.art?.takeIf { it.isNotEmpty() } ?: now.art, dynamic)
    val webLogin = !loggedIn && vm.webLogin

    WaveletTheme(colors, if (tv) TvDims else PhoneDims) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // One call site for both uses, so logging in with the web page keeps the same WebView
            // (and the page Spotify sent it to) as the hidden player.
            if (loggedIn || webLogin) EngineHost(login = webLogin)
            val sent = incoming
            when {
                tv && sent != null -> TvShareScreen(sent)
                webLogin -> WebLoginScreen(vm)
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
 * With [login] it shows Spotify's login page under the bar of [WebLoginScreen]. It is in front of
 * that screen only while a login page with something on it is there ([LoginStage.SHOWN]). While a
 * page loads, after it failed, and while the web player confirms the login, the user sees that
 * screen's message instead of a blank page or Spotify's player.
 */
@Composable
private fun EngineHost(login: Boolean) {
    val generation by PlayerEngine.generation.collectAsState()
    val status by PlayerEngine.status.collectAsState()
    val shown = login && status.login == LoginStage.SHOWN
    key(generation) {
        AndroidView(
            factory = { ctx -> PlayerEngine.obtain(ctx) },
            onRelease = { PlayerEngine.released(it) },
            modifier = if (login) {
                Modifier
                    .zIndex(if (shown) 1f else 0f)
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = LoginBarHeight)
                    .navigationBarsPadding()
                    .imePadding()
            } else {
                Modifier.requiredSize(1100.dp, 720.dp).alpha(0f)
            },
        )
    }
    LaunchedEffect(generation, login) {
        PlayerEngine.setInteractive(login)
        if (login) PlayerEngine.openLogin() else PlayerEngine.start()
    }
}

package dev.wavelet.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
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
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.wavelet.app.Prefs
import dev.wavelet.app.web.PlayerEngine

@Composable
fun WaveletRoot(tv: Boolean) {
    val vm: MainViewModel = viewModel()
    val loggedIn by Prefs.loggedIn.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    val colors = rememberAppColors(now.art, dynamic)

    WaveletTheme(colors, if (tv) TvDims else PhoneDims) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (loggedIn) HiddenPlayer()
            when {
                !loggedIn && vm.webLogin -> WebLoginScreen(vm)
                !loggedIn -> if (tv) TvLoginScreen(vm) else PhoneLoginScreen(vm)
                tv -> TvShell(vm)
                else -> PhoneShell(vm)
            }
            ToastHost(vm.toast)
        }
    }
}

/**
 * The Spotify web player, attached but invisible behind the native UI. It's sized like a desktop
 * window so Spotify lays out its full player (the controls we click live in that layout).
 */
@Composable
private fun HiddenPlayer() {
    val generation by PlayerEngine.generation.collectAsState()
    key(generation) {
        AndroidView(
            factory = { ctx -> PlayerEngine.obtain(ctx) },
            onRelease = { PlayerEngine.released() },
            modifier = Modifier.requiredSize(1100.dp, 720.dp).alpha(0f),
        )
    }
    LaunchedEffect(generation) { PlayerEngine.start() }
}

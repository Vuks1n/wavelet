package dev.wavelet.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.Session
import dev.wavelet.app.pair.Lan
import dev.wavelet.app.pair.PairServer
import dev.wavelet.app.pair.Qr
import dev.wavelet.app.web.LoginStage
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.delay

@Composable
fun Logo(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(
            Brush.sweepGradient(listOf(Color(0xFF8B7BFF), Color(0xFFFF7AB6), Color(0xFFFFB36B), Color(0xFF6BE3FF), Color(0xFF8B7BFF))),
        ),
    )
}

@Composable
private fun WhiteButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.fillMaxWidth().height(52.dp).focusRing(shape, 1.03f).clip(shape).background(Color.White).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color(0xFF111111), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** Slowly scrolling wall of colored tiles behind the login card. */
@Composable
private fun Collage() {
    val t = rememberInfiniteTransition(label = "collage")
    val y by t.animateFloat(0f, 1f, infiniteRepeatable(tween(40_000, easing = LinearEasing)), label = "scroll")
    Row(
        Modifier.fillMaxSize().graphicsLayer {
            rotationZ = -14f
            scaleX = 1.5f
            scaleY = 1.5f
        },
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
    ) {
        repeat(4) { col ->
            Column(
                Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer {
                    translationY = (if (col % 2 == 0) -y else y - 1f) * 900f
                },
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                repeat(12) { k ->
                    val h = ((col * 47 + k * 83) % 360).toFloat()
                    Box(
                        Modifier.requiredSize(120.dp).clip(RoundedCornerShape(24.dp)).background(
                            Brush.linearGradient(listOf(Color.hsl(h, 0.8f, 0.6f), Color.hsl((h + 60f) % 360f, 0.8f, 0.35f))),
                        ),
                    )
                }
            }
        }
    }
}

// ---------------- Phone ----------------

@Composable
fun PhoneLoginScreen(vm: MainViewModel) {
    val c = LocalColors.current
    var paste by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Collage()
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.85f)))))
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(14.dp)
                .fillMaxWidth()
                .panel(RoundedCornerShape(32.dp), high = true)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Logo(56.dp)
            Spacer(Modifier.height(14.dp))
            Text("Music, minus the clutter", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "Log in with your Spotify account. Wavelet plays everything through the official web player, out of sight.",
                fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            WhiteButton("Log in") { vm.webLogin = true }
            Spacer(Modifier.height(10.dp))
            Text(
                if (paste) "Hide" else "Paste an sp_dc cookie instead",
                Modifier.clip(RoundedCornerShape(50)).clickable { paste = !paste }.padding(10.dp),
                color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
            if (paste) {
                BasicTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        error = null
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().panel(RoundedCornerShape(14.dp)).padding(14.dp),
                    decorationBox = { inner ->
                        Box {
                            if (value.isEmpty()) Text("AQBx7…", color = Faint, fontSize = 14.sp)
                            inner()
                        }
                    },
                )
                if (error != null) {
                    Text(error.orEmpty(), Modifier.fillMaxWidth().padding(top = 6.dp), color = Color(0xFFFF8A8A), fontSize = 12.5.sp)
                }
                Spacer(Modifier.height(8.dp))
                WhiteButton("Continue") {
                    if (Session.valid(value)) Session.applySpDc(value)
                    else error = "That doesn't look like an sp_dc value. It's usually over 100 characters."
                }
            }
        }
    }
}

// ---------------- TV ----------------

@Composable
fun TvLoginScreen(vm: MainViewModel) {
    var url by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var vpn by remember { mutableStateOf(false) }
    val ctx = LocalContext.current.applicationContext
    DisposableEffect(Unit) {
        val server = PairServer { spDc -> Session.applySpDc(spDc) { vm.showToast("Logged in from your phone", Icons.Rounded.Tv) } }
        url = server.start(ctx)
        code = server.code
        vpn = Lan.vpnOn(ctx)
        onDispose { server.stop() }
    }
    val qr = remember(url) { url?.let { Qr.bitmap(it, 600).asImageBitmap() } }
    val focus = rememberInitialFocus(true)

    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Row(Modifier.fillMaxSize().padding(horizontal = 72.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(40.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Wavelet", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(24.dp))
                Text("Log in with\nyour phone", fontSize = 52.sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp)
                Spacer(Modifier.height(20.dp))
                Step(1, "Open Wavelet on your phone")
                Step(2, "Go to Settings › Log in a TV and scan this code")
                Step(3, "Your phone sends its login to this TV")
                Spacer(Modifier.height(26.dp))
                Pill("Log in on this TV instead", Icons.Rounded.Lock, Modifier.initialFocus(focus)) { vm.webLogin = true }
                Spacer(Modifier.height(18.dp))
                Text(
                    "Or skip the login: play a song on your phone, open it, and tap Play on TV.",
                    fontSize = 16.sp, color = Dim,
                )
            }
            Spacer(Modifier.width(56.dp))
            Column(
                Modifier.width(380.dp).panel(RoundedCornerShape(32.dp), high = true).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (qr != null) {
                    Image(qr, "Login QR code", Modifier.size(300.dp).clip(RoundedCornerShape(20.dp)))
                    Spacer(Modifier.height(16.dp))
                    Text(code, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(6.dp))
                    Text("No Wavelet on your phone? Open this in its browser:", fontSize = 13.sp, color = Dim, textAlign = TextAlign.Center)
                    Text(url.orEmpty(), fontSize = 14.sp, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(10.dp))
                    Text("Waiting for your phone…", fontSize = 16.sp, color = Color.White.copy(alpha = 0.8f))
                    if (vpn) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "A VPN is on. The code uses this TV's home-network address, so the VPN can stay on. " +
                                "If the phone can't reach the TV, allow local network (LAN) access in the VPN app.",
                            fontSize = 12.sp, color = Dim, textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Text("Connect this TV to Wi-Fi or Ethernet to log in with your phone.", fontSize = 18.sp, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).panel(RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Text("$n", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Text(text, fontSize = 19.sp, color = Color.White.copy(alpha = 0.8f))
    }
}

// ---------------- Spotify login page ----------------

/** Height of the bar above Spotify's login page. The WebView is laid out right below it (see Root.kt). */
val LoginBarHeight = 62.dp

/**
 * Everything around Spotify's login page: the bar on top, and what to show while a page is
 * loading, while the login is being confirmed, or when it failed. The page itself is the app's one
 * WebView ([PlayerEngine]), which Root.kt puts on top of this screen while a login page with
 * something on it is there.
 * The login is done when the web player Spotify sends the page on to says somebody is logged in;
 * PlayerEngine watches for that ([LoginStage]).
 */
@Composable
fun WebLoginScreen(vm: MainViewModel) {
    val status by PlayerEngine.status.collectAsState()
    val clipboard = LocalClipboardManager.current
    val c = LocalColors.current
    var slow by remember { mutableStateOf(false) }
    BackHandler { if (PlayerEngine.canGoBack()) PlayerEngine.goBack() else vm.webLogin = false }
    val stage = status.login
    val failed = stage == LoginStage.FAILED || status.error != null
    LaunchedEffect(status.url, stage, failed) {
        slow = false
        if (!failed && stage != LoginStage.SHOWN) {
            delay(20_000)
            slow = true
        }
    }
    val host = remember(status.url) { Uri.parse(status.url).host ?: "accounts.spotify.com" }
    val copy = {
        clipboard.setText(AnnotatedString(PlayerEngine.report()))
        vm.showToast("Details copied")
    }
    // The empty pointerInput keeps touches from falling through to the WebView while it's still behind this screen.
    Column(Modifier.fillMaxSize().background(Color(0xFF121212)).pointerInput(Unit) {}) {
        Row(
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(LoginBarHeight - 16.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.12f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(Icons.Rounded.Close, "Close") { vm.webLogin = false }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = Dim, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(host, color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
            BarIcon(Icons.Rounded.Refresh, "Reload") { PlayerEngine.openLogin() }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (failed) {
                Text("Couldn't log in", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(status.error ?: "Something went wrong.", fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center)
            } else {
                CircularProgressIndicator(color = c.accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
                Spacer(Modifier.height(14.dp))
                Text(
                    if (stage == LoginStage.CONFIRMING) "Signing you in…" else "Loading Spotify's login page… ${status.progress}%",
                    fontSize = 15.sp, color = Dim, textAlign = TextAlign.Center,
                )
            }
            PlayerEngine.oldWebViewNote?.let { note ->
                Spacer(Modifier.height(14.dp))
                Text(
                    "$note Spotify's pages may stay blank.",
                    fontSize = 13.sp, color = Color(0xFFFFC46B), textAlign = TextAlign.Center,
                )
            }
            if (failed || slow) {
                Spacer(Modifier.height(18.dp))
                if (!failed) {
                    Text(
                        "This is taking long. You can try again, or go back and paste an sp_dc cookie instead.",
                        fontSize = 13.sp, color = Dim, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                }
                // After a failure the next try starts with no cookies and no stored pages: a half-finished
                // login is what usually keeps Spotify sending the page back.
                Pill("Try again", Icons.Rounded.Refresh, primary = true) { PlayerEngine.openLogin(clean = failed) }
                Spacer(Modifier.height(10.dp))
                Pill("Copy details", null, onClick = copy)
            }
        }
    }
}

@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).focusRing(RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Color.White, modifier = Modifier.size(20.dp)) }
}

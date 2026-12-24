package dev.wavelet.app.ui

import android.net.Uri
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.widthIn
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
private fun LoginButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(18.dp))
            .background(LocalColors.current.accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = OnAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun PhoneLoginScreen(vm: MainViewModel) {
    val c = LocalColors.current
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val short = config.screenHeightDp < 600
    val discSpace = if (short) 148.dp else minOf(config.screenWidthDp.dp, (config.screenHeightDp.dp - 390.dp).coerceIn(195.dp, 420.dp))
    var paste by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = paste) { paste = false; value = ""; error = null }
    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(vertical = if (short) 8.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Wordmark()
            Box(
                Modifier.fillMaxWidth().height(discSpace).clipToBounds()
                    .waves(c.accent, .62f),
                contentAlignment = Alignment.Center,
            ) {
                Record(Modifier.fillMaxHeight(.72f).aspectRatio(1f))
                Box(Modifier.size(discSpace * .178f).clip(CircleShape).background(Bg), contentAlignment = Alignment.Center) {
                    Logo(discSpace * .127f)
                }
            }
            Column(
                Modifier.widthIn(max = 480.dp).padding(horizontal = 26.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Your music,\nyour way.", fontFamily = DisplayFace, fontSize = if (short) 29.sp else 43.sp, lineHeight = if (short) 31.sp else 43.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-2).sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Text("Bring your Spotify library to Wavelet. Listen on your phone or play on TV.",
                    fontSize = 15.sp, lineHeight = 21.sp, color = Dim, textAlign = TextAlign.Center)
                Spacer(Modifier.height(if (short) 14.dp else 28.dp))
                LoginButton("Continue with Spotify") { vm.webLogin = true }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (paste) "Hide other options" else "Other sign-in options",
                    Modifier.clip(RoundedCornerShape(50)).clickable {
                        if (paste) { value = ""; error = null }
                        paste = !paste
                    }.padding(14.dp),
                    color = Dim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
                if (paste) {
                    Text("Use your own session cookie. Keep it private.", fontSize = 13.sp, color = Dim)
                    Spacer(Modifier.height(10.dp))
                    BasicTextField(
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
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
                                if (value.isEmpty()) Text("sp_dc", color = Faint, fontSize = 14.sp)
                                inner()
                            }
                        },
                    )
                    if (error != null) {
                        Text(error.orEmpty(), Modifier.fillMaxWidth().padding(top = 6.dp), color = Color(0xFFFF8A8A), fontSize = 12.5.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    LoginButton("Continue") {
                        if (Session.valid(value)) Session.applySpDc(value)
                        else error = "That doesn't look like an sp_dc value. It's usually over 100 characters."
                    }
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
                Wordmark()
                Spacer(Modifier.height(24.dp))
                Text("Log in with\nyour phone", fontFamily = DisplayFace, fontSize = 49.sp, letterSpacing = (-2).sp, fontWeight = FontWeight.Bold, lineHeight = 56.sp)
                Spacer(Modifier.height(20.dp))
                Step(1, "Open Wavelet on your phone")
                Step(2, "Go to Settings › Log in a TV and scan this code")
                Step(3, "Your phone sends its login to this TV")
                Spacer(Modifier.height(26.dp))
                Pill("Log in on this TV instead", Icons.Rounded.Lock, Modifier.initialFocus(focus)) { vm.webLogin = true }
                Spacer(Modifier.height(18.dp))
                Text(
                    "You can also choose Play on TV from the player on your phone.",
                    fontSize = 16.sp, color = Dim,
                )
            }
            Spacer(Modifier.width(56.dp))
            Column(
                Modifier.width(380.dp).panel(RoundedCornerShape(24.dp), high = true).waves(LocalColors.current.accent, .09f).padding(28.dp),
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

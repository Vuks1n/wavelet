package dev.wavelet.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tv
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.Session
import dev.wavelet.app.pair.Lan
import dev.wavelet.app.pair.PairServer
import dev.wavelet.app.pair.Qr
import dev.wavelet.app.web.AccountPage
import dev.wavelet.app.web.LoginStage
import dev.wavelet.app.web.PlayerEngine
import kotlinx.coroutines.delay

@Composable
private fun LoginButton(text: String, primary: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp)
            .then(if (primary) Modifier.clip(shape).background(LocalColors.current.accent)
                else Modifier.panel(shape, high = true))
            .pressable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (primary) OnAccent else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (primary) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(19.dp), tint = OnAccent)
        }
    }
}

@Composable
fun PhoneLoginScreen(vm: MainViewModel) {
    var other by remember { mutableStateOf(false) }
    BackHandler(enabled = other) { other = false }
    BoxWithConstraints(Modifier.fillMaxSize().background(Bg).navigationBarsPadding().imePadding()) {
        val wide = maxWidth >= 540.dp && maxWidth > maxHeight
        val short = maxHeight < 605.dp || wide
        val painting: @Composable (Modifier) -> Unit = { box ->
            Box(box) {
                Skyline(Modifier.fillMaxSize(), fade = true)
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 21.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Wordmark()
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { box ->
            Column(box.verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 18.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (wide) Spacer(Modifier.statusBarsPadding())
                if (other) {
                    SessionOptions { other = false }
                } else {
                    val font = if (short) 30 else 44
                    Text(buildAnnotatedString {
                        append(if (short) "Music " else "Your music,\n")
                        withStyle(SpanStyle(color = Lime)) { append("in motion.") }
                    }, fontFamily = DisplayFace, fontWeight = FontWeight.Bold, fontSize = font.sp, lineHeight = (font + 1).sp,
                        letterSpacing = (-1.6).sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(if (short) 7.dp else 12.dp))
                    Text("Connect your Spotify account to Wavelet.", color = Dim, fontSize = 15.sp,
                        lineHeight = 20.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(if (short) 16.dp else 26.dp))
                    LoginButton("Log in") { vm.accountPage = AccountPage.LOGIN }
                    Spacer(Modifier.height(10.dp))
                    LoginButton("Sign up", primary = false) { vm.accountPage = AccountPage.SIGN_UP }
                    Text("Other sign-in options",
                        Modifier.clip(CircleShape).pressable { other = true }.padding(16.dp),
                        fontSize = 14.sp, color = Dim, fontWeight = FontWeight.SemiBold)
                }
                if (!short) Spacer(Modifier.height(12.dp))
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                painting(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.weight(1f).widthIn(max = 460.dp))
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                val maxArt = this@BoxWithConstraints.maxWidth * 1.16f
                val artHeight = (this@BoxWithConstraints.maxHeight - if (short) 258.dp else 358.dp).coerceIn(0.dp, maxArt)
                val height by animateDpAsState(if (other) minOf(artHeight, this@BoxWithConstraints.maxHeight * .36f) else artHeight, label = "scene")
                if (height >= 110.dp) painting(Modifier.fillMaxWidth().height(height))
                else Spacer(Modifier.statusBarsPadding())
                Box(Modifier.weight(1f).widthIn(max = 480.dp), contentAlignment = Alignment.Center) {
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun SessionOptions(close: () -> Unit) {
    val c = LocalColors.current
    var value by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Session sign-in", fontSize = 23.sp, fontFamily = DisplayFace, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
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
        Text("Back to login", Modifier.clip(CircleShape).pressable(onClick = close).padding(16.dp),
            color = c.accent, fontWeight = FontWeight.Bold)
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
        Row(Modifier.fillMaxSize().padding(horizontal = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 22.dp)) {
                Wordmark()
                Spacer(Modifier.height(24.dp))
                Text("Log in with\nyour phone", fontFamily = DisplayFace, fontSize = 39.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp)
                Spacer(Modifier.height(20.dp))
                Step(1, "Open Wavelet on your phone")
                Step(2, "Go to Settings › Log in a TV and scan this code")
                Step(3, "Your phone sends its login to this TV")
                Spacer(Modifier.height(26.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Log in", Icons.Rounded.Lock, Modifier.initialFocus(focus), primary = true) { vm.accountPage = AccountPage.LOGIN }
                    Pill("Sign up", null) { vm.accountPage = AccountPage.SIGN_UP }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    "You can also choose Play on TV from the player on your phone.",
                    fontSize = 16.sp, color = Dim,
                )
            }
            Spacer(Modifier.width(56.dp))
            Column(
                Modifier.width(354.dp).panel(RoundedCornerShape(25.dp), high = true).verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (qr != null) {
                    Image(qr, "Login QR code", Modifier.size(246.dp).clip(RoundedCornerShape(20.dp)))
                    Spacer(Modifier.height(16.dp))
                    Text(code, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(6.dp))
                    Text("Or open this address on your phone", fontSize = 13.sp, color = Dim, textAlign = TextAlign.Center)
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
 * PlayerEngine opens the app when Spotify returns a new session or its web player confirms the login.
 */
@Composable
fun WebLoginScreen(vm: MainViewModel, page: AccountPage) {
    val status by PlayerEngine.status.collectAsState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val c = LocalColors.current
    var slow by remember { mutableStateOf(false) }
    val close = {
        PlayerEngine.closeLogin()
        vm.accountPage = null
    }
    BackHandler { if (PlayerEngine.canGoBack()) PlayerEngine.goBack() else close() }
    val stage = status.login
    val failed = stage == LoginStage.FAILED || status.error != null
    val shown = stage == LoginStage.SHOWN && !failed
    val signUp = page == AccountPage.SIGN_UP
    LaunchedEffect(status.url, stage, failed) {
        slow = false
        if (!failed && stage != LoginStage.SHOWN) {
            delay(5_000)
            slow = true
        }
    }
    val host = remember(status.url, page) { Uri.parse(status.url.ifEmpty { page.url }).host.orEmpty() }
    val browserSignup: () -> Unit = {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.spotify.com/signup"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            vm.showToast("No browser is available on this device")
        }
    }
    val copy = {
        clipboard.setText(AnnotatedString(PlayerEngine.report()))
        vm.showToast("Details copied")
    }
    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(LoginBarHeight - 16.dp)
                .clip(RoundedCornerShape(50))
                .background(SurfaceHigh),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarIcon(Icons.Rounded.Close, "Close", close)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = Dim, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(host, color = Color.White, fontSize = if (signUp) 12.sp else 14.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            if (signUp) {
                BarIcon(Icons.Rounded.OpenInBrowser, "Open sign-up in browser", browserSignup)
                Text(
                    "Log in",
                    Modifier.focusRing(RoundedCornerShape(50)).clickable { vm.accountPage = AccountPage.LOGIN }.padding(12.dp),
                    color = Color.White, fontSize = 14.sp,
                )
            } else {
                BarIcon(Icons.Rounded.Refresh, "Reload") { PlayerEngine.openLogin(page) }
            }
        }
        if (shown) return@Column
        Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 470.dp).verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (failed) {
                    Text(if (signUp) "Couldn't sign up" else "Couldn't log in", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(status.error ?: "Something went wrong.", fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center)
                } else {
                    Meter(Modifier.size(42.dp), c.accent)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        if (stage == LoginStage.CONFIRMING) "Signing you in…" else if (signUp) "Opening Spotify sign-up…" else "Opening Spotify login…",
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
                            "This is taking longer than usual. You can try again.",
                            fontSize = 13.sp, color = Dim, textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    // After a failure the next try starts with no cookies and no stored pages: a half-finished
                    // login is what usually keeps Spotify sending the page back.
                    Pill("Try again", Icons.Rounded.Refresh, primary = true) { PlayerEngine.openLogin(page, clean = failed) }
                    Spacer(Modifier.height(10.dp))
                    if (signUp) {
                        Pill("Sign up in browser", Icons.Rounded.OpenInBrowser, onClick = browserSignup)
                        Spacer(Modifier.height(8.dp))
                        Text("After signing up, return here and tap Log in.", fontSize = 14.sp,
                            color = Dim, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                    }
                    Pill("Copy details", null, onClick = copy)
                }
            }
        }
    }
}

@Composable
private fun BarIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).focusRing(RoundedCornerShape(50)).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Color.White, modifier = Modifier.size(20.dp)) }
}

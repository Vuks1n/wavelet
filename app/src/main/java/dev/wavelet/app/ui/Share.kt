package dev.wavelet.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.share.Incoming
import dev.wavelet.app.share.ShareFinder
import dev.wavelet.app.share.ShareReceiver
import dev.wavelet.app.share.ShareService
import dev.wavelet.app.share.Tv

// ---------------- TV: what a phone is playing here ----------------

/**
 * The TV while a phone sends it sound: the cover, the song, where it is at. Shown in place of
 * everything else, logged in or not. The remote's keys go to the phone; Back ends it.
 */
@Composable
fun TvShareScreen(incoming: Incoming) {
    val c = LocalColors.current
    val now = incoming.now
    val view = LocalView.current
    DisposableEffect(Unit) {
        // A TV with nothing but a still picture would start its screen saver.
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler { ShareReceiver.stop() }
    val focus = rememberInitialFocus(true)

    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Row(Modifier.fillMaxSize().padding(horizontal = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(
                now.art.ifEmpty { null },
                Modifier.size(380.dp).shadow(48.dp, RoundedCornerShape(36.dp), ambientColor = c.b1, spotColor = c.b1),
                RoundedCornerShape(36.dp),
            )
            Spacer(Modifier.width(64.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.panel(RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Cast, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("From ${incoming.from}", fontSize = 16.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                }
                Spacer(Modifier.height(26.dp))
                if (now.hasTrack) {
                    Text(
                        if (now.ad) "Advertisement" else now.title,
                        fontSize = 50.sp, lineHeight = 56.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(now.artist, fontSize = 26.sp, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (now.album.isNotEmpty() && now.album != now.title) {
                        Spacer(Modifier.height(4.dp))
                        Text(now.album, fontSize = 18.sp, color = Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Text("Ready", fontSize = 50.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(10.dp))
                    Text("Pick a song on the phone", fontSize = 26.sp, color = Color.White.copy(alpha = 0.8f))
                }
                Spacer(Modifier.height(34.dp))
                ProgressLine(if (now.dur > 0) (now.pos / now.dur.toFloat()).coerceIn(0f, 1f) else 0f, if (now.ad) Amber else c.accent, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(fmt(now.pos), fontSize = 16.sp, color = Dim)
                    Text(if (now.hasTrack && !now.playing) "Paused" else "", fontSize = 16.sp, color = Dim)
                    Text(fmt(now.dur), fontSize = 16.sp, color = Dim)
                }
                Spacer(Modifier.height(26.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    RoundButton(Icons.Rounded.SkipPrevious, "Previous", size = 60.dp) { ShareReceiver.command("prev") }
                    RoundButton(
                        if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play",
                        size = 72.dp, strong = true, modifier = Modifier.initialFocus(focus),
                    ) { ShareReceiver.command("toggle") }
                    RoundButton(Icons.Rounded.SkipNext, "Next", size = 60.dp) { ShareReceiver.command("next") }
                    Spacer(Modifier.width(10.dp))
                    Pill("Stop", Icons.Rounded.Stop) { ShareReceiver.stop() }
                }
            }
        }
    }
}

// ---------------- Phone: choose a TV ----------------

/** What the search for TVs has come to. */
private sealed interface Search {
    data object Looking : Search
    data object NoNetwork : Search
    data class Found(val tvs: List<Tv>) : Search
}

/**
 * The phone's "Play on TV" card: finds TVs, and on a tap asks Android for what recording the
 * app's own sound takes (the microphone permission, then the "start recording" question).
 */
@Composable
fun ShareSheet(vm: MainViewModel) {
    val ctx = LocalContext.current
    val sharing by ShareService.state.collectAsState()
    var search by remember { mutableStateOf<Search>(Search.Looking) }
    var round by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf<Tv?>(null) }

    val record = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val tv = picked
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null && tv != null) {
            ShareService.start(ctx.applicationContext, result.resultCode, data, tv)
        } else {
            vm.showToast("Nothing is sent without Android's permission to record.")
        }
    }
    val askRecord = {
        val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try {
            record.launch(mpm.createScreenCaptureIntent())
        } catch (e: Exception) {
            vm.showToast("This phone has no way to record its sound (${e.javaClass.simpleName}).")
        }
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) askRecord() else vm.showToast("Android only lets an app record its own sound with the microphone permission. No microphone is used.")
    }
    val start = { tv: Tv ->
        picked = tv
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) askRecord()
        else microphone.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(round, sharing == null) {
        if (!ShareService.supported || sharing != null) return@LaunchedEffect
        search = Search.Looking
        search = ShareFinder.find(ctx.applicationContext)?.let { Search.Found(it) } ?: Search.NoNetwork
    }
    BackHandler { vm.showShare = false }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .clickable(remember { MutableInteractionSource() }, null) { vm.showShare = false },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .navigationBarsPadding().padding(12.dp).fillMaxWidth()
                .panel(RoundedCornerShape(24.dp), high = true)
                .clickable(remember { MutableInteractionSource() }, null) { }
                .verticalScroll(rememberScrollState()).padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Play on TV", Modifier.weight(1f), fontFamily = DisplayFace, fontSize = 25.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-.7).sp)
                RoundButton(Icons.Rounded.Close, "Close") { vm.showShare = false }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Open Wavelet on your TV and connect both devices to the same Wi-Fi.",
                fontSize = 14.sp, color = Dim,
            )
            Spacer(Modifier.height(18.dp))
            val s = sharing
            when {
                !ShareService.supported -> Text("Sending sound to a TV needs Android 10 or newer on this phone.", fontSize = 15.sp)
                s != null -> {
                    TvRow(s.tv, if (s.connected) "Playing there now. This phone is muted." else "Connecting…", busy = !s.connected, onClick = null)
                    Spacer(Modifier.height(16.dp))
                    Pill("Stop", Icons.Rounded.Stop, primary = true) { ShareService.stop(ctx.applicationContext) }
                }
                else -> when (val f = search) {
                    Search.Looking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = LocalColors.current.accent, strokeWidth = 3.dp, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Looking for TVs on this Wi-Fi…", fontSize = 15.sp, color = Dim)
                    }
                    Search.NoNetwork -> Text("Connect this phone to the same Wi-Fi as the TV.", fontSize = 15.sp)
                    is Search.Found -> {
                        if (f.tvs.isEmpty()) {
                            Text("No TV found. Open Wavelet on the TV and put both on the same Wi-Fi.", fontSize = 15.sp)
                            if (dev.wavelet.app.pair.Lan.vpnOn(ctx)) {
                                Spacer(Modifier.height(6.dp))
                                Text("A VPN is on. It can stay on, but it has to allow local network (LAN) access.", fontSize = 13.sp, color = Dim)
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                f.tvs.forEach { tv -> TvRow(tv, tv.host, busy = false) { start(tv) } }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Android asks to record next. Only this app's sound is sent, never the microphone or the screen.", fontSize = 12.sp, color = Faint)
                        }
                        Spacer(Modifier.height(14.dp))
                        Pill("Look again", Icons.Rounded.Refresh) { round++ }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvRow(tv: Tv, sub: String, busy: Boolean, onClick: (() -> Unit)?) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.06f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(LocalColors.current.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Tv, null, tint = OnAccent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(tv.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 13.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (busy) CircularProgressIndicator(color = LocalColors.current.accent, strokeWidth = 3.dp, modifier = Modifier.size(20.dp))
    }
}

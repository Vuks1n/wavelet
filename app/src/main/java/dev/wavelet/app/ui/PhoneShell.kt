package dev.wavelet.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.Prefs
import dev.wavelet.app.api.Item
import dev.wavelet.app.ui.MainViewModel.Tab
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import kotlin.math.max

private val phoneTabs = listOf(
    Triple(Tab.HOME, Icons.Rounded.Home, "Home"),
    Triple(Tab.DISCOVER, Icons.Rounded.Explore, "Discover"),
    Triple(Tab.LIBRARY, Icons.Rounded.LibraryMusic, "Library"),
)

@Composable
fun PhoneShell(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pad = PaddingValues(top = top + 8.dp, bottom = bottom + if (now.hasTrack) 180.dp else 110.dp)

    BackHandler(enabled = vm.tab != Tab.HOME && vm.detail == null) { vm.selectTab(Tab.HOME) }
    BackHandler(enabled = vm.detail != null) { vm.closeDetail() }

    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Crossfade(vm.tab, label = "tab") { t ->
            when (t) {
                Tab.HOME -> HomeScreen(vm, pad)
                Tab.DISCOVER -> DiscoverScreen(vm, pad)
                Tab.LIBRARY -> LibraryScreen(vm, pad)
                Tab.SEARCH -> SearchScreen(vm, pad)
                Tab.SETTINGS -> SettingsScreen(vm, pad, null)
            }
        }

        var lastDetail by remember { mutableStateOf<Item?>(null) }
        vm.detail?.let { lastDetail = it }
        AnimatedVisibility(
            vm.detail != null,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            lastDetail?.let { DetailScreen(vm, it, pad) }
        }

        // Floating glass controls: mini player above a tab bar and a separate search button.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = bottom + 14.dp),
        ) {
            AnimatedVisibility(now.hasTrack) { MiniPlayer(vm, now) }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TabBar(vm)
                Spacer(Modifier.weight(1f))
                val onSearch = vm.tab == Tab.SEARCH
                val c = LocalColors.current
                Box(
                    Modifier.size(66.dp).glass(CircleShape, if (onSearch) 1.8f else 1.2f, floating = true).clickable { vm.selectTab(Tab.SEARCH) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Search, "Search", tint = if (onSearch) c.accent else Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }

        AnimatedVisibility(vm.showSettings, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            BackHandler(enabled = vm.showSettings) { vm.showSettings = false }
            Box(Modifier.fillMaxSize()) {
                AppBackground()
                SettingsScreen(vm, PaddingValues(top = top + 8.dp, bottom = bottom + 24.dp)) { vm.showSettings = false }
            }
        }
        AnimatedVisibility(vm.showNow, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
            NowPlayingSheet(vm)
        }
    }
}

@Composable
private fun TabBar(vm: MainViewModel) {
    val c = LocalColors.current
    val idx = phoneTabs.indexOfFirst { it.first == vm.tab }
    val w = 84.dp
    val x by animateDpAsState(w * max(idx, 0), spring(dampingRatio = 0.62f, stiffness = 380f), label = "tabIndicator")
    val shape = RoundedCornerShape(50)
    Box(Modifier.glass(shape, 1.2f, floating = true).padding(4.dp)) {
        if (idx >= 0) {
            // The selected tab sits in a brighter glass "lens" tinted with the accent color.
            Box(
                Modifier.offset(x = x).size(w, 58.dp)
                    .glass(shape, 1.6f)
                    .background(c.accent.copy(alpha = 0.18f)),
            )
        }
        Row {
            phoneTabs.forEach { (t, icon, label) ->
                val on = vm.tab == t
                val tint = if (on) c.accent else Color.White.copy(alpha = 0.8f)
                Column(
                    Modifier.size(w, 58.dp).clip(shape).clickable { vm.selectTab(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
                    Text(label, color = tint, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(vm: MainViewModel, now: NowPlaying) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    Box(Modifier.fillMaxWidth().height(62.dp).glass(shape, 1.3f, floating = true).clickable { vm.showNow = true }) {
        Row(Modifier.fillMaxSize().padding(start = 7.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SpinningArt(now.art, Modifier.size(48.dp), now.playing)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (now.ad) "Advertisement" else now.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (now.ad) "Ad · turn on the ad blocker to skip these" else now.artist,
                    fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { PlayerEngine.toggle() }) {
                Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play")
            }
            IconButton(onClick = { PlayerEngine.next() }) { Icon(Icons.Rounded.SkipNext, "Next") }
        }
        ProgressLine(
            if (now.dur > 0) now.pos / now.dur.toFloat() else 0f,
            if (now.ad) Amber else c.accent,
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 30.dp, vertical = 3.dp).fillMaxWidth(),
        )
    }
}

@Composable
private fun NowPlayingSheet(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val adblock by Prefs.adblock.collectAsState()
    val blocked by Prefs.blocked.collectAsState()
    val c = LocalColors.current
    var drag by remember { mutableStateOf<Float?>(null) }
    BackHandler(enabled = vm.showNow) { vm.showNow = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AppBackground()
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 26.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassButton(Icons.Rounded.KeyboardArrowDown, "Close") { vm.showNow = false }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING ON", fontSize = 11.sp, color = Dim, letterSpacing = 1.sp)
                    Text("This phone", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                GlassButton(Icons.Rounded.Settings, "Settings") {
                    vm.showNow = false
                    vm.showSettings = true
                }
            }

            val scale by animateFloatAsState(if (now.playing) 1f else 0.86f, spring(dampingRatio = 0.55f, stiffness = 300f), label = "art")
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.aspectRatio(1f).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
                ) {
                    Art(now.art, Modifier.fillMaxSize(), RoundedCornerShape(26.dp))
                    if (now.ad) {
                        Column(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                "Advertisement",
                                Modifier.clip(RoundedCornerShape(50)).background(Amber).padding(horizontal = 14.dp, vertical = 6.dp),
                                color = Color(0xFF2A1800), fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (adblock) "Skipping it…" else "The ad blocker is off. Turn it on in settings to skip these.",
                                textAlign = TextAlign.Center, color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (now.ad) "Advertisement" else now.title.ifEmpty { "Nothing playing" },
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(now.artist, fontSize = 16.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                GlassButton(
                    if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (vm.liked) "Remove from Liked songs" else "Add to Liked songs",
                    tint = if (vm.liked) Pink else Color.White,
                ) { vm.toggleLike() }
            }

            val pos = drag ?: now.pos.toFloat()
            Slider(
                value = pos.coerceIn(0f, max(1, now.dur).toFloat()),
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { vm.seek(it.toInt()) }
                    drag = null
                },
                valueRange = 0f..max(1, now.dur).toFloat(),
                enabled = !now.ad,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                    disabledThumbColor = Amber,
                    disabledActiveTrackColor = Amber,
                ),
                modifier = Modifier.padding(top = 8.dp),
            )
            Row {
                Text(fmt(pos.toInt()), fontSize = 12.sp, color = Faint)
                Spacer(Modifier.weight(1f))
                Text("-" + fmt(now.dur - pos.toInt()), fontSize = 12.sp, color = Faint)
            }

            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { PlayerEngine.shuffle() }) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (now.shuffle) c.accent else Faint)
                }
                IconButton(onClick = { PlayerEngine.prev() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(38.dp))
                }
                Box(
                    Modifier.size(82.dp).glass(CircleShape, 1.8f).clickable { PlayerEngine.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (now.playing) "Pause" else "Play", modifier = Modifier.size(40.dp),
                    )
                }
                IconButton(onClick = { PlayerEngine.next() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = { PlayerEngine.repeat() }) {
                    Icon(Icons.Rounded.Repeat, "Repeat", tint = if (now.repeat) c.accent else Faint)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Pill("This phone", Icons.Rounded.Cast) { }
                Pill(
                    if (adblock) "$blocked ads skipped" else "Ad blocker off",
                    if (adblock) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator,
                    tint = if (adblock) Color(0xFF9FF0C4) else Color.White,
                ) {
                    vm.showNow = false
                    vm.showSettings = true
                }
            }
        }
    }
}

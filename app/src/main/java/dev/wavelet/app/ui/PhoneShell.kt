package dev.wavelet.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.Prefs
import dev.wavelet.app.api.Item
import dev.wavelet.app.ui.MainViewModel.Tab
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.share.ShareService
import dev.wavelet.app.web.PlayerEngine
import kotlin.math.max

private val phoneTabs = listOf(
    Triple(Tab.HOME, Icons.Rounded.Home, "Home"),
    Triple(Tab.DISCOVER, Icons.Rounded.Explore, "Discover"),
    Triple(Tab.SEARCH, Icons.Rounded.Search, "Search"),
    Triple(Tab.LIBRARY, Icons.Rounded.LibraryMusic, "Library"),
)

private val NavHeight = 68.dp
private val MiniHeight = 64.dp
private val DockGap = 10.dp
private val DockLift = 12.dp

@Composable
fun PhoneShell(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val pad = PaddingValues(top = top + 8.dp, bottom = bottom + DockLift + NavHeight + 18.dp + if (now.hasTrack) MiniHeight + DockGap else 0.dp)

    BackHandler(enabled = vm.tab != Tab.HOME && vm.detail == null) { vm.selectTab(Tab.HOME) }
    BackHandler(enabled = vm.detail != null) { vm.closeDetail() }

    // Scrolling down a list slides the floating bar away and lets the mini player settle in its
    // place; scrolling up, or going somewhere else, brings the bar back.
    var tucked by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val scrollWatch = remember(density) {
        val step = with(density) { 28.dp.toPx() }
        object : NestedScrollConnection {
            var run = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = consumed.y
                if (dy == 0f) return Offset.Zero
                // Count only movement in one direction: a change of direction starts over.
                run = if ((dy < 0) == (run < 0)) run + dy else dy
                if (run < -step) tucked = true else if (run > step) tucked = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(vm.tab, vm.detail) { tucked = false }
    val tuck by animateFloatAsState(if (tucked) 1f else 0f, tween(320), label = "tuck")

    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Box(Modifier.fillMaxSize().nestedScroll(scrollWatch)) {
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
        }

        // Lists fade to black behind the dock, so no half rows show between and under the pills.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(bottom + DockLift + NavHeight + 48.dp + if (now.hasTrack) MiniHeight + DockGap else 0.dp)
                .graphicsLayer { translationY = tuck * (if (now.hasTrack) MiniHeight + DockGap else NavHeight + DockLift + bottom + 48.dp).toPx() }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Bg.copy(alpha = 0.9f), 1f to Bg)),
        )

        // The dock: two floating pills, the mini player over the bar of places.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp)) {
            AnimatedVisibility(
                now.hasTrack,
                // When the bar is away the mini player rests where the bar was.
                Modifier.graphicsLayer { translationY = tuck * (NavHeight + DockGap).toPx() },
            ) { MiniPlayer(vm, now) }
            Spacer(Modifier.height(DockGap))
            BottomNav(vm, Modifier.graphicsLayer { translationY = tuck * (NavHeight + DockLift + bottom + 8.dp).toPx() })
            Spacer(Modifier.height(bottom + DockLift))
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
        AnimatedVisibility(vm.showShare, enter = fadeIn(), exit = fadeOut()) { ShareSheet(vm) }
    }
}

/** The floating bar of places: round icons, and the current one a pill in the accent that also carries its name. */
@Composable
private fun BottomNav(vm: MainViewModel, modifier: Modifier) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().height(NavHeight).clip(shape).background(Surface).border(1.dp, Hairline, shape).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        phoneTabs.forEach { (t, icon, label) ->
            val on = vm.tab == t
            val fill by animateColorAsState(if (on) c.accent else Color.White.copy(alpha = 0.06f), tween(220), label = "navFill")
            val tint by animateColorAsState(if (on) OnAccent else Color.White.copy(alpha = 0.72f), tween(220), label = "navTint")
            Row(
                Modifier.height(48.dp).clip(shape).background(fill).clickable { vm.selectTab(t) }
                    .animateContentSize(tween(220)).padding(horizontal = if (on) 18.dp else 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
                if (on) {
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(vm: MainViewModel, now: NowPlaying) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    val line = if (now.ad) Amber else c.accent
    val done = if (now.dur > 0) (now.pos / now.dur.toFloat()).coerceIn(0f, 1f) else 0f
    Row(
        Modifier.fillMaxWidth().height(MiniHeight).clip(shape).background(tintedSurface()).border(1.dp, Hairline, shape)
            .clickable { vm.showNow = true }.padding(start = 7.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The cover as a disc, with how far the song is drawn as a ring around it.
        Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 2.5.dp.toPx()
                val inset = Offset(w / 2, w / 2)
                val box = Size(size.width - w, size.height - w)
                drawArc(Color.White.copy(alpha = 0.14f), 0f, 360f, false, inset, box, style = Stroke(w))
                drawArc(line, -90f, 360f * done, false, inset, box, style = Stroke(w, cap = StrokeCap.Round))
            }
            Art(now.art, Modifier.size(40.dp), CircleShape)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(if (now.ad) "Advertisement" else now.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (now.ad) "Ad · turn on the ad blocker to skip these" else now.artist,
                fontSize = 12.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(c.accent).clickable { PlayerEngine.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play",
                tint = OnAccent, modifier = Modifier.size(24.dp),
            )
        }
        IconButton(onClick = { PlayerEngine.next() }) { Icon(Icons.Rounded.SkipNext, "Next") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingSheet(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val adblock by Prefs.adblock.collectAsState()
    val blocked by Prefs.blocked.collectAsState()
    val c = LocalColors.current
    var drag by remember { mutableStateOf<Float?>(null) }
    BackHandler(enabled = vm.showNow) { vm.showNow = false }

    // Black, lit from above by a wide glow in the song's color.
    Box(
        Modifier.fillMaxSize().background(Bg).drawWithCache {
            val glow = Brush.radialGradient(listOf(c.b1.copy(alpha = 0.46f), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.2f), size.width * 0.95f)
            onDrawBehind { drawRect(glow) }
        },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Rounded.KeyboardArrowDown, "Close") { vm.showNow = false }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("PLAYING ON", fontSize = 11.sp, color = Dim, letterSpacing = 1.6.sp, fontWeight = FontWeight.Medium)
                    Text("This phone", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                RoundButton(Icons.Rounded.Settings, "Settings") {
                    vm.showNow = false
                    vm.showSettings = true
                }
            }

            val scale by animateFloatAsState(if (now.playing) 1f else 0.86f, spring(dampingRatio = 0.55f, stiffness = 300f), label = "art")
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.aspectRatio(1f).graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }.shadow(28.dp, RoundedCornerShape(32.dp)),
                ) {
                    Art(now.art, Modifier.fillMaxSize(), RoundedCornerShape(32.dp))
                    if (now.ad) {
                        Column(
                            Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(28.dp),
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
                        fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(now.artist, fontSize = 16.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundButton(
                    if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    if (vm.liked) "Remove from Liked songs" else "Add to Liked songs",
                    size = 48.dp,
                    tint = if (vm.liked) c.accent else Color.White,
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
                // A thin line and a small round handle in place of Material's chunky slider.
                thumb = { Box(Modifier.size(15.dp).clip(CircleShape).background(Color.White)) },
                track = { state ->
                    val span = state.valueRange.endInclusive - state.valueRange.start
                    val done = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.16f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(done).clip(RoundedCornerShape(50)).background(if (now.ad) Amber else c.accent))
                    }
                },
                modifier = Modifier.padding(top = 10.dp),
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
                Box(Modifier.size(58.dp).panel(CircleShape).clickable { PlayerEngine.prev() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous", modifier = Modifier.size(32.dp))
                }
                Box(
                    Modifier.size(80.dp).clip(CircleShape).background(c.accent).clickable { PlayerEngine.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (now.playing) "Pause" else "Play", tint = OnAccent, modifier = Modifier.size(42.dp),
                    )
                }
                Box(Modifier.size(58.dp).panel(CircleShape).clickable { PlayerEngine.next() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipNext, "Next", modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = { PlayerEngine.repeat() }) {
                    Icon(Icons.Rounded.Repeat, "Repeat", tint = if (now.repeat) c.accent else Faint)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val sharing by ShareService.state.collectAsState()
                Pill(sharing?.tv?.name ?: "Play on TV", Icons.Rounded.Cast, primary = sharing != null) { vm.showShare = true }
                Pill(
                    if (adblock) "$blocked ads skipped" else "Ad blocker off",
                    if (adblock) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator,
                    tint = if (adblock) c.accent else Color.White,
                ) {
                    vm.showNow = false
                    vm.showSettings = true
                }
            }
        }
    }
}

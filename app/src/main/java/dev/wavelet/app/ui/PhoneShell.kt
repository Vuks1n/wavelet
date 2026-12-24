package dev.wavelet.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Forum
import dev.wavelet.app.LarpLink
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

private val NavHeight = 65.dp
private val MiniHeight = 70.dp
private val DockGap = 7.dp
private val DockLift = 7.dp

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

        // The dock: a compact player and four labeled tabs, with room for system gestures.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp)) {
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

@Composable
private fun BottomNav(vm: MainViewModel, modifier: Modifier) {
    val c = LocalColors.current
    Row(modifier.fillMaxWidth().height(NavHeight).panel(RoundedCornerShape(22.dp), high = true)
        .selectableGroup().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        phoneTabs.forEach { (tab, icon, label) ->
            val selected = vm.tab == tab
            val ink by animateColorAsState(if (selected) c.accent else Faint, label = "tab")
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp))
                .selectable(selected, role = Role.Tab) { vm.selectTab(tab) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(icon, null, Modifier.size(23.dp), tint = ink)
                Spacer(Modifier.height(3.dp))
                Text(label, color = ink, fontSize = 11.sp, lineHeight = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun MiniPlayer(vm: MainViewModel, now: NowPlaying) {
    val c = LocalColors.current
    val accent = if (now.ad) Amber else c.accent
    val fraction = if (now.dur > 0) (now.pos / now.dur.toFloat()).coerceIn(0f, 1f) else 0f
    val shape = RoundedCornerShape(19.dp)
    Box(Modifier.fillMaxWidth().height(MiniHeight).clip(shape).background(tintedSurface()).border(1.dp, Hairline, shape)
        .clickable(onClickLabel = "Open player") { vm.showNow = true }) {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Art(now.art, Modifier.size(48.dp), RoundedCornerShape(11.dp), now.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (now.ad) "Advertisement" else now.title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (now.ad) "Wavelet" else now.artist, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { PlayerEngine.toggle() }) {
                Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (now.playing) "Pause" else "Play",
                    tint = accent, modifier = Modifier.size(32.dp))
            }
            IconButton(onClick = { PlayerEngine.next() }) { Icon(Icons.Rounded.SkipNext, "Next") }
        }
        ProgressLine(fraction, accent, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp).height(3.dp))
    }
}

@Composable
private fun NowPlayingSheet(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val sharing by ShareService.state.collectAsState()
    val c = LocalColors.current
    BackHandler(enabled = vm.showNow) { vm.showNow = false }
    Box(Modifier.fillMaxSize().background(Bg).drawWithCache {
        val glow = Brush.radialGradient(listOf(c.b1.copy(alpha = .37f), Color.Transparent),
            Offset(size.width * .53f, size.height * .15f), size.width * .95f)
        onDrawBehind { drawRect(glow) }
    }) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.showNow = false }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Close", Modifier.size(30.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (now.playing) "NOW PLAYING" else "PAUSED", color = c.accent,
                        letterSpacing = 1.65.sp, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Text(sharing?.tv?.name ?: now.album.ifBlank { "This phone" }, color = Dim, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.showNow = false; vm.showSettings = true }) {
                    Icon(Icons.Rounded.Settings, "Settings")
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (maxWidth > 570.dp && maxHeight < maxWidth) {
                    val artSize = minOf(maxHeight - 22.dp, maxWidth * .4f).coerceAtLeast(72.dp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Box(Modifier.weight(.9f), contentAlignment = Alignment.Center) {
                            Cover(now, Modifier.size(artSize))
                        }
                        Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                            Deck(vm, now)
                        }
                    }
                } else {
                    val short = maxHeight < 540.dp
                    val side = minOf(maxWidth - 14.dp, (maxHeight - if (short) 312.dp else 336.dp).coerceIn(98.dp, 460.dp))
                    Column(Modifier.widthIn(max = 510.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight).padding(vertical = if (short) 4.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                        Cover(now, Modifier.size(side))
                        Spacer(Modifier.height(if (short) 6.dp else 12.dp))
                        Deck(vm, now, short)
                    }
                }
            }
        }
    }
}

@Composable
private fun Cover(now: NowPlaying, modifier: Modifier) {
    val scale by animateFloatAsState(if (now.playing) 1f else .91f, spring(dampingRatio = .71f), label = "cover")
    val shape = RoundedCornerShape(22.dp)
    Box(modifier.graphicsLayer { scaleX = scale; scaleY = scale }.shadow(18.dp, shape).clip(shape)) {
        Crossfade(now.art to now.title, label = "sleeve") { (art, title) ->
            Art(art, Modifier.fillMaxSize(), shape, title)
        }
        if (now.ad) {
            Box(Modifier.fillMaxSize().background(Bg.copy(alpha = .7f)), contentAlignment = Alignment.Center) {
                Text("Advertisement", color = Amber, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Deck(vm: MainViewModel, now: NowPlaying, short: Boolean = false) {
    val c = LocalColors.current
    val accent = if (now.ad) Amber else c.accent
    val sharing by ShareService.state.collectAsState()
    val link by Prefs.larp.collectAsState()
    val context = LocalContext.current
    var drag by remember(now.title, now.trackId) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (now.ad) "Advertisement" else now.title.ifBlank { "Nothing playing" },
                fontSize = if (short) 23.sp else 29.sp, lineHeight = if (short) 25.sp else 31.sp, fontFamily = DisplayFace, fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(now.artist, fontSize = 16.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { vm.toggleLike() }, enabled = !now.ad && now.hasTrack) {
            Icon(if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (vm.liked) "Remove from Liked songs" else "Add to Liked songs",
                Modifier.size(28.dp), tint = if (vm.liked) accent else Dim)
        }
    }
    val pos = (drag ?: now.pos.toFloat()).coerceIn(0f, max(1, now.dur).toFloat())
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
        Slider(value = pos, onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { vm.seek(it.toInt()) }; drag = null },
            valueRange = 0f..max(1, now.dur).toFloat(), enabled = !now.ad && now.dur > 0,
            thumb = { Box(Modifier.width(4.dp).height(34.dp).clip(CircleShape).background(Color.White)) },
            track = { state ->
                val done = state.value / state.valueRange.endInclusive
                Canvas(Modifier.fillMaxWidth().height(29.dp)) {
                    // A decorative scale, never a recording or analysis of the user's audio.
                    val steps = (size.width / 5.dp.toPx()).toInt().coerceAtLeast(1)
                    for (i in 0 until steps) {
                        val f = (i + .5f) / steps
                        val half = size.height * (.13f + .27f * kotlin.math.abs(kotlin.math.sin(i * .7f) * kotlin.math.cos(i * .147f)))
                        drawLine(if (f < done) accent else Faint.copy(alpha = .48f),
                            Offset(size.width * f, center.y - half), Offset(size.width * f, center.y + half),
                            2.8.dp.toPx(), StrokeCap.Round)
                    }
                }
            })
        Row {
            Text(fmt(pos.toInt()), fontSize = 13.sp, color = Dim)
            Spacer(Modifier.weight(1f))
            Text(fmt(now.dur), fontSize = 13.sp, color = Dim)
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = if (short) 5.dp else 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { PlayerEngine.shuffle() }) {
            Icon(Icons.Rounded.Shuffle, if (now.shuffle) "Turn shuffle off" else "Shuffle", tint = if (now.shuffle) accent else Faint)
        }
        IconButton(onClick = { PlayerEngine.prev() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(36.dp)) }
        Box(Modifier.weight(1f, fill = false).widthIn(max = if (short) 62.dp else 74.dp).aspectRatio(1f).clip(CircleShape).background(accent)
            .clickable { PlayerEngine.toggle() }, contentAlignment = Alignment.Center) {
            Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (now.playing) "Pause" else "Play", Modifier.fillMaxSize(.54f), tint = OnAccent)
        }
        IconButton(onClick = { PlayerEngine.next() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(36.dp)) }
        IconButton(onClick = { PlayerEngine.repeat() }) {
            Icon(Icons.Rounded.Repeat, if (now.repeat) "Turn repeat off" else "Repeat", tint = if (now.repeat) accent else Faint)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        PlayerShortcut(Modifier.weight(1f), sharing?.tv?.name ?: "Play on TV", true, sharing != null) { vm.showShare = true }
        PlayerShortcut(Modifier.weight(1f), "Discord", false, link) {
            if (link) {
                if (!LarpLink.open(context)) vm.showToast("Open LARP RPC from your apps.")
            } else {
                vm.showNow = false
                vm.showSettings = true
            }
        }
    }
}

@Composable
private fun PlayerShortcut(modifier: Modifier, title: String, cast: Boolean, active: Boolean, onClick: () -> Unit) {
    val tint = if (active) LocalColors.current.accent else Dim
    Row(modifier.height(50.dp).panel(RoundedCornerShape(16.dp), high = true).clickable(onClick = onClick)
        .padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (cast) Icons.Rounded.Cast else Icons.Rounded.Forum, null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 14.sp, color = tint, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

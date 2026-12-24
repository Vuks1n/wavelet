package dev.wavelet.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forum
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.LarpLink
import dev.wavelet.app.Prefs
import dev.wavelet.app.api.Item
import dev.wavelet.app.share.ShareService
import dev.wavelet.app.ui.MainViewModel.Tab
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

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
    val motion = LocalMotion.current
    val tabState = rememberSaveableStateHolder()
    val now by PlayerEngine.state.collectAsState()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val wide = LocalConfiguration.current.screenWidthDp >= 620
    val dockHeight = when {
        !now.hasTrack -> NavHeight
        wide -> MiniHeight
        else -> MiniHeight + DockGap + NavHeight
    }
    val pad = PaddingValues(top = top + 8.dp, bottom = bottom + DockLift + dockHeight + 18.dp)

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
    val tuck by animateFloatAsState(if (tucked && motion && !wide) 1f else 0f, tween(260), label = "tuck")

    Box(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        AppBackground()
        Box(Modifier.fillMaxSize().nestedScroll(scrollWatch)) {
            CompositionLocalProvider(LocalMotion provides
                (motion && !vm.showSettings && !vm.showNow && !vm.showShare && vm.detail == null)) {
                AnimatedContent(vm.tab, transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    if (motion) {
                        (slideInHorizontally(tween(325, easing = LinearOutSlowInEasing)) { dir * it / 7 } +
                            fadeIn(tween(220, delayMillis = 35))) togetherWith
                            (slideOutHorizontally(tween(190)) { -dir * it / 10 } + fadeOut(tween(145)))
                    } else fadeIn(tween(100)) togetherWith fadeOut(tween(95))
                }, label = "tab") { t ->
                    tabState.SaveableStateProvider(t.name) {
                        when (t) {
                            Tab.HOME -> HomeScreen(vm, pad)
                            Tab.DISCOVER -> DiscoverScreen(vm, pad)
                            Tab.LIBRARY -> LibraryScreen(vm, pad)
                            Tab.SEARCH -> SearchScreen(vm, pad)
                            Tab.SETTINGS -> SettingsScreen(vm, pad, null)
                        }
                    }
                }
            }

            var lastDetail by remember { mutableStateOf<Item?>(null) }
            vm.detail?.let { lastDetail = it }
            AnimatedVisibility(
                vm.detail != null,
                enter = if (motion) slideInHorizontally(tween(310)) { it / 2 } + fadeIn() else fadeIn(tween(110)),
                exit = if (motion) slideOutHorizontally(tween(250)) { it / 2 } + fadeOut() else fadeOut(tween(100)),
            ) {
                lastDetail?.let { DetailScreen(vm, it, pad) }
            }
        }

        // Lists fade to black behind the dock, so no half rows show between and under the pills.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(bottom + DockLift + dockHeight + 48.dp)
                .graphicsLayer { translationY = tuck * (if (now.hasTrack) MiniHeight + DockGap else NavHeight + DockLift + bottom + 48.dp).toPx() }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Bg.copy(alpha = 0.9f), 1f to Bg)),
        )

        // The dock: a compact player and four labeled tabs, with room for system gestures.
        if (wide && now.hasTrack) {
            Row(Modifier.align(Alignment.BottomCenter).widthIn(max = 870.dp).fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, bottom = bottom + DockLift),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1.1f)) {
                    CompositionLocalProvider(LocalMotion provides (motion && !vm.showSettings && !vm.showNow && !vm.showShare)) {
                        MiniPlayer(vm, now)
                    }
                }
                BottomNav(vm, Modifier.weight(1f))
            }
        } else Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 500.dp).fillMaxWidth().padding(horizontal = 12.dp)) {
            AnimatedVisibility(
                now.hasTrack,
                // When the bar is away the mini player rests where the bar was.
                Modifier.graphicsLayer { translationY = tuck * (NavHeight + DockGap).toPx() },
            ) {
                CompositionLocalProvider(LocalMotion provides (motion && !vm.showSettings && !vm.showNow && !vm.showShare)) {
                    MiniPlayer(vm, now)
                }
            }
            Spacer(Modifier.height(DockGap))
            BottomNav(vm, Modifier.graphicsLayer { translationY = tuck * (NavHeight + DockLift + bottom + 8.dp).toPx() })
            Spacer(Modifier.height(bottom + DockLift))
        }

        AnimatedVisibility(vm.showSettings,
            enter = if (motion) slideInVertically(tween(310)) { it / 6 } + fadeIn(tween(230)) else fadeIn(tween(100)),
            exit = if (motion) slideOutVertically(tween(250)) { it / 6 } + fadeOut(tween(200)) else fadeOut(tween(90))) {
            BackHandler(enabled = vm.showSettings) { vm.showSettings = false }
            Box(Modifier.fillMaxSize()) {
                AppBackground()
                SettingsScreen(vm, PaddingValues(top = top + 8.dp, bottom = bottom + 24.dp)) { vm.showSettings = false }
            }
        }
        AnimatedVisibility(vm.showNow,
            enter = if (motion) slideInVertically(tween(360, easing = LinearOutSlowInEasing)) { it * 3 / 4 } +
                fadeIn(tween(160)) else fadeIn(tween(100)),
            exit = if (motion) slideOutVertically(tween(285)) { it } + fadeOut(tween(200)) else fadeOut(tween(100))) {
            CompositionLocalProvider(LocalMotion provides (motion && !vm.showShare)) { NowPlayingSheet(vm) }
        }
        AnimatedVisibility(vm.showShare,
            enter = if (motion) slideInVertically(tween(290)) { it / 8 } + fadeIn(tween(210)) else fadeIn(tween(110)),
            exit = if (motion) slideOutVertically(tween(210)) { it / 8 } + fadeOut(tween(170)) else fadeOut(tween(90))) { ShareSheet(vm) }
    }
}

@Composable
private fun BottomNav(vm: MainViewModel, modifier: Modifier) {
    val c = LocalColors.current
    val index = phoneTabs.indexOfFirst { it.first == vm.tab }.coerceAtLeast(0)
    val motion = LocalMotion.current
    val position by animateFloatAsState(index.toFloat(),
        if (motion) spring(dampingRatio = .79f, stiffness = 450f) else snap(), label = "dock")
    BoxWithConstraints(modifier.fillMaxWidth().height(NavHeight).panel(RoundedCornerShape(24.dp), high = true)
        .padding(5.dp)) {
        val width = maxWidth / phoneTabs.size
        Box(Modifier.width(width).fillMaxHeight().offset {
            IntOffset((width.toPx() * position).roundToInt(), 0)
        }.padding(horizontal = 1.dp).clip(RoundedCornerShape(19.dp)).background(c.accent.copy(.14f)))
        Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            phoneTabs.forEach { (tab, icon, label) ->
                val selected = vm.tab == tab
                val ink by animateColorAsState(if (selected) c.accent else Dim, tween(180), label = "tab")
                val lift by animateFloatAsState(if (selected && motion) 1f else 0f,
                    spring(dampingRatio = .58f, stiffness = 545f), label = "active")
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(19.dp))
                    .selectable(selected, role = Role.Tab) { vm.selectTab(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(icon, null, Modifier.size(22.dp).graphicsLayer {
                        scaleX = 1f + .12f * lift
                        scaleY = scaleX
                        translationY = -lift * 1.dp.toPx()
                    }, tint = ink)
                    Spacer(Modifier.height(3.dp))
                    Text(label, color = ink, fontSize = 11.sp, lineHeight = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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
            Crossfade(now.art to now.title, label = "mini art") { (art, title) ->
                Art(art, Modifier.size(48.dp), RoundedCornerShape(11.dp), title)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (now.ad) "Advertisement" else now.title, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (now.ad) "Wavelet" else now.artist, color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (now.playing && !now.ad && LocalConfiguration.current.screenWidthDp >= 350) Meter(Modifier.size(19.dp), accent)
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
    var pull by remember { mutableStateOf(0f) }
    val motion = LocalMotion.current
    val settle by animateFloatAsState(pull, if (pull == 0f) spring(stiffness = 590f) else snap(), label = "pull")
    val gestures = Modifier.pointerInput(now.trackId, now.ad, motion) {
        val threshold = 66.dp.toPx()
        var delta = Offset.Zero
        detectDragGestures(
            onDragStart = { delta = Offset.Zero },
            onDragCancel = { pull = 0f },
            onDragEnd = {
                if (delta.y >= threshold && delta.y > abs(delta.x)) vm.showNow = false
                else if (!now.ad && abs(delta.x) >= threshold && abs(delta.x) > abs(delta.y)) {
                    if (delta.x < 0f) PlayerEngine.next() else PlayerEngine.prev()
                }
                pull = 0f
            },
        ) { change, movement ->
            change.consume()
            delta += movement
            if (motion && delta.y > abs(delta.x)) pull = delta.y.coerceAtMost(threshold * 2f)
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = settle }.background(Bg).drawWithCache {
        val glow = Brush.radialGradient(listOf(c.b1.copy(alpha = .37f), Color.Transparent),
            Offset(size.width * .53f, size.height * .15f), size.width * .95f)
        onDrawBehind { drawRect(glow) }
    }) {
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.67f)
            .waves(c.accent,.105f))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 6.dp)) {
            Row(gestures, verticalAlignment = Alignment.CenterVertically) {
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
                            Cover(now, Modifier.size(artSize).then(gestures))
                        }
                        Column(Modifier.weight(1.1f).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                            Deck(vm, now, short = this@BoxWithConstraints.maxHeight < 340.dp)
                        }
                    }
                } else {
                    val short = maxHeight < 540.dp
                    val side = minOf(maxWidth - 14.dp, (maxHeight - if (short) 312.dp else 336.dp).coerceIn(98.dp, 460.dp))
                    Column(Modifier.widthIn(max = 510.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight).padding(vertical = if (short) 4.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                        Cover(now, Modifier.size(side).then(gestures))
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
    val motion = LocalMotion.current
    val running = now.playing && !now.ad
    val reveal by animateFloatAsState(if (running) 1f else 0f,
        if (motion) spring(dampingRatio = .77f, stiffness = 175f) else snap(), label = "sleeve")
    val spin by phase(10.5f, running)
    val shape = RoundedCornerShape(21.dp)
    Box(modifier, contentAlignment = Alignment.Center) {
        Record(Modifier.fillMaxSize(.825f).graphicsLayer {
            translationX = reveal * size.width * .106f
            rotationZ = spin * 360f
        })
        Box(Modifier.fillMaxSize(.86f).graphicsLayer { translationX = -reveal * size.width * .08f }
            .shadow(15.dp, shape).clip(shape)) {
            AnimatedContent(now.art to now.title, transitionSpec = {
                if (motion) (scaleIn(initialScale = .89f) + fadeIn(tween(260))) togetherWith
                    (scaleOut(targetScale = 1.05f) + fadeOut(tween(160)))
                else fadeIn(tween(110)) togetherWith fadeOut(tween(90))
            }, label = "sleeve art") { (art, title) ->
                Art(art, Modifier.fillMaxSize(), shape, title)
            }
            if (now.ad) {
                Box(Modifier.fillMaxSize().background(Bg.copy(alpha = .7f)), contentAlignment = Alignment.Center) {
                    Text("Advertisement", color = Amber, fontWeight = FontWeight.Bold)
                }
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
    val motion = LocalMotion.current
    val beat by phase(2.6f, now.playing && !now.ad)
    val favorite = remember(now.trackId) { Animatable(1f) }
    var previousLike by remember(now.trackId) { mutableStateOf(vm.liked) }
    LaunchedEffect(vm.liked, motion) {
        if (motion && vm.liked && !previousLike) {
            previousLike = true
            favorite.animateTo(1.32f, tween(100))
            favorite.animateTo(1f, spring(dampingRatio = .54f, stiffness = 510f))
        } else {
            previousLike = vm.liked
            favorite.snapTo(1f)
        }
    }
    var drag by remember(now.title, now.trackId) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Crossfade(Triple(now.title, now.artist, now.ad), modifier = Modifier.weight(1f),
            animationSpec = tween(210), label = "title") { (title, artist, ad) ->
            Column {
                Text(if (ad) "Advertisement" else title.ifBlank { "Nothing playing" },
                fontSize = if (short) 23.sp else 29.sp, lineHeight = if (short) 25.sp else 31.sp, fontFamily = DisplayFace, fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(artist, fontSize = 16.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = { vm.toggleLike() }, enabled = !now.ad && now.hasTrack) {
            Icon(if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (vm.liked) "Remove from Liked songs" else "Add to Liked songs",
                Modifier.size(28.dp).graphicsLayer { scaleX = favorite.value; scaleY = scaleX }, tint = if (vm.liked) accent else Dim)
        }
    }
    val progress = remember(now.trackId, now.title) { Animatable(now.pos.toFloat()) }
    LaunchedEffect(now.pos, now.playing, motion) {
        val target = now.pos.toFloat()
        if (motion && now.playing && target - progress.value in 0f..1.5f) {
            progress.animateTo(target, tween(600, easing = LinearEasing))
        } else progress.snapTo(target)
    }
    val pos = (drag ?: now.pos.toFloat()).coerceIn(0f, max(1, now.dur).toFloat())
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
        Slider(modifier = Modifier.semantics { contentDescription = "Seek" },
            value = (drag ?: progress.value).coerceIn(0f, max(1,now.dur).toFloat()), onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { vm.seek(it.toInt()) }; drag = null },
            valueRange = 0f..max(1, now.dur).toFloat(), enabled = !now.ad && now.dur > 0,
            thumb = { Box(Modifier.width(4.dp).height(34.dp).clip(CircleShape).background(Color.White)) },
            track = { state ->
                val done = state.value / state.valueRange.endInclusive
                Canvas(Modifier.fillMaxWidth().height(29.dp).graphicsLayer()) {
                    // A decorative scale, never a recording or analysis of the user's audio.
                    val steps = (size.width / 5.dp.toPx()).toInt().coerceAtLeast(1)
                    for (i in 0 until steps) {
                        val f = (i + .5f) / steps
                        val shimmer = if (now.playing && f < done && motion && drag == null)
                            .055f * kotlin.math.sin(i * .68f - beat * 12.56637f) else 0f
                        val half = size.height * (.13f + shimmer + .27f * abs(kotlin.math.sin(i * .7f) * kotlin.math.cos(i * .147f)))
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
            .pressable { PlayerEngine.toggle() }
            .semantics { contentDescription = if (now.playing) "Pause" else "Play" },
            contentAlignment = Alignment.Center) {
            AnimatedContent(now.playing, transitionSpec = {
                if (motion) (scaleIn(tween(190), .6f) + fadeIn(tween(145))) togetherWith
                    (scaleOut(tween(130), .7f) + fadeOut(tween(100)))
                else fadeIn(tween(90)) togetherWith fadeOut(tween(80))
            }, label = "transport") { playing ->
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    null, Modifier.fillMaxSize(.54f), tint = OnAccent)
            }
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
    Row(modifier.height(50.dp).panel(RoundedCornerShape(16.dp), high = true).pressable(onClick = onClick)
        .padding(horizontal = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (cast) Icons.Rounded.Cast else Icons.Rounded.Forum, null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 14.sp, color = tint, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

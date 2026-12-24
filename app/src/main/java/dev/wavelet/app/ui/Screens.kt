package dev.wavelet.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MotionPhotosOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.BuildConfig
import dev.wavelet.app.HistoryEntry
import dev.wavelet.app.Prefs
import dev.wavelet.app.api.Item
import dev.wavelet.app.api.Kind
import dev.wavelet.app.api.Shelf
import dev.wavelet.app.ui.MainViewModel.Tab
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.Phase
import dev.wavelet.app.web.PlayerEngine

// ---------------- Home ----------------

@Composable
fun HomeScreen(vm: MainViewModel, pad: PaddingValues) {
    val s by vm.home.collectAsState()
    val lib by vm.library.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val d = LocalDims.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = d.pad, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Wordmark()
                Spacer(Modifier.weight(1f))
                if (!d.tv) RoundButton(Icons.Rounded.Settings, "Settings") { vm.showSettings = true }
            }
        }
        if (d.tv) item { TvHero(vm, now) }
        sectionState(s, { vm.loadHome() }) { data ->
            val quick = data.quick.ifEmpty { lib.data?.playlists.orEmpty() }
            val featured = if (d.tv) emptyList() else quick.ifEmpty { data.shelves.firstOrNull()?.items.orEmpty() }
                .distinctBy { it.uri }.take(5)
            if (featured.isNotEmpty()) item {
                Spotlight(featured, data.greeting?.takeIf { !s.loading && it.isNotBlank() } ?: greeting(null), vm::open)
            }
            val tiles = (listOf(MainViewModel.LIKED) + quick).distinctBy { it.uri }.filterNot { it.uri == featured.firstOrNull()?.uri }
            item { SectionTitle("Quick picks", if (d.tv) null else "Library") { vm.selectTab(Tab.LIBRARY) } }
            item { QuickGrid(tiles.take(if (d.tv) 8 else 4), if (d.tv) 4 else 2) { vm.open(it) } }
            shelves(vm, data.shelves)
        }
    }
}

/** Spotify-style shelves: a title and a row of cards. Songs play in the order of the row. */
fun androidx.compose.foundation.lazy.LazyListScope.shelves(vm: MainViewModel, list: List<Shelf>) {
    list.forEach { shelf ->
        item { SectionTitle(shelf.title) }
        item {
            CardRow(shelf.items) { picked ->
                if (picked.kind == Kind.TRACK) vm.playList(shelf.items, picked) else vm.open(picked)
            }
        }
    }
}

/** TV home: big now-playing panel at the top. */
@Composable
fun TvHero(vm: MainViewModel, now: NowPlaying) {
    val d = LocalDims.current
    val c = LocalColors.current
    val focus = rememberInitialFocus(vm.detail == null)
    val scale by animateFloatAsState(if (now.playing) 1f else 0.92f, label = "heroArt")
    Row(Modifier.padding(horizontal = d.pad, vertical = 12.dp).fillMaxWidth().panel(RoundedCornerShape(26.dp)).waves(c.accent, .10f).padding(24.dp).height(216.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(
            now.art,
            Modifier.size(210.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
            RoundedCornerShape(18.dp), now.title,
        )
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f)) {
            val label = when {
                now.ad -> "ADVERTISEMENT"
                now.playing -> "NOW PLAYING"
                now.hasTrack -> "PAUSED"
                else -> "READY WHEN YOU ARE"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (now.playing) {
                    Meter(Modifier.size(20.dp), c.accent)
                    Spacer(Modifier.width(8.dp))
                }
                Text(label, color = if (now.ad) Amber else c.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
            Text(
                if (now.hasTrack) (if (now.ad) "Advertisement" else now.title) else "Pick something to play",
                fontSize = 40.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 44.sp,
            )
            if (now.hasTrack) Text(now.artist, fontSize = 18.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(
                    if (now.playing) "Pause" else "Play",
                    if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    Modifier.initialFocus(focus),
                    primary = true,
                ) { PlayerEngine.toggle() }
                Pill("Next", Icons.Rounded.SkipNext) { PlayerEngine.next() }
                Pill(
                    if (vm.liked) "Liked" else "Like",
                    if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    tint = if (vm.liked) c.accent else Color.White,
                ) { vm.toggleLike() }
            }
        }
    }
}

// ---------------- Discover ----------------

@Composable
fun DiscoverScreen(vm: MainViewModel, pad: PaddingValues) {
    val s by vm.discover.collectAsState()
    val d = LocalDims.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { ScreenTitle("Discover") }
        sectionState(s, { vm.loadDiscover() }) { data ->
            val hero = data.shelves.firstOrNull()?.items?.firstOrNull { it.kind != Kind.TRACK }
            if (hero != null) item { Feature(hero, data.shelves.first().title) { vm.open(hero) } }
            if (data.categories.isNotEmpty()) {
                item { SectionTitle("Moods and genres") }
                item { MoodGrid(data.categories.take(if (d.tv) 12 else 8), if (d.tv) 4 else 2) { vm.searchFor(it.name) } }
            }
            shelves(vm, data.shelves)
        }
    }
}

// ---------------- Library ----------------

@Composable
fun LibraryScreen(vm: MainViewModel, pad: PaddingValues) {
    var grid by rememberSaveable { mutableStateOf(false) }
    val s by vm.library.collectAsState()
    val d = LocalDims.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { ScreenTitle("Library") {
            RoundButton(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                if (grid) "List view" else "Grid view") { grid = !grid }
        } }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = d.pad, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(LibFilter.entries) { f -> Chip(f.label, vm.libFilter == f) { vm.libFilter = f } }
            }
        }
        sectionState(s, { vm.loadLibrary() }) { data ->
            val list = when (vm.libFilter) {
                LibFilter.PLAYLISTS -> listOf(MainViewModel.LIKED) + data.playlists
                LibFilter.ALBUMS -> data.albums
                LibFilter.ARTISTS -> data.artists
            }
            if (list.isEmpty()) {
                item { MessageBox("No saved ${vm.libFilter.label.lowercase()}", "Save some on Spotify and they'll show up here.") }
            }
            if (grid) {
                val cols = if (d.tv) 4 else 2
                items(list.chunked(cols)) { row ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = d.pad - 4.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { entry ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                CoverCard(entry, onClick = { vm.open(entry) }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else items(list) { ItemRow(it, onClick = { vm.open(it) }) }
        }
    }
}

// ---------------- Search ----------------

@Composable
fun SearchScreen(vm: MainViewModel, pad: PaddingValues) {
    val q by vm.query.collectAsState()
    val r by vm.results.collectAsState()
    val history by Prefs.history.collectAsState()
    val discover by vm.discover.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val d = LocalDims.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { ScreenTitle("Search") }
        item { SearchField(q, vm::setQuery, vm::submitSearch) }
        if (q.isBlank()) {
            if (history.isEmpty() && discover.data?.categories.isNullOrEmpty()) {
                item { MessageBox("Find a favorite", "Search for a song, artist, album or playlist.") }
            } else if (history.isNotEmpty()) {
                item { SectionTitle("Recent searches", "Clear") { vm.clearHistory() } }
                itemsIndexed(history) { i, e -> HistoryRow(e, onClick = { vm.openHistory(e) }, onRemove = { Prefs.removeHistory(i) }) }
            }
            val cats = discover.data?.categories.orEmpty()
            if (cats.isNotEmpty()) {
                item { SectionTitle("Browse all") }
                item { MoodGrid(cats, if (d.tv) 4 else 2) { vm.searchFor(it.name) } }
            }
        } else {
            val data = r.data
            val error = r.error
            when {
                data == null && r.loading -> item { LoadingBox() }
                data == null && error != null -> item { MessageBox("Search didn't work", error, "Try again") { vm.retrySearch() } }
                data == null -> Unit
                data.isEmpty -> item { MessageBox("No results for “$q”", "Check the spelling or try another word.") }
                else -> {
                    if (data.tracks.isNotEmpty()) {
                        item { SectionTitle("Songs") }
                        items(data.tracks) { t -> ItemRow(t, active = t.id == now.trackId, onClick = { vm.openFromSearch(t) }) }
                    }
                    if (data.artists.isNotEmpty()) {
                        item { SectionTitle("Artists") }
                        item { CardRow(data.artists) { vm.openFromSearch(it) } }
                    }
                    if (data.albums.isNotEmpty()) {
                        item { SectionTitle("Albums") }
                        item { CardRow(data.albums) { vm.openFromSearch(it) } }
                    }
                    if (data.playlists.isNotEmpty()) {
                        item { SectionTitle("Playlists") }
                        item { CardRow(data.playlists) { vm.openFromSearch(it) } }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, onSubmit: () -> Unit) {
    val d = LocalDims.current
    val c = LocalColors.current
    val shape = RoundedCornerShape(17.dp)
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val stroke by animateColorAsState(if (focused) c.accent else Color.Transparent, label = "search")
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontFamily = BodyFace, fontSize = 16.sp),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSubmit()
            keyboard?.hide()
        }),
        modifier = Modifier.padding(horizontal = d.pad, vertical = 8.dp).fillMaxWidth().onFocusChanged { focused = it.isFocused }.border(1.5.dp, stroke, shape).panel(shape, high = true),
        decorationBox = { inner ->
            Row(Modifier.height(54.dp).padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = c.accent)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text("Songs, artists, albums", color = Faint, fontSize = 16.sp)
                    inner()
                }
                if (value.isNotEmpty()) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).clickable { onChange("") },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "Clear search", tint = Dim, modifier = Modifier.size(18.dp)) }
                }
            }
        },
    )
}

@Composable
fun HistoryRow(e: HistoryEntry, onClick: () -> Unit, onRemove: () -> Unit) {
    val d = LocalDims.current
    val item = e.item ?: Item("q", "q:${e.query}", Kind.TRACK, e.query.orEmpty(), "Search", null)
    ItemRow(
        item,
        onClick = onClick,
        leading = if (e.item == null) {
            {
                Box(Modifier.size(d.row).panel(CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.History, null, tint = Dim)
                }
            }
        } else null,
        trailing = {
            Box(
                Modifier.size(40.dp).focusRing(CircleShape).clip(CircleShape).clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, "Remove from history", tint = Faint, modifier = Modifier.size(18.dp)) }
        },
    )
}

// ---------------- Playlist / album / artist ----------------

@Composable
fun DetailScreen(vm: MainViewModel, item: Item, pad: PaddingValues) {
    val s by vm.detailState.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val d = LocalDims.current
    val focus = rememberInitialFocus(d.tv)
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val motion = LocalMotion.current
    Box(Modifier.fillMaxSize()) {
        AppBackground()
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = pad) {
            item {
                Row(Modifier.padding(horizontal = d.pad, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { vm.closeDetail() }
                    Text(if (item.kind == Kind.COLLECTION) "PLAYLIST" else item.kind.name,
                        Modifier.padding(start = 16.dp), color = Dim, fontSize = 12.sp,
                        letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = d.pad, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val artShape = if (item.round) CircleShape else RoundedCornerShape(18.dp)
                    Box(Modifier.fillMaxWidth().waves(LocalColors.current.accent, .18f).graphicsLayer {
                        if (motion && !d.tv) {
                            val shift = if (list.firstVisibleItemIndex > 0) 1f else
                                (list.firstVisibleItemScrollOffset / 72.dp.toPx()).coerceIn(0f,1f)
                            scaleX = 1 - shift * .11f
                            scaleY = scaleX
                            translationY = shift * 12.dp.toPx()
                        }
                    }, contentAlignment = Alignment.Center) {
                        Art(item.image, Modifier.size(if (d.tv) 190.dp else 212.dp).shadow(20.dp, artShape), artShape, item.title)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        item.title, fontFamily = DisplayFace, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, lineHeight = 30.sp,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(item.subtitle, fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(18.dp))
                    Pill(s.data?.takeIf { it.isNotEmpty() }?.let { if (it.size == 1) "Play 1 song" else "Play ${it.size} songs" } ?: "Play", Icons.Rounded.PlayArrow, Modifier.initialFocus(focus), primary = true) {
                        vm.playContext(item, s.data.orEmpty(), null)
                    }
                }
            }
            sectionState(s, { vm.reloadDetail() }) { tracks ->
                if (tracks.isEmpty()) item { MessageBox("Nothing to play here", "This one has no songs Wavelet can show.") }
                itemsIndexed(tracks) { i, t ->
                    ItemRow(
                        t,
                        active = t.id == now.trackId,
                        onClick = { vm.playContext(item, tracks, t) },
                        leading = if (item.kind == Kind.ALBUM) {
                            { Text("${i + 1}", Modifier.width(d.row), color = Dim, textAlign = TextAlign.Center) }
                        } else null,
                    )
                }
            }
        }
    }
}

// ---------------- Settings ----------------

@Composable
fun SettingsScreen(vm: MainViewModel, pad: PaddingValues, onClose: (() -> Unit)?) {
    val adblock by Prefs.adblock.collectAsState()
    val dynamic by Prefs.dynamicColor.collectAsState()
    val reduce by Prefs.reduceMotion.collectAsState()
    val blocked by Prefs.blocked.collectAsState()
    val history by Prefs.history.collectAsState()
    val c = LocalColors.current
    val d = LocalDims.current
    val ctx = LocalContext.current
    val status by PlayerEngine.status.collectAsState()
    val clipboard = LocalClipboardManager.current
    val quality = vm.quality
    // Ask Spotify's page what quality choices this account has, once the player runs.
    LaunchedEffect(status.phase) { if (status.phase == Phase.READY && !vm.quality.asked) vm.loadQuality() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item {
            ScreenTitle("Settings") {
                if (onClose != null) RoundButton(Icons.Rounded.Close, "Close", onClick = onClose)
            }
        }
        if (!d.tv) item { DiscordSettings(vm) }
        item {
            Group("Appearance") {
                SettingRow(
                    Color(0xFFFF7AB6), Icons.Rounded.Palette, "Dynamic color",
                    if (dynamic) "Buttons and glow follow the album art" else "Off · always lime",
                    onClick = { vm.setDynamicColor(!dynamic) },
                ) { Toggle(dynamic) }
                SettingRow(
                    Color(0xFFC1A6FF), Icons.Rounded.MotionPhotosOff, "Reduce motion",
                    "Pause scenery and simplify transitions",
                    onClick = { Prefs.setReduceMotion(!reduce) },
                ) { Toggle(reduce) }
            }
        }
        item {
            Group("Playback") {
                SettingRow(
                    Green, if (adblock) Icons.Rounded.Shield else Icons.Rounded.RemoveModerator, "Ad blocker",
                    if (adblock) "$blocked audio ads skipped so far" else "Off · audio and banner ads will play",
                    onClick = { vm.setAdblock(!adblock) },
                ) { Toggle(adblock) }
                SettingRow(
                    Color(0xFF6BD6E8), Icons.Rounded.HighQuality, "Audio quality",
                    when {
                        quality.loading -> "Asking Spotify…"
                        !quality.asked -> "Available once Spotify's player is running"
                        quality.options.isEmpty() -> "Spotify offers no choice on this account. Free accounts play at one quality."
                        else -> quality.label.ifBlank { quality.current } + " · tap to change"
                    },
                    onClick = { if (quality.options.isEmpty()) vm.loadQuality() else vm.qualityOpen = !vm.qualityOpen },
                )
                if (vm.qualityOpen) {
                    quality.options.forEach { o ->
                        val on = o.value == quality.current
                        SettingRow(
                            if (on) c.accent else Color.White, Icons.Rounded.GraphicEq, o.label, null,
                            onClick = { vm.pickQuality(o) },
                        ) { if (on) Icon(Icons.Rounded.Check, "Selected", tint = c.accent) }
                    }
                }
            }
        }
        item {
            // What the hidden Spotify web player is doing: the place to look when nothing plays.
            Group("Player") {
                SettingRow(
                    if (status.phase == Phase.FAILED) Color(0xFFFF7B7B) else Color(0xFF6BA8FF),
                    Icons.Rounded.GraphicEq,
                    when (status.phase) {
                        Phase.READY -> "Spotify's player is running"
                        Phase.FAILED -> "Spotify's player isn't working"
                        else -> "Spotify's player is starting… ${status.progress}%"
                    },
                    vm.playerCheck ?: status.error ?: "Tap to test if this device can play",
                    onClick = { vm.checkPlayer() },
                )
                SettingRow(
                    Color(0xFFB4B4BE), Icons.Rounded.Refresh, "Restart the player",
                    "Android System WebView ${PlayerEngine.webViewVersion.ifEmpty { "?" }}" +
                        when {
                            !PlayerEngine.webViewTooOld -> ""
                            PlayerEngine.webViewCanUpdate -> " · old, update it in the Play Store"
                            else -> " · older than Spotify supports, and the newest this Android can get"
                        },
                    onClick = { vm.retryPlayer() },
                )
                SettingRow(
                    Color(0xFFB4B4BE), Icons.Rounded.ContentCopy, "Copy details",
                    "Copy a diagnostic report without login data.",
                    onClick = {
                        clipboard.setText(AnnotatedString(PlayerEngine.report()))
                        vm.showToast("Details copied")
                    },
                )
            }
        }
        item {
            Group("Search") {
                SettingRow(
                    Color(0xFFFFB86B), Icons.Rounded.History, "Search history",
                    "${history.size} saved · keeps the last 20",
                    onClick = { vm.clearHistory() },
                ) { Text("Clear", color = c.accent, fontWeight = FontWeight.Medium) }
            }
        }
        if (!d.tv) {
            item {
                Group("Devices") {
                    SettingRow(
                        Color(0xFF7FD6FF), Icons.Rounded.Cast, "Play on TV",
                        "Send this phone's sound to a TV with Wavelet open. The TV needs no login",
                        onClick = { vm.showShare = true },
                    ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Faint) }
                    SettingRow(
                        Color(0xFFC79BFF), Icons.Rounded.QrCodeScanner, "Log in a TV",
                        "Scan the code on your TV's login screen",
                        onClick = { vm.scanTv(ctx) },
                    ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Faint) }
                }
            }
        }
        item {
            Group("Account") {
                SettingRow(
                    Color(0xFFB4B4BE), Icons.Rounded.Link, "Spotify",
                    "Signed in on this device", onClick = null,
                )
                SettingRow(Color(0xFFFF7B7B), Icons.AutoMirrored.Rounded.Logout, "Log out", null, onClick = { vm.logout() }, danger = true)
            }
        }
        item {
            Text(
                "Wavelet ${BuildConfig.VERSION_NAME} · not affiliated with Spotify",
                Modifier.fillMaxWidth().padding(16.dp), color = Faint, fontSize = 12.sp, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Group(label: String, content: @Composable ColumnScope.() -> Unit) {
    val d = LocalDims.current
    Column(Modifier.padding(bottom = 18.dp)) {
        Text(
            label, Modifier.padding(start = d.pad + 2.dp, bottom = 9.dp, top = 4.dp),
            color = Color.White, fontFamily = DisplayFace, fontSize = 19.sp, letterSpacing = (-.4).sp, fontWeight = FontWeight.Bold,
        )
        Column(Modifier.padding(horizontal = d.pad).fillMaxWidth().panel(RoundedCornerShape(21.dp)).animateContentSize().padding(vertical = 4.dp), content = content)
    }
}

@Composable
private fun SettingRow(
    color: Color,
    icon: ImageVector,
    title: String,
    sub: String?,
    onClick: (() -> Unit)?,
    danger: Boolean = false,
    trailing: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.focusRing(shape, 1.01f).clip(shape).pressable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A tinted round badge: the row's color at low strength behind an icon in that color.
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (danger) Color(0xFFFF7B7B) else Color.White)
            if (sub != null) Text(sub, fontSize = 13.sp, lineHeight = 17.sp, color = Dim)
        }
        trailing()
    }
}

package dev.wavelet.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.ui.MainViewModel.Tab
import dev.wavelet.app.web.NowPlaying
import dev.wavelet.app.web.PlayerEngine

private val tvTabs = listOf(
    Tab.HOME to Icons.Rounded.Home,
    Tab.DISCOVER to Icons.Rounded.Explore,
    Tab.SEARCH to Icons.Rounded.Search,
    Tab.LIBRARY to Icons.Rounded.LibraryMusic,
    Tab.SETTINGS to Icons.Rounded.Settings,
)

/** Android TV layout: side rail, shared content screens, now-playing bar at the bottom. D-pad driven. */
@Composable
fun TvShell(vm: MainViewModel) {
    val now by PlayerEngine.state.collectAsState()
    val pad = PaddingValues(top = 32.dp, bottom = 120.dp)

    BackHandler(enabled = vm.detail != null || vm.tab != Tab.HOME) {
        if (vm.detail != null) vm.closeDetail() else vm.selectTab(Tab.HOME)
    }

    Box(Modifier.fillMaxSize()) {
        AppBackground()
        Row(Modifier.fillMaxSize()) {
            Rail(vm)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Crossfade(vm.tab, label = "tvTab") { t ->
                    when (t) {
                        Tab.HOME -> HomeScreen(vm, pad)
                        Tab.DISCOVER -> DiscoverScreen(vm, pad)
                        Tab.SEARCH -> SearchScreen(vm, pad)
                        Tab.LIBRARY -> LibraryScreen(vm, pad)
                        Tab.SETTINGS -> SettingsScreen(vm, pad, null)
                    }
                }
                vm.detail?.let { DetailScreen(vm, it, pad) }
            }
        }
        if (now.hasTrack) {
            TvPlayerBar(vm, now, Modifier.align(Alignment.BottomCenter).padding(start = 124.dp, end = 36.dp, bottom = 22.dp))
        }
    }
}

@Composable
private fun Rail(vm: MainViewModel) {
    val c = LocalColors.current
    Column(Modifier.padding(start = 24.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
        Column(
            Modifier.width(76.dp).panel(RoundedCornerShape(24.dp), high = true).padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            tvTabs.forEach { (t, icon) ->
                val current = vm.tab == t
                var focused by remember { mutableStateOf(false) }
                Box(
                    Modifier
                        .size(54.dp)
                        .onFocusChanged { focused = it.isFocused }
                        .clip(CircleShape)
                        .background(
                            when {
                                focused -> Color.White
                                current -> c.accent
                                else -> Color.White.copy(alpha = 0.06f)
                            },
                        )
                        .clickable { vm.selectTab(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon, t.name.lowercase(),
                        tint = when {
                            focused || current -> OnAccent
                            else -> Color.White.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TvPlayerBar(vm: MainViewModel, now: NowPlaying, modifier: Modifier) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.fillMaxWidth().height(80.dp).clip(shape).background(tintedSurface()).border(1.dp, Hairline, shape).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Art(now.art, Modifier.size(56.dp), RoundedCornerShape(13.dp), now.title)
        Column(Modifier.weight(1.3f)) {
            Text(if (now.ad) "Advertisement" else now.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.artist, fontSize = 14.sp, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ProgressLine(if (now.dur > 0) now.pos / now.dur.toFloat() else 0f, if (now.ad) Amber else c.accent, Modifier.weight(1f))
        Text("${fmt(now.pos)} / ${fmt(now.dur)}", fontSize = 14.sp, color = Dim)
        RoundButton(Icons.Rounded.SkipPrevious, "Previous", size = 52.dp) { PlayerEngine.prev() }
        RoundButton(
            if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            if (now.playing) "Pause" else "Play", size = 56.dp, strong = true,
        ) { PlayerEngine.toggle() }
        RoundButton(Icons.Rounded.SkipNext, "Next", size = 52.dp) { PlayerEngine.next() }
        RoundButton(
            if (vm.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Like", size = 52.dp,
            tint = if (vm.liked) c.accent else Color.White,
        ) { vm.toggleLike() }
    }
}

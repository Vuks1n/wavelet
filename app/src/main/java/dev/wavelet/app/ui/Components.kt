package dev.wavelet.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.wavelet.app.api.Category
import dev.wavelet.app.api.Item
import java.util.Calendar

fun fmt(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

fun greeting(name: String?): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val g = when {
        h < 5 -> "Good night"
        h < 12 -> "Good morning"
        h < 18 -> "Good afternoon"
        else -> "Good evening"
    }
    val first = name?.trim()?.split(" ")?.firstOrNull().orEmpty()
    return if (first.isEmpty()) g else "$g, $first"
}

@Composable
fun Art(url: String?, modifier: Modifier, shape: Shape = RoundedCornerShape(12.dp)) {
    val c = LocalColors.current
    Box(
        modifier.clip(shape).background(Brush.linearGradient(listOf(c.b1.copy(alpha = 0.9f), c.b2.copy(alpha = 0.9f)))),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrEmpty()) {
            Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.fillMaxSize(0.35f))
        } else {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun ScreenTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    val d = LocalDims.current
    Row(Modifier.fillMaxWidth().padding(horizontal = d.pad, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, Modifier.weight(1f), fontSize = d.big, fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.6).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        trailing?.invoke()
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    val d = LocalDims.current
    val c = LocalColors.current
    Row(Modifier.fillMaxWidth().padding(start = d.pad, end = d.pad - 8.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = d.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null) {
            val shape = RoundedCornerShape(50)
            Text(
                action,
                Modifier.focusRing(shape).clip(shape).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 4.dp),
                color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** A round icon button. [strong]: the one main action of its place, filled with the accent, dark icon. */
@Composable
fun RoundButton(
    icon: ImageVector,
    desc: String,
    size: Dp = 44.dp,
    tint: Color = Color.White,
    strong: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(size).focusRing(CircleShape, 1.12f)
            .then(if (strong) Modifier.clip(CircleShape).background(LocalColors.current.accent) else Modifier.panel(CircleShape, high = true))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = if (strong) OnAccent else tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** A pill button. [primary]: filled with the accent; otherwise a quiet surface. */
@Composable
fun Pill(text: String, icon: ImageVector?, modifier: Modifier = Modifier, primary: Boolean = false, tint: Color = Color.White, onClick: () -> Unit) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    val d = LocalDims.current
    Row(
        modifier
            .focusRing(shape)
            .then(if (primary) Modifier.clip(shape).background(c.accent) else Modifier.panel(shape, high = true))
            .clickable(onClick = onClick)
            .padding(horizontal = if (d.tv) 26.dp else if (primary) 22.dp else 16.dp, vertical = if (d.tv) 14.dp else if (primary) 12.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (primary) OnAccent else tint
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(if (d.tv) 22.dp else 18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = color, fontSize = if (d.tv) 17.sp else 14.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalColors.current
    val shape = RoundedCornerShape(50)
    Text(
        text,
        Modifier
            .focusRing(shape)
            .then(if (selected) Modifier.clip(shape).background(c.accent) else Modifier.panel(shape, high = true))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        color = if (selected) OnAccent else Color.White,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
    )
}

@Composable
fun CoverCard(item: Item, onClick: () -> Unit) {
    val d = LocalDims.current
    val shape = RoundedCornerShape(d.radius)
    Column(Modifier.width(d.card).focusRing(shape).clip(shape).clickable(onClick = onClick).padding(4.dp)) {
        Art(item.image, Modifier.fillMaxWidth().aspectRatio(1f), if (item.round) CircleShape else RoundedCornerShape(d.radius - 2.dp))
        Spacer(Modifier.height(9.dp))
        Text(item.title, fontSize = d.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(item.subtitle, fontSize = d.small, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun CardRow(list: List<Item>, onClick: (Item) -> Unit) {
    val d = LocalDims.current
    LazyRow(contentPadding = PaddingValues(horizontal = d.pad - 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(list) { item -> CoverCard(item) { onClick(item) } }
    }
}

@Composable
fun ItemRow(
    item: Item,
    active: Boolean = false,
    onClick: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val d = LocalDims.current
    val c = LocalColors.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = d.pad - 8.dp)
            .focusRing(shape, 1.02f)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) leading() else Art(item.image, Modifier.size(d.row), if (item.round) CircleShape else RoundedCornerShape(14.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title, color = if (active) c.accent else Color.White, fontSize = d.body * 1.07f,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(item.subtitle, color = Dim, fontSize = d.small * 1.04f, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
fun QuickGrid(list: List<Item>, columns: Int, onClick: (Item) -> Unit) {
    val d = LocalDims.current
    Column(Modifier.padding(horizontal = d.pad, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item -> QuickTile(item, Modifier.weight(1f)) { onClick(item) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun QuickTile(item: Item, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.height(60.dp).focusRing(shape, 1.04f).panel(shape).clickable(onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Art(item.image, Modifier.size(48.dp), RoundedCornerShape(14.dp))
        Text(
            item.title, Modifier.padding(horizontal = 10.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MoodGrid(list: List<Category>, columns: Int, onClick: (Category) -> Unit) {
    val d = LocalDims.current
    Column(Modifier.padding(horizontal = d.pad), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        list.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { cat -> MoodTile(cat, Modifier.weight(1f)) { onClick(cat) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun MoodTile(cat: Category, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val hue = cat.name.hashCode().mod(360).toFloat()
    val fill = Brush.linearGradient(listOf(Color.hsl(hue, 0.55f, 0.42f), Color.hsl((hue + 40f) % 360f, 0.6f, 0.26f)))
    Box(modifier.height(88.dp).focusRing(shape, 1.04f).clip(shape).background(fill).clickable(onClick = onClick)) {
        Text(cat.name, Modifier.padding(14.dp).fillMaxWidth(0.7f), fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Art(
            cat.image,
            Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 14.dp).size(62.dp).graphicsLayer { rotationZ = 24f },
            RoundedCornerShape(12.dp),
        )
    }
}

@Composable
fun Hero(item: Item, label: String, onClick: () -> Unit) {
    val d = LocalDims.current
    val shape = RoundedCornerShape(32.dp)
    Box(
        Modifier
            .padding(horizontal = d.pad, vertical = 8.dp)
            .fillMaxWidth()
            .height(if (d.tv) 260.dp else 230.dp)
            .focusRing(shape, 1.02f)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Art(item.image, Modifier.fillMaxSize(), RectangleShape)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
        Text(
            label,
            Modifier.align(Alignment.TopStart).padding(16.dp).clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 6.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        )
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp).fillMaxWidth(0.75f)) {
            Text(item.title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 30.sp)
            Text(item.subtitle, fontSize = 13.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).size(58.dp).clip(CircleShape).background(LocalColors.current.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, "Play", tint = OnAccent, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
fun Toggle(on: Boolean) {
    // Display only: the whole settings row is the click target (one focus stop on TV).
    Switch(
        checked = on,
        onCheckedChange = null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = OnAccent,
            checkedTrackColor = LocalColors.current.accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color.White.copy(alpha = 0.18f),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
fun LoadingBox() {
    val c = LocalColors.current
    Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = c.accent, strokeWidth = 3.dp, modifier = Modifier.size(32.dp))
    }
}

@Composable
fun MessageBox(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    val d = LocalDims.current
    Column(
        Modifier.padding(horizontal = d.pad, vertical = 24.dp).fillMaxWidth().panel(RoundedCornerShape(28.dp)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, fontSize = 14.sp, color = Dim, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            Pill(action, null, primary = true, onClick = onAction)
        }
    }
}

/** Shows a loading spinner or error for a [Section], and the content once data is there. */
fun <T> LazyListScope.sectionState(s: Section<T>, retry: () -> Unit, content: LazyListScope.(T) -> Unit) {
    val data = s.data
    when {
        data != null -> content(data)
        s.loading -> item { LoadingBox() }
        else -> item { MessageBox("Couldn't load this", s.error ?: "Something went wrong.", "Try again", retry) }
    }
    if (data != null && s.error != null) {
        item { MessageBox("Couldn't refresh", s.error, "Try again", retry) }
    }
}

@Composable
fun BoxScope.ToastHost(msg: ToastMsg?) {
    val c = LocalColors.current
    var last by remember { mutableStateOf(msg) }
    if (msg != null) last = msg
    AnimatedVisibility(
        visible = msg != null,
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 10.dp, start = 16.dp, end = 16.dp),
        enter = slideInVertically { -it * 2 } + fadeIn(),
        exit = slideOutVertically { -it * 2 } + fadeOut(),
    ) {
        val m = last ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(50)
        Row(
            Modifier.panel(shape, high = true).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(m.icon ?: Icons.Rounded.Info, null, tint = c.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(m.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, color: Color, modifier: Modifier) {
    Box(modifier.height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.15f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(color))
    }
}

/** Ask for focus once on TV so the remote works right away. */
@Composable
fun rememberInitialFocus(enabled: Boolean): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(enabled) {
        if (enabled) {
            kotlinx.coroutines.delay(200)
            runCatching { fr.requestFocus() }
        }
    }
    return fr
}

fun Modifier.initialFocus(fr: FocusRequester?): Modifier = if (fr == null) this else this.focusRequester(fr)

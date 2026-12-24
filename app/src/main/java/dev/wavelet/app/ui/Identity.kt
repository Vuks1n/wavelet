package dev.wavelet.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.wavelet.app.LarpLink
import dev.wavelet.app.Prefs
import dev.wavelet.app.R
import dev.wavelet.app.api.Item
import dev.wavelet.app.api.Kind
import dev.wavelet.app.web.PlayerEngine

val DisplayFace = FontFamily(Font(R.font.space_grotesk_700, FontWeight.Bold))
val BodyFace = FontFamily(
    Font(R.font.dm_sans_400), Font(R.font.dm_sans_500, FontWeight.Medium),
    Font(R.font.dm_sans_600, FontWeight.SemiBold), Font(R.font.dm_sans_700, FontWeight.Bold),
    Font(R.font.dm_sans_800, FontWeight.ExtraBold),
)

@Composable
fun Logo(size: Dp) {
    Image(painterResource(R.drawable.wave_mark), null, Modifier.size(size))
}

@Composable
fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Logo(37.dp)
        Spacer(Modifier.width(6.dp))
        Text("Wavelet", fontFamily = DisplayFace, fontWeight = FontWeight.Bold,
            fontSize = 26.sp, letterSpacing = (-1.35).sp, maxLines = 1)
    }
}

/** Two interleaved sweeps of the brand colors. Drawing is cached for each card size. */
fun Modifier.waves(color: Color, strength: Float = 0.4f): Modifier = drawWithCache {
    val w = size.width
    val h = size.height
    val ink = Brush.horizontalGradient(listOf(color, Color(0xff7bffb5), Color(0xff60efef)))
    val lines = List(30) {
        val n = it / 29f
        Path().apply {
            moveTo(-w * .25f, h * (.52f + .56f * n))
            cubicTo(w * .3f, h * (-.68f + n), .42f * w, h * (1.62f - n), w * .77f, (.7f - n * .47f) * h)
            cubicTo(.91f * w, (.34f - n * .42f) * h, 1.16f * w, (.14f + n * .22f) * h, w * 1.3f, h * .26f)
        }
    }
    val stroke = Stroke(width = .8.dp.toPx())
    onDrawBehind { lines.forEach { drawPath(it, ink, alpha = strength, style = stroke) } }
}

@Composable
fun Record(modifier: Modifier) {
    val c = LocalColors.current
    Canvas(modifier) {
        val r = size.minDimension / 2
        val ink = Color(0xFF080B0E)
        val sheen = Color(0xFF394148)
        drawCircle(Brush.sweepGradient(listOf(ink, sheen, ink, ink, sheen, ink, ink)), r)
        for (i in 0..16) drawCircle(Color.White.copy(alpha = .085f), r * (.41f + i * .036f), style = Stroke(.65.dp.toPx()))
        drawCircle(Brush.linearGradient(listOf(c.accent, c.b2)), r * .364f)
        drawCircle(ink.copy(alpha = .4f), r * .293f, style = Stroke(1.dp.toPx()))
        drawCircle(ink, r * .065f)
    }
}

@Composable
fun Feature(item: Item, eyebrow: String, onOpen: () -> Unit) {
    val c = LocalColors.current
    val d = LocalDims.current
    val shape = RoundedCornerShape(24.dp)
    val spin by phase(13f)
    BoxWithConstraints(
        Modifier.padding(horizontal = d.pad, vertical = 6.dp).fillMaxWidth()
            .focusRing(shape, 1.015f).clip(shape).background(Brush.linearGradient(
                listOf(lerp(Surface, c.b1, .30f), lerp(Surface, c.b3, .15f)),
            )).waves(c.accent, .11f).pressable(onClick = onOpen),
    ) {
        val cover = (maxWidth * .355f).coerceIn(90.dp, if (d.tv) 192.dp else 156.dp)
        Record(Modifier.align(Alignment.CenterEnd).offset(x = cover * .23f).size(cover).graphicsLayer { rotationZ = 360f * spin })
        Art(item.image, Modifier.align(Alignment.CenterEnd).padding(end = cover * .24f)
            .size(cover).graphicsLayer { rotationZ = 7f }, if (item.round) CircleShape else RoundedCornerShape(14.dp), item.title)
        Column(Modifier.align(Alignment.CenterStart).padding(start = 18.dp, end = cover * 1.25f + 12.dp)
            .heightIn(min = cover + 40.dp).padding(vertical = 18.dp), verticalArrangement = Arrangement.Center) {
            Text(eyebrow.uppercase(), fontSize = 10.sp, letterSpacing = 1.4.sp, color = c.accent,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(item.title, fontFamily = DisplayFace, fontWeight = FontWeight.Bold,
                fontSize = if (d.tv) 34.sp else 23.sp, letterSpacing = (-.8).sp,
                lineHeight = if (d.tv) 37.sp else 25.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.subtitle.isNotBlank()) Text(item.subtitle, color = Dim, fontSize = d.small,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.clip(CircleShape).background(c.accent).padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val track = item.kind == Kind.TRACK
                Icon(if (track) Icons.Rounded.PlayArrow else Icons.Rounded.ArrowOutward, null, Modifier.size(17.dp), tint = OnAccent)
                Spacer(Modifier.width(4.dp))
                Text(if (track) "Play" else "Open", color = OnAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun DiscordSettings(vm: MainViewModel) {
    val context = LocalContext.current
    val enabled by Prefs.larp.collectAsState()
    val now by PlayerEngine.state.collectAsState()
    val c = LocalColors.current
    val shape = RoundedCornerShape(22.dp)
    val d = LocalDims.current
    val supported = android.os.Build.VERSION.SDK_INT >= 26
    var installed by remember { mutableStateOf(LarpLink.trusted(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        installed = LarpLink.trusted(context)
        onPauseOrDispose { }
    }
    Column(Modifier.padding(horizontal = d.pad, vertical = 6.dp).fillMaxWidth()
        .clip(shape).background(Brush.linearGradient(listOf(lerp(Surface,c.b1,.24f),SurfaceHigh))).animateContentSize()) {
        Row(Modifier.fillMaxWidth().focusRing(shape,1f).clip(shape).toggleable(value = enabled, enabled = supported, role = Role.Switch, onValueChange = Prefs::setLarp)
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text("Discord via LARP RPC", fontFamily = DisplayFace, fontSize = 19.sp, letterSpacing = (-.5).sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text(if (supported) "Share the song, artist, cover art, timing and public track link with LARP RPC."
                    else "LARP RPC requires Android 8 or later.", fontSize = 13.sp, lineHeight = 17.sp, color = Dim)
            }
            if (supported) Toggle(enabled)
        }
        if (supported && enabled) {
            val note = when {
                !installed -> "Install LARP RPC 1.6 or later for cover art."
                now.ad -> "Ads stay private"
                now.playing && now.hasTrack -> listOf(now.title, now.artist).filter { it.isNotBlank() }.joinToString(" · ")
                else -> "Waiting for playback"
            }
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Bg.copy(alpha = .45f)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Meter(Modifier.size(21.dp), c.accent, installed && now.playing && !now.ad)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(note, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (installed) Text("Start or stop sharing in LARP RPC.", color = Dim, fontSize = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth().focusRing(shape,1f).clickable {
                if (!LarpLink.open(context)) vm.showToast("Open LARP RPC from your apps.")
            }.padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (installed) "Open LARP RPC" else "Get LARP RPC", Modifier.weight(1f),
                    fontWeight = FontWeight.Bold, color = c.accent, fontSize = 15.sp)
                Icon(Icons.Rounded.ArrowOutward, null, Modifier.size(20.dp), tint = c.accent)
            }
        }
    }
    Spacer(Modifier.height(10.dp))
}

/** Ink sleeves for tracks with no art. Theme and seed stay stable across list reordering. */
@Composable
fun Sleeve(label: String, liked: Boolean, modifier: Modifier) {
    val h = (label.hashCode() xor (label.hashCode() ushr 11)).mod(360).toFloat()
    val light = if (liked) Color(0xffe6ffbd) else Color.hsl(h, .82f, .72f)
    val dark = if (liked) Color(0xff157656) else Color.hsl((h + 64) % 360, .7f, .3f)
    Box(modifier.background(Brush.linearGradient(listOf(dark, light))), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension
            val offset = when (label.hashCode().mod(4)) {
                1 -> Offset(r, r * .24f)
                2 -> Offset(r * .17f, r * .7f)
                3 -> Offset(r * .4f, r * .1f)
                else -> Offset(r * .7f, r * .9f)
            }
            when (label.hashCode().mod(5)) {
                1 -> repeat(12) { i ->
                    rotate(33f, center) {
                        val x = i * .108f * r - .125f * r
                        drawLine(dark.copy(alpha = .8f), Offset(x, -r), Offset(x, r * 2f), r * .05f)
                    }
                    drawCircle(light, r * .26f, Offset(r * .53f, r * .41f))
                }
                2 -> {
                    drawCircle(light, r * .245f, Offset(r * .52f, r * .425f))
                    for (i in 0..8) {
                        val y = r * (.50f + i * .066f)
                        val arc = Path().apply {
                            moveTo(0f, y)
                            cubicTo(.46f * r, y - .18f * r, r * .45f, y + .17f * r, r, y - .085f * r)
                            lineTo(r, r)
                            lineTo(0f, r)
                            close()
                        }
                        drawPath(arc, lerp(light, dark, .24f + i * .09f))
                    }
                }
                3 -> repeat(15) { i ->
                    rotate(i * 12f, center) {
                        drawOval(Bg.copy(alpha = .5f), Offset(.32f * r, .06f * r),
                            androidx.compose.ui.geometry.Size(.36f * r, .88f * r), style = Stroke(.012f * r))
                    }
                }
                else -> repeat(17) { i ->
                    drawCircle(Bg.copy(alpha = .37f), r * (.065f + i * .048f), offset,
                        style = Stroke(width = r * (.023f + .012f * kotlin.math.cos(i * .32f))))
                }
            }
        }
        if (liked) Icon(Icons.Rounded.Favorite, null, Modifier.fillMaxSize(.54f), Color.White)
    }
}

/** Browse actual recommendations without a timer moving the target out from under a finger. */
@Composable
fun Spotlight(items: List<Item>, greeting: String, onOpen: (Item) -> Unit) {
    if (items.isEmpty()) return
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    val shape = RoundedCornerShape(26.dp)
    val d = LocalDims.current
    val motion = LocalMotion.current
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 520
    Box(Modifier.padding(horizontal = d.pad, vertical = 6.dp)
        .fillMaxWidth().clip(shape).background(Surface)) {
        if (wide) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.width(330.dp).fillMaxHeight()) {
                    Skyline(Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                        0f to Surface, .42f to Color.Transparent)))
                }
            }
        } else Skyline(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to Bg.copy(.92f), .37f to Bg.copy(.8f), .72f to Bg.copy(.18f), 1f to Bg.copy(.02f))))
        androidx.compose.foundation.pager.HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth()) { page ->
            val item = items[page]
            Column(Modifier.fillMaxWidth().pressable { onOpen(item) }
                .graphicsLayer {
                    if (motion) {
                        val p = (pager.currentPage - page) + pager.currentPageOffsetFraction
                        alpha = (1 - kotlin.math.abs(p) * 1.65f).coerceIn(0f,1f)
                        translationX = p * size.width * .32f
                    }
                }
                .heightIn(min = if (wide) 174.dp else 203.dp).padding(start = 19.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(.65f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.NightsStay, null, Modifier.size(16.dp), LocalColors.current.accent)
                    Spacer(Modifier.width(6.dp))
                    Text(greeting, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = LocalColors.current.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(8.dp))
                Text(item.title, Modifier.fillMaxWidth(.565f), fontFamily = DisplayFace, fontWeight = FontWeight.Bold,
                    fontSize = 29.sp, lineHeight = 29.sp, letterSpacing = (-1.05).sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                if (item.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(item.subtitle, Modifier.fillMaxWidth(.54f), fontSize = 13.sp, color = Dim, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.clip(CircleShape).background(Color.White).padding(vertical = 5.dp, horizontal = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Art(item.image, Modifier.size(28.dp), CircleShape, item.title)
                    val track = item.kind == Kind.TRACK
                    Text(if (track) "Play" else "Open", Modifier.padding(horizontal = 8.dp), color = Bg,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Icon(if (track) Icons.Rounded.PlayArrow else Icons.Rounded.ArrowOutward,
                        null, Modifier.size(16.dp), tint = Bg)
                    Spacer(Modifier.width(7.dp))
                }
            }
        }
        if (items.size > 1) {
            Row(Modifier.align(Alignment.BottomEnd).padding(14.dp).clip(CircleShape)
                .background(Bg.copy(.72f)).padding(horizontal = 9.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(items.size) { i ->
                    val active = pager.currentPage == i
                    val width by androidx.compose.animation.core.animateDpAsState(if (active) 16.dp else 5.dp, label = "page")
                    Box(Modifier.size(width, 5.dp).clip(CircleShape).background(if (active) Lime else Dim.copy(.58f)))
                }
            }
        }
    }
}

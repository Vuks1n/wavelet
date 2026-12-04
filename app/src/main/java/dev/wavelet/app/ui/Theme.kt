package dev.wavelet.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import dev.wavelet.app.loadBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/** Accent plus the three background blob colors. With dynamic color on, these come from the album art. */
data class AppColors(val accent: Color, val b1: Color, val b2: Color, val b3: Color)

val DefaultColors = AppColors(Color(0xFFB9A8FF), Color(0xFF5B3FE0), Color(0xFFD2468F), Color(0xFF2A5FC9))
val LocalColors = compositionLocalOf { DefaultColors }

/** Sizes that differ between phone and TV. */
data class Dims(
    val tv: Boolean,
    val card: Dp,
    val pad: Dp,
    val radius: Dp,
    val big: TextUnit,
    val title: TextUnit,
    val body: TextUnit,
    val small: TextUnit,
    val row: Dp,
)

val PhoneDims = Dims(false, 148.dp, 20.dp, 18.dp, 32.sp, 21.sp, 14.sp, 12.sp, 52.dp)
val TvDims = Dims(true, 168.dp, 36.dp, 20.dp, 34.sp, 22.sp, 16.sp, 13.sp, 56.dp)
val LocalDims = staticCompositionLocalOf { PhoneDims }

val Dim = Color.White.copy(alpha = 0.6f)
val Faint = Color.White.copy(alpha = 0.42f)
val OnAccent = Color(0xFF120D24)
val Green = Color(0xFF34C759)
val Amber = Color(0xFFFFB340)
val Pink = Color(0xFFFF6B9A)

@Composable
fun WaveletTheme(colors: AppColors, dims: Dims, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = colors.accent,
        onPrimary = OnAccent,
        background = Color.Black,
        onBackground = Color.White,
        surface = Color(0xFF141418),
        onSurface = Color.White,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalColors provides colors,
            LocalDims provides dims,
            LocalContentColor provides Color.White,
            content = content,
        )
    }
}

/** Picks colors from the album art (when enabled) and animates between them. */
@Composable
fun rememberAppColors(art: String, enabled: Boolean): AppColors {
    val ctx = LocalContext.current
    var target by remember { mutableStateOf(DefaultColors) }
    LaunchedEffect(art, enabled) {
        if (!enabled || art.isEmpty()) {
            target = DefaultColors
            return@LaunchedEffect
        }
        val bmp = loadBitmap(ctx, art, 96) ?: return@LaunchedEffect
        val palette = withContext(Dispatchers.Default) { Palette.from(bmp).generate() }
        target = fromPalette(palette)
    }
    val spec = tween<Color>(1200)
    return AppColors(
        animateColorAsState(target.accent, spec, label = "accent").value,
        animateColorAsState(target.b1, spec, label = "b1").value,
        animateColorAsState(target.b2, spec, label = "b2").value,
        animateColorAsState(target.b3, spec, label = "b3").value,
    )
}

private fun fromPalette(p: Palette): AppColors {
    // Grey or washed-out covers would turn the whole app grey: keep the default colors then.
    val swatches = listOfNotNull(p.vibrantSwatch, p.lightVibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.dominantSwatch)
    val colorful = swatches.filter { it.hsl[1] > 0.18f && it.hsl[2] in 0.12f..0.9f }.sortedByDescending { it.population * it.hsl[1] }
    val main = colorful.firstOrNull() ?: return DefaultColors
    val second = colorful.firstOrNull { hueGap(it.hsl[0], main.hsl[0]) > 25f } ?: main
    val third = colorful.firstOrNull { it !== main && it !== second } ?: second
    return AppColors(
        accent = tone(main.hsl, sat = 0.9f, light = 0.78f),
        b1 = tone(main.hsl, sat = 0.75f, light = 0.45f),
        b2 = tone(second.hsl, sat = 0.7f, light = 0.38f, hueShift = if (second === main) 28f else 0f),
        b3 = tone(third.hsl, sat = 0.7f, light = 0.42f, hueShift = if (third === second) -32f else 0f),
    )
}

private fun hueGap(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return if (d > 180f) 360f - d else d
}

/** Same hue as the cover, but saturated and bright enough to glow behind the glass. */
private fun tone(hsl: FloatArray, sat: Float, light: Float, hueShift: Float = 0f): Color {
    val h = ((hsl[0] + hueShift) % 360f + 360f) % 360f
    return Color(ColorUtils.HSLToColor(floatArrayOf(h, max(hsl[1], sat), light)))
}

/**
 * "Liquid glass" surface, drawn in layers:
 * a smoky tint so text stays readable, a soft white wash, a specular sheen from the top-left,
 * and a rim that is bright at the top-left edge and catches light again at the bottom-right.
 * Real backdrop blur isn't available on Android 6-11, so the background blobs are pre-softened instead.
 * [floating] is for bars that sit over scrolling content (tab bar, mini player): more opaque so
 * covers scrolling underneath don't turn into noise.
 */
fun Modifier.glass(shape: Shape, strength: Float = 1f, floating: Boolean = false): Modifier = this
    .clip(shape)
    .background(Color(0xFF0C0A16).copy(alpha = if (floating) 0.62f else 0.22f))
    .drawWithCache {
        val k = strength.coerceIn(0.5f, 2f)
        val m = max(size.width, size.height)
        val wash = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.13f * k), Color.White.copy(alpha = 0.04f * k), Color.White.copy(alpha = 0.07f * k)),
        )
        val sheen = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.16f * k), Color.White.copy(alpha = 0f)),
            center = Offset(size.width * 0.22f, 0f),
            radius = m * 0.7f,
        )
        val rim = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.85f),
            0.3f to Color.White.copy(alpha = 0.18f),
            0.6f to Color.White.copy(alpha = 0.06f),
            1f to Color.White.copy(alpha = 0.45f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        val outline = shape.createOutline(size, layoutDirection, this)
        // The outline is clipped by the shape, so only the inner half of the stroke shows.
        val stroke = Stroke(width = 1.6.dp.toPx())
        onDrawWithContent {
            drawRect(wash)
            drawRect(sheen)
            drawContent()
            drawOutline(outline, rim, style = stroke)
        }
    }

/** TV remote focus: grow a little and draw a white ring. No-op look on touch screens. Put it before clickable. */
fun Modifier.focusRing(shape: Shape, scale: Float = 1.06f): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, spring(dampingRatio = 0.6f, stiffness = 500f), label = "focus")
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            scaleX = s
            scaleY = s
        }
        .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
}

/** Slowly drifting soft color blobs behind everything. */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val c = LocalColors.current
    val t = rememberInfiniteTransition(label = "bg")
    val a by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(22_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )
    val b by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(31_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift2",
    )
    Canvas(modifier.fillMaxSize().background(Color(0xFF07060C))) {
        val w = size.width
        val h = size.height
        val m = max(w, h)
        fun blob(color: Color, x: Float, y: Float, r: Float) {
            val center = Offset(x, y)
            drawCircle(
                Brush.radialGradient(
                    0f to color,
                    0.45f to color.copy(alpha = 0.55f),
                    1f to color.copy(alpha = 0f),
                    center = center,
                    radius = r,
                ),
                r,
                center,
            )
        }
        blob(c.b1, w * (0.1f + 0.25f * a), h * (0.08f + 0.1f * a), m * 0.6f)
        blob(c.b2, w * (1f - 0.3f * a), h * (0.4f + 0.12f * a), m * 0.55f)
        blob(c.b3, w * (0.25f + 0.35f * a), h * (0.95f - 0.15f * a), m * 0.6f)
        blob(lerp(c.b1, c.b3, 0.5f), w * (0.75f - 0.4f * b), h * (0.72f - 0.3f * b), m * 0.38f)
        // Darken toward the bottom so text and the floating bars stay readable, but keep the color.
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.3f), Color.Black.copy(alpha = 0.6f)),
            ),
        )
    }
}

package dev.wavelet.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [accent] is the color of the buttons and marks. [b1] and [b2] are the two soft glows behind every
 * screen, [b1] also lights the now-playing screen, and all three fill covers that have no picture.
 * Lime and twilight violet by default. With dynamic color on, all four come from the album art: its main
 * color, or white and grey when the cover has no color to speak of.
 */
data class AppColors(val accent: Color, val b1: Color, val b2: Color, val b3: Color)

val Lime = Color(0xFFC0FF78)
val DefaultColors = AppColors(Lime, Color(0xFF9458F5), Color(0xFF707DFF), Color(0xFF46D8B3))

// The fixed part of the look: a black page, the solid grey of bars and buttons, and a hairline around them.
val Bg = Color(0xFF0C0C18)
val Surface = Color(0xFF151521)
val SurfaceHigh = Color(0xFF212132)
val Hairline = Color.White.copy(alpha = 0.10f)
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

val PhoneDims = Dims(false, 150.dp, 18.dp, 16.dp, 32.sp, 22.sp, 15.sp, 13.sp, 52.dp)
val TvDims = Dims(true, 168.dp, 36.dp, 26.dp, 34.sp, 22.sp, 16.sp, 13.sp, 56.dp)
val LocalDims = staticCompositionLocalOf { PhoneDims }

val Dim = Color(0xFFBFBDD1)
val Faint = Color(0xFFA5A4BC)
val OnAccent = Color(0xFF0A1308)
val Green = Color(0xFF5EDC8A)
val Amber = Color(0xFFFFB340)
val Pink = Color(0xFFFF6B9A)

@Composable
fun WaveletTheme(colors: AppColors, dims: Dims, content: @Composable () -> Unit) {
    val reduce by dev.wavelet.app.Prefs.reduceMotion.collectAsState()
    val ctx = LocalContext.current
    var motion by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(ctx) {
        motion = android.provider.Settings.Global.getFloat(ctx.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        onPauseOrDispose { motion = false }
    }
    val scheme = darkColorScheme(
        primary = colors.accent,
        onPrimary = OnAccent,
        background = Bg,
        onBackground = Color.White,
        surface = Surface,
        onSurface = Color.White,
    )
    val type = androidx.compose.material3.Typography()
    MaterialTheme(colorScheme = scheme, typography = androidx.compose.material3.Typography(
        bodyLarge = type.bodyLarge.copy(fontFamily = BodyFace, letterSpacing = 0.sp),
    )) {
        CompositionLocalProvider(
            LocalColors provides colors,
            LocalMotion provides (motion && !reduce),
            LocalDims provides dims,
            LocalContentColor provides Color.White,
            content = content,
        )
    }
}

/** Picks the colors from the album art (when enabled) and animates between them. */
@Composable
fun rememberAppColors(art: String, enabled: Boolean): AppColors {
    val ctx = LocalContext.current
    var target by remember { mutableStateOf(DefaultColors) }
    LaunchedEffect(art, enabled) {
        if (!enabled || art.isEmpty()) {
            target = DefaultColors
            return@LaunchedEffect
        }
        val bmp = loadBitmap(ctx, art, 96) ?: run { target = DefaultColors; return@LaunchedEffect }
        val palette = withContext(Dispatchers.Default) { Palette.from(bmp).generate() }
        target = fromPalette(palette)
    }
    val spec = tween<Color>(if (dev.wavelet.app.Prefs.reduceMotion.collectAsState().value) 100 else 780)
    return AppColors(
        animateColorAsState(target.accent, spec, label = "accent").value,
        animateColorAsState(target.b1, spec, label = "b1").value,
        animateColorAsState(target.b2, spec, label = "b2").value,
        animateColorAsState(target.b3, spec, label = "b3").value,
    )
}

private fun fromPalette(p: Palette): AppColors {
    val swatches = listOfNotNull(p.vibrantSwatch, p.lightVibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.dominantSwatch)
    val colorful = swatches.filter { it.hsl[1] > 0.18f && it.hsl[2] in 0.12f..0.9f }.sortedByDescending { it.population * it.hsl[1] }
    val main = colorful.firstOrNull() ?: return greys(p)
    val second = colorful.firstOrNull { hueGap(it.hsl[0], main.hsl[0]) > 25f } ?: main
    val third = colorful.firstOrNull { it !== main && it !== second } ?: second
    return AppColors(
        // Bright enough that the dark icons and words on it stay easy to read, whatever the hue.
        accent = tone(main.hsl, sat = 0.92f, light = 0.72f),
        b1 = tone(main.hsl, sat = 0.7f, light = 0.5f),
        b2 = tone(second.hsl, sat = 0.7f, light = 0.42f, hueShift = if (second === main) 28f else 0f),
        b3 = tone(third.hsl, sat = 0.7f, light = 0.42f, hueShift = if (third === second) -32f else 0f),
    )
}

/**
 * A black-and-white or washed-out cover: white buttons and a soft grey light, keeping whatever
 * faint tint the cover has. Lime here would have nothing to do with the picture.
 */
private fun greys(p: Palette): AppColors {
    val main = p.dominantSwatch ?: p.swatches.maxByOrNull { it.population } ?: return DefaultColors
    val h = main.hsl[0]
    val s = main.hsl[1].coerceAtMost(0.10f)
    fun grey(sat: Float, light: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, sat, light)))
    return AppColors(accent = grey(s * 0.5f, 0.92f), b1 = grey(s, 0.58f), b2 = grey(s, 0.40f), b3 = grey(s, 0.30f))
}

private fun hueGap(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return if (d > 180f) 360f - d else d
}

/** Same hue as the cover, but saturated and bright enough to tint the page and the player bars. */
private fun tone(hsl: FloatArray, sat: Float, light: Float, hueShift: Float = 0f): Color {
    val h = ((hsl[0] + hueShift) % 360f + 360f) % 360f
    return Color(ColorUtils.HSLToColor(floatArrayOf(h, max(hsl[1], sat), light)))
}

private val Frost = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.068f), Color.White.copy(alpha = 0.042f)))
private val FrostEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.085f), Color.White.copy(alpha = 0.045f)))

/**
 * The two surfaces of the app. Plain: a frosted card, a faint white sheet that lets the page's glow
 * through. For things that scroll with the page (tiles, groups, message boxes). [high]: solid dark
 * grey with a hairline, for controls and for anything that floats over scrolling content (round
 * buttons, quiet pills, fields, the toast), so what passes underneath never shows through.
 */
fun Modifier.panel(shape: Shape, high: Boolean = false): Modifier =
    if (high) this.clip(shape).background(SurfaceHigh).border(1.dp, Hairline, shape)
    else this.clip(shape).background(Frost).border(1.dp, FrostEdge, shape)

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

/** The page: black, with two soft glows in the current colors. Still, so it costs nothing to draw. */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val c = LocalColors.current
    Box(
        modifier.fillMaxSize().background(Bg).drawWithCache {
            val w = size.width
            val h = size.height
            val one = Brush.radialGradient(listOf(c.b1.copy(alpha = 0.18f), Color.Transparent), Offset(w * 0.15f, h * 0.06f), w * 0.78f)
            val two = Brush.radialGradient(listOf(c.b2.copy(alpha = 0.065f), Color.Transparent), Offset(w * 1.05f, h * 0.56f), w * 0.7f)
            onDrawBehind {
                drawRect(one)
                drawRect(two)
            }
        },
    )
}

/** The solid color of the bars that float over content (mini player, TV player bar), with a touch of the current color. */
@Composable
fun tintedSurface(): Color = lerp(Color(0xFF1A1A2C), LocalColors.current.b1, 0.08f)

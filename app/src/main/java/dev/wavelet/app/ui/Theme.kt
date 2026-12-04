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
import androidx.palette.graphics.Palette
import dev.wavelet.app.loadBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    val main = p.vibrantSwatch ?: p.dominantSwatch ?: return DefaultColors
    val dark = p.darkVibrantSwatch ?: p.darkMutedSwatch ?: main
    val light = p.lightVibrantSwatch ?: p.lightMutedSwatch ?: main
    return AppColors(
        accent = lerp(Color(light.rgb), Color.White, 0.35f),
        b1 = Color(main.rgb),
        b2 = Color(dark.rgb),
        b3 = Color(light.rgb),
    )
}

/**
 * "Liquid glass" surface: translucent white wash with a bright top rim, over the blurred color
 * blobs. Real backdrop blur isn't available on Android 6-11, so the blobs are pre-softened instead.
 */
fun Modifier.glass(shape: Shape, strength: Float = 1f): Modifier = this
    .clip(shape)
    .background(
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.17f * strength),
                Color.White.copy(alpha = 0.05f * strength),
                Color.White.copy(alpha = 0.11f * strength),
            ),
        ),
    )
    .border(0.7.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f))), shape)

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
    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        val w = size.width
        val h = size.height
        val m = max(w, h)
        fun blob(color: Color, x: Float, y: Float, r: Float) {
            val center = Offset(x, y)
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0f)), center, r), r, center)
        }
        blob(c.b1, w * (0.15f + 0.2f * a), h * (0.1f + 0.1f * a), m * 0.62f)
        blob(c.b2, w * (0.95f - 0.25f * a), h * (0.45f + 0.1f * a), m * 0.58f)
        blob(c.b3, w * (0.3f + 0.3f * a), h * (1f - 0.15f * a), m * 0.58f)
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.8f)),
            ),
        )
    }
}

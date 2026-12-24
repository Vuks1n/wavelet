package dev.wavelet.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import kotlin.math.sin
import kotlinx.coroutines.isActive

val LocalMotion = compositionLocalOf { true }

/**
 * A frame clock for drawing and layer transforms only. No composition/layout per tick.
 * A pause preserves the current angle. Resume never tries to catch up with wall time.
 */
@Composable
internal fun phase(seconds: Float, playing: Boolean = true, initial: Float = 0f): FloatState {
    val result = remember { mutableFloatStateOf(initial) }
    val run = LocalMotion.current && playing
    LaunchedEffect(run, seconds) {
        if (!run) return@LaunchedEffect
        val scale = coroutineContext[MotionDurationScale]
        var last = 0L
        while (isActive) {
            withFrameNanos { time ->
                val speed = scale?.scaleFactor ?: 1f
                if (last > 0 && speed > 0f) {
                    val dt = (time - last).coerceIn(0, 100_000_000L)
                    result.floatValue = (result.floatValue + dt / (seconds * speed * 1_000_000_000f)) % 1f
                }
                last = time
            }
        }
    }
    return result
}

/** Native focus, ripple, click semantics and a spring on release. */
fun Modifier.pressable(label: String? = null, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (down && LocalMotion.current) .96f else 1f,
        if (down) tween(88) else spring(dampingRatio = .69f, stiffness = 510f),
        label = "press",
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current,
            onClickLabel = label, role = Role.Button, onClick = onClick)
}

/** A playback indicator, independent of the audio stream. */
@Composable
fun Meter(modifier: Modifier, color: Color, playing: Boolean = true) {
    val phase by phase(1.65f, playing)
    Canvas(modifier) {
        val w = size.width
        for (i in 0..4) {
            val x = (.1f + .2f * i) * w
            val h = if (!playing) .065f else .24f + .15f * sin(i * 2.4f + phase * 6.283185f * (2 + i % 3))
            val half = size.height * h
            drawLine(color, Offset(x,center.y-half), Offset(x,center.y+half), w * .11f, StrokeCap.Round)
        }
    }
}

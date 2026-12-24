package dev.wavelet.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import dev.wavelet.app.R
import kotlin.math.*

/** Only the train layer, the glints and the eyes change. The two scenic plates are static. */
@Composable
fun Skyline(modifier: Modifier, fade: Boolean = false) {
    val cycle by phase(15f, initial = .43f)
    val gleam by phase(6f)
    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val w = maxOf(maxWidth, maxHeight * (12f / 11f))
        Box(Modifier.requiredSize(w, w * (11f / 12f))) {
            Image(painterResource(R.drawable.skyline), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Image(painterResource(R.drawable.midnight_express), null, Modifier.size(w * 5 / 6, w * 7 / 120)
                .graphicsLayer {
                    translationX = (-1.02f + 2.27f * cycle) * size.width
                    translationY = size.height * (740f / 70f)
                }, contentScale = ContentScale.FillBounds)
            Image(painterResource(R.drawable.rooftop), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            val stars = remember { listOf(Offset(668f,134f),Offset(320f,398f),Offset(960f,317f),
                Offset(1004f,145f),Offset(489f,213f),Offset(520f,432f),Offset(68f,286f)) }
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                scale(size.width / 1200f, pivot = Offset.Zero) {
                    val t = gleam
                    stars.forEachIndexed { i, p ->
                        val a = (.5f + .5f * sin(i * 4f + t * 6.283185f * (2 + i % 3)))
                        val dy = Offset(0f, a * 16f)
                        val dx = Offset(a * 11f, 0f)
                        drawLine(Color.White, p-dy, p+dy, 2.5f, alpha = a)
                        drawLine(Color.White, p-dx, p+dx, 2.5f, alpha = a)
                    }
                    val streak = (t - .33f) * 5f
                    if (streak in 0f..1f) {
                        val head = Offset(680f - streak * 522f, 38f + streak * 330f)
                        val tail = head + Offset(155f, -98f)
                        val opacity = sin(streak * 3.141592f)
                        drawLine(Brush.linearGradient(listOf(Color.White, Color.Transparent),head,tail),
                            head, tail, 4f, cap = StrokeCap.Round, alpha = opacity)
                        drawCircle(Color.White, 4f, head, opacity)
                    }
                    val open = (min(abs(t - .28f), abs(t - .88f)) * 55f).coerceIn(.095f, 1f)
                    for (eye in 0..1) {
                        val x = 795f + 107f * eye
                        drawOval(Color(0xffc1ff82), Offset(x-12,719-20*open), Size(24f,40*open))
                        if (open > .8f) drawCircle(Color.White, 3.4f, Offset(x-3f,711f), .85f)
                    }
                    drawCircle(Color(0xffceff98), 13f + sin(t*18.85f)*3f, Offset(862f,859f), .22f)
                }
            }
        }
        if (fade) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.76f to Color.Transparent, 1f to Bg)))
    }
}

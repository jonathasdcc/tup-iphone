package com.noop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

/** Milliseconds from one beat to the next at [bpm]. */
internal fun beatPeriod(bpm: Int): Long = 60_000L / bpm.coerceIn(30, 220)

/** How long the squeeze itself lasts: about as long as a real one, and always over before the next. */
internal fun squeezeTime(bpm: Int): Long = minOf(420L, beatPeriod(bpm) * 6 / 10)

/** Size of the heart [t] of the way through a squeeze: the two steps of a beat, kept small. */
internal fun squeezeScale(t: Float): Float = 1f + (beatScale(t.coerceIn(0f, 1f) * 0.4f) - 1f) * 0.75f

/**
 * The little heart over the number, squeezing at the rate being read. A new rate is taken at the next beat,
 * so it never jumps, and nothing is drawn between squeezes. It runs in battery saver by request, since the
 * phone it was made for lives in it; the app's own quiet-motion switch holds it still.
 */
@Composable
internal fun BeatingHeart(bpm: Int?, tint: Color, modifier: Modifier = Modifier) {
    val rate by rememberUpdatedState(bpm ?: 60)
    val running = bpm != null
    val quiet = rememberQuietMotion()
    val scale = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(running, quiet) {
        scale.floatValue = 1f
        if (!running || quiet) return@LaunchedEffect
        while (true) {
            val period = beatPeriod(rate)
            val squeeze = squeezeTime(rate)
            val start = withFrameNanos { it }
            var t = 0f
            while (t < 1f) {
                t = withFrameNanos { (it - start) / 1e6f / squeeze }
                scale.floatValue = squeezeScale(t)
            }
            delay(period - squeeze)
        }
    }
    Icon(Icons.Filled.Favorite, null, tint = tint, modifier = modifier.graphicsLayer { scaleX = scale.floatValue; scaleY = scale.floatValue })
}

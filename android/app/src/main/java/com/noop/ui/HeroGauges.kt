package com.noop.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Grows from empty to [target] once, then follows it. Snaps when motion is reduced. */
@Composable
internal fun grown(target: Float): Float {
    val still = rememberPoseStill()
    var started by remember { mutableStateOf(still) }
    LaunchedEffect(Unit) { started = true }
    val v by animateFloatAsState(
        if (started) target.coerceIn(0f, 1f) else 0f,
        tween(if (still) 0 else 950, easing = FastOutSlowInEasing), label = "gauge",
    )
    return v
}

/**
 * An open arc that starts and ends at the bottom, with whatever it measures written inside. A dot rides
 * the tip; [ticks] adds the fine dial inside the detail gauges; [target] marks a recommended stretch.
 */
@Composable
internal fun ArcGauge(
    fraction: Double,
    tint: Color,
    modifier: Modifier = Modifier,
    stroke: Dp = 12.dp,
    sweep: Float = 270f,
    ticks: Boolean = false,
    target: ClosedFloatingPointRange<Float>? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val f = grown(fraction.toFloat())
    val track = Palette.surfaceInset
    val mark = Palette.hairlineStrong
    val core = Palette.surfaceBase
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val d = minOf(size.width, size.height) - w
            val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            val box = Size(d, d)
            val start = 90f + (360f - sweep) / 2f
            val cap = Stroke(w, cap = StrokeCap.Round)
            drawArc(track, start, sweep, false, tl, box, style = cap)
            target?.let {
                drawArc(mark, start + sweep * it.start, sweep * (it.endInclusive - it.start), false, tl, box, style = Stroke(w))
            }
            fun at(angle: Float, radius: Float): Offset {
                val a = Math.toRadians(angle.toDouble())
                return Offset(size.width / 2 + radius * kotlin.math.cos(a).toFloat(), size.height / 2 + radius * kotlin.math.sin(a).toFloat())
            }
            if (ticks) for (i in 0..30) {
                val r = d / 2 - w * 1.35f
                drawLine(mark, at(start + sweep * i / 30, r), at(start + sweep * i / 30, r - w * if (i % 5 == 0) 0.55f else 0.3f), 1.5.dp.toPx(), StrokeCap.Round)
            }
            if (f > 0.001f) {
                drawArc(tint, start, sweep * f, false, tl, box, style = cap)
                val tip = at(start + sweep * f, d / 2)
                if (ticks) drawCircle(core, w * 0.24f, tip) else drawCircle(Color.White, w * 0.26f, tip)
            }
        }
        content()
    }
}

/** A thin capsule filled to [fraction]; [target] marks a recommended band on the same scale. */
@Composable
internal fun GlassBar(
    fraction: Double,
    tint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    target: ClosedFloatingPointRange<Float>? = null,
) {
    val f = grown(fraction.toFloat())
    val track = Palette.surfaceInset
    val band = Palette.textPrimary.copy(alpha = 0.28f)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = r)
        target?.let {
            drawRoundRect(band, Offset(size.width * it.start, 0f), Size(size.width * (it.endInclusive - it.start), size.height), r)
        }
        if (f > 0f) drawRoundRect(tint, size = Size((size.width * f).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

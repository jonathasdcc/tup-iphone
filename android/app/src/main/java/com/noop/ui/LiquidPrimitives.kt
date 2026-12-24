package com.noop.ui

import com.noop.R
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The live-heart red. */
val liquidHeartPink: Color = Color(0xFFFF5D6C)

/**
 * A closed ring filled to [value] (0..1), the round counterpart of [ArcGauge] for a small or secondary
 * reading. It grows in once unless [animated] is off, and follows the value after that.
 */
@Composable
fun RingGauge(
    value: Double?,
    tint: Color,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
) {
    val target = (value ?: 0.0).toFloat().coerceIn(0f, 1f)
    val f = if (animated) grown(target) else target
    val track = Palette.surfaceInset
    val tap = if (onTap == null) Modifier else Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onTap,
    )
    Canvas(modifier.aspectRatio(1f).then(tap)) {
        val w = (size.minDimension * 0.085f).coerceIn(3.dp.toPx(), 14.dp.toPx())
        val tl = Offset(w / 2, w / 2)
        val box = Size(size.width - w, size.height - w)
        drawArc(track, 0f, 360f, false, tl, box, style = Stroke(w))
        if (f > 0.001f) drawArc(tint, -90f, 360f * f, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** The breathing guide: a disc that opens with the inhale and closes with the exhale, inside a fixed ring. */
@Composable
fun BreathDisc(progress: Float, tint: Color, modifier: Modifier = Modifier) {
    val track = Palette.surfaceInset
    Canvas(modifier.aspectRatio(1f)) {
        val r = size.minDimension / 2
        val open = r * (0.42f + 0.52f * progress.coerceIn(0f, 1f))
        drawCircle(track, r - 1.5.dp.toPx(), style = Stroke(3.dp.toPx()))
        drawCircle(tint.copy(alpha = 0.16f), open)
        drawCircle(tint, open - 1.5.dp.toPx(), style = Stroke(3.dp.toPx()))
    }
}

/** A flat horizontal bar filled to [frac] (0..1). */
@Composable
fun LiquidTube(
    frac: Double,
    tint: Color,
    height: Dp = 14.dp,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val target = frac.toFloat().coerceIn(0f, 1f)
    val f = if (animated) grown(target) else target
    val track = Palette.surfaceInset
    Canvas(modifier.height(height)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (f > 0.001f) drawRoundRect(tint, size = Size((size.width * f).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

/** A recent series as one line ending in a dot, which beats while [animated]. */
@Composable
fun LiquidThread(
    bpm: List<Double>,
    tint: Color = liquidHeartPink,
    height: Dp = 96.dp,
    animated: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val pulse = if (animated && bpm.size >= 2) rememberBeat(60) else 0f
    Canvas(modifier.height(height)) {
        if (bpm.size < 2) return@Canvas
        val pad = 7.dp.toPx()
        val lo = bpm.min()
        val span = (bpm.max() - lo).coerceAtLeast(1.0)
        fun at(i: Int) = Offset(
            pad + (size.width - 2 * pad) * i / (bpm.size - 1),
            size.height - pad - ((bpm[i] - lo) / span).toFloat() * (size.height - 2 * pad),
        )
        val path = Path().apply {
            moveTo(at(0).x, at(0).y)
            for (i in 1 until bpm.size) lineTo(at(i).x, at(i).y)
        }
        drawPath(path, tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val end = at(bpm.lastIndex)
        if (animated) drawCircle(tint.copy(alpha = 0.35f * (1f - pulse)), 3.dp.toPx() + 5.dp.toPx() * pulse, end)
        drawCircle(tint, 3.dp.toPx(), end)
    }
}

/**
 * Apply the "this liquid card was pressed" response, driven by the caller's [interactionSource]. Pass the
 * SAME `interactionSource` you gave the element's `clickable`, e.g.:
 *
 * ```
 * val interaction = remember { MutableInteractionSource() }
 * NoopCard(
 *     modifier = Modifier
 *         .clickable(interactionSource = interaction, indication = null) { onTap() }
 *         .liquidPress(interaction),
 * ) { ... }
 * ```
 *
 * While pressed the content settles to 0.975 scale + 0.86 alpha over a 160ms easeOut; on release it springs
 * back. Cheap (a `graphicsLayer` scale/alpha), so it's free on otherwise-static cards. Mirrors the iOS
 * `LiquidPressStyle` ButtonStyle. Honours Reduce Motion (snaps to the pressed/idle state with no easing).
 */
fun Modifier.liquidPress(interactionSource: InteractionSource): Modifier = composed {
    val reduced = rememberReduceMotion()
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = if (reduced) tween(0) else tween(durationMillis = 160, easing = Motion.easeOut),
        label = uiString(R.string.l10n_liquid_primitives_liquidpressscale_7520ddb3),
    )
    val alpha by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = if (reduced) tween(0) else tween(durationMillis = 160, easing = Motion.easeOut),
        label = uiString(R.string.l10n_liquid_primitives_liquidpressalpha_2c4048a8),
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

/**
 * A bare integer count-up — the shown number rolls smoothly to [value] whenever it changes (and on first
 * appear). A thin wrapper over the app's [CountUpText] (NoopMotion.kt); it does NOT duplicate the count-up
 * logic. Renders the rounded integer in [style] / [color] (defaults to `NoopType.number(26f)`, tabular, and
 * `Palette.textPrimary`), matching the iOS `CountUpNumber(value:font:)` monospaced-digit numeral. Honours
 * Reduce Motion (via CountUpText).
 */
@Composable
fun CountUpNumber(
    value: Double,
    modifier: Modifier = Modifier,
    style: TextStyle = NoopType.number(26f),
    color: Color = Palette.textPrimary,
) {
    CountUpText(
        value = value,
        format = { "${Math.round(it)}" },
        style = style,
        color = color,
        modifier = modifier,
    )
}

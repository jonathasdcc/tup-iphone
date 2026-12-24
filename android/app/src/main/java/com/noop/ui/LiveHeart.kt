package com.noop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.HrZoneSet
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// The Live screen's heart: the dial with the rate, its zone and nothing that moves on its own.

// MARK: - The dial

/** One stretch of a dial: its colour and where it ends, 0 to 1. */
internal data class DialPart(val color: Color, val end: Float)

private const val DIAL_START = 135f
private const val DIAL_SWEEP = 270f

/** An open dial in coloured stretches, lit up to [at] in [tint], with a dot riding the tip. */
internal fun DrawScope.dial(parts: List<DialPart>, at: Float, tint: Color, radius: Float, width: Float) {
    val corner = Offset(center.x - radius, center.y - radius)
    val box = Size(radius * 2, radius * 2)
    var from = 0f
    parts.forEachIndexed { i, p ->
        val a = DIAL_START + DIAL_SWEEP * from + if (i > 0) 1.6f else 0f
        val b = DIAL_START + DIAL_SWEEP * p.end - if (i < parts.lastIndex) 1.6f else 0f
        drawArc(p.color.copy(alpha = 0.26f), a, (b - a).coerceAtLeast(0.5f), false, corner, box, style = Stroke(width))
        from = p.end
    }
    drawArc(tint, DIAL_START, DIAL_SWEEP * at.coerceIn(0f, 1f), false, corner, box, style = Stroke(width))
    val angle = Math.toRadians((DIAL_START + DIAL_SWEEP * at.coerceIn(0f, 1f)).toDouble())
    val tip = Offset(center.x + radius * cos(angle).toFloat(), center.y + radius * sin(angle).toFloat())
    drawCircle(Palette.surfaceRaised, width * 1.3f, tip)
    drawCircle(Palette.textPrimary, width * 0.86f, tip)
}

/** Below zone 1 the heart is at ease: a colour of its own, so calm never looks like zone 4. */
internal val calmHeartColor: Color get() = if (Palette.isLight) Color(0xFF14789A) else Color(0xFF5CC8E8)

internal fun heartColor(zone: Int): Color = if (zone >= 1) Palette.hrZoneColor(zone) else calmHeartColor

private const val DIAL_FROM_BPM = 40f

internal fun heartDial(zones: HrZoneSet): List<DialPart> {
    val top = zones.maxHR.toFloat()
    fun f(b: Double) = ((b.toFloat() - DIAL_FROM_BPM) / (top - DIAL_FROM_BPM)).coerceIn(0f, 1f)
    return listOf(DialPart(calmHeartColor, f(zones.zones.first().lower))) +
        zones.zones.mapIndexed { i, z -> DialPart(Palette.hrZoneColor(z.number), if (i == zones.zones.lastIndex) 1f else f(z.upper)) }
}

internal fun heartFraction(bpm: Float, zones: HrZoneSet): Float =
    ((bpm - DIAL_FROM_BPM) / (zones.maxHR.toFloat() - DIAL_FROM_BPM)).coerceIn(0f, 1f)

/** Name of the zone in words, "Calm" under zone 1. */
@Composable
internal fun zoneWord(zone: Int): String = uiString(
    when (zone) {
        1 -> R.string.tuup_zone_1
        2 -> R.string.tuup_zone_2
        3 -> R.string.tuup_zone_3
        4 -> R.string.tuup_zone_4
        5 -> R.string.tuup_zone_5
        else -> R.string.tuup_zone_0
    },
)

/** Text sized to the drawing it sits in, so a large system font can never push it onto the dial. */
@Composable
internal fun fixedNumber(size: Dp, weight: FontWeight = FontWeight.SemiBold): TextStyle {
    val sp = with(LocalDensity.current) { size.toSp() }
    return NoopType.number(18f, weight).copy(fontSize = sp, lineHeight = sp * 1.1f, letterSpacing = if (size > 30.dp) sp * -0.02f else sp * 0f)
}

/** The dial at the current rate. It stands still between readings; everything written sits well inside it. */
@Composable
internal fun HeartDial(bpm: Int, zone: Int, zones: HrZoneSet, modifier: Modifier = Modifier) {
    val tint by animateColorAsState(heartColor(zone), tween(600), label = "heart")
    val parts = heartDial(zones)
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val k = min(1f, maxWidth / 312.dp)
        Box(Modifier.size(312.dp * k, 250.dp * k), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(312.dp * k, 250.dp * k).clearAndSetSemantics {}) {
                val u = 1.dp.toPx() * k
                dial(parts, heartFraction(bpm.toFloat(), zones), tint, 116 * u, 7 * u)
                translate(center.x - 12 * u, center.y - 84 * u) { drawPath(heartPath(Size(24 * u, 24 * u)), tint) }
            }
            Text("$bpm", Modifier.offset(y = (-6).dp * k), style = fixedNumber(84.dp * k), color = Palette.textPrimary, maxLines = 1, softWrap = false)
            Text("bpm", Modifier.offset(y = 47.dp * k), style = fixedNumber(16.dp * k, FontWeight.Normal), color = Palette.textSecondary, maxLines = 1)
            Text(
                if (zone >= 1) uiString(R.string.tuup_zone_named, zone, zoneWord(zone)) else zoneWord(0),
                Modifier.offset(y = 93.dp * k), style = fixedNumber(15.dp * k), color = tint, maxLines = 1, softWrap = false,
            )
        }
    }
}

/** The dial while the strap has no pulse to show yet. */
@Composable
internal fun HeartDialWaiting(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val k = min(1f, maxWidth / 312.dp)
        Box(Modifier.size(312.dp * k, 250.dp * k), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(312.dp * k, 250.dp * k).clearAndSetSemantics {}) {
                val u = 1.dp.toPx() * k
                drawArc(
                    Palette.surfaceInset, DIAL_START, DIAL_SWEEP, false, Offset(center.x - 116 * u, center.y - 116 * u), Size(232 * u, 232 * u),
                    style = Stroke(7 * u, cap = StrokeCap.Round),
                )
                translate(center.x - 12 * u, center.y - 62 * u) {
                    drawPath(heartPath(Size(24 * u, 24 * u)), Palette.textSecondary)
                }
            }
            Text(uiString(R.string.tuup_live_searching), Modifier.offset(y = (-8).dp * k), style = fixedNumber(20.dp * k), color = Palette.textPrimary, maxLines = 1)
            Text(uiString(R.string.tuup_live_hold_still), Modifier.offset(y = 18.dp * k), style = fixedNumber(14.dp * k, FontWeight.Normal), color = Palette.textSecondary, maxLines = 1)
        }
    }
}

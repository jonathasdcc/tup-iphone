package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.HrZoneSet

// The Live screen's face. Every piece keeps its place and height with or without a pulse, so connecting
// fills the page in instead of rearranging it.

/** Seconds of pulse the Live chart shows. */
internal const val LIVE_WINDOW_SECONDS = 300L

private val BLANK = "\u2013"

/** The rate, its zone in words and on a bar, and the last minutes. */
@Composable
internal fun LivePulseCard(bpm: Int?, waiting: String, zones: HrZoneSet, trace: List<Pair<Long, Int>>, now: Long, onOpen: (() -> Unit)?) {
    val zone = bpm?.let { zones.zoneNumber(it.toDouble()) } ?: 0
    val tint = if (bpm == null) Palette.textSecondary else heartColor(zone)
    TapCard(onOpen) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            BeatingHeart(bpm, tint, Modifier.padding(top = 6.dp).size(22.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                // The same width on the left keeps the number itself in the middle.
                Text("bpm", style = fixedNumber(17.dp, FontWeight.Normal), color = Color.Transparent, maxLines = 1, modifier = Modifier.alignByBaseline().padding(end = 8.dp).clearAndSetSemantics {})
                Text(bpm?.toString() ?: BLANK, style = fixedNumber(96.dp), color = if (bpm == null) Palette.textTertiary else Palette.textPrimary, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                Text("bpm", style = fixedNumber(17.dp, FontWeight.Normal), color = Palette.textSecondary, maxLines = 1, modifier = Modifier.alignByBaseline().padding(start = 8.dp))
            }
            Text(
                when { bpm == null -> waiting; zone >= 1 -> uiString(R.string.tuup_zone_named, zone, zoneWord(zone)); else -> zoneWord(0) },
                style = NoopType.headline, color = tint, maxLines = 1,
            )
        }
        Spacer(Modifier.height(20.dp))
        ZoneStrip(bpm, zones)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth()) {
            Note(uiString(R.string.tuup_live_last5), Modifier.weight(1f))
            Note(if (trace.size < 2) BLANK else uiString(R.string.tuup_live_low_high, trace.minOf { it.second }, trace.maxOf { it.second }))
        }
        Spacer(Modifier.height(10.dp))
        LiveTrace(trace, now, Palette.metricRose)
    }
}

/** Calm and the five zones side by side, as wide as they are in beats, with a dot where the heart is. */
@Composable
private fun ZoneStrip(bpm: Int?, zones: HrZoneSet) {
    val parts = heartDial(zones)
    val at = bpm?.let { heartFraction(it.toFloat(), zones) }
    val dot = Palette.textPrimary
    val rim = Palette.surfaceRaised
    Canvas(Modifier.fillMaxWidth().height(16.dp).clearAndSetSemantics {}) {
        val h = 6.dp.toPx(); val gap = 3.dp.toPx(); val y = (size.height - h) / 2
        var from = 0f
        parts.forEach { p ->
            val on = at != null && at >= from && (at < p.end || p.end == 1f)
            val x = size.width * from + if (from > 0f) gap / 2 else 0f
            val end = size.width * p.end - if (p.end < 1f) gap / 2 else 0f
            drawRoundRect(p.color.copy(alpha = if (on) 1f else 0.28f), Offset(x, y), Size(end - x, h), CornerRadius(h / 2))
            from = p.end
        }
        if (at != null) {
            val c = Offset((size.width * at).coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2)
            drawCircle(rim, size.height / 2, c)
            drawCircle(dot, size.height / 2 - 3.dp.toPx(), c)
        }
    }
}

/** The last five minutes, newest at the right edge. A silence is left open. */
@Composable
private fun LiveTrace(trace: List<Pair<Long, Int>>, now: Long, color: Color) {
    val grid = Palette.hairline
    Canvas(Modifier.fillMaxWidth().height(92.dp).clearAndSetSemantics {}) {
        val g = 1.dp.toPx()
        listOf(0f, 0.5f, 1f).forEach { drawLine(grid, Offset(0f, (size.height - g) * it + g / 2), Offset(size.width, (size.height - g) * it + g / 2), g) }
        if (trace.size < 2) return@Canvas
        val mid = (trace.minOf { it.second } + trace.maxOf { it.second }) / 2f
        val half = maxOf(15f, (trace.maxOf { it.second } - trace.minOf { it.second }) / 2f + 5f)
        val edge = 6.dp.toPx()
        val pts = trace.map { (s, v) -> Offset((size.width - edge) * (1 - (now - s).toFloat() / LIVE_WINDOW_SECONDS), size.height * (0.5f - (v - mid) / half / 2)) }
        var from = 0
        for (i in 1..pts.size) if (i == pts.size || trace[i].first - trace[i - 1].first > 15) {
            val part = pts.subList(from, i)
            if (part.size > 1) {
                val line = smoothPath(part)
                val area = Path().apply { addPath(line); lineTo(part.last().x, size.height); lineTo(part.first().x, size.height); close() }
                drawPath(area, color.copy(alpha = 0.18f))
                drawPath(line, color, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            from = i
        }
        drawCircle(color, 4.dp.toPx(), pts.last())
    }
}

/** How far above resting the heart is, and where it went in the last minute. */
@Composable
internal fun LiveDuo(bpm: Int?, resting: Int?, trace: List<Pair<Long, Int>>, now: Long) {
    val change = if (bpm == null) null else minuteChange(trace, now)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        DuoFigure(
            uiString(R.string.tuup_live_above), if (bpm != null && resting != null) signed(bpm - resting) else BLANK,
            if (resting != null) uiString(R.string.tuup_live_rest_is, resting) else BLANK, Modifier.weight(1f),
        )
        DuoFigure(
            uiString(R.string.tuup_live_minute), change?.let(::signed) ?: BLANK,
            when { change == null -> BLANK; change <= -4 -> uiString(R.string.tuup_live_falling); change >= 4 -> uiString(R.string.tuup_live_rising); else -> uiString(R.string.tuup_live_steady) },
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun DuoFigure(name: String, value: String, under: String, modifier: Modifier) {
    NoopCard(modifier.fillMaxHeight()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
            ValueUnit(value, "bpm", 26f, if (value == BLANK) Palette.textTertiary else Palette.textPrimary)
            Text(under, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
        }
    }
}

private fun signed(n: Int): String = if (n > 0) "+$n" else if (n < 0) "\u2212${-n}" else "0"

/** Now against a minute ago, each as the mean of ten seconds so one odd beat does not decide it. */
internal fun minuteChange(trace: List<Pair<Long, Int>>, now: Long): Int? {
    val late = trace.filter { now - it.first in 0..9 }.map { it.second }
    val early = trace.filter { now - it.first in 55..64 }.map { it.second }
    return if (late.isEmpty() || early.isEmpty()) null else Math.round(late.average() - early.average()).toInt()
}

/** The strap in one line; its page has the rest. */
@Composable
internal fun LiveStrapRow(name: String, state: String, tone: Color, battery: Int?, onOpen: () -> Unit) {
    TapCard(onOpen) {
        Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Watch, null, tint = Palette.textSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(9.dp))
            Text(name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
            Note(state, color = tone)
            Text(battery?.let { "$it%" } ?: BLANK, style = NoopType.number(16f), color = if (battery == null) Palette.textTertiary else Palette.textPrimary, modifier = Modifier.padding(start = 12.dp, end = 4.dp))
            Chevron()
        }
    }
}

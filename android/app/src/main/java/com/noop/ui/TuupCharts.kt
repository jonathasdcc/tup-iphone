package com.noop.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The small charts and rows every main screen is built from. They only draw what they are handed.

/** 0 to 1 once, when the piece first appears; at 1 straight away when motion is off. */
@Composable
internal fun rememberReveal(ms: Int = 900, delay: Int = 0): Float {
    val still = rememberPoseStill()
    var on by remember { mutableStateOf(still) }
    LaunchedEffect(Unit) { on = true }
    val v by animateFloatAsState(if (on) 1f else 0f, tween(if (still) 0 else ms, if (still) 0 else delay, FastOutSlowInEasing), label = "reveal")
    return v
}

/** A slow 0..1 loop for "now" markers. */
@Composable
internal fun rememberPulse(ms: Int = 1800): Float {
    if (rememberPoseStill()) return 0f
    val v by rememberInfiniteTransition(label = "pulse")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Restart), label = "pulse")
    return v
}

// MARK: - Card pieces

/** First line of a card: optional icon, title, and whatever sits on the right. */
@Composable
internal fun CardHead(
    title: String,
    icon: ImageVector? = null,
    iconTint: Color = Palette.textSecondary,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(9.dp))
        }
        Text(title, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = Palette.textSecondary) =
    Text(text, modifier, style = NoopType.subhead, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** A number with its unit small beside it. Words standing in for a number that is still to come are small. */
@Composable
internal fun ValueUnit(value: String, unit: String = "", size: Float = 19f, color: Color = Palette.textPrimary) {
    if (value.firstOrNull()?.isLetter() == true) return Note(value)
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, style = NoopType.number(size), color = color, maxLines = 1, modifier = Modifier.alignByBaseline())
        if (unit.isNotEmpty()) Text(" $unit", style = NoopType.caption, color = Palette.textSecondary, maxLines = 1, modifier = Modifier.alignByBaseline())
    }
}

@Composable
internal fun RowLine() = Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.hairline))

@Composable
internal fun Chevron() = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Palette.textTertiary, modifier = Modifier.size(18.dp))

/** A tappable card with the same press feel everywhere. */
@Composable
internal fun TapCard(onClick: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    NoopCard(
        if (onClick == null) modifier else modifier.liquidPress(press).clickable(press, null, role = Role.Button, onClick = onClick),
    ) { Column(Modifier.fillMaxWidth(), content = content) }
}

// MARK: - Trend against your usual

internal enum class Trend { UP, DOWN, FLAT }

/** Last value of [series] against the mean of the ones before it; flat within [tolerance] of it. */
internal fun trendOf(series: List<Double>, tolerance: Double = 0.03): Trend? {
    if (series.size < 4) return null
    val base = series.dropLast(1).average()
    if (base == 0.0) return null
    val d = (series.last() - base) / kotlin.math.abs(base)
    return if (d > tolerance) Trend.UP else if (d < -tolerance) Trend.DOWN else Trend.FLAT
}

@Composable
internal fun TrendGlyph(trend: Trend?, color: Color) {
    Canvas(Modifier.size(12.dp)) {
        val w = 1.8.dp.toPx()
        val c = size.width / 2
        when (trend) {
            Trend.UP, Trend.DOWN -> {
                val tip = if (trend == Trend.UP) 0f else size.height
                val tail = size.height - tip
                val dy = if (trend == Trend.UP) c * 0.85f else -c * 0.85f
                drawLine(color, Offset(c, tail), Offset(c, tip), w, StrokeCap.Round)
                drawLine(color, Offset(c, tip), Offset(c * 0.2f, tip + dy), w, StrokeCap.Round)
                drawLine(color, Offset(c, tip), Offset(c * 1.8f, tip + dy), w, StrokeCap.Round)
            }
            Trend.FLAT -> drawLine(color, Offset(c * 0.3f, c), Offset(c * 1.7f, c), w, StrokeCap.Round)
            null -> Unit
        }
    }
}

// MARK: - Lines

/** Smooth path through [values] in the given box; null entries break nothing, they are skipped. */
internal fun smoothPath(points: List<Offset>): Path = Path().apply {
    points.forEachIndexed { i, p ->
        if (i == 0) moveTo(p.x, p.y) else {
            val q = points[i - 1]
            val m = (q.x + p.x) / 2
            cubicTo(m, q.y, m, p.y, p.x, p.y)
        }
    }
}

/** A line with a dot on its newest point. Draws itself from left to right. */
@Composable
internal fun MiniLine(values: List<Double>, color: Color, modifier: Modifier = Modifier, stroke: Dp = 2.dp) {
    val t = rememberReveal(1000)
    Canvas(modifier.clearAndSetSemantics {}) {
        if (values.size < 2) return@Canvas
        val r = stroke.toPx() * 1.6f
        val lo = values.min()
        val span = (values.max() - lo).takeIf { it > 0 } ?: 1.0
        val h = size.height - r * 2
        val pts = values.mapIndexed { i, v ->
            Offset(r + (size.width - r * 2) * i / (values.size - 1), if (values.max() == lo) size.height / 2 else r + h * (1 - ((v - lo) / span).toFloat()))
        }
        val path = smoothPath(pts)
        clipRect(right = size.width * t + 1f) { drawPath(path, color, style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
        if (t > 0.97f) drawCircle(color, r, pts.last())
    }
}

/** Where a value sits on a scale: the pale stretch is the usual range, the dot is today. */
@Composable
internal fun RangeBar(at: Float, usual: ClosedFloatingPointRange<Float>, color: Color, modifier: Modifier = Modifier) {
    val t = rememberReveal(800)
    val track = Palette.surfaceInset
    val band = Palette.hairlineStrong
    Canvas(modifier.height(10.dp).clearAndSetSemantics {}) {
        val h = 5.dp.toPx()
        val y = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        drawRoundRect(track, Offset(0f, y), Size(size.width, h), r)
        drawRoundRect(band, Offset(size.width * usual.start, y), Size(size.width * (usual.endInclusive - usual.start), h), r)
        val d = size.height / 2
        drawCircle(color, d, Offset(d + (size.width - d * 2) * (0.5f + (at.coerceIn(0f, 1f) - 0.5f) * t), d))
    }
}

/** A plain progress line, track included, growing on entry. */
@Composable
internal fun FillBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 7.dp, track: Color = Palette.surfaceInset) {
    val f = fraction.coerceIn(0f, 1f) * rememberReveal(900)
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        if (f > 0f) drawRoundRect(color, size = Size((size.width * f).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

// MARK: - Bars

internal data class WeekBar(val label: String, val value: Double?, val text: String?, val color: Color, val today: Boolean)

/** Seven columns, one per day, the newest at full strength. [max] fixes the scale when it has one. */
@Composable
internal fun WeekColumns(bars: List<WeekBar>, modifier: Modifier = Modifier, max: Double? = null, height: Dp = 74.dp) {
    val t = rememberReveal(800)
    val top = max ?: (bars.mapNotNull { it.value }.maxOrNull() ?: 1.0)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        bars.forEach { b ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    b.text ?: "\u2013", style = NoopType.captionNumber, maxLines = 1,
                    color = if (b.today) Palette.textPrimary else Palette.textSecondary,
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.height(height), contentAlignment = Alignment.BottomCenter) {
                    val f = ((b.value ?: 0.0) / top).toFloat().coerceIn(0f, 1f) * t
                    Box(
                        Modifier.width(24.dp).height((height * f).coerceAtLeast(4.dp)).clip(RoundedCornerShape(6.dp))
                            .background(if (b.value == null) Palette.surfaceInset else if (b.today) b.color else b.color.copy(alpha = 0.5f)),
                    )
                }
                Spacer(Modifier.height(8.dp))
                DayLetter(b.label, b.today)
            }
        }
    }
}

internal data class WeekTriple(val label: String, val parts: List<Pair<Double?, Color>>, val today: Boolean)

/** Three thin bars a day, all on a 0 to 100 scale. */
@Composable
internal fun WeekTriples(days: List<WeekTriple>, modifier: Modifier = Modifier, height: Dp = 64.dp) {
    val t = rememberReveal(900)
    Row(modifier.fillMaxWidth()) {
        days.forEach { d ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.height(height), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    d.parts.forEach { (v, c) ->
                        val f = ((v ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f) * t
                        Box(
                            Modifier.width(7.dp).height((height * f).coerceAtLeast(3.dp)).clip(RoundedCornerShape(3.dp))
                                .background(if (v == null) Palette.surfaceInset else if (d.today) c else c.copy(alpha = 0.5f)),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                DayLetter(d.label, d.today)
            }
        }
    }
}

@Composable
private fun DayLetter(label: String, today: Boolean) = Text(
    label, style = NoopType.caption.copy(fontWeight = if (today) FontWeight.Bold else FontWeight.Normal),
    color = if (today) Palette.textPrimary else Palette.textSecondary, textAlign = TextAlign.Center,
)

/** Time in each heart zone, hardest first, longest bar full width. [minutes] is zone 1 to 5. */
@Composable
internal fun ZoneBars(minutes: List<Double>) {
    val colors = listOf(Palette.zone1, Palette.zone2, Palette.zone3, Palette.zone4, Palette.zone5)
    val top = (minutes.maxOrNull() ?: 0.0).coerceAtLeast(0.01)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (z in 4 downTo 0) {
            val m = minutes.getOrElse(z) { 0.0 }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(colors[z]), contentAlignment = Alignment.Center) {
                    Text("${z + 1}", style = NoopType.captionNumber.copy(fontWeight = FontWeight.Bold), color = Color(0xFF0B0C0F))
                }
                FillBar((m / top).toFloat(), colors[z], Modifier.weight(1f).padding(horizontal = 12.dp))
                Text(zoneClock(m), style = NoopType.bodyNumber, color = Palette.textPrimary, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
            }
        }
    }
}

internal fun zoneClock(minutes: Double): String {
    val s = (minutes * 60).toInt()
    return if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)
}

// MARK: - A day on a line

internal data class DayBlock(val startSec: Long, val endSec: Long, val color: Color)

/** Midnight to midnight with sleep and workouts laid on it, and a breathing dot at the present. */
@Composable
internal fun DayLine(dayStart: Long, blocks: List<DayBlock>, nowSec: Long?, modifier: Modifier = Modifier, picked: Long? = null, under: List<DayBlock> = emptyList()) {
    val t = rememberReveal(900)
    val pulse = if (nowSec != null && picked == null) rememberPulse() else 0f
    // The dot follows the finger closely and glides back to the present when it is let go.
    val ball = picked ?: nowSec
    val ballAt by animateFloatAsState(
        ((ball ?: dayStart) - dayStart) / 86_400f,
        if (picked != null) spring(stiffness = Spring.StiffnessHigh) else tween(420, easing = FastOutSlowInEasing), label = "ball",
    )
    val grow by animateFloatAsState(if (picked != null) 1f else 0f, tween(160), label = "grow")
    val track = Palette.surfaceInset
    val dot = Palette.textPrimary
    val hole = Palette.surfaceRaised
    Canvas(modifier.fillMaxWidth().height(22.dp).clearAndSetSemantics {}) {
        val h = 8.dp.toPx()
        val y = (size.height - h) / 2
        val r = CornerRadius(h / 2)
        fun x(s: Long) = size.width * ((s - dayStart) / 86_400f).coerceIn(0f, 1f)
        drawRoundRect(track, Offset(0f, y), Size(size.width, h), r)
        val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset(0f, y), Size(size.width, h)), r)) }
        clipPath(shape) {
            under.forEach { b -> drawRect(b.color, Offset(x(b.startSec), y), Size((x(b.endSec) - x(b.startSec)) * t, h)) }
        }
        blocks.forEach { b ->
            val a = x(b.startSec)
            val w = ((x(b.endSec) - a) * t).coerceAtLeast(h)
            if (b.endSec > dayStart) drawRoundRect(b.color, Offset(a.coerceAtMost(size.width - h), y), Size(w, h), r)
        }
        if (ball != null) {
            val c = Offset((size.width * ballAt).coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2)
            drawCircle(dot.copy(alpha = if (picked != null) 0.18f else 0.30f * (1 - pulse)), size.height / 2 * (if (picked != null) 1.3f else 0.6f + 0.4f * pulse), c)
            drawCircle(dot, (7 + 2 * grow).dp.toPx(), c)
            drawCircle(hole, (5 + 2 * grow).dp.toPx(), c)
            drawCircle(dot, (3.5f + 2 * grow).dp.toPx(), c)
        }
    }
}

/** 0h, 6h, 12h, 18h, 24h under anything that spans a whole day. */
@Composable
internal fun DayHours(modifier: Modifier = Modifier) = AxisLabels(listOf("0h", "6h", "12h", "18h", "24h"), modifier)

@Composable
internal fun AxisLabels(labels: List<String>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        labels.forEach { Text(it, style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.92f), color = Palette.textSecondary) }
    }
}

/** Whether a stretch between two five-minute readings has none, and is therefore drawn as an estimate. */
internal fun hasHeartGap(buckets: List<Long>): Boolean = buckets.zipWithNext().any { (a, b) -> b - a > HR_CARD_BUCKET_SECONDS }

/** A pulse goes up and down all day: a thin line keeps its peaks apart. */
internal val HeartStroke = 1.1.dp

/** Heart rate over the day: filled line, dot on the newest reading. x is the real clock position. */
@Composable
internal fun DayHeartChart(points: List<Pair<Long, Double>>, dayStart: Long, color: Color, live: Boolean, modifier: Modifier = Modifier, height: Dp = 76.dp, picked: Pair<Long, HeartAt?>? = null) {
    val t = rememberReveal(1200)
    val pulse = if (live) rememberPulse() else 0f
    val grid = Palette.hairline
    val estimate = Palette.metricCyan
    val marker = Palette.textPrimary
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics {}) {
        val g = 1.dp.toPx()
        listOf(0f, 0.5f, 1f).forEach { drawLine(grid, Offset(0f, (size.height - g) * it + g / 2), Offset(size.width, (size.height - g) * it + g / 2), g) }
        if (points.size < 2) return@Canvas
        val lo = points.minOf { it.second } - 8
        val hi = (points.maxOf { it.second } + 4).coerceAtLeast(lo + 30)
        val pts = points.map { (s, v) -> Offset(size.width * ((s - dayStart) / 86_400f).coerceIn(0f, 1f), size.height * (1 - ((v - lo) / (hi - lo)).toFloat())) }
        clipRect(right = size.width * t + 1f) {
            // Time without readings is joined in another color: an estimate, not a measurement.
            var from = 0
            for (i in 1..pts.size) {
                if (i == pts.size || points[i].first - points[i - 1].first > HR_CARD_BUCKET_SECONDS) {
                    if (i < pts.size) drawEstimate(pts[i - 1], pts[i], estimate, 0.9.dp.toPx())
                    val part = pts.subList(from, i)
                    if (part.size == 1) drawCircle(color, 0.9.dp.toPx(), part[0])
                    if (part.size > 1) {
                        val line = smoothPath(part)
                        val area = Path().apply { addPath(line); lineTo(part.last().x, size.height); lineTo(part.first().x, size.height); close() }
                        drawPath(area, color.copy(alpha = 0.18f))
                        drawPath(line, color, style = Stroke(HeartStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    from = i
                }
            }
        }
        if (picked != null) {
            val x = size.width * ((picked.first - dayStart) / 86_400f).coerceIn(0f, 1f)
            drawLine(marker, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            picked.second?.let {
                val c = Offset(x, size.height * (1 - ((it.bpm - lo) / (hi - lo)).toFloat()))
                drawCircle(marker, 6.dp.toPx(), c)
                drawCircle(if (it.estimated) estimate else color, 4.dp.toPx(), c)
            }
        } else if (t > 0.97f) {
            if (live) drawCircle(color.copy(alpha = 0.4f * (1 - pulse)), 2.5.dp.toPx() * (1 + 1.6f * pulse), pts.last())
            drawCircle(color, 2.5.dp.toPx(), pts.last())
        }
    }
}

// MARK: - Rows

/** One line of the panel: icon, name, its recent line, the number and which way it went. */
@Composable
internal fun PanelRow(
    icon: ImageVector,
    name: String,
    value: String,
    unit: String,
    series: List<Double>,
    trend: Trend?,
    color: Color,
    caption: String? = null,
    onClick: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 46.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Palette.textSecondary, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = NoopType.body.copy(fontWeight = FontWeight.Medium), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption != null) Text(caption, style = NoopType.caption, color = Palette.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MiniLine(series.takeLast(14), color, Modifier.width(64.dp).height(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(92.dp), contentAlignment = Alignment.CenterEnd) { ValueUnit(value, unit) }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(12.dp)) { TrendGlyph(trend, color) }
    }
}

/** A coloured chip with an icon and a number, the head of a sleep or workout row. */
@Composable
internal fun EventChip(icon: ImageVector, value: String, color: Color) {
    Row(
        Modifier.width(76.dp).height(32.dp).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.20f)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(7.dp))
        Text(value, style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
    }
}

@Composable
internal fun EventRow(icon: ImageVector, value: String, color: Color, name: String, detail: String, onClick: (() -> Unit)? = null, under: String? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EventChip(icon, value, color)
        Spacer(Modifier.width(12.dp))
        Text(name, style = NoopType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.End) {
            Note(detail)
            if (under != null) Note(under, color = Palette.textTertiary)
        }
    }
}

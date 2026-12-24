package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

// The map of days: one square a day, one column a week, Monday on top. [DayMap] only knows days and colours,
// so any metric with a value a day can use it.

/** Four and a half months fit across a phone with squares a finger can still find. */
internal const val MAP_WEEKS = 19

/** The Monday the map starts on: the first week with data until the map is full, then it slides along. */
internal fun mapStart(first: LocalDate?, today: LocalDate): LocalDate {
    fun monday(d: LocalDate) = d.minusDays(d.dayOfWeek.value - 1L)
    val full = monday(today).minusWeeks(MAP_WEEKS - 1L)
    val from = monday(first?.takeIf { it <= today } ?: today)
    return maxOf(full, from)
}

/** The day under a touch, never past [today]. */
internal fun mapDayAt(x: Float, y: Float, width: Float, height: Float, start: LocalDate, today: LocalDate): LocalDate {
    val week = (x / width * MAP_WEEKS).toInt().coerceIn(0, MAP_WEEKS - 1)
    val day = (y / height * 7).toInt().coerceIn(0, 6)
    return minOf(start.plusDays(week * 7L + day), today)
}

/** Month names over the column where each one starts, leaving out one with no room before the next. */
internal fun mapMonths(start: LocalDate): List<Pair<Int, YearMonth>> {
    val byWeek = (0 until MAP_WEEKS).map { YearMonth.from(start.plusDays(it * 7L + 6)) }
    return byWeek.indices.filter { i -> (i == 0 || byWeek[i] != byWeek[i - 1]) && i + 1 < MAP_WEEKS && byWeek[i + 1] == byWeek[i] }.map { it to byWeek[it] }
}

/**
 * How strong the colour of a Recovery score is, 0 to 1. Green grows towards 100. Amber and red grow the other
 * way, towards the low end, so a bad day stands out and the two colours meet at their softest.
 */
internal fun toneStrength(score: Double): Float = when {
    score >= 67 -> (score - 67) / 33
    score >= 34 -> 1 - (score - 34) / 32
    else -> 1 - score / 33
}.toFloat().coerceIn(0f, 1f)

/** The Recovery colour with its tone, mixed into the card so it works on any theme. */
internal fun recoveryTone(score: Double): Color {
    val soft = if (score >= 67) 0.36f else if (score >= 34) 0.55f else 0.42f
    return lerp(Palette.surfaceRaised, Palette.recoveryColor(score), soft + (1 - soft) * toneStrength(score))
}

/** Black or white, whichever reads better on [fill]. */
internal fun inkOn(fill: Color): Color {
    fun linear(c: Float) = Math.pow(c.toDouble(), 2.2)
    val l = 0.2126 * linear(fill.red) + 0.7152 * linear(fill.green) + 0.0722 * linear(fill.blue)
    return if ((l + 0.05) / 0.05 > 1.05 / (l + 0.05)) Color.Black else Color.White
}

/** A day with its weekday, such as "qui, 14 dez". */
internal fun weekdayAndDay(d: LocalDate) =
    d.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())).trimEnd('.') + ", " + dayAndMonth(d)

/** [color] is null for a day with nothing recorded; [hollow] days are drawn as an outline. */
@Composable
internal fun DayMap(
    start: LocalDate, today: LocalDate, selected: LocalDate, label: String, value: String,
    color: (LocalDate) -> Color?, onSelect: (LocalDate) -> Unit, modifier: Modifier = Modifier, hollow: (LocalDate) -> Boolean = { false },
) {
    val gutter = 14.dp
    val gap = 3.dp
    val grow = rememberReveal(700, 80)
    val none = Palette.surfaceInset
    val ring = Palette.textPrimary
    val line = Palette.textTertiary
    val total = ChronoUnit.DAYS.between(start, today).toInt()
    val at = ChronoUnit.DAYS.between(start, selected).toInt().coerceIn(0, total)
    val fills = remember(start, today, color, Palette.surfaceRaised) { (0..total).map { color(start.plusDays(it.toLong())) } }
    val open = remember(start, today, hollow) { (0..total).map { hollow(start.plusDays(it.toLong())) } }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val pitch = (maxWidth - gutter + gap) / MAP_WEEKS
        Column {
            Box(Modifier.fillMaxWidth().height(18.dp)) {
                mapMonths(start).forEach { (week, m) -> Caption(monthName(m, short = true), Modifier.padding(start = gutter + pitch * week)) }
            }
            Row {
                Column(Modifier.width(gutter)) {
                    repeat(7) { i ->
                        Box(Modifier.height(pitch), contentAlignment = Alignment.CenterStart) {
                            if (i % 2 == 0) Text(dayLetter(start.plusDays(i.toLong())), style = NoopType.caption.copy(fontSize = NoopType.caption.fontSize * 0.88f, lineHeight = NoopType.caption.fontSize), color = Palette.textSecondary, maxLines = 1)
                        }
                    }
                }
                val px = with(LocalDensity.current) { pitch.toPx() }
                fun pick(o: Offset) = onSelect(mapDayAt(o.x, o.y, px * MAP_WEEKS, px * 7, start, today))
                Canvas(
                    Modifier.width(pitch * MAP_WEEKS).height(pitch * 7)
                        .semantics {
                            contentDescription = label
                            stateDescription = value
                            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..total.toFloat().coerceAtLeast(1f), (total - 1).coerceAtLeast(0))
                            setProgress { onSelect(start.plusDays(it.roundToInt().coerceIn(0, total).toLong())); true }
                        }
                        .pointerInput(start, today) { detectTapGestures { pick(it) } }
                        // Sideways only, so the page still scrolls under the finger.
                        .pointerInput(start, today) { detectHorizontalDragGestures(onDragStart = { pick(it) }) { change, _ -> change.consume(); pick(change.position) } },
                ) {
                    val side = size.width / MAP_WEEKS - gap.toPx()
                    val round = CornerRadius(3.5.dp.toPx())
                    fun corner(i: Int) = Offset(i / 7 * px, i % 7 * px)
                    repeat(MAP_WEEKS * 7) { i ->
                        val fill = fills.getOrNull(i)
                        if (fill == null && open.getOrElse(i) { false }) {
                            val w = 1.5.dp.toPx()
                            drawRoundRect(line, corner(i) + Offset(w / 2, w / 2), Size(side - w, side - w), round, Stroke(w))
                            return@repeat
                        }
                        val t = if (fill == null) 1f else (grow * 1.6f - i / 7 / MAP_WEEKS.toFloat() * 0.6f).coerceIn(0f, 1f)
                        val inset = side * (1 - t) / 2
                        drawRoundRect(fill ?: none, corner(i) + Offset(inset, inset), Size(side - inset * 2, side - inset * 2), round, alpha = if (i > total) 0.45f else 1f)
                    }
                    val out = 2.dp.toPx()
                    drawRoundRect(ring, corner(at) - Offset(out, out), Size(side + out * 2, side + out * 2), CornerRadius(5.dp.toPx()), Stroke(out))
                }
            }
        }
    }
}

/** The top of a map's card: what it shows, and the day picked with its number. */
@Composable
internal fun MapHeader(icon: ImageVector, tint: Color, title: String, under: String, number: String, date: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TileIcon(icon, tint, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = NoopType.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Caption(under)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            ValueUnit(number, size = 24f)
            Caption(date)
        }
    }
}

/** Red, amber and green with the tones each one goes through, and how many days fell in it. */
@Composable
private fun ToneLegend(scores: Collection<Double>) {
    val high = scores.count { it >= 67 }
    val low = scores.count { it < 34 }
    val mid = scores.size - high - low
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            Triple(0..33, low, uiString(if (low == 1) R.string.tuup_map_one_low else R.string.tuup_tr_low_days, low)),
            Triple(34..66, mid, uiString(if (mid == 1) R.string.tuup_map_one_mid else R.string.tuup_tr_mid_days, mid)),
            Triple(67..100, high, uiString(if (high == 1) R.string.tuup_map_one_high else R.string.tuup_tr_high_days, high)),
        ).forEach { (r, _, text) ->
            Column(Modifier.weight(1f)) {
                val tones = List(5) { recoveryTone(r.first + (r.last - r.first) * it / 4.0) }
                Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(tones)))
                Spacer(Modifier.height(6.dp))
                Caption(uiString(R.string.tuup_map_range, r.first, r.last))
                Caption(text, color = Palette.textPrimary, bold = true)
            }
        }
    }
}

/** Recovery on every day of the last months. A button turns it into [month], this month with its numbers. */
@Composable
internal fun RecoveryMapCard(recovery: Map<String, Double>, today: LocalDate, month: @Composable () -> Unit) {
    val known = remember(recovery, today) { recovery.filterKeys { it <= today.toString() }.toSortedMap() }
    // Coloured and counted by the whole number on screen, so a 34 is never red.
    val start = remember(known, today) { mapStart(known.keys.firstOrNull()?.let(LocalDate::parse), today) }
    val shown = remember(known, start) { known.filterKeys { it >= start.toString() }.mapValues { it.value.roundToInt().toDouble() } }
    // Until a day is touched the newest score is on show, so a morning without one yet is not a dash.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var numbers by rememberSaveable { mutableStateOf(false) }
    val day = (picked ?: shown.keys.lastOrNull())?.let(LocalDate::parse)?.takeIf { it in start..today } ?: today
    val score = shown[day.toString()]
    val number = score?.roundToInt()?.toString() ?: "\u2013"
    val date = if (day == today) uiString(R.string.tuup_map_today) else weekdayAndDay(day)
    NoopCard {
        Column {
            MapHeader(
                TuupIcons.Shield, Palette.accent, uiString(R.string.today_metric_charge),
                when {
                    shown.isEmpty() -> uiString(R.string.tuup_map_start)
                    score == null -> uiString(R.string.tuup_map_none)
                    shown.size == 1 -> uiString(R.string.tuup_map_one_night)
                    shown.size < 7 -> uiString(R.string.tuup_map_nights, shown.size)
                    else -> uiString(R.string.tuup_map_average, shown.values.average().roundToInt(), shown.size)
                },
                number, date,
            )
            Spacer(Modifier.height(12.dp))
            if (numbers) month() else {
                DayMap(start, today, day, uiString(R.string.today_metric_charge), "$date, $number", remember(shown) { { d: LocalDate -> shown[d.toString()]?.let(::recoveryTone) } }, { picked = it.toString() })
                Spacer(Modifier.height(12.dp))
                ToneLegend(shown.values)
            }
            Box(
                Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset)
                    .clickable(role = Role.Button) { numbers = !numbers }.padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (numbers) uiString(R.string.tuup_map_back) else uiString(R.string.tuup_map_numbers, monthName(YearMonth.from(today))),
                    style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

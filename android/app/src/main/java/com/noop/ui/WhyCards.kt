package com.noop.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.Baselines
import com.noop.analytics.RestScorer
import com.noop.analytics.ScoreReasons
import com.noop.analytics.ScoreReasons.RecoveryInput
import com.noop.analytics.ScoreReasons.SleepInput
import com.noop.data.WorkoutRow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// "Why this number": the card under each score that lists what it was made of. The points come from
// ScoreReasons and always add up to the number above; these pieces only draw them.

private val RestOfDay = Color(0xFF9A6A52)

private fun signed(n: Int): String = if (n > 0) "+$n" else if (n < 0) "\u2212${-n}" else "0"

@Composable
private fun WhyCard(score: String, side: String, content: @Composable ColumnScope.() -> Unit) = NoopCard {
    Column(Modifier.fillMaxWidth()) {
        CardHead(uiString(R.string.tuup_wy_title, score)) { Note(side) }
        content()
    }
}

/** Name over its value, the shared left half of every row. */
@Composable
private fun RowScope.NameValue(name: String, value: String?, color: Color = Palette.textPrimary, bold: Boolean = false, share: Float = 1f) {
    Column(Modifier.weight(share)) {
        Text(name, style = if (bold) NoopType.headline else NoopType.body, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) Note(value)
    }
}

/** A line inside an opened row. */
@Composable
private fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Note(name, Modifier.weight(1f))
    Text(value, style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
}

/** A row that opens to its details; [read] is what a screen reader says for it. */
@Composable
private fun OpenRow(open: Boolean, onToggle: () -> Unit, read: String, indent: Dp, row: @Composable RowScope.() -> Unit, details: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle).heightIn(min = 56.dp).semantics(mergeDescendants = true) { contentDescription = read },
            verticalAlignment = Alignment.CenterVertically, content = row,
        )
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(start = indent, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp), content = details)
        }
    }
}

// MARK: - Recovery

private class InputLook(val icon: ImageVector, val name: Int, val key: String)

private fun lookOf(input: RecoveryInput) = when (input) {
    RecoveryInput.HRV -> InputLook(Icons.Outlined.MonitorHeart, R.string.tuup_hrv, "hrv")
    RecoveryInput.RESTING -> InputLook(Icons.Filled.Favorite, R.string.tuup_resting, "rhr")
    RecoveryInput.SLEEP -> InputLook(Icons.Outlined.Bedtime, R.string.nav_sleep, "rest")
    RecoveryInput.BREATH -> InputLook(TuupIcons.Breath, R.string.today_metric_respiratory, "resp")
    RecoveryInput.SKIN -> InputLook(TuupIcons.Thermo, R.string.tuup_skin, "skin")
}

private fun figure(input: RecoveryInput, v: Double): String = when (input) {
    RecoveryInput.HRV -> "${v.roundToInt()} ms"
    RecoveryInput.RESTING -> "${v.roundToInt()} bpm"
    RecoveryInput.SLEEP -> "${v.roundToInt()}"
    RecoveryInput.BREATH -> "${oneDecimal(v)} rpm"
    RecoveryInput.SKIN -> (if (abs(v) < 0.05) oneDecimal(0.0) else String.format(Locale.getDefault(), "%+.1f", v)) + " \u00b0C"
}

private fun verdict(p: ScoreReasons.RecoveryPart): String {
    val points = p.points ?: 0
    val over = (p.value ?: 0.0) > (p.usual ?: 0.0)
    val where = when {
        points == 0 -> uiString(if (p.input == RecoveryInput.SLEEP) R.string.tuup_wy_night_near else R.string.tuup_wy_near)
        p.input == RecoveryInput.SLEEP -> uiString(if (over) R.string.tuup_wy_night_above else R.string.tuup_wy_night_below)
        p.input == RecoveryInput.SKIN -> uiString(if (over) R.string.tuup_wy_warmer else R.string.tuup_wy_cooler)
        else -> uiString(if (over) R.string.tuup_wy_above else R.string.tuup_wy_below)
    }
    return if (points == 0) where else uiString(if (points > 0) R.string.tuup_wy_helped else R.string.tuup_wy_hurt, where)
}

private val NameWidth = 1f
private val TrackWidth = 1.05f

/** One step of the climb: the stretch between two scores on a scale shared by every row of the card. */
@Composable
private fun RowScope.Step(from: Int, to: Int, scale: IntRange, color: Color, order: Int) {
    val t = rememberReveal(450, 120 + order * 130)
    val track = Palette.surfaceInset
    Canvas(Modifier.weight(TrackWidth).height(10.dp).clearAndSetSemantics {}) {
        val r = CornerRadius(3.dp.toPx())
        fun x(v: Int) = size.width * (v - scale.first) / (scale.last - scale.first)
        drawRoundRect(track, cornerRadius = r)
        if (from == to) drawRoundRect(color, Offset(x(from) - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height), r)
        else {
            // A single point still shows, growing the way the score moved.
            val w = abs(x(to) - x(from)).coerceAtLeast(4.dp.toPx()) * t
            drawRoundRect(color, Offset(if (to > from) x(from) else x(from) - w, 0f), Size(w, size.height), r)
        }
    }
}

@Composable
private fun EndRow(name: String, sub: String?, score: Int, scale: IntRange, color: Color, order: Int) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
) {
    Spacer(Modifier.width(28.dp))
    NameValue(name, sub, bold = true, share = NameWidth)
    Spacer(Modifier.width(10.dp))
    Step(scale.first, score, scale, color, order)
    PointsText("$score", Palette.textPrimary)
}

@Composable
private fun PointsText(text: String, color: Color) =
    Text(text, style = NoopType.number(18f), color = color, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(46.dp))

/** From a usual night to tonight's Recovery, one input at a time. [hidden] are inputs this strap never gives. */
@Composable
internal fun RecoveryWhyCard(why: ScoreReasons.Recovery, hidden: Set<RecoveryInput>, onOpenMetric: (String) -> Unit) {
    val parts = why.parts.filter { it.points != null || it.input !in hidden }
    val known = parts.count { it.points != null }
    var open by remember(why) { mutableStateOf<RecoveryInput?>(null) }
    val stops = parts.runningFold(why.start) { at, p -> at + (p.points ?: 0) }
    val scale = (stops.min() - 8).coerceAtLeast(0)..(stops.max() + 8).coerceAtMost(100)
    WhyCard("${why.total}", if (known < parts.size) uiString(R.string.tuup_wy_measured, known, parts.size) else uiString(R.string.tuup_wy_tap)) {
        Spacer(Modifier.height(6.dp))
        EndRow(uiString(R.string.tuup_wy_start), uiString(R.string.tuup_wy_start_sub), why.start, scale, Palette.textTertiary, 0)
        parts.forEachIndexed { i, p ->
            RowLine()
            val look = lookOf(p.input)
            val name = uiString(look.name)
            if (p.points == null || p.value == null || p.usual == null || p.weight == null) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(look.icon, null, tint = Palette.textTertiary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(name, style = NoopType.body, color = Palette.textSecondary, maxLines = 1, modifier = Modifier.weight(1f))
                    Note(uiString(R.string.tuup_wy_out))
                }
                return@forEachIndexed
            }
            val color = if (p.points > 0) Palette.chargeColor else if (p.points < 0) Palette.statusWarning else Palette.textSecondary
            OpenRow(
                open == p.input, { open = if (open == p.input) null else p.input },
                uiString(R.string.tuup_wy_points_read, "$name, ${figure(p.input, p.value)}", signed(p.points)), 28.dp,
                row = {
                    Icon(look.icon, null, tint = Palette.textSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    NameValue(name, figure(p.input, p.value), share = NameWidth)
                    Spacer(Modifier.width(10.dp))
                    Step(stops[i], stops[i + 1], scale, color, i + 1)
                    PointsText(signed(p.points), color)
                },
            ) {
                Fact(uiString(if (p.input == RecoveryInput.SLEEP) R.string.tuup_wy_good_night else R.string.tuup_wy_start), figure(p.input, p.usual))
                Fact(uiString(R.string.tuup_wy_weight), "${(p.weight * 100).roundToInt()}%")
                Text(verdict(p), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = color)
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpenMetric(look.key) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Note(uiString(R.string.tuup_wy_history), Modifier.weight(1f))
                    Chevron()
                }
            }
        }
        RowLine()
        EndRow(uiString(R.string.tuup_wy_total), null, why.total, scale, Palette.recoveryColor(why.total.toDouble()), parts.size + 1)
    }
}

/** The first nights: how many are in, and what changes once there are [need]. */
@Composable
internal fun LearningCard(nights: Int, need: Int = Baselines.minNightsRecovery, note: String = uiString(R.string.tuup_cal_recovery)) {
    val left = (need - nights).coerceAtLeast(1)
    NoopCard {
        Column(Modifier.fillMaxWidth()) {
            CardHead(uiString(R.string.tuup_cal_title)) {
                Note(if (left == 1) uiString(R.string.tuup_wy_nights_left_one) else uiString(R.string.tuup_wy_nights_left_many, left))
            }
            Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(if (need > 7) 3.dp else 6.dp)) {
                repeat(need) { i ->
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(if (i < nights) Palette.chargeColor else Palette.surfaceInset))
                }
            }
            Note(note)
        }
    }
}

// MARK: - Effort

/** Where the day's Effort came from: by hour, then by moment or by heart zone. */
@Composable
internal fun EffortWhyCard(load: ScoreReasons.Load, workouts: List<WorkoutRow>, shown: Double, unit: Double, number: (Double) -> String, onOpenWorkout: (WorkoutRow) -> Unit) {
    var byZone by remember { mutableStateOf(false) }
    val strongest = load.spans.indices.maxByOrNull { load.spans[it] }
    fun spanColor(i: Int?) = when (i) { null -> RestOfDay; strongest -> Palette.effortColor; else -> Palette.metricAmber }
    WhyCard(number(shown), uiString(R.string.tuup_wy_per_hour)) {
        Spacer(Modifier.height(14.dp))
        HourBars(load, load.hourSpan.map { spanColor(it) })
        AxisLabels(listOf("0h", "6h", "12h", "18h", "24h"), Modifier.padding(top = 7.dp))
        SegmentedPillControl(
            listOf(false, true), byZone, { uiString(if (it) R.string.tuup_zones else R.string.tuup_wy_moments) }, { byZone = it },
            Modifier.padding(top = 14.dp, bottom = 6.dp), adaptsToAvailableWidth = true,
        )
        if (!byZone) {
            val points = ScoreReasons.points(load.spans + load.rest, load.total, shown, unit)
            val top = points.max()
            workouts.forEachIndexed { i, w ->
                val minutes = ((w.durationS ?: (w.endTs - w.startTs).toDouble()) / 60).roundToInt()
                PointsBar(WorkoutEditing.displaySport(w.sport), "$minutes min", points[i], top, spanColor(i), number, { onOpenWorkout(w) }) {
                    TileIcon(sportIcon(w.sport), spanColor(i), size = 28.dp)
                }
                RowLine()
            }
            PointsBar(uiString(R.string.tuup_wy_rest_day), uiString(R.string.tuup_wy_rest_day_sub), points.last(), top, RestOfDay, number) {
                TileIcon(Icons.Outlined.Home, RestOfDay, size = 28.dp)
            }
        } else {
            val points = ScoreReasons.points(load.zones, load.total, shown, unit)
            val top = points.max()
            val colors = listOf(Palette.textTertiary, Palette.zone1, Palette.zone2, Palette.zone3, Palette.zone4, Palette.zone5)
            val names = listOf(R.string.tuup_wy_below_zone, R.string.tuup_zone_1, R.string.tuup_zone_2, R.string.tuup_zone_3, R.string.tuup_zone_4, R.string.tuup_zone_5)
            for (z in 5 downTo 0) {
                val m = load.zoneMinutes[z]
                PointsBar(uiString(names[z]), if (m >= 60) spanText(m) else "${m.roundToInt()} min", points[z], top, colors[z], number) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(colors[z]), contentAlignment = Alignment.Center) {
                        Text(if (z == 0) "\u2013" else "$z", style = NoopType.captionNumber.copy(fontWeight = FontWeight.Bold), color = Color(0xFF0B0C0F))
                    }
                }
                if (z > 0) RowLine()
            }
        }
        val guessed = load.estimated / load.total * shown
        if (guessed >= unit / 2) {
            RowLine()
            FigureRow(uiString(R.string.tuup_wy_unread), null, number(guessed))
        }
        RowLine()
        FigureRow(uiString(if (load.peakBrief) R.string.tuup_wy_peak_brief else R.string.tuup_wy_peak), clockOf(load.peak.ts), "${load.peak.bpm}")
    }
}

/** A quiet line under the points: what it is, when, and the figure. */
@Composable
private fun FigureRow(name: String, sub: String?, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
) {
    Note(name, Modifier.weight(1f))
    sub?.let { Note(it); Spacer(Modifier.width(12.dp)) }
    Text(value, style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary)
}

/** Twenty-four columns, one for each hour. */
@Composable
private fun HourBars(load: ScoreReasons.Load, colors: List<Color>) {
    val t = rememberReveal(800)
    val empty = Palette.surfaceInset
    val top = load.hours.maxOf { it.first + it.second }.coerceAtLeast(1e-9)
    Canvas(Modifier.fillMaxWidth().height(80.dp).clearAndSetSemantics {}) {
        val gap = 3.dp.toPx()
        val w = (size.width - gap * 23) / 24
        val least = 3.dp.toPx()
        val r = CornerRadius(2.dp.toPx())
        load.hours.forEachIndexed { h, (real, est) ->
            val x = h * (w + gap)
            if (real + est <= 0) return@forEachIndexed drawRoundRect(empty, Offset(x, size.height - least), Size(w, least), r)
            val tall = (size.height * ((real + est) / top)).toFloat().coerceAtLeast(least) * t
            drawRoundRect(colors[h], Offset(x, size.height - tall), Size(w, tall), r)
        }
    }
}

@Composable
private fun PointsBar(name: String, sub: String, points: Double, top: Double, color: Color, number: (Double) -> String, onClick: (() -> Unit)? = null, head: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 56.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
) {
    head()
    Spacer(Modifier.width(10.dp))
    NameValue(name, sub, share = 1.15f)
    Spacer(Modifier.width(10.dp))
    if (points > 0) FillBar((points / top.coerceAtLeast(1e-9)).toFloat(), color, Modifier.weight(1f), height = 10.dp)
    else FillBar(0f, color, Modifier.weight(1f), height = 10.dp)
    PointsText(number(points), Palette.textPrimary)
}

// MARK: - Sleep

/** The night's hundred points in their four parts, each with what it still lacked. */
@Composable
internal fun SleepWhyCard(why: ScoreReasons.Sleep) {
    var open by remember(why) { mutableStateOf<SleepInput?>(null) }
    val colors = listOf(Palette.sleepLight, Palette.metricCyan, Palette.sleepREM, Palette.metricAmber)
    val t = rememberReveal(900)
    WhyCard("${why.total}", uiString(R.string.tuup_wy_of_100)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 12.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            why.parts.forEachIndexed { i, p ->
                Box(Modifier.weight(p.max.toFloat()).height(14.dp).clip(RoundedCornerShape(4.dp)).background(Palette.surfaceInset)) {
                    Box(Modifier.fillMaxWidth(p.points.toFloat() / p.max * t).height(14.dp).background(colors[i]))
                }
            }
        }
        why.parts.forEachIndexed { i, p ->
            RowLine()
            val name = uiString(
                when (p.input) {
                    SleepInput.DURATION -> R.string.tuup_wy_duration
                    SleepInput.EFFICIENCY -> R.string.tuup_wy_efficiency
                    SleepInput.RESTORATIVE -> R.string.tuup_wy_restorative
                    SleepInput.REGULARITY -> R.string.tuup_wy_regularity
                },
            )
            val sub = when (p.input) {
                SleepInput.DURATION -> uiString(R.string.tuup_wy_duration_sub, spanText(why.asleepMin), spanText(why.needMin))
                SleepInput.EFFICIENCY -> uiString(R.string.tuup_wy_efficiency_sub, (why.efficiency * 100).roundToInt())
                SleepInput.RESTORATIVE -> uiString(R.string.tuup_wy_restorative_sub, spanText(why.restorativeMin))
                SleepInput.REGULARITY -> why.regularity?.let { uiString(R.string.tuup_wy_regularity_sub, (it * 100).roundToInt()) } ?: uiString(R.string.tuup_wy_regularity_wait)
            }
            val outOf = uiString(R.string.tuup_wy_of, p.max)
            OpenRow(
                open == p.input, { open = if (open == p.input) null else p.input }, uiString(R.string.tuup_wy_points_read, "$name, $sub", "${p.points} $outOf"), 22.dp,
                row = {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(colors[i]))
                    Spacer(Modifier.width(12.dp))
                    NameValue(name, sub)
                    ValueUnit("${p.points}", outOf, 21f)
                },
            ) {
                when (p.input) {
                    SleepInput.DURATION -> if (why.needMin - why.asleepMin >= 1) Fact(uiString(R.string.tuup_wy_short), spanText(why.needMin - why.asleepMin))
                    SleepInput.EFFICIENCY -> if (why.efficiency > 0) Fact(uiString(R.string.tuup_wy_awake), "${(why.asleepMin / why.efficiency - why.asleepMin).roundToInt().coerceAtLeast(0)} min")
                    SleepInput.RESTORATIVE -> {
                        Fact(uiString(R.string.tuup_wy_full_at), spanText(why.restorativeGoalMin))
                        if (why.deepShort) Fact(uiString(R.string.tuup_wy_deep_short), uiString(R.string.tuup_wy_deep_goal, (RestScorer.deepShareTarget * 100).roundToInt()))
                    }
                    SleepInput.REGULARITY -> if (why.regularity == null) Note(uiString(R.string.tuup_wy_half))
                }
                Fact(uiString(R.string.tuup_wy_missing), "${p.max - p.points}")
            }
        }
    }
}

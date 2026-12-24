package com.noop.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.HrZoneSet
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// Learn: what each figure in the app means, what is good and what moves it. Opened from Settings. Every page
// has the same order: a moving picture, what it is, the ranges, what helps and what gets in the way, one tip.

/** The pages, in the order the list shows them. */
internal enum class Learn(@StringRes val title: Int, @StringRes val asks: Int, @StringRes val what: Int, @StringRes val tip: Int) {
    RECOVERY(R.string.tuup_le_recovery, R.string.tuup_le_recovery_q, R.string.tuup_le_recovery_what, R.string.tuup_le_recovery_tip),
    EFFORT(R.string.tuup_le_effort, R.string.tuup_le_effort_q, R.string.tuup_le_effort_what, R.string.tuup_le_effort_tip),
    STRESS(R.string.tuup_le_stress, R.string.tuup_le_stress_q, R.string.tuup_le_stress_what, R.string.tuup_le_stress_tip),
    ENERGY(R.string.tuup_le_energy, R.string.tuup_le_energy_q, R.string.tuup_le_energy_what, R.string.tuup_le_energy_tip),
    STAGES(R.string.tuup_le_stages, R.string.tuup_le_stages_q, R.string.tuup_le_stages_what, R.string.tuup_le_stages_tip),
    SLEEP(R.string.tuup_le_sleep, R.string.tuup_le_sleep_q, R.string.tuup_le_sleep_what, R.string.tuup_le_sleep_tip),
    ZONES(R.string.tuup_le_zones, R.string.tuup_le_zones_q, R.string.tuup_le_zones_what, R.string.tuup_le_zones_tip),
    HRV(R.string.tuup_le_hrv, R.string.tuup_le_hrv_q, R.string.tuup_le_hrv_what, R.string.tuup_le_hrv_tip),
    RESTING(R.string.tuup_le_resting, R.string.tuup_le_resting_q, R.string.tuup_le_resting_what, R.string.tuup_le_resting_tip),
    STRONG(R.string.tuup_le_strong, R.string.tuup_le_strong_q, R.string.tuup_le_strong_what, R.string.tuup_le_strong_tip),
    AGE(R.string.tuup_le_age, R.string.tuup_le_age_q, R.string.tuup_le_age_what, R.string.tuup_le_age_tip),
    BODY(R.string.tuup_le_body, R.string.tuup_le_body_q, R.string.tuup_le_body_what, R.string.tuup_le_body_tip),
    ;

    val icon: ImageVector
        get() = when (this) {
            RECOVERY -> TuupIcons.Shield
            EFFORT -> TuupIcons.Flame
            STRESS -> TuupIcons.Pulse
            ENERGY -> Icons.Outlined.Bolt
            STAGES -> Icons.Outlined.Bedtime
            SLEEP -> Icons.Outlined.Schedule
            ZONES -> TuupIcons.Rings
            HRV -> TuupIcons.Rise
            RESTING -> Icons.Outlined.FavoriteBorder
            STRONG -> TuupIcons.Trophy
            AGE -> Icons.Outlined.Person
            BODY -> TuupIcons.Breath
        }

    val tint: Color
        get() = when (this) {
            RECOVERY -> Palette.chargeColor
            EFFORT, STRONG -> Palette.effortColor
            STRESS, ENERGY -> Palette.statusWarning
            STAGES -> Palette.sleepREM
            SLEEP -> Palette.restColor
            ZONES, RESTING -> Palette.metricRose
            HRV, BODY -> Palette.metricCyan
            AGE -> Palette.chargeColor
        }
}

private val groups = listOf(
    R.string.tuup_le_group_day to listOf(Learn.RECOVERY, Learn.EFFORT, Learn.STRESS, Learn.ENERGY),
    R.string.tuup_le_group_sleep to listOf(Learn.STAGES, Learn.SLEEP),
    R.string.tuup_le_group_heart to listOf(Learn.ZONES, Learn.HRV, Learn.RESTING, Learn.STRONG),
    R.string.tuup_le_group_body to listOf(Learn.AGE, Learn.BODY),
)

@Composable
internal fun LearnScreen(onOpen: (Learn) -> Unit, onBack: () -> Unit) = TrendsPage(uiString(R.string.tuup_le_title), "", onBack) {
    groups.forEach { (name, pages) ->
        Text(uiString(name), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.padding(top = 10.dp))
        pages.chunked(2).forEach { pair ->
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                pair.forEach { p ->
                    TapCard({ onOpen(p) }, Modifier.weight(1f).fillMaxHeight()) {
                        TileIcon(p.icon, p.tint, size = 40.dp)
                        Text(uiString(p.title), style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.padding(top = 12.dp))
                        Text(uiString(p.asks), style = NoopType.subhead, color = Palette.textSecondary, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun LearnPageScreen(page: Learn, onBack: () -> Unit) = TrendsPage(uiString(page.title), "", onBack) {
    val context = LocalContext.current
    when (page) {
        Learn.ZONES -> {
            val profile = remember { ProfileStore.from(context) }
            ZoneLadder(profile.hrZoneSet)
        }
        Learn.STAGES -> StageCards()
        else -> {
            val ranges = rangesOf(page, UnitPrefs.effortScale(context))
            RangeDial(page, ranges)
        }
    }
    if (page == Learn.HRV) UnevenBeats()
    if (page == Learn.SLEEP) NightMix()
    TwoLists(page)
    NoopCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileIcon(Icons.Outlined.Lightbulb, page.tint, size = 40.dp)
            Spacer(Modifier.width(14.dp))
            Text(uiString(page.tip), style = NoopType.body, color = Palette.textPrimary)
        }
    }
}

@Composable
private fun What(page: Learn) {
    Text(uiString(page.what), style = NoopType.body, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}

// MARK: - Ranges

/** One stretch of a figure: how it is written, what it is called, what it means. [end] is where it stops on the dial. */
private class Range(val text: String, @StringRes val word: Int, @StringRes val means: Int, val color: Color, val end: Float)

private fun rangesOf(page: Learn, scale: EffortScale): List<Range> {
    val good = Palette.chargeColor
    val fair = Palette.statusWarning
    val high = Palette.effortColor
    val bad = Palette.statusCritical
    val cool = Palette.metricCyan
    fun dash(a: Int, b: Int) = "$a \u2013 $b"
    return when (page) {
        Learn.RECOVERY -> listOf(
            Range(dash(0, 33), R.string.tuup_le_r1, R.string.tuup_le_recovery_1, bad, 0.34f),
            Range(dash(34, 66), R.string.tuup_le_r2, R.string.tuup_le_recovery_2, fair, 0.67f),
            Range(dash(67, 100), R.string.tuup_le_r3, R.string.tuup_le_recovery_3, good, 1f),
        )
        Learn.EFFORT -> {
            // Written on whichever scale the app is set to.
            val cuts = if (scale == EffortScale.WHOOP) listOf(0, 10, 14, 18, 21) else listOf(0, 48, 67, 86, 100)
            val top = cuts.last().toFloat()
            fun r(i: Int) = dash(cuts[i], if (i == 3) cuts[4] else cuts[i + 1] - 1)
            listOf(
                Range(r(0), R.string.tuup_le_light, R.string.tuup_le_effort_1, cool, cuts[1] / top),
                Range(r(1), R.string.tuup_le_moderate, R.string.tuup_le_effort_2, good, cuts[2] / top),
                Range(r(2), R.string.tuup_le_strong_word, R.string.tuup_le_effort_3, fair, cuts[3] / top),
                Range(r(3), R.string.tuup_le_maximum, R.string.tuup_le_effort_4, high, 1f),
            )
        }
        Learn.STRESS -> listOf(
            Range(dash(0, 1), R.string.tuup_le_calm, R.string.tuup_le_stress_1, good, 1 / 3f),
            Range(dash(1, 2), R.string.tuup_le_moderate, R.string.tuup_le_stress_2, fair, 2 / 3f),
            Range(dash(2, 3), R.string.tuup_le_high, R.string.tuup_le_stress_3, high, 1f),
        )
        Learn.ENERGY -> listOf(
            Range(dash(0, 29), R.string.tuup_le_low, R.string.tuup_le_energy_1, high, 0.30f),
            Range(dash(30, 69), R.string.tuup_le_half, R.string.tuup_le_energy_2, fair, 0.70f),
            Range(dash(70, 100), R.string.tuup_le_full, R.string.tuup_le_energy_3, good, 1f),
        )
        Learn.SLEEP -> listOf(
            Range("< 7 h", R.string.tuup_le_short, R.string.tuup_le_sleep_1, high, 0.45f),
            Range("7 \u2013 9 h", R.string.tuup_le_good, R.string.tuup_le_sleep_2, good, 0.80f),
            Range("> 9 h", R.string.tuup_le_long, R.string.tuup_le_sleep_3, cool, 1f),
        )
        Learn.HRV -> listOf(
            Range("\u2193", R.string.tuup_le_below, R.string.tuup_le_hrv_1, fair, 0.33f),
            Range("=", R.string.tuup_le_usual, R.string.tuup_le_hrv_2, good, 0.67f),
            Range("\u2191", R.string.tuup_le_above, R.string.tuup_le_hrv_3, cool, 1f),
        )
        Learn.RESTING -> listOf(
            Range("< 60", R.string.tuup_le_low_heart, R.string.tuup_le_resting_1, cool, 0.33f),
            Range(dash(60, 100), R.string.tuup_le_normal, R.string.tuup_le_resting_2, good, 0.78f),
            Range("> 100", R.string.tuup_le_high_heart, R.string.tuup_le_resting_3, high, 1f),
        )
        Learn.STRONG -> listOf(
            Range(dash(0, 74), R.string.tuup_le_little, R.string.tuup_le_strong_1, high, 0.30f),
            Range(dash(75, 149), R.string.tuup_le_nearly, R.string.tuup_le_strong_2, fair, 0.62f),
            Range("150 +", R.string.tuup_le_goal, R.string.tuup_le_strong_3, good, 1f),
        )
        Learn.AGE -> listOf(
            Range("\u2212", R.string.tuup_le_younger, R.string.tuup_le_age_1, good, 0.40f),
            Range("=", R.string.tuup_le_same, R.string.tuup_le_age_2, cool, 0.60f),
            Range("+", R.string.tuup_le_older, R.string.tuup_le_age_3, fair, 1f),
        )
        else -> listOf(
            Range("=", R.string.tuup_le_as_usual, R.string.tuup_le_body_1, good, 0.45f),
            Range("1", R.string.tuup_le_one_night, R.string.tuup_le_body_2, fair, 0.75f),
            Range("3 +", R.string.tuup_le_many_nights, R.string.tuup_le_body_3, high, 1f),
        )
    }
}

/** Walks through [count] rows on its own until one is tapped; starts on [first]. */
@Composable
private fun rememberTour(count: Int, first: Int = 0, ms: Long = 2600): Pair<Int, (Int) -> Unit> {
    var at by remember { mutableIntStateOf(first) }
    var held by remember { mutableStateOf(false) }
    val still = rememberPoseStill()
    LaunchedEffect(held, still) {
        while (!held && !still) { delay(ms); at = (at + 1) % count }
    }
    return at to { i -> held = true; at = i }
}

/** The dial goes through the ranges, one after another; the row it is on lights up. */
@Composable
private fun RangeDial(page: Learn, ranges: List<Range>) {
    val (at, pick) = rememberTour(ranges.size)
    val from = if (at == 0) 0f else ranges[at - 1].end
    val spot by animateFloatAsState((from + ranges[at].end) / 2f, tween(900, easing = FastOutSlowInEasing), label = "spot")
    val tint by animateColorAsState(ranges[at].color, tween(600), label = "tint")
    NoopCard {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // The dial is open at the bottom, so its box is cut short there.
            Box(Modifier.width(212.dp).height(188.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
                Canvas(Modifier.size(212.dp).clearAndSetSemantics {}) {
                    dial(ranges.map { DialPart(it.color, it.end) }, spot, tint, size.width / 2 - 9.dp.toPx(), 9.dp.toPx())
                }
                Box(Modifier.size(212.dp), contentAlignment = Alignment.Center) {
                    Icon(page.icon, null, tint = tint, modifier = Modifier.offset(y = (-48).dp).size(24.dp))
                    Text(ranges[at].text, Modifier.offset(y = (-6).dp), style = fixedNumber(34.dp), color = Palette.textPrimary, maxLines = 1, softWrap = false)
                    Text(uiString(ranges[at].word), Modifier.offset(y = 28.dp).width(150.dp), style = fixedNumber(15.dp), color = tint, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(10.dp))
            What(page)
        }
    }
    NoopCard(padding = 0.dp) {
        Column(Modifier.padding(vertical = 6.dp)) {
            ranges.forEachIndexed { i, r ->
                PickRow(i == at, r.color, { pick(i) }) {
                    Text(r.text, style = NoopType.number(17f), color = r.color, maxLines = 1, softWrap = false, modifier = Modifier.width(84.dp))
                    Column(Modifier.weight(1f)) {
                        Text(uiString(r.word), style = NoopType.headline, color = Palette.textPrimary)
                        Text(uiString(r.means), style = NoopType.subhead, color = Palette.textSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickRow(on: Boolean, color: Color, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val lit by animateFloatAsState(if (on) 0.14f else 0f, tween(400), label = "row")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = lit))
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

// MARK: - Heart zones

/** The Live dial at the middle of each zone in turn, with this person's own limits beside it. */
@Composable
private fun ZoneLadder(zones: HrZoneSet) {
    val (at, pick) = rememberTour(5, ms = 4200)
    val z = zones.zones[at]
    val middle = ((z.lower + z.upper) / 2).roundToInt()
    NoopCard {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HeartDial(middle, z.number, zones)
            What(Learn.ZONES)
        }
    }
    val feels = listOf(R.string.tuup_le_z1_feel, R.string.tuup_le_z2_feel, R.string.tuup_le_z3_feel, R.string.tuup_le_z4_feel, R.string.tuup_le_z5_feel)
    val good = listOf(R.string.tuup_le_z1_for, R.string.tuup_le_z2_for, R.string.tuup_le_z3_for, R.string.tuup_le_z4_for, R.string.tuup_le_z5_for)
    NoopCard(padding = 0.dp) {
        Column(Modifier.padding(vertical = 6.dp)) {
            zones.zones.asReversed().forEach { row ->
                val i = row.number - 1
                val color = Palette.hrZoneColor(row.number)
                PickRow(i == at, color, { pick(i) }) {
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(color), contentAlignment = Alignment.Center) {
                        Text("${row.number}", style = NoopType.number(16f, FontWeight.Bold), color = if (Palette.isLight) Color.White else Color(0xFF0B0C0F))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(zoneWord(row.number), style = NoopType.headline, color = Palette.textPrimary)
                        Text(uiString(feels[i]), style = NoopType.subhead, color = Palette.textSecondary)
                        Text(uiString(good[i]), style = NoopType.subhead, color = color)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val top = if (row.number == 5) row.upper.roundToInt() else row.upper.roundToInt() - 1
                        Text("${row.lower.roundToInt()} \u2013 $top", style = NoopType.number(16f), color = Palette.textPrimary, maxLines = 1)
                        Caption("bpm")
                    }
                }
            }
        }
    }
}

// MARK: - Sleep stages

private class Stage(@StringRes val name: Int, @StringRes val share: Int, @StringRes val does: Int, @StringRes val good: Int, val color: Color, val level: Int)

/** An example night: stage index and how long it lasts, in minutes. */
private val exampleNight = listOf(
    0 to 8, 1 to 22, 2 to 38, 1 to 16, 3 to 10, 1 to 34, 2 to 28, 1 to 18, 3 to 22, 0 to 4, 1 to 44, 2 to 12, 1 to 26, 3 to 34, 1 to 40, 3 to 44, 1 to 20,
)

@Composable
private fun StageCards() {
    val stages = listOf(
        Stage(R.string.tuup_le_awake, R.string.tuup_le_awake_share, R.string.tuup_le_awake_does, R.string.tuup_le_awake_good, Palette.sleepAwake, 0),
        Stage(R.string.tuup_le_rem, R.string.tuup_le_rem_share, R.string.tuup_le_rem_does, R.string.tuup_le_rem_good, Palette.sleepREM, 1),
        Stage(R.string.tuup_le_light_sleep, R.string.tuup_le_light_share, R.string.tuup_le_light_does, R.string.tuup_le_light_good, Palette.sleepLight, 2),
        Stage(R.string.tuup_le_deep, R.string.tuup_le_deep_share, R.string.tuup_le_deep_does, R.string.tuup_le_deep_good, Palette.sleepDeep, 3),
    )
    val order = listOf(0, 2, 3, 1) // exampleNight's numbers, in the order of [stages]
    val (at, pick) = rememberTour(4, first = 1, ms = 3400)
    val t = rememberReveal(1500)
    val lights = stages.indices.map { i -> animateFloatAsState(if (i == at) 1f else 0.28f, tween(500), label = "stage$i").value }
    NoopCard {
        Column {
            val rail = Palette.hairlineStrong
            Canvas(Modifier.fillMaxWidth().height(124.dp).clearAndSetSemantics {}) {
                val total = exampleNight.sumOf { it.second }.toFloat()
                val row = size.height / 4
                val bar = 16.dp.toPx()
                var x = 0f
                var before = -1f
                for ((stage, minutes) in exampleNight) {
                    val w = size.width * minutes / total
                    val level = order[stage]
                    val y = row * level + row / 2
                    if (x > size.width * t) break
                    if (before >= 0) drawLine(rail, Offset(x, before), Offset(x, y), 1.dp.toPx())
                    drawRoundRect(stages[level].color.copy(alpha = lights[level]), Offset(x, y - bar / 2), Size(min(w, size.width * t - x), bar), CornerRadius(4.dp.toPx()))
                    before = y
                    x += w
                }
            }
            AxisLabels(listOf("23:00", "1:00", "3:00", "5:00", "6:55"), Modifier.padding(top = 6.dp, bottom = 12.dp))
            What(Learn.STAGES)
        }
    }
    stages.indices.forEach { i ->
        val s = stages[i]
        NoopCard(padding = 0.dp) {
            Box(Modifier.padding(vertical = 6.dp)) {
                PickRow(i == at, s.color, { pick(i) }) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(s.color))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(uiString(s.name), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                            Text(uiString(s.share), style = NoopType.number(16f), color = s.color, maxLines = 1)
                        }
                        Text(uiString(s.does), style = NoopType.subhead, color = Palette.textSecondary)
                        Text(uiString(s.good), style = NoopType.subhead, color = Palette.textPrimary)
                    }
                }
            }
        }
    }
}

// MARK: - Small pictures

/** Three beats with gaps of different lengths: the whole idea of HRV. */
@Composable
private fun UnevenBeats() = NoopCard {
    Column {
        CardHead(uiString(R.string.tuup_le_hrv_picture))
        val t = rememberReveal(1400)
        val tint = Palette.metricCyan
        val measurer = rememberTextMeasurer()
        val style = NoopType.captionNumber
        val ink = Palette.textPrimary
        val rail = Palette.hairlineStrong
        Canvas(Modifier.fillMaxWidth().height(104.dp).padding(top = 12.dp).clearAndSetSemantics {}) {
            val gaps = listOf(790, 860, 740)
            val u = 1.dp.toPx()
            val start = 14 * u
            val scale = (size.width - start * 2) / gaps.sum()
            val hearts = gaps.runningFold(0) { a, b -> a + b }.map { start + it * scale }
            val y = 22 * u
            hearts.forEachIndexed { i, x ->
                if (x > size.width * t + 1) return@forEachIndexed
                translate(x - 11 * u, y - 11 * u) { drawPath(heartPath(Size(22 * u, 22 * u)), tint) }
                if (i > 0) {
                    val a = hearts[i - 1]
                    drawLine(rail, Offset(a, y + 26 * u), Offset(x, y + 26 * u), 1.5f * u)
                    for (e in listOf(a, x)) drawLine(rail, Offset(e, y + 20 * u), Offset(e, y + 32 * u), 1.5f * u)
                    label(measurer, "${gaps[i - 1]} ms", style, ink, (a + x) / 2, y + 48 * u)
                }
            }
        }
    }
}

/** The four parts of the sleep score and how much each weighs. */
@Composable
private fun NightMix() = NoopCard {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardHead(uiString(R.string.tuup_le_mix))
        listOf(
            Triple(R.string.tuup_le_mix_time, 50, Palette.restColor), Triple(R.string.tuup_le_mix_asleep, 20, Palette.metricCyan),
            Triple(R.string.tuup_le_mix_stages, 20, Palette.sleepREM), Triple(R.string.tuup_le_mix_regular, 10, Palette.chargeColor),
        ).forEach { (name, share, color) ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row { Text(uiString(name), style = NoopType.subhead, color = Palette.textPrimary, modifier = Modifier.weight(1f)); Text("$share%", style = NoopType.bodyNumber, color = color) }
                FillBar(share / 50f, color)
            }
        }
        Text(uiString(R.string.tuup_le_debt), style = NoopType.subhead, color = Palette.textSecondary)
    }
}

// MARK: - What helps, what gets in the way

@Composable
private fun TwoLists(page: Learn) {
    val (heads, helps, hurts) = listsOf(page)
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.gap)) {
        ListCard(uiString(heads.first), Icons.Outlined.Check, Palette.chargeColor, helps, Modifier.weight(1f).fillMaxHeight())
        ListCard(uiString(heads.second), Icons.Outlined.Close, Palette.effortColor, hurts, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun ListCard(title: String, icon: ImageVector, tint: Color, rows: List<Int>, modifier: Modifier) = NoopCard(modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = NoopType.headline, color = tint, maxLines = 1)
        rows.forEach {
            Row {
                Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(uiString(it), style = NoopType.subhead, color = Palette.textPrimary)
            }
        }
    }
}

private fun listsOf(page: Learn): Triple<Pair<Int, Int>, List<Int>, List<Int>> {
    val usual = R.string.tuup_le_helps to R.string.tuup_le_hurts
    val sleepGood = listOf(R.string.tuup_le_do_hours, R.string.tuup_le_do_same_time, R.string.tuup_le_do_dark)
    val sleepBad = listOf(R.string.tuup_le_no_coffee, R.string.tuup_le_no_alcohol, R.string.tuup_le_no_screen)
    return when (page) {
        Learn.RECOVERY -> Triple(usual, listOf(R.string.tuup_le_do_sleep, R.string.tuup_le_do_easy_day, R.string.tuup_le_do_same_time), listOf(R.string.tuup_le_no_short, R.string.tuup_le_no_alcohol, R.string.tuup_le_no_heavy))
        Learn.EFFORT -> Triple(R.string.tuup_le_counts_more to R.string.tuup_le_counts_less, listOf(R.string.tuup_le_more_fast, R.string.tuup_le_more_workout, R.string.tuup_le_more_long), listOf(R.string.tuup_le_less_sitting, R.string.tuup_le_less_stroll, R.string.tuup_le_less_strap))
        Learn.STRESS -> Triple(R.string.tuup_le_calms to R.string.tuup_le_raises, listOf(R.string.tuup_le_do_breathe, R.string.tuup_le_do_pause, R.string.tuup_le_do_sleep), listOf(R.string.tuup_le_no_worry, R.string.tuup_le_no_much_coffee, R.string.tuup_le_no_short))
        Learn.ENERGY -> Triple(R.string.tuup_le_fills to R.string.tuup_le_spends, listOf(R.string.tuup_le_do_sleep, R.string.tuup_le_do_nap, R.string.tuup_le_do_recovered), listOf(R.string.tuup_le_no_awake, R.string.tuup_le_more_workout, R.string.tuup_le_no_tension))
        Learn.STAGES, Learn.SLEEP -> Triple(usual, sleepGood, sleepBad)
        Learn.ZONES, Learn.STRONG -> Triple(R.string.tuup_le_counts_more to R.string.tuup_le_counts_less, listOf(R.string.tuup_le_more_walk, R.string.tuup_le_more_run, R.string.tuup_le_more_sport), listOf(R.string.tuup_le_less_stroll, R.string.tuup_le_less_sitting, R.string.tuup_le_less_strap))
        Learn.HRV -> Triple(usual, listOf(R.string.tuup_le_do_sleep, R.string.tuup_le_do_move, R.string.tuup_le_do_easy_day), listOf(R.string.tuup_le_no_alcohol, R.string.tuup_le_no_heavy, R.string.tuup_le_no_ill))
        Learn.RESTING -> Triple(usual, listOf(R.string.tuup_le_do_move, R.string.tuup_le_do_sleep, R.string.tuup_le_do_breathe), listOf(R.string.tuup_le_no_alcohol, R.string.tuup_le_no_ill, R.string.tuup_le_no_short))
        Learn.AGE -> Triple(usual, listOf(R.string.tuup_le_do_move, R.string.tuup_le_do_steps, R.string.tuup_le_do_same_time), listOf(R.string.tuup_le_no_short, R.string.tuup_le_less_sitting, R.string.tuup_le_no_irregular))
        Learn.BODY -> Triple(R.string.tuup_le_steady to R.string.tuup_le_changes, listOf(R.string.tuup_le_do_cool, R.string.tuup_le_do_sleep, R.string.tuup_le_do_wear), listOf(R.string.tuup_le_no_ill, R.string.tuup_le_no_alcohol, R.string.tuup_le_no_hot))
    }
}

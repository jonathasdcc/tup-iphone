package com.noop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.analytics.DaytimeStress
import com.noop.analytics.HrvFreqDomain
import com.noop.analytics.StressIndex
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

// The cards of the Stress page. They only say and draw what DaytimeStress and StressModel worked out.

/** The same three words as the card on Today. */
internal fun bandWord(band: StressBand): String = uiString(
    when (band) {
        StressBand.Low -> R.string.tuup_low
        StressBand.Medium -> R.string.tuup_medium
        StressBand.High -> R.string.tuup_high
    },
).replaceFirstChar { it.uppercase() }

/** Text that may take as many lines as it needs. */
@Composable
private fun Words(text: String, color: Color = Palette.textSecondary, modifier: Modifier = Modifier) =
    Text(text, modifier, style = NoopType.subhead, color = color)

// MARK: - Where you are

/** A reading this recent still speaks for now: each one covers the hour after its start. */
private const val NOW_SECONDS = 2 * 3_600L

/** Whether a reading that starts at [ts] may be called "now". The page and the card on Today share the rule. */
internal fun stressIsNow(ts: Long, now: Long = System.currentTimeMillis() / 1000): Boolean = now - ts <= NOW_SECONDS

@Composable
internal fun StressNowCard(score: Double, fromDay: Boolean, nightWords: String?, last: DaytimeStress.HourPoint?, modifier: Modifier = Modifier) {
    val band = StressBand.forScore(score)
    val color = StressRamp.color(score)
    NoopCard(modifier) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Note(uiString(if (fromDay) R.string.tuup_st_so_far else R.string.tuup_st_from_night))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ValueUnit(oneDecimal(score), uiString(R.string.l10n_stress_screen_of_3_46203495), 48f) }
                ZoneWord(bandWord(band), color, band != StressBand.High)
            }
            ZoneBar(
                zones = listOf(StressRamp.CALM, StressRamp.STEADY, StressRamp.TENSE).map { Zone(1f / 3, it) },
                at = (score / 3).toFloat(), marks = listOf(ZoneMark(2f / 3, oneDecimal(DaytimeStress.highBandFloor))),
                hint = uiString(R.string.tuup_st_lower_better), thick = 14.dp,
            )
            Text(
                nightWords ?: uiString(
                    when (band) {
                        StressBand.Low -> R.string.tuup_st_low
                        StressBand.Medium -> R.string.tuup_st_medium
                        StressBand.High -> R.string.tuup_st_high
                    },
                ),
                style = NoopType.body, color = Palette.textPrimary,
            )
            val level = last?.level
            if (level != null) {
                RowLine()
                val recent = stressIsNow(last.startTs)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Note(if (recent) uiString(R.string.tuup_st_now) else uiString(R.string.tuup_st_last, pointTimeLabel(last.startTs)), Modifier.weight(1f))
                    Text(
                        "${oneDecimal(level)} · ${bandWord(StressBand.forScore(level))}",
                        style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = StressRamp.color(level), maxLines = 1,
                    )
                }
            }
        }
    }
}

// MARK: - Why

/** How the scored hours split between the three levels. */
internal data class StressHours(val calm: Int, val medium: Int, val high: Int) {
    val total get() = calm + medium + high

    companion object {
        fun of(day: DaytimeStress.Result): StressHours {
            val calm = day.scored.count { (it.level ?: 0.0) < 1.0 }
            val high = day.scored.count { (it.level ?: 0.0) >= DaytimeStress.highBandFloor }
            return StressHours(calm, day.scored.size - calm - high, high)
        }
    }
}

internal enum class StressCause { HIGH_HOURS, SHORT_RISE, OFTEN_MEDIUM, MOSTLY_CALM }

/** What the day's number comes down to. [peak] is the highest point of the line as drawn. */
internal fun stressCause(hours: StressHours, peak: Double): StressCause = when {
    hours.high > 0 -> StressCause.HIGH_HOURS
    peak >= DaytimeStress.highBandFloor -> StressCause.SHORT_RISE
    hours.medium >= hours.calm -> StressCause.OFTEN_MEDIUM
    else -> StressCause.MOSTLY_CALM
}

@Composable
internal fun StressWhyCard(score: Double, day: DaytimeStress.Result, modifier: Modifier = Modifier) {
    val hours = remember(day) { StressHours.of(day) }
    val peak = remember(day) { day.timeline.filter { it.level != null }.maxByOrNull { it.level!! } }
    val at = "${peak?.hour ?: 0}h"
    NoopCard(modifier) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHead(uiString(R.string.tuup_wy_title, oneDecimal(score)))
            Words(
                when (stressCause(hours, peak?.level ?: 0.0)) {
                    StressCause.HIGH_HOURS -> if (hours.high == 1) uiString(R.string.tuup_st_why_high_one, at) else uiString(R.string.tuup_st_why_high_many, hours.high, at)
                    StressCause.SHORT_RISE -> uiString(R.string.tuup_st_why_short, at)
                    StressCause.OFTEN_MEDIUM -> uiString(R.string.tuup_st_why_medium)
                    StressCause.MOSTLY_CALM -> uiString(R.string.tuup_st_why_calm)
                },
            )
            HoursRow(StressBand.Low, StressRamp.CALM, hours.calm, hours.total)
            HoursRow(StressBand.Medium, StressRamp.STEADY, hours.medium, hours.total)
            HoursRow(StressBand.High, StressRamp.TENSE, hours.high, hours.total)
            if (day.activityMaskedHours > 0) Words(
                if (day.activityMaskedHours == 1) uiString(R.string.tuup_st_moving_one) else uiString(R.string.tuup_st_moving_many, day.activityMaskedHours),
            )
        }
    }
}

/** One level's share of the scored hours. */
@Composable
private fun HoursRow(band: StressBand, color: Color, hours: Int, total: Int) = Row(
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Text(bandWord(band), style = NoopType.subhead, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.width(56.dp))
    LiquidTube(frac = if (total > 0) hours / total.toDouble() else 0.0, tint = color, height = Metrics.progressHeight, animated = false, modifier = Modifier.weight(1f))
    Text("${hours}h", style = NoopType.captionNumber, color = Palette.textPrimary, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(32.dp))
}

// MARK: - The night

@Composable
internal fun StressNightCard(model: StressModel, inScore: Boolean, modifier: Modifier = Modifier) = NoopCard(modifier) {
    Column(Modifier.fillMaxWidth()) {
        CardHead(uiString(R.string.tuup_st_night))
        Spacer(Modifier.height(6.dp))
        val heart = model.rhrToday
        val hrv = model.hrvToday
        if (heart != null) NightRow(Icons.Outlined.FavoriteBorder, uiString(R.string.tuup_resting), "$heart", "bpm", model.rhrDelta, false)
        if (heart != null && hrv != null) RowLine()
        if (hrv != null) NightRow(Icons.Outlined.MonitorHeart, uiString(R.string.tuup_hrv), "${hrv.roundToInt()}", "ms", model.hrvDelta, true)
        Words(uiString(if (inScore) R.string.tuup_st_night_in else R.string.tuup_st_night_out), modifier = Modifier.padding(top = 4.dp))
    }
}

/** [delta] is against the mean of the 30 days before; null while there is nothing to compare with. */
@Composable
private fun NightRow(icon: ImageVector, name: String, value: String, unit: String, delta: Double?, higherIsCalm: Boolean) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = Palette.textSecondary, modifier = Modifier.size(20.dp))
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Text(name, style = NoopType.body, color = Palette.textPrimary, maxLines = 1)
        if (delta != null) {
            val by = abs(delta).roundToInt()
            Note(
                when {
                    abs(delta) < 0.5 -> uiString(R.string.tuup_st_same)
                    delta > 0 -> uiString(R.string.tuup_st_above, by)
                    else -> uiString(R.string.tuup_st_below, by)
                },
                color = if (abs(delta) >= 0.5 && (delta > 0) == higherIsCalm) Palette.chargeColor else Palette.textSecondary,
            )
        }
    }
    ValueUnit(value, unit, 22f)
}

// MARK: - Your days

@Composable
internal fun StressTrendSection(model: StressModel, own: Double?, today: String, modifier: Modifier = Modifier) {
    var range by remember { mutableStateOf(StressRange.Month) }
    // #1600: one windowed list, mapped once for values and once for labels, so they cannot desynchronise.
    // Today's point is the number at the top of the page, not the one stored a little earlier.
    val points = remember(model, range, own) { model.windowedTrend(range).map { if (it.day == today && own != null) it.copy(value = own) else it } }
    var picked by remember(range) { mutableStateOf<StressModel.TrendPoint?>(null) }
    NoopCard(modifier) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CardHead(uiString(R.string.tuup_st_days)) {
                picked?.let { Text("${dayAndMonth(LocalDate.parse(it.day))} · ${oneDecimal(it.value)}", style = NoopType.captionNumber, color = StressRamp.color(it.value)) }
            }
            if (points.size < 2) {
                Words(uiString(R.string.tuup_st_days_wait))
                return@Column
            }
            SegmentedPillControl(
                items = StressRange.entries, selection = range, label = { it.label }, onSelect = { range = it },
                modifier = Modifier.fillMaxWidth(), adaptsToAvailableWidth = true,
            )
            DayBars(points, picked) { picked = it }
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) { Labelled(uiString(R.string.tuup_st_mean), oneDecimal(points.map { it.value }.average())) }
                Box(Modifier.weight(1f)) { Labelled(uiString(R.string.tuup_st_calm_days), model.calmTimeValue) }
                Box(Modifier.weight(1f)) { Labelled(uiString(R.string.tuup_st_counted), "${points.size}") }
            }
        }
    }
}

/** One bar a day on the whole 0 to 3 scale. A day without the strap stays empty. Touch or slide to read one. */
@Composable
private fun DayBars(points: List<StressModel.TrendPoint>, picked: StressModel.TrendPoint?, onPick: (StressModel.TrendPoint) -> Unit) {
    val first = remember(points) { LocalDate.parse(points.first().day) }
    val at = remember(points) { points.map { ChronoUnit.DAYS.between(first, LocalDate.parse(it.day)).toInt() } }
    val slots = at.last() + 1
    val grow = rememberReveal(700)
    val measurer = rememberTextMeasurer()
    val small = NoopType.footnote
    val muted = Palette.textSecondary
    val line = Palette.hairline
    val words = uiString(R.string.tuup_st_days) + ". " + uiString(R.string.tuup_st_mean) + " " + oneDecimal(points.map { it.value }.average())
    val pick = rememberUpdatedState(onPick)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            Modifier.fillMaxWidth().height(150.dp).semantics { contentDescription = words }.pointerInput(points) {
                fun read(x: Float) {
                    val left = AXIS.toPx()
                    val slot = ((x - left) / (size.width - left) * slots).toInt().coerceIn(0, slots - 1)
                    pick.value(points[at.indices.minBy { abs(at[it] - slot) }])
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    read(down.position.x)
                    // Only a sideways slide is taken, so the page still scrolls from here.
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume(); read(change.position.x) }
                    if (drag != null) horizontalDrag(drag.id) { it.consume(); read(it.position.x) }
                }
            },
        ) {
            val left = AXIS.toPx()
            val pad = 8.dp.toPx()
            fun y(v: Double) = pad + (size.height - pad * 2) * (1 - (v / 3).toFloat())
            for (l in 0..3) {
                if (l.toDouble() == DaytimeStress.highBandFloor) drawLine(
                    StressRamp.TENSE.copy(alpha = 0.7f), Offset(left, y(2.0)), Offset(size.width, y(2.0)), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                ) else drawLine(line, Offset(left, y(l.toDouble())), Offset(size.width, y(l.toDouble())), 1.dp.toPx())
                label(measurer, "$l", small, muted, 14.dp.toPx(), y(l.toDouble()), 1f)
            }
            val step = (size.width - left) / slots
            val wide = (step * 0.68f).coerceIn(1f, 22.dp.toPx())
            points.forEachIndexed { i, p ->
                val tall = ((y(0.0) - y(p.value)) * grow).coerceAtLeast(2.dp.toPx())
                val faded = picked != null && picked.day != p.day
                drawRoundRect(
                    StressRamp.color(p.value).copy(alpha = if (faded) 0.35f else 1f),
                    Offset(left + step * (at[i] + 0.5f) - wide / 2, y(0.0) - tall), Size(wide, tall), CornerRadius(minOf(wide / 2, 3.dp.toPx())),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = AXIS)) {
            Text(dayAndMonth(first), style = small, color = muted, modifier = Modifier.weight(1f))
            Text(dayAndMonth(LocalDate.parse(points.last().day)), style = small, color = muted)
        }
    }
}

private val AXIS = 22.dp

// MARK: - Details

/** Everything that explains the number without being needed to read it, closed until asked for. */
@Composable
internal fun StressDetailsCard(index: StressIndex.Components?, bands: HrvFreqDomain.Bands?, personal: Boolean, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = uiString(if (open) R.string.tuup_st_opened else R.string.tuup_st_closed)
    NoopCard(modifier) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.heightIn(min = 44.dp).semantics { stateDescription = state },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(uiString(R.string.tuup_st_more), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.KeyboardArrowDown, null, tint = Palette.textSecondary, modifier = Modifier.size(22.dp).rotate(if (open) 180f else 0f))
            }
            AnimatedVisibility(open) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LevelRow(StressRamp.CALM, "0 – 1", StressBand.Low, R.string.tuup_le_stress_1)
                    LevelRow(StressRamp.STEADY, "1 – 2", StressBand.Medium, R.string.tuup_le_stress_2)
                    LevelRow(StressRamp.TENSE, "2 – 3", StressBand.High, R.string.tuup_le_stress_3)
                    RowLine()
                    Text(uiString(R.string.tuup_st_how), style = NoopType.headline, color = Palette.textPrimary)
                    Words(uiString(if (personal) R.string.tuup_st_how_personal else R.string.tuup_st_how_day))
                    val ratio = bands?.lfhf
                    if (index != null || ratio != null || (bands != null && bands.hf > 0)) {
                        RowLine()
                        Text(uiString(R.string.tuup_st_extra), style = NoopType.headline, color = Palette.textPrimary)
                        if (index != null) ExtraRow(uiString(R.string.tuup_st_baevsky), "${index.si.roundToInt()}", uiString(R.string.tuup_st_baevsky_n))
                        if (ratio != null) ExtraRow(uiString(R.string.tuup_st_balance), oneDecimal(ratio), uiString(R.string.tuup_st_balance_n))
                        else if (bands != null && bands.hf > 0) ExtraRow(uiString(R.string.tuup_st_hf), "${bands.hf.roundToInt()}", uiString(R.string.tuup_st_hf_n))
                        Words(uiString(R.string.tuup_st_extra_n))
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelRow(color: Color, range: String, band: StressBand, words: Int) = Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
    Box(Modifier.padding(top = 6.dp).size(9.dp).clip(CircleShape).background(color))
    Column(Modifier.padding(start = 12.dp)) {
        Text("${bandWord(band)} · $range", style = NoopType.body, color = Palette.textPrimary)
        Words(uiString(words))
    }
}

@Composable
private fun ExtraRow(name: String, value: String, words: String) = Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        Text(value, style = NoopType.bodyNumber.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary)
    }
    Words(words)
}

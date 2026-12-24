package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.train.DayMark
import com.noop.train.DoneWorkout
import java.time.LocalDate

/** Effort is stored from 0 to 100. Below the first number a workout is as light as it gets, above the second as hard. */
private const val EASY = 24.0
private const val HARD = 76.0

/** Stronger for a harder workout. One the strap has no heart rate for sits in the middle. */
internal fun effortTone(effort: Double?): Color {
    val k = if (effort == null) 0.5 else ((effort - EASY) / (HARD - EASY)).coerceIn(0.0, 1.0)
    return lerp(Palette.surfaceRaised, TrainColors.main, 0.34f + 0.66f * k.toFloat())
}

/** Every training day of the last months, stronger for a harder one, with the days marked as rest in outline. */
@Composable
internal fun TrainMapCard(c: TrainContext, today: LocalDate) {
    val workouts = c.data.workouts
    // Nothing trained yet: the card would only be an empty box above the plans.
    if (workouts.isEmpty()) return
    val context = LocalContext.current
    val efforts by produceState(emptyMap<Long, Double>(), workouts) { value = c.hub.efforts() }
    val byDay = remember(workouts, efforts) {
        workouts.groupBy { it.day() }.mapValues { (_, all) -> all.sortedWith(compareByDescending<DoneWorkout> { efforts[it.start] ?: -1.0 }.thenBy { it.start }) }
    }
    val first = workouts.minOf { it.day() }
    val start = mapStart(first, today)
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val day = picked?.let(LocalDate::parse)?.takeIf { it in start..today } ?: byDay.keys.filter { it in start..today }.maxOrNull() ?: today
    val here = byDay[day].orEmpty()
    // The weekly plan says nothing about the time before the first workout.
    val rests = { d: LocalDate -> d >= first && d !in byDay && c.data.mark(d) == DayMark.Rest }
    val number = here.firstOrNull()?.let { efforts[it.start] }?.let { UnitFormatter.effortDisplay(it, UnitPrefs.effortScale(context)) } ?: "\u2013"
    val name = when {
        here.isNotEmpty() -> here.first().name.ifEmpty { uiString(R.string.tuup_gym_free) } + if (here.size > 1) " +${here.size - 1}" else ""
        rests(day) -> uiString(R.string.tuup_gym_day_rest)
        else -> uiString(R.string.tuup_map_no_training)
    }
    val date = if (day == today) uiString(R.string.tuup_map_today) else dayAndMonth(day)
    val under = if (here.isEmpty()) date else uiString(R.string.tuup_map_effort, date)
    NoopCard {
        Column {
            MapHeader(TrainIcons.Dumbbell, TrainColors.main, uiString(R.string.tuup_map_training), name, number, under)
            Spacer(Modifier.height(12.dp))
            DayMap(
                start, today, day, uiString(R.string.tuup_map_training), "${weekdayAndDay(day)}, $name, $number",
                remember(byDay, efforts) { { d: LocalDate -> byDay[d]?.let { effortTone(efforts[it.first().start]) } } },
                { picked = it.toString() },
                hollow = remember(c.data) { rests },
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Key(uiString(R.string.tuup_map_light), uiString(R.string.tuup_map_hard)) {
                    Box(Modifier.width(48.dp).height(7.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(List(5) { effortTone(EASY + (HARD - EASY) * it / 4) })))
                }
                val box = RoundedCornerShape(3.5.dp)
                Key(null, uiString(R.string.tuup_map_rest)) { Box(Modifier.size(13.dp).border(1.5.dp, Palette.textTertiary, box)) }
                Key(null, uiString(R.string.tuup_map_none_short)) { Box(Modifier.size(13.dp).clip(box).background(Palette.surfaceInset)) }
            }
        }
    }
}

@Composable
private fun Key(before: String?, after: String, mark: @Composable () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        before?.let { Caption(it) }
        mark()
        Caption(after)
    }

package com.noop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.train.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

// MARK: Days and history

@Composable
internal fun DaysPage(c: TrainContext) {
    val today = LocalDate.now()
    var shown by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month = YearMonth.parse(shown)
    var picking by remember { mutableStateOf<LocalDate?>(null) }
    ScreenScaffold(uiString(R.string.tuup_gym_days), leading = { BackButton(c.back) }) {
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${monthName(month).capital()} ${month.year}", Modifier.weight(1f), style = NoopType.title2, color = Palette.textPrimary)
                    ArrowButton(back = true) { shown = month.minusMonths(1).toString() }
                    Spacer(Modifier.width(8.dp))
                    ArrowButton(back = false) { shown = month.plusMonths(1).toString() }
                }
                val first = month.atDay(1)
                val start = TrainMath.weekStart(first)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    (0L..6L).forEach { Text(shortDay(start.plusDays(it)), Modifier.weight(1f), style = NoopType.caption, color = Palette.textSecondary, textAlign = TextAlign.Center, maxLines = 1) }
                }
                var week = start
                while (!week.isAfter(month.atEndOfMonth())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        (0L..6L).forEach { n ->
                            val day = week.plusDays(n)
                            if (YearMonth.from(day) == month) DayBox(c, day, today, Modifier.weight(1f), false) { picking = day } else Spacer(Modifier.weight(1f))
                        }
                    }
                    week = week.plusDays(7)
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Legend(Palette.chargeColor, R.string.tuup_gym_day_done)
                    Legend(TrainColors.main, R.string.tuup_gym_day_train)
                    Legend(TrainColors.rest, R.string.tuup_gym_day_rest)
                }
            }
        }
        Words(R.string.tuup_gym_days_hint)
        val these = c.data.workouts.filter { YearMonth.from(it.day()) == month }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Head(uiString(R.string.tuup_gym_month_workouts)) { if (these.isNotEmpty()) Note(these.size.toString()) }
                if (these.isEmpty()) Words(R.string.tuup_gym_month_empty)
                these.forEachIndexed { i, w ->
                    if (i > 0) RowLine()
                    val volume = TrainMath.volume(w, c.catalog)
                    SetRow(
                        w.name.ifEmpty { uiString(R.string.tuup_gym_free) },
                        listOfNotNull(dayWord(w.day()), "${((w.end - w.start) / 60.0).roundToInt()} min", setsWord(w.sets.size), volume.takeIf { it > 0 }?.let(TrainText::kg)).joinToString(" \u00b7 "),
                        icon = TrainIcons.Dumbbell, tint = Palette.chargeColor,
                    ) { c.go(TrainPage.workout(w.id)) }
                }
            }
        }
    }
    picking?.let { DaySheet(c, it) { picking = null } }
}

@Composable
private fun ArrowButton(back: Boolean, onClick: () -> Unit) = SquareButton(
    if (back) androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowLeft else androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight,
    uiString(if (back) R.string.tuup_gym_month_before else R.string.tuup_gym_month_after), 44.dp, onClick = onClick,
)

// MARK: Muscles

@Composable
internal fun MusclesPage(c: TrainContext) {
    var week by rememberSaveable { mutableStateOf(true) }
    val today = LocalDate.now()
    val used = if (week) TrainMath.inWeek(c.data.workouts, today) else c.data.workouts.take(1)
    val pairs = TrainMath.pairs(used, c.catalog)
    val sets = TrainMath.credit(pairs)
    val regions = TrainMath.regions(pairs)
    var open by rememberSaveable { mutableStateOf<MuscleGroup?>(null) }
    ScreenScaffold(uiString(R.string.tuup_gym_muscles), leading = { BackButton(c.back) }) {
        SegmentedPillControl(listOf(true, false), week, { uiString(if (it) R.string.tuup_gym_this_week else R.string.tuup_gym_last_workout) }, { week = it }, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true)
        NoopCard {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val main = regionsOf(pairs, true)
                val paint = exerciseColor(main, regionsOf(pairs, false) - main)
                BodyPair(300.dp, uiString(R.string.tuup_gym_muscles)) { if (week) TrainColors.heat(regions[it] ?: 0.0) else paint(it) }
                if (week) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Note(uiString(R.string.tuup_gym_less)); Spacer(Modifier.width(2.dp))
                    listOf(0.0, 2.0, 5.0, 8.0, 10.0).forEach { Box(Modifier.size(22.dp, 10.dp).clip(RoundedCornerShape(3.dp)).background(TrainColors.heat(it))) }
                    Spacer(Modifier.width(2.dp)); Note(uiString(R.string.tuup_gym_ten_more))
                } else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Legend(TrainColors.main, R.string.tuup_gym_main); Legend(TrainColors.helps, R.string.tuup_gym_helps)
                }
            }
        }
        if (week) NoopCard { MissingWords(sets, pairs.isEmpty()) }
        else if (pairs.isEmpty()) Words(R.string.tuup_gym_no_history)
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Head(uiString(R.string.tuup_gym_sets_per)) { if (week) Note(uiString(R.string.tuup_gym_goal_10)) }
                (MuscleGroup.WITH_GOAL + sets.keys.filter { it !in MuscleGroup.WITH_GOAL }).filter { week || it in sets }.sortedByDescending { sets.of(it) }.forEach { g ->
                    Column(Modifier.clickable(role = Role.Button) { open = if (open == g) null else g }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SetsBar(uiString(g.label), sets.of(g))
                        if (open == g) {
                            val here = pairs.filter { (e, _) -> e.kind == ExerciseKind.STRENGTH && (g in e.groups || g in e.alsoGroups) }.sortedByDescending { g in it.first.groups }
                            if (here.isEmpty()) Words(R.string.tuup_gym_none_yet)
                            here.forEach { (e, n) ->
                                val main = g in e.groups
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Dot(if (main) TrainColors.main else TrainColors.helps)
                                    Text(e.name + if (main) "" else " (" + uiString(R.string.tuup_gym_half) + ")", Modifier.weight(1f), style = NoopType.subhead, color = Palette.textSecondary)
                                    Text(TrainText.number(if (main) n.toDouble() else n / 2.0), style = NoopType.number(14f), color = Palette.textPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
        Words(R.string.tuup_gym_count_how)
    }
}

// MARK: Calisthenics

@Composable
internal fun LaddersPage(c: TrainContext) {
    var ladder by rememberSaveable { mutableStateOf(Ladder.PUSH) }
    val steps = ladder.steps.mapNotNull { c.catalog[it] }
    val at = (c.data.settings.ladders[ladder.key] ?: 0).coerceIn(0, steps.size)
    fun put(n: Int) = c.hub.edit { changeSettings { it.copy(ladders = it.ladders + (ladder.key to n)) } }
    val start = rememberStart(c)
    ScreenScaffold(uiString(R.string.tuup_gym_calisthenics), leading = { BackButton(c.back) }) {
        Words(R.string.tuup_gym_ladder_note)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Ladder.entries.forEach { l -> Choice(uiString(l.label), l == ladder) { ladder = l } }
        }
        val now = steps.getOrNull(at)
        if (now == null) NoopCard(tint = Palette.chargeColor) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiString(R.string.tuup_gym_ladder_done), style = NoopType.title2, color = Palette.textPrimary)
                QuietButton(uiString(R.string.tuup_gym_ladder_again), Modifier.fillMaxWidth()) { put(0) }
            }
        } else {
            val reached = Ladder.reached(now, c.data.workouts)
            Box(Modifier.clickable(role = Role.Button) { c.go(TrainPage.exercise(now.id)) }) { ExerciseMotion(now, 230.dp) }
            NoopCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(uiString(R.string.tuup_gym_step_of, at + 1, steps.size), style = NoopType.subhead, color = Palette.accent)
                        Text(now.name, style = NoopType.title1, color = Palette.textPrimary)
                        MuscleLine(now)
                    }
                    RowLine()
                    Text(uiString(R.string.tuup_gym_ladder_goal, "3 \u00d7 ${Ladder.goal(now)}" + if (now.timed) " s" else ""), style = NoopType.headline, color = Palette.textPrimary)
                    if (reached) Text(uiString(R.string.tuup_gym_ladder_hit), style = NoopType.body, color = Palette.chargeColor)
                    val train = { start(Plan("", now.name, listOf(PlanItem(now.id, 3, Ladder.goal(now), Ladder.goal(now), c.data.settings.rest)))) }
                    PrimaryPill(uiString(if (reached) R.string.tuup_gym_ladder_next else R.string.tuup_gym_ladder_train), { if (reached) put(at + 1) else train() }, fill = Palette.accent)
                    QuietButton(uiString(if (reached) R.string.tuup_gym_ladder_train else R.string.tuup_gym_ladder_next), Modifier.fillMaxWidth()) { if (reached) train() else put(at + 1) }
                }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Head(uiString(R.string.tuup_gym_ladder_path))
                steps.forEachIndexed { i, e ->
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { put(i) }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExerciseThumb(e, 46.dp)
                        Text(e.name, Modifier.weight(1f), style = NoopType.headline, color = if (i == at) Palette.accent else Palette.textPrimary)
                        when {
                            i < at -> Icon(TrainIcons.Check, uiString(R.string.tuup_gym_day_done), tint = Palette.chargeColor, modifier = Modifier.size(22.dp))
                            i == at -> Note(uiString(R.string.tuup_gym_here), color = Palette.accent)
                        }
                    }
                }
            }
        }
        QuietButton(uiString(R.string.tuup_gym_make_calis), Modifier.fillMaxWidth(), TrainIcons.Ask) { c.go(TrainPage.MAKE) }
    }
}

// MARK: Settings

@Composable
internal fun TrainSettingsPage() {
    val context = LocalContext.current
    val hub = remember { (context.applicationContext as com.noop.NoopApplication).training }
    LaunchedEffect(Unit) { hub.prepare() }
    val data by hub.store.data.collectAsStateWithLifecycle()
    val s = data.settings
    fun change(edit: (TrainSettings) -> TrainSettings) = hub.edit { changeSettings(edit) }
    SetGroup(null, { SetSwitch(uiString(R.string.tuup_gym_s_tab), uiString(R.string.tuup_gym_s_tab_n), TrainTab.on) { TrainTab.set(context, it) } })
    if (!TrainTab.on || !data.ready) return
    SetGroup(
        R.string.tuup_gym_s_strap,
        { SetSwitch(uiString(R.string.tuup_gym_s_tap), uiString(R.string.tuup_gym_s_tap_n), s.doubleTap) { v -> change { it.copy(doubleTap = v) } } },
        if (s.doubleTap) ({ TapTest(hub) }) else null,
        if (hub.canCount) ({ SetSwitch(uiString(R.string.tuup_gym_s_count), uiString(R.string.tuup_gym_s_count_n), s.countReps) { v -> change { it.copy(countReps = v) } } }) else null,
    )
    SetGroup(
        R.string.tuup_gym_rest_title,
        { SetChoice(uiString(R.string.tuup_gym_s_rest), uiString(R.string.tuup_gym_s_rest_n), listOf(60, 90, 120, 180), s.rest, TrainText::clock) { v -> change { it.copy(rest = v) } } },
        { SetSwitch(uiString(R.string.tuup_gym_s_buzz), null, s.buzzStrap) { v -> change { it.copy(buzzStrap = v) } } },
        { SetSwitch(uiString(R.string.tuup_gym_s_phone), null, s.buzzPhone) { v -> change { it.copy(buzzPhone = v) } } },
    )
    SetGroup(
        R.string.tuup_gym_weight,
        { SetChoice(uiString(R.string.tuup_gym_s_step), uiString(R.string.tuup_gym_s_step_n), listOf(1.0, 2.0, 2.5, 5.0), s.weightStep, TrainText::kg) { v -> change { it.copy(weightStep = v) } } },
    )
    SetNote(uiString(R.string.tuup_gym_s_note))
}

/** Tap the strap and see it answer, before trusting it in a workout. */
@Composable
private fun TapTest(hub: TrainHub) {
    var on by remember { mutableStateOf(false) }
    val taps by hub.testTaps.collectAsStateWithLifecycle()
    DisposableEffect(on) {
        if (on) hub.testTaps(true)
        onDispose { if (on) hub.testTaps(false) }
    }
    SetRow(
        uiString(R.string.tuup_gym_s_test),
        when {
            !on -> uiString(R.string.tuup_gym_s_test_n)
            taps == 0 -> uiString(R.string.tuup_gym_s_test_wait)
            else -> uiString(R.string.tuup_gym_s_test_ok, taps)
        },
        chevron = false,
        trailing = { TextLink(uiString(if (on) R.string.tuup_gym_s_test_stop else R.string.tuup_gym_s_test_go), Palette.accent) { on = !on } },
    )
}

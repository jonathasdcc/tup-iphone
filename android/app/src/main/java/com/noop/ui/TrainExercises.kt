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

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext

// MARK: One exercise

@Composable
internal fun ExercisePage(c: TrainContext, e: Exercise) {
    var adding by remember { mutableStateOf(false) }
    ScreenScaffold(e.name, leading = { BackButton(c.back) }, trailing = { LikeButton(c, e) }) {
        ExerciseFacts(e)
        if (TrainMath.history(c.data.workouts, e.id).isNotEmpty()) {
            QuietButton(uiString(R.string.tuup_gym_see_progress), Modifier.fillMaxWidth(), TuupIcons.Rise) { c.go(TrainPage.progress(e.id)) }
        }
        PrimaryPill(uiString(R.string.tuup_gym_add_to_plan), { adding = true }, fill = Palette.accent)
    }
    if (adding) AddToPlan(c, e) { adding = false }
}

@Composable
internal fun LikeButton(c: TrainContext, e: Exercise) {
    val on = e.id in c.data.settings.favorites
    val label = uiString(R.string.tuup_gym_c_like)
    Box(
        Modifier.size(44.dp).clip(CircleShape).toggleable(on, role = Role.Checkbox) {
            c.hub.edit { changeSettings { s -> s.copy(favorites = if (on) s.favorites - e.id else s.favorites + e.id) } }
        }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(if (on) TrainIcons.Liked else TrainIcons.Like, null, tint = Palette.textPrimary, modifier = Modifier.size(24.dp)) }
}

/** Movement, muscles and steps: the same block in the list, while building and in the middle of a workout. */
@Composable
internal fun ExerciseFacts(e: Exercise, afterPicture: @Composable () -> Unit = {}) {
    if (!e.own) ExerciseMotion(e, 270.dp)
    afterPicture()
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BodyPair(164.dp, mainNames(e), color = exerciseColor(e.regions, e.alsoRegions))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    MuscleLegend(TrainColors.main, R.string.tuup_gym_main, mainNames(e).ifEmpty { "\u2013" })
                    helpNames(e).takeIf { it.isNotEmpty() }?.let { MuscleLegend(TrainColors.helps, R.string.tuup_gym_helps, it) }
                }
            }
            if (e.kind == ExerciseKind.STRENGTH) {
                RowLine()
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Words(R.string.tuup_gym_each_set)
                    Text((e.groups.map { uiString(it.label) + " +1" } + e.alsoGroups.map { uiString(it.label) + " +\u00bd" }).joinToString(" \u00b7 "), style = NoopType.body, color = Palette.textPrimary)
                }
            }
        }
    }
    if (e.own) return
    val context = LocalContext.current
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head(uiString(R.string.tuup_gym_how)) { Note(uiString(listOf(R.string.tuup_gym_easy, R.string.tuup_gym_medium, R.string.tuup_gym_hard)[(e.level - 1).coerceIn(0, 2)])) }
            e.steps.forEachIndexed { i, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(Palette.surfaceInset), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = NoopType.number(13f), color = Palette.textPrimary)
                    }
                    Text(step, Modifier.weight(1f), style = NoopType.body, color = Palette.textPrimary)
                }
            }
            QuietButton(uiString(R.string.tuup_gym_video), Modifier.fillMaxWidth(), TrainIcons.Play) {
                val url = "https://www.youtube.com/results?search_query=" + android.net.Uri.encode(uiString(R.string.tuup_gym_video_query, e.name))
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            }
        }
    }
}

@Composable
private fun MuscleLegend(color: Color, title: Int, names: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Box(Modifier.padding(top = 5.dp)) { Dot(color, 12.dp) }
    Column { Words(title); Text(names, style = NoopType.headline, color = Palette.textPrimary) }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlan(c: TrainContext, e: Exercise, onClose: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(onClose, containerColor = Palette.surfaceRaised, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Text(uiString(R.string.tuup_gym_add_to_which), Modifier.padding(bottom = 8.dp), style = NoopType.title2, color = Palette.textPrimary)
            val item = PlanMaker.defaults(e, c.data.settings.rest)
            c.data.plans.forEach { p ->
                val has = p.items.any { it.exercise == e.id }
                SetRow(p.name, if (has) uiString(R.string.tuup_gym_already_in) else null, icon = TrainIcons.Dumbbell, tint = TrainColors.main, chevron = false, onClick = if (has) null else ({
                    c.hub.edit { savePlans(listOf(p.copy(items = p.items + item))) }; onClose()
                }))
                RowLine()
            }
            SetRow(uiString(R.string.tuup_gym_new_plan), icon = TuupIcons.Plus, tint = Palette.accent, chevron = false) {
                val plan = Plan(TrainStore.newId(), uiString(R.string.tuup_gym_plan_n, c.data.plans.size + 1), listOf(item))
                c.hub.edit { savePlans(listOf(plan)) }; onClose(); c.go(TrainPage.plan(plan.id))
            }
        }
    }
}

// MARK: Progress in one exercise

@Composable
internal fun ProgressPage(c: TrainContext, e: Exercise) {
    val times = remember(c.data.workouts) { TrainMath.history(c.data.workouts, e.id) }
    val weighted = times.any { it.best.weight > 0 }
    ScreenScaffold(e.name, leading = { BackButton(c.back) }) {
        if (times.isEmpty()) { Words(R.string.tuup_gym_no_history); return@ScreenScaffold }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(if (weighted) R.string.tuup_gym_weight else if (e.timed) R.string.tuup_gym_seconds else R.string.tuup_gym_reps_title)) { Note(timesWord(times.size)) }
                val points = times.take(20).reversed().map { t -> if (weighted) t.best.weight else t.sets.maxOf { it.reps }.toDouble() }
                val unit = if (weighted) " kg" else if (e.timed) " s" else ""
                if (points.size > 1) {
                    ProgressLine(points, Modifier.fillMaxWidth().height(120.dp))
                    Row {
                        Text("${dayAndMonth(times.take(20).last().workout.day())}: ${TrainText.number(points.first())}$unit", Modifier.weight(1f), style = NoopType.subhead, color = Palette.textSecondary)
                        Text(TrainText.number(points.last()) + unit, style = NoopType.headline, color = Palette.textPrimary)
                    }
                } else Text(TrainText.number(points.first()) + unit, style = NoopType.number(28f), color = Palette.textPrimary)
            }
        }
        val item = c.data.plans.flatMap { it.items }.firstOrNull { it.exercise == e.id } ?: PlanMaker.defaults(e, c.data.settings.rest)
        val next = TrainMath.suggest(c.data.workouts, e, item, c.data.settings.weightStep)
        NoopCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TileIcon(TuupIcons.Rise, Palette.chargeColor, size = 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(uiString(R.string.tuup_gym_next_time, TrainText.load(LocalContext.current, next.weight, next.reps, e.timed)), style = NoopType.title2, color = Palette.textPrimary)
                    Text(suggestionWhy(next, item, e), style = NoopType.subhead, color = Palette.textSecondary)
                }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Head(uiString(R.string.tuup_gym_last_times))
                times.take(12).forEachIndexed { i, t ->
                    if (i > 0) RowLine()
                    Row(Modifier.fillMaxWidth().heightIn(min = 38.dp).clickable { c.go(TrainPage.workout(t.workout.id)) }, verticalAlignment = Alignment.CenterVertically) {
                        Text(dayAndMonth(t.workout.day()), Modifier.width(66.dp), style = NoopType.body, color = Palette.textSecondary)
                        Text(if (t.best.weight > 0) TrainText.kg(t.best.weight) else "", Modifier.weight(1f), style = NoopType.headline, color = Palette.textPrimary)
                        Text(t.sets.joinToString(" \u00b7 ") { it.reps.toString() } + if (e.timed) " s" else "", style = NoopType.subhead, color = Palette.textSecondary)
                    }
                }
            }
        }
    }
}

internal fun timesWord(n: Int): String = if (n == 1) uiString(R.string.tuup_gym_one_workout) else uiString(R.string.tuup_gym_n_workouts, n)

internal fun suggestionWhy(s: Suggestion, item: PlanItem, e: Exercise): String = when {
    s.last == null -> uiString(R.string.tuup_gym_why_first)
    s.wentUp -> uiString(R.string.tuup_gym_why_up, TrainText.kg(s.last.best.weight))
    e.timed || s.weight == 0.0 -> uiString(R.string.tuup_gym_why_more)
    else -> uiString(R.string.tuup_gym_why_same, item.high)
}

@Composable
private fun ProgressLine(values: List<Double>, modifier: Modifier) {
    val color = TrainColors.main
    val base = Palette.hairline
    Canvas(modifier) {
        val low = values.min(); val span = (values.max() - low).takeIf { it > 0 } ?: 1.0
        val r = 5.dp.toPx()
        fun at(i: Int) = androidx.compose.ui.geometry.Offset(
            r + (size.width - 2 * r) * i / (values.size - 1).coerceAtLeast(1), size.height - 2 * r - ((values[i] - low) / span * (size.height - 4 * r)).toFloat(),
        )
        drawLine(base, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width, size.height), 1.dp.toPx())
        for (i in 1 until values.size) drawLine(color, at(i - 1), at(i), 3.dp.toPx(), androidx.compose.ui.graphics.StrokeCap.Round)
        values.indices.forEach { drawCircle(color, if (it == values.lastIndex) r else r * 0.7f, at(it)) }
    }
}

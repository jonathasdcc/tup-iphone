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

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.DayOfWeek
import java.time.LocalDate

// MARK: A workout from a few questions

/** The answers survive turning the phone, as plain text. */
private val answersSaver = androidx.compose.runtime.saveable.Saver<Answers, String>(
    save = { a -> listOf(a.goal?.name, a.place?.name, a.level, a.pushUps, a.pullUps, a.weekdays?.joinToString("+"), a.minutes, a.focus?.joinToString("+") { it.name }, a.pain?.joinToString("+") { it.name }).joinToString("|") { it?.toString() ?: "?" } },
    restore = { t ->
        val p = t.split('|')
        fun n(i: Int) = p[i].toIntOrNull()
        fun list(i: Int) = p[i].takeIf { it != "?" }?.split('+')?.filter { it.isNotEmpty() }
        Answers(
            Goal.entries.firstOrNull { it.name == p[0] }, Place.entries.firstOrNull { it.name == p[1] }, n(2), n(3), n(4), list(5)?.map { it.toInt() }, n(6),
            list(7)?.map(Focus::valueOf), list(8)?.map(Pain::valueOf),
        )
    },
)

private class Option(val title: String, val sub: String? = null, val on: Boolean, val pick: () -> Unit)

@Composable
internal fun MakePage(c: TrainContext, onSaved: () -> Unit) {
    var a by rememberSaveable(stateSaver = answersSaver) { mutableStateOf(Answers()) }
    var at by rememberSaveable { mutableStateOf(0) }
    val questions = PlanMaker.questions(a)
    BackHandler(at > 0) { at -= 1 }
    if (at >= questions.size && PlanMaker.complete(a)) {
        MadePage(c, a, onRedo = { a = Answers(); at = 0 }, onBack = { at = questions.size - 1 }, onSaved)
        return
    }
    val q = questions[at.coerceIn(0, questions.size - 1)]
    val step: (Answers) -> Unit = { a = it; at += 1 }
    fun num(values: List<Pair<Int, Int>>, now: Int?, set: (Int) -> Answers, sub: Int? = null) =
        values.mapIndexed { i, (v, t) -> Option(uiString(t), if (i == 0 && sub != null) uiString(sub) else null, now == v) { step(set(v)) } }
    val options: List<Option> = when (q) {
        // Changing what comes first empties the answers that depended on it.
        Question.GOAL -> Goal.entries.map { g ->
            Option(uiString(g.label), if (g == Goal.CALISTHENICS) uiString(R.string.tuup_gym_goal_calis_s) else null, a.goal == g) {
                step(a.copy(goal = g, place = a.place?.takeIf { it in PlanMaker.places(g) }))
            }
        }
        Question.PLACE -> PlanMaker.places(a.goal).map { p ->
            Option(uiString(if (p == Place.FLOOR && a.goal == Goal.CALISTHENICS) R.string.tuup_gym_place_only_floor else p.label), if (p == Place.BAR) uiString(R.string.tuup_gym_place_bar_s) else null, a.place == p) {
                step(if (a.place == p) a else a.copy(place = p, level = null, pushUps = null, pullUps = null))
            }
        }
        Question.LEVEL -> num(listOf(1 to R.string.tuup_gym_lv1, 2 to R.string.tuup_gym_lv2, 3 to R.string.tuup_gym_lv3), a.level, { a.copy(level = it) }, R.string.tuup_gym_lv1_s)
        Question.PUSH_UPS -> num(listOf(1 to R.string.tuup_gym_push1, 2 to R.string.tuup_gym_push2, 3 to R.string.tuup_gym_push3), a.pushUps, { a.copy(pushUps = it) })
        Question.PULL_UPS -> num(listOf(1 to R.string.tuup_gym_pull1, 2 to R.string.tuup_gym_pull2, 3 to R.string.tuup_gym_pull3), a.pullUps, { a.copy(pullUps = it) })
        Question.DAYS -> (0..6).map { n ->
            val now = a.weekdays.orEmpty()
            Option(weekdayName(n), null, n in now) { a = a.copy(weekdays = if (n in now) now - n else (now + n).sorted()) }
        }
        Question.MINUTES -> num(listOf(30 to R.string.tuup_gym_t30, 45 to R.string.tuup_gym_t45, 60 to R.string.tuup_gym_t60, 75 to R.string.tuup_gym_t75), a.minutes, { a.copy(minutes = it) })
        Question.FOCUS -> Focus.entries.map { f ->
            val now = a.focus.orEmpty()
            Option(uiString(f.label), null, f in now) { a = a.copy(focus = if (f in now) now - f else (now + f).takeLast(2)) }
        }
        Question.PAIN -> Pain.entries.map { p ->
            val now = a.pain.orEmpty()
            Option(uiString(p.label), if (p == Pain.LOWER_BACK) uiString(R.string.tuup_gym_pain_back_s) else null, p in now) { a = a.copy(pain = if (p in now) now - p else now + p) }
        }
    }
    val several = q == Question.FOCUS || q == Question.PAIN || q == Question.DAYS
    ScreenScaffold(null) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BackButton { if (at > 0) at -= 1 else c.back() }
            FillBar((at + 1f) / maxOf(questions.size, 7), Palette.accent, Modifier.weight(1f), 6.dp)
            Note(uiString(R.string.tuup_x_of_y, at + 1, maxOf(questions.size, 7)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(uiString(if (q == Question.PLACE && a.goal == Goal.CALISTHENICS) R.string.tuup_gym_q_place_calis else q.title), style = NoopType.title1.copy(fontSize = NoopType.title1.fontSize * 1.15f, lineHeight = NoopType.title1.fontSize * 1.45f), color = Palette.textPrimary)
            q.hint?.let { Text(uiString(it), style = NoopType.body, color = Palette.textSecondary) }
        }
        val grid = q == Question.DAYS || q == Question.FOCUS
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            options.chunked(if (grid) 2 else 1).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { OptionBox(it, Modifier.weight(1f)) }
                    if (grid && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (several) {
            val none = q != Question.DAYS && if (q == Question.FOCUS) a.focus.isNullOrEmpty() else a.pain.isNullOrEmpty()
            val count = a.weekdays.orEmpty().size
            val ready = q != Question.DAYS || count in PlanMaker.DAYS
            val label = when {
                !ready -> if (count < PlanMaker.DAYS.first) R.string.tuup_gym_days_few else R.string.tuup_gym_days_many
                none -> if (q == Question.FOCUS) R.string.tuup_gym_focus_none else R.string.tuup_gym_pain_none
                at == questions.size - 1 -> R.string.tuup_gym_make_it
                else -> R.string.tuup_gym_go_on
            }
            if (ready) PrimaryPill(uiString(label), { at += 1 }, fill = Palette.accent)
            else Text(uiString(label), Modifier.fillMaxWidth().padding(top = 14.dp), style = NoopType.headline, color = Palette.textSecondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun OptionBox(o: Option, modifier: Modifier) = Row(
    modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).background(Palette.surfaceRaised)
        .border(2.dp, if (o.on) Palette.accent else Color.Transparent, RoundedCornerShape(16.dp))
        .clickable(role = Role.RadioButton, onClick = o.pick).padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(o.title, style = NoopType.title2, color = Palette.textPrimary)
        o.sub?.let { Text(it, style = NoopType.subhead, color = Palette.textSecondary) }
    }
    Box(Modifier.size(24.dp).clip(CircleShape).background(if (o.on) Palette.accent else Color.Transparent).border(2.dp, if (o.on) Palette.accent else Palette.textTertiary, CircleShape), contentAlignment = Alignment.Center) {
        if (o.on) Icon(TrainIcons.Check, null, tint = Palette.surfaceBase, modifier = Modifier.size(15.dp))
    }
}

/** Monday = 0. */
internal fun weekdayName(n: Int): String =
    DayOfWeek.of(n + 1).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()).substringBefore('-').capital()

private val swapsSaver = androidx.compose.runtime.saveable.mapSaver<Map<String, Int>>({ it }, { m -> m.mapValues { it.value as Int } })

@Composable
private fun MadePage(c: TrainContext, a: Answers, onRedo: () -> Unit, onBack: () -> Unit, onSaved: () -> Unit) {
    var swaps by rememberSaveable(stateSaver = swapsSaver) { mutableStateOf(emptyMap()) }
    var day by rememberSaveable { mutableStateOf(0) }
    val made = remember(a, swaps) { PlanMaker.make(c.catalog.picked, a, swaps) }
    val d = made.days[day.coerceIn(0, made.days.size - 1)]
    fun nameOf(x: MadeDay) = listOf(uiString(x.title), x.suffix).filter { it.isNotEmpty() }.joinToString(" ")
    ScreenScaffold(uiString(R.string.tuup_gym_made), leading = { BackButton(onBack) }, trailing = { TextLink(uiString(R.string.tuup_gym_redo), onClick = onRedo) }) {
        Text(uiString(R.string.tuup_gym_days_goal, made.days.size, uiString(goalWord(a.goal))), style = NoopType.body, color = Palette.textSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            made.days.forEachIndexed { i, x -> Choice(shortDay(LocalDate.now().with(DayOfWeek.of(x.weekday + 1))), i == day, Modifier.weight(1f)) { day = i } }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Head(nameOf(d)) { Note(uiString(R.string.tuup_gym_about_min_s, d.minutes)) }
                d.items.forEach { m ->
                    val e = c.catalog[m.item.exercise] ?: return@forEach
                    PlanItemRow(c, e, m.item, { c.go(TrainPage.exercise(e.id)) }) {
                        if (m.options > 1) SquareButton(TrainIcons.Swap, uiString(R.string.tuup_gym_swap_x, e.name), 44.dp) { swaps = swaps + (m.slot to (swaps[m.slot] ?: 0) + 1) }
                    }
                }
            }
        }
        val sets = remember(made) { TrainMath.credit(TrainMath.planPairs(made.days.flatMap { x -> x.items.map { it.item } }, c.catalog)) }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Head(uiString(R.string.tuup_gym_sets_week)) { Note(uiString(R.string.tuup_gym_goal_10)) }
                MuscleGroup.WITH_GOAL.forEach { SetsBar(uiString(it.label), sets.of(it)) }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                buildList {
                    if (a.place == Place.FLOOR) add(uiString(R.string.tuup_gym_w_floor))
                    if (a.place == Place.DUMBBELLS) add(uiString(R.string.tuup_gym_w_bench))
                    if (made.needsGap) add(uiString(R.string.tuup_gym_w_gap))
                    if (made.removedForPain > 0) add(uiString(R.string.tuup_gym_w_pain, made.removedForPain))
                    add(uiString(if (a.place == Place.GYM || a.place == Place.DUMBBELLS) R.string.tuup_gym_w_up else R.string.tuup_gym_w_harder))
                }.forEach { Text(it, style = NoopType.body, color = Palette.textPrimary) }
            }
        }
        var replace by rememberSaveable { mutableStateOf(true) }
        if (c.data.plans.isNotEmpty()) SetGroup(null, { SetSwitch(uiString(R.string.tuup_gym_replace), uiString(R.string.tuup_gym_replace_n), replace) { replace = it } })
        PrimaryPill(uiString(R.string.tuup_gym_save_plan), {
            val plans = made.days.map { Plan(TrainStore.newId(), nameOf(it), it.items.map(MadeItem::item)) }
            val old = if (replace) c.data.plans.map { it.id } else emptyList()
            c.hub.edit {
                savePlans(plans)
                changeSettings { s ->
                    // The chosen days train, the others rest. Any day can be changed with a tap.
                    val week = List(7) { n -> made.days.indexOfFirst { it.weekday == n }.let { if (it >= 0) DayMark.Workout(plans[it].id) else DayMark.Rest } }
                    // The same answers are a good start for the scores.
                    val level = a.level ?: a.pushUps ?: s.level
                    s.copy(place = a.place ?: s.place, level = level, pain = a.pain.orEmpty().toSet(), week = week, dates = s.dates.filterKeys { it.isBefore(LocalDate.now()) })
                }
                old.forEach { deletePlan(it) }
            }
            onSaved()
        }, fill = Palette.accent)
        Words(R.string.tuup_gym_save_note)
    }
}

private fun goalWord(g: Goal?): Int = when (g) {
    Goal.STRENGTH -> R.string.tuup_gym_for_strength
    Goal.LEAN -> R.string.tuup_gym_for_lean
    Goal.CALISTHENICS -> R.string.tuup_gym_for_calis
    else -> R.string.tuup_gym_for_muscle
}

@Composable
internal fun PlanItemRow(c: TrainContext, e: Exercise, item: PlanItem, onOpen: () -> Unit, trailing: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 70.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onOpen), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ExerciseThumb(e)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(e.name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${item.sets} \u00d7 ${TrainText.range(androidx.compose.ui.platform.LocalContext.current, item.low, item.high, e.timed)} \u00b7 ${uiString(R.string.tuup_gym_rest_x, TrainText.rest(item.rest))}",
                style = NoopType.subhead, color = Palette.textPrimary,
            )
            MuscleLine(e)
        }
    }
    trailing()
}

// MARK: A workout by hand

private const val NEW_ITEM = -1

private val planSaver = androidx.compose.runtime.saveable.listSaver<List<PlanItem>, String>(
    { l -> l.map { "${it.exercise}|${it.sets}|${it.low}|${it.high}|${it.rest}" } },
    { l -> l.map { t -> t.split('|').let { PlanItem(it[0], it[1].toInt(), it[2].toInt(), it[3].toInt(), it[4].toInt()) } } },
)

@Composable
internal fun PlanPage(c: TrainContext, id: String) {
    val planId = rememberSaveable { id.ifEmpty { TrainStore.newId() } }
    val saved = c.data.plan(planId)
    var name by rememberSaveable { mutableStateOf(saved?.name ?: uiString(R.string.tuup_gym_plan_n, c.data.plans.size + 1)) }
    var items by rememberSaveable(stateSaver = planSaver) { mutableStateOf(saved?.items.orEmpty()) }
    /** The exercise being swapped, or [NEW_ITEM] while adding. */
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    var open by rememberSaveable { mutableStateOf(-1) }
    var deleting by remember { mutableStateOf(false) }
    val start = rememberStart(c)
    // An exercise's own page can add it to this workout while it is open here.
    var known by rememberSaveable(stateSaver = planSaver) { mutableStateOf(saved?.items.orEmpty()) }
    LaunchedEffect(saved?.items) { saved?.items?.let { if (it != known) { items = it; known = it } } }
    val changed = items != saved?.items.orEmpty() || (saved != null && name != saved.name)
    val plan = Plan(planId, name.trim().ifEmpty { uiString(R.string.tuup_gym_plan_n, 1) }, items)
    // Leaving keeps what was built: there is no moment to lose it by forgetting a button.
    val keep = { if (changed && items.isNotEmpty()) { known = items; c.hub.edit { savePlans(listOf(plan)) } } }
    val leave = { keep(); c.back() }
    picking?.let { at ->
        val old = items.getOrNull(at)
        val before = rememberSaveable { items.size }
        // Sets of a workout already done this week are in its history; counting the plan too would double them.
        val done = TrainMath.inWeek(c.data.workouts, LocalDate.now()).any { it.planId == planId }
        ExercisePicker(
            c, { picking = null },
            Picking(
                items.mapTo(HashSet()) { it.exercise }, if (done) emptyList() else items.map { it.exercise to it.sets }, old?.let { c.catalog[it.exercise] },
                done = if (items.size > before) uiString(R.string.tuup_gym_c_back_n, items.size - before) else uiString(R.string.tuup_gym_c_back),
            ) { e ->
                val new = PlanMaker.defaults(e, c.data.settings.rest)
                if (old != null) {
                    val sameKind = c.catalog[old.exercise]?.timed == e.timed && e.kind == ExerciseKind.STRENGTH
                    items = items.toMutableList().also { it[at] = if (sameKind) old.copy(exercise = e.id) else new }
                    picking = null
                } else items = if (items.any { it.exercise == e.id }) items.filterNot { it.exercise == e.id } else items + new
            },
        )
        return
    }
    BackHandler { leave() }
    ScreenScaffold(uiString(if (saved == null) R.string.tuup_gym_new_plan else R.string.tuup_gym_edit_plan), leading = { BackButton(leave) }, trailing = {
        if (saved != null) TextLink(uiString(R.string.tuup_gym_delete), Palette.statusCritical) { deleting = true }
    }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surfaceRaised).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Words(R.string.tuup_gym_name)
            androidx.compose.foundation.text.BasicTextField(
                name, { name = it.take(40) }, Modifier.fillMaxWidth().padding(top = 2.dp), textStyle = NoopType.title2.copy(color = Palette.textPrimary), singleLine = true,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.accent),
            )
        }
        if (items.isNotEmpty()) NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_which_days))
                val mark = DayMark.Workout(planId)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    (0..6).forEach { n ->
                        val on = c.data.settings.week[n] == mark
                        DayToggle(n, on, Modifier.weight(1f)) {
                            keep()
                            c.hub.edit { changeSettings { s -> s.copy(week = s.week.toMutableList().also { it[n] = if (on) DayMark.Rest else mark }) } }
                        }
                    }
                }
                Words(R.string.tuup_gym_which_days_n)
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Head(uiString(R.string.tuup_gym_exercises)) { if (items.isNotEmpty()) Note(uiString(R.string.tuup_gym_about_min_s, c.minutes(items))) }
                if (items.isEmpty()) Words(R.string.tuup_gym_empty_plan)
                items.forEachIndexed { i, item ->
                    val e = c.catalog[item.exercise] ?: return@forEachIndexed
                    if (i > 0) RowLine()
                    PlanItemRow(c, e, item, { open = if (open == i) -1 else i }) {
                        Icon(if (open == i) TrainIcons.Up else TrainIcons.Down, null, tint = Palette.textSecondary, modifier = Modifier.size(22.dp))
                    }
                    if (open == i) ItemEditor(
                        e, item, i > 0, i < items.lastIndex,
                        change = { n -> items = items.toMutableList().also { it[i] = n } },
                        move = { by -> items = items.toMutableList().also { it.add(i + by, it.removeAt(i)) }; open = i + by },
                        remove = { items = items.filterIndexed { n, _ -> n != i }; open = -1 },
                        show = { keep(); c.go(TrainPage.exercise(e.id)) },
                        swap = { picking = i },
                    )
                }
                QuietButton(uiString(R.string.tuup_gym_add_exercise), Modifier.fillMaxWidth(), TuupIcons.Plus) { picking = NEW_ITEM }
            }
        }
        if (items.isNotEmpty()) {
            val sets = TrainMath.credit(TrainMath.planPairs(items, c.catalog))
            val pairs = TrainMath.planPairs(items, c.catalog)
            NoopCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Head(uiString(R.string.tuup_gym_muscles_here)) { Note(uiString(R.string.tuup_gym_sets)) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val main = regionsOf(pairs, true)
                        BodyPair(150.dp, uiString(R.string.tuup_gym_muscles_here), color = exerciseColor(main, regionsOf(pairs, false) - main))
                        MuscleTotals(sets, Modifier.weight(1f))
                    }
                }
            }
            PrimaryPill(uiString(R.string.tuup_gym_begin), { keep(); start(plan) }, fill = Palette.accent)
            if (changed) QuietButton(uiString(R.string.tuup_gym_save), Modifier.fillMaxWidth(), onClick = leave)
        }
    }
    if (deleting) Confirm(R.string.tuup_gym_delete_q, R.string.tuup_gym_delete_n, R.string.tuup_gym_delete, { deleting = false }) { c.hub.edit { deletePlan(planId) }; c.back() }
}

@Composable
private fun DayToggle(n: Int, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) TrainColors.main else Palette.surfaceInset)
        .toggleable(on, role = Role.Checkbox) { onClick() }.semantics { contentDescription = weekdayName(n) },
    contentAlignment = Alignment.Center,
) {
    Text(shortDay(LocalDate.now().with(DayOfWeek.of(n + 1))), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = if (on) Palette.surfaceBase else Palette.textPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
}

/** Muscles with their sets, main ones first. */
@Composable
internal fun MuscleTotals(sets: Map<MuscleGroup, MuscleSets>, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val order = sets.entries.sortedWith(compareByDescending<Map.Entry<MuscleGroup, MuscleSets>> { it.value.main > 0 }.thenByDescending { it.value.total })
    order.take(6).forEach { (g, v) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(if (v.main > 0) TrainColors.main else TrainColors.helps, 10.dp)
            Text(uiString(g.label), Modifier.weight(1f), style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(TrainText.number(v.total), style = NoopType.number(16f), color = Palette.textPrimary)
        }
    }
    if (sets.values.any { it.helped > 0 }) Text(uiString(R.string.tuup_gym_blue_half), style = NoopType.caption, color = Palette.textSecondary)
}

@Composable
internal fun Confirm(title: Int, text: Int, yes: Int, onClose: () -> Unit, onYes: () -> Unit) = androidx.compose.material3.AlertDialog(
    onDismissRequest = onClose, containerColor = Palette.surfaceRaised, tonalElevation = 0.dp,
    title = { Text(uiString(title), style = NoopType.title2, color = Palette.textPrimary) },
    text = { Text(uiString(text), style = NoopType.body, color = Palette.textSecondary) },
    confirmButton = { TextLink(uiString(yes), Palette.statusCritical) { onClose(); onYes() } },
    dismissButton = { Box(Modifier.padding(end = 16.dp)) { TextLink(uiString(R.string.tuup_gym_cancel), Palette.textPrimary, onClick = onClose) } },
)

@Composable
private fun ItemEditor(e: Exercise, item: PlanItem, up: Boolean, down: Boolean, change: (PlanItem) -> Unit, move: (Int) -> Unit, remove: () -> Unit, show: () -> Unit, swap: () -> Unit) =
    Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Amount(uiString(R.string.tuup_gym_sets_title), item.sets.toString()) { change(item.copy(sets = (item.sets + it).coerceIn(1, 12))) }
        // Long efforts move by the minute, holds by five seconds, repetitions one by one.
        val step = if (!e.timed) 1 else if (item.low >= 120) 60 else 5
        Amount(uiString(if (e.timed) R.string.tuup_gym_time else R.string.tuup_gym_reps_title), TrainText.range(androidx.compose.ui.platform.LocalContext.current, item.low, item.high, e.timed)) {
            val low = (item.low + it * step).coerceIn(if (e.timed) step else 1, 7200)
            change(item.copy(low = low, high = low + (item.high - item.low)))
        }
        Amount(uiString(R.string.tuup_gym_rest_title), TrainText.rest(item.rest)) { change(item.copy(rest = (item.rest + it * 15).coerceIn(15, 600))) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(uiString(R.string.tuup_gym_see_how), Modifier.weight(1f), onClick = show)
            QuietButton(uiString(R.string.tuup_gym_c_swap), Modifier.weight(1f), TrainIcons.Swap, onClick = swap)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            SquareButton(TrainIcons.Up, uiString(R.string.tuup_gym_move_up), enabled = up) { move(-1) }
            SquareButton(TrainIcons.Down, uiString(R.string.tuup_gym_move_down), enabled = down) { move(1) }
            SquareButton(TrainIcons.Close, uiString(R.string.tuup_gym_remove), tint = Palette.statusCritical, onClick = remove)
        }
    }

/** A name, a value and minus and plus around it. */
@Composable
internal fun Amount(name: String, value: String, change: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(name, Modifier.weight(1f), style = NoopType.body, color = Palette.textPrimary)
    SquareButton(TuupIcons.Minus, uiString(R.string.tuup_gym_less_x, name), 44.dp) { change(-1) }
    Text(value, Modifier.widthIn(min = 76.dp), style = NoopType.number(17f), color = Palette.textPrimary, textAlign = TextAlign.Center, maxLines = 1)
    SquareButton(TuupIcons.Plus, uiString(R.string.tuup_gym_more_x, name), 44.dp) { change(1) }
}

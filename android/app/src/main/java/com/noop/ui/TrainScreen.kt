package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.NoopApplication
import com.noop.R
import com.noop.train.DayMark
import com.noop.train.Exercises
import com.noop.train.MuscleGroup
import com.noop.train.Plan
import com.noop.train.PlanItem
import com.noop.train.PlanMaker
import com.noop.train.TrainData
import com.noop.train.TrainHub
import com.noop.train.TrainMath
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Whether the tab shows, and what the notification asked to open. */
object TrainTab {
    var on by mutableStateOf(false)
        private set
    /** The person tapped the workout's notification. */
    var openWorkout by mutableStateOf(false)

    private const val KEY = "tup.train.tab"

    fun load(context: android.content.Context) { on = NoopPrefs.of(context).getBoolean(KEY, false) }

    fun set(context: android.content.Context, value: Boolean) {
        NoopPrefs.of(context).edit().putBoolean(KEY, value).apply()
        on = value
    }

    fun read(intent: android.content.Intent?) {
        if (intent == null || intent.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.getBooleanExtra(com.noop.train.TrainService.EXTRA_OPEN, false)) openWorkout = true
    }
}

/** Pages of the tab, as "name" or "name:argument", so the whole path survives the phone being turned. */
internal object TrainPage {
    const val HOME = "home"
    const val RUN = "run"
    const val DONE = "done"
    const val MAKE = "make"
    const val LIST = "list"
    const val LADDERS = "ladders"
    const val MUSCLES = "muscles"
    const val DAYS = "days"
    fun exercise(id: String) = "exercise:$id"
    fun progress(id: String) = "progress:$id"
    fun plan(id: String) = "plan:$id"
    fun workout(id: String) = "workout:$id"
}

/** What every page of the tab needs. */
internal class TrainContext(val hub: TrainHub, val data: TrainData, val catalog: Exercises.Catalog, val go: (String) -> Unit, val back: () -> Unit) {
    fun timed(id: String): Boolean = catalog[id]?.timed == true
    fun minutes(items: List<PlanItem>): Int = PlanMaker.minutes(items, ::timed)
}

@Composable
internal fun TrainScreen(vm: AppViewModel, start: String? = null, onOpenLive: () -> Unit) {
    val context = LocalContext.current
    val hub = remember { (context.applicationContext as NoopApplication).training }
    LaunchedEffect(Unit) { hub.prepare() }
    val data by hub.store.data.collectAsStateWithLifecycle()
    val session by hub.session.collectAsStateWithLifecycle()
    val finished by hub.finished.collectAsStateWithLifecycle()
    val catalog = rememberCatalog()?.let { base -> remember(base, data.settings.own) { base.with(data.settings.own) } }
    var path by rememberSaveable { mutableStateOf(listOfNotNull(TrainPage.HOME, start)) }
    val page = path.last()
    val go = { to: String -> path = path + to }
    val back = { if (path.size > 1) path = path.dropLast(1) }
    BackHandler(path.size > 1) { back() }

    LaunchedEffect(TrainTab.openWorkout) {
        if (TrainTab.openWorkout) {
            TrainTab.openWorkout = false
            hub.restore()
            if (hub.session.value != null) path = listOf(TrainPage.HOME, TrainPage.RUN)
        }
    }
    // The workout ended, here or by itself: show how it went instead of an empty page.
    LaunchedEffect(finished) { if (finished != null) path = listOf(TrainPage.HOME, TrainPage.DONE) }
    LaunchedEffect(session == null, page) { if (session == null && page == TrainPage.RUN && finished == null) back() }

    if (catalog == null || !data.ready) {
        ScreenScaffold(uiString(R.string.tuup_gym_tab)) {}
        return
    }
    val c = TrainContext(hub, data, catalog, go, back)
    val kept = rememberSaveableStateHolder()
    kept.SaveableStateProvider(path.size.toString() + page) {
        val argument = page.substringAfter(':', "")
        when (page.substringBefore(':')) {
            TrainPage.RUN -> session?.let { RunPage(c, it) }
            TrainPage.DONE -> finished?.let { f -> SummaryPage(c, f, fresh = true) { hub.clearFinished(); path = listOf(TrainPage.HOME) } }
            TrainPage.MAKE -> MakePage(c) { path = listOf(TrainPage.HOME) }
            TrainPage.LIST -> ExerciseListPage(c)
            TrainPage.LADDERS -> LaddersPage(c)
            TrainPage.MUSCLES -> MusclesPage(c)
            TrainPage.DAYS -> DaysPage(c)
            "exercise" -> catalog[argument]?.let { ExercisePage(c, it) }
            "progress" -> catalog[argument]?.let { ProgressPage(c, it) }
            "plan" -> PlanPage(c, argument)
            "workout" -> WorkoutPage(c, argument)
            else -> TrainHome(vm, c, running = session != null, onOpenLive)
        }
    }
}

// MARK: First page

@Composable
private fun TrainHome(vm: AppViewModel, c: TrainContext, running: Boolean, onOpenLive: () -> Unit) {
    val today = LocalDate.now()
    var picking by remember { mutableStateOf<LocalDate?>(null) }
    ScreenScaffold(
        uiString(R.string.tuup_gym_tab),
        trailing = { TextLink(uiString(R.string.tuup_gym_history)) { c.go(TrainPage.DAYS) } },
    ) {
        if (running) RunningCard(c) else TodayCard(vm, c, today) { picking = today }
        WeekCard(c, today) { picking = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Shortcut(TrainIcons.Ask, R.string.tuup_gym_make, Modifier.weight(1f)) { c.go(TrainPage.MAKE) }
            Shortcut(TrainIcons.List, R.string.tuup_gym_exercises, Modifier.weight(1f)) { c.go(TrainPage.LIST) }
            Shortcut(TrainIcons.Bar, R.string.tuup_gym_calisthenics, Modifier.weight(1f)) { c.go(TrainPage.LADDERS) }
        }
        TrainMapCard(c, today)
        PlansCard(c, today)
        MusclesCard(c, today)
        SportsCard(vm, onOpenLive)
    }
    picking?.let { DaySheet(c, it) { picking = null } }
}

@Composable
private fun RunningCard(c: TrainContext) {
    val s = c.hub.session.collectAsStateWithLifecycle().value ?: return
    NoopCard(tint = Palette.chargeColor) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(uiString(R.string.tuup_gym_running), style = NoopType.subhead, color = Palette.chargeColor)
            Text(s.name, style = NoopType.title1, color = Palette.textPrimary)
            Text(uiString(R.string.tuup_gym_sets_of, s.setsDone, s.setsPlanned), style = NoopType.body, color = Palette.textSecondary)
            PrimaryPill(uiString(R.string.tuup_gym_continue), { c.go(TrainPage.RUN) }, fill = Palette.accent)
        }
    }
}

@Composable
private fun TodayCard(vm: AppViewModel, c: TrainContext, today: LocalDate, onMark: () -> Unit) {
    val start = rememberStart(c)
    val recovery = vm.today.collectAsStateWithLifecycle().value?.recovery
    val mark = c.data.mark(today)
    val done = c.data.workoutsOn(today).firstOrNull()
    val plan = c.data.planFor(today)
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                done != null -> {
                    val pairs = TrainMath.pairs(listOf(done), c.catalog)
                    TodayTop(R.string.tuup_gym_today_done, done.name.ifEmpty { uiString(R.string.tuup_gym_free) }, listOf(setsWord(done.sets.size), "${((done.end - done.start) / 60.0).roundToInt()} min"), regionsOf(pairs, true), regionsOf(pairs, false), Palette.chargeColor)
                    QuietButton(uiString(R.string.tuup_gym_see_summary), Modifier.fillMaxWidth()) { c.go(TrainPage.workout(done.id)) }
                }
                mark == DayMark.Rest -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TileIcon(TuupIcons.Seat, TrainColors.rest, size = 52.dp)
                        Column(Modifier.weight(1f)) {
                            Text(uiString(R.string.tuup_gym_rest_today), style = NoopType.title1, color = Palette.textPrimary)
                            Text(nextTraining(c, today), style = NoopType.body, color = Palette.textSecondary)
                        }
                    }
                    if (plan != null) QuietButton(uiString(R.string.tuup_gym_train_anyway), Modifier.fillMaxWidth()) { start(plan) }
                }
                plan == null -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(uiString(R.string.tuup_gym_first_title), style = NoopType.title1.copy(lineHeight = NoopType.title1.fontSize * 1.25f), color = Palette.textPrimary)
                            Text(uiString(R.string.tuup_gym_first_text), style = NoopType.body, color = Palette.textSecondary)
                        }
                        BodySide(false, 170.dp) { if (it in setOf("chest", "quadriceps", "abdominals")) TrainColors.main else TrainColors.idle }
                    }
                    PrimaryPill(uiString(R.string.tuup_gym_make_mine), { c.go(TrainPage.MAKE) }, fill = Palette.accent)
                }
                else -> {
                    val pairs = TrainMath.planPairs(plan.items, c.catalog)
                    TodayTop(
                        if (mark is DayMark.Workout) R.string.tuup_gym_today else R.string.tuup_gym_suggested, plan.name,
                        listOf("${uiString(R.string.tuup_gym_n_exercises, plan.items.size)} \u00b7 ${setsWord(plan.items.sumOf { it.sets })}", uiString(R.string.tuup_gym_about_min, c.minutes(plan.items))),
                        regionsOf(pairs, true), regionsOf(pairs, false),
                    ) {
                        recovery?.let {
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Dot(Palette.recoveryColor(it), 9.dp)
                                Text(uiString(R.string.tuup_gym_recovery, it.roundToInt()), style = NoopType.headline, color = Palette.recoveryColor(it))
                            }
                        }
                    }
                    PrimaryPill(uiString(R.string.tuup_gym_begin), { start(plan) }, fill = Palette.accent)
                }
            }
        }
    }
}

@Composable
private fun TodayTop(label: Int, title: String, lines: List<String>, main: Set<String>, helps: Set<String>, tint: Color = Palette.textSecondary, extra: @Composable () -> Unit = {}) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(uiString(label), style = NoopType.subhead.copy(fontWeight = FontWeight.Medium), color = tint)
            Text(title, style = NoopType.title1.copy(fontSize = NoopType.title1.fontSize * 1.1f, lineHeight = NoopType.title1.fontSize * 1.35f), color = Palette.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            lines.forEach { Text(it, style = NoopType.body, color = Palette.textSecondary) }
            extra()
        }
        BodySide(showsBack(main), 180.dp, color = exerciseColor(main, helps - main))
    }

/** Main or helping body parts over a whole workout. */
internal fun regionsOf(pairs: List<Pair<com.noop.train.Exercise, Int>>, main: Boolean): Set<String> =
    pairs.filter { it.first.kind == com.noop.train.ExerciseKind.STRENGTH }.flatMapTo(LinkedHashSet()) { if (main) it.first.regions else it.first.alsoRegions }

internal fun setsWord(n: Int): String = if (n == 1) uiString(R.string.tuup_gym_one_set) else uiString(R.string.tuup_gym_n_sets, n)

private fun nextTraining(c: TrainContext, today: LocalDate): String {
    val next = (1L..7L).map { today.plusDays(it) }.firstOrNull { c.data.mark(it) is DayMark.Workout || c.data.mark(it) == DayMark.Train }
        ?: return uiString(R.string.tuup_gym_rest_text)
    val day = if (next == today.plusDays(1)) uiString(R.string.tuup_gym_tomorrow) else next.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    val name = (c.data.mark(next) as? DayMark.Workout)?.let { c.data.plan(it.planId)?.name }
    return if (name != null) uiString(R.string.tuup_gym_next_named, day, name) else uiString(R.string.tuup_gym_next_plain, day)
}

/** Asks to show notifications the first time, because the clock on the locked screen is one. */
@Composable
internal fun rememberStart(c: TrainContext): (Plan) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<Plan?>(null) }
    val begin = { p: Plan -> c.hub.start(p); c.go(TrainPage.RUN) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        waiting?.let(begin); waiting = null
    }
    return { plan ->
        val need = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (need) { waiting = plan; ask.launch(android.Manifest.permission.POST_NOTIFICATIONS) } else begin(plan)
    }
}

@Composable
private fun Shortcut(icon: ImageVector, label: Int, modifier: Modifier, onClick: () -> Unit) = TapCard(onClick, modifier) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = Palette.accent, modifier = Modifier.size(26.dp))
        Text(uiString(label), style = NoopType.subhead.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
    }
}

@Composable
private fun PlansCard(c: TrainContext, today: LocalDate) = NoopCard {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Head(uiString(R.string.tuup_gym_my_plans)) { TextLink(uiString(R.string.tuup_gym_build), Palette.accent, TuupIcons.Plus) { c.go(TrainPage.plan("")) } }
        if (c.data.plans.isEmpty()) Words(R.string.tuup_gym_no_plans)
        c.data.plans.forEachIndexed { i, p ->
            if (i > 0) RowLine()
            val pairs = TrainMath.planPairs(p.items, c.catalog)
            val main = regionsOf(pairs, true)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { c.go(TrainPage.plan(p.id)) }.heightIn(min = 60.dp).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(44.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surfaceInset), contentAlignment = Alignment.Center) {
                    BodySide(showsBack(main), 46.dp, color = exerciseColor(main, emptySet()))
                }
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val last = c.data.workouts.firstOrNull { it.planId == p.id }?.day()
                    Text(
                        c.data.settings.week.indices.filter { c.data.settings.week[it] == DayMark.Workout(p.id) }.joinToString(", ") { shortDay(TrainMath.weekStart(today).plusDays(it.toLong())) }.let { if (it.isEmpty()) "" else "$it \u00b7 " } +
                            uiString(R.string.tuup_gym_n_exercises, p.items.size) + (last?.let { " \u00b7 " + agoWord(it, today) } ?: ""),
                        style = NoopType.subhead, color = Palette.textSecondary, maxLines = 1,
                    )
                }
                Chevron()
            }
        }
    }
}

internal fun agoWord(day: LocalDate, today: LocalDate): String {
    val n = java.time.temporal.ChronoUnit.DAYS.between(day, today)
    return when {
        n <= 0 -> uiString(R.string.tuup_aj_today)
        n == 1L -> uiString(R.string.tuup_aj_yesterday)
        else -> uiString(R.string.tuup_gym_days_ago, n)
    }
}

@Composable
private fun MusclesCard(c: TrainContext, today: LocalDate) {
    val pairs = remember(c.data.workouts, today) { TrainMath.pairs(TrainMath.inWeek(c.data.workouts, today), c.catalog) }
    val sets = TrainMath.credit(pairs)
    val regions = TrainMath.regions(pairs)
    TapCard({ c.go(TrainPage.MUSCLES) }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head(uiString(R.string.tuup_gym_week_muscles)) { Chevron() }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BodyPair(128.dp, uiString(R.string.tuup_gym_week_muscles)) { TrainColors.heat(regions[it] ?: 0.0) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    MuscleGroup.WITH_GOAL.sortedByDescending { sets.of(it) }.take(6).forEach { SetsBar(uiString(it.label), sets.of(it), 98.dp) }
                }
            }
            RowLine()
            MissingWords(sets, pairs.isEmpty())
        }
    }
}

@Composable
internal fun MissingWords(sets: Map<MuscleGroup, com.noop.train.MuscleSets>, empty: Boolean) = Column {
    val missing = MuscleGroup.WITH_GOAL.filter { sets.of(it) < TrainMath.WEEK_GOAL / 2 }.sortedBy { sets.of(it) }
    when {
        empty -> Words(R.string.tuup_gym_week_empty)
        missing.isEmpty() -> Text(uiString(R.string.tuup_gym_week_ok), style = NoopType.headline, color = Palette.chargeColor)
        else -> {
            Words(R.string.tuup_gym_missing)
            Text(groupNames(missing.take(4)) + if (missing.size > 4) uiString(R.string.tuup_gym_and_more, missing.size - 4) else "", style = NoopType.headline, color = Palette.statusWarning)
        }
    }
}

@Composable
private fun SportsCard(vm: AppViewModel, onOpenLive: () -> Unit) {
    var starting by remember { mutableStateOf<String?>(null) }
    val active by vm.activeWorkout.collectAsStateWithLifecycle()
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Head(uiString(R.string.tuup_gym_sports))
            if (active != null) {
                QuietButton(uiString(R.string.tuup_gym_running), Modifier.fillMaxWidth(), color = Palette.accent) { vm.openActiveWorkout(); onOpenLive() }
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Running" to R.string.tuup_gym_run, "Walking" to R.string.tuup_gym_walk, "Cycling" to R.string.tuup_gym_bike, "" to R.string.tuup_gym_more).forEach { (sport, label) ->
                    Column(
                        Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset).clickable(role = Role.Button) { starting = sport },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                    ) {
                        Icon(if (sport.isEmpty()) Icons.Outlined.MoreHoriz else sportIcon(sport), null, tint = TrainColors.main, modifier = Modifier.size(24.dp))
                        Text(uiString(label), style = NoopType.overline, color = Palette.textPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                    }
                }
            }
        }
    }
    starting?.let { StartWorkoutSheet(vm, initialSport = it, onDismiss = { starting = null }) }
}

// MARK: Training and rest days

/** The seven days of this week: done, to do, or rest. Tapping one says what it is. */
@Composable
private fun WeekCard(c: TrainContext, today: LocalDate, onPick: (LocalDate) -> Unit) = NoopCard {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Head(uiString(R.string.tuup_gym_my_week)) {
            val planned = (0L..6L).map { TrainMath.weekStart(today).plusDays(it) }.count { c.data.mark(it).let { m -> m != null && m != DayMark.Rest } }
            val done = TrainMath.inWeek(c.data.workouts, today).map { it.day() }.distinct().size
            if (planned > 0 || done > 0) Note(if (planned > 0) uiString(R.string.tuup_gym_done_of, done, maxOf(planned, done)) else uiString(R.string.tuup_gym_done_n, done))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0L..6L).forEach { n -> val day = TrainMath.weekStart(today).plusDays(n); DayBox(c, day, today, Modifier.weight(1f), true) { onPick(day) } }
        }
        if (!c.data.settings.anyMark && c.data.settings.dates.isEmpty()) Words(R.string.tuup_gym_week_hint)
        else Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend(Palette.chargeColor, R.string.tuup_gym_day_done)
            Legend(TrainColors.main, R.string.tuup_gym_day_train)
            Legend(TrainColors.rest, R.string.tuup_gym_day_rest)
        }
    }
}

@Composable
internal fun Legend(color: Color, text: Int) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    Dot(color); Text(uiString(text), style = NoopType.overline, color = Palette.textSecondary)
}

@Composable
internal fun DayBox(c: TrainContext, day: LocalDate, today: LocalDate, modifier: Modifier, letter: Boolean, onClick: () -> Unit) {
    val done = c.data.workouts.any { it.day() == day }
    val mark = c.data.mark(day)
    val color = when {
        done -> Palette.chargeColor
        mark == DayMark.Rest -> TrainColors.rest
        mark != null -> if (day.isBefore(today)) Palette.textTertiary else TrainColors.main
        else -> null
    }
    val name = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + day.dayOfMonth + ". " +
        uiString(if (done) R.string.tuup_gym_day_done else if (mark == DayMark.Rest) R.string.tuup_gym_day_rest else if (mark != null) R.string.tuup_gym_day_train else R.string.tuup_gym_day_none)
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(Palette.surfaceInset)
            .then(if (day == today) Modifier.border(1.5.dp, Palette.textPrimary, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = name }
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (letter) Text(shortDay(day), style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
        Text(day.dayOfMonth.toString(), style = NoopType.number(15f), color = Palette.textPrimary)
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when {
                color == null -> Unit
                done -> Icon(TrainIcons.Check, null, tint = color, modifier = Modifier.size(18.dp))
                mark == DayMark.Rest -> Icon(TuupIcons.Minus, null, tint = color, modifier = Modifier.size(16.dp))
                else -> Icon(TrainIcons.Dumbbell, null, tint = color, modifier = Modifier.size(17.dp))
            }
        }
    }
}

internal fun shortDay(day: LocalDate): String =
    day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).trimEnd('.').replaceFirstChar { it.uppercase() }

/** Marks a day: which workout, just training, or rest; for that day only or for every week. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaySheet(c: TrainContext, day: LocalDate, onClose: () -> Unit) {
    var weekly by rememberSaveable(day) { mutableStateOf(true) }
    val now = c.data.mark(day)
    val done = c.data.workoutsOn(day)
    val weekday = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
    fun mark(m: DayMark?) {
        val everyWeek = weekly
        c.hub.edit { if (everyWeek) markWeekday(day, m) else markDay(day, m) }
        onClose()
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceRaised, tonalElevation = 0.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("${weekday.replaceFirstChar { it.uppercase() }}, ${dayAndMonth(day)}", style = NoopType.title2, color = Palette.textPrimary)
            done.forEach { w -> SetRow(w.name.ifEmpty { uiString(R.string.tuup_gym_free) }, uiString(R.string.tuup_gym_see_summary), icon = TrainIcons.Check, tint = Palette.chargeColor) { onClose(); c.go(TrainPage.workout(w.id)) } }
            SegmentedPillControl(
                listOf(true, false), weekly,
                { if (it) uiString(R.string.tuup_gym_every_week) else uiString(R.string.tuup_gym_only_day) },
                { weekly = it }, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true,
            )
            Column {
                c.data.plans.forEach { p ->
                    MarkRow(p.name, TrainIcons.Dumbbell, TrainColors.main, now == DayMark.Workout(p.id)) { mark(DayMark.Workout(p.id)) }
                    RowLine()
                }
                MarkRow(uiString(if (c.data.plans.isEmpty()) R.string.tuup_gym_mark_train else R.string.tuup_gym_mark_any), TrainIcons.Dumbbell, TrainColors.main, now == DayMark.Train) { mark(DayMark.Train) }
                RowLine()
                MarkRow(uiString(R.string.tuup_gym_mark_rest), TuupIcons.Minus, TrainColors.rest, now == DayMark.Rest) { mark(DayMark.Rest) }
                // Clearing one day cannot undo what is marked for every week, so it is only offered where it does something.
                if (if (weekly) now != null else c.data.settings.dates[day] != null) {
                    RowLine()
                    MarkRow(uiString(R.string.tuup_gym_mark_none), TrainIcons.Close, Palette.textSecondary, false) { mark(null) }
                }
            }
        }
    }
}

@Composable
private fun MarkRow(text: String, icon: ImageVector, tint: Color, on: Boolean, onClick: () -> Unit) =
    SetRow(text, icon = icon, tint = tint, chevron = false, trailing = { if (on) Icon(TrainIcons.Check, null, tint = Palette.accent, modifier = Modifier.size(22.dp)) }, onClick = onClick)

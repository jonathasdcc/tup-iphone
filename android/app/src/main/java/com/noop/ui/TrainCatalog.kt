package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.train.*
import java.text.Normalizer
import java.time.LocalDate

// The exercise catalogue: say what you want to train and get the exercises for it, best score first.

/** Picking exercises into a workout. Without it, the catalogue only shows them. */
internal class Picking(
    /** Already in the workout. */
    val chosen: Set<String>,
    /** Sets planned but not done yet, so choosing one muscle after another keeps the week in balance. */
    val planned: List<Pair<String, Int>>,
    /** The exercise that is leaving. */
    val replacing: Exercise? = null,
    /** The words on the button back to the workout. Null where one tap already goes back. */
    val done: String? = null,
    val pick: (Exercise) -> Unit,
)

/** What people train with. Narrows any list of the catalogue. */
private enum class Gear(val label: Int, val test: (Exercise) -> Boolean) {
    ALL(R.string.tuup_gym_all, { true }),
    DUMBBELLS(R.string.tuup_gym_f_dumbbells, { it.equipment == "dumbbell" }),
    BARBELL(R.string.tuup_gym_f_barbell, { it.equipment in setOf("barbell", "ez_bar", "trap_bar", "smith_machine", "plates") }),
    MACHINE(R.string.tuup_gym_f_machine, { it.equipment == "cable" || it.equipment.endsWith("machine") || it.equipment in setOf("leg_press", "leg_curl", "leg_extension", "hack_squat", "pec_deck") }),
    CALISTHENICS(R.string.tuup_gym_calisthenics, { it.calisthenics }),
    KETTLEBELL(R.string.tuup_gym_f_kettlebell, { it.equipment == "kettlebell" }),
    STRETCH(R.string.tuup_gym_f_stretch, { it.kind == ExerciseKind.STRETCH }),
    CARDIO(R.string.tuup_gym_f_cardio, { it.kind == ExerciseKind.CARDIO }),
}

/** Pages inside the catalogue, as text: "", "aim:SHOULDERS", "all:STRETCH", "show:bench-press", "make:" and "make:<id>". */
private object Shelf {
    const val HOME = ""
    fun aim(a: Aim) = "aim:" + a.text()
    fun all(g: Gear) = "all:" + g.name
    fun show(id: String) = "show:$id"
    fun make(id: String = "") = "make:$id"
}

private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

private fun weekSets(c: TrainContext, planned: List<Pair<String, Int>> = emptyList()): Map<Muscle, Double> =
    Scoring.setsByMuscle(weekPairs(c, planned))

private fun weekPairs(c: TrainContext, planned: List<Pair<String, Int>>): List<Pair<Exercise, Int>> =
    TrainMath.pairs(TrainMath.inWeek(c.data.workouts, LocalDate.now()), c.catalog) + planned.mapNotNull { (id, n) -> c.catalog[id]?.let { it to n } }

private fun aimFor(e: Exercise): Aim? = e.primary.firstOrNull()?.let { m -> Aim(m.group, Aim.Part.entries.firstOrNull { m in it.muscles }) }

@Composable
internal fun ExerciseListPage(c: TrainContext) {
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    ExercisePicker(c, c.back, null) { adding = it.id }
    adding?.let { id -> c.catalog[id]?.let { e -> AddToPlan(c, e) { adding = null } } }
}

/** @param onAdd what the plus does when nothing is being picked. */
@Composable
internal fun ExercisePicker(c: TrainContext, back: () -> Unit, picking: Picking?, onAdd: (Exercise) -> Unit = {}) {
    val first = remember { picking?.replacing?.let(::aimFor)?.let(Shelf::aim) ?: Shelf.HOME }
    var path by rememberSaveable { mutableStateOf(listOf(first)) }
    val go = { to: String -> path = path + to }
    val leave = { if (path.size > 1) path = path.dropLast(1) else back() }
    BackHandler { leave() }
    val kept = rememberSaveableStateHolder()
    val page = path.last()
    val use: (Exercise) -> Unit = { e -> if (picking != null) picking.pick(e) else onAdd(e) }
    val s = Shop(c, picking, go, leave, use)
    Box {
        kept.SaveableStateProvider(path.size.toString() + page.substringBefore('.')) {
            val argument = page.substringAfter(':', "")
            when (page.substringBefore(':')) {
                "aim" -> Aim.of(argument)?.let { a -> AimPage(s, a) { path = path.dropLast(1) + Shelf.aim(it) } }
                "all" -> AllPage(s, Gear.valueOf(argument))
                "show" -> c.catalog[argument]?.let { ShowPage(s, it, path.asReversed().firstNotNullOfOrNull { p -> if (p.startsWith("aim:")) Aim.of(p.drop(4)) else null } ?: aimFor(it)) }
                "make" -> OwnPage(c, c.data.settings.own.firstOrNull { it.id == argument }, leave) { made, new ->
                    path = path.dropLast(1)
                    if (new) { if (picking != null) use(made) else path = path + Shelf.show(made.id) }
                }
                else -> ShelfPage(s)
            }
        }
        val showing = if (page.startsWith("show:")) c.catalog[page.drop(5)] else null
        Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = Metrics.screenPadding).padding(bottom = 12.dp + BottomBarStyleStore.barHeightForContent())) {
            when {
                showing != null -> PrimaryPill(
                    uiString(if (picking?.replacing != null) R.string.tuup_gym_c_use else if (picking?.done != null && s.has(showing)) R.string.tuup_gym_c_take else R.string.tuup_gym_add_to_plan), { use(showing) },
                )
                page.startsWith("make:") || picking?.done == null || picking.replacing != null -> Unit
                else -> PrimaryPill(picking.done, back)
            }
        }
    }
}

/** What the catalogue's pages share. */
private class Shop(val c: TrainContext, val picking: Picking?, val go: (String) -> Unit, val back: () -> Unit, val use: (Exercise) -> Unit) {
    val settings get() = c.data.settings
    fun has(e: Exercise) = picking?.chosen?.contains(e.id) == true
}

/** Room for the button that floats over the end of a list. */
private fun LazyListScope.tail(s: Shop) { if (s.picking?.done != null) item { Spacer(Modifier.height(56.dp)) } }

// MARK: First page

@Composable
private fun ShelfPage(s: Shop) {
    val c = s.c
    var query by rememberSaveable { mutableStateOf("") }
    var tuning by rememberSaveable { mutableStateOf(false) }
    val names = rememberNames(c)
    val found = remember(query, names) {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) null else names.filter { (_, n) -> words.all { it in n } }.map { it.first }
    }
    val pairs = remember(c.data.workouts, c.catalog, s.picking?.planned) { weekPairs(c, s.picking?.planned.orEmpty()) }
    val sets = TrainMath.credit(pairs)
    val counts = remember(c.catalog) { c.catalog.all.filter { it.kind == ExerciseKind.STRENGTH }.flatMap { it.groups }.groupingBy { it }.eachCount() }
    val liked = s.settings.favorites.mapNotNull { c.catalog[it] }.filter { it in c.catalog.all }
    val own = c.catalog.all.filter { it.own }
    // With large letters a muscle's name needs the whole width.
    val across = if (LocalDensity.current.fontScale > 1.15f) 1 else 2
    LazyScreenScaffold(uiString(R.string.tuup_gym_c_title), rowSpacing = 10.dp, leading = { BackButton(s.back) }) {
        item { SearchBox(query) { query = it } }
        if (found != null) {
            if (found.isEmpty()) item { Words(R.string.tuup_gym_none_found) }
            items(found, { it.id }) { PlainRow(s, it) }
            tail(s)
            return@LazyScreenScaffold
        }
        item { TuneRow(s) { tuning = true } }
        if (pairs.isNotEmpty()) {
            val low = MuscleGroup.WITH_GOAL.filter { sets.of(it) < TrainMath.WEEK_GOAL }.sortedBy { sets.of(it) }.take(3)
            if (low.isNotEmpty()) item {
                NoopCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Head(uiString(R.string.tuup_gym_missing)) { Note(uiString(R.string.tuup_gym_goal_10)) }
                        low.forEach { g ->
                            Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button) { s.go(Shelf.aim(Aim(g))) }, contentAlignment = Alignment.Center) { SetsBar(uiString(g.label), sets.of(g)) }
                        }
                    }
                }
            }
        }
        val tiles = MuscleGroup.entries.filter { it.filter }
        items(tiles.chunked(across), { it.first().name }) { row ->
            TileRow(row.map { g -> { m -> MuscleTile(g, counts[g] ?: 0, m) { s.go(Shelf.aim(Aim(g))) } } })
        }
        item {
            TileRow(listOf(
                { m -> WordTile(R.string.tuup_gym_f_stretch, m) { s.go(Shelf.all(Gear.STRETCH)) } },
                { m -> WordTile(R.string.tuup_gym_f_cardio, m) { s.go(Shelf.all(Gear.CARDIO)) } },
            ))
        }
        item {
            TileRow(listOf(
                { m -> WordTile(R.string.tuup_gym_c_all, m) { s.go(Shelf.all(Gear.ALL)) } },
                { m -> WordTile(R.string.tuup_gym_c_make, m, plus = true) { s.go(Shelf.make()) } },
            ))
        }
        if (liked.isNotEmpty()) item { Head(uiString(R.string.tuup_gym_c_liked)) { Note(liked.size.toString()) } }
        items(liked, { "l" + it.id }) { PlainRow(s, it) }
        if (own.isNotEmpty()) item { Head(uiString(R.string.tuup_gym_c_own)) { Note(own.size.toString()) } }
        items(own, { "o" + it.id }) { PlainRow(s, it) }
        tail(s)
    }
    if (tuning) TuneSheet(s) { tuning = false }
}

@Composable
private fun rememberNames(c: TrainContext): List<Pair<Exercise, String>> {
    val portuguese = Exercises.portuguese
    return remember(c.catalog, portuguese) { c.catalog.all.map { it to plain(it.name) }.sortedBy { it.second } }
}

@Composable
private fun TileRow(tiles: List<@Composable (Modifier) -> Unit>) = Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    tiles.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
}

private fun Modifier.tile(onClick: () -> Unit) = clip(RoundedCornerShape(16.dp)).background(Palette.surfaceRaised).clickable(role = Role.Button, onClick = onClick)

@Composable
private fun MuscleTile(g: MuscleGroup, count: Int, modifier: Modifier, onClick: () -> Unit) = Row(
    modifier.tile(onClick).heightIn(min = 92.dp).padding(start = 6.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    BodyBit(g)
    Column(Modifier.weight(1f)) {
        Text(uiString(g.label), style = NoopType.headline, color = Palette.textPrimary, maxLines = 3)
        Text(count.toString(), style = NoopType.subhead, color = Palette.textSecondary)
    }
}

/** The half of the body where the muscle is, close enough to recognise. */
@Composable
private fun BodyBit(g: MuscleGroup) {
    val regions = remember(g) { Aim(g).muscles.mapTo(HashSet()) { it.region } }
    val low = g in setOf(MuscleGroup.GLUTES, MuscleGroup.QUADS, MuscleGroup.HAMSTRINGS, MuscleGroup.CALVES, MuscleGroup.ADDUCTORS)
    Box(Modifier.size(62.dp, 76.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.TopCenter) {
        BodySide(
            g == MuscleGroup.TRICEPS || showsBack(regions) || g == MuscleGroup.CALVES, 168.dp,
            // The drawing is taller and wider than its window on purpose.
            Modifier.wrapContentSize(Alignment.TopCenter, unbounded = true).offset(y = if (low) (-78).dp else (-14).dp),
        ) { if (it in regions) TrainColors.main else TrainColors.idle }
    }
}

@Composable
private fun WordTile(label: Int, modifier: Modifier, plus: Boolean = false, onClick: () -> Unit) = Row(
    modifier.tile(onClick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    if (plus) Icon(TuupIcons.Plus, null, tint = Palette.textPrimary, modifier = Modifier.size(22.dp))
    Text(uiString(label), Modifier.weight(1f), style = NoopType.headline, color = Palette.textPrimary, maxLines = 2)
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) Text(uiString(R.string.tuup_gym_search), style = NoopType.body, color = Palette.textSecondary)
            BasicTextField(
                query, onChange, Modifier.fillMaxWidth(), textStyle = NoopType.body.copy(color = Palette.textPrimary), singleLine = true, cursorBrush = SolidColor(Palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            )
        }
        if (query.isNotEmpty()) SquareButton(TrainIcons.Close, uiString(R.string.tuup_gym_c_clear)) { onChange("") }
    }
}

// MARK: Where, level and pain

@Composable
private fun TuneRow(s: Shop, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().tile(onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    val pain = if (s.settings.pain.isEmpty()) "" else " \u00b7 " + uiString(R.string.tuup_gym_c_pain_in, s.settings.pain.map { uiString(it.label).lowercase() }.joinToString(", "))
    Text("${uiString(s.settings.place.label)} \u00b7 ${uiString(LEVELS[s.settings.level - 1])}$pain", Modifier.weight(1f), style = NoopType.body, color = Palette.textPrimary)
    Text(uiString(R.string.tuup_gym_c_change), style = NoopType.body, color = Palette.textSecondary)
}

private val LEVELS = listOf(R.string.tuup_gym_c_lv1, R.string.tuup_gym_c_lv2, R.string.tuup_gym_c_lv3)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatalogSheet(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceRaised, tonalElevation = 0.dp) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun TuneSheet(s: Shop, onClose: () -> Unit) = CatalogSheet(onClose) {
    val now = s.settings
    fun set(change: (TrainSettings) -> TrainSettings) = s.c.hub.edit { changeSettings(change) }
    Head(uiString(R.string.tuup_gym_q_place))
    Choices { Place.entries.forEach { p -> Choice(uiString(p.label), now.place == p) { set { it.copy(place = p) } } } }
    Head(uiString(R.string.tuup_gym_c_level))
    Choices { LEVELS.forEachIndexed { i, l -> Choice(uiString(l), now.level == i + 1) { set { it.copy(level = i + 1) } } } }
    Head(uiString(R.string.tuup_gym_q_pain))
    Choices {
        Choice(uiString(R.string.tuup_gym_pain_none), now.pain.isEmpty()) { set { it.copy(pain = emptySet()) } }
        Pain.entries.forEach { p -> Choice(uiString(p.label), p in now.pain) { set { it.copy(pain = if (p in it.pain) it.pain - p else it.pain + p) } } }
    }
    PrimaryPill(uiString(R.string.tuup_gym_ok), onClose)
}

// MARK: One aim, best first

@Composable
private fun AimPage(s: Shop, aim: Aim, onAim: (Aim) -> Unit) {
    val c = s.c
    var gear by rememberSaveable { mutableStateOf(Gear.ALL) }
    var tuning by rememberSaveable { mutableStateOf(false) }
    var explaining by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable(aim.text()) { mutableIntStateOf(PAGE) }
    val planned = s.picking?.planned.orEmpty()
    val now = s.settings
    // The order holds still while exercises are being added, so rows do not jump from under the finger.
    // Coming back, or changing a filter, sorts them again.
    val ranked = remember(aim, now.place, now.level, now.pain, c.data.workouts, c.catalog) { Scoring.rank(c.catalog.all, aim, now.place, now.level, weekSets(c, planned), now.pain)
        .filter { it.first.id != s.picking?.replacing?.id } }
    val list = remember(ranked, gear) { ranked.filter { gear.test(it.first) } }
    val gears = remember(ranked) { Gear.entries.filter { g -> g == Gear.ALL || ranked.any { g.test(it.first) } } }
    val sets = TrainMath.credit(weekPairs(c, planned)).of(aim.group)
    val title = s.picking?.replacing?.let { uiString(R.string.tuup_gym_c_instead, it.name) } ?: uiString(aim.group.label)
    LazyScreenScaffold(title, rowSpacing = 10.dp, leading = { BackButton(s.back) }) {
        item {
            NoopCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BodyBit(aim.group)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val full = sets >= TrainMath.WEEK_GOAL
                        Text(uiString(if (s.picking == null) R.string.tuup_gym_this_week else R.string.tuup_gym_c_week_with), style = NoopType.subhead, color = Palette.textSecondary)
                        FillBar((sets / TrainMath.WEEK_GOAL).toFloat(), if (full) Palette.chargeColor else TrainColors.main, height = 8.dp)
                        Text(
                            if (full) uiString(R.string.tuup_gym_c_week_full, TrainText.number(sets)) else uiString(R.string.tuup_gym_c_week_left, TrainText.number(sets), TrainText.number(TrainMath.WEEK_GOAL)),
                            style = NoopType.headline, color = Palette.textPrimary,
                        )
                    }
                }
            }
        }
        if (aim.parts.isNotEmpty()) item {
            ChoiceRow {
                Choice(uiString(R.string.tuup_gym_c_whole), aim.part == null) { onAim(Aim(aim.group)) }
                aim.parts.forEach { p -> Choice(uiString(p.label), aim.part == p) { onAim(Aim(aim.group, p)) } }
            }
        }
        item { TuneRow(s) { tuning = true } }
        if (gears.size > 2) item { ChoiceRow { gears.forEach { g -> Choice(uiString(g.label), gear == g) { gear = g } } } }
        item { Head(uiString(R.string.tuup_gym_c_best)) { TextLink(uiString(R.string.tuup_gym_c_how_score)) { explaining = true } } }
        if (list.isEmpty()) item { Words(R.string.tuup_gym_c_none) }
        items(list.take(shown), { it.first.id }) { (e, score) -> ScoredRow(s, e, score) }
        if (list.size > shown) item { QuietButton(uiString(R.string.tuup_gym_c_see_more, list.size - shown), Modifier.fillMaxWidth()) { shown += PAGE * 2 } }
        tail(s)
    }
    if (tuning) TuneSheet(s) { tuning = false }
    if (explaining) HowSheet { explaining = false }
}

private const val PAGE = 12

@Composable
private fun ChoiceRow(content: @Composable RowScope.() -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

private fun scoreColor(total: Double): Color = if (total >= 8) Palette.chargeColor else if (total >= 6) Palette.statusWarning else Palette.textSecondary

@Composable
private fun ScoredRow(s: Shop, e: Exercise, score: Score) = CatalogRow(s, e, {
    MuscleLine(e)
    comfortWords(score.comfort, s.settings.pain, e)?.let { Text(it, style = NoopType.subhead, color = Palette.statusWarning) }
        ?: if (score.missing.isNotEmpty()) Text(uiString(R.string.tuup_gym_c_few), style = NoopType.subhead, color = Palette.textPrimary) else Unit
}) {
    val said = uiString(R.string.tuup_gym_c_score_n, TrainText.number(score.total))
    Text(
        TrainText.number(score.total), Modifier.widthIn(min = 38.dp).clearAndSetSemantics { contentDescription = said }, style = NoopType.number(23f), color = scoreColor(score.total), textAlign = TextAlign.End, maxLines = 1,
    )
}



@Composable
private fun PlainRow(s: Shop, e: Exercise) = CatalogRow(s, e, { MuscleLine(e) }) {}

@Composable
private fun CatalogRow(s: Shop, e: Exercise, words: @Composable ColumnScope.() -> Unit, side: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().tile { s.go(Shelf.show(e.id)) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    ExerciseThumb(e)
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(e.name, style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        words()
    }
    side()
    PickButton(s, e)
}

@Composable
private fun PickButton(s: Shop, e: Exercise) = when {
    s.picking?.replacing != null -> SquareButton(TrainIcons.Swap, uiString(R.string.tuup_gym_c_use_x, e.name), 44.dp) { s.use(e) }
    s.picking?.done != null && s.has(e) -> SquareButton(TrainIcons.Check, uiString(R.string.tuup_gym_c_take_x, e.name), 44.dp, Palette.chargeColor) { s.use(e) }
    else -> SquareButton(TuupIcons.Plus, uiString(R.string.tuup_gym_add_x, e.name), 44.dp) { s.use(e) }
}

@Composable
private fun comfortWords(comfort: Comfort, pain: Set<Pain>, e: Exercise): String? = when (comfort) {
    Comfort.FINE -> null
    Comfort.UNKNOWN -> uiString(R.string.tuup_gym_c_unknown)
    Comfort.BOTHERS -> uiString(R.string.tuup_gym_c_bothers, pain.filter { it.code !in e.safeFor }.map { uiString(it.label).lowercase() }.joinToString(", "))
}

@Composable
private fun HowSheet(onClose: () -> Unit) = CatalogSheet(onClose) {
    Text(uiString(R.string.tuup_gym_c_how_score), style = NoopType.title1, color = Palette.textPrimary)
    Text(uiString(R.string.tuup_gym_c_how_n), style = NoopType.body, color = Palette.textPrimary)
    val why = listOf(R.string.tuup_gym_c_h_muscle, R.string.tuup_gym_c_h_progress, R.string.tuup_gym_c_h_week, R.string.tuup_gym_c_h_level, R.string.tuup_gym_c_h_basic)
    Rule.entries.zip(why).forEach { (r, w) ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(TrainText.number(r.most), Modifier.widthIn(min = 24.dp), style = NoopType.number(24f), color = Palette.textPrimary)
            Column(Modifier.weight(1f)) {
                Text(uiString(r.label), style = NoopType.headline, color = Palette.textPrimary)
                Words(w)
            }
        }
    }
    Words(R.string.tuup_gym_c_how_end)
    PrimaryPill(uiString(R.string.tuup_gym_c_got_it), onClose)
}

// MARK: Every exercise, by name

@Composable
private fun AllPage(s: Shop, start: Gear) {
    var gear by rememberSaveable { mutableStateOf(start) }
    val names = rememberNames(s.c)
    val list = remember(names, gear) { names.map { it.first }.filter(gear.test) }
    LazyScreenScaffold(uiString(R.string.tuup_gym_exercises), rowSpacing = 10.dp, leading = { BackButton(s.back) }) {
        item { ChoiceRow { Gear.entries.forEach { g -> Choice(uiString(g.label), gear == g) { gear = g } } } }
        item { Head(uiString(gear.label)) { Note(list.size.toString()) } }
        items(list, { it.id }) { PlainRow(s, it) }
        tail(s)
    }
}

// MARK: One exercise

@Composable
private fun ShowPage(s: Shop, e: Exercise, aim: Aim?) {
    val c = s.c
    var deleting by remember { mutableStateOf(false) }
    ScreenScaffold(e.name, leading = { BackButton(s.back) }, trailing = { LikeButton(c, e) }) {
        val week = remember(c.data.workouts, c.catalog, aim) { weekSets(c, s.picking?.planned.orEmpty()) }
        ExerciseFacts(e) { aim?.let { ScoreCard(c, e, it, week) } }
        if (TrainMath.history(c.data.workouts, e.id).isNotEmpty() && s.picking == null) {
            QuietButton(uiString(R.string.tuup_gym_see_progress), Modifier.fillMaxWidth(), TuupIcons.Rise) { c.go(TrainPage.progress(e.id)) }
        }
        if (e.own) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(uiString(R.string.tuup_gym_c_edit), Modifier.weight(1f)) { s.go(Shelf.make(e.id)) }
            QuietButton(uiString(R.string.tuup_gym_delete), Modifier.weight(1f), color = Palette.statusCritical) { deleting = true }
        }
        Spacer(Modifier.height(48.dp))
    }
    if (deleting) Confirm(R.string.tuup_gym_c_delete_q, R.string.tuup_gym_c_delete_n, R.string.tuup_gym_delete, { deleting = false }) {
        s.back()
        c.hub.edit { changeSettings { x -> x.copy(own = x.own.map { if (it.id == e.id) it.copy(gone = true) else it }, favorites = x.favorites - e.id) } }
    }
}

/** The score, rule by rule. Each bar is as long as the rule weighs. */
@Composable
private fun ScoreCard(c: TrainContext, e: Exercise, aim: Aim, week: Map<Muscle, Double>) {
    val now = c.data.settings
    val score = remember(e, aim, week, now.level, now.pain) { Scoring.score(e, aim, now.level, week, now.pain) } ?: return
    val goal = uiString(aim.group.label) + aim.part?.let { ", " + uiString(it.label).lowercase() }.orEmpty()
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiString(R.string.tuup_gym_c_score_for, goal), Modifier.weight(1f), style = NoopType.title2, color = Palette.textPrimary)
                Text(TrainText.number(score.total), style = NoopType.number(38f), color = scoreColor(score.total))
            }
            comfortWords(score.comfort, now.pain, e)?.let { Text(it, style = NoopType.body, color = Palette.statusWarning) }
            score.points.forEach { (rule, points) ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row {
                        Text(uiString(rule.label), Modifier.weight(1f), style = NoopType.headline, color = Palette.textPrimary)
                        Text(uiString(R.string.tuup_gym_c_of, TrainText.number(points), TrainText.number(rule.most)), style = NoopType.body, color = Palette.textSecondary)
                    }
                    FillBar((points / rule.most).toFloat(), Palette.textPrimary, Modifier.fillMaxWidth(0.25f + 0.15f * rule.most.toFloat()), 7.dp)
                    Text(why(rule, points, score, e, aim, now.level), style = NoopType.subhead, color = Palette.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun why(rule: Rule, points: Double, score: Score, e: Exercise, aim: Aim, level: Int): String {
    fun names(l: List<Muscle>) = l.map { it.label }.distinct().joinToString(", ") { uiString(it) }
    return when (rule) {
        Rule.MUSCLE -> when {
            score.main.isEmpty() -> uiString(R.string.tuup_gym_c_w_helps, names(e.secondary.filter { it in aim.muscles }))
            points == rule.most -> uiString(R.string.tuup_gym_c_w_main, names(score.main))
            else -> uiString(R.string.tuup_gym_c_w_shared, names(score.main), uiString(e.primary.first().label))
        }
        Rule.PROGRESS -> uiString(if (e.timed) R.string.tuup_gym_c_w_time else if (e.bodyweight) R.string.tuup_gym_c_w_body else R.string.tuup_gym_c_w_weight)
        Rule.WEEK -> if (score.main.isEmpty()) uiString(R.string.tuup_gym_c_w_not_main) else if (score.missing.isEmpty()) uiString(R.string.tuup_gym_c_w_week_ok) else uiString(R.string.tuup_gym_c_w_week, names(score.missing))
        Rule.LEVEL -> uiString(if (e.own) R.string.tuup_gym_c_w_own else if (e.level == level) R.string.tuup_gym_c_w_level else if (e.level < level) R.string.tuup_gym_c_w_easy else R.string.tuup_gym_c_w_hard)
        Rule.BASIC -> uiString(if (points > 0) R.string.tuup_gym_c_w_basic else R.string.tuup_gym_c_w_other)
    }
}

// MARK: The person's own exercise

/** One muscle for each name on screen. */
private val MUSCLES = listOf(
    Muscle.FRONT_DELT, Muscle.SIDE_DELT, Muscle.REAR_DELT, Muscle.PECS, Muscle.LATS, Muscle.TRAPEZIUS, Muscle.BICEPS, Muscle.TRICEPS, Muscle.FOREARMS,
    Muscle.RECTUS, Muscle.OBLIQUES, Muscle.ERECTORS, Muscle.GLUTE_MAX, Muscle.QUADRICEPS, Muscle.HAMSTRINGS, Muscle.ADDUCTORS, Muscle.GASTROCNEMIUS,
)

@Composable
private fun OwnPage(c: TrainContext, old: OwnExercise?, back: () -> Unit, onDone: (Exercise, Boolean) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var main by rememberSaveable { mutableStateOf(old?.main) }
    var helps by rememberSaveable { mutableStateOf(old?.helps.orEmpty()) }
    var weighted by rememberSaveable { mutableStateOf(old?.weighted ?: true) }
    var timed by rememberSaveable { mutableStateOf(old?.timed ?: false) }
    ScreenScaffold(uiString(if (old == null) R.string.tuup_gym_c_make_title else R.string.tuup_gym_c_edit), leading = { BackButton(back) }) {
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_name))
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (name.isEmpty()) Text(uiString(R.string.tuup_gym_c_name_hint), style = NoopType.body, color = Palette.textSecondary)
                    BasicTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), textStyle = NoopType.body.copy(color = Palette.textPrimary), singleLine = true, cursorBrush = SolidColor(Palette.accent))
                }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_c_main_q))
                Choices { MUSCLES.forEach { m -> Choice(uiString(m.label), main == m) { main = m; helps = helps - m } } }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_c_helps_q)) { Note(uiString(R.string.tuup_gym_c_optional)) }
                Choices { MUSCLES.filter { it != main }.forEach { m -> Choice(uiString(m.label), m in helps) { helps = if (m in helps) helps - m else helps + m } } }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_c_weight_q))
                Choices {
                    Choice(uiString(R.string.tuup_gym_c_with_weight), weighted) { weighted = true }
                    Choice(uiString(R.string.tuup_gym_place_floor), !weighted) { weighted = false }
                }
                Head(uiString(R.string.tuup_gym_c_count_q))
                Choices {
                    Choice(uiString(R.string.tuup_gym_reps_title), !timed) { timed = false }
                    Choice(uiString(R.string.tuup_gym_seconds), timed) { timed = true }
                }
            }
        }
        val ready = name.isNotBlank() && main != null
        PrimaryPill(uiString(if (ready) (if (old == null) R.string.tuup_gym_c_create else R.string.tuup_gym_save) else R.string.tuup_gym_c_need), {
            val made = OwnExercise(old?.id ?: ("own-" + TrainStore.newId()), name.trim(), main ?: return@PrimaryPill, helps, weighted, timed)
            c.hub.edit { changeSettings { s -> s.copy(own = if (old == null) s.own + made else s.own.map { if (it.id == made.id) made else it }) } }
            onDone(made.exercise(), old == null)
        }, enabled = ready)
    }
}

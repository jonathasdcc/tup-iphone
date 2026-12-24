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
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.train.RecordKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// MARK: The workout, while it runs

/** The time, moving, for clocks on the screen. */
@Composable
private fun rememberNow(): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    return now
}

@Composable
internal fun RunPage(c: TrainContext, s: Session) {
    var listing by rememberSaveable { mutableStateOf(false) }
    var ending by remember { mutableStateOf(false) }
    /** The exercise being swapped; [ADDING] puts a new one at the end. */
    var picking by rememberSaveable { mutableStateOf<Int?>(null) }
    val strap by c.hub.strap.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val awake = NoopPrefs.of(context).getBoolean("workoutKeepScreenOn", false)
        if (awake) view.keepScreenOn = true
        onDispose { if (awake) view.keepScreenOn = false }
    }
    picking?.let { at ->
        BackHandler { picking = null }
        val old = s.items.getOrNull(at)?.let { c.catalog[it.exercise] }
        ExercisePicker(c, { picking = null }, Picking(s.items.mapTo(HashSet()) { it.exercise }, s.items.map { it.exercise to it.sets }, old) { e ->
            val item = c.hub.liveItem(e, PlanMaker.defaults(e, c.data.settings.rest))
            c.hub.change { now, t -> if (at == ADDING) now.add(item, t) else now.replace(at, item) }
            picking = null
        })
        return
    }
    val now = rememberNow()
    ScreenScaffold(null) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BackButton(c.back)
            Text(s.name.ifEmpty { uiString(R.string.tuup_gym_free) }, Modifier.weight(1f), style = NoopType.title2, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            strap.heart?.let { Heart(it.toString()) }
            Text(TrainText.clock(((now - s.startedAt) / 1000).toInt().coerceAtLeast(0)), style = NoopType.number(16f), color = Palette.textSecondary)
        }
        Progress(s)
        if (!strap.connected && c.data.settings.doubleTap) StrapNotice()
        when (s.phase) {
            Phase.SET -> SetView(c, s, strap, now)
            Phase.REST -> RestView(c, s, strap, now)
            Phase.COMPLETE -> CompleteView(c, s) { picking = ADDING }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton(uiString(R.string.tuup_gym_exercises), Modifier.weight(1f), TrainIcons.List) { listing = true }
            if (s.phase != Phase.COMPLETE) QuietButton(uiString(R.string.tuup_gym_end), Modifier.weight(1f)) { ending = true }
        }
    }
    if (listing) RunList(c, s, onPick = { listing = false; picking = it }) { listing = false }
    if (ending) {
        if (s.done.isEmpty()) Confirm(R.string.tuup_gym_leave_q, R.string.tuup_gym_leave_n, R.string.tuup_gym_leave, { ending = false }) { c.hub.discard() }
        else EndDialog(s, { ending = false }) { c.hub.finish() }
    }
}

private const val ADDING = -1

@Composable
private fun EndDialog(s: Session, onClose: () -> Unit, onEnd: () -> Unit) = androidx.compose.material3.AlertDialog(
    onDismissRequest = onClose, containerColor = Palette.surfaceRaised, tonalElevation = 0.dp,
    title = { Text(uiString(R.string.tuup_gym_end_q), style = NoopType.title2, color = Palette.textPrimary) },
    text = { Text(uiString(R.string.tuup_gym_end_n, setsWord(s.setsDone)), style = NoopType.body, color = Palette.textSecondary) },
    confirmButton = { TextLink(uiString(R.string.tuup_gym_end_save), Palette.accent) { onClose(); onEnd() } },
    dismissButton = { Box(Modifier.padding(end = 16.dp)) { TextLink(uiString(R.string.tuup_gym_keep_going), Palette.textPrimary, onClick = onClose) } },
)

@Composable
private fun Heart(text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Icon(TuupIcons.Pulse, uiString(R.string.tuup_gym_heart), tint = Palette.metricRose, modifier = Modifier.size(18.dp))
    Text(text, style = NoopType.number(17f), color = Palette.textPrimary)
}

/** One piece per exercise, filled as its sets are done. */
@Composable
private fun Progress(s: Session) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    s.items.forEachIndexed { i, item ->
        FillBar(s.doneIn(i) / item.sets.coerceAtLeast(1).toFloat(), if (i == s.current) TrainColors.main else Palette.chargeColor, Modifier.weight(1f), 5.dp)
    }
}

@Composable
private fun StrapNotice() = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.surfaceRaised).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Dot(Palette.statusWarning, 9.dp)
    Text(uiString(R.string.tuup_gym_strap_away), style = NoopType.subhead, color = Palette.textPrimary)
}

@Composable
private fun SetView(c: TrainContext, s: Session, strap: StrapView, now: Long) {
    val item = s.item ?: return
    val e = c.catalog[item.exercise] ?: return
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { c.go(TrainPage.exercise(e.id)) },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ExerciseThumb(e, 84.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.name, style = NoopType.title1, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(uiString(R.string.tuup_gym_set_of, s.doneIn(s.current) + 1, maxOf(item.sets, s.doneIn(s.current) + 1)), style = NoopType.headline, color = TrainColors.main)
            MuscleLine(e)
        }
    }
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (item.timed) {
                val at = ((now - s.phaseStart) / 1000).toInt().coerceAtLeast(0)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(TrainText.clock(at), style = NoopType.number(60f), color = if (at >= item.low) Palette.chargeColor else Palette.textPrimary)
                    Text(uiString(R.string.tuup_gym_aim, TrainText.range(LocalContext.current, item.low, item.high, true)), style = NoopType.body, color = Palette.textSecondary)
                }
                QuietButton(uiString(R.string.tuup_gym_from_zero), Modifier.fillMaxWidth()) { c.hub.change { x, t -> x.copy(phaseStart = t) } }
            } else {
                // No weight to choose on a body weight exercise, until someone adds some.
                if (e.bodyweight && item.weight == 0.0) {
                    TextLink(uiString(R.string.tuup_gym_add_weight), icon = TuupIcons.Plus) { c.hub.change { x, _ -> x.setWeight(c.data.settings.weightStep) } }
                } else {
                    Stepper(uiString(R.string.tuup_gym_weight), "kg", item.weight, c.data.settings.weightStep, decimal = true) { v -> c.hub.change { x, _ -> x.setWeight(v) } }
                }
                RowLine()
                Stepper(uiString(R.string.tuup_gym_reps_title), uiString(R.string.tuup_gym_times), item.reps.toDouble(), 1.0, decimal = false) { v -> c.hub.change { x, _ -> x.setReps(v.toInt()) } }
            }
            val last = remember(c.data.workouts, e.id) { TrainMath.history(c.data.workouts, e.id).firstOrNull() }
            last?.let { Text(uiString(R.string.tuup_gym_last_time, TrainText.load(LocalContext.current, it.best.weight, it.best.reps, e.timed)), Modifier.fillMaxWidth(), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center) }
        }
    }
    NoopCard {
        Column {
            val mine = s.done.withIndex().filter { it.value.item == s.current }
            mine.forEachIndexed { i, (at, set) -> SetLine(c, i + 1, at, set, e.timed) }
            repeat(s.left(s.current).coerceAtLeast(1)) { n ->
                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    val current = n == 0
                    Text(uiString(R.string.tuup_gym_set_n, mine.size + n + 1), Modifier.width(76.dp), style = NoopType.body, color = if (current) Palette.textPrimary else Palette.textSecondary)
                    Text(
                        if (e.timed) TrainText.range(LocalContext.current, item.low, item.high, true) else TrainText.load(LocalContext.current, item.weight, item.reps, false),
                        Modifier.weight(1f), style = if (current) NoopType.headline else NoopType.body, color = if (current) Palette.textPrimary else Palette.textSecondary,
                    )
                    Box(Modifier.size(22.dp).border(2.dp, if (current) TrainColors.main else Palette.textTertiary, CircleShape))
                }
            }
        }
    }
    PrimaryPill(uiString(R.string.tuup_gym_set_done), { c.hub.setDone() }, fill = Palette.accent)
    if (strap.connected) Text(
        uiString(when {
            strap.counting && !item.timed && c.data.settings.doubleTap -> R.string.tuup_gym_tap_count
            c.data.settings.doubleTap -> R.string.tuup_gym_tap
            strap.counting && !item.timed -> R.string.tuup_gym_counting
            else -> R.string.tuup_gym_strap_on
        }),
        Modifier.fillMaxWidth(), style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center,
    )
}

/** A set already done. Tapping it opens it for correction. */
@Composable
private fun SetLine(c: TrainContext, n: Int, at: Int, set: LiveSet, timed: Boolean) {
    var open by remember(at) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button) { open = true }, verticalAlignment = Alignment.CenterVertically) {
        Text(uiString(R.string.tuup_gym_set_n, n), Modifier.width(76.dp), style = NoopType.body, color = Palette.textPrimary)
        Text(TrainText.load(LocalContext.current, set.weight, set.reps, timed), Modifier.weight(1f), style = NoopType.headline, color = Palette.textPrimary)
        if (set.counted != null) Text(uiString(R.string.tuup_gym_counted_short), Modifier.padding(end = 10.dp), style = NoopType.caption, color = Palette.chargeColor)
        Box(Modifier.size(24.dp).clip(CircleShape).background(Palette.chargeColor), contentAlignment = Alignment.Center) {
            Icon(TrainIcons.Check, null, tint = Palette.surfaceBase, modifier = Modifier.size(16.dp))
        }
    }
    if (open) androidx.compose.material3.AlertDialog(
        onDismissRequest = { open = false }, containerColor = Palette.surfaceRaised, tonalElevation = 0.dp,
        title = { Text(uiString(R.string.tuup_gym_fix_set, n), style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!timed) Stepper(uiString(R.string.tuup_gym_weight), "kg", set.weight, c.data.settings.weightStep, true) { v -> c.hub.change { x, _ -> x.correct(at, weight = v) } }
                Stepper(uiString(if (timed) R.string.tuup_gym_seconds else R.string.tuup_gym_reps_title), if (timed) "s" else uiString(R.string.tuup_gym_times), set.reps.toDouble(), if (timed) 5.0 else 1.0, false) { v -> c.hub.change { x, _ -> x.correct(at, reps = v.toInt()) } }
            }
        },
        confirmButton = { TextLink(uiString(R.string.tuup_gym_ok), Palette.accent) { open = false } },
    )
}

/** Minus, the value, plus. Tapping the value lets it be typed. */
@Composable
private fun Stepper(name: String, unit: String, value: Double, step: Double, decimal: Boolean, change: (Double) -> Unit) {
    var typing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SquareButton(TuupIcons.Minus, uiString(R.string.tuup_gym_less_x, name), 54.dp) { change((value - step).coerceAtLeast(0.0)) }
        Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = uiString(R.string.tuup_gym_type_x, name)) { typing = true }, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(TrainText.number(value), Modifier.alignByBaseline(), style = NoopType.number(44f), color = Palette.textPrimary, maxLines = 1)
                Text(unit, Modifier.alignByBaseline(), style = NoopType.headline, color = Palette.textSecondary, maxLines = 1)
            }
        }
        SquareButton(TuupIcons.Plus, uiString(R.string.tuup_gym_more_x, name), 54.dp) { change(value + step) }
    }
    if (typing) TypeNumber(name, value, decimal, { typing = false }) { change(it); typing = false }
}

@Composable
private fun TypeNumber(name: String, value: Double, decimal: Boolean, onClose: () -> Unit, onDone: (Double) -> Unit) {
    val first = TrainText.number(value)
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(first, androidx.compose.ui.text.TextRange(0, first.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val number = text.text.replace(',', '.').toDoubleOrNull()
    val ready = number != null && number in 0.0..999.0
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, containerColor = Palette.surfaceRaised, tonalElevation = 0.dp,
        title = { Text(name, style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            androidx.compose.foundation.text.BasicTextField(
                text, { t -> if (t.text.length <= 6 && t.text.all { it.isDigit() || (decimal && it in ",.") }) text = t },
                Modifier.fillMaxWidth().focusRequester(focus).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset).padding(14.dp),
                textStyle = NoopType.number(32f).copy(color = Palette.textPrimary, textAlign = TextAlign.Center), singleLine = true,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Palette.accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = if (decimal) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number,
                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (ready) onDone(number!!) }),
            )
        },
        confirmButton = { TextLink(uiString(R.string.tuup_gym_ok), if (ready) Palette.accent else Palette.textTertiary) { if (ready) onDone(number!!) } },
        dismissButton = { Box(Modifier.padding(end = 16.dp)) { TextLink(uiString(R.string.tuup_gym_cancel), Palette.textPrimary, onClick = onClose) } },
    )
}

@Composable
private fun RestView(c: TrainContext, s: Session, strap: StrapView, now: Long) {
    val left = s.restLeftMs(now)
    val part = (left / (s.restTotal * 1000f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val track = Palette.surfaceInset
        val color = TrainColors.rest
        Canvas(Modifier.size(250.dp)) {
            val w = 15.dp.toPx()
            val box = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
            drawArc(color, -90f, 360f * part, false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(uiString(R.string.tuup_gym_resting), style = NoopType.headline, color = color)
            Text(TrainText.clock(ceil(left / 1000.0).toInt()), style = NoopType.number(62f), color = Palette.textPrimary)
            Text(uiString(R.string.tuup_gym_of_x, TrainText.clock(s.restTotal)), style = NoopType.subhead, color = Palette.textSecondary)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton("\u221215 s", Modifier.weight(1f)) { c.hub.change { x, t -> x.addRest(-15, t) } }
        QuietButton("+15 s", Modifier.weight(1f)) { c.hub.change { x, t -> x.addRest(15, t) } }
        QuietButton(uiString(R.string.tuup_gym_skip), Modifier.weight(1f)) { c.hub.change { x, t -> x.startSet(t) } }
    }
    strap.heart?.let { bpm ->
        var top by remember(s.phaseStart) { mutableStateOf(bpm) }
        LaunchedEffect(bpm) { if (bpm > top) top = bpm }
        NoopCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heart(if (top - bpm >= 3) "$top \u2192 $bpm" else "$bpm")
                Spacer(Modifier.weight(1f))
                if (top - bpm >= 12) Text(uiString(R.string.tuup_gym_heart_down), style = NoopType.subhead, color = Palette.chargeColor)
            }
        }
    }
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            s.done.lastOrNull()?.let { set ->
                val item = s.items[set.item]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(uiString(if (set.counted != null) R.string.tuup_gym_set_counted else R.string.tuup_gym_set_noted, s.doneIn(set.item)), style = NoopType.subhead, color = if (set.counted != null) Palette.chargeColor else Palette.textSecondary)
                        Text(TrainText.load(LocalContext.current, set.weight, set.reps, item.timed), style = NoopType.title2, color = Palette.textPrimary)
                    }
                    val by = if (item.timed) 5 else 1
                    SquareButton(TuupIcons.Minus, uiString(R.string.tuup_gym_less_x, uiString(R.string.tuup_gym_reps_title))) { c.hub.change { x, _ -> x.correctLast(reps = set.reps - by) } }
                    SquareButton(TuupIcons.Plus, uiString(R.string.tuup_gym_more_x, uiString(R.string.tuup_gym_reps_title))) { c.hub.change { x, _ -> x.correctLast(reps = set.reps + by) } }
                }
                RowLine()
            }
            s.item?.let { next ->
                val e = c.catalog[next.exercise]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (s.current != s.done.lastOrNull()?.item) ExerciseThumb(e, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(uiString(R.string.tuup_gym_next_set, s.doneIn(s.current) + 1, next.sets), style = NoopType.subhead, color = Palette.textSecondary)
                        if (s.current != s.done.lastOrNull()?.item) Text(e?.name.orEmpty(), style = NoopType.headline, color = Palette.textPrimary)
                        Text(
                            if (next.timed) TrainText.range(LocalContext.current, next.low, next.high, true) else TrainText.load(LocalContext.current, next.weight, next.reps, false),
                            style = NoopType.headline, color = Palette.textPrimary,
                        )
                    }
                    TextLink(uiString(R.string.tuup_gym_undo)) { c.hub.change { x, t -> x.undo(t) } }
                }
            }
        }
    }
}

@Composable
private fun CompleteView(c: TrainContext, s: Session, onAdd: () -> Unit) {
    NoopCard(tint = Palette.chargeColor) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(uiString(R.string.tuup_gym_all_done), style = NoopType.title1, color = Palette.textPrimary)
            Text(uiString(R.string.tuup_gym_all_done_n, setsWord(s.setsDone)), style = NoopType.body, color = Palette.textSecondary)
        }
    }
    s.done.lastOrNull()?.let { set ->
        val e = c.catalog[s.items[set.item].exercise]
        NoopCard {
            Column {
                Text(e?.name.orEmpty(), style = NoopType.headline, color = Palette.textPrimary)
                s.done.withIndex().filter { it.value.item == set.item }.forEachIndexed { i, (at, x) -> SetLine(c, i + 1, at, x, e?.timed == true) }
            }
        }
    }
    PrimaryPill(uiString(R.string.tuup_gym_finish), { c.hub.finish() }, fill = Palette.accent)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton(uiString(R.string.tuup_gym_one_more), Modifier.weight(1f)) { c.hub.change { x, t -> x.goTo(x.done.last().item, t) } }
        QuietButton(uiString(R.string.tuup_gym_add_exercise), Modifier.weight(1f)) { onAdd() }
    }
}

/** Every exercise of the workout: jump to one, change its sets, swap it or add another. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun RunList(c: TrainContext, s: Session, onPick: (Int) -> Unit, onClose: () -> Unit) = androidx.compose.material3.ModalBottomSheet(
    onClose, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceRaised, tonalElevation = 0.dp,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(uiString(R.string.tuup_gym_exercises), style = NoopType.title2, color = Palette.textPrimary)
        s.items.forEachIndexed { i, item ->
            if (i > 0) RowLine()
            val e = c.catalog[item.exercise]
            val done = s.doneIn(i)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).clickable(role = Role.Button) { c.hub.change { x, t -> x.goTo(i, t) }; onClose() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ExerciseThumb(e, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(e?.name.orEmpty(), style = NoopType.headline, color = if (i == s.current) TrainColors.main else Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(uiString(R.string.tuup_gym_sets_of, done, item.sets), style = NoopType.subhead, color = if (done >= item.sets) Palette.chargeColor else Palette.textSecondary)
                    }
                }
                if (done == 0) SquareButton(TrainIcons.Swap, uiString(R.string.tuup_gym_swap_x, e?.name.orEmpty()), 44.dp) { onPick(i) }
                SquareButton(TuupIcons.Minus, uiString(R.string.tuup_gym_less_x, uiString(R.string.tuup_gym_sets_title)), 44.dp, enabled = item.sets > maxOf(1, done)) { c.hub.change { x, t -> x.changeSets(i, -1, t) } }
                SquareButton(TuupIcons.Plus, uiString(R.string.tuup_gym_more_x, uiString(R.string.tuup_gym_sets_title)), 44.dp) { c.hub.change { x, t -> x.changeSets(i, 1, t) } }
            }
        }
        QuietButton(uiString(R.string.tuup_gym_add_exercise), Modifier.fillMaxWidth(), TuupIcons.Plus) { onPick(ADDING) }
    }
}

// MARK: How it went

@Composable
internal fun WorkoutPage(c: TrainContext, id: String) {
    val w = c.data.workouts.firstOrNull { it.id == id }
    if (w == null) { LaunchedEffect(Unit) { c.back() }; return }
    val f by produceState<Finished?>(null, w) { value = runCatching { c.hub.review(w) }.getOrNull() ?: Finished(w, emptyList(), null, null, null, null, emptyList()) }
    f?.let { SummaryPage(c, it, fresh = false, onClose = c.back) } ?: ScreenScaffold(w.name, leading = { BackButton(c.back) }) {}
}

@Composable
internal fun SummaryPage(c: TrainContext, f: Finished, fresh: Boolean, onClose: () -> Unit) {
    val w = f.workout
    val context = LocalContext.current
    var deleting by remember { mutableStateOf(false) }
    if (fresh) BackHandler(onBack = onClose)
    ScreenScaffold(
        w.name.ifEmpty { uiString(R.string.tuup_gym_free) }, leading = { BackButton(onClose) },
        trailing = { TextLink(uiString(R.string.tuup_gym_delete), Palette.textSecondary) { deleting = true } },
    ) {
        val hour = DateTimeFormatter.ofPattern("HH:mm")
        fun at(ts: Long) = Instant.ofEpochSecond(ts).atZone(ZoneId.systemDefault()).format(hour)
        Text("${dayWord(w.day())}, ${at(w.start)} \u2013 ${at(w.end)}", style = NoopType.body, color = Palette.textSecondary)
        if (f.records.isNotEmpty()) NoopCard(tint = Palette.statusWarning) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(uiString(if (f.records.size == 1) R.string.tuup_gym_record else R.string.tuup_gym_records), style = NoopType.headline, color = Palette.statusWarning)
                f.records.forEach { r ->
                    val e = c.catalog[r.exercise]
                    Row {
                        Text(e?.name.orEmpty(), Modifier.weight(1f), style = NoopType.body, color = Palette.textPrimary)
                        Text(if (r.kind == RecordKind.WEIGHT) TrainText.kg(r.value) else TrainText.load(context, 0.0, r.value.toInt(), e?.timed == true), style = NoopType.headline, color = Palette.textPrimary)
                    }
                }
            }
        }
        val rest = w.sets.mapNotNull { it.rest }.filter { it in 1..1800 }
        val scale = UnitPrefs.effortScale(context)
        val figures = listOfNotNull(
            TrainMath.volume(w, c.catalog).takeIf { it > 0 }?.let { R.string.tuup_gym_total to TrainText.kg(it) },
            R.string.tuup_gym_time to TrainText.clock((w.end - w.start).toInt()),
            R.string.tuup_gym_sets_title to w.sets.size.toString(),
            rest.takeIf { it.isNotEmpty() }?.let { R.string.tuup_gym_avg_rest to TrainText.rest(it.average().roundToInt()) },
            f.effort?.let { R.string.tuup_gym_effort to UnitFormatter.effortDisplay(it, scale) },
            f.calories?.let { R.string.tuup_gym_calories to "${it.roundToInt()} kcal" },
        )
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                figures.chunked(2).forEach { row ->
                    Row { row.forEach { (label, value) -> Column(Modifier.weight(1f)) { Words(label); Text(value, style = NoopType.number(24f), color = Palette.textPrimary, maxLines = 1) } }; if (row.size == 1) Spacer(Modifier.weight(1f)) }
                }
            }
        }
        val pairs = TrainMath.pairs(listOf(w), c.catalog)
        if (pairs.any { it.first.kind == ExerciseKind.STRENGTH }) NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Head(uiString(R.string.tuup_gym_trained)) { Note(uiString(R.string.tuup_gym_sets)) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val main = regionsOf(pairs, true)
                    BodyPair(164.dp, uiString(R.string.tuup_gym_trained), color = exerciseColor(main, regionsOf(pairs, false) - main))
                    MuscleTotals(TrainMath.credit(pairs), Modifier.weight(1f))
                }
            }
        }
        if (f.heart.size > 10) NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_heart)) { Note(uiString(R.string.tuup_gym_heart_n, f.averageHr ?: 0, f.peakHr ?: 0)) }
                HeartLine(f, Modifier.fillMaxWidth().height(96.dp))
                Row { Note(at(w.start)); Spacer(Modifier.weight(1f)); Note(at(w.end)) }
            }
        }
        NoopCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Head(uiString(R.string.tuup_gym_exercises))
                w.sets.groupBy { it.exercise }.entries.forEachIndexed { i, (id, sets) ->
                    if (i > 0) RowLine()
                    val e = c.catalog[id]
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { if (!fresh && e != null) c.go(TrainPage.progress(id)) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExerciseThumb(e, 48.dp)
                        Column(Modifier.weight(1f)) {
                            Text(e?.name ?: id, style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(setsText(context, sets, e?.timed == true), style = NoopType.subhead, color = Palette.textSecondary)
                        }
                        if (!fresh) Chevron()
                    }
                }
            }
        }
        if (fresh) PrimaryPill(uiString(R.string.tuup_gym_close), onClose, fill = Palette.accent)
    }
    if (deleting) Confirm(R.string.tuup_gym_drop_q, R.string.tuup_gym_drop_n, R.string.tuup_gym_delete, { deleting = false }) { c.hub.delete(w); onClose() }
}

/** "40 kg × 10, 10, 9" with a new part where the weight changes. */
internal fun setsText(context: android.content.Context, sets: List<DoneSet>, timed: Boolean): String {
    val runs = ArrayList<MutableList<DoneSet>>()
    sets.forEach { if (runs.lastOrNull()?.last()?.weight == it.weight) runs.last() += it else runs += mutableListOf(it) }
    return runs.joinToString(" \u00b7 ") { run ->
        val reps = run.joinToString(", ") { if (timed) TrainText.rest(it.reps) else it.reps.toString() }
        if (run[0].weight > 0) "${TrainText.kg(run[0].weight)} \u00d7 $reps" else if (timed) reps else context.getString(R.string.tuup_gym_reps_list, reps)
    }
}

/** The heart over the workout, with a mark under each set. */
@Composable
private fun HeartLine(f: Finished, modifier: Modifier) {
    val color = Palette.metricRose
    val mark = TrainColors.main
    val from = f.workout.start
    val span = (f.workout.end - from).coerceAtLeast(1).toFloat()
    // One point per pixel column at most: long workouts have thousands of readings.
    val points = remember(f) { f.heart.groupBy { ((it.ts - from) / span * 160).toInt() }.toSortedMap().map { (k, v) -> k / 160f to v.map { it.bpm }.average().toFloat() } }
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val low = points.minOf { it.second }; val range = (points.maxOf { it.second } - low).coerceAtLeast(10f)
        val foot = 12.dp.toPx()
        fun at(p: Pair<Float, Float>) = Offset(p.first.coerceIn(0f, 1f) * size.width, (size.height - foot) * (1 - (p.second - low) / range))
        for (i in 1 until points.size) drawLine(color, at(points[i - 1]), at(points[i]), 2.dp.toPx(), StrokeCap.Round)
        f.workout.sets.forEach { s ->
            val a = (s.start - from) / span * size.width; val b = (s.end - from) / span * size.width
            drawLine(mark, Offset(a, size.height - 3.dp.toPx()), Offset(maxOf(b, a + 2.dp.toPx()), size.height - 3.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
        }
    }
}

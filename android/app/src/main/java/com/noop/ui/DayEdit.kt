package com.noop.ui

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.ManualWorkoutRescore
import com.noop.analytics.NapCandidate
import com.noop.analytics.WorkoutSport
import com.noop.data.HrSample
import com.noop.data.SleepSession
import com.noop.data.WorkoutRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Changing what a day holds: the sheet of an activity or a nap, its editor, and the way back after a removal.

/** The sheet an activity or a nap of the day opens in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DaySheet(onDismiss: () -> Unit, content: @Composable () -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.surfaceOverlay,
) { content() }

@Composable
internal fun SheetColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
)

@Composable
internal fun PencilButton(onClick: () -> Unit) = RoundButton(TuupIcons.Pencil, uiString(R.string.tuup_ed_edit), onClick)

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).background(Palette.surfaceInset).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) { Icon(icon, null, tint = Palette.textPrimary, modifier = Modifier.size(20.dp)) }

// MARK: - The day's card

@Composable
internal fun NapEventRow(nap: SleepSession, onClick: () -> Unit) {
    val minutes = napAsleepMinutes(nap).roundToInt()
    EventRow(
        TuupIcons.Nap, if (minutes < 60) "${minutes}m" else spanText(minutes.toDouble()), Palette.restColor,
        uiString(R.string.tuup_ed_nap), "${clockOf(nap.effectiveStartTs)} \u2013 ${clockOf(nap.endTs)}", onClick,
        under = awakeMinutes(nap.effectiveStartTs, nap.endTs, minutes.toDouble())?.let { uiString(R.string.tuup_awake_min, spanShort(it)) },
    )
}

/** Asked only when the app cannot tell a nap from lying awake. */
@Composable
internal fun NapQuestion(nap: NapCandidate, answer: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(TuupIcons.Nap, null, tint = Palette.restColor, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        val question = uiString(R.string.tuup_ed_was_nap)
        Column(Modifier.weight(1f)) {
            Text(question, style = NoopType.body.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
            Note("${clockOf(nap.start)} \u2013 ${clockOf(nap.end)}")
        }
        YesNo(question, null, answer)
    }
}

// MARK: - A nap

@Composable
internal fun NapSheet(vm: AppViewModel, nap: SleepSession, onDismiss: () -> Unit) {
    var shown by remember(nap) { mutableStateOf(nap) }
    var editing by remember(nap) { mutableStateOf(false) }
    val removed = uiString(R.string.tuup_ed_nap_removed)
    val remove = { vm.removeNap(shown, removed); onDismiss() }
    DaySheet(onDismiss) {
        if (editing) NapEditor(vm, shown, onBack = { editing = false }, onSaved = { shown = it; editing = false }, onRemove = remove)
        else key(shown) { NapBody(vm, shown, onEdit = { editing = true }, onRemove = remove) }
    }
}

@Composable
private fun NapBody(vm: AppViewModel, nap: SleepSession, onEdit: () -> Unit, onRemove: () -> Unit) = SheetColumn {
    val start = nap.effectiveStartTs
    val heart by rememberHeart(vm, start, nap.endTs)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(TuupIcons.Nap, null, tint = Palette.restColor, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(uiString(R.string.tuup_ed_nap), style = NoopType.title2, color = Palette.textPrimary)
            Text(remember(start) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochSecond(start).atZone(ZoneId.systemDefault())) }, style = NoopType.footnote, color = Palette.textTertiary)
        }
        PencilButton(onEdit)
    }
    RowLine()
    Fact(uiString(R.string.tuup_ed_time), "${clockOf(start)} \u2013 ${clockOf(nap.endTs)}")
    Fact(uiString(R.string.tuup_ed_length), minutesText(nap.endTs - start))
    val slept = decodedAsleepMinutes(nap.stagesJSON, start).roundToInt()
    awakeMinutes(start, nap.endTs, slept.toDouble())?.let { Fact(uiString(R.string.tuup_tr_awake), spanShort(it)) }
    if (heart.isNotEmpty()) Fact(uiString(R.string.tuup_ed_mean), "${heart.map { it.bpm }.average().roundToInt()} bpm")
    if (slept > 0) Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(NightBlue).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("\u2212$slept min", style = NoopType.number(24f), color = OnNight, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(uiString(R.string.tuup_ed_debt), style = NoopType.body.copy(fontWeight = FontWeight.SemiBold), color = OnNight)
            Text(uiString(R.string.tuup_ed_debt_note), style = NoopType.footnote, color = OnNight.copy(alpha = 0.75f))
        }
    }
    if (heart.size > 1) {
        val (lo, hi) = heart.minOf { it.bpm } to heart.maxOf { it.bpm }
        CardHead(uiString(R.string.tuup_ed_beats)) { Note(uiString(R.string.tuup_ed_from_to, lo, hi)) }
        HeartStretch(heart, start, nap.endTs, start, nap.endTs, Palette.restColor, Modifier.fillMaxWidth().height(104.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Note(clockOf(start)); Note(clockOf(nap.endTs)) }
    }
    Box(
        Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset).clickable(role = Role.Button, onClick = onRemove),
        contentAlignment = Alignment.Center,
    ) { Text(uiString(R.string.tuup_ed_not_nap), style = NoopType.headline, color = Palette.textPrimary) }
}

@Composable
internal fun NapEditor(vm: AppViewModel, nap: SleepSession, onBack: () -> Unit, onSaved: (SleepSession) -> Unit, onRemove: () -> Unit) {
    val from = nap.effectiveStartTs
    val span = rememberSpan(from, nap.endTs)
    val heart by rememberHeart(vm, span.from, span.to)
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    EditorColumn(uiString(R.string.tuup_ed_title_nap), onBack) {
        SpanChart(span, heart, Palette.restColor)
        SpanSteppers(span)
        val inside = heart.filter { it.ts in span.start..span.end }
        Totals(listOfNotNull(
            minutesText(span.end - span.start) to uiString(R.string.tuup_ed_length_low),
            inside.takeIf { it.isNotEmpty() }?.let { "${it.map { s -> s.bpm }.average().roundToInt()}" to uiString(R.string.tuup_ed_mean_low) },
        ))
        PrimaryPill(uiString(R.string.tuup_ed_save), {
            saving = true
            scope.launch { onSaved(if (span.start == from && span.end == nap.endTs) nap else vm.moveNap(nap, span.start, span.end)) }
        }, fill = Palette.accent, enabled = !saving)
        RemoveButton(uiString(R.string.tuup_ed_remove_nap), onRemove)
    }
}

// MARK: - An activity

@Composable
internal fun ActivityEditor(vm: AppViewModel, row: WorkoutRow, onBack: () -> Unit, onSaved: (WorkoutRow) -> Unit, onRemoved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val span = rememberSpan(row.startTs, row.endTs)
    val heart by rememberHeart(vm, span.from, span.to)
    var sport by remember { mutableStateOf(row.sport) }
    val units = UnitPrefs.distanceSystem(context)
    val written = remember { row.distanceM?.let { String.format(Locale.getDefault(), "%.1f", inUnit(it, units)) } ?: "" }
    var distance by remember { mutableStateOf(written) }
    var saving by remember { mutableStateOf(false) }
    val moved = span.start != row.startTs || span.end != row.endTs
    // Not moved, the figures on the record stay as they are; moved, they follow the finger.
    var score by remember { mutableStateOf<ManualWorkoutRescore.Scored?>(null) }
    LaunchedEffect(span.start, span.end, heart) {
        if (!moved) { score = null; return@LaunchedEffect }
        delay(90)
        score = vm.scoreStretch(heart, span.start, span.end)
    }
    val removed = uiString(R.string.tuup_ed_removed)
    EditorColumn(uiString(R.string.tuup_ed_title), onBack) {
        val sports = remember {
            (listOf(row.sport) + RecentSportsPrefs.recent(context) + WorkoutEditing.relabelSports).distinctBy { WorkoutEditing.displaySport(it).lowercase() }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sports.forEach { s ->
                val on = s == sport
                Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Palette.accent else Palette.surfaceInset)
                        .selectable(on, role = Role.RadioButton) { sport = s }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(WorkoutEditing.displaySport(s), style = NoopType.headline, color = if (on) Palette.surfaceBase else Palette.textPrimary, maxLines = 1, softWrap = false) }
            }
        }
        SpanChart(span, heart, Palette.effortColor)
        val byDistance = row.distanceM != null || WorkoutSport.all.any { it.isDistanceSport && it.name.equals(sport, ignoreCase = true) }
        SpanSteppers(span) {
            if (byDistance) {
                RowLine()
                DistanceField(distance, UnitFormatter.distanceUnit(units)) { distance = it }
            }
        }
        Totals(listOfNotNull(
            minutesText(span.end - span.start) to uiString(R.string.tuup_ed_length_low),
            (score?.avgHr ?: row.avgHr)?.let { "$it" to uiString(R.string.tuup_ed_mean_low) },
            (if (score != null) score?.kcal else row.energyKcal)?.let { "${it.roundToInt()}" to "kcal" },
            (if (score != null) score?.strain else row.strain)?.let { UnitFormatter.effortDisplay(it, UnitPrefs.effortScale(context)) to uiString(R.string.tuup_ed_effort_low) },
        ))
        PrimaryPill(uiString(R.string.tuup_ed_save), {
            val meters = when {
                !byDistance -> null
                distance == written -> row.distanceM
                else -> distance.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { it / inUnit(1.0, units) }
            }
            if (!moved && sport == row.sport && meters == row.distanceM) onBack()
            else {
                saving = true
                if (sport != row.sport) RecentSportsPrefs.record(context, sport)
                scope.launch { onSaved(vm.changeActivity(row, span.start, span.end, sport, meters)) }
            }
        }, fill = Palette.accent, enabled = !saving)
        RemoveButton(uiString(R.string.tuup_ed_remove)) { vm.removeActivity(row, removed); onRemoved() }
    }
}

private fun inUnit(meters: Double, units: UnitSystem): Double =
    if (units == UnitSystem.IMPERIAL) UnitFormatter.kmToMiles(meters / 1000) else meters / 1000

// MARK: - Pieces of the editor

/** The stretch being edited inside the window its chart shows. */
internal class EditSpan(start: Long, end: Long, private val now: Long) {
    var start by mutableLongStateOf(start)
        private set
    var end by mutableLongStateOf(end)
        private set
    var from by mutableLongStateOf(start - MARGIN)
        private set
    var to by mutableLongStateOf(maxOf(end, minOf(end + MARGIN, now)))
        private set

    /** Never inverted, never past now, never over a day. False when [s]..[e] was refused. */
    fun set(s: Long, e: Long): Boolean {
        if (e - s < 60 || e - s > 86_400 || (e > now && e > end)) return false
        start = s
        end = e
        if (s < from) from = s - MARGIN
        if (e > to) to = maxOf(e, minOf(e + MARGIN, now))
        return true
    }

    /** The finger at [at] pulls one end, on whole minutes, and stays inside the window. */
    fun pull(first: Boolean, at: Long) {
        val t = Math.round(at / 60.0) * 60
        if (first) set(t.coerceIn(from, maxOf(from, end - 60)), end) else set(start, t.coerceIn(minOf(to, start + 60), to))
    }

    /** A clock time picked for one end, on the day that keeps the stretch together. */
    fun pick(first: Boolean, hour: Int, minute: Int, zone: ZoneId) {
        val base = Instant.ofEpochSecond(if (first) end else start).atZone(zone)
        val t = base.toLocalDate().atTime(hour, minute).atZone(zone)
        if (first) set((if (t.toEpochSecond() < end) t else t.minusDays(1)).toEpochSecond(), end)
        else set(start, (if (t.toEpochSecond() > start) t else t.plusDays(1)).toEpochSecond())
    }

    private companion object { const val MARGIN = 1_800L }
}

@Composable
private fun rememberSpan(start: Long, end: Long) = remember { EditSpan(start, end, System.currentTimeMillis() / 1000) }

@Composable
private fun rememberHeart(vm: AppViewModel, from: Long, to: Long): androidx.compose.runtime.State<List<HrSample>> {
    val heart = remember { mutableStateOf<List<HrSample>>(emptyList()) }
    LaunchedEffect(from, to) { heart.value = runCatching { vm.repo.hrSamplesUnion(vm.activeStrapId, from, to) }.getOrDefault(emptyList()) }
    return heart
}

@Composable
private fun EditorColumn(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    SheetColumn {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack)
            Text(title, style = NoopType.headline, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).semantics { heading() })
            Spacer(Modifier.width(44.dp))
        }
        content()
    }
}

@Composable
private fun SpanChart(span: EditSpan, heart: List<HrSample>, color: Color) {
    if (heart.size < 2) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.surfaceBase).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(uiString(R.string.tuup_ed_drag), style = NoopType.subhead, color = Palette.textSecondary)
        Spacer(Modifier.height(10.dp))
        HeartStretch(heart, span.from, span.to, span.start, span.end, color, Modifier.fillMaxWidth().height(120.dp), span::pull)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) { Note(clockOf(span.from)); Note(clockOf(span.to)) }
    }
}

/** The heart over [from]..[to] with [start]..[end] lit. With [onPull] its two ends follow the finger. */
@Composable
private fun HeartStretch(
    heart: List<HrSample>, from: Long, to: Long, start: Long, end: Long, color: Color, modifier: Modifier,
    onPull: ((first: Boolean, at: Long) -> Unit)? = null,
) {
    // One point a half minute: a second each is noise at this size.
    val points = remember(heart) { heart.groupBy { it.ts / 30 }.toSortedMap().map { (k, v) -> k * 30 + 15 to v.map { it.bpm }.average() } }
    if (points.size < 2) return
    val idle = Palette.textTertiary
    val grip = Palette.textPrimary
    val now by rememberUpdatedState(start to end)
    val pull by rememberUpdatedState(onPull)
    Canvas(
        modifier.then(if (onPull == null) Modifier else Modifier.pointerInput(from, to) {
            fun at(x: Float) = from + (x / size.width * (to - from)).toLong()
            awaitEachGesture {
                val down = awaitFirstDown()
                val first = abs(at(down.position.x) - now.first) < abs(at(down.position.x) - now.second)
                down.consume()
                horizontalDrag(down.id) { pull?.invoke(first, at(it.position.x)); it.consume() }
            }
        }),
    ) {
        val lo = points.minOf { it.second } - 2
        val hi = points.maxOf { it.second } + 2
        fun x(t: Long) = ((t - from).toFloat() / (to - from)) * size.width
        fun y(b: Double) = (size.height - 6.dp.toPx()) - ((b - lo) / (hi - lo)).toFloat() * (size.height - 12.dp.toPx())
        val line = Path()
        points.forEachIndexed { i, (t, b) ->
            if (i == 0 || t - points[i - 1].first > 300) line.moveTo(x(t), y(b)) else line.lineTo(x(t), y(b))
        }
        val a = x(start).coerceIn(0f, size.width)
        val b = x(end).coerceIn(0f, size.width)
        if (onPull != null) drawRect(color.copy(alpha = 0.2f), Offset(a, 0f), Size(b - a, size.height))
        else if (points.zipWithNext().all { (p, q) -> q.first - p.first <= 300 }) drawPath(
            Path().apply { addPath(line); lineTo(x(points.last().first), size.height); lineTo(x(points.first().first), size.height); close() },
            color.copy(alpha = 0.2f),
        )
        if (onPull != null) drawPath(line, idle, style = Stroke(2.dp.toPx()))
        clipRect(a, 0f, b, size.height) { drawPath(line, color, style = Stroke(2.5.dp.toPx())) }
        if (onPull != null) for (g in listOf(a, b)) {
            drawLine(grip, Offset(g, 0f), Offset(g, size.height), 2.dp.toPx())
            drawCircle(grip, 9.dp.toPx(), Offset(g, size.height / 2))
        }
    }
}

@Composable
private fun SpanSteppers(span: EditSpan, more: @Composable ColumnScope.() -> Unit = {}) = Column(Modifier.fillMaxWidth()) {
    SpanStepper(uiString(R.string.tuup_ed_start), span.start, { span.set(span.start + it, span.end) }) { h, m, z -> span.pick(true, h, m, z) }
    RowLine()
    SpanStepper(uiString(R.string.tuup_ed_end), span.end, { span.set(span.start, span.end + it) }) { h, m, z -> span.pick(false, h, m, z) }
    more()
}

/** One minute a tap; the time itself opens the clock for a jump. */
@Composable
private fun SpanStepper(name: String, at: Long, move: (Long) -> Unit, pick: (Int, Int, ZoneId) -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = NoopType.body, color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f))
        StepButton(TuupIcons.Minus, "$name: ${uiString(R.string.tuup_mo_earlier)}", Palette.surfaceInset, Palette.textPrimary) { move(-60) }
        Box(
            Modifier.heightIn(min = 48.dp).widthIn(min = 80.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                val zone = ZoneId.systemDefault()
                val t = Instant.ofEpochSecond(at).atZone(zone)
                TimePickerDialog(context, { _, h, m -> pick(h, m, zone) }, t.hour, t.minute, true).show()
            },
            contentAlignment = Alignment.Center,
        ) { Text(clockOf(at), style = NoopType.number(21f), color = Palette.textPrimary, maxLines = 1) }
        StepButton(TuupIcons.Plus, "$name: ${uiString(R.string.tuup_mo_later)}", Palette.surfaceInset, Palette.textPrimary) { move(60) }
    }
}

@Composable
private fun DistanceField(text: String, unit: String, onChange: (String) -> Unit) {
    val name = uiString(R.string.tuup_ed_distance)
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        BasicTextField(
            text, { v -> if (v.length <= 6 && v.all { it.isDigit() || it == ',' || it == '.' }) onChange(v) }, singleLine = true,
            textStyle = NoopType.number(19f).copy(color = Palette.textPrimary, textAlign = TextAlign.Center), cursorBrush = SolidColor(Palette.accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.semantics { contentDescription = name },
        ) { field -> Box(Modifier.size(88.dp, 46.dp).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset), contentAlignment = Alignment.Center) { field() } }
        Spacer(Modifier.width(8.dp))
        Note(unit)
    }
}

@Composable
private fun Totals(figures: List<Pair<String, String>>) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.surfaceBase).padding(horizontal = 6.dp, vertical = 12.dp),
) {
    figures.forEach { (value, name) ->
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = NoopType.number(19f), color = Palette.textPrimary, maxLines = 1)
            Text(name, style = NoopType.caption, color = Palette.textSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun RemoveButton(text: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick),
    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Outlined.Delete, null, tint = Palette.statusCritical, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(8.dp))
    Text(text, style = NoopType.headline, color = Palette.statusCritical)
}

@Composable
private fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(name, style = NoopType.body, color = Palette.textSecondary)
    Text(value, style = NoopType.bodyNumber, color = Palette.textPrimary)
}

private fun minutesText(seconds: Long): String {
    val m = (seconds / 60.0).roundToInt()
    return if (m < 60) "$m min" else spanText(m.toDouble())
}

// MARK: - The way back

/** "Removed · Undo" for a few seconds over whatever screen is open. */
@Composable
internal fun DayUndoStrip(vm: AppViewModel, modifier: Modifier = Modifier) {
    val undo by vm.dayUndo.collectAsStateWithLifecycle()
    var last by remember { mutableStateOf("") }
    LaunchedEffect(undo) {
        val u = undo ?: return@LaunchedEffect
        last = u.message
        delay(8_000)
        vm.forgetUndo(u)
    }
    AnimatedVisibility(undo != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        Row(
            Modifier.padding(horizontal = Metrics.screenPadding, vertical = 10.dp).fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp))
                .background(Palette.textPrimary).padding(start = 18.dp, end = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(undo?.message ?: last, style = NoopType.body, color = Palette.surfaceBase, modifier = Modifier.weight(1f))
            Box(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { vm.undoDay() }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(uiString(R.string.tuup_ed_undo), style = NoopType.headline, color = Palette.surfaceBase) }
        }
    }
}

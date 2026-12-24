package com.noop.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.MorningCheck
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

// The page that meets the person after waking: the night, five questions already answered as last time, OK.
// When to show it and what it opens with are decided in MorningCheck.

/** The short name and icon of a morning question; anything else in the journal keeps its own words. */
internal fun habitLook(question: String): Pair<Int?, ImageVector> = when (MorningCheck.questions.indexOf(question)) {
    0 -> R.string.tuup_mo_ate to TuupIcons.Meal
    1 -> R.string.tuup_mo_alcohol to TuupIcons.Glass
    2 -> R.string.tuup_mo_coffee to TuupIcons.Cup
    3 -> R.string.tuup_mo_screen to TuupIcons.Phone
    4 -> R.string.tuup_mo_stress to TuupIcons.Bolt
    else -> null to TuupIcons.Note
}

internal data class Morning(val day: String, val night: MorningCheck.Night, val answers: MorningCheck.Answers)

/** Everything the page needs right now, or null while there is nothing to ask. */
private suspend fun readMorning(vm: AppViewModel, lastSyncAt: Long?, pendingSync: Boolean): Morning? {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val now = System.currentTimeMillis() / 1000
    val id = vm.activeStrapId
    val journal = vm.repo.journal(JOURNAL_DEVICE_ID, "0000-01-01", "9999-12-31")
    if (journal.any { it.day == today.toString() && it.question in MorningCheck.questions }) return null
    val evening = today.minusDays(1).atTime(18, 0).atZone(zone).toEpochSecond()
    val heart = vm.repo.hrBucketsUnion(id, evening, now, 300).map { it.bucket }
    val night = MorningCheck.night(
        vm.repo.allSleepSessionsUnion(id, 30), MorningCheck.Strap(heart, lastSyncAt, pendingSync), now, zone, vm.repo.habitualMidsleepSec(id),
    ) ?: return null
    return Morning(today.toString(), night, MorningCheck.answers(journal, today.toString()))
}

/** Watches for the moment and puts the page over the app, once a day. */
@Composable
internal fun MorningCheckIn(vm: AppViewModel, onOpen: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val days by vm.recentDays.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val pending by remember { derivedStateOf { live.backfilling || live.historyPendingSync } }
    val lastSync by remember { derivedStateOf { live.lastSyncAt } }
    val minute by rememberMinute()
    var morning by remember { mutableStateOf<Morning?>(null) }
    var open by remember { mutableStateOf(false) }
    // A night that seems to be missing may only be on its way: it has to stay missing for a minute.
    var missingSince by remember { mutableLongStateOf(0L) }

    LaunchedEffect(open) { onOpen(open) }

    fun done(day: String) {
        NoopPrefs.of(context).edit().putString(NoopPrefs.KEY_LAST_JOURNAL_PROMPT, day).apply()
        open = false
    }

    LaunchedEffect(days, pending, lastSync, minute) {
        val today = LocalDate.now().toString()
        val asked = NoopPrefs.of(context).getString(NoopPrefs.KEY_LAST_JOURNAL_PROMPT, "") == today
        if (asked || !NoopPrefs.journalReminderEnabled(context) || vm.activeWorkout.value != null) return@LaunchedEffect
        val m = try {
            readMorning(vm, lastSync, pending)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            android.util.Log.w("Morning", "read: $e")
            null
        }
        if (m == null) { missingSince = 0L; return@LaunchedEffect }
        val now = System.currentTimeMillis()
        if (!m.night.found && !open) {
            if (missingSince == 0L) missingSince = now
            if (now - missingSince < 55_000) return@LaunchedEffect
        }
        morning = m
        open = true
    }

    AnimatedVisibility(open, enter = fadeIn(tween(if (rememberReduceMotion()) 0 else 260)), exit = fadeOut(tween(if (rememberReduceMotion()) 0 else 200))) {
        morning?.let { m ->
            MorningPage(m, onSkip = { done(m.day) }) { yes, times ->
                vm.saveMorning(m.day, yes, times)
                done(m.day)
            }
        }
    }
}

internal val NightBlue get() = if (Palette.isBlack) Color(0xFF0B1236) else Color(0xFF3449C4)
private val NightBlueDeep get() = if (Palette.isBlack) Color(0xFF1D2A6B) else Color(0xFF263899)
internal val OnNight = Color(0xFFF5F6F8)
private const val STEP_SEC = 600L

/** [onOk] gets the answers, and the night's times only when they were changed or asked for. */
@Composable
internal fun MorningPage(m: Morning, onSkip: () -> Unit, onOk: (List<Boolean>, Pair<Long, Long>?) -> Unit) {
    BackHandler(onBack = onSkip)
    var yes by rememberSaveable { mutableStateOf(m.answers.yes) }
    var start by rememberSaveable { mutableLongStateOf(m.night.start) }
    var end by rememberSaveable { mutableLongStateOf(m.night.end) }
    var moved by rememberSaveable { mutableStateOf(false) }
    // The last minutes of the night can still arrive while the page is open; hands off once it was adjusted.
    LaunchedEffect(m.night) { if (!moved) { start = m.night.start; end = m.night.end } }
    fun move(dStart: Long, dEnd: Long) {
        val a = start + dStart
        val b = end + dEnd
        if (b - a in 3_600L..57_600L && b <= System.currentTimeMillis() / 1000) { start = a; end = b; moved = true }
    }
    val doubt = m.night.doubtful
    // Time awake found inside the night stays out of the total while the edges move.
    val total = (m.night.asleepMin + ((end - start) - (m.night.end - m.night.start)) / 60.0).coerceAtLeast(0.0)

    Box(Modifier.fillMaxSize().background(Palette.surfaceBase).pointerInput(Unit) {}) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = Metrics.screenPadding).padding(top = 8.dp, bottom = 14.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(uiString(R.string.tuup_mo_title), style = NoopType.title1.copy(fontSize = 26.sp), color = Palette.textPrimary, maxLines = 1, modifier = Modifier.weight(1f).semantics { heading() })
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onSkip).padding(start = 16.dp, end = 4.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(uiString(R.string.tuup_mo_skip), style = NoopType.headline, color = Palette.textSecondary, maxLines = 1) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(Metrics.gap)) {
                if (doubt) ConfirmNight(total, start, end, ::move) else FoundNight(total, start, end, ::move)
                Questions(yes, answersLabel(m, yes)) { i, v -> yes = yes.toMutableList().also { it[i] = v } }
            }
            PrimaryPill("OK", { onOk(yes, if (moved || doubt) start to end else null) }, Modifier.height(56.dp), fill = if (Palette.isBlack) Palette.accent else TupGreen)
        }
    }
}

@Composable
private fun answersLabel(m: Morning, yes: List<Boolean>): String = when {
    m.answers.from == null -> ""
    yes != m.answers.yes -> uiString(R.string.tuup_mo_changed)
    m.answers.from == LocalDate.parse(m.day).minusDays(1).toString() -> uiString(R.string.tuup_mo_as_yesterday)
    else -> uiString(R.string.tuup_mo_as_last)
}

@Composable
private fun FoundNight(total: Double, start: Long, end: Long, move: (Long, Long) -> Unit) {
    var adjusting by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(CardShape(Metrics.cardRadius)).background(NightBlue).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiString(R.string.tuup_mo_slept), style = NoopType.body, color = OnNight, maxLines = 1)
                Text(spanText(total), style = NoopType.number(44f), color = OnNight, maxLines = 1)
            }
            Moon(Modifier.size(96.dp, 62.dp))
        }
        if (adjusting) {
            Stepper(uiString(R.string.tuup_mo_fell_asleep), start, NightBlueDeep, OnNight) { move(it, 0) }
            Stepper(uiString(R.string.tuup_mo_woke), end, NightBlueDeep, OnNight) { move(0, it) }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${clockOf(start)} \u2013 ${clockOf(end)}", style = NoopType.number(18f), color = OnNight, maxLines = 1)
                    awakeMinutes(start, end, total)?.let { Text(uiString(R.string.tuup_awake_min, spanShort(it)), style = NoopType.subhead, color = OnNight.copy(alpha = 0.75f), maxLines = 1) }
                }
                Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(14.dp)).background(NightBlueDeep).clickable(role = Role.Button) { adjusting = true }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(uiString(R.string.tuup_mo_adjust), style = NoopType.headline, color = OnNight, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun ConfirmNight(total: Double, start: Long, end: Long, move: (Long, Long) -> Unit) = NoopCard(padding = 16.dp) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(TuupIcons.Warn, null, tint = Palette.statusWarning, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(uiString(R.string.tuup_mo_confirm), style = NoopType.headline, color = Palette.textPrimary, maxLines = 2, modifier = Modifier.weight(1f))
            Text(spanText(total), style = NoopType.number(22f), color = Palette.textPrimary, maxLines = 1)
        }
        Stepper(uiString(R.string.tuup_mo_fell_asleep), start, Palette.surfaceInset, Palette.textPrimary) { move(it, 0) }
        Stepper(uiString(R.string.tuup_mo_woke), end, Palette.surfaceInset, Palette.textPrimary) { move(0, it) }
    }
}

@Composable
private fun Stepper(name: String, at: Long, fill: Color, ink: Color, move: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = NoopType.body, color = ink, maxLines = 1, modifier = Modifier.weight(1f))
        StepButton(TuupIcons.Minus, "$name: ${uiString(R.string.tuup_mo_earlier)}", fill, ink) { move(-STEP_SEC) }
        Text(clockOf(at), style = NoopType.number(22f), color = ink, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 84.dp))
        StepButton(TuupIcons.Plus, "$name: ${uiString(R.string.tuup_mo_later)}", fill, ink) { move(STEP_SEC) }
    }
}

/** One step a tap; held down it keeps going, so an hour is not six taps. */
@Composable
internal fun StepButton(icon: ImageVector, label: String, fill: Color, ink: Color, step: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    var ran by remember { mutableStateOf(false) }
    val act by androidx.compose.runtime.rememberUpdatedState(step)
    LaunchedEffect(down) {
        if (!down) return@LaunchedEffect
        ran = false
        delay(450)
        while (true) { ran = true; act(); delay(110) }
    }
    Box(
        Modifier.size(48.dp).liquidPress(press).clip(RoundedCornerShape(14.dp)).background(fill)
            .clickable(press, null, role = Role.Button) { if (ran) ran = false else step() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Questions(yes: List<Boolean>, note: String, answer: (Int, Boolean) -> Unit) = NoopCard(padding = 0.dp) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
        CardHead(uiString(R.string.tuup_mo_day_before)) { Note(note) }
        Spacer(Modifier.height(6.dp))
        MorningCheck.questions.forEachIndexed { i, q ->
            if (i > 0) RowLine()
            val (name, icon) = habitLook(q)
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = Palette.textSecondary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                val label = uiString(name!!)
                Text(label, style = NoopType.body.copy(fontWeight = FontWeight.Medium), color = Palette.textPrimary, maxLines = 2, modifier = Modifier.weight(1f).padding(end = 8.dp))
                YesNo(label, yes[i]) { answer(i, it) }
            }
        }
    }
}

@Composable
internal fun YesNo(question: String, yes: Boolean?, pick: (Boolean) -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Palette.surfaceBase).padding(3.dp).selectableGroup()
            .semantics { contentDescription = question },
    ) {
        for (side in listOf(false, true)) {
            val on = yes == side
            val fill by animateColorAsState(if (!on) Color.Transparent else if (side) (if (Palette.isBlack) Palette.accent else TupGreen) else Palette.hairlineStrong, tween(140), label = "answer")
            Box(
                Modifier.size(48.dp, 44.dp).clip(RoundedCornerShape(11.dp)).background(fill)
                    .selectable(on, role = Role.RadioButton) { pick(side) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    uiString(if (side) R.string.tuup_mo_yes else R.string.tuup_mo_no), style = NoopType.headline, maxLines = 1, softWrap = false,
                    color = if (!on) Palette.textSecondary else if (!side) Palette.textPrimary else Color(0xFF0B0C0F),
                )
            }
        }
    }
}

private val moon by lazy { PathParser().parsePathString("M88 38A26 26 0 1 1 60 4a21 21 0 0 0 28 34z").toPath() }

@Composable
private fun Moon(modifier: Modifier) = Canvas(modifier.clearAndSetSemantics {}) {
    scale(size.width / 96f, size.height / 62f, Offset.Zero) {
        drawPath(moon, Color(0xFFFFE09A))
        drawCircle(Color.White, 1.6f, Offset(8f, 12f))
        drawCircle(Color.White, 1.3f, Offset(24f, 38f))
        drawCircle(Color.White, 1.6f, Offset(90f, 9f))
    }
}

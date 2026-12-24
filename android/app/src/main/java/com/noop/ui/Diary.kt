package com.noop.ui

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.CaffeineActiveEstimate
import com.noop.analytics.CaffeineDecay
import com.noop.analytics.MorningCheck
import com.noop.data.JournalEntry
import com.noop.data.MoodStore
import com.noop.ui.AppViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// The journal: mood, the questions and caffeine of one day.

private enum class Mood(@StringRes val label: Int, val mouth: String) {
    AWFUL(R.string.tuup_aj_d_m1, "M14.5 30c3-5 12-5 15 0"),
    LOW(R.string.tuup_aj_d_m2, "M15.5 29c3-2.5 10-2.5 13 0"),
    OKAY(R.string.tuup_aj_d_m3, "M15.5 28h13"),
    GOOD(R.string.tuup_aj_d_m4, "M15.5 26c3 3 10 3 13 0"),
    GREAT(R.string.tuup_aj_d_m5, "M14.5 25c3 6 12 6 15 0"),
}

@Composable
internal fun DiaryScreen(vm: AppViewModel, open: (InsightsPart) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var offset by rememberSaveable { mutableStateOf(0L) }
    // A bar tapped on Today opens the journal on its own day.
    val asked by vm.pendingJournalDayOffset.collectAsStateWithLifecycle()
    LaunchedEffect(asked) { asked?.let { offset = it.coerceIn(0L, JOURNAL_BACKFILL_DAYS.toLong()); vm.requestJournalDay(null) } }
    val today = rememberToday()
    val key = journalDayKey(offset, today)
    val moods = remember { MoodStore(vm.repo) }
    var mood by remember(key) { mutableStateOf<Int?>(null) }
    var answers by remember(key) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    LaunchedEffect(key) {
        mood = moods.mood(key)?.roundToInt()
        answers = vm.repo.journal(JOURNAL_DEVICE_ID, key, key).associate { it.question to it.answeredYes }
    }

    var catalog by remember { mutableStateOf(loadJournalCatalogItems(context)) }
    var adding by remember { mutableStateOf(false) }
    if (adding) {
        var draft by remember { mutableStateOf("") }
        TextDialog(
            uiString(R.string.tuup_aj_d_new), draft, uiString(R.string.tuup_aj_d_new_hint), uiString(R.string.tuup_aj_s_save), uiString(R.string.tuup_aj_d_new_note),
            onText = { draft = it.take(60) }, onDismiss = { adding = false },
        ) {
            catalog = addCustomJournalItem(catalog, draft)
            saveJournalCatalogItems(context, catalog)
            adding = false
        }
    }
    SkyPage(uiString(R.string.tuup_aj_diary), onBack) {
        NoopCard(padding = 0.dp) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                DayStep(Icons.Outlined.ChevronLeft, uiString(R.string.tuup_aj_d_before), offset < JOURNAL_BACKFILL_DAYS) { offset++ }
                Text(dayWord(today.minusDays(offset)), style = NoopType.headline, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                DayStep(Icons.Outlined.ChevronRight, uiString(R.string.tuup_aj_d_after), offset > 0) { offset-- }
            }
        }
        SetCard {
            Text(if (offset == 0L) uiString(R.string.tuup_aj_d_how) else uiString(R.string.tuup_aj_d_how_was), style = NoopType.subhead, color = Palette.textSecondary)
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                Mood.entries.forEach { m ->
                    val value = m.ordinal + 1
                    MoodFace(m, mood == value, Modifier.weight(1f)) { mood = value; scope.launch { moods.setMood(key, value.toDouble()) } }
                }
            }
        }
        fun answer(question: String, yes: Boolean) {
            val again = answers[question] == yes
            answers = if (again) answers - question else answers + (question to yes)
            scope.launch {
                // Tapping the same answer again takes it back.
                if (again) vm.repo.deleteJournalEntry(JOURNAL_DEVICE_ID, key, question)
                else vm.repo.upsertJournal(listOf(JournalEntry(JOURNAL_DEVICE_ID, key, question, yes)))
            }
        }
        val asking = resolveJournalItems(emptyList(), catalog).filter { it.canonical in MorningCheck.questions || (it.custom && it.kind == JournalKind.Bool) }
            .sortedBy { MorningCheck.questions.indexOf(it.canonical).let { i -> if (i < 0) MorningCheck.questions.size else i } }
        SetGroup(
            if (offset == 0L) R.string.tuup_aj_d_when else R.string.tuup_aj_d_when_past,
            *asking.map<JournalCatalogItem, @Composable () -> Unit> { item ->
                {
                    val label = item.displayName ?: habitLook(item.canonical).first?.let { uiString(it) } ?: localLiteral(item.canonical)
                    SetRow(label, trailing = { YesNo(label, answers[item.canonical]) { answer(item.canonical, it) } })
                }
            }.toTypedArray(),
            { SetRow(uiString(R.string.tuup_aj_d_more), uiString(R.string.tuup_aj_d_more_n)) { open(InsightsPart.QUESTIONS) } },
            { SetRow(uiString(R.string.tuup_aj_d_new), titleColor = Palette.accent, onClick = { adding = true }, chevron = false) },
        )
        CaffeineGroup { open(InsightsPart.CAFFEINE) }
        SetGroup(null, { SetRow(uiString(R.string.tuup_aj_d_mood), uiString(R.string.tuup_aj_d_mood_n)) { open(InsightsPart.MOOD) } })
    }
}

/** Today, kept right when the app is left open past midnight. */
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) today = LocalDate.now() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    return today
}

@Composable
private fun DayStep(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) = IconButton(onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
    Icon(icon, label, tint = if (enabled) Palette.textPrimary else Palette.hairlineStrong)
}

@Composable
private fun MoodFace(mood: Mood, picked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val mouth = remember(mood) { PathParser().parsePathString("M15.5 17v1.5M28.5 17v1.5" + mood.mouth).toPath() }
    val fill = if (picked) Palette.accent else Palette.surfaceInset
    val ink = if (picked) Palette.surfaceBase else Palette.textPrimary
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).selectable(picked, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(44.dp)) {
            drawCircle(fill)
            scale(size.width / 44f, size.height / 44f, Offset.Zero) { drawPath(mouth, ink, style = Stroke(2.6f, cap = StrokeCap.Round)) }
        }
        Text(uiString(mood.label), style = NoopType.caption, color = if (picked) Palette.textPrimary else Palette.textSecondary, maxLines = 1)
    }
}

private const val COFFEE_MG = 95
private const val TEA_MG = 45

@Composable
private fun CaffeineGroup(more: () -> Unit) {
    val context = LocalContext.current
    var intakes by remember { mutableStateOf(loadCaffeineIntakes(context)) }
    var warn by remember { mutableStateOf(NoopPrefs.caffeineCutoffEnabled(context)) }
    var other by remember { mutableStateOf(false) }
    val bed = NoopPrefs.caffeineBedtimeMinutes(context)
    fun took(mg: String) {
        val at = java.time.ZonedDateTime.now()
        intakes = addCaffeineIntake(context, at.toEpochSecond(), mg)
        val late = warn && CaffeineDecay.isPastCutoff(at.hour * 60 + at.minute, bed)
        Toast.makeText(context, if (late) uiString(R.string.tuup_aj_c_late) else uiString(R.string.tuup_aj_c_ok), Toast.LENGTH_SHORT).show()
    }
    if (other) {
        var draft by remember { mutableStateOf("") }
        TextDialog(
            uiString(R.string.tuup_aj_c_other_title), draft, uiString(R.string.tuup_aj_c_mg_hint), uiString(R.string.tuup_aj_s_save), uiString(R.string.tuup_aj_c_mg_n),
            onText = { t -> draft = t.filter(Char::isDigit).take(4) }, onDismiss = { other = false },
        ) { other = false; took(draft) }
    }
    val now = System.currentTimeMillis() / 1000L
    val body = CaffeineActiveEstimate.compute(intakes, now)
    SetGroup(
        R.string.tuup_aj_c_title,
        {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiString(R.string.tuup_aj_c_now), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    Note(uiString(R.string.tuup_aj_c_count, COFFEE_MG, TEA_MG))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NoopButton(uiString(R.string.tuup_aj_c_coffee), kind = NoopButtonKind.Secondary, modifier = Modifier.weight(1f)) { took("$COFFEE_MG") }
                    NoopButton(uiString(R.string.tuup_aj_c_tea), kind = NoopButtonKind.Secondary, modifier = Modifier.weight(1f)) { took("$TEA_MG") }
                    NoopButton(uiString(R.string.tuup_aj_c_other), kind = NoopButtonKind.Secondary, modifier = Modifier.weight(1f)) { other = true }
                }
            }
        },
        if (!body.hasActive) null else {
            {
                val last = intakes.filter { it.atEpochSec <= now }.maxOf { it.atEpochSec }
                // Below a quarter of a cup, two half-lives after the last one, it no longer counts.
                val until = Instant.ofEpochSecond(last).plusSeconds((2 * CaffeineDecay.DEFAULT_HALF_LIFE_HOURS * 3_600).toLong()).atZone(ZoneId.systemDefault())
                SetRow(
                    uiString(R.string.tuup_aj_c_left), uiString(R.string.tuup_aj_c_until, minutesClock(until.hour * 60)),
                    value = body.totalRemainingMg?.let { "${it.roundToInt()} mg" } ?: uiString(R.string.tuup_aj_yes_some),
                )
            }
        },
        { SetSwitch(uiString(R.string.tuup_aj_c_warn), uiString(R.string.tuup_aj_c_warn_n), warn) { warn = it; NoopPrefs.setCaffeineCutoffEnabled(context, it) } },
        { SetRow(uiString(R.string.tuup_aj_c_all), onClick = more) },
    )
}

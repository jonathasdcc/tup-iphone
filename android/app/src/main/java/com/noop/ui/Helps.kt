package com.noop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.analytics.MorningCheck
import com.noop.data.JournalEntry
import com.noop.ui.AppViewModel
import java.time.LocalDate
import kotlin.math.roundToInt

// What helps you: how each habit goes along with the next morning, in plain words.

/** The short name of a habit, for a title. */
@Composable
internal fun habitName(question: String): String = when (MorningCheck.questions.indexOf(question)) {
    0 -> uiString(R.string.tuup_aj_hn_ate)
    1 -> uiString(R.string.tuup_aj_hn_alcohol)
    2 -> uiString(R.string.tuup_aj_hn_coffee)
    3 -> uiString(R.string.tuup_aj_hn_screen)
    4 -> uiString(R.string.tuup_aj_hn_stress)
    else -> when (question) {
        "Did you take magnesium?" -> uiString(R.string.tuup_aj_hn_magnesium)
        "Did you use a sauna?" -> uiString(R.string.tuup_aj_hn_sauna)
        "Did you share your bed?" -> uiString(R.string.tuup_aj_hn_bed)
        "Did you read before bed?" -> uiString(R.string.tuup_aj_hn_read)
        "Did you feel sick or ill?" -> uiString(R.string.tuup_aj_hn_ill)
        else -> localLiteral(question)
    }
}

/** Days on each side from which a difference stops being called early. */
private const val SURE_DAYS = 10

@Composable
internal fun HelpsScreen(vm: AppViewModel, open: (InsightsPart) -> Unit, openDiary: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val days by vm.recentDays.collectAsStateWithLifecycle()
    var outcome by remember { mutableStateOf(InsightsOutcome.Recovery) }
    val journal by produceState<List<JournalEntry>?>(null) {
        value = mergeJournalEntries(vm.repo.journal("my-whoop", "0000-01-01", "9999-12-31"), vm.repo.journal(JOURNAL_DEVICE_ID, "0000-01-01", "9999-12-31"))
    }
    val catalog = remember { loadJournalCatalogItems(context) }
    val habits = remember(journal, days, outcome) {
        journal?.let { rows -> MorningCheck.habits(rows, days.mapNotNull { d -> outcome.pick(d)?.let { d.day to it } }.toMap(), LocalDate.now()) }
    }
    SkyPage(uiString(R.string.tuup_aj_helps), onBack) {
        SegmentedPillControl(
            InsightsOutcome.entries.toList(), outcome,
            {
                when (it) {
                    InsightsOutcome.Recovery -> uiString(R.string.tuup_le_recovery)
                    InsightsOutcome.Sleep -> uiString(R.string.tuup_aj_h_sleep)
                    InsightsOutcome.Rhr -> uiString(R.string.tuup_aj_h_heart)
                    InsightsOutcome.Hrv -> uiString(R.string.tuup_aj_h_hrv)
                }
            },
            { outcome = it }, Modifier.fillMaxWidth(), adaptsToAvailableWidth = true,
        )
        SetNote(
            when (outcome) {
                InsightsOutcome.Recovery -> uiString(R.string.tuup_aj_h_n1)
                InsightsOutcome.Sleep -> uiString(R.string.tuup_aj_h_n2)
                InsightsOutcome.Rhr -> uiString(R.string.tuup_aj_h_n3)
                InsightsOutcome.Hrv -> uiString(R.string.tuup_aj_h_n4)
            },
        )
        val known = habits.orEmpty().filter { it.delta != null }
        known.forEach { HabitCard(it, outcome, journalName(catalog, it.question)) }
        if (habits != null && known.isEmpty()) SetCard {
            Text(uiString(R.string.tuup_aj_h_none), style = NoopType.headline, color = Palette.textPrimary)
            Text(uiString(R.string.tuup_aj_h_none_n), style = NoopType.subhead, color = Palette.textSecondary)
        }
        val waiting = habits.orEmpty().filter { it.delta == null && it.yes + it.no > 0 }.take(5)
        SetGroup(
            R.string.tuup_aj_h_soon,
            *waiting.map<MorningCheck.Habit, @Composable () -> Unit> { h ->
                {
                    val need = when {
                        h.missingYes == 0 -> uiString(R.string.tuup_aj_h_need_no, h.missingNo)
                        h.missingNo == 0 -> uiString(R.string.tuup_aj_h_need_yes, h.missingYes)
                        else -> uiString(R.string.tuup_aj_h_need, h.missingYes, h.missingNo)
                    }
                    SetRow(journalName(catalog, h.question), need)
                }
            }.toTypedArray(),
        )
        SetGroup(
            null,
            { SetRow(uiString(R.string.tuup_aj_h_test), uiString(R.string.tuup_aj_h_test_n)) { open(InsightsPart.TEST) } },
            { SetRow(uiString(R.string.tuup_aj_h_cost), uiString(R.string.tuup_aj_h_cost_n)) { open(InsightsPart.COST) } },
            { SetRow(uiString(R.string.tuup_aj_h_dose), uiString(R.string.tuup_aj_h_dose_n)) { open(InsightsPart.DOSE) } },
            { SetRow(uiString(R.string.tuup_aj_h_links), uiString(R.string.tuup_aj_h_links_n)) { open(InsightsPart.LINKS) } },
            { SetRow(uiString(R.string.tuup_aj_h_diary), uiString(R.string.tuup_aj_h_diary_n), onClick = openDiary) },
        )
    }
}

@Composable
private fun journalName(catalog: List<JournalCatalogItem>, question: String): String {
    val shown = journalDisplayName(catalog, question)
    return if (shown == question.trim()) habitName(question) else shown
}

@Composable
private fun HabitCard(h: MorningCheck.Habit, outcome: InsightsOutcome, name: String) {
    val delta = h.delta ?: return
    val with = h.withIt ?: return
    val without = h.withoutIt ?: return
    val step = delta.roundToInt()
    val good = (delta > 0) == outcome.higherIsBetter
    val sure = minOf(h.yes, h.no) >= SURE_DAYS
    val color = when {
        step == 0 -> Palette.textSecondary
        good -> Palette.chargeColor
        sure -> Palette.metricRose
        else -> Palette.statusWarning
    }
    SetCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
            Text(if (step == 0) "0" else if (step > 0) "+$step" else "−${-step}", style = NoopType.headline, color = color)
        }
        // Percentages fill to 100; the others to a little past the larger of the two.
        val top = if (outcome == InsightsOutcome.Recovery || outcome == InsightsOutcome.Sleep) 100.0 else maxOf(with, without) * 1.15
        HabitBar(uiString(R.string.tuup_aj_h_with), with, top, color, outcome)
        HabitBar(uiString(R.string.tuup_aj_h_without), without, top, Palette.textTertiary, outcome)
        val nights = h.yes + h.no
        Text(
            if (sure) uiString(R.string.tuup_aj_h_sure, nights) else uiString(R.string.tuup_aj_h_early, nights),
            style = NoopType.footnote, color = Palette.textSecondary,
        )
    }
}

@Composable
internal fun HabitBar(label: String, value: Double, top: Double, color: Color, outcome: InsightsOutcome) = Row(
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Text(label, style = NoopType.footnote, color = Palette.textSecondary, modifier = Modifier.width(38.dp))
    Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(Palette.surfaceInset)) {
        Box(Modifier.fillMaxWidth((value / top).coerceIn(0.02, 1.0).toFloat()).height(10.dp).clip(CircleShape).background(color))
    }
    Text(outcome.format(value), style = NoopType.footnote, color = Palette.textPrimary, textAlign = TextAlign.End, modifier = Modifier.width(56.dp))
}

/** A page of its own with the way back on top, over the same sky as the rest. */
@Composable
internal fun SkyPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val sky = remember { NoopPrefs.showDayCycleBackground(context) }
    val behind = remember { NoopPrefs.skyBehindCards(context) }
    ScreenScaffold(
        title = title, leading = { BackButton(onBack) }, topBackground = screenBackdropSlot(sky, behind),
        fullBleedBackground = screenBackdropFullBleed(sky, behind), content = content,
    )
}

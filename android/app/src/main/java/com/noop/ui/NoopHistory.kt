package com.noop.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.noop.R
import com.noop.ingest.NoopBackupImporter
import com.noop.ingest.NoopBackupImporter.Added
import com.noop.ingest.NoopBackupImporter.Contents
import com.noop.ingest.NoopBackupImporter.Opened
import com.noop.ingest.NoopBackupImporter.Problem
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Bringing in a NOOP backup: [pick] asks for the file, [open] takes one that was already chosen. */
internal class NoopHistory(val pick: () -> Unit, val open: (Uri) -> Unit)

/** Draws its own questions and answers over the screen that calls it. */
@Composable
internal fun rememberNoopHistory(vm: AppViewModel): NoopHistory {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<HistoryStep?>(null) }

    fun open(uri: Uri) {
        step = HistoryStep.Busy
        scope.launch {
            step = when (val r = withContext(Dispatchers.IO) { NoopBackupImporter.open(context, uri) }) {
                is Opened.Ready -> HistoryStep.Ask(r.contents)
                is Opened.Failed -> HistoryStep.Bad(r.problem)
            }
        }
    }
    fun merge() {
        step = HistoryStep.Busy
        scope.launch {
            val added = withContext(Dispatchers.IO) { runCatching { NoopBackupImporter.merge(context) } }
            added.onSuccess {
                vm.ble.externalLog("Import NOOP backup: days=${it.days}, nights=${it.nights}, workouts=${it.workouts}, answers=${it.answers}, hr=${it.samples}")
                vm.loadWorkouts()
            }.onFailure { vm.ble.externalLog("Import NOOP backup failed: ${it.javaClass.simpleName}") }
            step = added.fold({ HistoryStep.Done(it) }, { HistoryStep.Bad(null) })
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) open(uri) }
    HistoryDialog(step, onMerge = ::merge, onClose = {
        if (step is HistoryStep.Ask) scope.launch(Dispatchers.IO) { NoopBackupImporter.discard(context) }
        step = null
    })
    return NoopHistory({ launcher.launch(arrayOf("*/*")) }, ::open)
}

internal sealed interface HistoryStep {
    data object Busy : HistoryStep
    data class Ask(val contents: Contents) : HistoryStep
    data class Done(val added: Added) : HistoryStep
    /** [problem] is null when the file was fine and joining it failed. */
    data class Bad(val problem: Problem?) : HistoryStep
}

@Composable
internal fun HistoryDialog(step: HistoryStep?, onMerge: () -> Unit, onClose: () -> Unit) {
    when (step) {
        null -> Unit
        HistoryStep.Busy -> AlertDialog(
            onDismissRequest = {}, containerColor = Palette.surfaceOverlay, confirmButton = {},
            title = { Text(uiString(R.string.tuup_nh_busy), style = NoopType.title2, color = Palette.textPrimary) },
            text = { NoopBusyRow() },
        )
        is HistoryStep.Ask -> AskDialog(
            uiString(R.string.tuup_nh_ask), contentsText(step.contents), uiString(R.string.tuup_nh_bring), onDismiss = onClose, onOk = onMerge,
        )
        is HistoryStep.Done -> Told(
            uiString(if (step.added.nothing) R.string.tuup_nh_same else R.string.tuup_nh_done), addedText(step.added), onClose,
        )
        is HistoryStep.Bad -> Told(uiString(R.string.tuup_nh_bad), problemText(step.problem), onClose)
    }
}

@Composable
private fun Told(title: String, body: String, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose, containerColor = Palette.surfaceOverlay,
    title = { Text(title, style = NoopType.title2, color = Palette.textPrimary) },
    text = { Text(body, style = NoopType.subhead, color = Palette.textSecondary) },
    confirmButton = { TextButton(onClose) { Text(uiString(R.string.tuup_nh_ok), style = NoopType.body, color = Palette.accent) } },
)

private fun counted(vararg parts: Pair<Int, Pair<Int, Int>>): String =
    parts.filter { it.first > 0 }.joinToString(" · ") { (n, words) -> uiString(if (n == 1) words.first else words.second, n) }

private val DAYS = R.string.tuup_nh_day to R.string.tuup_nh_days
private val NIGHTS = R.string.tuup_nh_night to R.string.tuup_nh_nights
private val WORKOUTS = R.string.tuup_nh_workout to R.string.tuup_nh_workouts
private val ANSWERS = R.string.tuup_nh_answer to R.string.tuup_nh_answers
private val BEATS = R.string.tuup_nh_beat to R.string.tuup_nh_beats

private fun contentsText(c: Contents): String {
    fun shown(day: String) = LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    val span = if (c.firstDay != null && c.lastDay != null) uiString(R.string.tuup_nh_span, shown(c.firstDay), shown(c.lastDay)) else null
    val held = counted(c.days to DAYS, c.nights to NIGHTS, c.workouts to WORKOUTS).ifEmpty { null }
    return listOfNotNull(listOfNotNull(span, held).joinToString("\n").ifEmpty { null }, uiString(R.string.tuup_nh_keeps), uiString(if (c.stranger) R.string.tuup_nh_stranger else R.string.tuup_nh_yours)).joinToString("\n\n")
}

private fun addedText(a: Added): String {
    val kept = if (a.daysKept > 0) uiString(if (a.daysKept == 1) R.string.tuup_nh_kept_one else R.string.tuup_nh_kept, a.daysKept) else null
    if (a.nothing) return uiString(R.string.tuup_nh_same_n)
    return listOfNotNull(counted(a.days to DAYS, a.nights to NIGHTS, a.workouts to WORKOUTS, a.answers to ANSWERS, a.samples to BEATS), kept).joinToString("\n\n")
}

private fun problemText(problem: Problem?): String = uiString(
    when (problem) {
        Problem.UNREADABLE -> R.string.tuup_nh_e_read
        Problem.NOT_NOOP -> R.string.tuup_nh_e_other
        Problem.DAMAGED -> R.string.tuup_nh_e_damaged
        Problem.TOO_LARGE -> R.string.tuup_nh_e_large
        Problem.UNKNOWN_LAYOUT -> R.string.tuup_nh_e_newer
        Problem.EMPTY -> R.string.tuup_nh_e_empty
        null -> R.string.tuup_nh_e_join
    },
)

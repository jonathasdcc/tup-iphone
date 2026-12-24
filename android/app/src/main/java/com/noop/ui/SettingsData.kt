package com.noop.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.data.DataBackup
import com.noop.ingest.WhoopCsvExporter
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Copies, bringing history in and taking it out.

@Composable
internal fun DataPage(vm: AppViewModel, go: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tree by remember { mutableStateOf(BackupSyncPrefs.treeUri(context)) }
    var auto by remember { mutableStateOf(BackupSyncPrefs.autoEnabled(context)) }
    var last by remember { mutableStateOf(BackupSyncPrefs.lastBackupMs(context)) }
    var keep by remember { mutableStateOf(BackupSyncPrefs.keepCount(context)) }
    var minute by remember { mutableStateOf(BackupSyncPrefs.backupMinute(context)) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<BackupSync.SnapshotDoc>>(emptyList()) }
    var restoring by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    var tooBig by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun copyNow() {
        busy = true
        scope.launch {
            try {
                val ok = withContext(Dispatchers.IO) { BackupSync.backupNow(context) }
                last = BackupSyncPrefs.lastBackupMs(context)
                say(if (ok) uiString(R.string.tuup_aj_d_done) else uiString(R.string.tuup_aj_d_failed))
            } finally { busy = false }
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            BackupSyncPrefs.setTreeUri(context, uri)
            // Choosing where to save is asking for the copy: it starts now and repeats every day.
            BackupSyncPrefs.setAutoEnabled(context, true)
            tree = uri
            auto = true
            runCatching { BackupSync.reschedule(context) }
            copyNow()
        }
    }
    fun restore(uri: Uri, oversize: Boolean = false) {
        busy = true
        scope.launch {
            try {
                when (val r = withContext(Dispatchers.IO) { DataBackup.importFrom(context, uri, allowOversize = oversize) }) {
                    is DataBackup.ImportResult.NeedsRestart -> {
                        say(uiString(R.string.tuup_aj_d_restored))
                        // Leaving the page must not leave the old data open over the new file.
                        withContext(NonCancellable) {
                            delay(800)
                            val app = context.applicationContext
                            app.packageManager.getLaunchIntentForPackage(app.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)?.let { app.startActivity(it) }
                            Runtime.getRuntime().exit(0)
                        }
                    }
                    is DataBackup.ImportResult.Failed -> failed = r.message
                    is DataBackup.ImportResult.TooLarge -> if (oversize) failed = r.message else tooBig = uri to r.message
                }
            } finally { busy = false }
        }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) restoring = uiString(R.string.tuup_aj_d_that_file) to uri }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { DataBackup.exportTo(context, uri) } }
                    .onSuccess { say(uiString(R.string.tuup_aj_d_exported)) }.onFailure { failed = it.message.orEmpty() }
                busy = false
            }
        }
    }
    val saveSheet = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { WhoopCsvExporter.exportZip(context, uri, vm.repo, vm.activeStrapId) } }
                    .onSuccess { say(uiString(R.string.tuup_aj_d_sheet_ok)) }.onFailure { say(uiString(R.string.tuup_aj_d_sheet_bad, it.message.orEmpty())) }
                busy = false
            }
        }
    }

    val stale = auto && tree != null && last > 0 && BackupSync.isBackupStale(last, System.currentTimeMillis())
    SetGroup(
        R.string.tuup_aj_d_copy,
        {
            SetSwitch(uiString(R.string.tuup_aj_d_auto), uiString(R.string.tuup_aj_d_auto_n), auto && tree != null, enabled = !busy) { on ->
                if (on && tree == null) pickFolder.launch(null) else { auto = on; BackupSyncPrefs.setAutoEnabled(context, on); runCatching { BackupSync.reschedule(context) } }
            }
        },
        {
            SetRow(
                uiString(R.string.tuup_aj_d_folder), if (tree == null) uiString(R.string.tuup_aj_d_folder_n) else null,
                value = tree?.let(::folderName) ?: uiString(R.string.tuup_aj_p_photo_pick),
            ) { pickFolder.launch(null) }
        },
        {
            SetRow(
                uiString(R.string.tuup_aj_d_last), if (stale) uiString(R.string.tuup_aj_d_stale) else null,
                value = if (last > 0) android.text.format.DateUtils.getRelativeTimeSpanString(last).toString() else uiString(R.string.tuup_aj_d_never), valueColor = if (stale) Palette.statusWarning else Palette.textSecondary,
            )
        },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NoopButton(uiString(R.string.tuup_aj_d_now), enabled = !busy, modifier = Modifier.weight(1f)) { if (tree == null) pickFolder.launch(null) else copyNow() }
        NoopButton(uiString(R.string.tuup_aj_d_restore), kind = NoopButtonKind.Secondary, enabled = !busy, modifier = Modifier.weight(1f)) {
            val folder = tree
            if (folder == null) pickFile.launch(RESTORE_TYPES) else scope.launch {
                found = withContext(Dispatchers.IO) { runCatching { BackupSync.listSnapshotDocs(context, folder) }.getOrDefault(emptyList()) }
                if (found.isEmpty()) pickFile.launch(RESTORE_TYPES)
            }
        }
    }
    if (busy) NoopBusyRow()
    SetNote(uiString(R.string.tuup_aj_d_open))
    SetGroup(
        null,
        { val t = uiString(R.string.tuup_aj_d_time); SetRow(t, trailing = { TimeChip(minute, t) { minute = it; BackupSyncPrefs.setBackupMinute(context, it); runCatching { BackupSync.applyTimeChange(context) } } }) },
        {
            val at = KEEP_OPTIONS.indexOfFirst { it >= keep }.coerceAtLeast(0)
            fun set(i: Int) { keep = KEEP_OPTIONS[i.coerceIn(KEEP_OPTIONS.indices)]; BackupSyncPrefs.setKeepCount(context, keep) }
            val t = uiString(R.string.tuup_aj_d_keep)
            SetRow(t, uiString(R.string.tuup_aj_d_keep_n), trailing = { StepperField("$keep", "$t, $keep", onMinus = { set(at - 1) }, onPlus = { set(at + 1) }) })
        },
        { SetRow(uiString(R.string.tuup_aj_d_file), uiString(R.string.tuup_aj_d_file_n)) { if (!busy) saveFile.launch("tup-${LocalDate.now()}.noopbak") } },
    )
    fun bring(title: String, sub: String): @Composable () -> Unit = { SetRow(title, sub) { go(Destination.DataSources.route) } }
    SetGroup(
        R.string.tuup_aj_d_bring,
        bring(uiString(R.string.tuup_aj_d_whoop), uiString(R.string.tuup_aj_d_whoop_n)),
        bring(uiString(R.string.tuup_aj_d_hc), uiString(R.string.tuup_aj_d_hc_n)),
        bring(uiString(R.string.tuup_aj_d_apps), uiString(R.string.tuup_aj_d_apps_n)),
    )
    SetTitle(R.string.tuup_aj_d_out, Modifier.padding(start = 4.dp))
    TrendsReportExportSection(vm)
    SetGroup(null, { SetRow(uiString(R.string.tuup_aj_d_sheet), uiString(R.string.tuup_aj_d_sheet_n)) { if (!busy) saveSheet.launch("tup-${LocalDate.now()}.zip") } })

    if (found.isNotEmpty()) AlertDialog(
        onDismissRequest = { found = emptyList() }, containerColor = Palette.surfaceOverlay,
        title = { Text(uiString(R.string.tuup_aj_d_which), style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                found.forEach { doc ->
                    val name = if (doc.timeMs > 0) android.text.format.DateUtils.getRelativeTimeSpanString(doc.timeMs).toString() else doc.name
                    SetRow(name) { found = emptyList(); restoring = name to doc.uri }
                }
                SetRow(uiString(R.string.tuup_aj_d_other_file)) { found = emptyList(); pickFile.launch(RESTORE_TYPES) }
            }
        },
        confirmButton = { TextButton({ found = emptyList() }) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
    )
    restoring?.let { (name, uri) ->
        AskDialog(
            uiString(R.string.tuup_aj_d_sure), uiString(R.string.tuup_aj_d_sure_n, name),
            uiString(R.string.tuup_aj_d_replace), danger = true, onDismiss = { restoring = null },
        ) { restoring = null; restore(uri) }
    }
    tooBig?.let { (uri, _) ->
        AskDialog(uiString(R.string.tuup_aj_d_big), uiString(R.string.tuup_aj_d_big_n), uiString(R.string.tuup_aj_d_try), onDismiss = { tooBig = null }) { tooBig = null; restore(uri, oversize = true) }
    }
    failed?.let { BackupFailureDialog(it) { failed = null } }
}

private val KEEP_OPTIONS = listOf(1, 3, 5, 7, 10, 14)
private val RESTORE_TYPES = arrayOf("*/*")

/** The name of the folder as people know it, from the end of its address. */
private fun folderName(tree: Uri): String {
    val end = tree.lastPathSegment.orEmpty()
    if (tree.authority == "com.google.android.apps.docs.storage") return "Google Drive"
    return end.substringAfterLast(':').substringAfterLast('/').take(22).ifBlank { uiString(R.string.tuup_aj_d_chosen) }
}

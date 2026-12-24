package com.noop.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import com.noop.ingest.WhoopCsvExporter
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Copies, bringing history in and taking it out.

@Composable
internal fun DataPage(vm: AppViewModel, open: (SettingsPage) -> Unit, go: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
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

    SetGroup(null, { SetRow(uiString(SettingsPage.COPY.titleRes), uiString(R.string.tuup_cp_title_n)) { open(SettingsPage.COPY) } })
    if (busy) NoopBusyRow()
    val noop = rememberNoopHistory(vm)
    fun bring(title: String, sub: String): @Composable () -> Unit = { SetRow(title, sub) { go(Destination.DataSources.route) } }
    SetGroup(
        R.string.tuup_aj_d_bring,
        bring(uiString(R.string.tuup_aj_d_whoop), uiString(R.string.tuup_aj_d_whoop_n)),
        { SetRow(uiString(R.string.tuup_nh_from), uiString(R.string.tuup_nh_from_n)) { if (!busy) noop.pick() } },
        bring(uiString(R.string.tuup_aj_d_hc), uiString(R.string.tuup_aj_d_hc_n)),
        bring(uiString(R.string.tuup_aj_d_apps), uiString(R.string.tuup_aj_d_apps_n)),
    )
    SetTitle(R.string.tuup_aj_d_out, Modifier.padding(start = 4.dp))
    TrendsReportExportSection(vm)
    SetGroup(null, { SetRow(uiString(R.string.tuup_aj_d_sheet), uiString(R.string.tuup_aj_d_sheet_n)) { if (!busy) saveSheet.launch("tup-${LocalDate.now()}.zip") } })
}

internal val KEEP_OPTIONS = listOf(1, 3, 5, 7, 10, 14)
internal val RESTORE_TYPES = arrayOf("*/*")

/** The name of the folder as people know it, from the end of its address. */
internal fun folderName(tree: Uri): String {
    val end = tree.lastPathSegment.orEmpty()
    if (tree.authority == "com.google.android.apps.docs.storage") return "Google Drive"
    return end.substringAfterLast(':').substringAfterLast('/').take(22).ifBlank { uiString(R.string.tuup_aj_d_chosen) }
}

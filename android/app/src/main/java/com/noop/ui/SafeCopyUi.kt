package com.noop.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.PhoneIphone
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.R
import com.noop.cloud.CopyLook
import com.noop.cloud.CopyPlace
import com.noop.cloud.CopyProblem
import com.noop.cloud.CopyStop
import com.noop.cloud.DriveApi
import com.noop.cloud.DriveAuth
import com.noop.cloud.DriveCopy
import com.noop.cloud.SafeCopy
import com.noop.data.DataBackup
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The safety copy on screen: the card on top of Settings, its page, and its step in the introduction.

private fun inDrive(uri: Uri) = uri.authority?.startsWith("com.google.android.apps.docs") == true

/** What is remembered about the copy, read again each time it changes. */
internal class CopyNow(context: Context) {
    val place = BackupSyncPrefs.place(context)
    val auto = BackupSyncPrefs.autoEnabled(context)
    val everyDays = BackupSyncPrefs.everyDays(context)
    val last = BackupSyncPrefs.lastBackupMs(context)
    val problem = BackupSyncPrefs.problem(context)
    val wifiOnly = BackupSyncPrefs.wifiOnly(context)
    val email = BackupSyncPrefs.email(context)
    val folder = BackupSyncPrefs.treeUri(context)
    /** The file chosen on Android's own screen is in Google Drive: no sign-in, and no word back about the arrival. */
    val driveFile = place == CopyPlace.FILE && BackupSyncPrefs.fileUri(context)?.let(::inDrive) == true
    val minute = BackupSyncPrefs.backupMinute(context)
    val keep = BackupSyncPrefs.keepCount(context)
    val look = SafeCopy.look(place, auto, last, everyDays, problem, System.currentTimeMillis())

    /** It worked or was asked for, and now the person has to know it does not. Waiting for the first one is not that. */
    val stopped = look == CopyLook.FAILED || look == CopyLook.LATE && last > 0
}

@Composable
internal fun rememberCopyNow(): CopyNow {
    val context = LocalContext.current
    val change by SafeCopy.changes.collectAsStateWithLifecycle()
    return remember(change) { CopyNow(context) }
}

/** The day and time of a moment: "Today, 03:10". */
internal fun momentWords(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { "${dayWord(it.toLocalDate())}, ${minutesClock(it.hour * 60 + it.minute)}" }

private fun placeName(now: CopyNow): String = when (now.place) {
    CopyPlace.DRIVE -> "Google Drive"
    CopyPlace.FILE -> if (now.driveFile) "Google Drive" else uiString(R.string.tuup_cp_other)
    CopyPlace.FOLDER -> now.folder?.let(::folderName) ?: uiString(R.string.tuup_aj_d_folder)
    CopyPlace.NONE -> uiString(R.string.tuup_aj_p_photo_pick)
}

/** The one line that says how the copy is. "Saved" is only said where the arrival was checked. */
private fun title(now: CopyNow): String = uiString(
    when (now.look) {
        CopyLook.NOT_SET -> R.string.tuup_cp_t_none
        CopyLook.FAILED -> if (now.problem == CopyProblem.FOUND) R.string.tuup_cp_found else R.string.tuup_cp_t_failed
        CopyLook.LATE -> if (now.last == 0L) R.string.tuup_cp_t_first else R.string.tuup_cp_t_late
        CopyLook.OFF -> R.string.tuup_cp_t_off
        CopyLook.SAVED -> when (now.place) {
            CopyPlace.DRIVE -> R.string.tuup_cp_t_saved
            CopyPlace.FILE -> if (now.driveFile) R.string.tuup_cp_t_drive else R.string.tuup_cp_t_handed
            else -> R.string.tuup_cp_t_folder
        }
    },
)

@StringRes
private fun problemWords(p: CopyProblem): Int = when (p) {
    CopyProblem.SIGN_IN -> R.string.tuup_cp_p_sign
    CopyProblem.FULL -> R.string.tuup_cp_p_full
    CopyProblem.OFFLINE -> R.string.tuup_cp_p_offline
    CopyProblem.NOT_READY -> R.string.tuup_cp_p_ready
    CopyProblem.OTHER_PHONE -> R.string.tuup_cp_p_other
    CopyProblem.FOUND -> R.string.tuup_cp_p_found
    CopyProblem.GONE -> R.string.tuup_cp_p_gone
    CopyProblem.LOCAL -> R.string.tuup_cp_p_local
    CopyProblem.SERVER -> R.string.tuup_cp_p_server
    CopyProblem.CLOSED -> R.string.tuup_cp_p_closed
}

private fun detail(now: CopyNow): String {
    val lastOne = if (now.last > 0) uiString(R.string.tuup_cp_last, momentWords(now.last)) else null
    return when (now.look) {
        CopyLook.NOT_SET -> uiString(R.string.tuup_cp_none_n)
        CopyLook.FAILED -> listOfNotNull(uiString(problemWords(now.problem!!)), lastOne).joinToString(" ")
        CopyLook.LATE -> listOfNotNull(uiString(if (now.place != CopyPlace.FOLDER && now.wifiOnly) R.string.tuup_cp_wait_wifi else if (now.place != CopyPlace.FOLDER) R.string.tuup_cp_wait_net else R.string.tuup_cp_wait), lastOne).joinToString(" ")
        CopyLook.OFF -> lastOne.orEmpty()
        CopyLook.SAVED -> if (now.driveFile) momentWords(now.last) else "${placeName(now)} · ${momentWords(now.last)}"
    }
}

/** The round mark: green only for a copy known to have arrived, amber for what needs the person. */
@Composable
private fun CopyMark(now: CopyNow, running: Boolean, size: Dp) {
    if (running) return Box(Modifier.size(size), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.accent, strokeWidth = 3.dp, modifier = Modifier.size(size * 0.7f)) }
    val sure = now.look == CopyLook.SAVED && now.place == CopyPlace.DRIVE
    val saved = now.look == CopyLook.SAVED
    Mark(if (saved) Icons.Outlined.Check else Icons.Outlined.PriorityHigh, if (sure) Palette.chargeColor else if (saved) Palette.textSecondary else Palette.statusWarning, size)
}

@Composable
private fun Mark(icon: ImageVector, color: Color, size: Dp) = Box(Modifier.size(size).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
    Icon(icon, null, tint = if (Palette.isLight) Color.White else Color.Black, modifier = Modifier.size(size * 0.62f))
}

/** On top of Settings: whether the data is safe, and what to do when it is not. */
@Composable
internal fun CopyCard(open: () -> Unit) {
    val context = LocalContext.current
    val now = rememberCopyNow()
    val running by SafeCopy.running.collectAsStateWithLifecycle()
    val ask = !running && (now.look == CopyLook.FAILED || now.look == CopyLook.NOT_SET)
    TapCard(open) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CopyMark(now, running, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(if (running) uiString(R.string.tuup_cp_sending) else title(now), style = NoopType.headline, color = Palette.textPrimary)
                Text(if (running) placeName(now) else detail(now), style = NoopType.footnote, color = Palette.textSecondary)
            }
            if (!ask) Chevron()
        }
        if (ask) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (now.look == CopyLook.NOT_SET) NoopButton(uiString(R.string.tuup_cp_keep), modifier = Modifier.weight(1f), onClick = open)
            else {
                if (now.problem!!.passes) NoopButton(uiString(R.string.tuup_cp_again), modifier = Modifier.weight(1f)) { SafeCopy.start(context) }
                NoopButton(uiString(if (now.problem.passes) R.string.tuup_cp_what else R.string.tuup_cp_solve), kind = if (now.problem.passes) NoopButtonKind.Secondary else NoopButtonKind.Primary, modifier = Modifier.weight(1f), onClick = open)
            }
        }
    }
}

/** On the first screen, only when the copy stopped working: swiped away, it stays quiet until tomorrow. */
@Composable
internal fun CopyNotice(open: () -> Unit) {
    val context = LocalContext.current
    val now = rememberCopyNow()
    val running by SafeCopy.running.collectAsStateWithLifecycle()
    val day = LocalDate.now().toString()
    var hushed by remember { mutableStateOf(BackupSyncPrefs.hushedDay(context)) }
    if (running || hushed == day || !now.stopped) return
    SwipeAway(key = day, label = uiString(R.string.tuup_swipe_away), onGone = { BackupSyncPrefs.setHushedDay(context, day); hushed = day }) {
        Box(Modifier.padding(top = 12.dp)) {
            TapCard(open) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CopyMark(now, false, 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(title(now), style = NoopType.headline, color = Palette.textPrimary)
                        Text(detail(now), style = NoopType.footnote, color = Palette.textSecondary)
                    }
                    Chevron()
                }
            }
        }
    }
}

/** Trying again may be enough, with nothing to choose or sign. */
private val CopyProblem.passes get() = this == CopyProblem.FULL || this == CopyProblem.NOT_READY || this == CopyProblem.LOCAL || this == CopyProblem.SERVER || this == CopyProblem.OFFLINE

// MARK: - Choosing the place

/** The ways to choose where the copy goes, with the screens of Google and Android they need. */
internal class CopyChooser(there: DriveCopy?, val drive: () -> Unit, val file: (forDrive: Boolean) -> Unit, val folder: () -> Unit) {
    var busy by mutableStateOf(false)
    var problem by mutableStateOf<CopyProblem?>(null)
    var found by mutableStateOf(there)

    /** Showing how to reach Drive on Android's screen. */
    var guiding by mutableStateOf(false)
    /** The person asked for Drive and saved somewhere else; say it, or they would think it is safe there. */
    var missed by mutableStateOf(false)
    fun google() {
        missed = false
         if (DriveAuth.OPEN) drive() else guiding = true
    }
}

@Composable
internal fun rememberCopyChooser(there: DriveCopy? = null): CopyChooser {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    lateinit var chooser: CopyChooser

    fun settle(place: CopyPlace) {
        BackupSyncPrefs.setPlace(context, place)
        // Choosing where to save is asking for the copy: it starts now and repeats by itself.
        BackupSyncPrefs.setAutoEnabled(context, true)
        runCatching { BackupSync.applyTimeChange(context) }
        SafeCopy.changed()
        SafeCopy.start(context)
    }
    fun drive(work: () -> DriveCopy?) {
        chooser.busy = true; chooser.problem = null
        scope.launch {
            try {
                val there = withContext(Dispatchers.IO) { work() }
                if (there != null) chooser.found = there else settle(CopyPlace.DRIVE)
            } catch (e: CopyStop) { chooser.problem = e.problem } catch (_: Exception) { chooser.problem = CopyProblem.SERVER } finally { chooser.busy = false }
        }
    }
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val token = try { DriveAuth.fromScreen(context, r.data) } catch (e: CopyStop) { chooser.problem = e.problem; null }
        if (token != null) drive { SafeCopy.connect(context, token) }
    }
    // Kept across the other screen, where Android may close this one.
    var forDrive by rememberSaveable { mutableStateOf(false) }
    val newFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupSync.MIME)) { uri ->
        if (uri != null && forDrive && !inDrive(uri)) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            chooser.missed = true; chooser.guiding = true
        } else if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            // Some cloud apps lend the file once only; the copy could never run by itself there.
            if (context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }) {
                BackupSyncPrefs.setFileUri(context, uri); settle(CopyPlace.FILE)
            } else Toast.makeText(context, uiString(R.string.tuup_cp_once), Toast.LENGTH_LONG).show()
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            // One file, always replaced, unless the person already had a number of copies here.
            if (BackupSyncPrefs.treeUri(context) == null && !BackupSyncPrefs.keepChosen(context)) BackupSyncPrefs.setKeepCount(context, 1)
            BackupSyncPrefs.setTreeUri(context, uri); settle(CopyPlace.FOLDER)
        }
    }
    chooser = remember {
        CopyChooser(
            there,
            drive = {
                if (!chooser.busy) {
                    chooser.busy = true; chooser.problem = null
                    scope.launch {
                        try {
                            // No account named here: this is where the person chooses it.
                            val answer = withContext(Dispatchers.IO) { DriveAuth.request(context, null) }
                            if (answer.ask != null) google.launch(IntentSenderRequest.Builder(answer.ask.intentSender).build())
                            else drive { SafeCopy.connect(context, answer.token!!) }
                        } catch (e: CopyStop) { chooser.problem = e.problem } catch (_: Exception) { chooser.problem = CopyProblem.SERVER } finally { chooser.busy = false }
                    }
                }
            },
            file = { forDrive = it; newFile.launch(DriveApi.NAME) },
            folder = { pickFolder.launch(null) },
        )
    }
    return chooser
}

@Composable
private fun PlaceRows(chooser: CopyChooser) = SetGroup(
    null,
    {
        SetRow(
            "Google Drive", driveWords(), value = uiString(R.string.tuup_cp_best), valueColor = Palette.chargeColor,
            leading = { DriveTile() }, onClick = chooser::google,
        )
    },
    { SetRow(uiString(R.string.tuup_cp_other), uiString(R.string.tuup_cp_other_n), icon = Icons.Outlined.CloudUpload, tint = Palette.metricCyan, onClick = { chooser.file(false) }) },
    { SetRow(uiString(R.string.tuup_cp_phone), uiString(R.string.tuup_cp_phone_n), icon = Icons.Outlined.PhoneIphone, onClick = chooser.folder) },
)

private fun driveWords() = uiString(if (DriveAuth.OPEN) R.string.tuup_cp_drive_n else R.string.tuup_cp_drive_own)

/** Android's screen does not open on Drive by itself, so the way there is shown first. */
@Composable
private fun DriveGuide(chooser: CopyChooser) {
    if (!chooser.guiding) return
    AlertDialog(
        onDismissRequest = { chooser.guiding = false }, containerColor = Palette.surfaceOverlay,
        title = { Text(uiString(R.string.tuup_cp_g_title), style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (chooser.missed) Text(uiString(R.string.tuup_cp_g_missed), style = NoopType.subhead, color = Palette.statusWarning)
                listOf(R.string.tuup_cp_g_1, R.string.tuup_cp_g_2, R.string.tuup_cp_g_3).forEachIndexed { i, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Palette.surfaceInset), contentAlignment = Alignment.Center) { Text("${i + 1}", style = NoopType.subhead, color = Palette.textPrimary) }
                        Text(uiString(step), style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton({ chooser.guiding = false; chooser.file(true) }) { Text(uiString(R.string.onboarding_cta_continue), style = NoopType.body, color = Palette.accent) } },
        dismissButton = { TextButton({ chooser.guiding = false }) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
    )
}

@Composable
private fun DriveTile() = Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.5.dp)).background(Palette.surfaceInset), contentAlignment = Alignment.Center) {
    Image(painterResource(R.drawable.ic_google_drive), null, Modifier.size(20.dp))
}

@Composable
private fun EveryChoice(now: CopyNow, off: Boolean) {
    val context = LocalContext.current
    val picked = if (!now.auto && off) 0 else now.everyDays
    SetChoice(
        uiString(R.string.tuup_cp_auto), items = if (off) listOf(1, 7, 0) else listOf(1, 7), picked = picked,
        label = { uiString(when (it) { 1 -> R.string.tuup_cp_daily; 7 -> R.string.tuup_cp_weekly; else -> R.string.tuup_cp_off }) },
    ) {
        if (it > 0) BackupSyncPrefs.setEveryDays(context, it)
        if (off) BackupSyncPrefs.setAutoEnabled(context, it > 0)
        runCatching { BackupSync.reschedule(context) }
        SafeCopy.changed()
    }
}

// MARK: - Bringing back

internal fun restartTup(context: Context) {
    val app = context.applicationContext
    app.packageManager.getLaunchIntentForPackage(app.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)?.let { app.startActivity(it) }
    Runtime.getRuntime().exit(0)
}

/** Replaces everything in Tup with a copy, then opens it again. Shows its own questions and failures. */
internal class Restorer(private val context: Context, private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
    var failed by mutableStateOf<String?>(null)
    var tooBig by mutableStateOf<(() -> Unit)?>(null)

    fun from(uri: Uri, before: () -> Unit = {}) = bring(before) { DataBackup.importFrom(context, uri, allowOversize = it) }
    fun from(copy: DriveCopy, before: () -> Unit = {}) = bring(before) { SafeCopy.bringBack(context, copy, it) }

    private fun bring(before: () -> Unit = {}, oversize: Boolean = false, work: (Boolean) -> DataBackup.ImportResult) {
        busy = true
        scope.launch {
            try {
                when (val r = withContext(Dispatchers.IO) { work(oversize) }) {
                    is DataBackup.ImportResult.NeedsRestart -> {
                        before()
                        Toast.makeText(context, uiString(R.string.tuup_aj_d_restored), Toast.LENGTH_LONG).show()
                        // Leaving the page must not leave the old data open over the new file.
                        withContext(NonCancellable) { delay(800); restartTup(context) }
                    }
                    is DataBackup.ImportResult.Failed -> failed = r.message
                    is DataBackup.ImportResult.TooLarge -> if (oversize) failed = r.message else tooBig = { bring(before, true, work) }
                }
            } catch (e: CopyStop) { failed = uiString(problemWords(e.problem)) } finally { busy = false }
        }
    }
}

@Composable
internal fun rememberRestorer(): Restorer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val r = remember { Restorer(context, scope) }
    r.tooBig?.let { go -> AskDialog(uiString(R.string.tuup_aj_d_big), uiString(R.string.tuup_aj_d_big_n), uiString(R.string.tuup_aj_d_try), onDismiss = { r.tooBig = null }) { r.tooBig = null; go() } }
    r.failed?.let { BackupFailureDialog(it) { r.failed = null } }
    return r
}

/** What the copy in Drive holds, before choosing between it and a new start. */
@Composable
private fun CopyFacts(copy: DriveCopy) = SetGroup(
    null,
    copy.modified?.let { m -> runCatching { momentWords(Instant.parse(m).toEpochMilli()) }.getOrNull() }?.let { { SetRow(uiString(R.string.tuup_aj_d_last), value = it) } },
    copy.firstDay?.let { d -> runCatching { dayAndMonth(LocalDate.parse(d)) }.getOrNull() }?.let { { SetRow(uiString(R.string.tuup_cp_since), value = it) } },
    copy.days?.let { { SetRow(uiString(R.string.tuup_cp_days), value = "$it") } },
)

/** Leaves the copy that was there in Drive under another name and begins a new one. */
private fun CoroutineScope.anew(context: Context, chooser: CopyChooser) = launch {
    chooser.busy = true
    try {
        withContext(Dispatchers.IO) { SafeCopy.startAnew(context) }
        chooser.found = null
        BackupSyncPrefs.setPlace(context, CopyPlace.DRIVE); BackupSyncPrefs.setAutoEnabled(context, true)
        runCatching { BackupSync.applyTimeChange(context) }
        SafeCopy.changed(); SafeCopy.start(context)
    } catch (e: CopyStop) { chooser.problem = e.problem } catch (_: Exception) { chooser.problem = CopyProblem.SERVER } finally { chooser.busy = false }
}

// MARK: - The page

@Composable
internal fun CopyPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = rememberCopyNow()
    val running by SafeCopy.running.collectAsStateWithLifecycle()
    val chooser = rememberCopyChooser()
    val restorer = rememberRestorer()
    val busy = running || chooser.busy || restorer.busy
    var choosing by remember { mutableStateOf(false) }
    var listed by remember { mutableStateOf<List<BackupSync.SnapshotDoc>>(emptyList()) }
    var sure by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) sure = uiString(R.string.tuup_aj_d_that_file) to { restorer.from(uri) } }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            restorer.busy = true
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { DataBackup.exportTo(context, uri) } }
                    .onSuccess { Toast.makeText(context, uiString(R.string.tuup_aj_d_exported), Toast.LENGTH_LONG).show() }.onFailure { restorer.failed = it.message.orEmpty() }
                restorer.busy = false
            }
        }
    }
    /** What Drive holds now, to ask about it. */
    fun lookInDrive(then: (DriveCopy) -> Unit) {
        chooser.busy = true; chooser.problem = null
        scope.launch {
            try { withContext(Dispatchers.IO) { SafeCopy.inDrive(context) }.let { if (it == null) pickFile.launch(RESTORE_TYPES) else then(it) } }
            catch (e: CopyStop) { chooser.problem = e.problem } catch (_: Exception) { chooser.problem = CopyProblem.SERVER } finally { chooser.busy = false }
        }
    }

    chooser.found?.let { copy ->
        Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Mark(Icons.Outlined.Check, Palette.chargeColor, 64.dp)
            Text(uiString(R.string.tuup_cp_found), style = NoopType.title1, color = Palette.textPrimary, textAlign = TextAlign.Center)
            Text(uiString(R.string.tuup_cp_found_n), style = NoopType.body, color = Palette.textSecondary, textAlign = TextAlign.Center)
        }
        CopyFacts(copy)
        NoopButton(uiString(R.string.tuup_cp_back), fullWidth = true, enabled = !busy) { sure = (copy.modified?.let { runCatching { momentWords(Instant.parse(it).toEpochMilli()) }.getOrNull() } ?: "Google Drive") to { restorer.from(copy) } }
        NoopButton(uiString(R.string.tuup_cp_anew_here), kind = NoopButtonKind.Secondary, fullWidth = true, enabled = !busy) { scope.anew(context, chooser) }
        if (busy) NoopBusyRow()
        SetNote(uiString(R.string.tuup_cp_anew_n))
        ProblemNote(chooser.problem)
        SureDialog(sure) { sure = null }
        return
    }

    NoopCard {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CopyMark(now, running, 64.dp)
            Text(if (running) uiString(R.string.tuup_cp_sending) else title(now), style = NoopType.title2, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
            Text(
                when {
                    running -> placeName(now)
                    now.look == CopyLook.SAVED && now.place == CopyPlace.DRIVE -> uiString(R.string.tuup_cp_sure, momentWords(now.last))
                    now.look == CopyLook.SAVED && now.place == CopyPlace.FILE -> "${momentWords(now.last)}. ${uiString(if (now.driveFile) R.string.tuup_cp_g_check else R.string.tuup_cp_handed_n)}"
                    else -> detail(now)
                },
                style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center,
            )
        }
    }
    if (now.place == CopyPlace.NONE) {
        PlaceRows(chooser)
        ProblemNote(chooser.problem)
        if (busy) NoopBusyRow()
        SetGroup(null, { EveryChoice(now, off = false) })
        SetGroup(null, { SetRow(uiString(R.string.tuup_cp_have), uiString(R.string.tuup_cp_have_n)) { if (!busy) pickFile.launch(RESTORE_TYPES) } }, { TakeRow { if (!busy) saveFile.launch("tup-${LocalDate.now()}.noopbak") } })
    } else {
        val fix: (() -> Unit)? = when (now.problem) {
            CopyProblem.SIGN_IN -> chooser.drive
            CopyProblem.FOUND, CopyProblem.OTHER_PHONE -> ({ lookInDrive { chooser.found = it } })
            CopyProblem.GONE -> ({ choosing = true })
            else -> null
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NoopButton(
                uiString(when { fix == null -> R.string.tuup_cp_now; now.problem == CopyProblem.SIGN_IN -> R.string.tuup_cp_sign; now.problem == CopyProblem.GONE -> R.string.tuup_cp_choose; else -> R.string.tuup_cp_see }),
                enabled = !busy, modifier = Modifier.weight(1f),
            ) { chooser.problem = null; if (fix != null) fix() else SafeCopy.start(context) }
            NoopButton(uiString(R.string.tuup_aj_d_restore), kind = NoopButtonKind.Secondary, enabled = !busy, modifier = Modifier.weight(1f)) {
                val folder = now.folder
                when {
                    now.place == CopyPlace.DRIVE -> lookInDrive { copy -> sure = (copy.modified?.let { runCatching { momentWords(Instant.parse(it).toEpochMilli()) }.getOrNull() } ?: "Google Drive") to { restorer.from(copy) } }
                    now.place == CopyPlace.FOLDER && folder != null -> scope.launch {
                        listed = withContext(Dispatchers.IO) { runCatching { BackupSync.listSnapshotDocs(context, folder) }.getOrDefault(emptyList()) }
                        if (listed.isEmpty()) pickFile.launch(RESTORE_TYPES)
                    }
                    else -> pickFile.launch(RESTORE_TYPES)
                }
            }
        }
        if (busy && !running) NoopBusyRow()
        ProblemNote(chooser.problem)
        SetGroup(
            null,
            {
                val sub = when (now.place) { CopyPlace.DRIVE -> now.email; CopyPlace.FILE -> uiString(R.string.tuup_cp_other_sub); else -> uiString(R.string.tuup_cp_phone_n) }
                if (now.place == CopyPlace.DRIVE || now.driveFile) SetRow(uiString(R.string.tuup_cp_where), sub, value = placeName(now), leading = { DriveTile() }) { choosing = true }
                else SetRow(uiString(R.string.tuup_cp_where), sub, value = placeName(now), icon = if (now.place == CopyPlace.FILE) Icons.Outlined.CloudUpload else Icons.Outlined.PhoneIphone, tint = if (now.place == CopyPlace.FILE) Palette.metricCyan else Palette.textSecondary) { choosing = true }
            },
            { EveryChoice(now, off = true) },
            if (now.place == CopyPlace.FOLDER) null else ({
                SetSwitch(uiString(R.string.tuup_cp_wifi), uiString(R.string.tuup_cp_wifi_n), now.wifiOnly) { BackupSyncPrefs.setWifiOnly(context, it); runCatching { BackupSync.applyTimeChange(context) }; SafeCopy.changed() }
            }),
            { val t = uiString(R.string.tuup_aj_d_time); SetRow(t, trailing = { TimeChip(now.minute, t) { BackupSyncPrefs.setBackupMinute(context, it); runCatching { BackupSync.applyTimeChange(context) }; SafeCopy.changed() } }) },
        )
        SetGroup(
            null,
            if (now.place == CopyPlace.FOLDER) ({
                val at = KEEP_OPTIONS.indexOfFirst { it >= now.keep }.coerceAtLeast(0)
                fun set(i: Int) { BackupSyncPrefs.setKeepCount(context, KEEP_OPTIONS[i.coerceIn(KEEP_OPTIONS.indices)]); SafeCopy.changed() }
                val t = uiString(R.string.tuup_aj_d_keep)
                SetRow(t, uiString(R.string.tuup_aj_d_keep_n), trailing = { StepperField("${now.keep}", "$t, ${now.keep}", onMinus = { set(at - 1) }, onPlus = { set(at + 1) }) })
            }) else ({ SetRow(uiString(R.string.tuup_cp_file), uiString(R.string.tuup_cp_file_n), value = DriveApi.NAME) }),
            if (now.auto) ({ SetRow(uiString(R.string.tuup_cp_next), value = nextWords(now)) }) else null,
            { TakeRow { if (!busy) saveFile.launch("tup-${LocalDate.now()}.noopbak") } },
        )
    }
    SetNote(uiString(R.string.tuup_aj_d_open))

    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false }, containerColor = Palette.surfaceOverlay,
        title = { Text(uiString(R.string.tuup_cp_where), style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column {
                SetRow("Google Drive", driveWords(), leading = { DriveTile() }) { choosing = false; chooser.google() }
                SetRow(uiString(R.string.tuup_cp_other), uiString(R.string.tuup_cp_other_n), icon = Icons.Outlined.CloudUpload, tint = Palette.metricCyan) { choosing = false; chooser.file(false) }
                SetRow(uiString(R.string.tuup_cp_phone), uiString(R.string.tuup_cp_phone_n), icon = Icons.Outlined.PhoneIphone) { choosing = false; chooser.folder() }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
    )
    if (listed.isNotEmpty()) AlertDialog(
        onDismissRequest = { listed = emptyList() }, containerColor = Palette.surfaceOverlay,
        title = { Text(uiString(R.string.tuup_aj_d_which), style = NoopType.title2, color = Palette.textPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                listed.forEach { doc ->
                    val name = if (doc.timeMs > 0) momentWords(doc.timeMs) else doc.name
                    SetRow(name) { listed = emptyList(); sure = name to { restorer.from(doc.uri) } }
                }
                SetRow(uiString(R.string.tuup_aj_d_other_file)) { listed = emptyList(); pickFile.launch(RESTORE_TYPES) }
            }
        },
        confirmButton = { TextButton({ listed = emptyList() }) { Text(uiString(R.string.tuup_aj_cancel), style = NoopType.body, color = Palette.textSecondary) } },
    )
    SureDialog(sure) { sure = null }
    DriveGuide(chooser)
}

@Composable
private fun SureDialog(sure: Pair<String, () -> Unit>?, close: () -> Unit) {
    if (sure == null) return
    AskDialog(uiString(R.string.tuup_aj_d_sure), uiString(R.string.tuup_aj_d_sure_n, sure.first), uiString(R.string.tuup_aj_d_replace), danger = true, onDismiss = close) { close(); sure.second() }
}

@Composable
private fun TakeRow(save: () -> Unit) = SetRow(uiString(R.string.tuup_aj_d_file), uiString(R.string.tuup_aj_d_file_n), onClick = save)

@Composable
private fun ProblemNote(p: CopyProblem?) {
    if (p != null) Text(uiString(problemWords(p)), style = NoopType.subhead, color = Palette.statusWarning, modifier = Modifier.padding(horizontal = 4.dp))
}

/** The night the next copy is due. */
private fun nextWords(now: CopyNow): String {
    val zone = ZoneId.systemDefault()
    val at = LocalTime.of(now.minute / 60, now.minute % 60)
    val soonest = java.time.LocalDateTime.now().let { n -> n.toLocalDate().atTime(at).let { if (it.isAfter(n)) it else it.plusDays(1) } }
    var day = soonest
    while (!BackupSync.isDue(now.last, now.everyDays, day.atZone(zone).toInstant().toEpochMilli())) day = day.plusDays(1)
    val word = when (day.toLocalDate()) { LocalDate.now() -> uiString(R.string.tuup_aj_today); LocalDate.now().plusDays(1) -> uiString(R.string.tuup_cp_tomorrow); else -> dayAndMonth(day.toLocalDate()) }
    return "$word, ${minutesClock(now.minute)}"
}

// MARK: - The step in the introduction

/** Comes before the strap on purpose: data brought back later would replace what the strap had just handed over. */
@Composable
internal fun ColumnScope.CopyStep(onRestored: () -> Unit, there: DriveCopy? = null, onNext: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = rememberCopyNow()
    val running by SafeCopy.running.collectAsStateWithLifecycle()
    val chooser = rememberCopyChooser(there)
    val restorer = rememberRestorer()
    val busy = running || chooser.busy || restorer.busy
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) restorer.from(uri, before = onRestored) }
    val found = chooser.found
    val set = now.place != CopyPlace.NONE && found == null
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            found != null -> Mark(Icons.Outlined.Check, Palette.chargeColor, 84.dp)
            set -> CopyMark(now, running, 84.dp)
            else -> Box(Modifier.size(84.dp).clip(CircleShape).background(Palette.metricCyan.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.CloudUpload, null, tint = Palette.metricCyan, modifier = Modifier.size(44.dp)) }
        }
        Text(
            when { found != null -> uiString(R.string.tuup_cp_found); set && running -> uiString(R.string.tuup_cp_sending); set -> title(now); else -> uiString(R.string.tuup_cp_intro) },
            style = NoopType.title1, color = Palette.textPrimary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            when { found != null -> uiString(R.string.tuup_cp_found_n); set && running -> placeName(now); set -> detail(now); else -> uiString(if (DriveAuth.OPEN) R.string.tuup_cp_intro_n else R.string.tuup_cp_g_intro) },
            style = NoopType.body, color = Palette.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(2.dp))
        if (found != null) CopyFacts(found)
        else {
            if (!set) PlaceRows(chooser)
            SetGroup(null, { EveryChoice(now, off = false) })
            if (!set) SetGroup(null, { SetRow(uiString(R.string.tuup_cp_have), uiString(R.string.tuup_cp_have_n)) { if (!busy) pickFile.launch(RESTORE_TYPES) } })
        }
        ProblemNote(chooser.problem)
        if (chooser.busy || restorer.busy) NoopBusyRow()
    }
    DriveGuide(chooser)
    when {
        found != null -> {
            PrimaryPill(uiString(R.string.tuup_cp_back), { restorer.from(found, before = onRestored) }, enabled = !busy)
            Quiet(uiString(R.string.tuup_cp_anew), !busy) { scope.anew(context, chooser) }
        }
        set -> {
            val again = now.look == CopyLook.FAILED && !running
            if (again) PrimaryPill(uiString(if (now.problem == CopyProblem.SIGN_IN) R.string.tuup_cp_sign else R.string.tuup_cp_again), { if (now.problem == CopyProblem.SIGN_IN) chooser.drive() else SafeCopy.start(context) }, enabled = !busy)
            else PrimaryPill(uiString(R.string.onboarding_cta_continue), onNext, enabled = !chooser.busy)
            if (again) Quiet(uiString(R.string.onboarding_cta_continue), true, onNext)
        }
        else -> {
            PrimaryPill(uiString(if (DriveAuth.OPEN) R.string.tuup_cp_connect else R.string.tuup_cp_g_save), chooser::google, enabled = !busy)
            Quiet(uiString(R.string.tuup_cp_later), !busy, onNext)
        }
    }
}

@Composable
private fun Quiet(text: String, enabled: Boolean, onClick: () -> Unit) = Text(
    text, style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center,
    modifier = Modifier.padding(top = 4.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
)

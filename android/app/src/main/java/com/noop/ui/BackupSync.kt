package com.noop.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.noop.cloud.CopyPlace
import com.noop.cloud.CopyProblem
import com.noop.cloud.SafeCopy
import com.noop.data.DataBackup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Backup & Sync (Phase 1 - folder destination). Writes the full `.noopbak` snapshot (the existing
 * [DataBackup] whole-DB format) into a user-chosen folder (a SAF tree), on demand and on an opt-in
 * schedule. The copy can also go to the person's Google Drive or to a file of another cloud: that part is
 * [SafeCopy]; this file keeps the folder, the schedule and what is remembered about both.
 *
 * DESIGN
 * - Snapshots are timestamped and immutable. "Restore" REPLACES the live DB (whole-DB snapshot,
 *   newest-wins), exactly as [DataBackup.importFrom] already does - we add nothing to the restore
 *   safety path (magic-byte + Room/GRDB-origin validation, sidecar snapshot, rollback-on-failure).
 * - The pure filename/selection helpers are unit-tested byte-for-byte against the Apple twin so a
 *   `.noopbak` produced on either platform is named + selected identically.
 * - The daily schedule is opt-in (default OFF) and runs off the main thread (a whole-DB zip can be
 *   100MB+). The periodic write goes through WorkManager (survives reboot/app-kill, never the
 *   launch-critical path); the on-launch CATCH-UP is a deferred IO coroutine (see [catchUpIfDue]).
 */
object BackupSync {

    /** The two backup destinations Phase 1 is built to support (Drive lands in a later phase). */
    enum class Destination { FOLDER /* , GOOGLE_DRIVE */ }

    private const val PREFIX = "noop-backup-"
    private const val SUFFIX = ".noopbak"

    /** Generic binary MIME for the SAF createDocument call (the bytes are a ZIP container). */
    const val MIME = "application/octet-stream"

    /** Default snapshots kept by prune: 7, i.e. a week of daily rollback points. (The Apple twin still
     *  defaults to 10; this fork lowered it — parity dropdown on iOS is a follow-up.) */
    const val DEFAULT_KEEP = 7

    /** A day in ms - the catch-up cadence (mirrors the Apple `dayMs`). */
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /** DEFAULT time-of-day the daily snapshot fires: 01:00 (minutes since midnight). A quiet hour; the
     *  user can change it (BackupSyncPrefs.backupMinute). WorkManager isn't exact and may slide it into
     *  a maintenance window, which is fine for a backup. */
    const val BACKUP_MINUTE_OF_DAY = 60

    /** Ms from [nowMs] to the next occurrence of [minuteOfDay] (minutes since midnight) wall-clock —
     *  today if still ahead, else tomorrow. Pure + injectable so the arithmetic is unit-testable without
     *  a real clock. Mirrors DebugExportScheduler. */
    fun delayToNextBackupMs(nowMs: Long = System.currentTimeMillis(), minuteOfDay: Int = BACKUP_MINUTE_OF_DAY): Long {
        val next = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMs) add(Calendar.DAY_OF_YEAR, 1)
        }
        return next.timeInMillis - nowMs
    }

    // ── Pure helpers (unit-tested; mirror the Apple BackupSync) ─────────────────

    private fun fmt() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
    }

    /** Canonical snapshot filename for an instant: `noop-backup-YYYYMMDD-HHMMSS.noopbak` (UTC). */
    fun snapshotName(epochMs: Long): String = PREFIX + fmt().format(Date(epochMs)) + SUFFIX

    /** The UTC instant (ms) encoded in a snapshot filename, or null if [name] is not one of ours. */
    fun snapshotTimeMs(name: String): Long? {
        if (!name.startsWith(PREFIX) || !name.endsWith(SUFFIX)) return null
        val stamp = name.substring(PREFIX.length, name.length - SUFFIX.length)
        return runCatching { fmt().parse(stamp)?.time }.getOrNull()
    }

    fun isSnapshot(name: String): Boolean = snapshotTimeMs(name) != null

    /**
     * Any `.noopbak` file, whatever it's named. The RESTORE list uses this (not [isSnapshot]) so a
     * hand-named backup like `noop-backup-2026-06-30.noopbak` still shows (#852). Case-insensitive on
     * the extension. Prune/latest stay strict on [isSnapshot], so a non-canonical name is listed for
     * restore but never auto-deleted.
     */
    fun isBackupFile(name: String): Boolean = name.lowercase().endsWith(SUFFIX)

    /** Newest snapshot by encoded time among [names] (non-snapshots ignored), or null if none. */
    fun latestSnapshot(names: List<String>): String? =
        names.filter(::isSnapshot).maxByOrNull { snapshotTimeMs(it)!! }

    /**
     * Snapshots to DELETE to keep only the [keep] newest (oldest-first). Empty when within budget.
     * Strict on purpose: only canonical snapshots are prune candidates, so a hand-named `.noopbak`
     * in the folder is never auto-deleted.
     */
    fun snapshotsToPrune(names: List<String>, keep: Int): List<String> {
        val snaps = names.filter(::isSnapshot).sortedByDescending { snapshotTimeMs(it)!! }
        return if (snaps.size <= keep) emptyList() else snaps.drop(keep)
    }

    /** One restorable `.noopbak` for the folder picker: its filename and the ms used to order/label it. */
    data class Restorable(val name: String, val timeMs: Long)

    /**
     * One `.noopbak` document as the SAF cursor sees it: display name, its Uri, and the raw last-modified
     * ms the provider reported (0 when the column is null). Two docs can share [name] (Drive duplicates,
     * a sync client dropping the same date-only file twice); the [uri] is what keeps them distinct.
     */
    data class BackupDoc(val name: String, val uri: Uri, val modifiedMs: Long)

    /**
     * ALL `.noopbak` files (any name) ordered newest-first for the restore picker (#852). Canonical
     * names use their embedded UTC stamp; the rest fall back to the file date [fileDateMs] gives for
     * that name (0 when unknown). Non-`.noopbak` files are dropped. Pure, so it's unit-tested; the I/O
     * layer supplies [fileDateMs] from the SAF cursor's last-modified column.
     */
    fun restorablesNewestFirst(names: List<String>, fileDateMs: (String) -> Long): List<Restorable> =
        names.filter(::isBackupFile)
            .map { Restorable(it, snapshotTimeMs(it) ?: fileDateMs(it)) }
            // Newest-first, with a name tie-break so equal-time entries (two files sharing a date-only
            // name, or a provider that reports the same modified date) order deterministically and
            // identically to Swift's `timeMs desc then name asc`.
            .sortedWith(compareByDescending<Restorable> { it.timeMs }.thenBy { it.name })

    /**
     * Newest-first ordering of raw docs, PRESERVING DUPLICATES (#852). Unlike [restorablesNewestFirst]
     * (which keys off a bare name list), this keeps every distinct document even when two share a display
     * name - Drive duplicates, or a sync client / second device dropping `noop-backup-2026-06-30.noopbak`
     * twice - so no real backup silently vanishes. Date-only names are the most collision-prone, and they
     * are exactly the files #852 rescues. Non-`.noopbak` docs are dropped. Canonical names order by their
     * embedded stamp; the rest by the provider's last-modified ms.
     *
     * Generic over the doc type via [name]/[modifiedMs] accessors so the pure ordering is unit-testable
     * WITHOUT constructing an Android [Uri] (this project has no Robolectric). The I/O layer feeds it
     * [BackupDoc]s straight from the cursor.
     */
    fun <T> restorableDocsNewestFirst(
        docs: List<T>,
        name: (T) -> String,
        modifiedMs: (T) -> Long,
    ): List<T> =
        docs.filter { isBackupFile(name(it)) }
            // Same key as [restorablesNewestFirst]: the embedded stamp when present, else the file date.
            // Same newest-first + name tie-break so a doc list and a name list order identically.
            .sortedWith(
                compareByDescending<T> { snapshotTimeMs(name(it)) ?: modifiedMs(it) }
                    .thenBy { name(it) },
            )

    /** True when [nowMs] is at least a day past [lastBackupMs] (pure, so the catch-up gate is testable). */
    fun isCatchUpDue(lastBackupMs: Long, nowMs: Long): Boolean = nowMs - lastBackupMs >= DAY_MS

    /** Staleness threshold (3 days). Auto-backup runs a DAILY catch-up, so a *successful* backup older than
     *  this means the catch-up isn't landing — a lost folder grant, or the app hasn't been opened in a
     *  while. Twin of Apple `BackupSync.staleThresholdMs`. */
    const val STALE_MS = 3L * DAY_MS

    /** True when auto-backup should be flagged STALE: the last SUCCESSFUL backup is older than [thresholdMs]
     *  ([lastBackupMs] == 0, i.e. never backed up while auto is on, also counts). Pure so it's testable with
     *  literal ms; the caller gates on auto being ON + a chosen folder. Twin of Apple `BackupSync.isBackupStale`. */
    fun isBackupStale(lastBackupMs: Long, nowMs: Long, thresholdMs: Long = STALE_MS): Boolean =
        nowMs - lastBackupMs >= thresholdMs

    // ── Folder destination I/O (SAF tree via DocumentsContract - no extra dep) ──

    /** Create + write one snapshot into the chosen [treeUri]; returns the new file Uri, or null on failure. */
    fun writeSnapshot(context: Context, treeUri: Uri, nowMs: Long = System.currentTimeMillis()): Uri? {
        val resolver = context.contentResolver
        val parentDoc = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val fileUri = runCatching {
            DocumentsContract.createDocument(resolver, parentDoc, MIME, snapshotName(nowMs))
        }.getOrNull() ?: return null
        // exportTo throws on failure; on a partial write delete the half-written doc so prune/latest
        // never picks up a corrupt snapshot.
        return runCatching {
            // #1014 (write-side): exportTo now verifies the file it just wrote and throws if it is torn,
            // so the check that used to sit here would be a second full read of the same archive. The
            // delete below still runs, and now covers every way exportTo can fail rather than only this one.
            DataBackup.exportTo(context, fileUri)
            fileUri
        }.getOrElse {
            // Deleting here on an UNVERIFIABLE verdict is DELIBERATE, and is the opposite of what the
            // manual export does with the same verdict. The two contexts want opposite answers: a file
            // the user chose the location for is theirs to keep and inspect, and they are told so, while
            // a file in THIS folder silently becomes `latest` in a rotation whose older snapshots are
            // still intact, with nobody watching to notice it was never confirmed. A snapshot that was
            // never read back is not one to hand the restore path by default; the next run writes
            // another.
            runCatching { DocumentsContract.deleteDocument(resolver, fileUri) }
            null
        }
    }

    /** One backup into the persisted folder, pruned to [BackupSyncPrefs.keepCount]. Called by [SafeCopy.run]. */
    internal fun folderCopy(context: Context): Boolean {
        val treeUri = BackupSyncPrefs.treeUri(context) ?: return false
        writeSnapshot(context, treeUri) ?: return false
        prune(context, treeUri)
        return true
    }

    /** Best-effort retention: delete snapshots beyond keepCount. Listing failures are ignored. */
    private fun prune(context: Context, treeUri: Uri) {
        val keep = BackupSyncPrefs.keepCount(context)
        val children = runCatching { listSnapshotDocs(context, treeUri) }.getOrDefault(emptyList())
        val toDelete = snapshotsToPrune(children.map { it.name }, keep).toSet()
        for (doc in children) {
            if (doc.name in toDelete) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, doc.uri) }
            }
        }
    }

    /** One row of the restore picker: display name, its Uri, and the resolved ms used to order + label it. */
    data class SnapshotDoc(val name: String, val uri: Uri, val timeMs: Long)

    /**
     * Every `.noopbak` in the tree, newest-first, as (name, Uri, resolved-ms) rows. Drives
     * restore-from-folder. Lists ANY `.noopbak`, not just canonically-named ones (#852): a hand-named
     * backup like `noop-backup-2026-06-30.noopbak` still shows. DUPLICATES ARE PRESERVED - two docs
     * sharing a display name (Drive duplicates, a sync client dropping the same file twice) both survive,
     * distinguished by their Uri, so no real backup silently vanishes. Canonical names order + label by
     * their embedded stamp; the rest by the SAF last-modified date, so the picker shows a friendly date
     * even for a hand-named file (parity with Swift). Content is validated on restore, so a bad file here
     * is caught then.
     */
    fun listSnapshotDocs(context: Context, treeUri: Uri): List<SnapshotDoc> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val docs = ArrayList<BackupDoc>()
        context.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                if (isBackupFile(name)) {
                    // COLUMN_LAST_MODIFIED can be null for some providers; fall back to 0.
                    val modifiedMs = if (c.isNull(2)) 0L else c.getLong(2)
                    docs.add(BackupDoc(name, DocumentsContract.buildDocumentUriUsingTree(treeUri, id), modifiedMs))
                }
            }
        }
        // Order + preserve duplicates in the pure helper, then resolve each row's display ms the same way
        // (embedded stamp when present, else the file date) so the screen can label from timeMs directly.
        return restorableDocsNewestFirst(docs, { it.name }, { it.modifiedMs }).map {
            SnapshotDoc(it.name, it.uri, snapshotTimeMs(it.name) ?: it.modifiedMs)
        }
    }

    // ── Scheduling (WorkManager - survives reboot/app-kill, mirrors DebugExportScheduler) ──

    private const val WORK = "noop_backup_sync_daily"

    /** What the copy needs from the phone to run by itself. A folder needs nothing. */
    private fun needs(context: Context): Constraints = Constraints.Builder().setRequiredNetworkType(
        when {
            BackupSyncPrefs.place(context) == CopyPlace.FOLDER -> NetworkType.NOT_REQUIRED
            BackupSyncPrefs.wifiOnly(context) -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        },
    ).build()

    /**
     * (Re)schedule (or cancel) the automatic copy from the persisted state. The job wakes every day and
     * copies when one is due, so a weekly copy that failed is tried again the next day and not a week later.
     * KEEP so an already-scheduled job keeps its anchor rather than resetting on every app-start; a change
     * of time, place or network goes through [applyTimeChange].
     */
    fun reschedule(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!BackupSyncPrefs.autoEnabled(context) || BackupSyncPrefs.place(context) == CopyPlace.NONE) {
            wm.cancelUniqueWork(WORK)
            wm.cancelUniqueWork(CATCH_UP)
            return
        }
        val req = PeriodicWorkRequestBuilder<BackupSyncWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayToNextBackupMs(minuteOfDay = BackupSyncPrefs.backupMinute(context)), TimeUnit.MILLISECONDS)
            .setConstraints(needs(context))
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Re-anchor the automatic copy right after its time, place or network changed: cancel then
     *  reschedule, since KEEP would otherwise leave the old settings in place. */
    fun applyTimeChange(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK)
        reschedule(context)
    }

    /** Whether the automatic copy should run at [nowMs]. A copy made by hand in the evening does not
     *  skip the one of that night, and one that ran late does not push the next a day away. */
    fun isDue(lastOkMs: Long, everyDays: Int, nowMs: Long): Boolean = nowMs - lastOkMs >= everyDays * DAY_MS - DUE_SLACK_MS

    /**
     * On-launch CATCH-UP: a copy that is late runs as soon as the phone has what it needs. Only queues the
     * work, so it finishes even if the app is closed again. Returns true when it was queued.
     */
    fun catchUpIfDue(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!BackupSyncPrefs.autoEnabled(context) || BackupSyncPrefs.place(context) == CopyPlace.NONE) return false
        if (nowMs - BackupSyncPrefs.lastBackupMs(context) < BackupSyncPrefs.everyDays(context) * DAY_MS) return false
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            CATCH_UP, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<BackupSyncWorker>().setConstraints(needs(context)).build(),
        )
        return true
    }

    private const val CATCH_UP = "noop_backup_sync_catch_up"
    private const val DUE_SLACK_MS = 20L * 60L * 60L * 1000L
}

/**
 * The worker that performs one scheduled copy. Re-checks the toggle and that one is due (a stale job, or one
 * that follows a copy made by hand, must not fire). What can pass by itself is tried again a few times; what
 * needs the person waits for them in Settings.
 */
class BackupSyncWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val c = applicationContext
        if (!BackupSyncPrefs.autoEnabled(c) || !BackupSync.isDue(BackupSyncPrefs.lastBackupMs(c), BackupSyncPrefs.everyDays(c), System.currentTimeMillis())) return@withContext Result.success()
        when (SafeCopy.run(c)) {
            null -> Result.success()
            CopyProblem.OFFLINE, CopyProblem.SERVER, CopyProblem.LOCAL -> if (runAttemptCount < 4) Result.retry() else Result.success()
            else -> Result.success()
        }
    }
}

/**
 * Small SharedPreferences-backed store for the folder destination + schedule state. Mirrors the Apple
 * `FolderBackup` UserDefaults keys: a persisted SAF tree uri, the auto toggle (default OFF), the last
 * backup instant, and the keep-N (default [BackupSync.DEFAULT_KEEP]). Single-user, on-device.
 */
object BackupSyncPrefs {
    private const val FILE = "backup_sync"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun treeUri(c: Context): Uri? = p(c).getString("tree_uri", null)?.let(Uri::parse)
    fun setTreeUri(c: Context, uri: Uri?) = p(c).edit().apply {
        if (uri == null) remove("tree_uri") else putString("tree_uri", uri.toString())
    }.apply()

    /** Master enable for the daily auto-backup. Default OFF (every NOOP automation is opt-in). */
    fun autoEnabled(c: Context): Boolean = p(c).getBoolean("auto", false)
    fun setAutoEnabled(c: Context, on: Boolean) = p(c).edit().putBoolean("auto", on).apply()

    /** Time-of-day the daily backup runs, minutes since local midnight. Default [BackupSync.BACKUP_MINUTE_OF_DAY]
     *  (01:00). Clamped to a valid minute so a corrupt value can't schedule at nonsense o'clock. */
    fun backupMinute(c: Context): Int =
        p(c).getInt("backup_minute", BackupSync.BACKUP_MINUTE_OF_DAY).coerceIn(0, 24 * 60 - 1)
    fun setBackupMinute(c: Context, m: Int) =
        p(c).edit().putInt("backup_minute", m.coerceIn(0, 24 * 60 - 1)).apply()

    /** Where the copy goes. A folder chosen before there was a choice still counts. */
    fun place(c: Context): CopyPlace = p(c).getString("place", null)?.let { n -> CopyPlace.entries.firstOrNull { it.name == n } }
        ?: if (treeUri(c) != null) CopyPlace.FOLDER else CopyPlace.NONE

    /** A new place starts from zero: the date of the copy in the old one says nothing about it. */
    fun setPlace(c: Context, place: CopyPlace) = p(c).edit().putString("place", place.name).remove("last_ms").remove("problem").apply()

    fun fileUri(c: Context): Uri? = p(c).getString("file_uri", null)?.let(Uri::parse)
    fun setFileUri(c: Context, uri: Uri) = p(c).edit().putString("file_uri", uri.toString()).apply()

    fun driveId(c: Context): String? = p(c).getString("drive_id", null)

    /** The copy this phone writes from now on. Also ends any taking over that was going on. */
    fun setDriveId(c: Context, id: String?) = p(c).edit().putString("drive_id", id).remove("drive_adopted").apply()

    /** A copy just brought back: this phone may replace it although another installation wrote it.
     *  Written at once, because the app restarts right after. */
    fun adopt(c: Context, id: String) { p(c).edit().putString("drive_id", id).putString("drive_adopted", id).putString("place", CopyPlace.DRIVE.name).putBoolean("auto", true).remove("problem").commit() }
    fun adopted(c: Context): String? = p(c).getString("drive_adopted", null)

    fun email(c: Context): String? = p(c).getString("email", null)
    fun setEmail(c: Context, email: String?) = p(c).edit().putString("email", email).apply()

    /** A random name for this installation, so two phones never write over each other's copy. */
    fun install(c: Context): String = p(c).getString("install", null)
        ?: java.util.UUID.randomUUID().toString().also { p(c).edit().putString("install", it).commit() }

    /** 1 = every day, 7 = every week. */
    fun everyDays(c: Context): Int = p(c).getInt("every_days", 1)
    fun setEveryDays(c: Context, days: Int) = p(c).edit().putInt("every_days", days).apply()

    fun wifiOnly(c: Context): Boolean = p(c).getBoolean("wifi_only", true)
    fun setWifiOnly(c: Context, on: Boolean) = p(c).edit().putBoolean("wifi_only", on).apply()

    fun problem(c: Context): CopyProblem? = p(c).getString("problem", null)?.let { n -> CopyProblem.entries.firstOrNull { it.name == n } }

    /** How the last try went; [problem] null is a copy that worked. */
    fun setResult(c: Context, problem: CopyProblem?, now: Long) = p(c).edit().apply {
        if (problem == null) remove("problem").putLong("last_ms", now) else putString("problem", problem.name)
    }.apply()

    /** The day the notice about a copy that failed was swiped away; it may come back the next day. */
    fun hushedDay(c: Context): String? = p(c).getString("hushed_day", null)
    fun setHushedDay(c: Context, day: String) = p(c).edit().putString("hushed_day", day).apply()

    /** Someone new to this choice keeps one file; whoever already had copies in a folder keeps their number. */
    fun keepChosen(c: Context): Boolean = p(c).contains("keep")

    fun lastBackupMs(c: Context): Long = p(c).getLong("last_ms", 0L)
    fun setLastBackupMs(c: Context, ms: Long) = p(c).edit().putLong("last_ms", ms).apply()

    fun keepCount(c: Context): Int = p(c).getInt("keep", BackupSync.DEFAULT_KEEP)
    fun setKeepCount(c: Context, n: Int) = p(c).edit().putInt("keep", n.coerceIn(1, 100)).apply()
}

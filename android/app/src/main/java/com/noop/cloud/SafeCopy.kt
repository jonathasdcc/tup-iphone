package com.noop.cloud

import android.content.Context
import android.net.Uri
import android.util.Log
import com.noop.data.DataBackup
import com.noop.data.WhoopDatabase
import com.noop.ui.BackupSync
import com.noop.ui.BackupSyncPrefs
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.time.LocalDate
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the copy goes. Saved by name: do not rename. */
enum class CopyPlace { NONE, DRIVE, FILE, FOLDER }

/** How the copy stands, in one word for the screens. */
enum class CopyLook { NOT_SET, OFF, SAVED, LATE, FAILED }

/**
 * The safety copy: one file with all of Tup, always replaced, in the person's Google Drive, in a file of
 * another cloud, or in a folder. It counts as saved in Drive only after Drive answers with the same
 * fingerprint the file has here.
 */
object SafeCopy {
    private const val DAY = 86_400_000L
    private val lock = ReentrantLock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _running = MutableStateFlow(false)
    private val _changes = MutableStateFlow(0)

    val running: StateFlow<Boolean> = _running

    /** Goes up whenever something saved in [BackupSyncPrefs] changed, so open screens read it again. */
    val changes: StateFlow<Int> = _changes
    fun changed() = _changes.update { it + 1 }

    internal var tokens: (Context) -> String = { DriveAuth.silently(it, BackupSyncPrefs.email(it)) }
    internal var forget: (Context, String) -> Unit = DriveAuth::forget
    internal var readAgainMs = 2_000L
    internal var base = "https://www.googleapis.com"

    fun look(place: CopyPlace, auto: Boolean, lastOk: Long, everyDays: Int, problem: CopyProblem?, now: Long): CopyLook = when {
        place == CopyPlace.NONE -> CopyLook.NOT_SET
        // No internet is normal for a while; it only matters once the copy is late.
        problem != null && problem != CopyProblem.OFFLINE -> CopyLook.FAILED
        lastOk == 0L -> CopyLook.LATE
        !auto -> CopyLook.OFF
        now - lastOk > (everyDays + 2) * DAY -> CopyLook.LATE
        else -> CopyLook.SAVED
    }

    /** Whether the copy already in Drive must be asked about before being replaced. */
    fun mustAsk(there: DriveCopy, install: String, adopted: String?, days: Int): Boolean = when {
        there.id == adopted -> false
        there.install != install -> true
        // Far fewer days here than there: this phone lost its data. The good copy must not be lost too.
        else -> (there.days ?: 0) >= 5 && days * 2 < (there.days ?: 0)
    }

    /** Copies in the background, even if the screen closes. */
    fun start(context: Context) {
        val app = context.applicationContext
        if (_running.value) return
        _running.value = true
        scope.launch { run(app) }
    }

    /** One copy, now. Null when it worked. Blocking: call off the main thread. */
    fun run(context: Context): CopyProblem? = lock.withLock {
        _running.value = true
        val problem = try {
            when (BackupSyncPrefs.place(context)) {
                CopyPlace.NONE -> return@withLock null
                CopyPlace.DRIVE -> withDrive(context) { toDrive(context, it) }
                CopyPlace.FILE -> toFile(context)
                CopyPlace.FOLDER -> if (!BackupSync.folderCopy(context)) throw CopyStop(CopyProblem.GONE)
            }
            null
        } catch (e: CopyStop) { Log.w("SafeCopy", "${e.problem}: ${e.message}"); e.problem } catch (e: Exception) { Log.w("SafeCopy", e); CopyProblem.SERVER } finally { _running.value = false }
        BackupSyncPrefs.setResult(context, problem, System.currentTimeMillis())
        changed()
        problem
    }

    /** Runs [use] with a working key, once more with a new one when Google says the first is over. */
    private fun <T> withDrive(context: Context, use: (DriveApi) -> T): T {
        val token = tokens(context)
        return try { use(DriveApi(token, base)) } catch (e: CopyStop) {
            if (e.problem != CopyProblem.SIGN_IN) throw e
            forget(context, token)
            use(DriveApi(tokens(context), base))
        }
    }

    private fun toDrive(context: Context, api: DriveApi) {
        val install = BackupSyncPrefs.install(context)
        val (first, days) = daysIn(context)
        val known = BackupSyncPrefs.driveId(context)?.let(api::copy)
        val there = known ?: api.find()
        if (there != null && mustAsk(there, install, BackupSyncPrefs.adopted(context), days)) {
            // The file this phone was using now has another owner: a newer phone took it over.
            throw CopyStop(if (known != null && there.install != install) CopyProblem.OTHER_PHONE else CopyProblem.FOUND)
        }
        packed(context) { file ->
            val sent = api.send(file, there?.id, install, first, days)
            if (sent.md5 != fingerprint(file.inputStream()) || sent.bytes != file.length()) throw CopyStop(CopyProblem.SERVER, "arrived different")
            BackupSyncPrefs.setDriveId(context, sent.id)
            runCatching { api.dropOldVersions(sent.id) }
        }
    }

    private fun toFile(context: Context) {
        val uri = BackupSyncPrefs.fileUri(context) ?: throw CopyStop(CopyProblem.GONE)
        packed(context) { file ->
            val resolver = context.contentResolver
            try {
                // Each cloud app accepts its own way of saying "replace all of it".
                val out = listOf("rwt", "wt").firstNotNullOfOrNull { mode -> runCatching { resolver.openOutputStream(uri, mode) }.getOrNull() }
                    ?: throw CopyStop(CopyProblem.GONE)
                out.use { o -> file.inputStream().use { it.copyTo(o) } }
                val sent = fingerprint(file.inputStream())
                // A cloud app takes the file in a moment after it is closed, so an older answer is asked again.
                val same = (0..5).any { n ->
                    if (n > 0) Thread.sleep(readAgainMs)
                    fingerprint(resolver.openInputStream(uri) ?: throw CopyStop(CopyProblem.GONE)) == sent
                }
                if (!same) throw CopyStop(CopyProblem.SERVER, "written different")
            } catch (_: SecurityException) { throw CopyStop(CopyProblem.GONE) } catch (_: FileNotFoundException) { throw CopyStop(CopyProblem.GONE) }
        }
    }

    /** Makes the file here first and checks it opens; what cannot be read back never leaves the phone. */
    private fun packed(context: Context, use: (File) -> Unit) {
        val file = File(context.cacheDir, "safe-copy.noopbak")
        try {
            try { DataBackup.exportTo(context, Uri.fromFile(file)) } catch (e: java.io.IOException) { throw CopyStop(CopyProblem.LOCAL, e.message) }
            use(file)
        } finally { file.delete() }
    }

    /** What the account chosen just now has. Remembers the account. */
    fun connect(context: Context, token: String): DriveCopy? {
        val api = DriveApi(token, base)
        val email = api.email()
        val there = api.find()
        BackupSyncPrefs.setEmail(context, email)
        return there?.takeIf { mustAsk(it, BackupSyncPrefs.install(context), BackupSyncPrefs.adopted(context), daysIn(context).second) }
    }

    /** The copy that is in Drive, for the question before bringing it back. */
    fun inDrive(context: Context): DriveCopy? = withDrive(context) { api -> BackupSyncPrefs.driveId(context)?.let(api::copy) ?: api.find() }

    /** Brings [copy] back. On success this phone becomes the one that updates it. */
    fun bringBack(context: Context, copy: DriveCopy, oversize: Boolean): DataBackup.ImportResult = lock.withLock {
        val file = File(context.cacheDir, "safe-copy-back.noopbak")
        try {
            withDrive(context) { it.download(copy.id, file) }
            if (copy.md5 != null && fingerprint(file.inputStream()) != copy.md5) throw CopyStop(CopyProblem.OFFLINE, "arrived incomplete")
            DataBackup.importFrom(context, Uri.fromFile(file), allowOversize = oversize).also {
                if (it is DataBackup.ImportResult.NeedsRestart) BackupSyncPrefs.adopt(context, copy.id)
            }
        } finally { file.delete() }
    }

    /** Starts a new copy and keeps the old one in Drive, under another name. */
    fun startAnew(context: Context) {
        withDrive(context) { api ->
            val old = BackupSyncPrefs.driveId(context)?.let(api::copy) ?: api.find()
            if (old != null) api.setAside(old.id, "Tup ${LocalDate.now()} old.noopbak")
        }
        BackupSyncPrefs.setDriveId(context, null)
    }

    private fun daysIn(context: Context): Pair<String?, Int> = WhoopDatabase.get(context.applicationContext)
        .query("SELECT MIN(day), COUNT(DISTINCT day) FROM dailyMetric", null).use { c -> if (c.moveToFirst()) c.getString(0) to c.getInt(1) else null to 0 }

    internal fun fingerprint(input: java.io.InputStream): String {
        val md = MessageDigest.getInstance("MD5")
        input.use { val b = ByteArray(1 shl 16); while (true) { val n = it.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

package com.noop.cloud

import android.app.Application
import android.content.Context
import com.noop.data.DailyMetric
import com.noop.data.DataBackup
import com.noop.data.WhoopDatabase
import com.noop.ui.BackupSync
import com.noop.ui.BackupSyncPrefs
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The whole way to Google Drive and back, against a small stand-in that answers like Drive does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SafeCopyTest {

    private class Call(val socket: Socket, val method: String, val path: String, val query: String, val token: String, val body: ByteArray)
    private class Stored(val id: String, var meta: JSONObject, var bytes: ByteArray, var versions: Int = 1, var trashed: Boolean = false)

    private val files = linkedMapOf<String, Stored>()
    private val sessions = HashMap<String, Pair<String?, JSONObject>>()
    private var breakUpload = false
    private var full = false
    private var badTokens = setOf<String>()
    private lateinit var server: ServerSocket
    private lateinit var context: Context

    @Before fun up() {
        context = RuntimeEnvironment.getApplication()
        server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        Thread { while (true) { val c = try { server.accept() } catch (_: Exception) { break }; c.use { runCatching { answer(listen(it)) }.onFailure { e -> e.printStackTrace() } } } }.apply { isDaemon = true; start() }
        SafeCopy.base = "http://127.0.0.1:${server.localPort}"
        SafeCopy.tokens = { "good" }
        SafeCopy.forget = { _, _ -> }
        newPhone(days = 20)
        BackupSyncPrefs.setPlace(context, CopyPlace.DRIVE)
    }

    @After fun down() { server.close(); WhoopDatabase.close() }

    /** A clean install: nothing remembered, and [days] days of data. */
    private fun newPhone(days: Int) {
        context.getSharedPreferences("backup_sync", 0).edit().clear().commit()
        fill(days)
    }

    private fun fill(days: Int) = runBlocking {
        val db = WhoopDatabase.get(context)
        db.openHelper.writableDatabase.execSQL("DELETE FROM dailyMetric")
        db.whoopDao().upsertDailyMetrics((0 until days).map { DailyMetric(deviceId = "my-whoop", day = LocalDate.of(2026, 12, 1).plusDays(it.toLong()).toString(), strain = 10.0) })
    }

    private fun daysHere() = runBlocking { WhoopDatabase.get(context).whoopDao().daysCount("my-whoop") }

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }

    private fun json(s: Stored) = JSONObject(s.meta.toString()).put("id", s.id).put("size", "${s.bytes.size}").put("md5Checksum", md5(s.bytes))
        .put("trashed", s.trashed).put("modifiedTime", "2026-12-24T06:10:00.000Z")

    private fun listen(c: Socket): Call {
        val input = c.getInputStream().buffered()
        fun line(): String { val b = StringBuilder(); while (true) { val n = input.read(); if (n < 0 || n == 10) break; if (n != 13) b.append(n.toChar()) }; return b.toString() }
        val (method, target) = line().split(" ")
        val heads = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = ByteArray(heads["content-length"]?.toInt() ?: 0).also { java.io.DataInputStream(input).readFully(it) }
        return Call(c, method, target.substringBefore("?"), java.net.URLDecoder.decode(target.substringAfter("?", ""), "UTF-8"), heads["authorization"].orEmpty().removePrefix("Bearer "), body)
    }

    private fun reply(x: Call, code: Int, body: String, bytes: ByteArray = body.toByteArray(), location: String? = null) = x.socket.getOutputStream().run {
        write(("HTTP/1.1 $code X\r\nConnection: close\r\n" + (if (location != null) "Location: $location\r\n" else "") + (if (code == 204) "\r\n" else "Content-Length: ${bytes.size}\r\n\r\n")).toByteArray())
        write(bytes); flush()
    }

    private fun answer(x: Call) {
        val path = x.path; val q = x.query; val body = x.body
        if (x.token in badTokens) return reply(x, 401, "{}")
        val id = Regex("/files/([^/]+)").find(path)?.groupValues?.get(1)
        when {
            path == "/drive/v3/about" -> reply(x, 200, """{"user":{"emailAddress":"a@b.c"}}""")
            path.startsWith("/upload/") -> {
                if (full) return reply(x, 403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""")
                val key = "s${sessions.size}"; sessions[key] = id to JSONObject(String(body)); reply(x, 200, "", location = "${SafeCopy.base}/put/$key")
            }
            path.startsWith("/put/") -> {
                if (breakUpload) return reply(x, 503, "{}")
                val (to, meta) = sessions.getValue(path.removePrefix("/put/"))
                val s = files[to]?.also { it.bytes = body; it.meta = meta; it.versions++ } ?: Stored("f${files.size}", meta, body).also { files[it.id] = it }
                reply(x, 200, json(s).toString())
            }
            path.endsWith("/revisions") -> reply(x, 200, JSONObject().put("revisions", JSONArray((1..files.getValue(id!!).versions).map { JSONObject().put("id", "r$it").put("modifiedTime", "2026-12-%02d".format(it)) })).toString())
            "/revisions/" in path -> { files.getValue(id!!).versions--; reply(x, 204, "") }
            id != null && x.method == "PATCH" -> { files.getValue(id).meta.put("name", JSONObject(String(body)).getString("name")); reply(x, 200, """{"id":"$id"}""") }
            id != null -> files[id].let { if (it == null) reply(x, 404, "{}") else if ("alt=media" in q) reply(x, 200, "", it.bytes) else reply(x, 200, json(it).toString()) }
            else -> reply(x, 200, JSONObject().put("files", JSONArray(files.values.filter { !it.trashed && "'${it.meta.getString("name")}'" in q }.map(::json))).toString())
        }
    }

    /** Off the main thread, as in the app: the database refuses to be read on it. */
    private fun <T> off(work: () -> T): T = java.util.concurrent.Executors.newSingleThreadExecutor().run { try { submit(work).get() } finally { shutdown() } }

    @Test fun replacesTheSameFileAndKeepsTwoVersions() {
        repeat(4) { assertNull(off { SafeCopy.run(context) }); fill(21 + it) }
        val only = files.values.single()
        assertEquals("Tup.noopbak", only.meta.getString("name"))
        assertEquals("23", only.meta.getJSONObject("appProperties").getString("tupDays"))
        assertEquals(2, only.versions)
        assertTrue(BackupSyncPrefs.lastBackupMs(context) > 0)
        assertFalse(SafeCopy.running.value)
    }

    @Test fun aBrokenUploadLeavesTheOldCopyAndSaysSo() {
        assertNull(off { SafeCopy.run(context) })
        val before = files.values.single().bytes; val when0 = BackupSyncPrefs.lastBackupMs(context)
        fill(25); breakUpload = true
        assertEquals(CopyProblem.SERVER, off { SafeCopy.run(context) })
        assertArrayEquals(before, files.values.single().bytes)
        assertEquals(when0, BackupSyncPrefs.lastBackupMs(context))
        assertEquals(CopyProblem.SERVER, BackupSyncPrefs.problem(context))
        breakUpload = false
        assertNull(off { SafeCopy.run(context) }); assertNull(BackupSyncPrefs.problem(context))
    }

    @Test fun aFullDriveAndNoInternetAreToldApart() {
        full = true; assertEquals(CopyProblem.FULL, off { SafeCopy.run(context) })
        server.close(); assertEquals(CopyProblem.OFFLINE, off { SafeCopy.run(context) })
    }

    @Test fun anOldKeyIsRenewedOnce() {
        badTokens = setOf("old"); var now = "old"
        SafeCopy.tokens = { now }; SafeCopy.forget = { _, _ -> now = "new" }
        assertNull(off { SafeCopy.run(context) })
        badTokens = setOf("old", "new")
        assertEquals(CopyProblem.SIGN_IN, off { SafeCopy.run(context) })
    }

    @Test fun aNewInstallNeverWritesOverTheCopyAndBringsItBack() {
        assertNull(off { SafeCopy.run(context) })
        val good = files.values.single().bytes
        newPhone(days = 0)
        val there = off { SafeCopy.connect(context, "good") }
        assertEquals(20, there!!.days); assertEquals("2026-12-01", there.firstDay)
        BackupSyncPrefs.setPlace(context, CopyPlace.DRIVE)
        assertEquals(CopyProblem.FOUND, off { SafeCopy.run(context) })
        assertArrayEquals(good, files.values.single().bytes)

        assertTrue(off { SafeCopy.bringBack(context, there, false) } is DataBackup.ImportResult.NeedsRestart)
        assertEquals(20, daysHere())
        assertNull(off { SafeCopy.run(context) })
        assertEquals(BackupSyncPrefs.install(context), files.values.single().meta.getJSONObject("appProperties").getString("tupInstall"))
    }

    @Test fun thePhoneLeftBehindStopsWriting() {
        assertNull(off { SafeCopy.run(context) })
        val f = files.values.single(); f.meta.getJSONObject("appProperties").put("tupInstall", "another phone")
        assertEquals(CopyProblem.OTHER_PHONE, off { SafeCopy.run(context) })
    }

    @Test fun aPhoneThatLostItsDataAsksFirst() {
        assertNull(off { SafeCopy.run(context) }); fill(2)
        assertEquals(CopyProblem.FOUND, off { SafeCopy.run(context) })
        assertEquals("20", files.values.single().meta.getJSONObject("appProperties").getString("tupDays"))
    }

    @Test fun startingAnewKeepsTheOldOne() {
        assertNull(off { SafeCopy.run(context) }); newPhone(days = 1); BackupSyncPrefs.setPlace(context, CopyPlace.DRIVE)
        off { SafeCopy.startAnew(context) }; assertNull(off { SafeCopy.run(context) })
        assertEquals(2, files.size)
        assertEquals(1, files.values.count { it.meta.getString("name") == "Tup.noopbak" })
    }

    @Test fun aCopyInTheBinIsMadeAgain() {
        assertNull(off { SafeCopy.run(context) }); files.values.single().trashed = true
        assertNull(off { SafeCopy.run(context) }); assertEquals(2, files.size)
        assertNotNull(BackupSyncPrefs.driveId(context))
    }

    @Test fun whatTheScreenSays() {
        val day = 86_400_000L; val now = 100 * day
        fun look(last: Long, p: CopyProblem? = null, every: Int = 1, auto: Boolean = true) = SafeCopy.look(CopyPlace.DRIVE, auto, last, every, p, now)
        assertEquals(CopyLook.NOT_SET, SafeCopy.look(CopyPlace.NONE, true, now, 1, null, now))
        assertEquals(CopyLook.SAVED, look(now - day))
        assertEquals(CopyLook.SAVED, look(now - day, CopyProblem.OFFLINE))
        assertEquals(CopyLook.LATE, look(now - 4 * day, CopyProblem.OFFLINE))
        assertEquals(CopyLook.SAVED, look(now - 8 * day, every = 7))
        assertEquals(CopyLook.FAILED, look(now - 1, CopyProblem.FULL))
        assertEquals(CopyLook.OFF, look(now - 1, auto = false))
        assertEquals(CopyLook.LATE, look(0))
    }

    @Test fun aWeeklyCopyThatFailedIsDueAgainTheNextDay() {
        val day = 86_400_000L
        assertTrue(BackupSync.isDue(0, 1, day - 3_600_000)); assertTrue(BackupSync.isDue(0, 1, day / 4)); assertFalse(BackupSync.isDue(0, 1, day / 8))
        assertFalse(BackupSync.isDue(0, 7, 6 * day)); assertTrue(BackupSync.isDue(0, 7, 7 * day)); assertTrue(BackupSync.isDue(0, 7, 8 * day))
    }

    @Test fun theFolderChosenBeforeStillCounts() {
        context.getSharedPreferences("backup_sync", 0).edit().clear().putString("tree_uri", "content://x/tree/y").putLong("last_ms", 5).commit()
        assertEquals(CopyPlace.FOLDER, BackupSyncPrefs.place(context)); assertEquals(5, BackupSyncPrefs.lastBackupMs(context))
    }

    /** A file of the cloud app chosen on Android's screen. It shows the new content only after [slow] answers. */
    private fun cloudFile(slow: Int): Pair<android.net.Uri, () -> ByteArray> {
        val uri = android.net.Uri.parse("content://com.google.android.apps.docs.storage/document/1")
        var shown = ByteArray(0); var given = java.io.ByteArrayOutputStream(); var left = slow
        org.robolectric.Shadows.shadowOf(context.contentResolver).apply {
            registerOutputStreamSupplier(uri) { given = java.io.ByteArrayOutputStream(); left = slow; given }
            registerInputStreamSupplier(uri) { if (left-- <= 0) shown = given.toByteArray(); shown.inputStream() }
        }
        BackupSyncPrefs.setPlace(context, CopyPlace.FILE); BackupSyncPrefs.setFileUri(context, uri)
        SafeCopy.readAgainMs = 1
        return uri to { shown }
    }

    @Test fun aCloudFileIsReplacedEvenWhenTheCloudAppTakesAMoment() {
        val (_, shown) = cloudFile(slow = 3)
        assertNull(off { SafeCopy.run(context) }); val first = shown()
        assertTrue(first.isNotEmpty()); assertTrue(BackupSyncPrefs.lastBackupMs(context) > 0)
        fill(days = 25)
        assertNull(off { SafeCopy.run(context) }); assertFalse(first.contentEquals(shown()))
        assertEquals(0, files.size)
    }

    @Test fun aCloudFileThatNeverChangesIsNotCalledSaved() {
        cloudFile(slow = 99)
        assertEquals(CopyProblem.SERVER, off { SafeCopy.run(context) })
        assertEquals(0, BackupSyncPrefs.lastBackupMs(context)); assertEquals(CopyProblem.SERVER, BackupSyncPrefs.problem(context))
    }
}

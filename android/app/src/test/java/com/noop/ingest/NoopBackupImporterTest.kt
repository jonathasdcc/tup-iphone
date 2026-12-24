package com.noop.ingest

import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.noop.NoopApplication
import com.noop.data.BackupSettingsCodec
import com.noop.data.DailyMetric
import com.noop.data.DataBackup
import com.noop.data.HrSample
import com.noop.data.SleepSession
import com.noop.data.WhoopDatabase
import com.noop.data.WorkoutRow
import com.noop.ingest.NoopBackupImporter.Opened
import com.noop.ingest.NoopBackupImporter.Problem
import com.noop.ui.ProfileStore
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Every backup here is made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class NoopBackupImporterTest {
    private val app = RuntimeEnvironment.getApplication() as NoopApplication
    private val dao get() = WhoopDatabase.get(app).whoopDao()
    private val today: LocalDate = LocalDate.now()
    private fun day(back: Long) = today.minusDays(back).toString()
    private fun at(back: Long, hour: Int, minute: Int = 0) =
        today.minusDays(back).atTime(hour, minute).atZone(ZoneId.systemDefault()).toEpochSecond()

    @After fun close() = WhoopDatabase.close()

    private val stats = "deviceId TEXT NOT NULL, day TEXT NOT NULL, totalSleepMin DOUBLE, recovery DOUBLE, strain DOUBLE, avgHrv DOUBLE, steps INTEGER, brandNew TEXT"

    /** A backup shaped like the iPhone's, with a column and a table this app has never heard of. */
    private fun backup(origin: String = "grdb_migrations", daily: String = stats, fill: SQLiteDatabase.() -> Unit = {}): Uri {
        val file = File(app.cacheDir, "made-up.sqlite").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            listOf(
                "$origin (identifier TEXT)", "dailyMetric ($daily)", "foodMeal (id TEXT)",
                "pairedDevice (id TEXT, brand TEXT)",
                "sleepSession (deviceId TEXT, startTs INTEGER, endTs INTEGER, stagesJSON TEXT, userEdited BOOLEAN NOT NULL DEFAULT 0)",
                "workout (deviceId TEXT, startTs INTEGER, endTs INTEGER, sport TEXT, source TEXT, strain DOUBLE)",
                "journal (deviceId TEXT, day TEXT, question TEXT, answeredYes INTEGER)",
                "hrSample (deviceId TEXT, ts INTEGER, bpm INTEGER)", "metricSeries (deviceId TEXT, day TEXT, key TEXT, value DOUBLE)",
            ).forEach { db.execSQL("CREATE TABLE $it") }
            db.fill()
        }
        return zip(file)
    }

    private fun zip(db: File, settings: String? = null): Uri {
        val out = File(app.cacheDir, "made-up.noopbak")
        DataBackup.writeBackupZip(db, out, settings)
        return Uri.fromFile(out)
    }

    private fun SQLiteDatabase.day(id: String, day: String, sleep: Any? = null, recovery: Any? = null, strain: Any? = null, hrv: Any? = null) =
        execSQL("INSERT INTO dailyMetric VALUES (?,?,?,?,?,?,NULL,'x')", arrayOf(id, day, sleep, recovery, strain, hrv))
    private fun SQLiteDatabase.night(id: String, from: Long, to: Long, stages: String? = null) =
        execSQL("INSERT INTO sleepSession VALUES (?,?,?,?,0)", arrayOf(id, from, to, stages))
    private fun SQLiteDatabase.workout(id: String, from: Long, to: Long, sport: String, source: String) =
        execSQL("INSERT INTO workout VALUES (?,?,?,?,?,10.0)", arrayOf(id, from, to, sport, source))
    private fun SQLiteDatabase.beat(ts: Long, bpm: Int) = execSQL("INSERT INTO hrSample VALUES ('my-whoop',?,?)", arrayOf<Any>(ts, bpm))

    private fun open(uri: Uri) = runBlocking(Dispatchers.IO) { NoopBackupImporter.open(app, uri) }
    private fun ready(uri: Uri) = (open(uri) as Opened.Ready).contents
    private fun problem(uri: Uri) = (open(uri) as Opened.Failed).problem
    /** Off the main thread, as in the app. */
    private fun merge(): NoopBackupImporter.Added = runBlocking(Dispatchers.IO) { NoopBackupImporter.merge(app) }
    private fun days(id: String = "my-whoop") = runBlocking { dao.days(id) }

    @Test fun anIPhoneHistoryComesInAsImported() {
        val uri = backup {
            day("my-whoop", day(9), sleep = 400.0, recovery = 61.0)
            day("my-whoop-noop", day(9), sleep = 390.0, strain = 40.0)
            day("my-whoop-noop", day(8), sleep = 420.0, recovery = 70.0, hrv = 55.0)
            night("my-whoop", at(9, 0), at(9, 7), """{"rem":80,"deep":90,"light":200,"awake":10}""")
            night("my-whoop-noop", at(9, 0, 10), at(9, 7, 5))
            night("my-whoop-noop", at(8, 0), at(8, 7))
            workout("my-whoop", at(9, 18), at(9, 19), "Soccer", "whoop")
            workout("my-whoop-noop", at(9, 18, 5), at(9, 19, 5), "detected", "my-whoop-noop")
            execSQL("INSERT INTO journal VALUES ('my-whoop','${day(9)}','Consumed caffeine?',1)")
            execSQL("INSERT INTO metricSeries VALUES ('my-whoop','${day(9)}','sleep_need_min',480.0)")
            execSQL("INSERT INTO metricSeries VALUES ('my-whoop-noop','${day(9)}','hs_gap_missing',1.0)")
        }
        assertEquals(NoopBackupImporter.Contents(day(9), day(8), 2, 2, 2), ready(uri))
        val added = merge()
        assertEquals(NoopBackupImporter.Added(2, 2, 1, 1, 0, 0), added)

        val (first, second) = days()
        assertEquals(400.0, first.totalSleepMin!!, 0.0); assertEquals(61.0, first.recovery!!, 0.0)
        assertEquals("the gap is filled by what NOOP worked out", 40.0, first.strain!!, 0.0)
        assertEquals(55.0, second.avgHrv!!, 0.0)
        assertTrue("nothing counts as measured by this app", days("my-whoop-noop").isEmpty())
        runBlocking {
            val nights = dao.sleepSessions("my-whoop", 0, Long.MAX_VALUE, 10)
            assertEquals(2, nights.size)
            assertEquals(80.0, com.noop.analytics.SleepStageTotals.minutes(nights[0].stagesJSON)!!.rem, 0.0)
            assertTrue(nights[0].stagesJSON!!.startsWith("["))
            val workout = dao.workouts("my-whoop", 0, Long.MAX_VALUE, 10).single()
            assertEquals("Soccer" to "my-whoop", workout.sport to workout.source)
            assertEquals(listOf("sleep_need_min"), dao.metricKeys("my-whoop"))
        }
        assertFalse("nothing is left in the cache", File(app.cacheDir, "noop-history.sqlite").exists())
    }

    @Test fun whatIsHereStaysAndASecondTimeAddsNothing() = runBlocking {
        dao.upsertDailyMetrics(listOf(DailyMetric("my-whoop-noop", day(5), totalSleepMin = 300.0, recovery = 33.0), DailyMetric("my-whoop", day(4), steps = 900)))
        dao.upsertSleepSessions(listOf(SleepSession("my-whoop-noop", at(5, 1), at(5, 6))))
        dao.upsertWorkouts(listOf(WorkoutRow("my-whoop", at(5, 18), at(5, 19), "Run", "manual")))
        dao.insertHr(listOf(HrSample("my-whoop", at(5, 12), 60)))
        val uri = backup {
            day("my-whoop", day(5), sleep = 500.0, recovery = 90.0)
            day("my-whoop", day(4), sleep = 410.0)
            night("my-whoop", at(5, 0), at(5, 7)); night("my-whoop", at(5, 14), at(5, 15)); night("my-whoop", at(4, 0), at(4, 7))
            workout("my-whoop", at(5, 18, 10), at(5, 19, 10), "Running", "whoop"); workout("my-whoop", at(5, 20), at(5, 21), "Walking", "whoop")
            beat(at(5, 12) + 20, 99); beat(at(5, 12) + 60, 61)
        }
        ready(uri)
        assertEquals(NoopBackupImporter.Added(1, 1, 1, 0, 1, 1), merge())
        assertEquals(33.0, days("my-whoop-noop").single().recovery!!, 0.0)
        val filled = days().single()
        assertEquals("a day with only steps keeps them", 900 to 410.0, filled.steps to filled.totalSleepMin)
        assertEquals(listOf(60, 61), dao.rawHrSamples("my-whoop", 0, Long.MAX_VALUE, 10).map { it.bpm })

        ready(uri)
        assertTrue(merge().nothing)
    }

    @Test fun todayIsLeftToTheStrap() {
        ready(backup { day("my-whoop-noop", today.toString(), strain = 12.0); day("my-whoop", today.plusDays(2).toString(), strain = 1.0); beat(at(1, 10), 70); beat(at(-3, 10), 70) })
        assertEquals(NoopBackupImporter.Added(0, 0, 0, 0, 1, 0), merge())
        assertTrue(days().isEmpty())
    }

    @Test fun anotherStrapOfTheSamePersonIsFiledTogether() {
        ready(backup { execSQL("INSERT INTO pairedDevice VALUES ('whoop-ab12','WHOOP')"); day("whoop-ab12-noop", day(3), strain = 20.0); day("apple-health", day(3), sleep = 100.0) })
        assertEquals(1, merge().days)
        assertEquals(20.0, days().single().strain!!, 0.0)
    }

    @Test fun theProfileOnlyFillsWhatIsMissing() {
        ProfileStore.from(app).weightKg = 82.0
        val db = File(app.cacheDir, "made-up.sqlite"); backup { day("my-whoop", day(3), strain = 20.0) }
        ready(zip(db, BackupSettingsCodec.encode(mapOf("profile.weightKg" to 60.0, "profile.heightCm" to 171.0, "effort.scale" to "hundred"))))
        merge()
        val profile = ProfileStore.from(app)
        assertEquals(82.0, profile.weightKg, 0.0); assertEquals(171.0, profile.heightCm, 0.0)
        assertNull(com.noop.ui.NoopPrefs.of(app).getString("effort.scale", null))
    }

    @Test fun anotherPersonsNightsAreNoticed() = runBlocking {
        dao.upsertSleepSessions((2L..7L).map { SleepSession("my-whoop-noop", at(it, 0), at(it, 7)) })
        assertFalse(ready(backup { for (d in 2L..7L) night("my-whoop", at(d, 0, 20), at(d, 7, 25)) }).stranger)
        assertTrue(ready(backup { for (d in 2L..7L) night("my-whoop", at(d, 2), at(d, 9)) }).stranger)
        assertFalse("too few to tell", ready(backup { for (d in 2L..4L) night("my-whoop", at(d, 2), at(d, 9)) }).stranger)
    }

    @Test fun badFilesAreToldApart() {
        fun file(bytes: ByteArray) = Uri.fromFile(File(app.cacheDir, "bad").apply { writeBytes(bytes) })
        assertEquals(Problem.NOT_NOOP, problem(file("just some words here".toByteArray())))
        assertEquals(Problem.UNREADABLE, problem(file(ByteArray(0))))
        assertEquals(Problem.UNREADABLE, problem(Uri.fromFile(File(app.cacheDir, "not-there"))))
        assertEquals(Problem.NOT_NOOP, problem(backup(origin = "someoneElse")))
        assertEquals(Problem.UNKNOWN_LAYOUT, problem(backup(daily = "device TEXT, date TEXT")))
        assertEquals(Problem.EMPTY, problem(backup()))
        val good = File(backup { repeat(400) { day("my-whoop", "2020-01-01", strain = it.toDouble()) } }.path!!).readBytes()
        assertEquals(Problem.DAMAGED, problem(file(good.copyOf(good.size / 2))))
        val db = File(app.cacheDir, "made-up.sqlite").apply { val b = readBytes(); for (i in 4096 until b.size) b[i] = 7; writeBytes(b) }
        assertEquals(Problem.DAMAGED, problem(zip(db)))
        assertTrue(days().isEmpty())
    }

    @Test fun aFailureHalfWayWritesNothing() {
        ready(backup { day("my-whoop", day(3), strain = 20.0); beat(at(3, 10), 70) })
        val db = WhoopDatabase.get(app).openHelper.writableDatabase
        db.execSQL("CREATE TRIGGER full BEFORE INSERT ON hrSample BEGIN SELECT RAISE(ABORT, 'full'); END")
        assertTrue(runCatching { merge() }.exceptionOrNull() is android.database.sqlite.SQLiteConstraintException)
        assertTrue(days().isEmpty())
    }

    @Test fun aBackupIsToldFromAWhoopExport() {
        assertTrue(NoopBackupImporter.isBackup(app, backup()))
        val export = File(app.cacheDir, "whoop.zip")
        java.util.zip.ZipOutputStream(export.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("sleeps.csv")); it.write(1) }
        assertFalse(NoopBackupImporter.isBackup(app, Uri.fromFile(export)))
    }

    /** Restore replaces the whole store, so a file this version cannot open must never get that far. */
    @Test fun restoreRefusesWhatItCannotOpen() = runBlocking {
        dao.upsertDailyMetrics(listOf(DailyMetric("my-whoop", day(5), recovery = 33.0)))
        val fromIPhone = DataBackup.importFrom(app, backup { day("my-whoop", day(3), strain = 20.0) })
        assertTrue((fromIPhone as DataBackup.ImportResult.Failed).message.contains("iPhone"))
        val newer = DataBackup.importFrom(app, backup(origin = "room_master_table") { day("my-whoop", day(3), strain = 20.0); version = WhoopDatabase.SCHEMA_VERSION + 1 })
        assertTrue((newer as DataBackup.ImportResult.Failed).message.contains("newer"))
        assertEquals(day(5), days().single().day)
    }
}

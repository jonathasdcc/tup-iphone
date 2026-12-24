package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DailyMetric
import com.noop.data.DeviceRegistry
import com.noop.data.HrRow
import com.noop.data.PairedDeviceRow
import com.noop.data.RrRow
import com.noop.data.SleepSession
import com.noop.data.StreamBatch
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The whole scoring pass over a real (in-memory) database: a past day keeps the scores it was given. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class FrozenDayScoringTest {

    private val id = "my-whoop"
    private val strap = "strap-4"
    private val day0 = 1_780_272_000L // a UTC midnight
    private val zone = java.util.TimeZone.getDefault().getOffset(day0 * 1000L) / 1000L
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())

    private val registry = DeviceRegistry(db.whoopDao(), object : DeviceRegistry.Transactor {
        override suspend fun <R> run(block: suspend () -> R): R = block()
    })

    @Before fun pair() = runBlocking {
        db.whoopDao().upsertPairedDevice(
            PairedDeviceRow(
                strap, "WHOOP", "4.0", null, sourceKind = "liveBLE", capabilities = "hr,hrv,sleep",
                status = "active", addedAt = 1, lastSeenAt = 1,
            ),
        )
    }

    @After fun close() = db.close()

    private fun midnight(i: Int) = day0 + i * 86_400L - zone

    /** An hour asleep ending [lateMin] after 06:00, its beats alternating by [swing] ms. */
    private suspend fun night(i: Int, swing: Int, bpm: Int = 55, lateMin: Int = 0) {
        val end = midnight(i) + 6 * 3_600L + lateMin * 60L
        val start = end - 3_600L
        repo.insert(
            StreamBatch(
                hr = (start until end).map { HrRow(it, bpm) },
                rr = (start until end).map { RrRow(it, 1_090 + if (it % 2L == 0L) swing / 2 else -swing / 2) },
            ),
            strap,
        )
        repo.upsertSleepSessions(
            listOf(
                SleepSession(
                    deviceId = strap, startTs = start, endTs = end, efficiency = 1.0,
                    stagesJSON = AnalyticsEngine.encodeStages(listOf(StageSegment(start, end, "light"))),
                ),
            ),
        )
    }

    /** Two minutes near the limit, then twenty at a steady pace. */
    private suspend fun hardRun(i: Int) {
        val start = midnight(i) + 15 * 3_600L
        repo.insert(StreamBatch(hr = (start until start + 1_320L).map { HrRow(it, if (it < start + 120L) 196 else 165) }), strap)
    }

    private suspend fun scoreAt(i: Int): Map<String, DailyMetric> {
        IntelligenceEngine.analyzeRecent(
            repo, UserProfile(age = 30.0), importedDeviceId = id, nowSeconds = midnight(i) + 20 * 3_600L,
            ownerSource = RegistryDayOwnerSource(registry),
        )
        return repo.dailyMetrics("$id-noop", "0000-01-01", "9999-12-31").associateBy { it.day }
    }

    @Test
    fun laterNightsLeaveEarlierScoresAlone() = runBlocking {
        for (i in 0..21) night(i, swing = 38 + (i % 5) * 2, bpm = 54 + i % 3, lateMin = (i % 4) * 20)
        hardRun(17); hardRun(19)
        val before = scoreAt(21)
        // The first thirteen nights are calibrating; the number starts on the fourteenth.
        assertEquals(before.keys.sorted().drop(before.size - 8), before.values.filter { it.recovery != null }.map { it.day }.sorted())
        assertTrue(before.values.all { it.sleepNeedMin == 480.0 })
        assertTrue(before.values.count { it.sleepRegularity != null } >= 15)

        for (i in 22..27) night(i, swing = 90, bpm = 45, lateMin = 180)
        val after = scoreAt(27)
        for ((day, old) in before) {
            val now = after.getValue(day)
            assertEquals("Recovery of $day", old.recovery ?: -1.0, now.recovery ?: -1.0, 1e-9)
            assertEquals("Rest of $day", RestScorer.restFromDaily(old)!!, RestScorer.restFromDaily(now)!!, 1e-9)
        }
        assertTrue(after.values.maxBy { it.day }.recovery!! > 60.0)
    }

    @Test
    fun theTrialValuesAreStoredBesideTheScores() = runBlocking {
        for (i in 0..15) night(i, swing = 40 + i % 3)
        hardRun(12); hardRun(14)
        val days = scoreAt(15)
        val last = days.keys.max()
        val hard = days.keys.sorted()[14]
        val ln = repo.metricSeries("$id-noop", ShadowScores.KEY_RECOVERY_LN, "0000", "9999")
        assertEquals(3, ln.size) // only nights with a Recovery are compared
        val strain = repo.metricSeries("$id-noop", ShadowScores.KEY_STRAIN, "0000", "9999").associate { it.day to it.value }
        assertNotNull(strain[hard])
        assertTrue("a higher real maximum makes the same run weigh less", strain.getValue(hard) < days.getValue(hard).strain!!)
        assertEquals(17, ShadowPass.table(repo, id, last).lines().size)
    }
}

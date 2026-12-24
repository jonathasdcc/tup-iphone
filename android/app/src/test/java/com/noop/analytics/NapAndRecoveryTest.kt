package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DailyMetric
import com.noop.data.DeviceRegistry
import com.noop.data.GravityRow
import com.noop.data.HrRow
import com.noop.data.PairedDeviceRow
import com.noop.data.RrRow
import com.noop.data.StreamBatch
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From the strap's readings to the scores: a nap is found, and neither the night nor Recovery moves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class NapAndRecoveryTest {
    private val id = "my-whoop"
    private val day0 = 1_780_272_000L
    private val zone = java.util.TimeZone.getDefault().getOffset(day0 * 1000L) / 1000L
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())
    private val registry = DeviceRegistry(db.whoopDao(), object : DeviceRegistry.Transactor {
        override suspend fun <R> run(block: suspend () -> R): R = block()
    })

    @After fun close() = db.close()

    private fun at(day: Int, hour: Int, minute: Int = 0) = day0 + day * 86_400L + hour * 3_600L + minute * 60L - zone

    private suspend fun worn(from: Long, to: Long, asleep: Boolean) {
        val r = java.util.Random(from)
        var x = 0.1
        val ts = (from until to).toList()
        repo.insert(
            StreamBatch(
                hr = ts.map { HrRow(it, if (asleep) 52 + r.nextInt(3) else 74 + r.nextInt(4)) },
                rr = ts.map { RrRow(it, (if (asleep) 970 else 800) + r.nextInt(60)) },
                gravity = ts.map { x = (x + r.nextGaussian() * if (asleep) 0.0005 else 0.1).coerceIn(-0.6, 0.6); GravityRow(it, x, 0.0, kotlin.math.sqrt(1 - x * x)) },
            ), id,
        )
    }

    private suspend fun scored(day: Int): DailyMetric {
        IntelligenceEngine.analyzeRecent(
            repo, UserProfile(age = 30.0), importedDeviceId = id, nowSeconds = at(3, 20), ownerSource = RegistryDayOwnerSource(registry),
            useExperimentalSleepV2 = true, effortMethod = StrainScorer.Method.BANISTER,
        )
        val key = java.time.LocalDate.ofEpochDay(day0 / 86_400 + day).toString()
        return repo.dailyMetrics("$id-noop", key, key).single()
    }

    private suspend fun strap() = db.whoopDao().upsertPairedDevice(
        PairedDeviceRow(id, "WHOOP", "4.0", null, sourceKind = "liveBLE", capabilities = "hr,hrv,sleep", status = "active", addedAt = 1, lastSeenAt = 1),
    )

    private suspend fun findNap(): NapCandidate? = DayNap.find(
        repo.gravitySamplesForDevice(id, at(3, 9), at(3, 20)), repo.hrSamplesForDevice(id, at(3, 9), at(3, 20)).map { HrRow(it.ts, it.bpm) }, 52,
    )?.nap

    @Test fun theNightAndRecoveryDoNotMove() = runBlocking {
        strap()
        for (d in 0..2) { worn(at(d, 8), at(d, 23), asleep = false); worn(at(d, 23), at(d + 1, 7), asleep = true) }
        worn(at(3, 7), at(3, 13), asleep = false); worn(at(3, 13), at(3, 14, 20), asleep = true); worn(at(3, 14, 20), at(3, 20), asleep = false)
        val nap = findNap()
        assertNotNull(nap)
        assertEquals(80.0, nap!!.durationS / 60.0, 6.0)
        val before = scored(3)
        assertTrue("a night of about eight hours: ${before.totalSleepMin}", before.totalSleepMin!! in 420.0..485.0)
        repo.addManualNap(id, nap.start, nap.end, asleep = true)
        val after = scored(3)
        assertNotNull(after.avgHrv)
        fun night(m: DailyMetric) = listOf(m.totalSleepMin, m.efficiency, m.avgHrv, m.restingHr?.toDouble(), m.respRateBpm, m.recovery).map { v -> v?.let { "%.3f".format(it) } }
        assertEquals(night(before), night(after))
        val kept = repo.computedSleepSessionsUnion(id, at(3, 12), at(3, 20)).filter { it.startTs < nap.end && it.endTs > nap.start }
        assertEquals("the detector's own guess does not double the nap", 1, kept.size)
    }

    @Test fun aNapIsNotTheNightThatIsMissing() = runBlocking {
        strap()
        for (d in 0..1) { worn(at(d, 8), at(d, 23), asleep = false); worn(at(d, 23), at(d + 1, 7), asleep = true) }
        worn(at(2, 8), at(2, 21), asleep = false)
        worn(at(3, 8), at(3, 13), asleep = false); worn(at(3, 13), at(3, 13, 34), asleep = true); worn(at(3, 13, 34), at(3, 20), asleep = false)
        val nap = findNap()!!
        repo.addManualNap(id, nap.start, nap.end, asleep = true)
        assertNull(scored(3).totalSleepMin)
    }
}

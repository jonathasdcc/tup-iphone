package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DailyMetric
import com.noop.data.DeviceRegistry
import com.noop.data.GravityRow
import com.noop.data.HrRow
import com.noop.data.HrSample
import com.noop.data.PairedDeviceRow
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

/** The strap spent one night on the charger. The day after it was still worn, so it still has its Effort. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class DayWithoutNightTest {
    private val id = "my-whoop"
    private val day0 = 1_780_272_000L // a UTC midnight
    private val zone = java.util.TimeZone.getDefault().getOffset(day0 * 1000L) / 1000L
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())
    private val registry = DeviceRegistry(db.whoopDao(), object : DeviceRegistry.Transactor {
        override suspend fun <R> run(block: suspend () -> R): R = block()
    })

    @After fun close() = db.close()

    private fun at(day: Int, hour: Int) = day0 + day * 86_400L + hour * 3_600L - zone

    private suspend fun worn(from: Long, to: Long, asleep: Boolean) {
        val r = java.util.Random(from)
        var x = 0.1
        val ts = (from until to).toList()
        repo.insert(
            StreamBatch(
                hr = ts.map { HrRow(it, if (asleep) 52 + r.nextInt(3) else if (it / 3_600 % 4 == 0L) 112 else 74 + r.nextInt(4)) },
                gravity = ts.map { x = (x + r.nextGaussian() * if (asleep) 0.0005 else 0.1).coerceIn(-0.6, 0.6); GravityRow(it, x, 0.0, kotlin.math.sqrt(1 - x * x)) },
            ), id,
        )
    }

    @Test
    fun aWornDayAfterAMissedNightKeepsItsEffort() = runBlocking {
        db.whoopDao().upsertPairedDevice(
            PairedDeviceRow(id, "WHOOP", "4.0", null, sourceKind = "liveBLE", capabilities = "hr,hrv,sleep", status = "active", addedAt = 1, lastSeenAt = 1),
        )
        for (d in 0..3) {
            worn(at(d, 8), at(d, 22), asleep = false)
            if (d != 1) worn(at(d, 23), at(d + 1, 7), asleep = true)
        }
        IntelligenceEngine.analyzeRecent(
            repo, UserProfile(age = 30.0), importedDeviceId = id, nowSeconds = at(4, 9), ownerSource = RegistryDayOwnerSource(registry),
            useExperimentalSleepV2 = true, effortMethod = StrainScorer.Method.BANISTER,
        )
        val days: Map<String, DailyMetric> = repo.dailyMetrics("$id-noop", "0000", "9999").associateBy { it.day }
        fun row(d: Int) = days.getValue(java.time.LocalDate.ofEpochDay(day0 / 86_400 + d).toString())
        assertNotNull("the night before was slept", row(1).totalSleepMin)
        assertNull("this one was not recorded", row(2).totalSleepMin)
        assertNotNull(row(2).strain)
        assertNotNull(row(2).activeKcalEst)
        assertEquals("neither day carries the other's load", row(1).strain!!, row(2).strain!!, 3.0)
    }

    @Test
    fun aDayOfSpacedReadingsBurnsWhatAFullDayDoes() {
        val full = (0 until 86_400L).map { HrSample("s", it, if (it in 36_000L..39_600L) 150 else 65) }
        val spaced = full.filter { it.ts % 600 < 40 }
        fun kcal(hr: List<HrSample>) = Calories.estimateDayCalories(hr, UserProfile(age = 30.0), 187.0, 50.0, bridgeGaps = true)
        assertTrue("${kcal(full)} against ${kcal(spaced)}", kotlin.math.abs(kcal(spaced) / kcal(full) - 1) < 0.08)
    }
}

package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DailyMetric
import com.noop.data.GravityRow
import com.noop.data.HrRow
import com.noop.data.MetricSeriesRow
import com.noop.data.PairedDeviceRow
import com.noop.data.SleepSession
import com.noop.data.StreamBatch
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** The strap hands over what it recorded before the app existed. Those days are not the app's to show. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class BeforeTheAppTest {
    private val id = "my-whoop"
    private val own = "$id-noop"
    private val day0 = 1_780_272_000L
    private val zone = java.util.TimeZone.getDefault().getOffset(day0 * 1000L) / 1000L
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())

    @After fun close() = db.close()

    private fun midnight(i: Int) = day0 + i * 86_400L - zone
    private fun key(i: Int) = AnalyticsEngine.dayString(midnight(i), zone)

    private suspend fun installedAt(ts: Long) = db.whoopDao().upsertPairedDevice(
        PairedDeviceRow(id, "WHOOP", "4.0", null, null, "liveBLE", "hr,hrv,sleep", "active", ts, ts),
    )

    /** Heart rate and motion, a second at a time: still and slow, or up and about. */
    private suspend fun record(from: Long, to: Long, asleep: Boolean) = repo.insert(StreamBatch(
        hr = (from until to).map { HrRow(it, if (asleep) 50 + (it / 300 % 3).toInt() else 85 + (it / 60 % 7).toInt()) },
        gravity = (from until to).map { t ->
            val a = sin((t - day0) * 12.9898) * 43758.5453; val u = a - floor(a)
            val angle = if (asleep) 0.2 + (t / 5_400 % 4) * 0.3 else 0.6 + 0.1 * u
            GravityRow(t, sin(angle), cos(angle), 0.0, dynAccel = if (asleep) 0.005 else 0.3 + 0.15 * u)
        },
    ), id)

    /** Installed at noon of day 1. The strap still held the evening before and the night in between. */
    private suspend fun firstDays() {
        record(midnight(0) + 18 * 3_600, midnight(0) + 23 * 3_600, asleep = false)
        record(midnight(0) + 23 * 3_600, midnight(1) + 7 * 3_600, asleep = true)
        record(midnight(1) + 7 * 3_600, midnight(1) + 14 * 3_600, asleep = false)
    }

    private suspend fun pass() = IntelligenceEngine.analyzeRecent(
        repo, UserProfile(age = 30.0), importedDeviceId = id, nowSeconds = midnight(1) + 14 * 3_600L,
    )

    private suspend fun series(k: String) = repo.metricSeries(own, k, "0000", "9999").map { it.day }

    @Test
    fun withoutAStartEveryDayTheStrapHeldIsScored() = runBlocking {
        firstDays(); pass()
        assertEquals(listOf(key(0), key(1)), series("steps_est"))
        assertEquals(listOf(key(0), key(1)), repo.days(own).map { it.day })
    }

    @Test
    fun theDayBeforeTheAppIsLeftOutAndTheNightIntoItsFirstDayStays() = runBlocking {
        installedAt(midnight(1) + 12 * 3_600)
        firstDays()
        val out = pass()
        assertEquals(listOf(key(1)), series("steps_est"))
        assertEquals(listOf(key(1)), repo.days(own).map { it.day })
        assertEquals(listOf(key(1)), out.map { it.day })
        assertNotNull("the night that began before the app", repo.days(own).single().totalSleepMin)
        val night = repo.sleepSessionsForDevice(own, 0, midnight(3)).single()
        assertTrue(night.startTs < midnight(1))
        // Nothing the strap sent is thrown away.
        assertTrue(repo.hrSamplesForDevice(id, midnight(0), midnight(1) - 1, 100_000).size > 20_000)
    }

    @Test
    fun whatAnOlderVersionStoredIsCleared() = runBlocking {
        firstDays(); pass()
        assertTrue(key(0) in series("steps_est"))
        repo.upsertMetricSeries(listOf(MetricSeriesRow(own, key(-3), "stress_day", 1.0), MetricSeriesRow(own, key(-3), "fitness_age", 30.0)))
        installedAt(midnight(1) + 12 * 3_600)
        pass()
        assertEquals(listOf(key(1)), series("steps_est"))
        assertEquals(listOf(key(1)), repo.days(own).map { it.day })
        assertEquals(emptyList<String>(), series("stress_day"))
        // One figure a week, filed under the Saturday before.
        assertEquals(1, series("fitness_age").count { it == key(-3) })
    }

    @Test
    fun importedDaysAndNightsWrittenByHandStay() = runBlocking {
        repo.upsertDailyMetrics(listOf(DailyMetric(deviceId = id, day = key(-5), recovery = 70.0), DailyMetric(deviceId = own, day = key(-5), recovery = 70.0)))
        repo.upsertMetricSeries(listOf(MetricSeriesRow(own, key(-5), "sleep_performance", 80.0)))
        repo.upsertSleepSessions(listOf(
            SleepSession(deviceId = own, startTs = midnight(-2), endTs = midnight(-2) + 20_000, userEdited = true),
            SleepSession(deviceId = own, startTs = midnight(-1), endTs = midnight(-1) + 20_000),
        ))
        installedAt(midnight(1) + 12 * 3_600)
        firstDays(); pass()
        assertTrue(key(-5) in repo.days(id).map { it.day })
        assertTrue(key(-5) in repo.days(own).map { it.day } || key(-5) in repo.daysMerged(id).map { it.day })
        assertTrue(key(-5) in series("sleep_performance"))
        val nights = repo.sleepSessionsForDevice(own, 0, midnight(3)).map { it.startTs }
        assertTrue(midnight(-2) in nights)
        assertTrue(midnight(-1) !in nights)
    }

    @Test
    fun addingAStrapAgainDoesNotMoveTheStart() = runBlocking {
        installedAt(midnight(0) + 3_600)
        db.whoopDao().upsertPairedDevice(PairedDeviceRow("whoop-AA", "WHOOP", "4.0", null, null, "liveBLE", "hr", "paired", midnight(9), midnight(9)))
        assertEquals(key(0), BeforeTheApp.firstDay(repo, zone))
    }
}

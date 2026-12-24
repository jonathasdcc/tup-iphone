package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.AppleDaily
import com.noop.data.GravityRow
import com.noop.data.StreamBatch
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** The scoring pass turns a day of strap history into steps with no phone count anywhere. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class StrapStepsPassTest {
    private val id = "my-whoop"
    private val day0 = 1_780_272_000L
    private val zone = java.util.TimeZone.getDefault().getOffset(day0 * 1000L) / 1000L
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())

    @After fun close() = db.close()

    private fun midnight(i: Int) = day0 + i * 86_400L - zone

    /** Three hours from 09:00, the middle one spent walking. */
    private suspend fun walk(i: Int) {
        val start = midnight(i) + 9 * 3_600L
        repo.insert(StreamBatch(gravity = (0 until 10_800).map { t ->
            val a = sin(t * 12.9898) * 43758.5453; val u = a - floor(a)
            val walking = t / 3_600 == 1
            val angle = if (walking) 0.6 + 0.1 * u else 0.2 + 0.004 * u
            GravityRow(start + t, sin(angle), cos(angle), 0.0, dynAccel = if (walking) 0.3 + 0.15 * u else 0.01 + 0.005 * u)
        }), id)
    }

    private suspend fun pass(i: Int): Pair<Map<String, Double>, StepsEstimateEngine.Calibration?> {
        var cal: StepsEstimateEngine.Calibration? = null
        IntelligenceEngine.analyzeRecent(
            repo, UserProfile(age = 30.0), importedDeviceId = id, nowSeconds = midnight(i) + 20 * 3_600L,
            persistStepsCalibration = { cal = it },
        )
        return repo.metricSeries("$id-noop", "steps_est", "0000", "9999").associate { it.day to it.value } to cal
    }

    @Test
    fun stepsAppearWithoutAPhone() = runBlocking {
        walk(0); walk(1)
        val (steps, cal) = pass(1)
        assertEquals(2, steps.size)
        assertTrue("$steps", steps.values.all { it in 4_500.0..7_500.0 })
        assertEquals(1.0, cal!!.coefficient, 0.0)
    }

    @Test
    fun aPhoneCountKeepsItsDayAndTunesTheOthers() = runBlocking {
        for (i in 0..3) walk(i)
        val alone = pass(3).first.values.first()
        val days = (0..3).map { AnalyticsEngine.dayString(midnight(it), zone) }
        repo.upsertAppleDaily(days.take(3).map { AppleDaily("health-connect", it, steps = (alone * 1.2).toInt()) })
        val (steps, cal) = pass(3)
        assertEquals(1.2, cal!!.coefficient, 0.01)
        assertEquals(alone * 1.2, steps.getValue(days[3]), alone * 0.02)
    }
}

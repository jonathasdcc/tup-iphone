package com.noop.widget

import com.noop.NoopApplication
import com.noop.data.HrRow
import com.noop.data.MetricSeriesRow
import com.noop.data.StreamBatch
import com.noop.ui.stressCurveMean
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The stored figure of a day is the mean of the curve that day draws, and an imported one wins. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = NoopApplication::class)
class StressDailyTest {
    @Test
    fun aPastDayIsStoredAsItsOwnCurve() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as NoopApplication
        val repo = app.repository
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone).minusDays(1)
        val start = day.atStartOfDay(zone).toEpochSecond()
        repo.insert(StreamBatch(hr = (8 * 3_600L until 20 * 3_600L step 5).map { HrRow(start + it, if (it / 3_600 == 14L) 95 else 70) }), "my-whoop")

        // The store was made just now, so yesterday came off the strap from before the app.
        StressDaily.keep(repo, "my-whoop", personalBaseline = false)
        assertEquals(null, StressDaily.read(repo, "my-whoop")[day.toString()])

        val dao = com.noop.data.WhoopDatabase.get(app).whoopDao()
        dao.upsertPairedDevice(dao.pairedDevices().single().copy(addedAt = start))
        StressDaily.keep(repo, "my-whoop", personalBaseline = false)
        val curve = StressWidgetProducer.todayCurve(repo, "my-whoop", nowSeconds = start + 86_399)!!
        assertEquals(stressCurveMean(curve.points.map { it.level })!!, StressDaily.read(repo, "my-whoop").getValue(day.toString()), 1e-9)

        repo.upsertMetricSeries(listOf(MetricSeriesRow("my-whoop", day.toString(), "stress", 2.5)))
        assertEquals(2.5, StressDaily.read(repo, "my-whoop").getValue(day.toString()), 0.0)
    }
}

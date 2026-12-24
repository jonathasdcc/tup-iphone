package com.noop.widget

import com.noop.analytics.BeforeTheApp
import com.noop.data.MetricSeriesRow
import com.noop.data.WhoopRepository
import com.noop.ui.stressCurveMean
import java.time.LocalDate
import java.time.ZoneId

/**
 * One stress figure a day: the mean of that day's curve. It is what the card on Today, the Stress screen
 * and the widget show live, stored so the trend, the past days and the report say the same.
 */
internal object StressDaily {
    const val KEY = "stress_day"
    private const val DAYS_BACK = 14L

    /** The heart rate each day was last worked out from, so an unchanged day is not read again. */
    @Volatile private var seen: Map<String, Pair<Int, Long>> = emptyMap()

    /** Every day we have a figure for. A figure imported from elsewhere wins its day. */
    suspend fun read(repo: WhoopRepository, strapId: String): Map<String, Double> {
        fun List<MetricSeriesRow>.byDay() = associate { it.day to it.value.coerceIn(0.0, 3.0) }
        return repo.metricSeriesComputedUnion(strapId, KEY, "0000-01-01", "9999-12-31").byDay() +
            repo.metricSeries("my-whoop", "stress", "0000-01-01", "9999-12-31").byDay()
    }

    /** Stores the last two weeks' figures where the heart rate has moved since. */
    suspend fun keep(repo: WhoopRepository, strapId: String, personalBaseline: Boolean, zone: ZoneId = ZoneId.systemDefault()) {
        val now = System.currentTimeMillis() / 1000
        val today = LocalDate.now(zone)
        val rows = ArrayList<MetricSeriesRow>()
        val start = BeforeTheApp.start(repo, zone.rules.getOffset(java.time.Instant.ofEpochSecond(now)).totalSeconds.toLong())
        for (back in 0..DAYS_BACK) {
            val day = today.minusDays(back)
            if (start?.hides(day.toString()) == true) continue
            val end = minOf(now, day.plusDays(1).atStartOfDay(zone).toEpochSecond() - 1)
            val mark = repo.hrFingerprintWindow(strapId, day.atStartOfDay(zone).toEpochSecond(), end)
            val key = "$strapId|$personalBaseline|$day"
            if (mark.first == 0 || seen[key] == mark) continue
            val curve = StressWidgetProducer.todayCurve(repo, strapId, personalBaseline, end, zone) ?: continue
            stressCurveMean(curve.points.map { it.level })?.let {
                rows += MetricSeriesRow(repo.computedDeviceId(strapId), day.toString(), KEY, it)
            }
            seen = seen + (key to mark)
        }
        if (rows.isNotEmpty()) repo.upsertMetricSeries(rows)
    }
}

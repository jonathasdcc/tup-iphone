package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.MetricSeriesRow
import com.noop.data.SleepSession
import com.noop.data.WhoopRepository
import com.noop.protocol.MIN_PLAUSIBLE_UNIX
import java.time.LocalDate

/**
 * The strap hands over everything it still holds, which can reach back about two weeks before the app was
 * installed. Those days are often cut short, and nobody expects them, so nothing worked out from them is
 * shown. The recordings themselves stay: the night that led into the first day needs them, and so does the
 * usual level the scores are measured against.
 */
internal object BeforeTheApp {

    class Start(val day: String, val midnight: Long, private val imported: Set<String>) {
        /** A day somebody imported on purpose is theirs to see, however old. */
        fun hides(day: String): Boolean = day < this.day && day !in imported
    }

    /** The oldest device entry is written when the app creates its store, and travels with a backup. */
    suspend fun firstDay(repo: WhoopRepository, offsetSec: Long): String? =
        repo.pairedDevices().map { it.addedAt }.filter { it >= MIN_PLAUSIBLE_UNIX }.minOrNull()
            ?.let { AnalyticsEngine.dayString(it, offsetSec) }

    suspend fun start(repo: WhoopRepository, offsetSec: Long): Start? {
        val day = firstDay(repo, offsetSec) ?: return null
        return Start(day, LocalDate.parse(day).toEpochDay() * 86_400L - offsetSec, repo.importedDaysBefore(day))
    }

    /** Takes the earlier days out of what a pass is about to store, and out of what older versions stored. */
    suspend fun leaveOut(
        repo: WhoopRepository, offsetSec: Long, dailies: MutableList<DailyMetric>, metrics: MutableList<MetricSeriesRow>,
        nights: MutableList<SleepSession>, computed: MutableList<IntelligenceEngine.Computed>,
    ) {
        val start = start(repo, offsetSec) ?: return
        dailies.removeAll { start.hides(it.day) }
        metrics.removeAll { start.hides(it.day) }
        computed.removeAll { start.hides(it.day) }
        nights.removeAll { it.endTs < start.midnight }
        repo.clearComputedBefore(start.day, start.midnight)
    }
}

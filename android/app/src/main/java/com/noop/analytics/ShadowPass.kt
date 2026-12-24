package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.MetricSeriesRow
import com.noop.data.WhoopRepository
import kotlin.coroutines.cancellation.CancellationException

/** Stores what the two calculations on trial would have read ([ShadowScores]). Changes no shown score. */
internal object ShadowPass {

    /** Effort is only re-read for the newest days: each one costs a full day of heart rate. */
    private const val STRAIN_DAYS = 8

    /** Runs once [window] is stored, so it can only ever add to it. */
    suspend fun run(
        repo: WhoopRepository, window: IntelligencePersistence.ComputedWindow, scored: List<DayResult>,
        history: NightHistory, profile: UserProfile, maxHROverride: Double?, effortMethod: StrainScorer.Method,
        ownerByDay: Map<String, String>, tzOffsetSeconds: Long,
    ) {
        val computedId = window.deviceId
        val dailies = window.dailies
        val newestDay = history.newestDay
        try {
            val rows = ArrayList<MetricSeriesRow>()
            fun add(day: String, key: String, value: Double) = rows.add(MetricSeriesRow(computedId, day, key, value))

            for (d in dailies) recoveryLn(d, history.baselines)?.let { add(d.day, ShadowScores.KEY_RECOVERY_LN, it) }

            val fresh = scored.mapNotNull { r -> r.heldPeakBpm?.let { r.daily.day to it } }.toMap()
            for ((day, peak) in fresh) add(day, ShadowScores.KEY_PEAK, peak)

            // A maximum the person typed in already is their real one.
            if (maxHROverride == null && profile.age > 0) {
                val formula = StrainScorer.tanakaHRmax(profile.age)
                val from = Baselines.cutoffKey(newestDay, ShadowScores.peakWindowDays + STRAIN_DAYS)
                val peaks = repo.metricSeries(computedId, ShadowScores.KEY_PEAK, from, newestDay)
                    .associate { it.day to it.value } + fresh
                val done = repo.metricSeries(computedId, ShadowScores.KEY_MAX, from, newestDay).associate { it.day to it.value }
                for (d in dailies.sortedByDescending { it.day }.take(STRAIN_DAYS)) {
                    val since = Baselines.cutoffKey(d.day, ShadowScores.peakWindowDays)
                    val max = ShadowScores.learnedMax(peaks.filterKeys { it in since..d.day }.values.toList(), formula) ?: continue
                    if (d.day != newestDay && done[d.day] == max) continue
                    val owner = ownerByDay[d.day] ?: continue
                    val start = (Baselines.isoEpochDay(d.day) ?: continue) * 86_400L - tzOffsetSeconds
                    val strain = StrainScorer.strain(
                        hr = repo.hrSamplesForDevice(owner, start, start + 86_399L, StreamReadCap.HR),
                        maxHR = max,
                        restingHR = d.restingHr?.toDouble() ?: StrainScorer.defaultRestingHR,
                        method = effortMethod,
                        sex = profile.sex,
                        bridgeGaps = true,
                    ) ?: continue
                    add(d.day, ShadowScores.KEY_MAX, max)
                    add(d.day, ShadowScores.KEY_STRAIN, strain)
                }
            }
            if (rows.isNotEmpty()) repo.upsertMetricSeries(rows)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A trial must never cost the person their real scores.
        }
    }

    private fun recoveryLn(d: DailyMetric, baselines: DayBaselines): Double? {
        d.recovery ?: return null
        val base = baselines.forDay(d.day)
        return ShadowScores.lnHrvRecovery(
            hrv = d.avgHrv ?: return null, nights = baselines.hrvNightsFor(d.day),
            rhr = d.restingHr?.toDouble() ?: return null, rhrBaseline = base.restingHR,
            resp = d.respRateBpm, respBaseline = base.resp,
            sleepPerf = RestScorer.restFromDaily(d)?.let { it / 100.0 } ?: d.efficiency, skinTempDev = d.skinTempDevC,
        )
    }

    /** The last [days] days side by side, newest first, ready to copy. */
    suspend fun table(repo: WhoopRepository, activeStrapId: String, today: String, days: Int = 21): String {
        val from = Baselines.cutoffKey(today, days - 1)
        suspend fun series(key: String) =
            repo.metricSeriesComputedUnion(activeStrapId, key, from, today).associate { it.day to it.value }
        val ln = series(ShadowScores.KEY_RECOVERY_LN)
        val strain = series(ShadowScores.KEY_STRAIN)
        val peak = series(ShadowScores.KEY_PEAK)
        return ShadowScores.table(
            repo.computedDailyUnion(activeStrapId, from, today).sortedByDescending { it.day }.map {
                ShadowScores.Line(it.day, it.recovery, ln[it.day], it.strain, strain[it.day], peak[it.day])
            },
        )
    }
}

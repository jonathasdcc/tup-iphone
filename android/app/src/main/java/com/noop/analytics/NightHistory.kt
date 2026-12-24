package com.noop.analytics

import com.noop.data.DailyMetric
import com.noop.data.SleepSession
import com.noop.data.WhoopRepository

/** What the re-scoring pass knows about the nights around each day: the Charge baselines and the sleep habit. */
class NightHistory(val baselines: DayBaselines, val sleepNights: List<SleepContext.Night>, val newestDay: String) {

    /** Stamp the need and regularity this night's Rest is measured against; a day without sleep has none. */
    fun withSleepContext(daily: DailyMetric, profile: UserProfile): DailyMetric {
        if ((daily.totalSleepMin ?: 0.0) <= 0.0) return daily
        val context = SleepContext.forDay(daily.day, sleepNights, profile.age.toInt())
        return daily.copy(sleepNeedMin = context.needHours * 60.0, sleepRegularity = context.regularity)
    }

    companion object {
        /**
         * [scored] are this pass's nights, [imported] every vendor row. The oldest scored days also need the
         * nights before the scan window, which are read back as they were stored.
         */
        suspend fun load(
            repo: WhoopRepository, importedId: String, computedId: String,
            imported: List<DailyMetric>, scored: List<DayResult>, edited: List<SleepSession>,
            respSources: List<Pair<String, String>>, oldestDay: String, newestDay: String,
            nowSeconds: Long, tzOffsetSeconds: Long, hrvEpoch: Double, recoveryEpoch: Double,
        ): NightHistory {
            val own = repo.dailyMetrics(
                computedId, Baselines.cutoffKey(oldestDay, Baselines.steadyWindowDays), Baselines.cutoffKey(oldestDay, 1),
            ) + scored.map { it.daily.copy(skinTempC = it.nightlySkinTempC) }

            fun nights(
                cfg: MetricCfg, epoch: Double, vendor: List<DailyMetric> = imported,
                sources: List<Pair<String, String>> = emptyList(), value: (DailyMetric) -> Double?,
            ) = DayBaselines.Nights(vendor.map { it.day to value(it) }, own.map { it.day to value(it) }, cfg, epoch, sources)

            val baselines = DayBaselines(
                hrv = nights(Baselines.hrvCfg, hrvEpoch) { it.avgHrv },
                restingHR = nights(Baselines.restingHRCfg, recoveryEpoch) { it.restingHr?.toDouble() },
                resp = nights(Baselines.respCfg, recoveryEpoch, sources = respSources) { it.respRateBpm },
                // Imported rows carry a deviation, not the temperature itself.
                skinTemp = nights(Baselines.metricCfg.getValue("skin_temp"), recoveryEpoch, vendor = emptyList()) { it.skinTempC },
                newestDay = newestDay,
                since = BeforeTheApp.firstDay(repo, tzOffsetSeconds).orEmpty(),
            )

            val from = ((Baselines.isoEpochDay(oldestDay)?.toLong() ?: 0L) - SleepContext.windowDays - 1) * 86_400L - tzOffsetSeconds
            val stored = repo.sleepSessionsForDevice(importedId, from, nowSeconds, 4000) +
                repo.sleepSessionsForDevice(computedId, from, nowSeconds, 4000)
            // What this pass detected (not stored yet on a first sync) replaces the stored copy, and a night
            // the person corrected replaces both.
            val detected = scored.flatMap { it.sleepSessions }.map {
                SleepSession(deviceId = computedId, startTs = it.start, endTs = it.end, efficiency = it.efficiency)
            }
            val byDay = HashMap<String, SleepContext.Night>()
            for (source in listOf(SleepSessionDedup.dedupe(stored).kept, detected, edited)) {
                SleepContext.nights(source, tzOffsetSeconds).associateByTo(byDay) { it.day }
            }
            return NightHistory(baselines, byDay.values.sortedBy { it.day }, newestDay)
        }
    }
}

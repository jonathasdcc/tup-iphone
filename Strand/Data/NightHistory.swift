import Foundation
import StrandAnalytics
import WhoopStore

/// What the re-scoring pass knows about the nights around each day: the Charge baselines and the sleep habit
/// (Tup). Twin of the Kotlin `NightHistory`.
struct NightHistory {
    let baselines: DayBaselines
    let sleepNights: [SleepContext.Night]

    /// One night of this pass, not stored yet.
    struct Scored {
        let daily: DailyMetric
        let sleeps: [CachedSleepSession]
        let skinTempC: Double?
    }

    /// Stamp the need and regularity this night's Rest is measured against; a day without sleep has none.
    func withSleepContext(_ daily: DailyMetric, age: Int) -> DailyMetric {
        guard (daily.totalSleepMin ?? 0) > 0 else { return daily }
        let context = SleepContext.forDay(daily.day, nights: sleepNights, age: age)
        return daily.with(sleepNeedMin: context.needHours * 60.0, sleepRegularity: context.regularity)
    }

    /// `scored` are this pass's nights, `imported` every vendor row. The oldest scored days also need the
    /// nights before the scan window, which are read back as they were stored.
    static func load(store: WhoopStore, importedId: String, computedId: String,
                     imported: [DailyMetric], scored: [Scored], edited: [CachedSleepSession],
                     respSources: [(day: String, sourceId: String)], oldestDay: String, newestDay: String,
                     firstDay: String, now: Int, offsetSec: Int,
                     hrvEpoch: Double, recoveryEpoch: Double) async -> NightHistory {
        let before = (try? await store.dailyMetrics(
            deviceId: computedId,
            from: Baselines.cutoffKey(todayKey: oldestDay, carryDays: Baselines.steadyWindowDays),
            to: Baselines.cutoffKey(todayKey: oldestDay, carryDays: 1))) ?? []
        let own = before + scored.map {
            $0.daily.with(recovery: $0.daily.recovery, skinTempDevC: $0.daily.skinTempDevC, skinTempC: $0.skinTempC)
        }

        func nights(_ cfg: MetricCfg, epoch: Double, vendor: [DailyMetric],
                    sources: [(day: String, sourceId: String)] = [],
                    _ value: (DailyMetric) -> Double?) -> DayBaselines.Nights {
            DayBaselines.Nights(imported: vendor.map { (day: $0.day, value: value($0)) },
                                own: own.map { (day: $0.day, value: value($0)) },
                                cfg: cfg, epoch: epoch, sources: sources)
        }
        let baselines = DayBaselines(
            hrv: nights(Baselines.hrvCfg, epoch: hrvEpoch, vendor: imported) { $0.avgHrv },
            restingHR: nights(Baselines.restingHRCfg, epoch: recoveryEpoch, vendor: imported) { $0.restingHr.map(Double.init) },
            resp: nights(Baselines.respCfg, epoch: recoveryEpoch, vendor: imported, sources: respSources) { $0.respRateBpm },
            // Imported rows carry a deviation, not the temperature itself.
            skinTemp: nights(Baselines.metricCfg["skin_temp"]!, epoch: recoveryEpoch, vendor: []) { $0.skinTempC },
            newestDay: newestDay, since: firstDay)

        let from = AnalyticsEngine.dayStartUtcSeconds(oldestDay) - (SleepContext.windowDays + 1) * 86_400 - offsetSec
        var stored = (try? await store.sleepSessions(deviceId: importedId, from: from, to: now, limit: 4_000)) ?? []
        stored += (try? await store.sleepSessions(deviceId: computedId, from: from, to: now, limit: 4_000)) ?? []
        // What this pass detected replaces the stored copy, and a night the person corrected replaces both.
        var byDay: [String: SleepContext.Night] = [:]
        for source in [stored, scored.flatMap(\.sleeps), edited] {
            for night in SleepContext.nights(source, offsetSec: offsetSec) { byDay[night.day] = night }
        }
        return NightHistory(baselines: baselines, sleepNights: byDay.values.sorted { $0.day < $1.day })
    }
}

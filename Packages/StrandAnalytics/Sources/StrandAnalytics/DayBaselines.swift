import Foundation

/// The Charge baselines as they stood on the morning of ONE day (Tup). Twin of the Kotlin `DayBaselines`.
///
/// A day reads only the `Baselines.steadyWindowDays` days BEFORE it, through `Baselines.steady`, so its score
/// depends on nothing that happened later. The first nights use the shortest history that makes the HRV
/// baseline usable, which is also fixed once those nights exist. Recovery itself stays without a number until
/// `learned` reaches `Baselines.minNightsRecovery`.
///
/// Nights imported from another app never set the level a night is compared with once own nights exist.
public struct DayBaselines: Sendable {

    public typealias Night = (day: String, value: Double?)

    /// One metric's nights: `imported` and `own` as `(day, value)`. `epoch` is the manual recalibration
    /// (seconds, 0 = none). `sources` names the device behind each night when a change of device must restart
    /// the baseline (#459); empty when it must not.
    public struct Nights: Sendable {
        private let imported: [Night]
        private let own: [Night]
        let cfg: MetricCfg
        private let epoch: Double
        private let sources: [(day: String, sourceId: String)]

        public init(imported: [Night], own: [Night], cfg: MetricCfg, epoch: Double,
                    sources: [(day: String, sourceId: String)] = []) {
            self.imported = imported.sorted { $0.day < $1.day }
            self.own = own.sorted { $0.day < $1.day }
            self.cfg = cfg
            self.epoch = epoch
            self.sources = sources.sorted { $0.day < $1.day }
        }

        /// The nights `day` is scored against, `anchor` being the newest one allowed, and the cut applied.
        func historyFor(_ day: String, anchor: String) -> (history: ChargeBaselines.History, cut: Double) {
            let window = Baselines.steadyWindowDays
            let from = Baselines.cutoffKey(todayKey: anchor, carryDays: window - 1)
            let era = Baselines.deviceEraEpoch(sources.filter { $0.day >= from && $0.day <= anchor })
            let cut = max(epochFor(day), era)
            // The nights of another app are kept apart (`lent`).
            let history = ChargeBaselines.history(
                imported: [], own: own.filter { $0.day >= from && $0.day <= anchor }, anchorDay: anchor,
                cfg: cfg, baselineEpoch: cut, windowDays: window)
            return (history, cut)
        }

        func stateFor(_ day: String, anchor: String) -> BaselineState {
            let (history, cut) = historyFor(day, anchor: anchor)
            return Baselines.steady(history.values, cfg: cfg, dayKeys: history.dayKeys, baselineEpoch: cut,
                                    lent: lent(anchor: anchor, history: history, cut: cut))
        }

        /// Imported nights of the same window on days the strap did not measure itself.
        private func lent(anchor: String, history: ChargeBaselines.History, cut: Double) -> [Double] {
            var measured = Set<String>()
            for (key, value) in zip(history.dayKeys, history.values) where value != nil { measured.insert(key) }
            let from = Baselines.cutoffKey(todayKey: anchor, carryDays: Baselines.steadyWindowDays - 1)
            return imported.compactMap { night -> Double? in
                guard night.day >= from, night.day <= anchor, !measured.contains(night.day) else { return nil }
                guard Double(Baselines.isoEpochDay(night.day) ?? 0) * 86_400.0 >= cut else { return nil }
                return night.value
            }
        }

        /// A recalibration starts a new baseline from the next night on; days up to it keep theirs.
        private func epochFor(_ day: String) -> Double {
            if epoch <= 0 { return 0 }
            guard let start = Baselines.isoEpochDay(day) else { return epoch }
            return Double(start) * 86_400.0 < epoch ? 0 : epoch
        }
    }

    private let hrv: Nights
    private let restingHR: Nights
    private let resp: Nights
    private let skinTemp: Nights
    private let newestDay: String
    /// The first day with the app: what the strap held from before it is used, but does not count as learned.
    private let since: String

    public init(hrv: Nights, restingHR: Nights, resp: Nights, skinTemp: Nights, newestDay: String,
                since: String = "") {
        self.hrv = hrv
        self.restingHR = restingHR
        self.resp = resp
        self.skinTemp = skinTemp
        self.newestDay = newestDay
        self.since = since
    }

    /// The newest night `day` may be compared with: the one before it, or later while too few exist.
    private func anchorFor(_ day: String) -> String {
        var anchor = Baselines.cutoffKey(todayKey: day, carryDays: 1)
        while true {
            if hrv.stateFor(day, anchor: anchor).usable || anchor >= newestDay { return anchor }
            let next = Baselines.cutoffKey(todayKey: anchor, carryDays: -1)
            if next <= anchor { return anchor }   // unreadable key
            anchor = next
        }
    }

    /// Own nights with an HRV up to and including `day`, from the first day with the app on.
    public func learned(_ day: String) -> Int {
        hrvNights(day, anchor: day).filter { $0.day >= since }.count
    }

    public func forDay(_ day: String) -> AnalyticsEngine.ProfileBaselines {
        let anchor = anchorFor(day)
        let respState = resp.stateFor(day, anchor: anchor)
        let skinState = skinTemp.stateFor(day, anchor: anchor)
        return AnalyticsEngine.ProfileBaselines(
            hrv: hrv.stateFor(day, anchor: anchor),
            restingHR: restingHR.stateFor(day, anchor: anchor),
            // Both optional terms wait for a usable baseline: one noisy night must not move the score.
            resp: respState.usable ? respState : nil,
            skinTemp: skinState.usable ? skinState : nil,
            nights: learned(day))
    }

    /// The HRV nights behind `forDay`, oldest first.
    public func hrvNightsFor(_ day: String) -> [(day: String, ms: Double)] {
        hrvNights(day, anchor: anchorFor(day))
    }

    private func hrvNights(_ day: String, anchor: String) -> [(day: String, ms: Double)] {
        let (history, cut) = hrv.historyFor(day, anchor: anchor)
        var out: [(day: String, ms: Double)] = []
        for (key, value) in zip(history.dayKeys, history.values) {
            guard let value, value >= hrv.cfg.minVal, value <= hrv.cfg.maxVal,
                  Double(Baselines.isoEpochDay(key) ?? 0) * 86_400.0 >= cut else { continue }
            out.append((day: key, ms: value))
        }
        return out
    }
}

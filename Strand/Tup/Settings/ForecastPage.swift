import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// Tomorrow's Recovery: the forecast, what moves it, and the last days it starts from. Twin of Android's Forecast.kt.

/// The days with a Recovery the forecast starts from: recent ones only, and none while the last night
/// measured has no Recovery yet, so an import never stands in for a score still calibrating.
func forecastBase(_ days: [DailyMetric]) -> [DailyMetric] {
    guard let last = days.last else { return [] }
    if let night = days.last(where: { $0.avgHrv != nil }), night.recovery == nil { return [] }
    let from = DayKey.shift(last.day, -RecoveryForecaster.baselineWindow)
    return days.filter { $0.recovery != nil && $0.day >= from }
}

/// The forecast for sleeping `hours` tonight, or nil under 5 recent nights with a Recovery.
@MainActor func tomorrowForecast(_ days: [DailyMetric], hours: Double, effort: Bool = true) -> RecoveryForecast? {
    var now: Double?
    if effort, let last = days.last {
        // Today's Effort as Today shows it, when that is ahead of the stored one.
        let seen = TodayPages.shared.effort
        let live = seen.isToday && Repository.localDayKey(seen.day) == last.day ? seen.effort : nil
        now = StrainScorer.effectiveEffort(live: live, stored: last.strain)
    }
    return RecoveryForecaster.forecast(recentCharge: forecastBase(days).compactMap(\.recovery), recentEffort: days.compactMap(\.strain),
                                       todayEffort: now, plannedSleepHours: hours)
}

struct ForecastPage: View {
    @EnvironmentObject private var repo: Repository
    @State private var hours = 7
    @State private var guide = false

    var body: some View {
        let days = repo.days
        let base = forecastBase(days)
        SettingsFrame(T("tuup_aj_tomorrow")) {
            if let now = tomorrowForecast(days, hours: Double(hours)) {
                forecast(now, days)
            } else {
                SetCard {
                    Text(T("tuup_aj_tomorrow_wait")).nt(.headline)
                    Text(waiting(base.count)).nt(.subhead, Palette.textSecondary)
                }
            }
            if base.count > 1 { WeekBars(days: Array(base.suffix(7))) }
            SetGroup(nil, [SetRow(T("tuup_aj_f_how"), onTap: { guide = true }).row])
        }
        .sheet(isPresented: $guide) { NavigationStack { ScoringGuideView(onClose: { guide = false }) } }
    }

    private func waiting(_ have: Int) -> String {
        if let nights = RecoveryScorer.calibrationNights(baselines: repo.chargeBaselines, hasRecovery: have > 0) {
            return T("tuup_calibrating", nights, Baselines.minNightsRecovery)
        }
        return T("tuup_aj_f_have", "\(have)")
    }

    @ViewBuilder private func forecast(_ now: RecoveryForecast, _ days: [DailyMetric]) -> some View {
        SetCard {
            VStack(spacing: 14) {
                ScoreRing(value: now.charge, color: Palette.recoveryColor(now.charge))
                Text(T("tuup_aj_f_range", "\(whole(now.low))", "\(whole(now.high))")).nt(.body).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }.frame(maxWidth: .infinity).padding(.vertical, 8)
        }
        SetCard {
            Text(T("tuup_aj_f_if")).nt(.headline)
            TupSegments([6, 7, 8, 9], hours, label: { "\($0) h" }) { hours = $0 }
            Text(T("tuup_aj_f_tap")).nt(.footnote, Palette.textSecondary)
        }
        let effort = change(now, tomorrowForecast(days, hours: Double(hours), effort: false))
        let sleep = change(now, tomorrowForecast(days, hours: now.needHours))
        SetGroup(T("tuup_aj_f_weighs"), [
            SetRow(T("tuup_aj_f_effort"), T(effort < 0 ? "tuup_aj_f_above" : effort > 0 ? "tuup_aj_f_below" : "tuup_aj_f_same"), value: points(effort), valueColor: tint(effort)).row,
            SetRow(T("tuup_aj_f_sleep"), T("tuup_aj_f_sleep_n", "\(hours)", "\(whole(now.needHours))"), value: points(sleep), valueColor: tint(sleep)).row,
        ])
    }

    /// What `now` gains or loses against the same night without one of its parts.
    private func change(_ now: RecoveryForecast, _ without: RecoveryForecast?) -> Int { Int((now.charge - (without?.charge ?? now.charge)).rounded()) }
    private func points(_ n: Int) -> String { n > 0 ? T("tuup_aj_f_up", "\(n)") : n < 0 ? T("tuup_aj_f_down", "\(-n)") : T("ios_f_same") }
    private func tint(_ n: Int) -> Color { n > 0 ? Palette.chargeColor : n < 0 ? Palette.effortColor : Palette.textSecondary }
}

private struct ScoreRing: View {
    let value: Double
    let color: Color
    @State private var on = false
    var body: some View {
        ZStack {
            Circle().stroke(Palette.textPrimary.opacity(0.1), lineWidth: 15)
            Circle().trim(from: 0, to: on ? min(1, value / 100) : 0).stroke(color, style: StrokeStyle(lineWidth: 15, lineCap: .round)).rotationEffect(.degrees(-90))
            Text("\(whole(value))").nt(.number(46))
        }
        .padding(7.5).frame(width: 156, height: 156)
        .onAppear { if poseStill { on = true } else { withAnimation(.spring(duration: 0.7, bounce: 0.1)) { on = true } } }
        .accessibilityElement(children: .combine)
    }
}

private struct WeekBars: View {
    let days: [DailyMetric]
    private func date(_ key: String) -> Date {
        let p = key.split(separator: "-").compactMap { Int($0) }
        guard p.count == 3 else { return Date() }
        return Calendar.current.date(from: DateComponents(year: p[0], month: p[1], day: p[2], hour: 12)) ?? Date()
    }
    var body: some View {
        SetCard {
            Text(T("tuup_aj_f_week", "\(days.count)")).nt(.subhead, Palette.textSecondary)
            HStack(alignment: .bottom, spacing: 0) {
                ForEach(days, id: \.day) { d in
                    let score = d.recovery ?? 0
                    let day = date(d.day)
                    VStack(spacing: 6) {
                        Text("\(whole(score))").nt(.footnote)
                        RoundedRectangle(cornerRadius: 7).fill(Palette.recoveryColor(score)).frame(width: 24, height: max(4, score))
                        Text(dated("EEE", day).trimmingCharacters(in: CharacterSet(charactersIn: "."))).nt(.caption, Palette.textSecondary).lineLimit(1)
                    }
                    .frame(maxWidth: .infinity).accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(dayWord(sec: Int(day.timeIntervalSince1970))), \(whole(score))")
                }
            }
        }
    }
}

// MARK: - Power saving

/// What the strap may skip to last longer, and from which charge.
struct PowerSavingPage: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage(PuffinExperiment.powerSavingKey) private var on = false
    @AppStorage(PuffinExperiment.powerSavingBatteryPctKey) private var from = 20
    /// Stored the other way round, so that a phone that never chose rests it.
    @AppStorage(PuffinExperiment.pauseHrvDisabledKey) private var keepsHrv = false
    @AppStorage(PuffinExperiment.lowRefreshKey) private var less = false

    var body: some View {
        SettingsFrame(T("tuup_aj_ps_title")) {
            SetGroup(nil, [
                SetSwitch(T("tuup_aj_ps_on"), T("tuup_aj_ps_on_n"), on: on) { on = $0; model.applyPowerSaving() }.row,
                on ? SetChoice(T("tuup_aj_ps_from"), nil, [10, 15, 20, 25, 30, 35], from, label: { "\($0)%" }) { from = $0; model.applyPowerSaving() }.row : nil,
            ])
            if on {
                SetGroup(nil, [
                    SetSwitch(T("tuup_aj_ps_hrv"), T("ios_ps_hrv_n"), on: !keepsHrv) { keepsHrv = !$0; model.applyPowerSaving() }.row,
                    SetSwitch(T("tuup_aj_ps_less"), T("tuup_aj_ps_less_n"), on: less) { less = $0; model.applyPowerSaving() }.row,
                ])
            }
            SetNote(T("tuup_aj_ps_note"))
        }
    }
}

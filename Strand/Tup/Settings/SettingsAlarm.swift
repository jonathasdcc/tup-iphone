import StrandAnalytics
import StrandDesign
import SwiftUI
import UserNotifications

// The alarm, and everything the phone and the strap may tell. Twin of the Android file SettingsAlarm.kt.

/// Calendar's day numbers, Monday first.
private let weekOrder = [2, 3, 4, 5, 6, 7, 1]
private func dayName(_ n: Int) -> String {
    var cal = Calendar.current
    cal.locale = AppLanguage.activeLocale
    return cal.standaloneWeekdaySymbols[n - 1].upperFirst
}
/// An empty set means every day.
private func rings(_ n: Int, _ days: Set<Int>) -> Bool { days.isEmpty || days.contains(n) }

/// Asks once, and says whether the phone may show notices.
@MainActor func askNotices() async -> Bool {
    let center = UNUserNotificationCenter.current()
    if await center.notificationSettings().authorizationStatus == .notDetermined { _ = try? await center.requestAuthorization(options: [.alert, .sound]) }
    return await center.notificationSettings().authorizationStatus == .authorized
}

@MainActor func openPhoneSettings() {
    if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
}

/// A time to choose on a wheel, with Cancel and Save.
struct TimeSheet: View {
    let title: String
    let onPick: (Int) -> Void
    @State private var date: Date
    @Environment(\.dismiss) private var dismiss
    init(_ title: String, _ minutes: Int, onPick: @escaping (Int) -> Void) {
        self.title = title; self.onPick = onPick
        _date = State(initialValue: Calendar.current.startOfDay(for: Date()).addingTimeInterval(TimeInterval(minutes * 60)))
    }
    var body: some View {
        VStack(spacing: 12) {
            Text(title).nt(.title2).padding(.top, 22)
            DatePicker("", selection: $date, displayedComponents: .hourAndMinute).datePickerStyle(.wheel).labelsHidden()
            HStack(spacing: 10) {
                TButton(T("tuup_aj_cancel"), nil, Palette.textPrimary) { dismiss() }
                TButton(main: T("tuup_aj_s_save")) {
                    let c = Calendar.current.dateComponents([.hour, .minute], from: date)
                    onPick((c.hour ?? 0) * 60 + (c.minute ?? 0))
                    dismiss()
                }
            }
        }
        .padding(.horizontal, 20).frame(maxWidth: .infinity).presentationDetents([.height(360)]).presentationBackground(Palette.surfaceOverlay)
    }
}

/// A small time that opens the clock to change it.
struct TimeChip: View {
    let minutes: Int
    let name: String
    let onPick: (Int) -> Void
    @State private var open = false
    var body: some View {
        Button { open = true } label: {
            Text(minutesClock(minutes)).nt(.number(15), Palette.accent).padding(.horizontal, 14).padding(.vertical, 10)
                .background(Capsule().fill(Palette.surfaceInset)).overlay(Capsule().strokeBorder(Palette.hairline)).contentShape(Capsule())
        }.buttonStyle(.plain).accessibilityLabel("\(name), \(minutesClock(minutes))")
            .sheet(isPresented: $open) { TimeSheet(name, minutes, onPick: onPick) }
    }
}

struct AlarmPage: View {
    @EnvironmentObject private var model: AppModel
    var body: some View { AlarmBody(behavior: model.behavior) }
}

private struct AlarmBody: View {
    @ObservedObject var behavior: BehaviorStore
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @Environment(\.tupOpen) private var open
    @AppStorage("wake.phoneToo") private var phone = true
    @AppStorage("wake.lightSleep") private var light = true
    @AppStorage("windDown.enabled") private var evening = false
    @State private var picking = false
    @State private var blocked = false
    @State private var own = 0

    var body: some View {
        let on = behavior.smartAlarmEnabled
        SetCard {
            SetSwitch(T("tuup_aj_al_wake"), T("tuup_aj_al_wake_n"), on: on) { behavior.smartAlarmEnabled = $0; model.applySmartAlarm() }
            Button { picking = true } label: {
                Text(minutesClock(behavior.smartAlarmMinutes)).nt(.number(68), on ? Palette.textPrimary : Palette.textTertiary).frame(maxWidth: .infinity).contentShape(Rectangle())
            }.buttonStyle(TupPress()).accessibilityLabel(T("tuup_aj_al_change", minutesClock(behavior.smartAlarmMinutes)))
            week
            TimelineView(.everyMinute) { _ in
                if let next = WakePlan.shared.next(1, behavior).first { Text(until(next)).nt(.subhead, Palette.textSecondary).frame(maxWidth: .infinity) }
            }
        }
        .sheet(isPresented: $picking) { TimeSheet(T("tuup_aj_al_time"), behavior.smartAlarmMinutes) { behavior.smartAlarmMinutes = $0; model.applySmartAlarm() } }
        .onAppear { own = WindDownNudge.perDayWakeOverrides.count }
        if on && !live.connected { SetNote(T("ios_al_sync")) }
        SetGroup(nil, [SetSwitch(T("tuup_aj_al_light"), T("tuup_aj_al_light_n"), on: light, enabled: on) { light = $0 }.row])
        SetGroup(nil, [
            SetSwitch(T("tuup_aj_al_phone"), T("tuup_aj_al_phone_n"), on: phone, enabled: on) { phone = $0; model.applySmartAlarm() }.row,
            SetRow(SettingsPage.alarmDays.title, value: own == 0 ? T("tuup_aj_no") : T("tuup_aj_al_days_n", "\(own)"), onTap: { open(.settings(.alarmDays)) }).row,
        ])
        if phone { SetNote(T(Self.realAlarm ? "ios_al_real" : "ios_al_notice")) }
        SetGroup(nil, [SetSwitch(T("tuup_aj_al_bed"), T("tuup_aj_al_bed_n"), on: evening) { want in
            WindDownNudge.setWakeMinutes(behavior.smartAlarmMinutes)
            WindDownNudge.setEnabled(want) { outcome in if case .denied = outcome { blocked = true } }
        }.row])
        .alert(T("tuup_aj_av_off"), isPresented: $blocked) {
            Button(T("tuup_aj_cancel"), role: .cancel) {}
            Button(T("tuup_aj_s_allow")) { openPhoneSettings() }
        } message: { Text(T("tuup_aj_av_off_n")) }
        if live.whoop5Variant != nil { SetNote(T("tuup_aj_al_five")) }
    }
    private static var realAlarm: Bool { if #available(iOS 26.0, *) { return true } else { return false } }

    private var week: some View {
        HStack(spacing: 5) {
            ForEach(weekOrder, id: \.self) { n in
                let on = rings(n, behavior.smartAlarmWeekdays)
                Button { toggle(n) } label: {
                    Text(String(dayName(n).prefix(1))).nt(.headline, on ? Palette.surfaceBase : Palette.textSecondary).frame(maxWidth: .infinity).frame(height: 44)
                        .background(Capsule().fill(on ? Palette.accent : Palette.surfaceInset)).contentShape(Capsule())
                }.buttonStyle(TupPress()).accessibilityLabel(dayName(n)).accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
    /// All seven, and none, are both kept as the empty set: every day.
    private func toggle(_ n: Int) {
        var next = behavior.smartAlarmWeekdays.isEmpty ? Set(weekOrder) : behavior.smartAlarmWeekdays
        if next.contains(n) { next.remove(n) } else { next.insert(n) }
        behavior.smartAlarmWeekdays = next.count == 7 ? [] : next
        model.applySmartAlarm()
    }
    /// "Rings in 7 h 20 min".
    private func until(_ d: Date) -> String {
        let min = max(1, Int(d.timeIntervalSinceNow / 60))
        let text = min < 60 ? "\(min) min" : min < 1440 ? "\(min / 60) h" + (min % 60 > 0 ? " \(min % 60) min" : "") : T("tuup_aj_al_in_days", "\(min / 1440)", "\(min % 1440 / 60)")
        return T("tuup_aj_al_in", text)
    }
}

/// Seven days, each with the common time until it gets its own.
struct AlarmDaysPage: View {
    @EnvironmentObject private var model: AppModel
    @State private var own = WindDownNudge.perDayWakeOverrides
    @State private var picking: Picked?
    private struct Picked: Identifiable { let id: Int }
    private func set(_ day: Int, _ minutes: Int?) {
        WindDownNudge.setWakeOverride(weekday: day, minutes: minutes)
        own = WindDownNudge.perDayWakeOverrides
        model.applySmartAlarm()
    }
    var body: some View {
        let at = model.behavior.smartAlarmMinutes
        SetNote(T("tuup_aj_al_days_note", minutesClock(at)))
        SetGroup(nil, weekOrder.map { n in
            let on = rings(n, model.behavior.smartAlarmWeekdays)
            return SetRow(dayName(n), value: on ? minutesClock(own[n] ?? at) : T("tuup_aj_al_silent"), valueColor: on && own[n] != nil ? Palette.accent : Palette.textSecondary,
                          onTap: on ? { picking = Picked(id: n) } : nil).row
        })
        .sheet(item: $picking) { p in TimeSheet(dayName(p.id), own[p.id] ?? at) { set(p.id, $0 == at ? nil : $0) } }
        if !own.isEmpty { TButton(T("tuup_aj_al_same"), nil, Palette.textPrimary) { for n in own.keys { set(n, nil) } } }
    }
}

// MARK: - Notices and vibration

@MainActor enum Alerts {
    static let masterKey = "notif.masterEnabled"
    /// How many of the notices are on, for the list outside.
    static func count(_ b: BehaviorStore, sitting: Bool) -> Int {
        [Reports.morning, Reports.workout, b.strainTargetNudge, b.illnessWatch, b.batteryAlerts, sitting, HapticPrefs.enabled(HapticPrefs.workout), b.stressAutoNudge,
         UserDefaults.standard.object(forKey: PuffinExperiment.journalReminderKey) as? Bool ?? true].filter { $0 }.count
    }
}

/// A switch over a stored choice.
struct PrefSwitch: View {
    let title: String
    let sub: String?
    let onChange: (Bool) -> Void
    @AppStorage private var on: Bool
    init(_ title: String, _ sub: String? = nil, _ key: String, _ start: Bool, onChange: @escaping (Bool) -> Void = { _ in }) {
        self.title = title; self.sub = sub; self.onChange = onChange
        _on = AppStorage(wrappedValue: start, key)
    }
    var body: some View { SetSwitch(title, sub, on: on) { on = $0; onChange($0) } }
}

struct AlertsPage: View {
    @EnvironmentObject private var model: AppModel
    var body: some View { AlertsBody(behavior: model.behavior) }
}

private struct AlertsBody: View {
    @ObservedObject var behavior: BehaviorStore
    @EnvironmentObject private var model: AppModel
    @Environment(\.tupOpen) private var open
    @Environment(\.scenePhase) private var phase
    @StateObject private var sitting = InactivityPrefs()
    @State private var allowed = true
    private func check() async {
        let state = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        allowed = state == .authorized || state == .notDetermined
    }
    /// Turning a notice on asks the phone for permission once.
    private func ask(_ on: Bool) { if on { Task { _ = await askNotices(); await check() } } }

    var body: some View {
        if !allowed {
            SetGroup(nil, [SetRow(T("tuup_aj_av_off"), T("tuup_aj_av_off_n"), value: T("tuup_aj_s_allow"), valueColor: Palette.statusWarning, icon: "TupWarn", tint: Palette.statusWarning, onTap: { openPhoneSettings() }).row])
        }
        SetGroup(T("tuup_aj_av_phone"), [
            PrefSwitch(T("tuup_aj_av_morning"), T("tuup_aj_av_morning_n"), Reports.morningKey, true) { ask($0) }.row,
            PrefSwitch(T("tuup_aj_av_workout"), T("tuup_aj_av_workout_n"), Reports.workoutKey, false) { if $0 { Reports.forgetWorkouts() }; ask($0) }.row,
            SetSwitch(T("tuup_aj_av_goal"), T("tuup_aj_av_goal_n"), on: behavior.strainTargetNudge) { behavior.strainTargetNudge = $0; ask($0); if $0 { model.evaluateStrainTarget() } }.row,
            SetSwitch(T("tuup_aj_a_ill"), T("tuup_aj_av_ill_n"), on: behavior.illnessWatch) { behavior.illnessWatch = $0; ask($0); model.reevaluateIllness() }.row,
            SetSwitch(T("tuup_aj_av_batt"), T("tuup_aj_av_batt_n"), on: behavior.batteryAlerts) { behavior.batteryAlerts = $0; behavior.batteryPredictiveAlerts = $0; ask($0) }.row,
        ])
        .task(id: phase) { await check() }
        SetGroup(T("tuup_aj_av_strap"), [
            SetSwitch(SettingsPage.sitting.title, T("tuup_aj_av_sit_n", "\(sitting.thresholdMinutes)"), on: sitting.enabled) { on in
                sitting.enabled = on
                if on { UserDefaults.standard.set(true, forKey: Alerts.masterKey) }
            }.row,
            SetRow(T("tuup_aj_av_sit_more"), value: sitting.activeHoursEnabled ? "\(minutesClock(sitting.activeStartMinutes)) \u{2013} \(minutesClock(sitting.activeEndMinutes))" : T("tuup_aj_av_all_day"), onTap: { open(.settings(.sitting)) }).row,
            PrefSwitch(T("tuup_aj_av_train"), T("tuup_aj_av_train_n"), HapticPrefs.workout, true) { on in HapticPrefs.setEnabled(HapticPrefs.liveSession, on); behavior.zoneCoaching = on }.row,
            SetSwitch(T("tuup_aj_av_stress"), T("tuup_aj_av_stress_n"), on: behavior.stressAutoNudge) { behavior.stressCheckIn = $0; behavior.stressAutoNudge = $0 }.row,
            PrefSwitch(T("tuup_aj_av_breath"), T("tuup_aj_av_breath_n"), HapticPrefs.breathing, true).row,
            PrefSwitch(T("tuup_aj_av_inter"), T("tuup_aj_av_inter_n"), HapticPrefs.intervals, true).row,
        ])
        SetGroup(T("tuup_aj_av_open"), [PrefSwitch(T("tuup_aj_av_ask"), T("tuup_aj_av_ask_n"), PuffinExperiment.journalReminderKey, true).row])
    }
}

struct SittingPage: View {
    @StateObject private var p = InactivityPrefs()
    private func clamp(_ v: Int, _ r: ClosedRange<Int>) -> Int { min(max(v, r.lowerBound), r.upperBound) }
    var body: some View {
        SetGroup(nil, [
            setStep(T("tuup_aj_sit_after"), T("tuup_aj_sit_after_n"), "\(p.thresholdMinutes)", "min", less: { p.thresholdMinutes = clamp(p.thresholdMinutes - 15, 15...120) }, more: { p.thresholdMinutes = clamp(p.thresholdMinutes + 15, 15...120) }).row,
            setStep(T("tuup_aj_sit_again"), T("tuup_aj_sit_again_n"), "\(p.reNudgeMinutes)", "min", less: { p.reNudgeMinutes = clamp(p.reNudgeMinutes - 15, 15...120) }, more: { p.reNudgeMinutes = clamp(p.reNudgeMinutes + 15, 15...120) }).row,
            setStep(T("tuup_aj_sit_buzz"), nil, "\(p.buzzLoops)", less: { p.buzzLoops = clamp(p.buzzLoops - 1, 1...4) }, more: { p.buzzLoops = clamp(p.buzzLoops + 1, 1...4) }).row,
        ])
        SetGroup(nil, [
            SetSwitch(T("tuup_aj_sit_hours"), on: p.activeHoursEnabled) { p.activeHoursEnabled = $0 }.row,
            p.activeHoursEnabled ? SetRow(T("tuup_aj_sit_from"), trailing: { TimeChip(minutes: p.activeStartMinutes, name: T("tuup_aj_sit_from")) { p.activeStartMinutes = $0 } }).row : nil,
            p.activeHoursEnabled ? SetRow(T("tuup_aj_sit_to"), trailing: { TimeChip(minutes: p.activeEndMinutes, name: T("tuup_aj_sit_to")) { p.activeEndMinutes = $0 } }).row : nil,
        ])
    }
}

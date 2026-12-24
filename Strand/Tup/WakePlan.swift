import Combine
import Foundation
import StrandAnalytics
import SwiftUI
import UserNotifications
#if canImport(AlarmKit)
import AlarmKit
#endif

// The one alarm. The strap's own alarm at the chosen time is the alarm. Around it there are two extras: the phone rings a
// few minutes later, and in the last half hour the strap buzzes at once if the heart has already risen from its floor.
// Neither extra ever touches the time that was chosen. Twin of the Android file alarm/WakePlan.kt.

@MainActor final class WakePlan {
    static let shared = WakePlan()
    static let phoneDelayMin = 5
    static let earlyMin = 30
    private static let doneKey = "wake.doneFor"
    private static let earlyKey = "wake.earlyFor"
    private static let upKey = "wake.upFor"

    private weak var app: AppModel?
    private var watches = Set<AnyCancellable>()
    private var lastLook = Date.distantPast
    private var lastAsk = Date.distantPast
    private var looking = false

    private static func flag(_ key: String) -> Bool { UserDefaults.standard.object(forKey: key) as? Bool ?? true }
    static var phoneToo: Bool {
        get { flag("wake.phoneToo") }
        set { UserDefaults.standard.set(newValue, forKey: "wake.phoneToo") }
    }
    static var lightSleep: Bool {
        get { flag("wake.lightSleep") }
        set { UserDefaults.standard.set(newValue, forKey: "wake.lightSleep") }
    }

    func attach(_ app: AppModel) {
        self.app = app
        // Whatever the strap sends wakes the app up for a moment, and that is when it can look.
        app.live.$lastSyncedAt.sink { [weak self] _ in Task { @MainActor in await self?.look() } }.store(in: &watches)
        app.live.$heartRate.sink { [weak self] _ in Task { @MainActor in await self?.look() } }.store(in: &watches)
    }

    /// The next times the strap buzzes, the soonest first. A morning already over is skipped.
    func next(_ count: Int, _ b: BehaviorStore, now: Date = Date()) -> [Date] {
        coming(count, b, from: now, without: UserDefaults.standard.double(forKey: Self.doneKey))
    }
    private func coming(_ count: Int, _ b: BehaviorStore, from: Date, without: Double) -> [Date] {
        guard b.smartAlarmEnabled else { return [] }
        var out: [Date] = []
        var from = from
        while out.count < count, let d = AppModel.nextSmartAlarmDate(minutes: b.smartAlarmMinutes, weekdays: b.smartAlarmWeekdays, overrides: WindDownNudge.perDayWakeOverrides, from: from) {
            if d.timeIntervalSince1970 != without { out.append(d) }
            from = d.addingTimeInterval(1)
        }
        return out
    }

    /// Sets the phone to ring after each of the coming alarms, or takes it off. The one that just buzzed on the strap still
    /// counts, until the app is opened.
    func followOnPhone(_ b: BehaviorStore) {
        if WindDownNudge.wakeMinutes != b.smartAlarmMinutes { WindDownNudge.setWakeMinutes(b.smartAlarmMinutes) }
        let delay = TimeInterval(Self.phoneDelayMin * 60)
        let up = UserDefaults.standard.double(forKey: Self.upKey)
        PhoneAlarm.set(Self.phoneToo ? coming(7, b, from: Date().addingTimeInterval(-delay), without: up).map { $0.addingTimeInterval(delay) } : [])
    }

    /// Whoever opens the app after the strap buzzed is up: the phone need not ring as well.
    func onAppOpened() {
        guard let b = app?.behavior else { return }
        let now = Date()
        let from = now.addingTimeInterval(TimeInterval(-Self.phoneDelayMin * 60))
        guard let wake = coming(1, b, from: from, without: 0).first else { return }
        let buzzed = wake <= now || UserDefaults.standard.double(forKey: Self.doneKey) == wake.timeIntervalSince1970
        if buzzed { UserDefaults.standard.set(wake.timeIntervalSince1970, forKey: Self.upKey) }
    }

    /// Inside the last minutes before the alarm: buzz now if the body is already on its way up. Once a morning.
    private func look() async {
        guard let app, Self.lightSleep, !looking, Date().timeIntervalSince(lastLook) > 55, let wake = next(1, app.behavior).first else { return }
        let left = wake.timeIntervalSinceNow
        let stamp = wake.timeIntervalSince1970
        // The last three minutes belong to the alarm itself.
        guard left >= 180, left <= Double(Self.earlyMin * 60), UserDefaults.standard.double(forKey: Self.earlyKey) != stamp else { return }
        looking = true
        defer { looking = false }
        lastLook = Date()
        let now = Int(Date().timeIntervalSince1970)
        let heart = await app.repo.hrSamples(from: now - WakeStir.lookBackSec, to: now, limit: 20_000)
        guard app.live.connected, WakeStir.stirring(heart.map { (ts: $0.ts, bpm: $0.bpm) }, now: now) else {
            // The readings come in batches; near the alarm they are asked for more often.
            if Date().timeIntervalSince(lastAsk) > 600 { lastAsk = Date(); app.ble.syncNow() }
            return
        }
        app.live.append(log: "Alarm: light sleep \(Int(left / 60)) min before the time, buzzing now")
        UserDefaults.standard.set(stamp, forKey: Self.earlyKey)
        for _ in 0..<3 {
            app.buzzStrapOnce()
            try? await Task.sleep(for: .seconds(3.5))
        }
        // With the phone behind it, the strap is done for today; without it, the strap's own alarm stays on.
        guard Self.phoneToo, await PhoneAlarm.allowed() else { return }
        UserDefaults.standard.set(stamp, forKey: Self.doneKey)
        app.applySmartAlarm()
    }
}

/// The phone's own alarm. From iOS 26 on it is a real alarm, that rings with the phone on silent; before that iOS only lets an
/// app send notices, so three go out, half a minute apart.
@MainActor enum PhoneAlarm {
    private static let ids = (0..<8).flatMap { i in (0..<3).map { "tup-phone-alarm-\(i)-\($0)" } }
    private static var planned: [Date]?
    private static var last: Task<Void, Never>?

    static func set(_ times: [Date]) {
        guard times != planned else { return }
        planned = times
        let before = last
        // One after the other, so two changes in a row never leave both alarms behind.
        last = Task { @MainActor in
            await before?.value
            AppModel.cancelSmartAlarmBackupNotification()
            UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ids)
            #if canImport(AlarmKit)
            if #available(iOS 26.0, *), await RealAlarm.set(times) { return }
            #endif
            await notices(times)
        }
    }

    static func allowed() async -> Bool {
        #if canImport(AlarmKit)
        if #available(iOS 26.0, *), RealAlarm.allowed { return true }
        #endif
        return await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .authorized
    }

    private static func notices(_ times: [Date]) async {
        let center = UNUserNotificationCenter.current()
        guard !times.isEmpty, (try? await center.requestAuthorization(options: [.alert, .sound])) == true else { return }
        for (i, t) in times.prefix(8).enumerated() {
            for n in 0..<3 {
                let content = UNMutableNotificationContent()
                content.title = T("tuup_aj_n_good_morning")
                content.body = T("tuup_aj_n_wake")
                content.sound = .default
                content.interruptionLevel = .timeSensitive
                let at = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: t.addingTimeInterval(Double(n) * 30))
                try? await center.add(UNNotificationRequest(identifier: "tup-phone-alarm-\(i)-\(n)", content: content, trigger: UNCalendarNotificationTrigger(dateMatching: at, repeats: false)))
            }
        }
    }
}

#if canImport(AlarmKit)
@available(iOS 26.0, *)
private struct WakeMetadata: AlarmMetadata {}

@available(iOS 26.0, *)
@MainActor private enum RealAlarm {
    static var allowed: Bool { AlarmManager.shared.authorizationState == .authorized }

    /// False when iOS was told not to let the app ring.
    static func set(_ times: [Date]) async -> Bool {
        let manager = AlarmManager.shared
        for a in (try? manager.alarms) ?? [] { try? manager.cancel(id: a.id) }
        guard !times.isEmpty else { return true }
        var state = manager.authorizationState
        if state == .notDetermined { state = (try? await manager.requestAuthorization()) ?? .denied }
        guard state == .authorized else { return false }
        let stop = AlarmButton(text: LocalizedStringResource(stringLiteral: T("tuup_aj_n_stop")), textColor: .white, systemImageName: "stop.fill")
        let alert = AlarmPresentation.Alert(title: LocalizedStringResource(stringLiteral: T("tuup_aj_n_wake")), stopButton: stop)
        let look = AlarmAttributes<WakeMetadata>(presentation: AlarmPresentation(alert: alert), tintColor: Palette.chargeColor)
        for t in times {
            let plan = AlarmManager.AlarmConfiguration<WakeMetadata>(countdownDuration: nil, schedule: .fixed(t), attributes: look)
            do { _ = try await manager.schedule(id: UUID(), configuration: plan) } catch { return false }
        }
        return true
    }
}
#endif

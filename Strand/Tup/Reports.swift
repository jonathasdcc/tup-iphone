import Foundation
import StrandAnalytics
import UserNotifications
import WhoopStore

/// The two summaries the phone gives: the night, once its scores are out, and a workout that was just recorded.
/// Each one remembers what it already said, so being asked twice never repeats a notice.
/// Twin of the Android file ScheduledReportNotifier.kt.
@MainActor enum Reports {
    static let morningKey = "report.morning.enabled"
    static let workoutKey = "report.workout.enabled"
    private static let morningDayKey = "report.morning.lastDay"
    private static let workoutTsKey = "report.workout.lastTs"
    /// A night saved at 00:40 waits for the morning.
    private static let earliestMinute = 5 * 60

    static var morning: Bool { UserDefaults.standard.object(forKey: morningKey) as? Bool ?? true }
    static var workout: Bool { UserDefaults.standard.bool(forKey: workoutKey) }

    /// Workouts from before the switch was turned on are old news.
    static func forgetWorkouts() { UserDefaults.standard.set(Int(Date().timeIntervalSince1970), forKey: workoutTsKey) }

    /// Called each time a day changes.
    static func check(_ repo: Repository) {
        if morning { night(repo) }
        if workout { Task { await lastWorkout(repo) } }
    }

    private static func night(_ repo: Repository) {
        guard let row = repo.today, row.totalSleepMin != nil else { return }
        let defaults = UserDefaults.standard
        let clock = Calendar.current.dateComponents([.hour, .minute], from: Date())
        guard (clock.hour ?? 0) * 60 + (clock.minute ?? 0) >= earliestMinute, defaults.string(forKey: morningDayKey) != row.day else { return }
        var parts: [String] = []
        if let r = row.recovery { parts.append("\(T("tuup_aj_n_recovery")) \(whole(r))%") }
        if let s = AnalyticsEngine.Rest.composite(daily: row) { parts.append("\(T("tuup_aj_n_sleep")) \(whole(s))%") }
        guard !parts.isEmpty else { return }
        // Kept by the night, not by the calendar: midnight must not repeat last night's summary.
        send("report-morning", T("tuup_aj_n_morning"), parts.joined(separator: " \u{b7} ")) { defaults.set(row.day, forKey: morningDayKey) }
    }

    private static func lastWorkout(_ repo: Repository) async {
        let now = Int(Date().timeIntervalSince1970)
        let defaults = UserDefaults.standard
        guard let row = await repo.workoutRows(days: 2).max(by: { $0.startTs < $1.startTs }), row.startTs <= now, row.startTs > defaults.integer(forKey: workoutTsKey) else { return }
        let minutes = max(1, whole((row.durationS ?? Double(row.endTs - row.startTs)) / 60))
        let long = minutes < 60 ? "\(minutes) min" : minutes % 60 == 0 ? "\(minutes / 60) h" : "\(minutes / 60) h \(minutes % 60) min"
        let scale = UnitPrefs.resolveEffortScale(defaults.string(forKey: UnitPrefs.effortScaleKey) ?? "")
        var parts: [String] = []
        if let effort = row.strain { parts.append("\(T("tuup_aj_n_effort")) \(UnitFormatter.effortDisplay(effort, scale: scale))") }
        parts.append(long)
        if let heart = row.avgHr { parts.append("\(heart) bpm") }
        let title = "\(T("tuup_aj_n_workout")): \(WorkoutSource.displaySport(row.sport))"
        send("report-workout", title, parts.joined(separator: " \u{b7} ")) { defaults.set(row.startTs, forKey: workoutTsKey) }
    }

    /// Marked as said only once it went out, so a night with notices off still counts when they come back.
    private static func send(_ id: String, _ title: String, _ text: String, done: @escaping @MainActor () -> Void) {
        Task {
            let center = UNUserNotificationCenter.current()
            guard await center.notificationSettings().authorizationStatus == .authorized else { return }
            done()
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = text
            content.sound = .default
            try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: nil))
        }
    }
}

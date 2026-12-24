import Foundation

/// Everything the Tup widgets show, already on the scale it is shown in. The app writes it to the shared
/// group, so a widget draws at once without the database or the strap. A nil is "not known yet" and each
/// widget says so in its own words; no figure is ever made up. Twin of Android's `WidgetDay`.
struct TupWidgetDay: Codable, Equatable {
    /// `start` and `end` in epoch seconds; `kind` 0 awake, 1 REM, 2 light, 3 deep.
    struct Stage: Codable, Equatable { var start: Int; var end: Int; var kind: Int }
    struct Point: Codable, Equatable { var sec: Int; var value: Double }
    struct Workout: Codable, Equatable { var start: Int; var end: Int; var name: String; var effort: Double? }
    struct Bar: Codable, Equatable { var day: String; var recovery: Int?; var effort: Double?; var asleepMin: Int?; var steps: Int? }

    var day: String
    var recovery: Int?
    var sleep: Int?
    /// Recovery comes from an earlier night because the last one is not scored yet: drawn faded.
    var carried = false
    /// Nights already counted towards the first Recovery, while it is still being learned.
    var nights: Int?
    var nightsNeeded = 14
    var effort: Double?
    var effortMax = 21.0
    var effortGoal: Double?
    var asleepMin: Int?
    var needMin: Int?
    var bed: Int?
    var wake: Int?
    var stages: [Stage] = []
    var heart: [Point] = []
    var heartNow: Int?
    var heartAt = 0
    var heartMin: Int?
    var heartMax: Int?
    var stress: Double?
    var stressCurve: [Point] = []
    /// The silences of `stressCurve`, filled in between its points. Drawn in another color.
    var stressEstimate: [Point] = []
    var energy: Int?
    var energyWake: Int?
    var energyCurve: [Point] = []
    var steps: Int?
    var battery: Int?
    var batteryDays: Int?
    /// The newest thing the strap told us, in epoch seconds.
    var lastSeen = 0
    var workout: Workout?
    var week: [Bar] = []
    /// The app's own language and appearance, which the widgets cannot read by themselves.
    var language: String?
    var look: String?

    func stageMinutes(_ kind: Int) -> Int { stages.filter { $0.kind == kind }.reduce(0) { $0 + $1.end - $1.start } / 60 }

    /// What is still true once the day has turned: the week and the strap, not yesterday's effort or heart.
    func on(_ today: String) -> TupWidgetDay {
        if day == today { return self }
        let known = Dictionary(week.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
        var out = TupWidgetDay(day: today)
        out.recovery = recovery
        out.carried = recovery != nil
        out.nights = nights
        out.nightsNeeded = nightsNeeded
        out.effortMax = effortMax
        out.battery = battery
        out.batteryDays = batteryDays
        out.lastSeen = lastSeen
        out.language = language
        out.look = look
        out.week = (0...6).reversed().map { back in
            let d = Self.shift(today, -back)
            return known[d] ?? Bar(day: d)
        }
        return out
    }

    // MARK: Days

    private static func keys() -> DateFormatter {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }

    /// The day turns at four in the morning, as it does in the app.
    static func today(_ now: Date = Date()) -> String { keys().string(from: now.addingTimeInterval(-4 * 3_600)) }
    static func date(_ key: String) -> Date { keys().date(from: key) ?? Date() }
    static func shift(_ key: String, _ by: Int) -> String {
        keys().string(from: Calendar(identifier: .gregorian).date(byAdding: .day, value: by, to: date(key)) ?? Date())
    }

    // MARK: On disk

    private static let key = "tup.widget.day"

    static func load(now: Date = Date()) -> TupWidgetDay {
        let data = UserDefaults(suiteName: WidgetSnapshot.suiteName)?.data(forKey: key)
        let kept = data.flatMap { try? JSONDecoder().decode(TupWidgetDay.self, from: $0) }
        return (kept ?? TupWidgetDay(day: today(now))).on(today(now))
    }

    /// False when nothing changed, so nothing has to be drawn again.
    func save() -> Bool {
        guard let store = UserDefaults(suiteName: WidgetSnapshot.suiteName), let data = try? JSONEncoder().encode(self) else { return false }
        if let old = store.data(forKey: Self.key), (try? JSONDecoder().decode(TupWidgetDay.self, from: old)) == self { return false }
        store.set(data, forKey: Self.key)
        return true
    }
}

/// What a widget is about. Its format follows the size it is given; see `TupWidgetPainter`.
enum TupWidgetKind: String, CaseIterable {
    case today, day, recovery, sleep, effort, heart, stress, energy, steps, strap, week

    var title: String {
        switch self {
        case .today: return "nav_today"
        case .day: return "tuup_my_day"
        case .recovery: return "today_metric_charge"
        case .sleep: return "today_metric_rest"
        case .effort: return "today_metric_effort"
        case .heart: return "tuup_heart"
        case .stress: return "nav_stress"
        case .energy: return "tuup_tr_energy"
        case .steps: return "tuup_steps"
        case .strap: return "tuup_strap"
        case .week: return "tuup_week"
        }
    }

    /// The line under its name in the gallery.
    var about: String { "tuup_w_\(rawValue)_about" }

    /// Opens the widget's own screen in the app.
    var link: URL? { URL(string: "noop://widget/\(rawValue)") }
    static func of(_ url: URL) -> TupWidgetKind? { url.host == "widget" ? TupWidgetKind(rawValue: url.lastPathComponent) : nil }
}

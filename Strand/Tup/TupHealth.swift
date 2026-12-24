import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The Health page: the four signs of the last night, each with a bar that shows where it is, from which number on it
// stops being good, and why. A sign opens its own page; everything else Health holds is one tap away in the list.

/// What used to share one long page with the signs, each on its own.
enum HealthPart: Hashable {
    case pulse, age, skin, recovery, strap
    var title: String {
        switch self {
        case .pulse: return T("tuup_hs_pulse")
        case .age: return T("tuup_hs_age")
        case .skin: return T("tuup_hs_skin")
        case .recovery: return T("tuup_hs_made")
        case .strap: return T("tuup_hs_strap")
        }
    }
}

// MARK: - Signs in words

private struct SignText { let name: String; let icon: String; let hint: String; let what: String; let ifOff: String }

private func textOf(_ s: HealthSigns.Sign) -> SignText {
    switch s {
    case .hrv: return SignText(name: T("tuup_hrv"), icon: "MonitorHeartOutline", hint: T("tuup_hs_h_high"), what: T("tuup_hs_what_hrv"), ifOff: T("tuup_hs_if_hrv"))
    case .resting: return SignText(name: T("tuup_resting"), icon: "FavoriteBorderOutline", hint: T("tuup_hs_h_low"), what: T("tuup_hs_what_rhr"), ifOff: T("tuup_hs_if_rhr"))
    case .breath: return SignText(name: T("today_metric_respiratory"), icon: "AirOutline", hint: T("tuup_hs_h_mid"), what: T("tuup_hs_what_resp"), ifOff: T("tuup_hs_if_resp"))
    case .skin: return SignText(name: T("tuup_skin"), icon: "TupThermo", hint: T("tuup_hs_h_mid"), what: T("tuup_hs_what_skin"), ifOff: T("tuup_hs_if_skin"))
    }
}

private func unit(_ s: HealthSigns.Sign, _ f: Bool) -> String {
    switch s {
    case .hrv: return "ms"
    case .resting: return "bpm"
    case .breath: return T("tuup_hs_per_min")
    case .skin: return f ? "°F" : "°C"
    }
}

/// `plain` is a temperature itself; without it a skin figure is a difference and carries its sign.
private func figure(_ s: HealthSigns.Sign, _ v: Double, _ f: Bool, plain: Bool = false) -> String {
    switch s {
    case .hrv, .resting: return "\(whole(v))"
    case .breath: return oneDecimal(v)
    case .skin:
        let shown = !f ? v : (plain ? v * 9 / 5 + 32 : v * 9 / 5)
        if plain { return oneDecimal(shown) }
        if abs(shown) < 0.05 { return oneDecimal(0) }
        return (shown > 0 ? "+" : "\u{2212}") + oneDecimal(abs(shown))
    }
}

private func figure(_ r: HealthSigns.Reading, _ f: Bool) -> String { figure(r.sign, r.value, f, plain: r.level == nil && r.value >= 20) }

private func levelWord(_ l: HealthSigns.Level) -> String {
    switch l {
    case .normal: return T("tuup_hs_ok")
    case .watch: return T("tuup_hs_watch")
    case .far: return T("tuup_hs_far")
    }
}

/// Why it is where it is, in the few words that fit beside the number.
private func short(_ r: HealthSigns.Reading) -> String {
    guard let usual = r.usual else { return "" }
    let by = abs(r.value - usual)
    var size = figure(r.sign, by, false)
    if size.hasPrefix("+") { size.removeFirst() }
    let good = r.level == .normal
    switch r.sign {
    case .hrv: return by < 0.5 ? T("tuup_hs_same") : (r.above ? T("tuup_hs_rested", size) : T("tuup_hs_below", size))
    case .resting: return by < 0.5 ? T("tuup_hs_same") : (r.above ? T("tuup_hs_above", size) : T("tuup_hs_calm", size))
    case .breath: return good ? T("tuup_hs_like") : (r.above ? T("tuup_hs_above", size) : T("tuup_hs_below", size))
    case .skin: return good ? T("tuup_hs_small") : (r.above ? T("tuup_hs_warmer") : T("tuup_hs_cooler"))
    }
}

private func full(_ r: HealthSigns.Reading) -> String {
    let good = r.level == .normal
    let moved = abs(r.value - (r.usual ?? r.value)) >= 0.5
    switch r.sign {
    case .hrv: return !good ? T("tuup_hs_hrv_bad") : (r.above && moved ? T("tuup_hs_hrv_up") : T("tuup_hs_hrv_ok"))
    case .resting: return !good ? T("tuup_hs_rhr_bad") : (!r.above && moved ? T("tuup_hs_rhr_down") : T("tuup_hs_rhr_ok"))
    case .breath: return good ? T("tuup_hs_resp_ok") : T("tuup_hs_resp_bad")
    case .skin: return good ? T("tuup_hs_skin_ok") : T("tuup_hs_skin_bad")
    }
}

private func limitText(_ r: HealthSigns.Reading, _ f: Bool) -> String {
    if let low = r.low, let high = r.high { return T("tuup_hs_if_both", figure(r.sign, low, f), figure(r.sign, high, f)) }
    if let low = r.low { return T("tuup_hs_if_low", figure(r.sign, low, f)) }
    return T("tuup_hs_if_high", figure(r.sign, r.high ?? r.value, f))
}

private func learning(_ r: HealthSigns.Reading) -> String { T("tuup_hs_learn_x", min(r.nights, Baselines.minNightsTrust - 1), Baselines.minNightsTrust) }

private func spoken(_ r: HealthSigns.Reading, _ f: Bool) -> String {
    let word = r.level.map { levelWord($0) } ?? T("tuup_hs_learn")
    return [textOf(r.sign).name, "\(figure(r, f)) \(unit(r.sign, f))", word, short(r), r.level == nil ? "" : limitText(r, f)].filter { !$0.isEmpty }.joined(separator: ". ")
}

// MARK: - Pieces

private struct SignBar: View {
    let r: HealthSigns.Reading
    let f: Bool
    var big = false
    var body: some View {
        let good = levelColor(.normal), watch = levelColor(.watch), far = levelColor(.far)
        let zones: [TZone]
        switch r.sign {
        case .hrv: zones = [TZone(share: 0.125, color: far), TZone(share: 0.125, color: watch), TZone(share: 0.75, color: good)]
        case .resting: zones = [TZone(share: 0.75, color: good), TZone(share: 0.125, color: watch), TZone(share: 0.125, color: far)]
        default: zones = [TZone(share: 0.125, color: far), TZone(share: 0.125, color: watch), TZone(share: 0.5, color: good), TZone(share: 0.125, color: watch), TZone(share: 0.125, color: far)]
        }
        let marks = [r.low.map { ZoneMark(at: 0.25, text: figure(r.sign, $0, f)) }, r.high.map { ZoneMark(at: 0.75, text: figure(r.sign, $0, f)) }].compactMap { $0 }
        return ZoneBar(zones: zones, at: r.level == nil ? nil : CGFloat(r.at), marks: marks, hint: textOf(r.sign).hint, thick: big ? 14 : 10)
    }
}

private struct SignState: View {
    let r: HealthSigns.Reading
    var body: some View {
        if let level = r.level { ZoneWord(levelWord(level), levelColor(level), good: level == .normal) } else { Note(learning(r)) }
    }
}

private struct SignCard: View {
    let r: HealthSigns.Reading
    /// The night the page is about; a sign that comes from an older night says which.
    let today: String
    let f: Bool
    let onTap: () -> Void
    var body: some View {
        TapCard(onTap) {
            VStack(alignment: .leading, spacing: 9) {
                CardHead(textOf(r.sign).name, textOf(r.sign).icon, Palette.textPrimary) { SignState(r: r) }
                HStack(spacing: 12) {
                    ValueUnit(figure(r, f), unit(r.sign, f), 27)
                    Text(r.day != today ? T("tuup_hs_from", dayName(dayDate(r.day))) : short(r)).nt(.subhead, Palette.textSecondary)
                        .lineLimit(2).multilineTextAlignment(.trailing).frame(maxWidth: .infinity, alignment: .trailing)
                }
                SignBar(r: r, f: f)
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(spoken(r, f))
        }
    }
}

private struct Pips: View {
    let colors: [Color]
    let height: CGFloat
    var body: some View {
        HStack(spacing: 4) { ForEach(Array(colors.enumerated()), id: \.offset) { _, c in RoundedRectangle(cornerRadius: 3).fill(c).frame(height: height) } }
    }
}

private struct HealthSummary: View {
    let signs: [HealthSigns.Reading]
    var body: some View {
        let judged = signs.filter { $0.level != nil }
        TCard {
            if signs.isEmpty {
                Text(T("tuup_hs_wait")).nt(.headline)
                Note(T("tuup_hs_wait_n")).padding(.top, 4)
            } else if judged.isEmpty {
                let need = Baselines.minNightsTrust
                let nights = min(signs.map(\.nights).max() ?? 0, need - 1)
                CardHead(T("tuup_hs_learn")) { Note(T("tuup_hs_learn_x", nights, need)) }
                Pips(colors: (0..<need).map { $0 < nights ? Palette.textPrimary : Palette.surfaceInset }, height: 8).padding(.vertical, 13)
                Text(T("tuup_hs_learn_n")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            } else {
                let off = judged.filter { $0.level != .normal }.count
                let good = "\(judged.count - off)"
                let all = T("tuup_x_of_y", judged.count - off, judged.count)
                HStack(spacing: 0) {
                    Text(good).nt(.number(44))
                    Text(all.hasPrefix(good) ? String(all.dropFirst(good.count)) : all).nt(.title2, Palette.textSecondary)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(off == 0 ? T("tuup_hs_all") : off == 1 ? T("tuup_hs_one") : T("tuup_hs_many", off)).nt(.headline)
                        Text(off == 0 ? T("tuup_hs_all_n") : off == 1 ? T("tuup_hs_one_n") : T("tuup_hs_many_n")).nt(.subhead, Palette.textSecondary)
                    }
                    .fixedSize(horizontal: false, vertical: true).padding(.leading, 14).frame(maxWidth: .infinity, alignment: .leading)
                }.accessibilityElement(children: .combine)
                Pips(colors: signs.map { $0.level == nil ? Palette.surfaceInset : levelColor($0.level) }, height: 6).padding(.top, 12)
            }
        }
    }
}

/// What happened that usually moves these signs, on the side that matters: what helped, or what weighed.
private struct ReasonsCard: View {
    let list: [HealthSigns.Why]
    let good: Bool
    @AppStorage(UnitPrefs.effortScaleKey) private var effortScaleRaw = EffortScale.whoop.rawValue
    init(_ all: [HealthSigns.Why], good: Bool) { list = all.filter { $0.good == good }; self.good = good }

    private func look(_ w: HealthSigns.Why) -> (String, String) {
        switch w.cause {
        case .sleep: return ("BedtimeOutline", T(good ? "tuup_hs_sleep_good" : "tuup_hs_sleep_bad"))
        case .effort: return ("BoltOutline", T(good ? "tuup_hs_effort_good" : "tuup_hs_effort_bad"))
        case .alcohol: return ("WaterDropOutline", T(good ? "tuup_hs_alcohol_good" : "tuup_hs_alcohol_bad"))
        case .lateMeal: return ("RestaurantOutline", T("tuup_hs_meal"))
        case .stress: return ("PsychologyOutline", T("tuup_hs_stress"))
        }
    }
    private func value(_ w: HealthSigns.Why, _ v: Double) -> String {
        guard w.cause == .sleep else { return UnitFormatter.effortDisplay(v, scale: UnitPrefs.resolveEffortScale(effortScaleRaw)) }
        return String(format: "%dh%02d", whole(v) / 60, whole(v) % 60)
    }
    var body: some View {
        if !list.isEmpty {
            TCard {
                CardHead(T(good ? "tuup_hs_helped" : "tuup_hs_hurt")).padding(.bottom, 4)
                ForEach(Array(list.enumerated()), id: \.offset) { i, w in
                    let (icon, name) = look(w)
                    if i > 0 { RowLine() }
                    HStack(spacing: 10) {
                        TIcon(icon, 18, Palette.textSecondary)
                        Text(name).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
                        if let v = w.value { Text(value(w, v)).nt(NT.bodyNumber.bold()) } else { Note(T("tuup_hs_you_said")) }
                    }.frame(minHeight: 44).accessibilityElement(children: .combine)
                }
            }
        }
    }
}

/// A line of the list at the end of the page.
struct MoreRow<Value: View>: View {
    let icon: String
    let name: String
    let action: () -> Void
    @ViewBuilder let value: () -> Value
    var body: some View {
        Button(action: action) {
            HStack(spacing: 0) {
                TIcon(icon, 20)
                Text(name).nt(.body).lineLimit(1).padding(.horizontal, 12).frame(maxWidth: .infinity, alignment: .leading)
                value().padding(.trailing, 6)
                Chevron()
            }.padding(.horizontal, 16).frame(minHeight: 52).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

extension MoreRow where Value == EmptyView {
    init(icon: String, name: String, action: @escaping () -> Void) { self.init(icon: icon, name: name, action: action) { EmptyView() } }
}

// These two tick about once a second, so each reads the live state for itself.
private struct LiveBeat: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    var body: some View { if live.connected, let bpm = model.bpm { Note("\(bpm) bpm") } }
}

private struct LastSync: View {
    @EnvironmentObject private var live: LiveState
    var body: some View { if let at = live.lastSyncedAt { Note(agoLabel(at)) } }
}

/// Night signals this strap does not give. After six nights without a single reading, "After sleep" would be a promise
/// that is never kept, so the sign leaves the screens. The first night that brings it puts it back.
func neverMeasured(_ days: [DailyMetric]) -> Set<String> {
    let nights = days.filter { ($0.totalSleepMin ?? 0) >= 180 }.sorted { $0.day < $1.day }.suffix(14)
    guard nights.count >= 6 else { return [] }
    var out = Set<String>()
    if nights.allSatisfy({ $0.respRateBpm == nil }) { out.insert("resp") }
    if nights.allSatisfy({ $0.skinTempDevC == nil }) { out.insert("skin") }
    return out
}

// MARK: - What the pages read

@MainActor private final class HealthStore: ObservableObject {
    static let shared = HealthStore()
    @Published var signs: [HealthSigns.Reading]?
    @Published var answers: [String: [String: Bool]] = [:]
    @Published var bodyAge: Double?
    @Published var oxygen = false

    func load(_ repo: Repository) async {
        let today = Repository.logicalDayKey(Date())
        let days = repo.days
        let own = ownDays(repo)
        signs = await Task.detached(priority: .userInitiated) { HealthSigns.latest(days: days, today: today, own: own) }.value
        if let rows = try? await repo.storeHandle()?.journalEntries(deviceId: Repository.journalDeviceId, from: DayKey.shift(today, -8), to: today) {
            answers = Dictionary(grouping: rows, by: \.day).mapValues { Dictionary($0.map { ($0.question, $0.answeredYes) }, uniquingKeysWith: { _, last in last }) }
        }
        var age = await TrendsStore.latestBodyAge(repo)
        if age == nil { age = await repo.exploreSeries(key: "body_age", source: "my-whoop", days: 60).last?.value }
        bodyAge = age
        var estimated = false
        if PuffinExperiment.spo2CandidateDisplayEnabled { estimated = await !repo.exploreSeries(key: "spo2_candidate", source: "my-whoop", days: 14).isEmpty }
        oxygen = estimated || days.contains { $0.spo2Pct != nil } || UserDefaults.standard.string(forKey: "selectedWhoopModel") == WhoopModel.whoop5mg.rawValue
    }

    func ownDays(_ repo: Repository) -> Set<String> { Set(repo.vitalRows.filter { $0.source == .noopComputed }.map(\.metric.day)) }

    func reasons(_ day: String, _ days: [DailyMetric]) -> [HealthSigns.Why] { HealthSigns.reasons(day: day, days: days, answers: answers[day] ?? [:]) }
}

private struct UsesFahrenheit: DynamicProperty {
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric.rawValue
    @AppStorage(UnitPrefs.temperatureKey) private var temperature = ""
    var value: Bool { UnitPrefs.resolveTemperature(system: UnitSystem(rawValue: system) ?? .metric, override: temperature) == .fahrenheit }
}

// MARK: - The page

struct TupHealthPage: View {
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var router: NavRouter
    @StateObject private var store = HealthStore.shared
    @Environment(\.tupOpen) private var open
    private let fahrenheit = UsesFahrenheit()

    var body: some View {
        let found = store.signs ?? []
        let night = found.map(\.day).max()
        let off = found.filter { $0.level != nil && $0.level != .normal }
        TupPage(title: T("nav_health")) { Note(night.map { dayName(dayDate($0)) } ?? "") } content: {
            if store.signs != nil {
                HealthSummary(signs: found)
                if !off.isEmpty, let night { ReasonsCard(store.reasons(night, repo.days), good: false) }
                if !found.isEmpty { cards(found, night ?? "") }
                if off.count >= 2 || off.contains(where: { $0.level == .far }) {
                    TCard { Text(T("tuup_hs_doctor")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true) }
                }
                more
            }
        }
        .task(id: repo.refreshSeq) { await store.load(repo) }
        // The heart rate is one of the rows, so the strap streams while this page is open.
        .onAppear { model.startRealtimeHR() }
        .onDisappear { model.stopRealtimeHR() }
    }

    private func cards(_ found: [HealthSigns.Reading], _ night: String) -> some View {
        let never = neverMeasured(repo.days)
        return ForEach(HealthSigns.Sign.allCases, id: \.self) { sign in
            if let r = found.first(where: { $0.sign == sign }) {
                SignCard(r: r, today: night, f: fahrenheit.value) { open(.healthSign(sign)) }
            } else if !never.contains(sign.rawValue) {
                TCard { CardHead(textOf(sign).name, textOf(sign).icon, Palette.textPrimary) { Note(T("tuup_hs_missing")) } }
            }
        }
    }

    @ViewBuilder private var more: some View {
        let line = RowLine().padding(.horizontal, 16)
        Text(T("tuup_hs_more")).nt(.headline).padding(.top, 8)
        TCard(padding: 0) {
            MoreRow(icon: "MonitorHeartOutline", name: HealthPart.pulse.title, action: { open(.healthPart(.pulse)) }) { LiveBeat() }
            line
            MoreRow(icon: "PersonOutline", name: HealthPart.age.title, action: { open(.healthPart(.age)) }) {
                if let age = store.bodyAge { Note(T("tuup_hs_years", whole(age))) }
            }
            line
            MoreRow(icon: "ScheduleOutline", name: HealthPart.skin.title) { open(.healthPart(.skin)) }
            line
            MoreRow(icon: "BarChartOutline", name: HealthPart.recovery.title) { open(.healthPart(.recovery)) }
            line
            if store.oxygen {
                MoreRow(icon: "WaterDropOutline", name: T("tuup_hs_oxygen")) { open.metric("spo2") }
                line
            }
            MoreRow(icon: "DescriptionOutline", name: T("tuup_hs_exams")) { router.openLabBook() }
            line
            MoreRow(icon: "LayersOutline", name: T("tuup_hs_sources")) { router.openFusedRecord() }
            line
            MoreRow(icon: "SyncOutline", name: HealthPart.strap.title, action: { open(.healthPart(.strap)) }) { LastSync() }
        }
    }
}

// MARK: - One sign

struct TupSignPage: View {
    let sign: HealthSigns.Sign
    @EnvironmentObject private var repo: Repository
    @StateObject private var store = HealthStore.shared
    @State private var past: [HealthSigns.Reading] = []
    @Environment(\.tupOpen) private var open
    private let fahrenheit = UsesFahrenheit()

    var body: some View {
        let r = store.signs?.first { $0.sign == sign }
        TupPage(title: textOf(sign).name) { Note(r.map { dayName(dayDate($0.day)) } ?? "") } content: {
            if let r { parts(r, fahrenheit.value) }
        }
        .task(id: repo.refreshSeq) {
            if store.signs == nil { await store.load(repo) }
            guard let day = store.signs?.first(where: { $0.sign == sign })?.day else { return }
            let days = repo.days, own = store.ownDays(repo)
            past = await Task.detached(priority: .userInitiated) { [sign] in HealthSigns.past(sign, days: days, until: day, own: own) }.value
        }
    }

    @ViewBuilder private func parts(_ r: HealthSigns.Reading, _ f: Bool) -> some View {
        TCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    ValueUnit(figure(r, f), unit(r.sign, f), 50)
                    Spacer(minLength: 8)
                    SignState(r: r)
                }
                SignBar(r: r, f: f, big: true).accessibilityElement(children: .ignore).accessibilityLabel(spoken(r, f))
                Text(r.level == nil ? T("tuup_hs_learn_n") : full(r)).nt(.body).fixedSize(horizontal: false, vertical: true)
                if let usual = r.usual {
                    RowLine()
                    HStack {
                        Note(T("tuup_hs_your"))
                        Spacer(minLength: 8)
                        Text("\(figure(r.sign, usual, f)) \(unit(r.sign, f))").nt(NT.subhead.bold())
                    }
                }
            }
        }
        if let level = r.level {
            ReasonsCard(store.reasons(r.day, repo.days), good: level == .normal)
            TCard {
                CardHead(limitText(r, f), "WarningAmberOutline", Palette.statusWarning)
                Text(textOf(r.sign).ifOff).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).padding(.top, 5)
            }
        }
        if past.count >= 2, let first = past.first, let last = past.last {
            let judged = past.filter { $0.level != nil }
            TapCard({ open.metric(r.sign.rawValue) }) {
                CardHead(T("tuup_hs_nights")) {
                    if !judged.isEmpty { Note(T("tuup_hs_nights_ok", judged.filter { $0.level == .normal }.count, judged.count)) }
                    Chevron()
                }
                NightsChart(past: past, now: r)
                HStack(spacing: 0) {
                    Note(dayName(dayDate(first.day)))
                    Spacer(minLength: 4)
                    if r.usual != nil { Dotted(Palette.chargeColor.opacity(0.35), T("tuup_hs_your"), square: true) }
                    Spacer(minLength: 4)
                    Note(dayName(dayDate(last.day)))
                }.padding(.top, 6)
            }
        }
        TCard {
            CardHead(T("tuup_hs_what"))
            Text(textOf(r.sign).what).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).padding(.top, 5)
        }
    }
}

/// A dot for each night in the color it had, over the usual of the newest one. Days without a reading keep their place.
private struct NightsChart: View {
    let past: [HealthSigns.Reading]
    let now: HealthSigns.Reading
    var body: some View {
        Reveal(ms: 900) { t in Canvas { ctx, size in draw(ctx, size, t) } }
            .frame(height: 132).padding(.top, 12).accessibilityHidden(true)
    }
    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: Double) {
        let all = past.map(\.value) + [now.low, now.high].compactMap { $0 }
        guard let least = all.min(), let most = all.max(), let first = DayKey.epochDay(past[0].day), let last = DayKey.epochDay(past[past.count - 1].day) else { return }
        let span = max(0.4, most - least)
        let lo = least - span * 0.15, hi = most + span * 0.15
        func y(_ v: Double) -> CGFloat { size.height * CGFloat(1 - (v - lo) / (hi - lo)) }
        let days = CGFloat(max(1, last - first)), edge: CGFloat = 8
        let pts: [CGPoint] = past.map { CGPoint(x: edge + (size.width - edge * 2) * CGFloat((DayKey.epochDay($0.day) ?? first) - first) / days, y: y($0.value)) }
        if now.usual != nil {
            let top = now.high.map { y($0) } ?? 0, bottom = now.low.map { y($0) } ?? size.height
            ctx.fill(Path(roundedRect: CGRect(x: 0, y: top, width: size.width, height: bottom - top), cornerRadius: 8), with: .color(Palette.chargeColor.opacity(0.16)))
        }
        ctx.stroke(smoothPath(pts), with: .color(Palette.textTertiary.opacity(t)), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
        for (i, p) in pts.enumerated() {
            let r: CGFloat = i == pts.count - 1 ? 6 : 3.5
            for (radius, color) in [(r + 1.5, Palette.surfaceRaised), (r, levelColor(past[i].level))] {
                ctx.fill(Path(ellipseIn: CGRect(x: p.x - radius, y: p.y - radius, width: radius * 2, height: radius * 2)), with: .color(color.opacity(t)))
            }
        }
    }
}

import CoreBluetooth
import StrandAnalytics
import StrandDesign
import SwiftUI

// The heart rate's colours and zones, the dial that explains them in Learn, the pieces of the Live page and what to
// do when the strap does not answer. Twin of the Android files LiveHeart.kt, LiveFace.kt, LiveBeat.kt and LiveLink.kt.

// MARK: - The dial

struct DialPart { let color: Color; let end: Double }

private let dialStart = 135.0
private let dialSweep = 270.0
private let dialFromBpm = 40.0

func arc(_ c: CGPoint, _ radius: CGFloat, _ start: Double, _ sweep: Double) -> Path {
    var p = Path()
    p.addArc(center: c, radius: radius, startAngle: .degrees(start), endAngle: .degrees(start + sweep), clockwise: false)
    return p
}

/// An open dial in coloured stretches, lit up to `at` in `tint`, with a dot riding the tip.
func dial(_ ctx: GraphicsContext, _ size: CGSize, _ parts: [DialPart], at: Double, tint: Color, radius: CGFloat, width: CGFloat) {
    let c = CGPoint(x: size.width / 2, y: size.height / 2)
    var from = 0.0
    for (i, p) in parts.enumerated() {
        let a = dialStart + dialSweep * from + (i > 0 ? 1.6 : 0)
        let b = dialStart + dialSweep * p.end - (i < parts.count - 1 ? 1.6 : 0)
        ctx.stroke(arc(c, radius, a, max(0.5, b - a)), with: .color(p.color.opacity(0.26)), lineWidth: width)
        from = p.end
    }
    let share = min(1, max(0, at))
    if share > 0 { ctx.stroke(arc(c, radius, dialStart, dialSweep * share), with: .color(tint), lineWidth: width) }
    let angle = (dialStart + dialSweep * share) * .pi / 180
    let tip = CGPoint(x: c.x + radius * CGFloat(cos(angle)), y: c.y + radius * CGFloat(sin(angle)))
    for (r, color) in [(width * 1.3, Palette.surfaceRaised), (width * 0.86, Palette.textPrimary)] {
        ctx.fill(Path(ellipseIn: CGRect(x: tip.x - r, y: tip.y - r, width: r * 2, height: r * 2)), with: .color(color))
    }
}

func heartPath(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat) -> Path {
    func pt(_ a: CGFloat, _ b: CGFloat) -> CGPoint { CGPoint(x: x + w * a, y: y + w * b) }
    var p = Path()
    p.move(to: pt(0.5, 0.94))
    p.addCurve(to: pt(0.02, 0.31), control1: pt(0.18, 0.70), control2: pt(0.02, 0.50))
    p.addCurve(to: pt(0.27, 0.05), control1: pt(0.02, 0.15), control2: pt(0.14, 0.05))
    p.addCurve(to: pt(0.5, 0.19), control1: pt(0.37, 0.05), control2: pt(0.45, 0.10))
    p.addCurve(to: pt(0.73, 0.05), control1: pt(0.55, 0.10), control2: pt(0.63, 0.05))
    p.addCurve(to: pt(0.98, 0.31), control1: pt(0.86, 0.05), control2: pt(0.98, 0.15))
    p.addCurve(to: pt(0.5, 0.94), control1: pt(0.98, 0.50), control2: pt(0.82, 0.70))
    p.closeSubpath()
    return p
}

/// Below zone 1 the heart is at ease: a colour of its own, so calm never looks like zone 4.
let calmHeartColor = Color(uiColor: UIColor { t in
    t.userInterfaceStyle == .light ? UIColor(red: 0x14 / 255, green: 0x78 / 255, blue: 0x9A / 255, alpha: 1)
        : UIColor(red: 0x5C / 255, green: 0xC8 / 255, blue: 0xE8 / 255, alpha: 1)
})

func heartColor(_ zone: Int) -> Color { zone >= 1 ? Palette.hrZoneColor(zone) : calmHeartColor }

func heartFraction(_ bpm: Double, _ zones: HRZoneSet) -> Double {
    min(1, max(0, (bpm - dialFromBpm) / max(1, zones.maxHR - dialFromBpm)))
}

func heartDial(_ zones: HRZoneSet) -> [DialPart] {
    guard let first = zones.zones.first, let last = zones.zones.last else { return [DialPart(color: calmHeartColor, end: 1)] }
    return [DialPart(color: calmHeartColor, end: heartFraction(first.lower, zones))]
        + zones.zones.map { DialPart(color: Palette.hrZoneColor($0.number), end: $0.number == last.number ? 1 : heartFraction($0.upper, zones)) }
}

/// Name of the zone in words, "Calm" under zone 1.
func zoneWord(_ zone: Int) -> String {
    switch zone {
    case 1: return T("tuup_zone_1")
    case 2: return T("tuup_zone_2")
    case 3: return T("tuup_zone_3")
    case 4: return T("tuup_zone_4")
    case 5: return T("tuup_zone_5")
    default: return T("tuup_zone_0")
    }
}

/// A square stage scaled down on narrow phones, so nothing written ever reaches the dial.
private struct DialStage<Content: View>: View {
    @ViewBuilder let content: (CGFloat) -> Content
    @State private var width: CGFloat = 312
    var body: some View {
        let k = min(1, width / 312)
        ZStack { content(k) }
            .frame(width: 312 * k, height: 250 * k)
            .frame(maxWidth: .infinity)
            .background(GeometryReader { g in
                Color.clear.onAppear { width = g.size.width }.onChange(of: g.size.width) { _, w in width = w }
            })
    }
}

private func fixedNumber(_ size: CGFloat, _ weight: Font.Weight = .semibold) -> NT {
    NT(size: size, weight: weight, tracking: size > 30 ? -size * 0.02 : 0, tabular: true)
}

/// The dial at the current rate. It stands still between readings; everything written sits well inside it.
struct HeartDial: View {
    let bpm: Int
    let zone: Int
    let zones: HRZoneSet
    var body: some View {
        let tint = heartColor(zone)
        DialStage { k in
            Canvas { ctx, size in
                dial(ctx, size, heartDial(zones), at: heartFraction(Double(bpm), zones), tint: tint, radius: 116 * k, width: 7 * k)
                ctx.fill(heartPath(size.width / 2 - 12 * k, size.height / 2 - 84 * k, 24 * k), with: .color(tint))
            }.accessibilityHidden(true)
            Text("\(bpm)").nt(fixedNumber(84 * k)).lineLimit(1).fixedSize().offset(y: -6 * k)
            Text("bpm").nt(fixedNumber(16 * k, .regular), Palette.textSecondary).lineLimit(1).offset(y: 47 * k)
            Text(zone >= 1 ? T("tuup_zone_named", zone, zoneWord(zone)) : zoneWord(0)).nt(fixedNumber(15 * k), tint).lineLimit(1).fixedSize().offset(y: 93 * k)
        }.accessibilityElement(children: .combine)
    }
}

// MARK: - Small pieces

/// "2 min", "3 h", "2 d": short enough to sit beside another figure.
func agoText(_ seconds: Int) -> String {
    if seconds < 3_600 { return "\(max(1, seconds / 60)) min" }
    return seconds < 86_400 ? "\(seconds / 3_600) h" : "\(seconds / 86_400) d"
}

func agoLabel(_ sec: TimeInterval) -> String {
    let d = max(0, Int(Date().timeIntervalSince1970 - sec))
    return d < 60 ? T("tuup_just_now") : T("tuup_ago", agoText(d))
}

/// The app's button: filled for the one thing to do, flat and dark for the others.
struct TButton: View {
    let text: String
    var icon: String?
    var fill: Color?
    var ink: Color
    var spins = false
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled
    /// The one thing to do on the page.
    init(main text: String, _ icon: String? = nil, fill: Color = Palette.accent, action: @escaping () -> Void) {
        self.text = text; self.icon = icon; self.fill = fill; ink = Palette.surfaceBase; self.action = action
    }
    init(_ text: String, _ icon: String? = nil, _ ink: Color = Palette.accent, spins: Bool = false, action: @escaping () -> Void) {
        self.text = text; self.icon = icon; self.ink = ink; self.spins = spins; self.action = action
    }
    var body: some View {
        let color = enabled ? ink : (fill == nil ? Palette.textTertiary : Palette.textPrimary.opacity(0.38))
        let back = fill == nil ? Palette.surfaceInset : (enabled ? fill! : Palette.textPrimary.opacity(0.12))
        Button(action: action) {
            HStack(spacing: 4) {
                if spins { ProgressView().controlSize(.mini).tint(color) }
                else if let icon { TIcon(icon, 14, color) }
                Text(text).nt(.captionNumber, color).lineLimit(1).minimumScaleFactor(0.8)
            }
            .padding(.horizontal, 10).frame(maxWidth: .infinity).frame(height: 40)
            .background(RoundedRectangle(cornerRadius: 14).fill(back))
            .padding(.vertical, 4).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

/// A name over its number, the unit small beside it.
struct LiveFigure: View {
    let name: String
    let value: String
    var unit = ""
    var color: Color = Palette.textPrimary
    init(_ name: String, _ value: String, _ unit: String = "", _ color: Color = Palette.textPrimary) {
        self.name = name; self.value = value; self.unit = unit; self.color = color
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(name).nt(.caption, Palette.textSecondary).lineLimit(1)
            // A word standing in for a number is as tall as one, so a row of figures stays level.
            if value.first?.isLetter == true {
                Text(value).nt(.number(18), unit.isEmpty ? color : Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.7)
            } else {
                ValueUnit(value, unit, 18, color)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// Something to know about the link, in a box with a coloured edge.
struct LiveNotice: View {
    let title: String
    let text: String
    var edge: Color = Palette.statusWarning
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).nt(.subhead)
            Text(text).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(12)
        .background(RoundedRectangle(cornerRadius: 12).fill(Palette.surfaceRaised))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(edge.opacity(0.5), lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}

// MARK: - The page's face

// Every piece keeps its place and height with or without a pulse, so connecting fills the page in instead of
// rearranging it.

private let blank = "\u{2013}"

/// The last minutes of heart rate, one reading a second at most, oldest first. Not published: the page reads it once
/// a second, and a beat has no business redrawing the whole app.
@MainActor final class LivePulse {
    struct Point: Equatable { let sec: Int; let bpm: Int }
    /// Seconds of pulse the chart shows.
    nonisolated static let window = 300
    private(set) var points: [Point] = []

    func add(_ bpm: Int, at now: Int) { points = Self.adding(bpm, at: now, to: points) }
    /// Stored readings go under the live ones.
    func recall(_ stored: [Point], now: Int) { points = Self.merging(stored, under: points, now: now) }

    nonisolated static func adding(_ bpm: Int, at now: Int, to points: [Point]) -> [Point] {
        points.filter { $0.sec < now && now - $0.sec <= window } + [Point(sec: now, bpm: bpm)]
    }
    /// Where both have a second, the live one stays.
    nonisolated static func merging(_ stored: [Point], under live: [Point], now: Int) -> [Point] {
        var bySecond: [Int: Int] = [:]
        for p in stored + live where (0...window).contains(now - p.sec) { bySecond[p.sec] = p.bpm }
        return bySecond.sorted { $0.key < $1.key }.map { Point(sec: $0.key, bpm: $0.value) }
    }
    /// Now against a minute ago, each as the mean of ten seconds so one odd beat does not decide it.
    nonisolated static func minuteChange(_ points: [Point], now: Int) -> Int? {
        func mean(_ ages: ClosedRange<Int>) -> Double? {
            let v = points.filter { ages.contains(now - $0.sec) }.map(\.bpm)
            return v.isEmpty ? nil : Double(v.reduce(0, +)) / Double(v.count)
        }
        guard let late = mean(0...9), let early = mean(55...64) else { return nil }
        return Int((late - early).rounded())
    }
}

/// The little heart over the number, squeezing at the rate being read. A new rate is taken at the next beat, so it
/// never jumps, and nothing is drawn between squeezes.
private struct BeatingHeart: View {
    let bpm: Int?
    let tint: Color
    @State private var rate = LatestRate()
    @State private var beat = 0
    private final class LatestRate { var bpm = 60 }

    private static func period(_ bpm: Int) -> Double { 60 / Double(min(max(bpm, 30), 220)) }
    /// About as long as a real squeeze, and always over before the next beat.
    private static func squeeze(_ bpm: Int) -> Double { min(0.42, period(bpm) * 0.6) }

    var body: some View {
        let s = Self.squeeze(bpm ?? 60)
        TIcon("Favorite", 22, tint)
            .keyframeAnimator(initialValue: CGFloat(1), trigger: beat) { heart, scale in heart.scaleEffect(scale) } keyframes: { _ in
                // The two steps of a beat, kept small (`beatScale`).
                LinearKeyframe(1.12, duration: s * 0.25)
                LinearKeyframe(1.015, duration: s * 0.25)
                LinearKeyframe(1.075, duration: s * 0.20)
                LinearKeyframe(1, duration: s * 0.30)
            }
            .onAppear { rate.bpm = bpm ?? 60 }
            .onChange(of: bpm) { _, b in if let b { rate.bpm = b } }
            .task(id: bpm != nil) {
                guard bpm != nil, !poseStill else { return }
                while !Task.isCancelled {
                    beat += 1
                    try? await Task.sleep(for: .seconds(Self.period(rate.bpm)))
                }
            }
            .accessibilityHidden(true)
    }
}

/// The rate, its zone in words and on a bar, and the last minutes.
struct LivePulseCard: View {
    let bpm: Int?
    let waiting: String
    let zones: HRZoneSet
    let points: [LivePulse.Point]
    let now: Int
    let onOpen: () -> Void
    var body: some View {
        let zone = bpm.map { zones.zoneNumber(forBPM: Double($0)) } ?? 0
        let tint = bpm == nil ? Palette.textSecondary : heartColor(zone)
        TapCard(onOpen) {
            VStack(spacing: 0) {
                BeatingHeart(bpm: bpm, tint: tint).padding(.top, 6)
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    // The same width on the left keeps the number itself in the middle.
                    Text("bpm").nt(fixedNumber(17, .regular), .clear).accessibilityHidden(true)
                    Text(bpm.map { "\($0)" } ?? blank).nt(fixedNumber(96), bpm == nil ? Palette.textTertiary : Palette.textPrimary)
                    Text("bpm").nt(fixedNumber(17, .regular), Palette.textSecondary)
                }.lineLimit(1).fixedSize()
                Text(bpm == nil ? waiting : zone >= 1 ? T("tuup_zone_named", zone, zoneWord(zone)) : zoneWord(0)).nt(.headline, tint).lineLimit(1)
            }.frame(maxWidth: .infinity)
            ZoneStrip(bpm: bpm, zones: zones).padding(.top, 20)
            HStack(spacing: 8) {
                Note(T("tuup_live_last5")).frame(maxWidth: .infinity, alignment: .leading)
                Note(points.count < 2 ? blank : T("tuup_live_low_high", points.map(\.bpm).min() ?? 0, points.map(\.bpm).max() ?? 0))
            }.padding(.top, 24).padding(.bottom, 10)
            LiveTrace(points: points, now: now, color: Palette.metricRose)
        }
    }
}

/// Calm and the five zones side by side, as wide as they are in beats, with a dot where the heart is.
private struct ZoneStrip: View {
    let bpm: Int?
    let zones: HRZoneSet
    var body: some View {
        let parts = heartDial(zones)
        let at = bpm.map { CGFloat(heartFraction(Double($0), zones)) }
        Canvas { ctx, size in
            let h: CGFloat = 6
            var from: CGFloat = 0
            for p in parts {
                let end = CGFloat(p.end)
                let on = at.map { $0 >= from && ($0 < end || end == 1) } ?? false
                let x = size.width * from + (from > 0 ? 1.5 : 0)
                let to = size.width * end - (end < 1 ? 1.5 : 0)
                ctx.fill(capsule(x, (size.height - h) / 2, to - x, h, h / 2), with: .color(p.color.opacity(on ? 1 : 0.28)))
                from = end
            }
            if let at {
                let r = size.height / 2
                let c = CGPoint(x: min(max(size.width * at, r), size.width - r), y: r)
                ctx.fill(dot(c, r), with: .color(Palette.surfaceRaised))
                ctx.fill(dot(c, r - 3), with: .color(Palette.textPrimary))
            }
        }.frame(height: 16).accessibilityHidden(true)
    }
}

/// The last five minutes, newest at the right edge. A silence is left open.
private struct LiveTrace: View {
    let points: [LivePulse.Point]
    let now: Int
    let color: Color
    var body: some View {
        Canvas { ctx, size in
            for at in [CGFloat(0), 0.5, 1] {
                let y = (size.height - 1) * at + 0.5
                ctx.stroke(straight(CGPoint(x: 0, y: y), CGPoint(x: size.width, y: y)), with: .color(Palette.hairline), lineWidth: 1)
            }
            guard points.count > 1, let low = points.map(\.bpm).min(), let high = points.map(\.bpm).max() else { return }
            let mid = CGFloat(low + high) / 2
            let half = max(15, CGFloat(high - low) / 2 + 5)
            let at = points.map { p in
                CGPoint(x: (size.width - 6) * (1 - CGFloat(now - p.sec) / CGFloat(LivePulse.window)), y: size.height * (0.5 - (CGFloat(p.bpm) - mid) / half / 2))
            }
            var from = 0
            for i in 1...at.count where i == at.count || points[i].sec - points[i - 1].sec > 15 {
                let part = Array(at[from..<i])
                from = i
                guard part.count > 1, let first = part.first, let last = part.last else { continue }
                let line = smoothPath(part)
                var area = line
                area.addLine(to: CGPoint(x: last.x, y: size.height))
                area.addLine(to: CGPoint(x: first.x, y: size.height))
                area.closeSubpath()
                ctx.fill(area, with: .color(color.opacity(0.18)))
                ctx.stroke(line, with: .color(color), style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round))
            }
            if let last = at.last { ctx.fill(dot(last, 4), with: .color(color)) }
        }.frame(height: 92).accessibilityHidden(true)
    }
}

/// How far above resting the heart is, and where it went in the last minute.
struct LiveDuo: View {
    let bpm: Int?
    let resting: Int?
    let points: [LivePulse.Point]
    let now: Int
    private func signed(_ n: Int) -> String { n > 0 ? "+\(n)" : n < 0 ? "\u{2212}\(-n)" : "0" }
    var body: some View {
        let change = bpm == nil ? nil : LivePulse.minuteChange(points, now: now)
        HStack(spacing: TM.gap) {
            figure(T("tuup_live_above"), resting.flatMap { r in bpm.map { signed($0 - r) } } ?? blank, resting.map { T("tuup_live_rest_is", $0) } ?? blank)
            figure(T("tuup_live_minute"), change.map(signed) ?? blank,
                   change.map { T($0 <= -4 ? "tuup_live_falling" : $0 >= 4 ? "tuup_live_rising" : "tuup_live_steady") } ?? blank)
        }
    }
    private func figure(_ name: String, _ value: String, _ under: String) -> some View {
        TCard {
            VStack(alignment: .leading, spacing: 4) {
                Caption(name)
                ValueUnit(value, "bpm", 26, value == blank ? Palette.textTertiary : Palette.textPrimary)
                Caption(under)
            }
        }
    }
}

/// The strap in one line; its page has the rest.
struct LiveStrapRow: View {
    let name: String
    let state: (word: String, color: Color)
    let battery: Int?
    let onOpen: () -> Void
    var body: some View {
        TapCard(onOpen) {
            HStack(spacing: 0) {
                TIcon("Watch", 18, Palette.textSecondary).padding(.trailing, 9)
                Text(name).nt(.headline).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                Note(state.word, state.color)
                Text(battery.map { "\($0)%" } ?? blank).nt(.number(16), battery == nil ? Palette.textTertiary : Palette.textPrimary).padding(.leading, 12).padding(.trailing, 4)
                Chevron()
            }.frame(height: 24)
        }
    }
}

/// The link in a word and its colour.
@MainActor func liveLink(_ live: LiveState, connecting: Bool) -> (word: String, color: Color) {
    if live.connected && live.backfilling { return (T("tuup_syncing_now"), Palette.textSecondary) }
    if live.connected && (live.encryptedBond || live.streamingLiveHR) { return (T("tuup_connected"), Palette.chargeColor) }
    if live.connected && live.bonded { return (T("tuup_pulse_only"), Palette.statusWarning) }
    if live.connected || connecting { return (T("tuup_connecting"), Palette.statusWarning) }
    return (T("tuup_disconnected"), Palette.textSecondary)
}

/// The figures behind the big number: how the beats vary, and the limits they are read against.
struct LiveDetailsPage: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @Environment(\.tupOpen) private var open
    var body: some View {
        let zones = model.profile.hrZoneSet
        let shown = live.connected ? model.bpm : nil
        let waiting = live.connected ? T("tuup_live_measuring") : blank
        TupPage(title: T("tuup_live_details")) { EmptyView() } content: {
            TCard {
                HStack(spacing: TM.gap) {
                    LiveFigure(T("tuup_hrv"), variation(shown, zones, waiting), "ms", Palette.metricCyan)
                    LiveFigure(T("tuup_beat_gap"), live.rr.last.map { "\($0)" } ?? waiting, "ms")
                    LiveFigure(T("tuup_of_max"), shown.map { "\(Int(Double($0) * 100 / max(1, zones.maxHR)))" } ?? waiting, "%")
                }
            }
            SetGroup(nil, [
                SetRow(T("tuup_max_pulse"), value: "\(Int(zones.maxHR.rounded())) bpm").row,
                SetRow(T("tuup_top_zone"), value: "\(Int((zones.zones.first { $0.number == 5 }?.lower ?? 0).rounded())) \(T("tuup_live_bpm_up"))").row,
                SetRow(T("tuup_live_buzz_zone"), value: T(model.behavior.zoneCoaching ? "tuup_yes" : "tuup_no"), onTap: { open(.settings(.alerts)) }).row,
            ])
        }
        .onAppear { model.startRealtimeHR() }
        .onDisappear { model.stopRealtimeHR() }
    }
    /// Beat-to-beat variation only means something at rest, and only from clean beats.
    private func variation(_ bpm: Int?, _ zones: HRZoneSet, _ waiting: String) -> String {
        guard live.connected else { return blank }
        if let bpm, zones.zoneNumber(forBPM: Double(bpm)) >= 1 { return T("tuup_live_at_rest") }
        return HRVAnalyzer.analyze(rawRR: live.rrRecent.map { Double($0) }, maxRejectedFraction: HRVAnalyzer.defaultSpotMaxRejectedFraction).rmssd
            .map { "\(Int($0.rounded()))" } ?? waiting
    }
}

/// The workout being recorded. Tapping it opens the full screen.
struct LiveWorkoutCard: View {
    let workout: AppModel.ActiveWorkout
    let scale: EffortScale
    let onOpen: () -> Void
    let onEnd: () -> Void
    @EnvironmentObject private var model: AppModel
    private func tile(_ name: String, _ value: String, _ color: Color = Palette.textPrimary) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(name).nt(.overline, Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.7)
            Text(value).nt(.number(22), color).lineLimit(1).minimumScaleFactor(0.6)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
    var body: some View {
        TCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Text("● " + SportWords.shown(workout.sport).uppercased()).nt(.overline, Palette.statusCritical).lineLimit(1)
                    if workout.isPaused { Text(T("workout_action_paused")).nt(.overline, Palette.textSecondary) }
                    Spacer(minLength: 0)
                    TimelineView(.periodic(from: .now, by: 1)) { t in
                        Text(ActiveWorkoutClock.clock(Int(ActiveWorkoutClock.activeElapsed(start: workout.start, pausedAt: workout.pausedAt, pausedDuration: workout.pausedDuration, now: t.date)))).nt(.number(22))
                    }
                    Chevron()
                }
                HStack(spacing: TM.gap) {
                    tile(T("l10n_live_screen_hr_f187928f"), model.bpm.map { "\($0)" } ?? "\u{2013}", model.bpm == nil ? Palette.textPrimary : Palette.metricRose)
                    tile(T("l10n_live_screen_avg_cdc93143"), workout.avgHr > 0 ? "\(workout.avgHr)" : "\u{2013}")
                    tile(T("l10n_live_screen_peak_c83dbbd3"), workout.peakHr > 0 ? "\(workout.peakHr)" : "\u{2013}")
                    tile(T("l10n_live_screen_effort_8c974bc6"), UnitFormatter.effortDisplay(workout.liveStrain, scale: scale), Palette.strainColor(workout.liveStrain))
                }
                HStack(spacing: TM.gap) {
                    TButton(main: T(workout.isPaused ? "workout_action_resume" : "workout_action_pause")) { model.toggleWorkoutPause() }
                    TButton(main: T("l10n_live_screen_end_workout_3e8d6238"), fill: Palette.statusCritical, action: onEnd)
                }
            }
        }.onTapGesture(perform: onOpen)
    }
}

// MARK: - When it will not connect

/// What usually keeps the strap away, each with what to do about it.
struct ConnectionHelp: View {
    let onConnect: () -> Void
    @Environment(\.openURL) private var openURL
    @EnvironmentObject private var live: LiveState
    @StateObject private var radio = RadioState()
    var body: some View {
        if live.whoop5Variant != nil, live.connected {
            TCard {
                Text(T("l10n_connection_help_whoop_5_mg_experimental_109076ae")).nt(.headline).padding(.bottom, 8)
                Text(T("l10n_connection_help_your_strap_is_connected_and_we_8ab98ac6")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            }
        } else {
            TCard {
                VStack(alignment: .leading, spacing: 14) {
                    Text(T("l10n_connection_help_won_t_connect_run_through_these_cfef82f3")).nt(.headline)
                    step(false, T("l10n_connection_help_close_the_official_whoop_app_768d7d17"), T("ios_help_whoop"))
                    step(radio.on, T("l10n_connection_help_turn_bluetooth_on_75868e97"), T(radio.on ? "ios_help_bt_on" : "ios_help_bt_off"))
                    step(radio.allowed, T("ios_help_allow"), T(radio.allowed ? "ios_help_allowed" : "ios_help_allow_n"), radio.allowed ? nil : T("ios_help_open_settings"))
                    step(false, T("l10n_connection_help_charge_it_and_put_it_on_31b04814"), T("ios_help_charge"))
                    TButton(T("l10n_connection_help_try_connecting_now_41769900"), action: onConnect)
                }
            }
        }
    }
    private func step(_ done: Bool, _ title: String, _ text: String, _ action: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text((done ? "✓  " : "•  ") + title).nt(.subhead, done ? Palette.chargeColor : Palette.textPrimary)
            Text(text).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            if let action {
                TButton(action) { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }
            }
        }
    }
}

/// Whether Bluetooth is on and allowed. It never asks for the permission itself: the connection does.
@MainActor private final class RadioState: NSObject, ObservableObject, CBCentralManagerDelegate {
    @Published var on = true
    @Published var allowed = CBCentralManager.authorization != .denied && CBCentralManager.authorization != .restricted
    private var central: CBCentralManager?
    override init() {
        super.init()
        guard CBCentralManager.authorization == .allowedAlways else { return }
        central = CBCentralManager(delegate: self, queue: .main, options: [CBCentralManagerOptionShowPowerAlertKey: false])
    }
    nonisolated func centralManagerDidUpdateState(_ central: CBCentralManager) {
        let state = central.state
        Task { @MainActor in
            on = state == .poweredOn || state == .unknown || state == .resetting
            allowed = CBCentralManager.authorization == .allowedAlways
        }
    }
}

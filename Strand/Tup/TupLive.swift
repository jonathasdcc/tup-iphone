import CoreBluetooth
import StrandAnalytics
import StrandDesign
import SwiftUI

// The Live page: the dial with the pulse, the strap, the session and the ways to connect.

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

/// The dial while the strap has no pulse to show yet.
struct HeartDialWaiting: View {
    var body: some View {
        DialStage { k in
            Canvas { ctx, size in
                ctx.stroke(arc(CGPoint(x: size.width / 2, y: size.height / 2), 116 * k, dialStart, dialSweep), with: .color(Palette.surfaceInset), style: StrokeStyle(lineWidth: 7 * k, lineCap: .round))
                ctx.fill(heartPath(size.width / 2 - 12 * k, size.height / 2 - 62 * k, 24 * k), with: .color(Palette.textSecondary))
            }.accessibilityHidden(true)
            Text(T("tuup_live_searching")).nt(fixedNumber(20 * k)).lineLimit(1).offset(y: -8 * k)
            Text(T("tuup_live_hold_still")).nt(fixedNumber(14 * k, .regular), Palette.textSecondary).lineLimit(1).offset(y: 18 * k)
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

/// What to press while nothing is connected.
struct LiveCallout<Action: View>: View {
    let title: String
    let text: String
    @ViewBuilder let action: () -> Action
    var body: some View {
        TCard {
            HStack(spacing: 10) {
                TIcon("Bluetooth", 20, Palette.accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).nt(.headline)
                    Text(text).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }.padding(.bottom, 8)
            action()
        }
    }
}

// MARK: - Cards that follow the strap

/// The pulse and the three figures under it. It alone reads the live state, so a beat redraws only this card.
struct LivePulseCard: View {
    let activeConnection: Bool
    let activeIsOura: Bool
    let ringPhase: OuraLiveSource.LinkPhase
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    var body: some View {
        let zones = model.profile.hrZoneSet
        let bpm = model.bpm
        let zone = bpm.map { zones.zoneNumber(forBPM: Double($0)) } ?? 0
        let linked = activeConnection || live.connected
        TCard {
            VStack(spacing: 8) {
                if let bpm { HeartDial(bpm: bpm, zone: zone, zones: zones) } else if linked { HeartDialWaiting() }
                if activeIsOura {
                    status(LiveRingCopy.status(ringPhase, streaming: live.connected && live.streamingLiveHR))
                } else if !linked {
                    status(T("tuup_disconnected"))
                }
            }.frame(maxWidth: .infinity)
            if linked {
                let measuring = T("tuup_live_measuring")
                let hrv = HRVAnalyzer.analyze(rawRR: live.rrRecent.map { Double($0) }, maxRejectedFraction: HRVAnalyzer.defaultSpotMaxRejectedFraction).rmssd
                RowLine().padding(.top, 12)
                HStack(spacing: 0) {
                    LiveFigure(T("tuup_hrv"), zone >= 1 ? T("tuup_live_at_rest") : (hrv.map { "\(Int($0.rounded()))" } ?? measuring), "ms", Palette.metricCyan)
                    LiveFigure(T("tuup_beat_gap"), live.rr.last.map { "\($0)" } ?? measuring, "ms")
                    LiveFigure(T("tuup_of_max"), bpm.map { "\(Int(Double($0) * 100 / max(1, zones.maxHR)))" } ?? measuring, "%")
                }.padding(.top, 14)
            }
        }
    }
    private func status(_ text: String) -> some View {
        Text(text).nt(.subhead, Palette.textSecondary).multilineTextAlignment(.center)
    }
}

/// The device the page is reading. The charge is always the active device's own.
struct LiveStrapCard: View {
    let name: String
    let activeConnection: Bool
    let activeIsWhoop: Bool
    let onManage: () -> Void
    @EnvironmentObject private var live: LiveState
    private var streaming: Bool { live.connected && live.streamingLiveHR }
    private var link: (String, Color) {
        if live.encryptedBond && live.backfilling { return (T("tuup_syncing_now"), Palette.accent) }
        if live.encryptedBond && live.connected { return (T("tuup_connected"), Palette.statusPositive) }
        if live.bonded && live.connected { return (T("tuup_pulse_only"), Palette.statusWarning) }
        if streaming { return (T("tuup_connected"), Palette.statusPositive) }
        if live.connected { return (T("tuup_connecting"), Palette.statusWarning) }
        return (T("tuup_disconnected"), Palette.textSecondary)
    }
    private var worn: String {
        guard activeConnection || streaming else { return "\u{2013}" }
        return T((live.ouraWearState.map { $0 == .worn } ?? live.worn) ? "tuup_yes" : "tuup_no")
    }
    private func tint(_ pct: Int?) -> Color {
        guard let pct else { return Palette.textTertiary }
        return pct <= 15 ? Palette.metricRose : (pct <= 30 ? Palette.statusWarning : Palette.chargeColor)
    }
    var body: some View {
        let battery = LiveConsoleReadout.batteryPercent(activeIsWhoop: activeIsWhoop, whoopPct: live.batteryPct, ringPct: live.ouraBatteryPct)
        let (word, color) = link
        TapCard(onManage) {
            CardHead(name, "Watch") {
                HStack(spacing: 6) {
                    Circle().fill(color).frame(width: 7, height: 7)
                    Note(word, color)
                    Chevron()
                }
            }
            HStack(spacing: 0) {
                LiveFigure(T("tuup_battery"), battery.map { "\($0)%" } ?? "\u{2013}", "", tint(battery))
                LiveFigure(T("tuup_worn"), worn)
                LiveFigure(T("tuup_sync"), live.lastSyncedAt.map { agoLabel($0) } ?? T("tuup_never"))
            }.padding(.top, 12)
        }
    }
}

struct LiveZoneCard: View {
    let zones: HRZoneSet
    let coaching: Bool
    var body: some View {
        TCard {
            HStack(spacing: 0) {
                LiveFigure(T("tuup_max_pulse"), "\(Int(zones.maxHR.rounded()))", "bpm")
                LiveFigure(T("tuup_top_zone"), "\(Int((zones.zones.first { $0.number == 5 }?.lower ?? 0).rounded()))", T("tuup_live_bpm_up"), Palette.hrZoneColor(5))
                LiveFigure(T("tuup_live_buzz_zone"), T(coaching ? "tuup_yes" : "tuup_no"), "", coaching ? Palette.accent : Palette.textSecondary)
            }
        }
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

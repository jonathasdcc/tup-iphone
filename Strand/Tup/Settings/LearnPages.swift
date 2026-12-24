import StrandAnalytics
import StrandDesign
import SwiftUI

// Learn: what each figure in the app means, what is good and what moves it. Opened from Settings. Every page has the
// same order: a moving picture, what it is, the ranges, what helps and what gets in the way, one tip.
// Twin of the Android file LearnScreen.kt.

/// The pages, in the order the list shows them. The raw value names their strings: tuup_le_<name>, _q, _what, _tip.
enum Learn: String, Hashable, CaseIterable {
    case recovery, effort, stress, energy, stages, sleep, zones, hrv, resting, strong, age, body

    var icon: String {
        switch self {
        case .recovery: return "TupShield"
        case .effort: return "TupFlame"
        case .stress: return "TupPulse"
        case .energy: return "BoltOutline"
        case .stages: return "BedtimeOutline"
        case .sleep: return "ScheduleOutline"
        case .zones: return "TupRings"
        case .hrv: return "TupRise"
        case .resting: return "FavoriteBorderOutline"
        case .strong: return "TupTrophy"
        case .age: return "PersonOutline"
        case .body: return "TupBreath"
        }
    }
    var tint: Color {
        switch self {
        case .recovery, .age: return Palette.chargeColor
        case .effort, .strong: return Palette.effortColor
        case .stress, .energy: return Palette.statusWarning
        case .stages: return Palette.sleepREM
        case .sleep: return Palette.restColor
        case .zones, .resting: return Palette.metricRose
        case .hrv, .body: return Palette.metricCyan
        }
    }
    func text(_ part: String = "") -> String { T("tuup_le_\(rawValue)\(part)") }
}

struct LearnPage: View {
    let page: Learn?
    @AppStorage(UnitPrefs.effortScaleKey) private var scale = EffortScale.whoop
    var body: some View {
        if let page {
            SettingsFrame(page.text()) {
                switch page {
                case .zones: ZoneLadder()
                case .stages: StageCards()
                default: RangeDial(page: page, ranges: rangesOf(page, scale))
                }
                if page == .hrv { UnevenBeats() }
                if page == .sleep { NightMix() }
                TwoLists(page: page)
                TCard {
                    HStack(spacing: 14) {
                        TileIcon("LightbulbOutline", page.tint, 40)
                        Text(page.text("_tip")).nt(.body).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        } else { LearnIndex() }
    }
}

private struct LearnIndex: View {
    @Environment(\.tupOpen) private var open
    private let groups: [(String, [Learn])] = [
        ("tuup_le_group_day", [.recovery, .effort, .stress, .energy]), ("tuup_le_group_sleep", [.stages, .sleep]),
        ("tuup_le_group_heart", [.zones, .hrv, .resting, .strong]), ("tuup_le_group_body", [.age, .body]),
    ]
    var body: some View {
        SettingsFrame(T("tuup_le_title")) {
            ForEach(groups, id: \.0) { name, pages in
                Text(T(name)).nt(.headline).padding(.top, 10)
                ForEach(0..<pages.count / 2, id: \.self) { i in
                    HStack(spacing: TM.gap) { card(pages[i * 2]); card(pages[i * 2 + 1]) }.fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
    private func card(_ p: Learn) -> some View {
        TapCard({ open(.learn(p)) }, fill: true) {
            TileIcon(p.icon, p.tint, 40)
            Text(p.text()).nt(.headline).lineLimit(1).padding(.top, 12)
            Text(p.text("_q")).nt(.subhead, Palette.textSecondary).multilineTextAlignment(.leading).padding(.top, 2).fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct What: View {
    let page: Learn
    var body: some View { Text(page.text("_what")).nt(.body).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity) }
}

// MARK: - Ranges

/// One stretch of a figure: how it is written, what it is called, what it means. `end` is where it stops on the dial.
private struct LearnRange {
    let text: String, word: String, means: String
    let color: Color
    let end: Double
    init(_ text: String, _ word: String, _ means: String, _ color: Color, _ end: Double) {
        self.text = text; self.word = word; self.means = means; self.color = color; self.end = end
    }
}

private func dash(_ a: Int, _ b: Int) -> String { "\(a) \u{2013} \(b)" }

private func rangesOf(_ page: Learn, _ scale: EffortScale) -> [LearnRange] {
    let good = Palette.chargeColor, fair = Palette.statusWarning, high = Palette.effortColor, bad = Palette.statusCritical, cool = Palette.metricCyan
    switch page {
    case .recovery:
        return [LearnRange(dash(0, 33), "tuup_le_r1", "tuup_le_recovery_1", bad, 0.34), LearnRange(dash(34, 66), "tuup_le_r2", "tuup_le_recovery_2", fair, 0.67),
                LearnRange(dash(67, 100), "tuup_le_r3", "tuup_le_recovery_3", good, 1)]
    case .effort:
        // Written on whichever scale the app is set to.
        let cuts = scale == .whoop ? [0, 10, 14, 18, 21] : [0, 48, 67, 86, 100]
        let top = Double(cuts[4])
        func r(_ i: Int) -> String { dash(cuts[i], i == 3 ? cuts[4] : cuts[i + 1] - 1) }
        return [LearnRange(r(0), "tuup_le_light", "tuup_le_effort_1", cool, Double(cuts[1]) / top), LearnRange(r(1), "tuup_le_moderate", "tuup_le_effort_2", good, Double(cuts[2]) / top),
                LearnRange(r(2), "tuup_le_strong_word", "tuup_le_effort_3", fair, Double(cuts[3]) / top), LearnRange(r(3), "tuup_le_maximum", "tuup_le_effort_4", high, 1)]
    case .stress:
        return [LearnRange(dash(0, 1), "tuup_le_calm", "tuup_le_stress_1", good, 1.0 / 3), LearnRange(dash(1, 2), "tuup_le_moderate", "tuup_le_stress_2", fair, 2.0 / 3),
                LearnRange(dash(2, 3), "tuup_le_high", "tuup_le_stress_3", high, 1)]
    case .energy:
        return [LearnRange(dash(0, 29), "tuup_le_low", "tuup_le_energy_1", high, 0.30), LearnRange(dash(30, 69), "tuup_le_half", "tuup_le_energy_2", fair, 0.70),
                LearnRange(dash(70, 100), "tuup_le_full", "tuup_le_energy_3", good, 1)]
    case .sleep:
        return [LearnRange("< 7 h", "tuup_le_short", "tuup_le_sleep_1", high, 0.45), LearnRange("7 \u{2013} 9 h", "tuup_le_good", "tuup_le_sleep_2", good, 0.80),
                LearnRange("> 9 h", "tuup_le_long", "tuup_le_sleep_3", cool, 1)]
    case .hrv:
        return [LearnRange("\u{2193}", "tuup_le_below", "tuup_le_hrv_1", fair, 0.33), LearnRange("=", "tuup_le_usual", "tuup_le_hrv_2", good, 0.67),
                LearnRange("\u{2191}", "tuup_le_above", "tuup_le_hrv_3", cool, 1)]
    case .resting:
        return [LearnRange("< 60", "tuup_le_low_heart", "tuup_le_resting_1", cool, 0.33), LearnRange(dash(60, 100), "tuup_le_normal", "tuup_le_resting_2", good, 0.78),
                LearnRange("> 100", "tuup_le_high_heart", "tuup_le_resting_3", high, 1)]
    case .strong:
        return [LearnRange(dash(0, 74), "tuup_le_little", "tuup_le_strong_1", high, 0.30), LearnRange(dash(75, 149), "tuup_le_nearly", "tuup_le_strong_2", fair, 0.62),
                LearnRange("150 +", "tuup_le_goal", "tuup_le_strong_3", good, 1)]
    case .age:
        return [LearnRange("\u{2212}", "tuup_le_younger", "tuup_le_age_1", good, 0.40), LearnRange("=", "tuup_le_same", "tuup_le_age_2", cool, 0.60),
                LearnRange("+", "tuup_le_older", "tuup_le_age_3", fair, 1)]
    case .body, .zones, .stages:
        return [LearnRange("=", "tuup_le_as_usual", "tuup_le_body_1", good, 0.45), LearnRange("1", "tuup_le_one_night", "tuup_le_body_2", fair, 0.75),
                LearnRange("3 +", "tuup_le_many_nights", "tuup_le_body_3", high, 1)]
    }
}

/// Walks through `count` rows on its own until one is tapped.
private struct Tour: ViewModifier {
    let count: Int
    let ms: Int
    let held: Bool
    @Binding var at: Int
    func body(content: Content) -> some View {
        content.task(id: held) {
            guard !held, !poseStill else { return }
            while true {
                try? await Task.sleep(for: .milliseconds(ms))
                if Task.isCancelled { return }
                withAnimation(.fastOutSlowIn(900)) { at = (at + 1) % count }
            }
        }
    }
}

private struct PickRow<Content: View>: View {
    let on: Bool
    let color: Color
    let action: () -> Void
    @ViewBuilder let content: () -> Content
    var body: some View {
        Button(action: action) {
            HStack(spacing: 0, content: content).padding(.horizontal, 10).padding(.vertical, 9).frame(maxWidth: .infinity, minHeight: 60, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 12).fill(color.opacity(on ? 0.14 : 0))).contentShape(Rectangle())
        }.buttonStyle(.plain).padding(.horizontal, 8)
    }
}

/// The dial goes through the ranges, one after another; the row it is on lights up.
private struct RangeDial: View {
    let page: Learn
    let ranges: [LearnRange]
    @State private var at = 0
    @State private var held = false
    var body: some View {
        let r = ranges[min(at, ranges.count - 1)]
        let from = at == 0 ? 0 : ranges[at - 1].end
        TCard {
            VStack(spacing: 10) {
                // The dial is open at the bottom, so its box is cut short there.
                ZStack {
                    Animated(value: CGFloat((from + r.end) / 2)) { spot in
                        Canvas { ctx, size in dial(ctx, size, ranges.map { DialPart(color: $0.color, end: $0.end) }, at: Double(spot), tint: r.color, radius: size.width / 2 - 9, width: 9) }
                    }.accessibilityHidden(true)
                    TIcon(page.icon, 24, r.color).offset(y: -48)
                    Text(r.text).nt(.number(34)).lineLimit(1).fixedSize().offset(y: -6)
                    Text(T(r.word)).nt(.number(15), r.color).lineLimit(1).minimumScaleFactor(0.8).frame(width: 150).offset(y: 28)
                }.frame(width: 212, height: 212).frame(height: 188, alignment: .top)
                What(page: page)
            }.frame(maxWidth: .infinity)
        }.modifier(Tour(count: ranges.count, ms: 2600, held: held, at: $at))
        TCard(padding: 0) {
            VStack(spacing: 0) {
                ForEach(ranges.indices, id: \.self) { i in
                    let row = ranges[i]
                    PickRow(on: i == at, color: row.color, action: { held = true; withAnimation(.fastOutSlowIn(600)) { at = i } }) {
                        Text(row.text).nt(.number(17), row.color).lineLimit(1).frame(width: 84, alignment: .leading)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(T(row.word)).nt(.headline)
                            Text(T(row.means)).nt(.subhead, Palette.textSecondary).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                        }.frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
            }.padding(.vertical, 6)
        }
    }
}

// MARK: - Heart zones

/// The Live dial at the middle of each zone in turn, with this person's own limits beside it.
private struct ZoneLadder: View {
    @EnvironmentObject private var profile: ProfileStore
    @Environment(\.colorScheme) private var scheme
    @State private var at = 0
    @State private var held = false
    var body: some View {
        let set = profile.hrZoneSet
        if set.zones.indices.contains(at) {
            let z = set.zones[at]
            TCard {
                VStack(spacing: 0) {
                    HeartDial(bpm: Int(((z.lower + z.upper) / 2).rounded()), zone: z.number, zones: set)
                    What(page: .zones)
                }.frame(maxWidth: .infinity)
            }.modifier(Tour(count: set.zones.count, ms: 4200, held: held, at: $at))
            TCard(padding: 0) {
                VStack(spacing: 0) { ForEach(set.zones.reversed(), id: \.number) { row($0) } }.padding(.vertical, 6)
            }
        }
    }
    private func row(_ z: HRZone) -> some View {
        let color = Palette.hrZoneColor(z.number)
        let top = z.number == 5 ? whole(z.upper) : whole(z.upper) - 1
        return PickRow(on: z.number - 1 == at, color: color, action: { held = true; at = z.number - 1 }) {
            Text("\(z.number)").nt(.number(16, .bold), scheme == .light ? .white : Color(hex: "#0B0C0F")).frame(width: 30, height: 30)
                .background(RoundedRectangle(cornerRadius: 9).fill(color)).padding(.trailing, 12)
            VStack(alignment: .leading, spacing: 0) {
                Text(zoneWord(z.number)).nt(.headline)
                Text(T("tuup_le_z\(z.number)_feel")).nt(.subhead, Palette.textSecondary)
                Text(T("tuup_le_z\(z.number)_for")).nt(.subhead, color)
            }.multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 0) {
                Text(dash(whole(z.lower), top)).nt(.number(16)).lineLimit(1).fixedSize()
                Caption("bpm")
            }
        }
    }
}

// MARK: - Sleep stages

private struct Stage {
    let name: String
    let color: Color
}

/// An example night: how long each stretch lasts, in minutes, and its row, from awake on top to deep at the bottom.
private let exampleNight: [(row: Int, minutes: Double)] = [
    (0, 8), (2, 22), (3, 38), (2, 16), (1, 10), (2, 34), (3, 28), (2, 18), (1, 22), (0, 4), (2, 44), (3, 12), (2, 26), (1, 34), (2, 40), (1, 44), (2, 20),
]

private struct StageCards: View {
    @State private var at = 1
    @State private var held = false
    private var stages: [Stage] {
        [Stage(name: "awake", color: Palette.sleepAwake), Stage(name: "rem", color: Palette.sleepREM), Stage(name: "light", color: Palette.sleepLight), Stage(name: "deep", color: Palette.sleepDeep)]
    }
    private func title(_ s: Stage) -> String { T(s.name == "light" ? "tuup_le_light_sleep" : "tuup_le_\(s.name)") }
    var body: some View {
        let stages = self.stages
        TCard {
            VStack(spacing: 0) {
                Reveal(ms: 1500) { t in
                    Canvas { ctx, size in night(ctx, size, t, stages) }
                }.frame(height: 124).accessibilityHidden(true)
                AxisLabels(["23:00", "1:00", "3:00", "5:00", "6:55"]).padding(.top, 6).padding(.bottom, 12)
                What(page: .stages)
            }
        }.modifier(Tour(count: 4, ms: 3400, held: held, at: $at))
        ForEach(stages.indices, id: \.self) { i in
            let s = stages[i]
            TCard(padding: 0) {
                PickRow(on: i == at, color: s.color, action: { held = true; withAnimation(.fastOutSlowIn(500)) { at = i } }) {
                    Circle().fill(s.color).frame(width: 12, height: 12).padding(.trailing, 14)
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(title(s)).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                            Text(T("tuup_le_\(s.name)_share")).nt(.number(16), s.color).lineLimit(1)
                        }
                        Text(T("tuup_le_\(s.name)_does")).nt(.subhead, Palette.textSecondary)
                        Text(T("tuup_le_\(s.name)_good")).nt(.subhead)
                    }.multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                }.padding(.vertical, 6)
            }
        }
    }
    private func night(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ stages: [Stage]) {
        let total = exampleNight.reduce(0) { $0 + $1.minutes }
        let height = size.height / 4
        let bar: CGFloat = 16
        let end = size.width * t
        var x: CGFloat = 0
        var before: CGFloat?
        for part in exampleNight {
            if x > end { break }
            let w = size.width * CGFloat(part.minutes / total)
            let y = height * CGFloat(part.row) + height / 2
            if let before { ctx.stroke(straight(CGPoint(x: x, y: before), CGPoint(x: x, y: y)), with: .color(Palette.hairlineStrong), lineWidth: 1) }
            ctx.fill(capsule(x, y - bar / 2, min(w, end - x), bar, 4), with: .color(stages[part.row].color.opacity(part.row == at ? 1 : 0.28)))
            before = y
            x += w
        }
    }
}

// MARK: - Small pictures

/// Three beats with gaps of different lengths: the whole idea of HRV.
private struct UnevenBeats: View {
    var body: some View {
        TCard {
            CardHead(T("tuup_le_hrv_picture"))
            Reveal(ms: 1400) { t in
                Canvas { ctx, size in draw(ctx, size, t) }
            }.frame(height: 92).padding(.top, 12).accessibilityHidden(true)
        }
    }
    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat) {
        let gaps: [CGFloat] = [790, 860, 740]
        let start: CGFloat = 14, y: CGFloat = 22
        let scale = (size.width - start * 2) / gaps.reduce(0, +)
        var x = start
        for i in 0...gaps.count {
            if x > size.width * t + 1 { return }
            ctx.fill(heartPath(x - 11, y - 11, 22), with: .color(Palette.metricCyan))
            if i > 0 {
                let a = x - gaps[i - 1] * scale
                let rail = GraphicsContext.Shading.color(Palette.hairlineStrong)
                ctx.stroke(straight(CGPoint(x: a, y: y + 26), CGPoint(x: x, y: y + 26)), with: rail, lineWidth: 1.5)
                for e in [a, x] { ctx.stroke(straight(CGPoint(x: e, y: y + 20), CGPoint(x: e, y: y + 32)), with: rail, lineWidth: 1.5) }
                label(ctx, size, "\(Int(gaps[i - 1])) ms", .captionNumber, Palette.textPrimary, (a + x) / 2, y + 48)
            }
            if i < gaps.count { x += gaps[i] * scale }
        }
    }
}

/// The four parts of the sleep score and how much each weighs.
private struct NightMix: View {
    private var parts: [(String, Int, Color)] {
        [("tuup_le_mix_time", 50, Palette.restColor), ("tuup_le_mix_asleep", 20, Palette.metricCyan), ("tuup_le_mix_stages", 20, Palette.sleepREM), ("tuup_le_mix_regular", 10, Palette.chargeColor)]
    }
    var body: some View {
        TCard {
            VStack(alignment: .leading, spacing: 12) {
                CardHead(T("tuup_le_mix"))
                ForEach(parts, id: \.0) { name, share, color in
                    VStack(spacing: 5) {
                        HStack { Text(T(name)).nt(.subhead).frame(maxWidth: .infinity, alignment: .leading); Text("\(share)%").nt(.bodyNumber, color) }
                        FillBar(Double(share) / 50, color)
                    }
                }
                Text(T("tuup_le_debt")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

// MARK: - What helps, what gets in the way

private struct TwoLists: View {
    let page: Learn
    var body: some View {
        let l = lists
        HStack(spacing: TM.gap) {
            list(l.up, "CheckOutline", Palette.chargeColor, l.helps)
            list(l.down, "CloseOutline", Palette.effortColor, l.hurts)
        }.fixedSize(horizontal: false, vertical: true)
    }
    private func list(_ title: String, _ icon: String, _ tint: Color, _ rows: [String]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(T(title)).nt(.headline, tint).lineLimit(1).minimumScaleFactor(0.8)
            ForEach(rows, id: \.self) { r in
                HStack(alignment: .top, spacing: 8) {
                    TIcon(icon, 16, tint).padding(.top, 2)
                    Text(T(r)).nt(.subhead).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(TM.cardPadding).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading).background(NoopPanelSurface(cornerRadius: TM.cardRadius))
    }

    private struct Lists { var up = "tuup_le_helps", down = "tuup_le_hurts"; let helps: [String], hurts: [String] }
    private var lists: Lists {
        switch page {
        case .recovery: return Lists(helps: ["tuup_le_do_sleep", "tuup_le_do_easy_day", "tuup_le_do_same_time"], hurts: ["tuup_le_no_short", "tuup_le_no_alcohol", "tuup_le_no_heavy"])
        case .effort: return Lists(up: "tuup_le_counts_more", down: "tuup_le_counts_less", helps: ["tuup_le_more_fast", "tuup_le_more_workout", "tuup_le_more_long"], hurts: ["tuup_le_less_sitting", "tuup_le_less_stroll", "tuup_le_less_strap"])
        case .stress: return Lists(up: "tuup_le_calms", down: "tuup_le_raises", helps: ["tuup_le_do_breathe", "tuup_le_do_pause", "tuup_le_do_sleep"], hurts: ["tuup_le_no_worry", "tuup_le_no_much_coffee", "tuup_le_no_short"])
        case .energy: return Lists(up: "tuup_le_fills", down: "tuup_le_spends", helps: ["tuup_le_do_sleep", "tuup_le_do_nap", "tuup_le_do_recovered"], hurts: ["tuup_le_no_awake", "tuup_le_more_workout", "tuup_le_no_tension"])
        case .stages, .sleep: return Lists(helps: ["tuup_le_do_hours", "tuup_le_do_same_time", "tuup_le_do_dark"], hurts: ["tuup_le_no_coffee", "tuup_le_no_alcohol", "tuup_le_no_screen"])
        case .zones, .strong: return Lists(up: "tuup_le_counts_more", down: "tuup_le_counts_less", helps: ["tuup_le_more_walk", "tuup_le_more_run", "tuup_le_more_sport"], hurts: ["tuup_le_less_stroll", "tuup_le_less_sitting", "tuup_le_less_strap"])
        case .hrv: return Lists(helps: ["tuup_le_do_sleep", "tuup_le_do_move", "tuup_le_do_easy_day"], hurts: ["tuup_le_no_alcohol", "tuup_le_no_heavy", "tuup_le_no_ill"])
        case .resting: return Lists(helps: ["tuup_le_do_move", "tuup_le_do_sleep", "tuup_le_do_breathe"], hurts: ["tuup_le_no_alcohol", "tuup_le_no_ill", "tuup_le_no_short"])
        case .age: return Lists(helps: ["tuup_le_do_move", "tuup_le_do_steps", "tuup_le_do_same_time"], hurts: ["tuup_le_no_short", "tuup_le_less_sitting", "tuup_le_no_irregular"])
        case .body: return Lists(up: "tuup_le_steady", down: "tuup_le_changes", helps: ["tuup_le_do_cool", "tuup_le_do_sleep", "tuup_le_do_wear"], hurts: ["tuup_le_no_ill", "tuup_le_no_alcohol", "tuup_le_no_hot"])
        }
    }
}

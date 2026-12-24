import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopProtocol
import WhoopStore

// Changing what a day holds: the sheet of an activity or a nap, its editor, and the way back after a removal.
// Twin of the Android DayEdit.kt.

/// The sheet an activity or a nap of the day opens in: as tall as what it holds, up to the whole screen.
struct DayPanel<Content: View>: View {
    @ViewBuilder let content: () -> Content
    @State private var height: CGFloat = 480
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14, content: content)
                .padding(.horizontal, 20).padding(.top, 28).padding(.bottom, 32)
                .background(GeometryReader { g in
                    Color.clear.onAppear { height = g.size.height }.onChange(of: g.size.height) { _, h in height = h }
                })
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(max(240, height))])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.surfaceOverlay)
        .presentationCornerRadius(28)
    }
}

struct PencilButton: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            TIcon("TupPencil", 20, Palette.textPrimary).frame(width: 44, height: 44).background(Circle().fill(Palette.surfaceInset))
        }.buttonStyle(TupPress()).accessibilityLabel(T("tuup_ed_edit"))
    }
}

/// The icon, the name and the date, with the pencil.
struct SheetHead: View {
    let icon: String
    let color: Color
    let name: String
    let date: String
    let onEdit: () -> Void
    var body: some View {
        HStack(spacing: 10) {
            TIcon(icon, 26, color)
            VStack(alignment: .leading, spacing: 2) {
                Text(name).nt(.title2).lineLimit(2)
                Text(date).nt(.footnote, Palette.textTertiary)
            }.frame(maxWidth: .infinity, alignment: .leading)
            PencilButton(action: onEdit)
        }
    }
}

struct SheetFact: View {
    let name: String
    let value: String
    init(_ name: String, _ value: String) { self.name = name; self.value = value }
    var body: some View {
        HStack {
            Text(name).nt(.body, Palette.textSecondary)
            Spacer(minLength: 12)
            Text(value).nt(.bodyNumber).multilineTextAlignment(.trailing)
        }
    }
}

private func minutesText(_ seconds: Int) -> String {
    let m = Int((Double(seconds) / 60).rounded())
    return m < 60 ? "\(m) min" : spanText(Double(m))
}

// MARK: - The day's card

/// Asked only when the app cannot tell a nap from lying awake.
struct NapQuestion: View {
    let nap: NapCandidate
    let answer: (Bool) -> Void
    var body: some View {
        HStack(spacing: 12) {
            TIcon("TupNap", 22, Palette.restColor)
            VStack(alignment: .leading, spacing: 0) {
                Text(T("tuup_ed_was_nap")).nt(NT.body.bold()).lineLimit(1).minimumScaleFactor(0.8)
                Note("\(clockOf(nap.start)) \u{2013} \(clockOf(nap.end))")
            }.frame(maxWidth: .infinity, alignment: .leading)
            YesNo(question: T("tuup_ed_was_nap"), yes: nil, pick: answer)
        }.padding(.top, 6)
    }
}

// MARK: - A nap

struct OpenNap: Identifiable {
    let nap: CachedSleepSession
    var id: Int { nap.startTs }
}

struct NapSheet: View {
    @State private var shown: CachedSleepSession
    @State private var editing = false
    @Environment(\.dismiss) private var dismiss
    init(nap: CachedSleepSession) { _shown = State(initialValue: nap) }

    private func remove() {
        DayEdits.shared.remove(shown)
        dismiss()
    }

    var body: some View {
        DayPanel {
            if editing { NapEditor(nap: shown, onBack: { editing = false }, onSaved: { shown = $0; editing = false }, onRemove: remove) }
            else { VStack(alignment: .leading, spacing: 14) { NapBody(nap: shown, onEdit: { editing = true }, onRemove: remove) }.id("\(shown.startTs)-\(shown.endTs)") }
        }
    }
}

private struct NapBody: View {
    let nap: CachedSleepSession
    let onEdit: () -> Void
    let onRemove: () -> Void
    @EnvironmentObject private var repo: Repository
    @State private var heart: [HRSample] = []

    var body: some View {
        let start = nap.effectiveStartTs
        let slept = Int(SleepView.decodedAsleepMinutes(nap.stagesJSON, effectiveStartTs: start).rounded())
        SheetHead(icon: "TupNap", color: Palette.restColor, name: T("tuup_ed_nap"),
                  date: Date(timeIntervalSince1970: Double(start)).formatted(date: .abbreviated, time: .omitted), onEdit: onEdit)
            .task { heart = await repo.hrSamples(from: start, to: nap.endTs, limit: 100_000) }
        RowLine()
        SheetFact(T("tuup_ed_time"), "\(clockOf(start)) \u{2013} \(clockOf(nap.endTs))")
        SheetFact(T("tuup_ed_length"), minutesText(nap.endTs - start))
        if let awake = awakeMinutes(start, nap.endTs, Double(slept)) { SheetFact(T("tuup_tr_awake"), spanShort(awake)) }
        if let mean = meanHeart(heart) { SheetFact(T("tuup_ed_mean"), "\(mean) bpm") }
        if slept > 0 {
            HStack(spacing: 16) {
                Text("\u{2212}\(slept) min").nt(.number(24), onNight).lineLimit(1).fixedSize()
                VStack(alignment: .leading, spacing: 2) {
                    Text(T("tuup_ed_debt")).nt(NT.body.bold(), onNight)
                    Text(T("tuup_ed_debt_note")).nt(.footnote, onNight.opacity(0.75)).fixedSize(horizontal: false, vertical: true)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }.padding(.horizontal, 16).padding(.vertical, 14).background(RoundedRectangle(cornerRadius: 18).fill(nightBlue))
        }
        if heart.count > 1, let lo = heart.map(\.bpm).min(), let hi = heart.map(\.bpm).max() {
            CardHead(T("tuup_ed_beats")) { Note(T("tuup_ed_from_to", lo, hi)) }
            HeartStretch(heart: heart, from: start, to: nap.endTs, start: start, end: nap.endTs, color: Palette.restColor).frame(height: 104)
            HStack { Note(clockOf(start)); Spacer(); Note(clockOf(nap.endTs)) }
        }
        Button(action: onRemove) {
            Text(T("tuup_ed_not_nap")).nt(.headline).frame(maxWidth: .infinity).frame(height: 50).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset))
        }.buttonStyle(TupPress())
    }
}

private func meanHeart(_ heart: [HRSample]) -> Int? {
    heart.isEmpty ? nil : Int((Double(heart.map(\.bpm).reduce(0, +)) / Double(heart.count)).rounded())
}

private struct NapEditor: View {
    let nap: CachedSleepSession
    let onBack: () -> Void
    let onSaved: (CachedSleepSession) -> Void
    let onRemove: () -> Void
    @State private var span: EditSpan
    @State private var heart: [HRSample] = []
    @State private var saving = false

    init(nap: CachedSleepSession, onBack: @escaping () -> Void, onSaved: @escaping (CachedSleepSession) -> Void, onRemove: @escaping () -> Void) {
        self.nap = nap; self.onBack = onBack; self.onSaved = onSaved; self.onRemove = onRemove
        _span = State(initialValue: EditSpan(nap.effectiveStartTs, nap.endTs))
    }

    var body: some View {
        EditorHead(title: T("tuup_ed_title_nap"), onBack: onBack).modifier(HeartOf(span: span, heart: $heart))
        SpanChart(span: $span, heart: heart, color: Palette.restColor)
        VStack(spacing: 0) { SpanSteppers(span: $span) }
        let mean = meanHeart(heart.filter { $0.ts >= span.start && $0.ts <= span.end })
        Totals([(minutesText(span.end - span.start), T("tuup_ed_length_low"))] + (mean.map { [("\($0)", T("tuup_ed_mean_low"))] } ?? []))
        PrimaryPill(T("tuup_ed_save")) {
            if span.start == nap.effectiveStartTs && span.end == nap.endTs { onSaved(nap); return }
            saving = true
            Task { onSaved(await DayEdits.shared.move(nap, span.start, span.end)) }
        }.disabled(saving)
        RemoveButton(text: T("tuup_ed_remove_nap"), action: onRemove)
    }
}

// MARK: - An activity

struct ActivitySheet: View {
    @State private var shown: WorkoutRow
    @State private var editing = Self.startsEditing
    @Environment(\.dismiss) private var dismiss
    init(row: WorkoutRow) { _shown = State(initialValue: row) }

    /// `--demo-sheet edit` opens the editor at once, for a screenshot.
    private static var startsEditing: Bool {
        #if DEBUG
        return CommandLine.arguments.contains("--demo-sheet") && CommandLine.arguments.contains("edit")
        #else
        return false
        #endif
    }

    var body: some View {
        DayPanel {
            if editing { ActivityEditor(row: shown, onBack: { editing = false }, onSaved: { shown = $0; editing = false }, onRemoved: { dismiss() }) }
            else { WorkoutDetailView(row: shown, onEdit: { editing = true }).id("\(shown.startTs)-\(shown.endTs)-\(shown.sport)") }
        }
    }
}

struct ActivityEditor: View {
    let row: WorkoutRow
    let onBack: () -> Void
    let onSaved: (WorkoutRow) -> Void
    let onRemoved: () -> Void
    @State private var span: EditSpan
    @State private var heart: [HRSample] = []
    @State private var sport: String
    @State private var distance: String
    @State private var saving = false
    /// Not moved, the figures on the record stay as they are; moved, they follow the finger.
    @State private var score: ManualWorkoutRescore.Scored?
    private let written: String
    private let units: UnitSystem
    private let sports: [String]
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    private static let common = ["Running", "Walking", "Cycling", "Strength Training", "Swimming", "Rowing", "Yoga", "HIIT", "CrossFit", "Hiking", "Tennis"]

    init(row: WorkoutRow, onBack: @escaping () -> Void, onSaved: @escaping (WorkoutRow) -> Void, onRemoved: @escaping () -> Void) {
        self.row = row; self.onBack = onBack; self.onSaved = onSaved; self.onRemoved = onRemoved
        let d = UserDefaults.standard
        let system = UnitPrefs.resolveDistance(system: UnitSystem(rawValue: d.string(forKey: UnitPrefs.systemKey) ?? "") ?? .metric,
                                               override: d.string(forKey: UnitPrefs.distanceSystemKey) ?? "")
        units = system
        let text = row.distanceM.map { String(format: "%.1f", locale: .current, Self.inUnit($0, system)) } ?? ""
        written = text
        var seen = Set<String>()
        sports = ([row.sport] + RecentSportsPrefs.recent() + Self.common).filter { seen.insert(WorkoutSource.displaySport($0).lowercased()).inserted }
        _span = State(initialValue: EditSpan(row.startTs, row.endTs))
        _sport = State(initialValue: row.sport)
        _distance = State(initialValue: text)
    }

    private static func inUnit(_ meters: Double, _ units: UnitSystem) -> Double {
        units == .imperial ? UnitFormatter.kmToMiles(meters / 1000) : meters / 1000
    }
    private var moved: Bool { span.start != row.startTs || span.end != row.endTs }
    private var byDistance: Bool {
        row.distanceM != nil || WorkoutCatalog.all.contains { $0.isDistanceSport && $0.name.caseInsensitiveCompare(sport) == .orderedSame }
    }

    private var totals: [(String, String)] {
        var out = [(minutesText(span.end - span.start), T("tuup_ed_length_low"))]
        if let hr = score?.avgHr ?? row.avgHr { out.append(("\(hr)", T("tuup_ed_mean_low"))) }
        if let kcal = score == nil ? row.energyKcal : score?.kcal { out.append(("\(Int(kcal.rounded()))", "kcal")) }
        if let strain = score == nil ? row.strain : score?.strain {
            out.append((UnitFormatter.effortDisplay(strain, scale: UnitPrefs.resolveEffortScale(scaleRaw)), T("tuup_ed_effort_low")))
        }
        return out
    }

    private func save() {
        var meters: Double?
        if byDistance {
            if distance == written { meters = row.distanceM }
            else if let v = Double(distance.replacingOccurrences(of: ",", with: ".")), v > 0 { meters = v / Self.inUnit(1, units) }
        }
        if !moved && sport == row.sport && meters == row.distanceM { onBack(); return }
        saving = true
        if sport != row.sport { RecentSportsPrefs.recordSelection(sport) }
        Task { onSaved(await DayEdits.shared.change(row, span.start, span.end, sport: sport, distanceM: meters)) }
    }

    var body: some View {
        EditorHead(title: T("tuup_ed_title"), onBack: onBack).modifier(HeartOf(span: span, heart: $heart))
            .task(id: "\(span.start)-\(span.end)-\(heart.count)") {
                guard moved else { score = nil; return }
                try? await Task.sleep(for: .milliseconds(90))
                guard !Task.isCancelled else { return }
                let s = await DayEdits.shared.score(heart, span.start, span.end)
                if !Task.isCancelled { score = s }
            }
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) { ForEach(sports, id: \.self) { chip($0) } }
        }
        SpanChart(span: $span, heart: heart, color: Palette.effortColor)
        VStack(spacing: 0) {
            SpanSteppers(span: $span)
            if byDistance {
                RowLine()
                DistanceField(text: $distance, unit: UnitFormatter.distanceUnit(units))
            }
        }
        Totals(totals)
        PrimaryPill(T("tuup_ed_save"), action: save).disabled(saving)
        RemoveButton(text: T("tuup_ed_remove")) {
            DayEdits.shared.remove(row)
            onRemoved()
        }
    }

    private func chip(_ s: String) -> some View {
        let on = s == sport
        return Button { sport = s } label: {
            Text(WorkoutSource.displaySport(s)).nt(.headline, on ? Palette.surfaceBase : Palette.textPrimary).lineLimit(1).fixedSize()
                .padding(.horizontal, 16).frame(height: 44).background(RoundedRectangle(cornerRadius: 14).fill(on ? Palette.accent : Palette.surfaceInset))
        }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
    }
}

// MARK: - Pieces of the editor

/// The stretch being edited inside the window its chart shows.
struct EditSpan: Equatable {
    private(set) var start: Int
    private(set) var end: Int
    private(set) var from: Int
    private(set) var to: Int
    private let now: Int
    private static let margin = 1_800

    init(_ start: Int, _ end: Int, now: Int = Int(Date().timeIntervalSince1970)) {
        self.start = start; self.end = end; self.now = now
        from = start - Self.margin
        to = max(end, min(end + Self.margin, now))
    }

    /// Never inverted, never past now, never over a day.
    mutating func set(_ s: Int, _ e: Int) {
        if e - s < 60 || e - s > 86_400 || (e > now && e > end) { return }
        start = s
        end = e
        if s < from { from = s - Self.margin }
        if e > to { to = max(e, min(e + Self.margin, now)) }
    }

    /// The finger at `at` pulls one end, on whole minutes, and stays inside the window.
    mutating func pull(first: Bool, _ at: Int) {
        let t = Int((Double(at) / 60).rounded()) * 60
        if first { set(min(max(t, from), max(from, end - 60)), end) } else { set(start, max(min(t, to), min(to, start + 60))) }
    }

    /// A clock time picked for one end, on the day that keeps the stretch together.
    mutating func pick(first: Bool, _ time: Date, _ cal: Calendar = .current) {
        let hm = cal.dateComponents([.hour, .minute], from: time)
        let base = Date(timeIntervalSince1970: Double(first ? end : start))
        guard let t = cal.date(bySettingHour: hm.hour ?? 0, minute: hm.minute ?? 0, second: 0, of: base) else { return }
        let at = Int(t.timeIntervalSince1970)
        func shifted(_ days: Int) -> Int { cal.date(byAdding: .day, value: days, to: t).map { Int($0.timeIntervalSince1970) } ?? at }
        if first { set(at < end ? at : shifted(-1), end) } else { set(start, at > start ? at : shifted(1)) }
    }
}

/// Reads the heart rate of the window on screen.
private struct HeartOf: ViewModifier {
    let span: EditSpan
    @Binding var heart: [HRSample]
    @EnvironmentObject private var repo: Repository
    func body(content: Content) -> some View {
        content.task(id: "\(span.from)-\(span.to)") {
            let read = await repo.hrSamples(from: span.from, to: span.to, limit: 100_000)
            if !Task.isCancelled { heart = read }
        }
    }
}

private struct EditorHead: View {
    let title: String
    let onBack: () -> Void
    var body: some View {
        HStack(spacing: 0) {
            TupBack(action: onBack)
            Text(title).nt(.headline).frame(maxWidth: .infinity).accessibilityAddTraits(.isHeader)
            Color.clear.frame(width: 44, height: 44)
        }
    }
}

private struct SpanChart: View {
    @Binding var span: EditSpan
    let heart: [HRSample]
    let color: Color
    var body: some View {
        if heart.count >= 2 {
            VStack(alignment: .leading, spacing: 0) {
                Text(T("tuup_ed_drag")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).padding(.bottom, 10)
                HeartStretch(heart: heart, from: span.from, to: span.to, start: span.start, end: span.end, color: color) { first, at in span.pull(first: first, at) }
                    .frame(height: 120)
                HStack { Note(clockOf(span.from)); Spacer(); Note(clockOf(span.to)) }.padding(.top, 6)
            }.padding(.horizontal, 14).padding(.vertical, 12).background(RoundedRectangle(cornerRadius: 18).fill(Palette.surfaceBase))
        }
    }
}

/// The heart over `from`..`to` with `start`..`end` lit. With `onPull` its two ends follow the finger.
struct HeartStretch: View {
    private let points: [(t: Int, b: Double)]
    let from: Int
    let to: Int
    let start: Int
    let end: Int
    let color: Color
    let onPull: ((Bool, Int) -> Void)?
    @State private var first: Bool?

    init(heart: [HRSample], from: Int, to: Int, start: Int, end: Int, color: Color, onPull: ((Bool, Int) -> Void)? = nil) {
        // One point a half minute: a second each is noise at this size.
        let halves: [Int: [HRSample]] = Dictionary(grouping: heart) { $0.ts / 30 }
        points = halves.keys.sorted().map { k in
            let beats = (halves[k] ?? []).map(\.bpm)
            return (t: k * 30 + 15, b: Double(beats.reduce(0, +)) / Double(max(beats.count, 1)))
        }
        self.from = from; self.to = to; self.start = start; self.end = end; self.color = color; self.onPull = onPull
    }

    var body: some View {
        GeometryReader { g in
            let chart = Canvas { ctx, size in draw(ctx, size) }
            if let onPull {
                chart.contentShape(Rectangle()).gesture(DragGesture(minimumDistance: 6).onChanged { v in
                    func at(_ x: CGFloat) -> Int { from + Int(x / max(1, g.size.width) * CGFloat(to - from)) }
                    let near = at(v.startLocation.x)
                    let side = first ?? (abs(near - start) < abs(near - end))
                    first = side
                    onPull(side, at(v.location.x))
                }.onEnded { _ in first = nil })
            } else { chart }
        }
    }

    private func draw(_ ctx: GraphicsContext, _ size: CGSize) {
        guard points.count >= 2, to > from else { return }
        let lo = (points.map(\.b).min() ?? 0) - 2, hi = (points.map(\.b).max() ?? 1) + 2
        func x(_ t: Int) -> CGFloat { CGFloat(t - from) / CGFloat(to - from) * size.width }
        func y(_ b: Double) -> CGFloat { size.height - 6 - CGFloat((b - lo) / (hi - lo)) * (size.height - 12) }
        var line = Path()
        var whole = true
        for (i, p) in points.enumerated() {
            let at = CGPoint(x: x(p.t), y: y(p.b))
            if i == 0 { line.move(to: at) } else if p.t - points[i - 1].t > 300 { line.move(to: at); whole = false } else { line.addLine(to: at) }
        }
        let a = min(max(x(start), 0), size.width), b = min(max(x(end), 0), size.width)
        let lit = CGRect(x: a, y: 0, width: max(0, b - a), height: size.height)
        if onPull != nil {
            ctx.fill(Path(lit), with: .color(color.opacity(0.2)))
            ctx.stroke(line, with: .color(Palette.textTertiary), lineWidth: 2)
        } else if whole, let p = points.first, let q = points.last {
            var under = line
            under.addLine(to: CGPoint(x: x(q.t), y: size.height))
            under.addLine(to: CGPoint(x: x(p.t), y: size.height))
            under.closeSubpath()
            ctx.fill(under, with: .color(color.opacity(0.2)))
        }
        ctx.drawLayer { layer in
            layer.clip(to: Path(lit))
            layer.stroke(line, with: .color(color), lineWidth: 2.5)
        }
        guard onPull != nil else { return }
        for g in [a, b] {
            ctx.fill(Path(CGRect(x: g - 1, y: 0, width: 2, height: size.height)), with: .color(Palette.textPrimary))
            ctx.fill(Path(ellipseIn: CGRect(x: g - 9, y: size.height / 2 - 9, width: 18, height: 18)), with: .color(Palette.textPrimary))
        }
    }
}

private struct SpanSteppers: View {
    @Binding var span: EditSpan
    var body: some View {
        SpanStepper(name: T("tuup_ed_start"), at: span.start, move: { span.set(span.start + $0, span.end) }) { span.pick(first: true, $0) }
        RowLine()
        SpanStepper(name: T("tuup_ed_end"), at: span.end, move: { span.set(span.start, span.end + $0) }) { span.pick(first: false, $0) }
    }
}

/// One minute a tap; the time itself opens the clock for a jump.
private struct SpanStepper: View {
    let name: String
    let at: Int
    let move: (Int) -> Void
    let pick: (Date) -> Void
    @State private var clock = false
    var body: some View {
        HStack(spacing: 0) {
            Text(name).nt(.body).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            StepButton(icon: "TupMinus", label: "\(name): \(T("tuup_mo_earlier"))") { move(-60) }
            Button { clock = true } label: {
                Text(clockOf(at)).nt(.number(21)).lineLimit(1).frame(minWidth: 80, minHeight: 48).contentShape(Rectangle())
            }.buttonStyle(.plain).popover(isPresented: $clock) {
                DatePicker("", selection: Binding(get: { Date(timeIntervalSince1970: Double(at)) }, set: pick), displayedComponents: .hourAndMinute)
                    .datePickerStyle(.wheel).labelsHidden().padding(12).presentationCompactAdaptation(.popover)
            }
            StepButton(icon: "TupPlus", label: "\(name): \(T("tuup_mo_later"))") { move(60) }
        }.frame(height: 58)
    }
}

private struct DistanceField: View {
    @Binding var text: String
    let unit: String
    var body: some View {
        HStack(spacing: 8) {
            Text(T("tuup_ed_distance")).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
            TextField("", text: Binding(get: { text }, set: { v in if v.count <= 6 && v.allSatisfy({ $0.isNumber || $0 == "," || $0 == "." }) { text = v } }))
                .keyboardType(.decimalPad).multilineTextAlignment(.center).font(StrandFont.number(19)).foregroundStyle(Palette.textPrimary).tint(Palette.accent)
                .frame(width: 88, height: 46).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset)).accessibilityLabel(T("tuup_ed_distance"))
            Note(unit)
        }.frame(height: 58)
    }
}

private struct Totals: View {
    let figures: [(String, String)]
    init(_ figures: [(String, String)]) { self.figures = figures }
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(figures.enumerated()), id: \.offset) { _, f in
                VStack(spacing: 0) {
                    Text(f.0).nt(.number(19)).lineLimit(1).minimumScaleFactor(0.7)
                    Text(f.1).nt(.caption, Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8)
                }.frame(maxWidth: .infinity)
            }
        }.padding(.horizontal, 6).padding(.vertical, 12).background(RoundedRectangle(cornerRadius: 18).fill(Palette.surfaceBase))
    }
}

private struct RemoveButton: View {
    let text: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                TIcon("DeleteOutline", 20, Palette.statusCritical)
                Text(text).nt(.headline, Palette.statusCritical)
            }.frame(maxWidth: .infinity).frame(height: 48).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

// MARK: - The way back

/// "Removed · Undo" for a few seconds over whatever screen is open.
struct DayUndoStrip: View {
    @ObservedObject private var edits = DayEdits.shared
    var body: some View {
        ZStack {
            if let u = edits.undo {
                HStack(spacing: 0) {
                    Text(u.message).nt(.body, Palette.surfaceBase).frame(maxWidth: .infinity, alignment: .leading)
                    Button { edits.takeBack() } label: {
                        Text(T("tuup_ed_undo")).nt(.headline, Palette.surfaceBase).padding(.horizontal, 14).frame(minHeight: 44).contentShape(Rectangle())
                    }.buttonStyle(.plain)
                }
                .padding(.leading, 18).padding(.trailing, 6).frame(minHeight: 54).background(RoundedRectangle(cornerRadius: 16).fill(Palette.textPrimary))
                .padding(.horizontal, TM.screenPadding).padding(.vertical, 10).transition(.opacity)
                .task(id: u.id) {
                    try? await Task.sleep(for: .seconds(8))
                    if !Task.isCancelled { edits.forget(u) }
                }
            }
        }.animation(poseStill ? nil : .easeInOut(duration: 0.2), value: edits.undo?.id)
    }
}

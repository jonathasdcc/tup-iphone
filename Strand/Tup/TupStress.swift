import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The cards of the Stress page. They only say and draw what DaytimeStress and StressModel worked out.

/// The same three words as the card on Today.
private func bandWord(_ band: StressBand) -> String {
    let word: String
    switch band {
    case .low: word = T("tuup_low")
    case .medium: word = T("tuup_medium")
    case .high: word = T("tuup_high")
    }
    return word.prefix(1).uppercased() + word.dropFirst()
}

private func hourLabel(_ hour: Int) -> String { "\(((hour % 24) + 24) % 24)h" }

/// Text that may take as many lines as it needs.
private struct Words: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View { Text(text).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true) }
}

// MARK: - One figure a day

/// The mean of each day's curve. It is what the card on Today and the Stress page show live, kept so the trend and
/// the past days say the same.
@MainActor enum StressDaily {
    private static let key = "stress_day"
    private static let daysBack = 14
    /// The heart rate each day was last worked out from, so an unchanged day is not read again.
    private static var seen: [String: String] = [:]

    /// Every day we have a figure for. A figure imported from elsewhere wins its day.
    static func read(_ repo: Repository) async -> [(day: String, value: Double)] {
        let kept = (try? await repo.storeHandle()?.metricSeries(deviceId: TrendsStore.source, key: key, from: "0000-01-01", to: "9999-12-31")) ?? []
        var all = Dictionary(kept.map { ($0.day, $0.value) }, uniquingKeysWith: { _, last in last })
        for p in await repo.series(key: "stress", source: "my-whoop") { all[p.day] = p.value }
        return all.map { (day: $0.key, value: min(3, max(0, $0.value))) }.sorted { $0.day < $1.day }
    }

    /// Stores the last two weeks' figures where the heart rate has moved since.
    static func keep(_ repo: Repository, personal: Bool) async {
        let cal = Calendar.current, now = Date()
        var rows: [MetricPoint] = []
        let start = await BeforeTheApp.start(repo)
        for back in 0...daysBack {
            guard !Task.isCancelled, let day = cal.date(byAdding: .day, value: -back, to: cal.startOfDay(for: now)), let next = cal.date(byAdding: .day, value: 1, to: day) else { break }
            let end = min(now, next.addingTimeInterval(-1))
            guard let mark = await repo.hrFingerprint(from: Int(day.timeIntervalSince1970), to: Int(end.timeIntervalSince1970)), mark.count > 0 else { continue }
            let name = Repository.localDayKey(day)
            if start?.hides(name) == true { continue }
            let id = "\(personal)|\(name)", stamp = "\(mark.count)|\(mark.maxTs)"
            if seen[id] == stamp { continue }
            guard let curve = await StressDayCurve.today(repo: repo, now: end, personalBaseline: personal) else { continue }
            if let mean = TupRules.stressMean(curve.result.timeline.map(\.level)) { rows.append(MetricPoint(day: name, key: key, value: mean)) }
            seen[id] = stamp
        }
        if !rows.isEmpty { _ = try? await repo.storeHandle()?.upsertMetricSeries(rows, deviceId: TrendsStore.source) }
    }
}

// MARK: - Where you are

struct StressNowCard: View {
    let score: Double
    let fromDay: Bool
    let nightWords: String?
    let last: DaytimeStress.HourPoint?

    private var words: String {
        if let nightWords { return nightWords }
        switch StressBand(score: score) {
        case .low: return T("tuup_st_low")
        case .medium: return T("tuup_st_medium")
        case .high: return T("tuup_st_high")
        }
    }
    var body: some View {
        let band = StressBand(score: score)
        TCard {
            VStack(alignment: .leading, spacing: 12) {
                Note(fromDay ? T("tuup_st_so_far") : T("tuup_st_from_night"))
                HStack {
                    ValueUnit(oneDecimal(score), T("l10n_stress_screen_of_3_46203495"), 48)
                    Spacer(minLength: 8)
                    ZoneWord(bandWord(band), StressRamp.color(score), good: band != .high)
                }
                ZoneBar(zones: [StressRamp.calm, StressRamp.steady, StressRamp.tense].map { TZone(share: 1 / 3, color: $0) }, at: CGFloat(score / 3),
                        marks: [ZoneMark(at: 2 / 3, text: oneDecimal(DaytimeStress.highBandFloor))], hint: T("tuup_st_lower_better"), thick: 14)
                Text(words).nt(.body).fixedSize(horizontal: false, vertical: true)
                if let last, let level = last.level {
                    RowLine()
                    HStack {
                        Note(TupRules.stressIsNow(last.startTs) ? T("tuup_st_now") : T("tuup_st_last", clockOf(last.startTs)))
                        Spacer(minLength: 8)
                        Text("\(oneDecimal(level)) · \(bandWord(StressBand(score: level)))").nt(NT.bodyNumber.bold(), StressRamp.color(level)).lineLimit(1)
                    }
                }
            }
        }
    }
}

// MARK: - Why

/// How the scored hours split between the three levels, and what the day's number comes down to.
struct StressHours {
    let calm: Int
    let medium: Int
    let high: Int
    var total: Int { calm + medium + high }
    init(_ day: DaytimeStress.Result) {
        calm = day.scored.filter { ($0.level ?? 0) < 1 }.count
        high = day.scored.filter { ($0.level ?? 0) >= DaytimeStress.highBandFloor }.count
        medium = day.scored.count - calm - high
    }
    /// `peak` is the highest point of the line as drawn, reached `at`.
    func why(peak: Double, at: String) -> String {
        if high > 0 { return high == 1 ? T("tuup_st_why_high_one", at) : T("tuup_st_why_high_many", high, at) }
        if peak >= DaytimeStress.highBandFloor { return T("tuup_st_why_short", at) }
        return medium >= calm ? T("tuup_st_why_medium") : T("tuup_st_why_calm")
    }
}

private func peakOf(_ day: DaytimeStress.Result) -> DaytimeStress.HourPoint? { day.timeline.filter { $0.level != nil }.max { ($0.level ?? 0) < ($1.level ?? 0) } }

struct StressWhyCard: View {
    let score: Double
    let day: DaytimeStress.Result
    var body: some View {
        let hours = StressHours(day)
        let peak = peakOf(day)
        TCard {
            VStack(alignment: .leading, spacing: 12) {
                CardHead(T("tuup_wy_title", oneDecimal(score)))
                Words(hours.why(peak: peak?.level ?? 0, at: "\(peak?.hour ?? 0)h"))
                row(.low, StressRamp.calm, hours.calm, hours.total)
                row(.medium, StressRamp.steady, hours.medium, hours.total)
                row(.high, StressRamp.tense, hours.high, hours.total)
                if day.activityMaskedHours > 0 {
                    Words(day.activityMaskedHours == 1 ? T("tuup_st_moving_one") : T("tuup_st_moving_many", day.activityMaskedHours))
                }
            }
        }
    }
    private func row(_ band: StressBand, _ color: Color, _ hours: Int, _ total: Int) -> some View {
        HStack(spacing: 10) {
            Text(bandWord(band)).nt(.subhead).lineLimit(1).frame(width: 56, alignment: .leading)
            GeometryReader { g in
                ZStack(alignment: .leading) {
                    Capsule().fill(Palette.surfaceInset)
                    if total > 0, hours > 0 { Capsule().fill(color).frame(width: max(10, g.size.width * CGFloat(hours) / CGFloat(total))) }
                }
            }.frame(height: 10)
            Text("\(hours)h").nt(.captionNumber).lineLimit(1).frame(width: 32, alignment: .trailing)
        }.accessibilityElement(children: .combine)
    }
}

// MARK: - Through the day

struct StressDayCard: View {
    let day: DaytimeStress.Result
    var body: some View {
        let peak = peakOf(day)
        let points = day.timeline.map { StressPoint(ts: Int64($0.startTs), level: $0.level, moving: $0.maskedForActivity) }
        TCard {
            VStack(alignment: .leading, spacing: 12) {
                CardHead(T("tuup_st_in_day")) {
                    if let peak, let level = peak.level {
                        Text(T("stress_peak_summary", oneDecimal(level), hourLabel(peak.hour))).nt(.captionNumber, StressRamp.color(level))
                    }
                }
                StressLine(points: points)
                if let lo = day.timeline.first?.hour, let hi = day.timeline.last?.hour {
                    HStack {
                        Text(hourLabel(lo)).nt(.footnote, Palette.textSecondary)
                        Spacer()
                        Text(hourLabel((lo + hi) / 2)).nt(.footnote, Palette.textSecondary)
                        Spacer()
                        Text(hourLabel(hi)).nt(.footnote, Palette.textSecondary)
                    }.padding(.leading, axisWidth)
                }
                if StressTrace.bridged(points).contains(where: \.estimated) { Legend(T("tuup_estimate"), Palette.metricCyan) }
                // Where the curve stops, only when it is far enough behind the clock to look broken.
                if let last = day.timeline.last(where: { $0.level != nil })?.startTs, Int(Date().timeIntervalSince1970) - last >= 9_000 {
                    Text(T("tuup_st_until", clockOf(last))).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
}

private let axisWidth: CGFloat = 22

/// The day's line on the fixed 0 to 3 scale, coloured by its level. A finger sideways, or a touch, reads a moment.
private struct StressLine: View {
    let points: [StressPoint]
    @State private var at: Int64?
    @State private var width: CGFloat = 1
    @State private var sliding = false

    var body: some View {
        if points.count >= 2, let first = points.first, let last = points.last {
            let span = max(1, last.ts - first.ts)
            Canvas { ctx, size in draw(&ctx, size, first.ts, span) }
                .frame(height: 140)
                .background(GeometryReader { g in Color.clear.onAppear { width = g.size.width }.onChange(of: g.size.width) { _, w in width = w } })
                .contentShape(Rectangle())
                .onTapGesture { p in read(p.x, first.ts, span) }
                .highPriorityGesture(DragGesture(minimumDistance: 12).onChanged { v in
                    if !sliding { guard abs(v.translation.width) > abs(v.translation.height) else { return }; sliding = true }
                    read(v.location.x, first.ts, span)
                }.onEnded { _ in sliding = false; at = nil })
                .accessibilityElement().accessibilityLabel(T("tuup_st_in_day"))
                .accessibilityValue(points.compactMap { p in p.level.map { "\(clockOf(Int(p.ts))) \(oneDecimal($0))" } }.joined(separator: ", "))
        }
    }

    private func read(_ x: CGFloat, _ from: Int64, _ span: Int64) {
        let f = min(1, max(0, (x - axisWidth) / max(1, width - axisWidth)))
        at = from + Int64(Double(f) * Double(span))
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, _ from: Int64, _ span: Int64) {
        let pad: CGFloat = 8
        let usable = size.height - pad * 2, chart = size.width - axisWidth
        func x(_ ts: Int64) -> CGFloat { axisWidth + chart * CGFloat(Double(ts - from) / Double(span)) }
        func y(_ level: Double) -> CGFloat { pad + CGFloat(1 - min(1, max(0, level / 3))) * usable }
        drawLevels(ctx, size, y)

        let drawn = StressTrace.bridged(points)
        let measured = drawn.filter { !$0.estimated }
        let up = GraphicsContext.Shading.linearGradient(StressRamp.gradient, startPoint: CGPoint(x: 0, y: pad + usable), endPoint: CGPoint(x: 0, y: pad))
        var runs: [[StressTrace.Drawn]] = []
        for p in measured {
            if let before = runs.last?.last, p.ts - before.ts <= StressTrace.coverSeconds { runs[runs.count - 1].append(p) } else { runs.append([p]) }
        }
        for (i, run) in runs.enumerated() {
            let pts = run.map { CGPoint(x: x($0.ts), y: y($0.level)) }
            if i + 1 < runs.count, let a = pts.last, let b = runs[i + 1].first { drawEstimate(&ctx, a, CGPoint(x: x(b.ts), y: y(b.level)), 2, bottom: size.height - pad) }
            guard pts.count >= 2 else {
                ctx.fill(Path(ellipseIn: CGRect(x: pts[0].x - 2.5, y: pts[0].y - 2.5, width: 5, height: 5)), with: .color(StressRamp.color(run[0].level)))
                continue
            }
            let line = Path { $0.addLines(pts) }
            var under = line
            under.addLine(to: CGPoint(x: pts[pts.count - 1].x, y: size.height - pad))
            under.addLine(to: CGPoint(x: pts[0].x, y: size.height - pad))
            under.closeSubpath()
            var faint = ctx
            faint.opacity = 0.2
            faint.fill(under, with: up)
            ctx.stroke(line, with: up, style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
        }
        guard let at, let p = drawn.min(by: { abs($0.ts - at) < abs($1.ts - at) }) else { return }
        drawTip(ctx, size, p, CGPoint(x: x(p.ts), y: y(p.level)), pad)
    }

    private func drawTip(_ ctx: GraphicsContext, _ size: CGSize, _ p: StressTrace.Drawn, _ c: CGPoint, _ pad: CGFloat) {
        ctx.stroke(straight(CGPoint(x: c.x, y: pad), CGPoint(x: c.x, y: size.height - pad)), with: .color(Palette.textSecondary), style: StrokeStyle(lineWidth: 1.5, dash: [3, 2]))
        for (r, color) in [(5.0, p.estimated ? Palette.metricCyan : StressRamp.color(p.level)), (2.5, Color.white)] {
            ctx.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(color))
        }
        let text = ctx.resolve(Text((p.estimated ? "≈ " : "") + "\(clockOf(Int(p.ts))) · \(oneDecimal(p.level))").nt(NT.caption.bold()))
        let s = text.measure(in: CGSize(width: 400, height: 60))
        let w = s.width + 20, h: CGFloat = 23
        let box = CGRect(x: min(max(axisWidth, c.x - w / 2), size.width - w), y: max(pad, c.y - h - 10), width: w, height: h)
        ctx.fill(Path(roundedRect: box, cornerRadius: h / 2), with: .color(Palette.surfaceInset))
        ctx.draw(text, at: CGPoint(x: box.midX, y: box.midY))
    }
}

/// The four levels with their numbers; the one where stress begins to weigh is dashed.
private func drawLevels(_ ctx: GraphicsContext, _ size: CGSize, _ y: (Double) -> CGFloat) {
    for l in 0...3 {
        let at = y(Double(l))
        let line = straight(CGPoint(x: axisWidth, y: at), CGPoint(x: size.width, y: at))
        if Double(l) == DaytimeStress.highBandFloor {
            ctx.stroke(line, with: .color(StressRamp.tense.opacity(0.7)), style: StrokeStyle(lineWidth: 1.5, dash: [4, 4]))
        } else {
            ctx.stroke(line, with: .color(Palette.hairline), lineWidth: 1)
        }
        label(ctx, size, "\(l)", .footnote, Palette.textSecondary, 14, at, 1)
    }
}

// MARK: - The night

struct StressNightCard: View {
    let model: StressModel
    let inScore: Bool
    var body: some View {
        TCard {
            CardHead(T("tuup_st_night")).padding(.bottom, 6)
            if let heart = model.rhrToday { row("FavoriteBorderOutline", T("tuup_resting"), "\(heart)", "bpm", model.rhrDelta, higherIsCalm: false) }
            if model.rhrToday != nil, model.hrvToday != nil { RowLine() }
            if let hrv = model.hrvToday { row("MonitorHeartOutline", T("tuup_hrv"), "\(whole(hrv))", "ms", model.hrvDelta, higherIsCalm: true) }
            Words(inScore ? T("tuup_st_night_in") : T("tuup_st_night_out")).padding(.top, 4)
        }
    }
    /// `delta` is against the mean of the 30 days before; nil while there is nothing to compare with.
    private func row(_ icon: String, _ name: String, _ value: String, _ unit: String, _ delta: Double?, higherIsCalm: Bool) -> some View {
        HStack(spacing: 12) {
            TIcon(icon, 20, Palette.textSecondary)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).nt(.body).lineLimit(1)
                if let delta {
                    let same = abs(delta) < 0.5, by = whole(abs(delta))
                    Note(same ? T("tuup_st_same") : (delta > 0 ? T("tuup_st_above", by) : T("tuup_st_below", by)),
                         !same && (delta > 0) == higherIsCalm ? Palette.chargeColor : Palette.textSecondary)
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
            ValueUnit(value, unit, 22)
        }.frame(minHeight: 56).accessibilityElement(children: .combine)
    }
}

// MARK: - Your days

struct StressDaysCard: View {
    let model: StressModel
    let own: Double?
    let today: String
    @State private var range: ExploreRange = .month
    @State private var picked: String?

    private var points: [(day: String, value: Double)] {
        let all = model.dayTrend.map { p in p.day == today && own != nil ? (day: p.day, value: own!) : p }
        guard let days = range.days else { return all }
        let slice = Array(all.suffix(days))
        return slice.count >= 2 ? slice : all
    }
    var body: some View {
        let points = self.points
        TCard {
            VStack(alignment: .leading, spacing: 14) {
                CardHead(T("tuup_st_days")) {
                    if let p = points.first(where: { $0.day == picked }) {
                        Text("\(dayAndMonth(p.day)) · \(oneDecimal(p.value))").nt(.captionNumber, StressRamp.color(p.value))
                    }
                }
                if points.count < 2 {
                    Words(T("tuup_st_days_wait"))
                } else {
                    TupSegments([ExploreRange.week, .month, .quarter, .half, .year, .all], range, label: { $0.label }) { range = $0; picked = nil }
                    StressDayBars(points: points, picked: picked) { picked = $0 }
                    HStack(alignment: .top, spacing: 0) {
                        Group {
                            Labelled(T("tuup_st_mean"), oneDecimal(points.map(\.value).reduce(0, +) / Double(points.count)))
                            Labelled(T("tuup_st_calm_days"), model.calmTimeValue)
                            Labelled(T("tuup_st_counted"), "\(points.count)")
                        }.frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
            }
        }
    }
}

/// One bar a day on the whole 0 to 3 scale. A day without the strap stays empty. Touch or slide to read one.
private struct StressDayBars: View {
    let points: [(day: String, value: Double)]
    let picked: String?
    let onPick: (String) -> Void
    @State private var width: CGFloat = 1
    @State private var sliding = false

    var body: some View {
        let first = DayKey.epochDay(points[0].day) ?? 0
        let at = points.map { (DayKey.epochDay($0.day) ?? first) - first }
        let slots = (at.last ?? 0) + 1
        VStack(spacing: 6) {
            Reveal(ms: 700) { t in Canvas { ctx, size in draw(ctx, size, t, at, slots) } }
                .frame(height: 150)
                .background(GeometryReader { g in Color.clear.onAppear { width = g.size.width }.onChange(of: g.size.width) { _, w in width = w } })
                .contentShape(Rectangle())
                .onTapGesture { p in read(p.x, at, slots) }
                .highPriorityGesture(DragGesture(minimumDistance: 12).onChanged { v in
                    if !sliding { guard abs(v.translation.width) > abs(v.translation.height) else { return }; sliding = true }
                    read(v.location.x, at, slots)
                }.onEnded { _ in sliding = false })
                .accessibilityElement().accessibilityLabel(T("tuup_st_days"))
            HStack {
                Text(dayAndMonth(points[0].day)).nt(.footnote, Palette.textSecondary)
                Spacer()
                Text(dayAndMonth(points[points.count - 1].day)).nt(.footnote, Palette.textSecondary)
            }.padding(.leading, axisWidth)
        }
    }
    private func read(_ x: CGFloat, _ at: [Int], _ slots: Int) {
        let slot = min(slots - 1, max(0, Int((x - axisWidth) / max(1, width - axisWidth) * CGFloat(slots))))
        if let i = at.indices.min(by: { abs(at[$0] - slot) < abs(at[$1] - slot) }) { onPick(points[i].day) }
    }
    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ at: [Int], _ slots: Int) {
        let pad: CGFloat = 8
        func y(_ v: Double) -> CGFloat { pad + (size.height - pad * 2) * CGFloat(1 - v / 3) }
        drawLevels(ctx, size, y)
        let step = (size.width - axisWidth) / CGFloat(slots)
        let wide = min(22, max(1, step * 0.68))
        for (i, p) in points.enumerated() {
            let tall = max(2, (y(0) - y(p.value)) * t)
            let box = CGRect(x: axisWidth + step * (CGFloat(at[i]) + 0.5) - wide / 2, y: y(0) - tall, width: wide, height: tall)
            ctx.fill(Path(roundedRect: box, cornerRadius: min(wide / 2, 3)), with: .color(StressRamp.color(p.value).opacity(picked != nil && picked != p.day ? 0.35 : 1)))
        }
    }
}

// MARK: - Details

/// Everything that explains the number without being needed to read it, closed until asked for.
struct StressDetailsCard: View {
    let index: StressIndex.Components?
    let bands: HRVFreqDomain.Bands?
    let personal: Bool
    @State private var open = false

    var body: some View {
        TCard {
            Button { withAnimation(poseStill ? nil : .easeInOut(duration: 0.25)) { open.toggle() } } label: {
                HStack {
                    Text(T("tuup_st_more")).nt(.headline)
                    Spacer(minLength: 8)
                    TIcon("KeyboardArrowDown", 22, Palette.textSecondary).rotationEffect(.degrees(open ? 180 : 0))
                }.frame(minHeight: 44).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityValue(open ? T("tuup_st_opened") : T("tuup_st_closed"))
            if open {
                VStack(alignment: .leading, spacing: 14) {
                    level(StressRamp.calm, "0 – 1", .low, T("tuup_le_stress_1"))
                    level(StressRamp.steady, "1 – 2", .medium, T("tuup_le_stress_2"))
                    level(StressRamp.tense, "2 – 3", .high, T("tuup_le_stress_3"))
                    RowLine()
                    Text(T("tuup_st_how")).nt(.headline)
                    Words(personal ? T("tuup_st_how_personal") : T("tuup_st_how_day"))
                    extras
                }.padding(.top, 8)
            }
        }
    }
    @ViewBuilder private var extras: some View {
        let ratio = bands?.lfhf
        let calmPower = (bands?.hf ?? 0) > 0 ? bands?.hf : nil
        if index != nil || ratio != nil || calmPower != nil {
            RowLine()
            Text(T("tuup_st_extra")).nt(.headline)
            if let index { extra(T("tuup_st_baevsky"), "\(whole(index.si))", T("tuup_st_baevsky_n")) }
            if let ratio {
                extra(T("tuup_st_balance"), oneDecimal(ratio), T("tuup_st_balance_n"))
            } else if let calmPower {
                extra(T("tuup_st_hf"), "\(whole(calmPower))", T("tuup_st_hf_n"))
            }
            Words(T("tuup_st_extra_n"))
        }
    }
    private func level(_ color: Color, _ range: String, _ band: StressBand, _ words: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Circle().fill(color).frame(width: 9, height: 9).padding(.top, 6)
            VStack(alignment: .leading, spacing: 0) {
                Text("\(bandWord(band)) · \(range)").nt(.body)
                Words(words)
            }
        }.accessibilityElement(children: .combine)
    }
    private func extra(_ name: String, _ value: String, _ words: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(name).nt(.body)
                Spacer(minLength: 8)
                Text(value).nt(NT.bodyNumber.bold())
            }
            Words(words)
        }.accessibilityElement(children: .combine)
    }
}

/// The recent hours stayed high: what that means, and a way to breathe it down.
struct StressBreatheCard: View {
    let hours: Int
    let onBreathe: () -> Void
    var body: some View {
        TCard {
            CardHead(T("ios_st_sustained"), "WarningAmberOutline", Palette.statusWarning) { Note("\(hours)h", Palette.statusWarning) }
            Words(T("l10n_stress_screen_your_last_day_sustainedrun_hours_have_194825dd", "\(hours)")).padding(.vertical, 12)
            PrimaryPill(T("l10n_stress_screen_start_a_breathe_session_9619e5c0"), action: onBreathe)
        }
    }
}

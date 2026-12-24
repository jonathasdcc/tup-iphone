import StrandDesign
import SwiftUI
import TupTrain
import WhoopProtocol

// The workout while it runs, and how it went. Twin of the Android file TrainRun.kt.

/// Which place of the workout the exercise being chosen goes to; nil is the end.
struct PickPlace: Identifiable {
    let at: Int?
    var id: Int { at ?? -1 }
}

struct RunPage: View {
    let c: TrainContext
    @ObservedObject private var hub = TrainHub.shared
    @AppStorage("workoutKeepScreenOn") private var keepScreenOn = false
    @State private var listing = false
    @State private var ending = false
    @State private var picking: PickPlace?

    var body: some View {
        Group {
            if let s = hub.session {
                if let place = picking { picker(s, place) } else { page(s) }
            } else { Palette.surfaceBase.ignoresSafeArea() }
        }
        .onAppear { if keepScreenOn { ScreenIdle.keepAwake(true) } }
        .onDisappear { if keepScreenOn { ScreenIdle.keepAwake(false) } }
        .onChange(of: hub.session == nil) { _, over in if over, hub.finished == nil { c.back() } }
    }

    private func picker(_ s: Session, _ place: PickPlace) -> some View {
        let old = place.at.flatMap { s.items.indices.contains($0) ? c.catalog[s.items[$0].exercise] : nil }
        return ExercisePicker(c: c, back: { picking = nil }, picking: Picking(
            chosen: Set(s.items.map(\.exercise)), planned: s.items.map { ($0.exercise, $0.sets) }, replacing: old) { e in
                let item = hub.liveItem(e, PlanMaker.defaults(e, rest: c.data.settings.rest))
                hub.change { x, t in place.at.map { x.replace($0, item) } ?? x.add(item, t) }
                picking = nil
            })
    }

    private func page(_ s: Session) -> some View {
        TrainFrame(nil) {
            HStack(spacing: 10) {
                TupBack(action: c.back)
                Text(s.name.isEmpty ? T("tuup_gym_free") : s.name).nt(.title2).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                if let bpm = hub.strap.heart { Heart("\(bpm)") }
                Clock { now in Text(TrainText.clock(max(0, (now - s.startedAt) / 1000))).nt(.number(16), Palette.textSecondary) }
            }.frame(minHeight: 44)
            // One piece per exercise, filled as its sets are done.
            HStack(spacing: 5) {
                ForEach(s.items.indices, id: \.self) { i in
                    FillBar(Double(s.doneIn(i)) / Double(max(1, s.items[i].sets)), i == s.current ? TrainColors.main : Palette.chargeColor, height: 5)
                }
            }
            if !hub.strap.connected && c.data.settings.doubleTap {
                HStack(spacing: 10) {
                    ColorDot(Palette.statusWarning, 9)
                    TrainWords(T("tuup_gym_strap_away"), .subhead, Palette.textPrimary)
                }.padding(12).frame(maxWidth: .infinity, alignment: .leading).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceRaised))
            }
            switch s.phase {
            case .set: SetView(c: c, s: s, strap: hub.strap)
            case .rest: RestView(c: c, s: s, heart: hub.strap.heart)
            case .complete: CompleteView(c: c, s: s) { picking = PickPlace(at: nil) }
            }
            HStack(spacing: 8) {
                QuietButton(T("tuup_gym_exercises"), icon: "TrainList") { listing = true }
                if s.phase != .complete { QuietButton(T("tuup_gym_end")) { ending = true } }
            }
        }
        .sheet(isPresented: $listing) { RunList(c: c) { place in listing = false; if let place { picking = place } } }
        .alert(s.done.isEmpty ? T("tuup_gym_leave_q") : T("tuup_gym_end_q"), isPresented: $ending) {
            if s.done.isEmpty {
                Button(T("tuup_gym_cancel"), role: .cancel) {}
                Button(T("tuup_gym_leave"), role: .destructive) { hub.discard() }
            } else {
                Button(T("tuup_gym_keep_going"), role: .cancel) {}
                Button(T("tuup_gym_end_save")) { hub.finish() }
            }
        } message: { Text(s.done.isEmpty ? T("tuup_gym_leave_n") : T("tuup_gym_end_n", setsWord(s.setsDone))) }
    }
}

/// The time in milliseconds, moving, for clocks on the screen.
private struct Clock<Content: View>: View {
    @ViewBuilder let content: (Int) -> Content
    init(@ViewBuilder content: @escaping (Int) -> Content) { self.content = content }
    var body: some View { TimelineView(.periodic(from: .now, by: 0.2)) { content(Int($0.date.timeIntervalSince1970 * 1000)) } }
}

private struct Heart: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        HStack(spacing: 4) { TIcon("TupPulse", 18, Palette.metricRose); Text(text).nt(.number(17)) }
            .accessibilityElement(children: .ignore).accessibilityLabel("\(T("tuup_gym_heart")) \(text)")
    }
}

private struct SetView: View {
    let c: TrainContext
    let s: Session
    let strap: StrapView

    var body: some View {
        if let item = s.item, let e = c.catalog[item.exercise] {
            head(item, e)
            TrainCard { if item.timed { timer(item) } else { steppers(item, e) }; lastTime(e) }
            TCard(padding: TM.cardPadding) { list(item, e) }
            PrimaryPill(T("tuup_gym_set_done")) { c.hub.setDone() }
            if strap.connected { TrainWords(T(hint(item))).multilineTextAlignment(.center).frame(maxWidth: .infinity) }
        }
    }

    private func hint(_ item: LiveItem) -> String {
        let counts = strap.counting && !item.timed
        if c.data.settings.doubleTap { return counts ? "tuup_gym_tap_count" : "tuup_gym_tap" }
        return counts ? "tuup_gym_counting" : "tuup_gym_strap_on"
    }

    private func head(_ item: LiveItem, _ e: Exercise) -> some View {
        let n = s.doneIn(s.current) + 1
        return HStack(spacing: 14) {
            ExerciseThumb(e, 84)
            VStack(alignment: .leading, spacing: 2) {
                Text(e.name).nt(.title1).lineLimit(2).multilineTextAlignment(.leading)
                Text(T("tuup_gym_set_of", n, max(item.sets, n))).nt(.headline, TrainColors.main)
                MuscleLine(e)
            }.frame(maxWidth: .infinity, alignment: .leading)
        }.tap { c.go(.exercise(e.id)) }
    }

    @ViewBuilder private func timer(_ item: LiveItem) -> some View {
        VStack(spacing: 0) {
            Clock { now in
                let at = max(0, (now - s.phaseStart) / 1000)
                Text(TrainText.clock(at)).nt(.number(60), at >= item.low ? Palette.chargeColor : Palette.textPrimary)
            }
            Text(T("tuup_gym_aim", TrainText.range(item.low, item.high, true))).nt(.body, Palette.textSecondary)
        }.frame(maxWidth: .infinity)
        QuietButton(T("tuup_gym_from_zero")) { c.hub.change { x, t in var y = x; y.phaseStart = t; return y } }
    }

    @ViewBuilder private func steppers(_ item: LiveItem, _ e: Exercise) -> some View {
        let step = c.data.settings.weightStep
        // No weight to choose on a body weight exercise, until someone adds some.
        if e.bodyweight && item.weight == 0 {
            TextLink(T("tuup_gym_add_weight"), icon: "TupPlus") { c.hub.change { x, _ in x.setWeight(step) } }
        } else {
            BigStepper(name: T("tuup_gym_weight"), unit: "kg", value: item.weight, step: step, decimal: true) { v in c.hub.change { x, _ in x.setWeight(v) } }
        }
        RowLine()
        BigStepper(name: T("tuup_gym_reps_title"), unit: T("tuup_gym_times"), value: Double(item.reps), step: 1, decimal: false) { v in c.hub.change { x, _ in x.setReps(Int(v)) } }
    }

    @ViewBuilder private func lastTime(_ e: Exercise) -> some View {
        if let last = TrainMath.history(c.data.workouts, e.id).first {
            TrainWords(T("tuup_gym_last_time", TrainText.load(last.best.weight, last.best.reps, e.timed))).multilineTextAlignment(.center).frame(maxWidth: .infinity)
        }
    }

    @ViewBuilder private func list(_ item: LiveItem, _ e: Exercise) -> some View {
        let mine = s.done.indices.filter { s.done[$0].item == s.current }
        ForEach(Array(mine.enumerated()), id: \.element) { i, at in SetLine(c: c, n: i + 1, at: at, set: s.done[at], timed: e.timed) }
        ForEach(0..<max(1, s.left(s.current)), id: \.self) { n in
            let ink = n == 0 ? Palette.textPrimary : Palette.textSecondary
            HStack(spacing: 0) {
                Text(T("tuup_gym_set_n", mine.count + n + 1)).nt(.body, ink).frame(width: 76, alignment: .leading)
                Text(e.timed ? TrainText.range(item.low, item.high, true) : TrainText.load(item.weight, item.reps, false)).nt(n == 0 ? .headline : .body, ink)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Circle().strokeBorder(n == 0 ? TrainColors.main : Palette.textTertiary, lineWidth: 2).frame(width: 22, height: 22)
            }.frame(minHeight: 40)
        }
    }
}

/// A set already done. Tapping it opens it for correction.
private struct SetLine: View {
    let c: TrainContext
    let n: Int
    let at: Int
    let set: LiveSet
    let timed: Bool
    @State private var open = false
    var body: some View {
        HStack(spacing: 0) {
            Text(T("tuup_gym_set_n", n)).nt(.body).frame(width: 76, alignment: .leading)
            Text(TrainText.load(set.weight, set.reps, timed)).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
            if set.counted != nil { Text(T("tuup_gym_counted_short")).nt(.caption, Palette.chargeColor).padding(.trailing, 10) }
            TIcon("TrainCheck", 16, Palette.surfaceBase).frame(width: 24, height: 24).background(Circle().fill(Palette.chargeColor))
        }.frame(minHeight: 40).tap { open = true }
        .sheet(isPresented: $open) {
            TrainSheet {
                Text(T("tuup_gym_fix_set", n)).nt(.title2)
                if !timed {
                    BigStepper(name: T("tuup_gym_weight"), unit: "kg", value: set.weight, step: c.data.settings.weightStep, decimal: true) { v in c.hub.change { x, _ in x.correct(at, weight: v) } }
                }
                BigStepper(name: T(timed ? "tuup_gym_seconds" : "tuup_gym_reps_title"), unit: timed ? "s" : T("tuup_gym_times"), value: Double(set.reps), step: timed ? 5 : 1, decimal: false) { v in
                    c.hub.change { x, _ in x.correct(at, reps: Int(v)) }
                }
                PrimaryPill(T("tuup_gym_ok")) { open = false }
            }
        }
    }
}

/// Minus, the value, plus. Tapping the value lets it be typed.
private struct BigStepper: View {
    let name: String
    let unit: String
    let value: Double
    let step: Double
    let decimal: Bool
    let change: (Double) -> Void
    @State private var typing = false
    @State private var text = ""

    var body: some View {
        HStack(spacing: 0) {
            SquareButton("TupMinus", T("tuup_gym_less_x", name), 54) { change(max(0, value - step)) }
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Text(TrainText.number(value)).nt(.number(44)).lineLimit(1).minimumScaleFactor(0.7)
                Text(unit).nt(.headline, Palette.textSecondary).lineLimit(1)
            }.frame(maxWidth: .infinity).tap { text = TrainText.number(value); typing = true }.accessibilityHint(T("tuup_gym_type_x", name))
            SquareButton("TupPlus", T("tuup_gym_more_x", name), 54) { change(value + step) }
        }
        .alert(name, isPresented: $typing) {
            TextField(name, text: $text).keyboardType(decimal ? .decimalPad : .numberPad)
            Button(T("tuup_gym_cancel"), role: .cancel) {}
            Button(T("tuup_gym_ok")) {
                if let v = Double(text.replacingOccurrences(of: ",", with: ".")), (0...999).contains(v) { change(decimal ? v : v.rounded()) }
            }
        }
    }
}

private struct RestView: View {
    let c: TrainContext
    let s: Session
    let heart: Int?
    @State private var top = 0

    var body: some View {
        Clock { now in
            let left = Double(s.restLeft(now)) / 1000
            let part = min(1, left / Double(max(1, s.restTotal)))
            ZStack {
                Circle().stroke(Palette.surfaceInset, lineWidth: 15)
                Circle().trim(from: 0, to: part).stroke(TrainColors.rest, style: StrokeStyle(lineWidth: 15, lineCap: .round)).rotationEffect(.degrees(-90))
                VStack(spacing: 0) {
                    Text(T("tuup_gym_resting")).nt(.headline, TrainColors.rest)
                    Text(TrainText.clock(Int(left.rounded(.up)))).nt(.number(62))
                    Text(T("tuup_gym_of_x", TrainText.clock(s.restTotal))).nt(.subhead, Palette.textSecondary)
                }
            }.frame(width: 235, height: 235).padding(7.5)
        }.frame(maxWidth: .infinity).padding(.vertical, 8)
        HStack(spacing: 8) {
            QuietButton("\u{2212}15 s") { c.hub.change { x, t in x.addRest(-15, t) } }
            QuietButton("+15 s") { c.hub.change { x, t in x.addRest(15, t) } }
            QuietButton(T("tuup_gym_skip")) { c.hub.change { x, t in x.startSet(t) } }
        }
        if let heart {
            TCard {
                HStack(spacing: 0) {
                    Heart(top - heart >= 3 ? "\(top) \u{2192} \(heart)" : "\(heart)")
                    Spacer(minLength: 8)
                    if top - heart >= 12 { Text(T("tuup_gym_heart_down")).nt(.subhead, Palette.chargeColor) }
                }
            }
            .onChange(of: heart, initial: true) { _, bpm in top = max(top, bpm) }
            .onChange(of: s.phaseStart) { _, _ in top = heart }
        }
        TrainCard { done; next }
    }

    @ViewBuilder private var done: some View {
        if let set = s.done.last {
            let item = s.items[set.item]
            let by = item.timed ? 5 : 1
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 0) {
                    TrainWords(T(set.counted != nil ? "tuup_gym_set_counted" : "tuup_gym_set_noted", s.doneIn(set.item)), .subhead, set.counted != nil ? Palette.chargeColor : Palette.textSecondary)
                    Text(TrainText.load(set.weight, set.reps, item.timed)).nt(.title2)
                }.frame(maxWidth: .infinity, alignment: .leading)
                SquareButton("TupMinus", T("tuup_gym_less_x", T("tuup_gym_reps_title"))) { c.hub.change { x, _ in x.correctLast(reps: set.reps - by) } }
                SquareButton("TupPlus", T("tuup_gym_more_x", T("tuup_gym_reps_title"))) { c.hub.change { x, _ in x.correctLast(reps: set.reps + by) } }
            }
            RowLine()
        }
    }

    @ViewBuilder private var next: some View {
        if let next = s.item {
            let e = c.catalog[next.exercise]
            let other = s.current != s.done.last?.item
            HStack(spacing: 12) {
                if other { ExerciseThumb(e, 48) }
                VStack(alignment: .leading, spacing: 0) {
                    Text(T("tuup_gym_next_set", s.doneIn(s.current) + 1, next.sets)).nt(.subhead, Palette.textSecondary)
                    if other { TrainWords(e?.name ?? "", .headline, Palette.textPrimary) }
                    Text(next.timed ? TrainText.range(next.low, next.high, true) : TrainText.load(next.weight, next.reps, false)).nt(.headline)
                }.frame(maxWidth: .infinity, alignment: .leading)
                TextLink(T("tuup_gym_undo")) { c.hub.change { x, t in x.undo(t) } }
            }
        }
    }
}

private struct CompleteView: View {
    let c: TrainContext
    let s: Session
    let onAdd: () -> Void
    var body: some View {
        TrainCard(8) {
            Text(T("tuup_gym_all_done")).nt(.title1)
            TrainWords(T("tuup_gym_all_done_n", setsWord(s.setsDone)), .body)
        }
        if let last = s.done.last {
            let e = c.catalog[s.items[last.item].exercise]
            TCard {
                TrainWords(e?.name ?? "", .headline, Palette.textPrimary)
                ForEach(Array(s.done.indices.filter { s.done[$0].item == last.item }.enumerated()), id: \.element) { i, at in
                    SetLine(c: c, n: i + 1, at: at, set: s.done[at], timed: e?.timed == true)
                }
            }
        }
        PrimaryPill(T("tuup_gym_finish")) { c.hub.finish() }
        HStack(spacing: 8) {
            QuietButton(T("tuup_gym_one_more")) { c.hub.change { x, t in x.done.last.map { x.goTo($0.item, t) } ?? x } }
            QuietButton(T("tuup_gym_add_exercise"), action: onAdd)
        }
    }
}

/// Every exercise of the workout: jump to one, change its sets, swap it or add another.
private struct RunList: View {
    let c: TrainContext
    let onClose: (PickPlace?) -> Void
    @ObservedObject private var hub = TrainHub.shared
    var body: some View {
        TrainSheet {
            Text(T("tuup_gym_exercises")).nt(.title2)
            if let s = hub.session {
                ForEach(s.items.indices, id: \.self) { i in
                    if i > 0 { RowLine() }
                    row(s, i)
                }
            }
            QuietButton(T("tuup_gym_add_exercise"), icon: "TupPlus") { onClose(PickPlace(at: nil)) }
        }
    }
    private func row(_ s: Session, _ i: Int) -> some View {
        let item = s.items[i]
        let e = c.catalog[item.exercise]
        let done = s.doneIn(i)
        return HStack(spacing: 8) {
            HStack(spacing: 10) {
                ExerciseThumb(e, 48)
                VStack(alignment: .leading, spacing: 0) {
                    Text(e?.name ?? "").nt(.headline, i == s.current ? TrainColors.main : Palette.textPrimary).lineLimit(2).multilineTextAlignment(.leading)
                    Text(T("tuup_gym_sets_of", done, item.sets)).nt(.subhead, done >= item.sets ? Palette.chargeColor : Palette.textSecondary)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }.tap { hub.change { x, t in x.goTo(i, t) }; onClose(nil) }
            if done == 0 { SquareButton("TrainSwap", T("tuup_gym_swap_x", e?.name ?? ""), 44) { onClose(PickPlace(at: i)) } }
            SquareButton("TupMinus", T("tuup_gym_less_x", T("tuup_gym_sets_title")), 44, enabled: item.sets > max(1, done)) { hub.change { x, t in x.changeSets(i, by: -1, t) } }
            SquareButton("TupPlus", T("tuup_gym_more_x", T("tuup_gym_sets_title")), 44) { hub.change { x, t in x.changeSets(i, by: 1, t) } }
        }
    }
}

// MARK: - How it went

/// The workout that has just ended.
struct DonePage: View {
    let c: TrainContext
    @ObservedObject private var hub = TrainHub.shared
    /// Kept while the page slides away.
    @State private var shown: Finished?
    var body: some View {
        Group {
            if let f = hub.finished ?? shown { SummaryPage(c: c, f: f, fresh: true) { c.open.reset([]) } } else { TrainFrame("", back: c.back) {} }
        }
        .onAppear { shown = hub.finished }
        .onDisappear { hub.clearFinished() }
    }
}

struct WorkoutPage: View {
    let c: TrainContext
    let id: String
    @State private var found: Finished?
    var body: some View {
        let w = c.data.workouts.first { $0.id == id }
        Group {
            if let found { SummaryPage(c: c, f: found, fresh: false, onClose: c.back) } else { TrainFrame(w?.name ?? "", back: c.back) {} }
        }.task(id: w) { if let w { found = await c.hub.review(w) } }
    }
}

struct SummaryPage: View {
    let c: TrainContext
    let f: Finished
    let fresh: Bool
    let onClose: () -> Void
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    @State private var deleting = false

    private var figures: [(name: String, value: String)] {
        let w = f.workout
        let volume = TrainMath.volume(w, c.catalog)
        let rest = w.sets.compactMap(\.rest).filter { (1...1800).contains($0) }
        var out: [(name: String, value: String)] = []
        if volume > 0 { out.append((T("tuup_gym_total"), TrainText.kg(volume))) }
        out.append((T("tuup_gym_time"), TrainText.clock(w.end - w.start)))
        out.append((T("tuup_gym_sets_title"), "\(w.sets.count)"))
        if !rest.isEmpty { out.append((T("tuup_gym_avg_rest"), TrainText.rest(whole(Double(rest.reduce(0, +)) / Double(rest.count))))) }
        if let e = f.effort { out.append((T("tuup_gym_effort"), UnitFormatter.effortDisplay(e, scale: UnitPrefs.resolveEffortScale(scaleRaw)))) }
        if let k = f.calories { out.append((T("tuup_gym_calories"), "\(whole(k)) kcal")) }
        return out
    }

    var body: some View {
        let w = f.workout
        let pairs = TrainMath.pairs([w], c.catalog)
        TrainFrame(w.name.isEmpty ? T("tuup_gym_free") : w.name, back: onClose) { TextLink(T("tuup_gym_delete")) { deleting = true } } content: {
            TrainWords("\(dayWord(w.day)), \(clockOf(w.start)) \u{2013} \(clockOf(w.end))", .body)
            if !f.records.isEmpty { records }
            TCard {
                LazyVGrid(columns: [GridItem(.flexible(), alignment: .leading), GridItem(.flexible(), alignment: .leading)], alignment: .leading, spacing: 16) {
                    ForEach(figures, id: \.name) { it in
                        VStack(alignment: .leading, spacing: 0) {
                            Text(it.name).nt(.subhead, Palette.textSecondary)
                            Text(it.value).nt(.number(24)).lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }
                }
            }
            if pairs.contains(where: { $0.exercise.kind == .strength }) {
                TrainCard {
                    TrainHead(T("tuup_gym_trained")) { Note(T("tuup_gym_sets")) }
                    HStack(spacing: 12) {
                        BodyPair(164, T("tuup_gym_trained"), color: exerciseColor(regionsOf(pairs, main: true), regionsOf(pairs, main: false)))
                        MuscleTotals(TrainMath.credit(pairs))
                    }
                }
            }
            if f.heart.count > 10 {
                TrainCard(10) {
                    TrainHead(T("tuup_gym_heart")) { Note(T("tuup_gym_heart_n", f.averageHr ?? 0, f.peakHr ?? 0)) }
                    HeartLine(f: f).frame(height: 96)
                    HStack { Note(clockOf(w.start)); Spacer(); Note(clockOf(w.end)) }
                }
            }
            exercises
            if fresh { PrimaryPill(T("tuup_gym_close"), action: onClose) }
        }
        .confirm($deleting, T("tuup_gym_drop_q"), T("tuup_gym_drop_n"), T("tuup_gym_delete")) { c.hub.delete(w); onClose() }
    }

    private var records: some View {
        TrainCard(6) {
            Text(T(f.records.count == 1 ? "tuup_gym_record" : "tuup_gym_records")).nt(.headline, Palette.statusWarning)
            ForEach(Array(f.records.enumerated()), id: \.offset) { _, r in
                let e = c.catalog[r.exercise]
                HStack {
                    TrainWords(e?.name ?? "", .body, Palette.textPrimary).frame(maxWidth: .infinity, alignment: .leading)
                    Text(r.kind == .weight ? TrainText.kg(r.value) : TrainText.load(0, Int(r.value), e?.timed == true)).nt(.headline)
                }
            }
        }
    }

    private var exercises: some View {
        let sets = f.workout.sets
        return TrainCard(10) {
            TrainHead(T("tuup_gym_exercises"))
            ForEach(Array(sets.map(\.exercise).distinct().enumerated()), id: \.element) { i, id in
                if i > 0 { RowLine() }
                let e = c.catalog[id]
                HStack(spacing: 12) {
                    ExerciseThumb(e, 48)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(e?.name ?? id).nt(.headline).lineLimit(2).multilineTextAlignment(.leading)
                        TrainWords(setsText(sets.filter { $0.exercise == id }, e?.timed == true))
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    if !fresh { Chevron() }
                }.tap { if !fresh, e != nil { c.go(.progress(id)) } }
            }
        }
    }
}

/// "40 kg × 10, 10, 9" with a new part where the weight changes.
func setsText(_ sets: [DoneSet], _ timed: Bool) -> String {
    var runs: [[DoneSet]] = []
    for s in sets { if runs.last?.last?.weight == s.weight { runs[runs.count - 1].append(s) } else { runs.append([s]) } }
    return runs.map { run in
        let reps = run.map { timed ? TrainText.rest($0.reps) : "\($0.reps)" }.joined(separator: ", ")
        return run[0].weight > 0 ? "\(TrainText.kg(run[0].weight)) \u{00D7} \(reps)" : timed ? reps : T("tuup_gym_reps_list", reps)
    }.joined(separator: " \u{00B7} ")
}

/// The heart over the workout, with a mark under each set.
private struct HeartLine: View {
    let f: Finished

    /// Long workouts have thousands of readings, far more than there are points across the screen.
    private static func points(_ heart: [HRSample], _ from: Int, _ span: Double) -> [(x: Double, bpm: Double)] {
        let parts: [Int: [HRSample]] = Dictionary(grouping: heart) { Int(Double($0.ts - from) / span * 160) }
        return parts.keys.sorted().map { k in
            let beats = (parts[k] ?? []).map { Double($0.bpm) }
            return (x: Double(k) / 160, bpm: beats.reduce(0, +) / Double(max(1, beats.count)))
        }
    }

    var body: some View {
        let from = f.workout.start
        let span = Double(max(1, f.workout.end - from))
        let points = Self.points(f.heart, from, span)
        Canvas { ctx, size in
            guard points.count > 1, let low = points.map(\.bpm).min(), let high = points.map(\.bpm).max() else { return }
            let range = max(10, high - low)
            var line = Path()
            for (i, p) in points.enumerated() {
                let y: Double = 1 - (p.bpm - low) / range
                let at = CGPoint(x: min(1, max(0, p.x)) * size.width, y: (size.height - 12) * y)
                if i == 0 { line.move(to: at) } else { line.addLine(to: at) }
            }
            ctx.stroke(line, with: .color(Palette.metricRose), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
            for s in f.workout.sets {
                let a: CGFloat = Double(s.start - from) / span * size.width
                let b: CGFloat = max(Double(s.end - from) / span * size.width, a + 2)
                let y: CGFloat = size.height - 3
                ctx.stroke(straight(CGPoint(x: a, y: y), CGPoint(x: b, y: y)), with: .color(TrainColors.main), style: StrokeStyle(lineWidth: 4, lineCap: .round))
            }
        }.accessibilityHidden(true)
    }
}

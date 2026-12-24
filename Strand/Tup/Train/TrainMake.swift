import StrandDesign
import SwiftUI
import TupTrain

// A workout from a few questions, and one by hand. Twin of the Android file TrainMake.kt.

private struct Option {
    let title: String
    var sub: String?
    let on: Bool
    let pick: () -> Void
}

struct MakePage: View {
    let c: TrainContext
    @State private var a = Answers()
    @State private var at = 0

    var body: some View {
        let questions = PlanMaker.questions(a)
        if at >= questions.count, PlanMaker.complete(a) {
            MadePage(c: c, a: a, onRedo: { a = Answers(); at = 0 }, onBack: { at = questions.count - 1 })
        } else {
            page(questions[min(at, questions.count - 1)], questions.count)
        }
    }

    private func step(_ next: Answers) { a = next; at += 1 }
    private func with(_ change: (inout Answers) -> Void) -> Answers {
        var next = a
        change(&next)
        return next
    }
    private func numbers(_ values: [(Int, String)], _ now: Int?, sub: String? = nil, _ set: @escaping (inout Answers, Int) -> Void) -> [Option] {
        values.enumerated().map { i, v in Option(title: T(v.1), sub: i == 0 ? sub.map { T($0) } : nil, on: now == v.0) { step(with { set(&$0, v.0) }) } }
    }
    private func toggled<V: Equatable>(_ list: [V]?, _ v: V) -> [V] {
        let now = list ?? []
        return now.contains(v) ? now.filter { $0 != v } : now + [v]
    }

    private func options(_ q: Question) -> [Option] {
        switch q {
        // Changing what comes first empties the answers that depended on it.
        case .goal:
            return Goal.allCases.map { g in
                Option(title: T(g.label), sub: g == .calisthenics ? T("tuup_gym_goal_calis_s") : nil, on: a.goal == g) {
                    step(with { $0.goal = g; if let p = $0.place, !PlanMaker.places(g).contains(p) { $0.place = nil } })
                }
            }
        case .place:
            return PlanMaker.places(a.goal).map { p in
                Option(title: T(p == .floor && a.goal == .calisthenics ? "tuup_gym_place_only_floor" : p.label), sub: p == .bar ? T("tuup_gym_place_bar_s") : nil, on: a.place == p) {
                    step(a.place == p ? a : with { $0.place = p; $0.level = nil; $0.pushUps = nil; $0.pullUps = nil })
                }
            }
        case .level: return numbers([(1, "tuup_gym_lv1"), (2, "tuup_gym_lv2"), (3, "tuup_gym_lv3")], a.level, sub: "tuup_gym_lv1_s") { $0.level = $1 }
        case .pushUps: return numbers([(1, "tuup_gym_push1"), (2, "tuup_gym_push2"), (3, "tuup_gym_push3")], a.pushUps) { $0.pushUps = $1 }
        case .pullUps: return numbers([(1, "tuup_gym_pull1"), (2, "tuup_gym_pull2"), (3, "tuup_gym_pull3")], a.pullUps) { $0.pullUps = $1 }
        case .minutes: return numbers([(30, "tuup_gym_t30"), (45, "tuup_gym_t45"), (60, "tuup_gym_t60"), (75, "tuup_gym_t75")], a.minutes) { $0.minutes = $1 }
        case .days:
            return (0...6).map { n in Option(title: weekdayName(n), on: a.weekdays?.contains(n) == true) { a.weekdays = toggled(a.weekdays, n).sorted() } }
        case .focus:
            return Focus.allCases.map { f in Option(title: T(f.label), on: a.focus?.contains(f) == true) { a.focus = Array(toggled(a.focus, f).suffix(2)) } }
        case .pain:
            return Pain.allCases.map { p in
                Option(title: T(p.label), sub: p == .lowerBack ? T("tuup_gym_pain_back_s") : nil, on: a.pain?.contains(p) == true) { a.pain = toggled(a.pain, p) }
            }
        }
    }

    private func page(_ q: Question, _ count: Int) -> some View {
        let total = max(count, 7)
        let options = options(q)
        let columns = q == .days || q == .focus ? 2 : 1
        return TrainFrame(nil) {
            HStack(spacing: 8) {
                TupBack { if at > 0 { at -= 1 } else { c.back() } }
                FillBar(Double(at + 1) / Double(total), Palette.accent, height: 6)
                Note(T("tuup_x_of_y", at + 1, total))
            }.frame(minHeight: 44)
            VStack(alignment: .leading, spacing: 6) {
                TrainWords(T(q == .place && a.goal == .calisthenics ? "tuup_gym_q_place_calis" : q.title), NT.title1.scaled(1.15), Palette.textPrimary)
                if let hint = q.hint { TrainWords(T(hint), .body) }
            }
            VStack(spacing: 10) {
                ForEach(Array(stride(from: 0, to: options.count, by: columns)), id: \.self) { row in
                    HStack(spacing: 10) {
                        ForEach(row..<(row + columns), id: \.self) { i in
                            if i < options.count { OptionBox(o: options[i]) } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                        }
                    }.fixedSize(horizontal: false, vertical: true)
                }
            }.id(q)
            if q == .days || q == .focus || q == .pain { goOn(q, last: at == count - 1) }
        }
    }

    @ViewBuilder private func goOn(_ q: Question, last: Bool) -> some View {
        let days = a.weekdays?.count ?? 0
        if q == .days && !PlanMaker.days.contains(days) {
            Text(T(days < PlanMaker.days.lowerBound ? "tuup_gym_days_few" : "tuup_gym_days_many")).nt(.headline, Palette.textSecondary)
                .multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.top, 14)
        } else {
            let none = q == .focus ? (a.focus ?? []).isEmpty : q == .pain && (a.pain ?? []).isEmpty
            PrimaryPill(T(none ? (q == .focus ? "tuup_gym_focus_none" : "tuup_gym_pain_none") : last ? "tuup_gym_make_it" : "tuup_gym_go_on")) { at += 1 }
        }
    }
}

private struct OptionBox: View {
    let o: Option
    var body: some View {
        Button(action: o.pick) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 0) {
                    Text(o.title).nt(.title2).minimumScaleFactor(0.8).multilineTextAlignment(.leading)
                    if let sub = o.sub { TrainWords(sub) }
                }.frame(maxWidth: .infinity, alignment: .leading)
                ZStack {
                    Circle().fill(o.on ? Palette.accent : .clear)
                    Circle().strokeBorder(o.on ? Palette.accent : Palette.textTertiary, lineWidth: 2)
                    if o.on { TIcon("TrainCheck", 15, Palette.surfaceBase) }
                }.frame(width: 24, height: 24)
            }
            .padding(.horizontal, 16).padding(.vertical, 10).frame(maxWidth: .infinity, minHeight: 64, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(Palette.surfaceRaised))
            .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(o.on ? Palette.accent : .clear, lineWidth: 2))
            .contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityAddTraits(o.on ? .isSelected : [])
    }
}

private struct MadePage: View {
    let c: TrainContext
    let a: Answers
    let onRedo: () -> Void
    let onBack: () -> Void
    @State private var swaps: [String: Int] = [:]
    @State private var day = 0
    @State private var replace = true

    var body: some View {
        if let made = PlanMaker.make(c.catalog.picked, a, swaps: swaps), !made.days.isEmpty { page(made) } else { TrainFrame(T("tuup_gym_made"), back: onBack) {} }
    }

    private func name(_ d: MadeDay) -> String { [T(d.title), d.suffix].filter { !$0.isEmpty }.joined(separator: " ") }

    private var goal: String {
        switch a.goal {
        case .strength: return "tuup_gym_for_strength"
        case .lean: return "tuup_gym_for_lean"
        case .calisthenics: return "tuup_gym_for_calis"
        default: return "tuup_gym_for_muscle"
        }
    }

    private func notes(_ made: MadePlan) -> [String] {
        var out: [String] = []
        if a.place == .floor { out.append(T("tuup_gym_w_floor")) }
        if a.place == .dumbbells { out.append(T("tuup_gym_w_bench")) }
        if made.needsGap { out.append(T("tuup_gym_w_gap")) }
        if made.removedForPain > 0 { out.append(T("tuup_gym_w_pain", made.removedForPain)) }
        out.append(T(a.place == .gym || a.place == .dumbbells ? "tuup_gym_w_up" : "tuup_gym_w_harder"))
        return out
    }

    private func page(_ made: MadePlan) -> some View {
        let d = made.days[min(day, made.days.count - 1)]
        let sets = TrainMath.credit(TrainMath.pairs(made.days.flatMap { $0.items.map(\.item) }, c.catalog))
        return TrainFrame(T("tuup_gym_made"), back: onBack) { TextLink(T("tuup_gym_redo"), action: onRedo) } content: {
            TrainWords(T("tuup_gym_days_goal", made.days.count, T(goal)), .body)
            HStack(spacing: 6) {
                ForEach(made.days.indices, id: \.self) { i in TrainChoice(shortDay(TrainMath.weekStart(.today) + made.days[i].weekday), i == day, wide: true) { day = i } }
            }
            TrainCard(8) {
                TrainHead(name(d)) { Note(T("tuup_gym_about_min_s", d.minutes)) }
                ForEach(d.items, id: \.slot) { m in
                    if let e = c.catalog[m.item.exercise] {
                        PlanItemRow(e: e, item: m.item, onOpen: { c.go(.exercise(e.id)) }) {
                            if m.options > 1 { SquareButton("TrainSwap", T("tuup_gym_swap_x", e.name), 44) { swaps[m.slot, default: 0] += 1 } }
                        }
                    }
                }
            }
            TrainCard(9) {
                TrainHead(T("tuup_gym_sets_week")) { Note(T("tuup_gym_goal_10")) }
                ForEach(MuscleGroup.withGoal, id: \.self) { SetsBar(T($0.label), sets.of($0)) }
            }
            TrainCard(10) { ForEach(notes(made), id: \.self) { TrainWords($0, .body, Palette.textPrimary) } }
            if !c.data.plans.isEmpty { SetGroup(nil, [AnyView(SetSwitch(T("tuup_gym_replace"), T("tuup_gym_replace_n"), on: replace) { replace = $0 })]) }
            PrimaryPill(T("tuup_gym_save_plan")) { save(made) }
            TrainWords(T("tuup_gym_save_note"))
        }
    }

    private func save(_ made: MadePlan) {
        let plans = made.days.map { Plan(id: TrainStore.newId(), name: name($0), items: $0.items.map(\.item)) }
        let old = replace ? c.data.plans.map(\.id) : []
        c.store.savePlans(plans)
        c.store.changeSettings { s in
            // The chosen days train, the others rest. Any day can be changed with a tap.
            s.week = (0..<7).map { n in made.days.firstIndex { $0.weekday == n }.map { .workout(plans[$0].id) } ?? .rest }
            s.dates = s.dates.filter { $0.key < TrainDay.today }
            // The same answers are a good start for the scores.
            s.place = a.place ?? s.place
            s.level = a.level ?? a.pushUps ?? s.level
            s.pain = Set(a.pain ?? [])
        }
        old.forEach(c.store.deletePlan)
        c.open.reset([])
    }
}

struct PlanItemRow<Trailing: View>: View {
    let e: Exercise
    let item: PlanItem
    let onOpen: () -> Void
    @ViewBuilder let trailing: () -> Trailing
    var body: some View {
        HStack(spacing: 12) {
            HStack(spacing: 12) {
                ExerciseThumb(e)
                VStack(alignment: .leading, spacing: 1) {
                    Text(e.name).nt(.headline).lineLimit(2).multilineTextAlignment(.leading)
                    TrainWords("\(item.sets) \u{00D7} \(TrainText.range(item.low, item.high, e.timed)) \u{00B7} \(T("tuup_gym_rest_x", TrainText.rest(item.rest)))", .subhead, Palette.textPrimary)
                    MuscleLine(e)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }.tap(onOpen)
            trailing()
        }.frame(minHeight: 70)
    }
}

// MARK: - A workout by hand

struct PlanPage: View {
    let c: TrainContext
    @State private var planId: String
    @State private var name: String
    @State private var items: [PlanItem]
    /// What is saved, as far as this page knows: an exercise's own page can add it to this workout while it is open here.
    @State private var known: [PlanItem]
    @State private var picking: PickPlace?
    /// Exercises there were when the list was opened.
    @State private var before = 0
    @State private var open: Int?
    @State private var deleting = false
    @State private var gone = false

    init(c: TrainContext, id: String) {
        self.c = c
        let saved = c.data.plan(id)
        _planId = State(initialValue: id.isEmpty ? TrainStore.newId() : id)
        _name = State(initialValue: saved?.name ?? T("tuup_gym_plan_n", c.data.plans.count + 1))
        _items = State(initialValue: saved?.items ?? [])
        _known = State(initialValue: saved?.items ?? [])
    }

    private var saved: Plan? { c.data.plan(planId) }
    private var changed: Bool { items != (saved?.items ?? []) || (saved != nil && name != saved?.name) }
    private var plan: Plan {
        let typed = name.trimmingCharacters(in: .whitespaces)
        return Plan(id: planId, name: typed.isEmpty ? T("tuup_gym_plan_n", 1) : typed, items: items)
    }
    /// Leaving keeps what was built: there is no moment to lose it by forgetting a button.
    private func keep() {
        guard changed, !items.isEmpty, !gone else { return }
        known = items
        c.store.savePlans([plan])
    }

    var body: some View {
        Group { if let place = picking { picker(place) } else { page } }
            .onChange(of: saved?.items) { _, now in if let now, now != known { items = now; known = now } }
            .onDisappear(perform: keep)
    }

    private func picker(_ place: PickPlace) -> some View {
        let old = place.at.flatMap { items.indices.contains($0) ? items[$0] : nil }
        // Sets of a workout already done this week are in its history; counting the plan too would double them.
        let done = TrainMath.inWeek(c.data.workouts, .today).contains { $0.planId == planId }
        let added = items.count - before
        return ExercisePicker(c: c, back: { picking = nil }, picking: Picking(
            chosen: Set(items.map(\.exercise)), planned: done ? [] : items.map { ($0.exercise, $0.sets) }, replacing: old.flatMap { c.catalog[$0.exercise] },
            done: added > 0 ? T("tuup_gym_c_back_n", added) : T("tuup_gym_c_back")) { e in
                let new = PlanMaker.defaults(e, rest: c.data.settings.rest)
                if let old, let at = place.at {
                    if c.catalog[old.exercise]?.timed == e.timed && e.kind == .strength { items[at].exercise = e.id } else { items[at] = new }
                    picking = nil
                } else if items.contains(where: { $0.exercise == e.id }) { items.removeAll { $0.exercise == e.id } } else { items.append(new) }
            })
    }
    private func pick(_ at: Int?) { before = items.count; picking = PickPlace(at: at) }

    private var page: some View {
        TrainFrame(T(saved == nil ? "tuup_gym_new_plan" : "tuup_gym_edit_plan"), back: { keep(); c.back() }) {
            if saved != nil { TextLink(T("tuup_gym_delete"), Palette.statusCritical) { deleting = true } }
        } content: {
            VStack(alignment: .leading, spacing: 2) {
                TrainWords(T("tuup_gym_name"))
                TextField("", text: $name).font(NT.title2.font).foregroundStyle(Palette.textPrimary).tint(Palette.accent).submitLabel(.done)
                    .onChange(of: name) { _, typed in if typed.count > 40 { name = String(typed.prefix(40)) } }
            }.padding(.horizontal, 16).padding(.vertical, 10).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceRaised))
            if !items.isEmpty { days }
            list
            if !items.isEmpty {
                let pairs = TrainMath.pairs(items, c.catalog)
                TrainCard {
                    TrainHead(T("tuup_gym_muscles_here")) { Note(T("tuup_gym_sets")) }
                    HStack(spacing: 12) {
                        BodyPair(150, T("tuup_gym_muscles_here"), color: exerciseColor(regionsOf(pairs, main: true), regionsOf(pairs, main: false)))
                        MuscleTotals(TrainMath.credit(pairs))
                    }
                }
                PrimaryPill(T("tuup_gym_begin")) { keep(); c.begin(plan) }
                if changed { QuietButton(T("tuup_gym_save")) { keep(); c.back() } }
            }
        }
        .confirm($deleting, T("tuup_gym_delete_q"), T("tuup_gym_delete_n"), T("tuup_gym_delete")) { gone = true; c.store.deletePlan(planId); c.back() }
    }

    private var days: some View {
        let mark = DayMark.workout(planId)
        let week = c.data.settings.week
        return TrainCard(10) {
            TrainHead(T("tuup_gym_which_days"))
            HStack(spacing: 5) {
                ForEach(0..<7, id: \.self) { n in
                    let on = week[n] == mark
                    Button {
                        keep()
                        c.store.changeSettings { $0.week[n] = on ? .rest : mark }
                    } label: {
                        Text(shortDay(TrainMath.weekStart(.today) + n)).nt(NT.subhead.bold(), on ? Palette.surfaceBase : Palette.textPrimary).lineLimit(1).minimumScaleFactor(0.8)
                            .frame(maxWidth: .infinity).frame(height: 44).background(RoundedRectangle(cornerRadius: 12).fill(on ? TrainColors.main : Palette.surfaceInset))
                    }.buttonStyle(.plain).accessibilityLabel(weekdayName(n)).accessibilityAddTraits(on ? .isSelected : [])
                }
            }
            TrainWords(T("tuup_gym_which_days_n"))
        }
    }

    private var list: some View {
        TrainCard(8) {
            TrainHead(T("tuup_gym_exercises")) { if !items.isEmpty { Note(T("tuup_gym_about_min_s", c.minutes(items))) } }
            if items.isEmpty { TrainWords(T("tuup_gym_empty_plan")) }
            ForEach(Array(items.enumerated()), id: \.offset) { i, item in
                if let e = c.catalog[item.exercise] {
                    if i > 0 { RowLine() }
                    PlanItemRow(e: e, item: item, onOpen: { open = open == i ? nil : i }) { TIcon(open == i ? "TrainUp" : "TrainDown", 22, Palette.textSecondary) }
                    if open == i {
                        ItemEditor(e: e, item: item, up: i > 0, down: i < items.count - 1, change: { items[i] = $0 },
                                   move: { by in items.insert(items.remove(at: i), at: i + by); open = i + by },
                                   remove: { open = nil; items.remove(at: i) }, show: { keep(); c.go(.exercise(e.id)) }, swap: { pick(i) })
                    }
                }
            }
            QuietButton(T("tuup_gym_add_exercise"), icon: "TupPlus") { pick(nil) }
        }
    }
}

private struct ItemEditor: View {
    let e: Exercise
    let item: PlanItem
    let up: Bool
    let down: Bool
    let change: (PlanItem) -> Void
    let move: (Int) -> Void
    let remove: () -> Void
    let show: () -> Void
    let swap: () -> Void

    private func edit(_ how: (inout PlanItem) -> Void) {
        var next = item
        how(&next)
        change(next)
    }
    var body: some View {
        // Long efforts move by the minute, holds by five seconds, repetitions one by one.
        let step = !e.timed ? 1 : item.low >= 120 ? 60 : 5
        VStack(spacing: 8) {
            Amount(T("tuup_gym_sets_title"), "\(item.sets)") { by in edit { $0.sets = min(12, max(1, $0.sets + by)) } }
            Amount(T(e.timed ? "tuup_gym_time" : "tuup_gym_reps_title"), TrainText.range(item.low, item.high, e.timed)) { by in
                edit {
                    let low = min(7200, max(e.timed ? step : 1, $0.low + by * step))
                    $0.high = low + ($0.high - $0.low)
                    $0.low = low
                }
            }
            Amount(T("tuup_gym_rest_title"), TrainText.rest(item.rest)) { by in edit { $0.rest = min(600, max(15, $0.rest + by * 15)) } }
            HStack(spacing: 8) {
                QuietButton(T("tuup_gym_see_how"), action: show)
                QuietButton(T("tuup_gym_c_swap"), icon: "TrainSwap", action: swap)
            }
            HStack(spacing: 8) {
                Spacer(minLength: 0)
                SquareButton("TrainUp", T("tuup_gym_move_up"), enabled: up) { move(-1) }
                SquareButton("TrainDown", T("tuup_gym_move_down"), enabled: down) { move(1) }
                SquareButton("TrainClose", T("tuup_gym_remove"), tint: Palette.statusCritical, action: remove)
            }
        }.padding(.bottom, 6)
    }
}

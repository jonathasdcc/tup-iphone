import StrandDesign
import SwiftUI
import TupTrain

// The exercise catalogue: say what you want to train and get the exercises for it, best score first.
// Twin of the Android file TrainCatalog.kt.

/// Picking exercises into a workout. Without it, the catalogue only shows them.
struct Picking {
    /// Already in the workout.
    let chosen: Set<String>
    /// Sets planned but not done yet, so choosing one muscle after another keeps the week in balance.
    let planned: [(String, Int)]
    /// The exercise that is leaving.
    var replacing: Exercise?
    /// The words on the button back to the workout. Nil where one tap already goes back.
    var done: String?
    let pick: (Exercise) -> Void
}

/// What people train with. Narrows any list of the catalogue.
private enum Gear: CaseIterable {
    case all, dumbbells, barbell, machine, calisthenics, kettlebell, stretch, cardio
    var label: String {
        switch self {
        case .all: return "tuup_gym_all"
        case .dumbbells: return "tuup_gym_f_dumbbells"
        case .barbell: return "tuup_gym_f_barbell"
        case .machine: return "tuup_gym_f_machine"
        case .calisthenics: return "tuup_gym_calisthenics"
        case .kettlebell: return "tuup_gym_f_kettlebell"
        case .stretch: return "tuup_gym_f_stretch"
        case .cardio: return "tuup_gym_f_cardio"
        }
    }
    func has(_ e: Exercise) -> Bool {
        switch self {
        case .all: return true
        case .dumbbells: return e.equipment == "dumbbell"
        case .barbell: return ["barbell", "ez_bar", "trap_bar", "smith_machine", "plates"].contains(e.equipment)
        case .machine: return e.equipment == "cable" || e.equipment.hasSuffix("machine") || ["leg_press", "leg_curl", "leg_extension", "hack_squat", "pec_deck"].contains(e.equipment)
        case .calisthenics: return e.calisthenics
        case .kettlebell: return e.equipment == "kettlebell"
        case .stretch: return e.kind == .stretch
        case .cardio: return e.kind == .cardio
        }
    }
}

/// Pages inside the catalogue.
private enum Shelf: Equatable {
    case home, aim(Aim), all(Gear), show(String), make(String?)
}

private func plain(_ text: String) -> String { text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).lowercased() }

private func weekPairs(_ c: TrainContext, _ planned: [(String, Int)]) -> [ExerciseSets] {
    TrainMath.pairs(TrainMath.inWeek(c.data.workouts, .today), c.catalog) + planned.compactMap { p in c.catalog[p.0].map { ExerciseSets($0, p.1) } }
}

private func aimFor(_ e: Exercise) -> Aim? {
    e.primary.first.map { m in Aim(m.group, Aim.Part.allCases.first { $0.muscles.contains(m) }) }
}

struct ExerciseListPage: View {
    let c: TrainContext
    @State private var adding: Exercise?
    var body: some View {
        ExercisePicker(c: c, back: c.back, picking: nil, onAdd: { adding = $0 })
            .sheet(item: $adding) { e in AddToPlan(c: c, e: e) { adding = nil } }
    }
}

/// `onAdd` is what the plus does when nothing is being picked.
struct ExercisePicker: View {
    let c: TrainContext
    let back: () -> Void
    let picking: Picking?
    let onAdd: (Exercise) -> Void
    @State private var path: [Shelf]

    init(c: TrainContext, back: @escaping () -> Void, picking: Picking?, onAdd: @escaping (Exercise) -> Void = { _ in }) {
        self.c = c; self.back = back; self.picking = picking; self.onAdd = onAdd
        _path = State(initialValue: [picking?.replacing.flatMap(aimFor).map { .aim($0) } ?? .home])
    }

    private func use(_ e: Exercise) { if let picking { picking.pick(e) } else { onAdd(e) } }
    private func leave() { if path.count > 1 { path.removeLast() } else { back() } }

    var body: some View {
        let s = Shop(c: c, picking: picking, go: { path.append($0) }, back: leave, use: use)
        // Pages under the open one stay alive, so going back finds a list where it was left.
        ZStack(alignment: .bottom) {
            ForEach(path.indices, id: \.self) { i in
                let top = i == path.count - 1
                page(s, i).opacity(top ? 1 : 0).allowsHitTesting(top).accessibilityHidden(!top)
            }
            button(s).padding(.horizontal, TM.screenPadding).padding(.bottom, 12)
        }.background(Palette.surfaceBase.ignoresSafeArea())
    }

    @ViewBuilder private func page(_ s: Shop, _ i: Int) -> some View {
        switch path[i] {
        case .home: ShelfPage(s: s)
        case .aim(let a): AimPage(s: s, aim: a) { path[i] = .aim($0) }
        case .all(let g): AllPage(s: s, gear: g)
        case .show(let id):
            if let e = c.catalog[id] { ShowPage(s: s, e: e, aim: path[..<i].reversed().lazy.compactMap { if case .aim(let a) = $0 { return a } else { return nil } }.first ?? aimFor(e)) }
        case .make(let id):
            OwnPage(c: c, old: c.data.settings.own.first { $0.id == id }, back: leave) { made, new in
                path.removeLast()
                if new { if picking != nil { use(made) } else { path.append(.show(made.id)) } }
            }
        }
    }

    @ViewBuilder private func button(_ s: Shop) -> some View {
        switch path.last {
        case .show(let id):
            if let e = c.catalog[id] {
                PrimaryPill(T(picking?.replacing != nil ? "tuup_gym_c_use" : picking?.done != nil && s.has(e) ? "tuup_gym_c_take" : "tuup_gym_add_to_plan")) { use(e) }
            }
        case .make: EmptyView()
        default: if let picking, picking.replacing == nil, let done = picking.done { PrimaryPill(done, action: back) }
        }
    }
}

/// What the catalogue's pages share.
@MainActor private struct Shop {
    let c: TrainContext
    let picking: Picking?
    let go: (Shelf) -> Void
    let back: () -> Void
    let use: (Exercise) -> Void
    var settings: TrainSettings { c.data.settings }
    func has(_ e: Exercise) -> Bool { picking?.chosen.contains(e.id) == true }
    /// Every exercise by name.
    var names: [Exercise] { c.catalog.all.map { ($0, plain($0.name)) }.sorted { $0.1 < $1.1 }.map(\.0) }
}

/// Room for the button that floats over the end of a list.
private struct Tail: View {
    let s: Shop
    var body: some View { if s.picking?.done != nil { Color.clear.frame(height: 56) } }
}

// MARK: - First page

private struct ShelfPage: View {
    let s: Shop
    @State private var query = ""
    @State private var tuning = false

    var body: some View {
        TrainFrame(T("tuup_gym_c_title"), back: s.back, gap: 10) {
            SearchBox(query: $query)
            let words = plain(query).split(separator: " ")
            if words.isEmpty { shelves } else {
                let found = s.names.filter { e in let n = plain(e.name); return words.allSatisfy { n.contains($0) } }
                if found.isEmpty { TrainWords(T("tuup_gym_none_found")) }
                ForEach(found) { PlainRow(s: s, e: $0) }
            }
            Tail(s: s)
        }.sheet(isPresented: $tuning) { TuneSheet(c: s.c) { tuning = false } }
    }

    @ViewBuilder private var shelves: some View {
        let c = s.c
        let pairs = weekPairs(c, s.picking?.planned ?? [])
        let sets = TrainMath.credit(pairs)
        let low = Array(MuscleGroup.withGoal.filter { sets.of($0) < TrainMath.weekGoal }.stable { sets.of($0) < sets.of($1) }.prefix(3))
        let counts = c.catalog.all.filter { $0.kind == .strength }.flatMap(\.groups).reduce(into: [MuscleGroup: Int]()) { $0[$1, default: 0] += 1 }
        let tiles = MuscleGroup.allCases.filter(\.filter)
        let liked = c.catalog.all.filter { s.settings.favorites.contains($0.id) }
        let own = c.catalog.all.filter(\.own)
        TuneRow(c: c) { tuning = true }
        if !pairs.isEmpty && !low.isEmpty {
            TrainCard(4) {
                TrainHead(T("tuup_gym_missing")) { Note(T("tuup_gym_goal_10")) }
                ForEach(low, id: \.self) { g in SetsBar(T(g.label), sets.of(g)).frame(minHeight: 40).tap { s.go(.aim(Aim(g))) } }
            }
        }
        ForEach(Array(stride(from: 0, to: tiles.count, by: 2)), id: \.self) { i in
            HStack(spacing: 10) {
                ForEach(i..<(i + 2), id: \.self) { n in
                    if n < tiles.count { MuscleTile(g: tiles[n], count: counts[tiles[n]] ?? 0) { s.go(.aim(Aim(tiles[n]))) } } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                }
            }.fixedSize(horizontal: false, vertical: true)
        }
        HStack(spacing: 10) {
            WordTile(label: "tuup_gym_f_stretch") { s.go(.all(.stretch)) }
            WordTile(label: "tuup_gym_f_cardio") { s.go(.all(.cardio)) }
        }.fixedSize(horizontal: false, vertical: true)
        HStack(spacing: 10) {
            WordTile(label: "tuup_gym_c_all") { s.go(.all(.all)) }
            WordTile(label: "tuup_gym_c_make", plus: true) { s.go(.make(nil)) }
        }.fixedSize(horizontal: false, vertical: true)
        if !liked.isEmpty { TrainHead(T("tuup_gym_c_liked")) { Note("\(liked.count)") } }
        ForEach(liked, id: \.id) { PlainRow(s: s, e: $0).id("l" + $0.id) }
        if !own.isEmpty { TrainHead(T("tuup_gym_c_own")) { Note("\(own.count)") } }
        ForEach(own, id: \.id) { PlainRow(s: s, e: $0).id("o" + $0.id) }
    }
}

private struct MuscleTile: View {
    let g: MuscleGroup
    let count: Int
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                BodyBit(g: g)
                VStack(alignment: .leading, spacing: 0) {
                    Text(T(g.label)).nt(.headline).lineLimit(3).minimumScaleFactor(0.8).multilineTextAlignment(.leading)
                    Text("\(count)").nt(.subhead, Palette.textSecondary)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(EdgeInsets(top: 8, leading: 6, bottom: 8, trailing: 10)).frame(maxWidth: .infinity, minHeight: 92, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(Palette.surfaceRaised)).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

/// The half of the body where the muscle is, close enough to recognise.
private struct BodyBit: View {
    let g: MuscleGroup
    var body: some View {
        let regions = Set(Aim(g).muscles.map(\.region))
        let low = [.glutes, .quads, .hamstrings, .calves, .adductors].contains(g)
        // The drawing is taller and wider than its window on purpose.
        BodySide(back: g == .triceps || g == .calves || showsBack(regions), 168, color: exerciseColor(regions, []))
            .offset(y: low ? -78 : -14).frame(width: 62, height: 76, alignment: .top).clipShape(RoundedRectangle(cornerRadius: 10))
    }
}

private struct WordTile: View {
    let label: String
    var plus = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if plus { TIcon("TupPlus", 22) }
                Text(T(label)).nt(.headline).lineLimit(2).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: .infinity, minHeight: 60, maxHeight: .infinity)
            .background(RoundedRectangle(cornerRadius: 16).fill(Palette.surfaceRaised)).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

private struct SearchBox: View {
    @Binding var query: String
    var body: some View {
        HStack(spacing: 0) {
            TextField("", text: $query, prompt: Text(T("tuup_gym_search")).foregroundStyle(Palette.textSecondary))
                .font(NT.body.font).foregroundStyle(Palette.textPrimary).tint(Palette.accent).autocorrectionDisabled().submitLabel(.search)
            if !query.isEmpty { SquareButton("TrainClose", T("tuup_gym_c_clear")) { query = "" } }
        }.padding(.leading, 14).frame(minHeight: 48).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset))
    }
}

// MARK: - Where, level and pain

private let levels = ["tuup_gym_c_lv1", "tuup_gym_c_lv2", "tuup_gym_c_lv3"]

private struct TuneRow: View {
    let c: TrainContext
    let action: () -> Void
    var body: some View {
        let now = c.data.settings
        let pain = Pain.allCases.filter { now.pain.contains($0) }.map { T($0.label).lowercased() }.joined(separator: ", ")
        Button(action: action) {
            HStack(spacing: 10) {
                TrainWords("\(T(now.place.label)) \u{00B7} \(T(levels[min(2, max(0, now.level - 1))]))" + (pain.isEmpty ? "" : " \u{00B7} " + T("tuup_gym_c_pain_in", pain)), .body, Palette.textPrimary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(T("tuup_gym_c_change")).nt(.body, Palette.textSecondary)
            }.padding(.horizontal, 14).padding(.vertical, 8).frame(minHeight: 48).background(RoundedRectangle(cornerRadius: 16).fill(Palette.surfaceRaised)).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

private struct TuneSheet: View {
    let c: TrainContext
    let onClose: () -> Void
    @ObservedObject private var store = TrainHub.shared.store
    var body: some View {
        let now = store.data.settings
        TrainSheet {
            TrainHead(T("tuup_gym_q_place"))
            FlowRow { ForEach(Place.allCases, id: \.self) { p in TrainChoice(T(p.label), now.place == p) { store.changeSettings { $0.place = p } } } }
            TrainHead(T("tuup_gym_c_level"))
            FlowRow { ForEach(levels.indices, id: \.self) { i in TrainChoice(T(levels[i]), now.level == i + 1) { store.changeSettings { $0.level = i + 1 } } } }
            TrainHead(T("tuup_gym_q_pain"))
            FlowRow {
                TrainChoice(T("tuup_gym_pain_none"), now.pain.isEmpty) { store.changeSettings { $0.pain = [] } }
                ForEach(Pain.allCases, id: \.self) { p in TrainChoice(T(p.label), now.pain.contains(p)) { store.changeSettings { $0.pain.formSymmetricDifference([p]) } } }
            }
            PrimaryPill(T("tuup_gym_ok"), action: onClose)
        }
    }
}

// MARK: - One aim, best first

private struct AimPage: View {
    let s: Shop
    let aim: Aim
    let onAim: (Aim) -> Void
    @State private var gear = Gear.all
    @State private var tuning = false
    @State private var explaining = false
    @State private var shown = 12
    @State private var ranked: [Ranked] = []

    /// The order holds still while exercises are being added, so rows do not jump from under the finger.
    private struct Mark: Equatable { let aim: Aim; let place: Place; let level: Int; let pain: Set<Pain>; let workouts: Int; let own: [OwnExercise] }
    private var mark: Mark {
        Mark(aim: aim, place: s.settings.place, level: s.settings.level, pain: s.settings.pain, workouts: s.c.data.workouts.count, own: s.settings.own)
    }
    private func rank() {
        let c = s.c
        ranked = Scoring.rank(c.catalog.all, aim, place: s.settings.place, level: s.settings.level, week: Scoring.setsByMuscle(weekPairs(c, s.picking?.planned ?? [])), pain: s.settings.pain)
            .filter { $0.exercise.id != s.picking?.replacing?.id }
    }

    var body: some View {
        let list = ranked.filter { gear.has($0.exercise) }
        let gears = Gear.allCases.filter { g in g == .all || ranked.contains { g.has($0.exercise) } }
        TrainFrame(s.picking?.replacing.map { T("tuup_gym_c_instead", $0.name) } ?? T(aim.group.label), back: s.back, gap: 10) {
            week
            if !aim.parts.isEmpty {
                ChoiceRow {
                    TrainChoice(T("tuup_gym_c_whole"), aim.part == nil) { onAim(Aim(aim.group)) }
                    ForEach(aim.parts, id: \.self) { p in TrainChoice(T(p.label), aim.part == p) { onAim(Aim(aim.group, p)) } }
                }
            }
            TuneRow(c: s.c) { tuning = true }
            if gears.count > 2 { ChoiceRow { ForEach(gears, id: \.self) { g in TrainChoice(T(g.label), gear == g) { gear = g } } } }
            TrainHead(T("tuup_gym_c_best")) { TextLink(T("tuup_gym_c_how_score")) { explaining = true } }
            if list.isEmpty { TrainWords(T("tuup_gym_c_none")) }
            ForEach(list.prefix(shown)) { ScoredRow(s: s, e: $0.exercise, score: $0.score) }
            if list.count > shown { QuietButton(T("tuup_gym_c_see_more", list.count - shown)) { shown += 24 } }
            Tail(s: s)
        }
        .onChange(of: mark, initial: true) { old, now in
            if old.aim != now.aim { shown = 12 }
            rank()
        }
        .sheet(isPresented: $tuning) { TuneSheet(c: s.c) { tuning = false } }
        .sheet(isPresented: $explaining) { HowSheet { explaining = false } }
    }

    private var week: some View {
        let sets = TrainMath.credit(weekPairs(s.c, s.picking?.planned ?? [])).of(aim.group)
        let full = sets >= TrainMath.weekGoal
        return TCard {
            HStack(spacing: 12) {
                BodyBit(g: aim.group)
                VStack(alignment: .leading, spacing: 8) {
                    TrainWords(T(s.picking == nil ? "tuup_gym_this_week" : "tuup_gym_c_week_with"))
                    FillBar(sets / TrainMath.weekGoal, full ? Palette.chargeColor : TrainColors.main, height: 8)
                    TrainWords(full ? T("tuup_gym_c_week_full", TrainText.number(sets)) : T("tuup_gym_c_week_left", TrainText.number(sets), TrainText.number(TrainMath.weekGoal)), .headline, Palette.textPrimary)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}

private func scoreColor(_ total: Double) -> Color { total >= 8 ? Palette.chargeColor : total >= 6 ? Palette.statusWarning : Palette.textSecondary }

private func comfortWords(_ comfort: Comfort, _ pain: Set<Pain>, _ e: Exercise) -> String? {
    switch comfort {
    case .fine: return nil
    case .unknown: return T("tuup_gym_c_unknown")
    case .bothers: return T("tuup_gym_c_bothers", Pain.allCases.filter { pain.contains($0) && !e.safeFor.contains($0.code) }.map { T($0.label).lowercased() }.joined(separator: ", "))
    }
}

private struct ScoredRow: View {
    let s: Shop
    let e: Exercise
    let score: Score
    var body: some View {
        CatalogRow(s: s, e: e) {
            if let words = comfortWords(score.comfort, s.settings.pain, e) { TrainWords(words, .subhead, Palette.statusWarning) } else if !score.missing.isEmpty { TrainWords(T("tuup_gym_c_few"), .subhead, Palette.textPrimary) }
        } side: {
            Text(TrainText.number(score.total)).nt(.number(23), scoreColor(score.total)).lineLimit(1).frame(minWidth: 38, alignment: .trailing)
                .accessibilityLabel(T("tuup_gym_c_score_n", TrainText.number(score.total)))
        }
    }
}

private struct PlainRow: View {
    let s: Shop
    let e: Exercise
    var body: some View { CatalogRow(s: s, e: e) { EmptyView() } side: { EmptyView() } }
}

private struct CatalogRow<Words: View, Side: View>: View {
    let s: Shop
    let e: Exercise
    @ViewBuilder let words: () -> Words
    @ViewBuilder let side: () -> Side
    var body: some View {
        HStack(spacing: 10) {
            HStack(spacing: 10) {
                ExerciseThumb(e)
                VStack(alignment: .leading, spacing: 2) {
                    Text(e.name).nt(.headline).lineLimit(2).multilineTextAlignment(.leading)
                    MuscleLine(e)
                    words()
                }.frame(maxWidth: .infinity, alignment: .leading)
                side()
            }.tap { s.go(.show(e.id)) }
            if s.picking?.replacing != nil { SquareButton("TrainSwap", T("tuup_gym_c_use_x", e.name), 44) { s.use(e) } } else if s.picking?.done != nil && s.has(e) {
                SquareButton("TrainCheck", T("tuup_gym_c_take_x", e.name), 44, tint: Palette.chargeColor) { s.use(e) }
            } else { SquareButton("TupPlus", T("tuup_gym_add_x", e.name), 44) { s.use(e) } }
        }.padding(10).background(RoundedRectangle(cornerRadius: 16).fill(Palette.surfaceRaised))
    }
}

private struct HowSheet: View {
    let onClose: () -> Void
    private let why: [(rule: Rule, text: String)] = [
        (.muscle, "tuup_gym_c_h_muscle"), (.progress, "tuup_gym_c_h_progress"), (.week, "tuup_gym_c_h_week"), (.level, "tuup_gym_c_h_level"), (.basic, "tuup_gym_c_h_basic"),
    ]
    var body: some View {
        TrainSheet {
            TrainWords(T("tuup_gym_c_how_score"), .title1, Palette.textPrimary)
            TrainWords(T("tuup_gym_c_how_n"), .body, Palette.textPrimary)
            ForEach(why, id: \.text) { it in
                HStack(spacing: 12) {
                    Text(TrainText.number(it.rule.most)).nt(.number(24)).frame(minWidth: 24)
                    VStack(alignment: .leading, spacing: 0) { TrainWords(T(it.rule.label), .headline, Palette.textPrimary); TrainWords(T(it.text)) }
                }
            }
            TrainWords(T("tuup_gym_c_how_end"))
            PrimaryPill(T("tuup_gym_c_got_it"), action: onClose)
        }
    }
}

// MARK: - Every exercise, by name

private struct AllPage: View {
    let s: Shop
    @State var gear: Gear
    var body: some View {
        let list = s.names.filter(gear.has)
        TrainFrame(T("tuup_gym_exercises"), back: s.back, gap: 10) {
            ChoiceRow { ForEach(Gear.allCases, id: \.self) { g in TrainChoice(T(g.label), gear == g) { gear = g } } }
            TrainHead(T(gear.label)) { Note("\(list.count)") }
            ForEach(list) { PlainRow(s: s, e: $0) }
            Tail(s: s)
        }
    }
}

// MARK: - One exercise

private struct ShowPage: View {
    let s: Shop
    let e: Exercise
    let aim: Aim?
    @State private var deleting = false
    var body: some View {
        let c = s.c
        TrainFrame(e.name, back: s.back) { LikeButton(c: c, e: e) } content: {
            ExerciseFacts(e: e) { if let aim { ScoreCard(c: c, e: e, aim: aim, week: Scoring.setsByMuscle(weekPairs(c, s.picking?.planned ?? []))) } }
            if s.picking == nil, !TrainMath.history(c.data.workouts, e.id).isEmpty { QuietButton(T("tuup_gym_see_progress"), icon: "TupRise") { c.go(.progress(e.id)) } }
            if e.own {
                HStack(spacing: 8) {
                    QuietButton(T("tuup_gym_c_edit")) { s.go(.make(e.id)) }
                    QuietButton(T("tuup_gym_delete"), color: Palette.statusCritical) { deleting = true }
                }
            }
            Color.clear.frame(height: 48)
        }
        .confirm($deleting, T("tuup_gym_c_delete_q"), T("tuup_gym_c_delete_n"), T("tuup_gym_delete")) {
            s.back()
            c.store.changeSettings { x in
                for i in x.own.indices where x.own[i].id == e.id { x.own[i].gone = true }
                x.favorites.removeAll { $0 == e.id }
            }
        }
    }
}

/// The score, rule by rule. Each bar is as long as the rule weighs.
private struct ScoreCard: View {
    let c: TrainContext
    let e: Exercise
    let aim: Aim
    let week: [Muscle: Double]
    var body: some View {
        let now = c.data.settings
        if let score = Scoring.score(e, aim, level: now.level, week: week, pain: now.pain) {
            TrainCard {
                HStack {
                    TrainWords(T("tuup_gym_c_score_for", T(aim.group.label) + (aim.part.map { ", " + T($0.label).lowercased() } ?? "")), .title2, Palette.textPrimary).frame(maxWidth: .infinity, alignment: .leading)
                    Text(TrainText.number(score.total)).nt(.number(38), scoreColor(score.total))
                }
                if let words = comfortWords(score.comfort, now.pain, e) { TrainWords(words, .body, Palette.statusWarning) }
                ForEach(Rule.allCases, id: \.self) { rule in if let points = score.points[rule] { row(rule, points, score) } }
            }
        }
    }

    private func row(_ rule: Rule, _ points: Double, _ score: Score) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack {
                TrainWords(T(rule.label), .headline, Palette.textPrimary).frame(maxWidth: .infinity, alignment: .leading)
                Text(T("tuup_gym_c_of", TrainText.number(points), TrainText.number(rule.most))).nt(.body, Palette.textSecondary)
            }
            GeometryReader { g in FillBar(points / rule.most, Palette.textPrimary, height: 7).frame(width: g.size.width * min(1, 0.25 + 0.15 * rule.most)) }.frame(height: 7)
            TrainWords(why(rule, points, score))
        }
    }

    private func why(_ rule: Rule, _ points: Double, _ score: Score) -> String {
        func names(_ l: [Muscle]) -> String { labels(l.map(\.label)) }
        let level = c.data.settings.level
        switch rule {
        case .muscle:
            if score.main.isEmpty { return T("tuup_gym_c_w_helps", names(e.secondary.filter { aim.muscles.contains($0) })) }
            return points == rule.most ? T("tuup_gym_c_w_main", names(score.main)) : T("tuup_gym_c_w_shared", names(score.main), T(e.primary[0].label))
        case .progress: return T(e.timed ? "tuup_gym_c_w_time" : e.bodyweight ? "tuup_gym_c_w_body" : "tuup_gym_c_w_weight")
        case .week:
            if score.main.isEmpty { return T("tuup_gym_c_w_not_main") }
            return score.missing.isEmpty ? T("tuup_gym_c_w_week_ok") : T("tuup_gym_c_w_week", names(score.missing))
        case .level: return T(e.own ? "tuup_gym_c_w_own" : e.level == level ? "tuup_gym_c_w_level" : e.level < level ? "tuup_gym_c_w_easy" : "tuup_gym_c_w_hard")
        case .basic: return T(points > 0 ? "tuup_gym_c_w_basic" : "tuup_gym_c_w_other")
        }
    }
}

// MARK: - The person's own exercise

/// One muscle for each name on screen.
private let named: [Muscle] = [
    .frontDelt, .sideDelt, .rearDelt, .pecs, .lats, .trapezius, .biceps, .triceps, .forearms,
    .rectus, .obliques, .erectors, .gluteMax, .quadriceps, .hamstrings, .adductors, .gastrocnemius,
]

private struct OwnPage: View {
    let c: TrainContext
    let old: OwnExercise?
    let back: () -> Void
    let onDone: (Exercise, Bool) -> Void
    @State private var name: String
    @State private var main: Muscle?
    @State private var helps: [Muscle]
    @State private var weighted: Bool
    @State private var timed: Bool

    init(c: TrainContext, old: OwnExercise?, back: @escaping () -> Void, onDone: @escaping (Exercise, Bool) -> Void) {
        self.c = c; self.old = old; self.back = back; self.onDone = onDone
        _name = State(initialValue: old?.name ?? "")
        _main = State(initialValue: old?.main)
        _helps = State(initialValue: old?.helps ?? [])
        _weighted = State(initialValue: old?.weighted ?? true)
        _timed = State(initialValue: old?.timed ?? false)
    }

    private var typed: String { name.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let ready = !typed.isEmpty && main != nil
        TrainFrame(T(old == nil ? "tuup_gym_c_make_title" : "tuup_gym_c_edit"), back: back) {
            TrainCard(10) {
                TrainHead(T("tuup_gym_name"))
                TextField("", text: $name, prompt: Text(T("tuup_gym_c_name_hint")).foregroundStyle(Palette.textSecondary))
                    .font(NT.body.font).foregroundStyle(Palette.textPrimary).tint(Palette.accent).submitLabel(.done)
                    .padding(.horizontal, 14).frame(minHeight: 48).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset))
                    .onChange(of: name) { _, typed in if typed.count > 40 { name = String(typed.prefix(40)) } }
            }
            TrainCard(10) {
                TrainHead(T("tuup_gym_c_main_q"))
                FlowRow { ForEach(named, id: \.self) { m in TrainChoice(T(m.label), main == m) { main = m; helps.removeAll { $0 == m } } } }
            }
            TrainCard(10) {
                TrainHead(T("tuup_gym_c_helps_q")) { Note(T("tuup_gym_c_optional")) }
                FlowRow {
                    ForEach(named.filter { $0 != main }, id: \.self) { m in
                        TrainChoice(T(m.label), helps.contains(m)) { if helps.contains(m) { helps.removeAll { $0 == m } } else { helps.append(m) } }
                    }
                }
            }
            TrainCard(10) {
                TrainHead(T("tuup_gym_c_weight_q"))
                FlowRow {
                    TrainChoice(T("tuup_gym_c_with_weight"), weighted) { weighted = true }
                    TrainChoice(T("tuup_gym_place_floor"), !weighted) { weighted = false }
                }
                TrainHead(T("tuup_gym_c_count_q"))
                FlowRow {
                    TrainChoice(T("tuup_gym_reps_title"), !timed) { timed = false }
                    TrainChoice(T("tuup_gym_seconds"), timed) { timed = true }
                }
            }
            PrimaryPill(T(!ready ? "tuup_gym_c_need" : old == nil ? "tuup_gym_c_create" : "tuup_gym_save"), action: save).disabled(!ready)
        }
    }

    private func save() {
        guard let main else { return }
        let made = OwnExercise(id: old?.id ?? "own-" + TrainStore.newId(), name: typed, main: main, helps: helps, weighted: weighted, timed: timed)
        c.store.changeSettings { s in
            if let i = s.own.firstIndex(where: { $0.id == made.id }) { s.own[i] = made } else { s.own.append(made) }
        }
        onDone(made.exercise, old == nil)
    }
}

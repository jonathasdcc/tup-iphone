import StrandAnalytics
import StrandDesign
import SwiftUI
import TupTrain

// The first page of the Training tab. Twin of the Android files TrainScreen.kt and TrainMap.kt.

/// Every page of the tab but the first.
struct TrainPageView: View {
    let route: TrainRoute
    var body: some View {
        TrainLoaded { c in
            switch route {
            case .run: RunPage(c: c)
            case .done: DonePage(c: c)
            case .make: MakePage(c: c)
            case .list: ExerciseListPage(c: c)
            case .ladders: LaddersPage(c: c)
            case .muscles: MusclesPage(c: c)
            case .days: DaysPage(c: c)
            case .settings: TrainSettingsPage(back: c.back)
            case .exercise(let id): if let e = c.catalog[id] { ExercisePage(c: c, e: e) }
            case .progress(let id): if let e = c.catalog[id] { ProgressPage(c: c, e: e) }
            case .plan(let id): PlanPage(c: c, id: id)
            case .workout(let id): WorkoutPage(c: c, id: id)
            }
        }
    }
}

struct TrainHome: View {
    @ObservedObject private var hub = TrainHub.shared
    @State private var picking: TrainDay?

    var body: some View {
        TrainLoaded { c in
            let today = TrainDay.today
            TrainFrame(T("tuup_gym_tab")) { TextLink(T("tuup_gym_history")) { c.go(.days) } } content: {
                if let s = hub.session { RunningCard(c: c, s: s) } else { TodayCard(c: c, today: today) }
                TrainWeekCard(c: c, today: today) { picking = $0 }
                HStack(spacing: 8) {
                    Shortcut(icon: "TrainAsk", label: T("tuup_gym_make")) { c.go(.make) }
                    Shortcut(icon: "TrainList", label: T("tuup_gym_exercises")) { c.go(.list) }
                    Shortcut(icon: "TrainBar", label: T("tuup_gym_calisthenics")) { c.go(.ladders) }
                }
                TrainMapCard(c: c, today: today)
                PlansCard(c: c, today: today)
                MusclesCard(c: c, today: today)
                SportsCard(open: c.open)
            }
            .sheet(item: $picking) { DaySheet(c: c, day: $0) { picking = nil } }
            // The workout ended, here or by itself: show how it went.
            .onChange(of: hub.finished?.workout.id, initial: true) { _, id in if id != nil { c.open.reset([.train(.done)]) } }
        }
    }
}

extension TrainDay: @retroactive Identifiable { public var id: Int { number } }

private struct RunningCard: View {
    let c: TrainContext
    let s: Session
    var body: some View {
        TrainCard {
            Text(T("tuup_gym_running")).nt(.subhead, Palette.chargeColor)
            TrainWords(s.name, .title1, Palette.textPrimary)
            Text(T("tuup_gym_sets_of", s.setsDone, s.setsPlanned)).nt(.body, Palette.textSecondary)
            PrimaryPill(T("tuup_gym_continue")) { c.go(.run) }
        }
    }
}

private struct TodayCard: View {
    let c: TrainContext
    let today: TrainDay
    @EnvironmentObject private var repo: Repository

    var body: some View {
        let mark = c.data.mark(today)
        let plan = c.data.plan(for: today)
        TrainCard(14) {
            if let done = c.data.workouts(on: today).first {
                let pairs = TrainMath.pairs([done], c.catalog)
                TodayTop(label: T("tuup_gym_today_done"), title: done.name.isEmpty ? T("tuup_gym_free") : done.name,
                         lines: [setsWord(done.sets.count), minutesWord(done.end - done.start)], pairs: pairs, tint: Palette.chargeColor) { EmptyView() }
                QuietButton(T("tuup_gym_see_summary")) { c.go(.workout(done.id)) }
            } else if mark == .rest {
                HStack(spacing: 14) {
                    TileIcon("TupSeat", TrainColors.rest, 52)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(T("tuup_gym_rest_today")).nt(.title1)
                        TrainWords(nextTraining, .body)
                    }
                }
                if let plan { QuietButton(T("tuup_gym_train_anyway")) { c.begin(plan) } }
            } else if let plan {
                let planned: Bool = { if case .workout = mark { return true } else { return false } }()
                TodayTop(label: T(planned ? "tuup_gym_today" : "tuup_gym_suggested"), title: plan.name,
                         lines: ["\(T("tuup_gym_n_exercises", plan.items.count)) \u{00B7} \(setsWord(plan.items.reduce(0) { $0 + $1.sets }))", T("tuup_gym_about_min", c.minutes(plan.items))],
                         pairs: TrainMath.pairs(plan.items, c.catalog), tint: Palette.textSecondary) {
                    if let r = repo.today?.recovery {
                        HStack(spacing: 7) {
                            ColorDot(Palette.recoveryColor(r), 9)
                            Text(T("tuup_gym_recovery", whole(r))).nt(.headline, Palette.recoveryColor(r)).lineLimit(1).minimumScaleFactor(0.8)
                        }.padding(.top, 6)
                    }
                }
                PrimaryPill(T("tuup_gym_begin")) { c.begin(plan) }
            } else {
                HStack(alignment: .top, spacing: 8) {
                    VStack(alignment: .leading, spacing: 8) {
                        TrainWords(T("tuup_gym_first_title"), .title1, Palette.textPrimary)
                        TrainWords(T("tuup_gym_first_text"), .body)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                    BodySide(back: false, 170, color: exerciseColor(["chest", "quadriceps", "abdominals"], []))
                }
                PrimaryPill(T("tuup_gym_make_mine")) { c.go(.make) }
            }
        }
    }

    private var nextTraining: String {
        for n in 1...7 {
            let day = today + n
            guard let mark = c.data.mark(day), mark != .rest else { continue }
            let when = n == 1 ? T("tuup_gym_tomorrow") : fullDay(day)
            if case .workout(let id) = mark, let name = c.data.plan(id)?.name { return T("tuup_gym_next_named", when, name) }
            return T("tuup_gym_next_plain", when)
        }
        return T("tuup_gym_rest_text")
    }
}

private struct TodayTop<Extra: View>: View {
    let label: String
    let title: String
    let lines: [String]
    let pairs: [ExerciseSets]
    let tint: Color
    @ViewBuilder let extra: () -> Extra
    var body: some View {
        let main = regionsOf(pairs, main: true)
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 4) {
                Text(label).nt(NT.subhead.bold(.medium), tint)
                Text(title).nt(NT.title1.scaled(1.1)).lineLimit(3)
                ForEach(lines, id: \.self) { TrainWords($0, .body) }
                extra()
            }.frame(maxWidth: .infinity, alignment: .leading).padding(.top, 4)
            BodySide(back: showsBack(main), 180, color: exerciseColor(main, regionsOf(pairs, main: false)))
        }
    }
}

private struct Shortcut: View {
    let icon: String
    let label: String
    let action: () -> Void
    var body: some View {
        TapCard(action) {
            VStack(spacing: 8) {
                TIcon(icon, 26, Palette.accent)
                Text(label).nt(NT.subhead.bold()).lineLimit(1).fixedSize()
            }.frame(maxWidth: .infinity).frame(width: nil).padding(.vertical, 2)
        }
    }
}

private struct PlansCard: View {
    let c: TrainContext
    let today: TrainDay
    var body: some View {
        TrainCard(6) {
            TrainHead(T("tuup_gym_my_plans")) { TextLink(T("tuup_gym_build"), Palette.accent, icon: "TupPlus") { c.go(.plan("")) } }
            if c.data.plans.isEmpty { TrainWords(T("tuup_gym_no_plans")) }
            ForEach(Array(c.data.plans.enumerated()), id: \.element.id) { i, p in
                if i > 0 { RowLine() }
                row(p)
            }
        }
    }

    private func row(_ p: Plan) -> some View {
        let main = regionsOf(TrainMath.pairs(p.items, c.catalog), main: true)
        let days = c.data.settings.week.indices.filter { c.data.settings.week[$0] == .workout(p.id) }.map { shortDay(TrainMath.weekStart(today) + $0) }.joined(separator: ", ")
        let last = c.data.workouts.first { $0.planId == p.id }?.day
        let note = [days, T("tuup_gym_n_exercises", p.items.count), last.map { agoWord($0, today) } ?? ""].filter { !$0.isEmpty }.joined(separator: " \u{00B7} ")
        return HStack(spacing: 12) {
            BodySide(back: showsBack(main), 46, color: exerciseColor(main, [])).frame(width: 44, height: 52)
                .background(RoundedRectangle(cornerRadius: 12).fill(Palette.surfaceInset))
            VStack(alignment: .leading, spacing: 0) {
                Text(p.name).nt(.headline).lineLimit(1)
                Text(note).nt(.subhead, Palette.textSecondary).lineLimit(1)
            }.frame(maxWidth: .infinity, alignment: .leading)
            Chevron()
        }.padding(.vertical, 4).frame(minHeight: 60).tap { c.go(.plan(p.id)) }
    }
}

private struct MusclesCard: View {
    let c: TrainContext
    let today: TrainDay
    var body: some View {
        let pairs = TrainMath.pairs(TrainMath.inWeek(c.data.workouts, today), c.catalog)
        let sets = TrainMath.credit(pairs)
        let regions = TrainMath.regions(pairs)
        TapCard({ c.go(.muscles) }) {
            VStack(alignment: .leading, spacing: 12) {
                TrainHead(T("tuup_gym_week_muscles")) { Chevron() }
                HStack(spacing: 12) {
                    BodyPair(128, T("tuup_gym_week_muscles")) { TrainColors.heat(regions[$0] ?? 0) }
                    VStack(spacing: 9) {
                        ForEach(MuscleGroup.withGoal.stable { sets.of($0) > sets.of($1) }.prefix(6), id: \.self) { SetsBar(T($0.label), sets.of($0), 98) }
                    }
                }
                RowLine()
                MissingWords(sets: sets, empty: pairs.isEmpty)
            }
        }
    }
}

struct MissingWords: View {
    let sets: [MuscleGroup: MuscleSets]
    let empty: Bool
    var body: some View {
        let missing = MuscleGroup.withGoal.filter { sets.of($0) < TrainMath.weekGoal / 2 }.stable { sets.of($0) < sets.of($1) }
        VStack(alignment: .leading, spacing: 0) {
            if empty { TrainWords(T("tuup_gym_week_empty")) } else if missing.isEmpty { TrainWords(T("tuup_gym_week_ok"), .headline, Palette.chargeColor) } else {
                TrainWords(T("tuup_gym_missing"))
                TrainWords(groupNames(Array(missing.prefix(4))) + (missing.count > 4 ? T("tuup_gym_and_more", missing.count - 4) : ""), .headline, Palette.statusWarning)
            }
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct SportsCard: View {
    let open: TupOpen
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var router: NavRouter
    @State private var choosing = false
    private let sports: [(sport: String, label: String)] = [("Running", "tuup_gym_run"), ("Walking", "tuup_gym_walk"), ("Cycling", "tuup_gym_bike"), ("", "tuup_gym_more")]
    var body: some View {
        TrainCard {
            TrainHead(T("tuup_gym_sports"))
            if model.activeWorkout != nil {
                QuietButton(T("tuup_gym_running"), color: Palette.accent) { router.openActiveWorkout() }
            } else {
                HStack(spacing: 8) {
                    ForEach(sports, id: \.label) { it in
                        VStack(spacing: 6) {
                            TIcon(it.sport.isEmpty ? "MoreHorizOutline" : tupSportIcon(it.sport), 24, TrainColors.main)
                            Text(T(it.label)).nt(.overline).lineLimit(1).minimumScaleFactor(0.8)
                        }.frame(maxWidth: .infinity).frame(height: 72).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset))
                            .tap { if it.sport.isEmpty { choosing = true } else { start(it.sport) } }
                    }
                }
            }
        }
        .workoutSelectionCover(isPresented: $choosing) { StartWorkoutSheet { start($0) } }
    }
    private func start(_ sport: String) {
        model.startWorkout(sport: sport)
        router.openActiveWorkout()
    }
}

// MARK: - Training and rest days

/// The seven days of this week: done, to do, or rest. Tapping one says what it is.
private struct TrainWeekCard: View {
    let c: TrainContext
    let today: TrainDay
    let onPick: (TrainDay) -> Void
    var body: some View {
        let first = TrainMath.weekStart(today)
        let planned = (0..<7).filter { n in c.data.mark(first + n).map { $0 != .rest } ?? false }.count
        let done = TrainMath.inWeek(c.data.workouts, today).map(\.day).distinct().count
        TrainCard {
            TrainHead(T("tuup_gym_my_week")) {
                if planned > 0 { Note(T("tuup_gym_done_of", done, max(planned, done))) } else if done > 0 { Note(T("tuup_gym_done_n", done)) }
            }
            HStack(spacing: 6) {
                ForEach(0..<7, id: \.self) { n in DayBox(c: c, day: first + n, today: today, letter: true) { onPick(first + n) } }
            }
            if !c.data.settings.anyMark && c.data.settings.dates.isEmpty { TrainWords(T("tuup_gym_week_hint")) } else { DayKeys() }
        }
    }
}

struct DayKeys: View {
    var body: some View {
        HStack(spacing: 14) {
            TrainKey(Palette.chargeColor, T("tuup_gym_day_done"))
            TrainKey(TrainColors.main, T("tuup_gym_day_train"))
            TrainKey(TrainColors.rest, T("tuup_gym_day_rest"))
        }
    }
}

struct DayBox: View {
    let c: TrainContext
    let day: TrainDay
    let today: TrainDay
    let letter: Bool
    let onTap: () -> Void
    var body: some View {
        let done = c.data.workouts.contains { $0.day == day }
        let mark = c.data.mark(day)
        let word = done ? "tuup_gym_day_done" : mark == .rest ? "tuup_gym_day_rest" : mark != nil ? "tuup_gym_day_train" : "tuup_gym_day_none"
        Button(action: onTap) {
            VStack(spacing: 3) {
                if letter { Text(shortDay(day)).nt(.caption, Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8) }
                Text("\(day.parts.day)").nt(.number(15))
                Group {
                    if done { TIcon("TrainCheck", 18, Palette.chargeColor) } else if mark == .rest { TIcon("TupMinus", 16, TrainColors.rest) } else if mark != nil {
                        TIcon("TrainDumbbell", 17, day < today ? Palette.textTertiary : TrainColors.main)
                    } else { Color.clear }
                }.frame(width: 18, height: 18)
            }
            .padding(.vertical, 7).frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 12).fill(Palette.surfaceInset))
            .overlay { if day == today { RoundedRectangle(cornerRadius: 12).strokeBorder(Palette.textPrimary, lineWidth: 1.5) } }
            .contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel("\(fullDay(day)) \(day.parts.day). \(T(word))")
    }
}

/// Marks a day: which workout, just training, or rest; for that day only or for every week.
struct DaySheet: View {
    let c: TrainContext
    let day: TrainDay
    let onClose: () -> Void
    @State private var weekly = true

    private func mark(_ m: DayMark?) {
        if weekly { c.store.markWeekday(day, m) } else { c.store.markDay(day, m) }
        onClose()
    }
    var body: some View {
        let now = c.data.mark(day)
        TrainSheet {
            Text("\(fullDay(day).upperFirst), \(dayAndMonth(day.key))").nt(.title2)
            ForEach(c.data.workouts(on: day)) { w in
                SetRow(w.name.isEmpty ? T("tuup_gym_free") : w.name, T("tuup_gym_see_summary"), icon: "TrainCheck", tint: Palette.chargeColor, onTap: { onClose(); c.go(.workout(w.id)) })
            }
            TupSegments([true, false], weekly, label: { T($0 ? "tuup_gym_every_week" : "tuup_gym_only_day") }) { weekly = $0 }
            VStack(spacing: 0) {
                ForEach(c.data.plans) { p in
                    row(p.name, "TrainDumbbell", TrainColors.main, now == .workout(p.id)) { mark(.workout(p.id)) }
                    RowLine()
                }
                row(T(c.data.plans.isEmpty ? "tuup_gym_mark_train" : "tuup_gym_mark_any"), "TrainDumbbell", TrainColors.main, now == .train) { mark(.train) }
                RowLine()
                row(T("tuup_gym_mark_rest"), "TupMinus", TrainColors.rest, now == .rest) { mark(.rest) }
                // Clearing one day cannot undo what is marked for every week, so it is only offered where it does something.
                if weekly ? now != nil : c.data.settings.dates[day] != nil {
                    RowLine()
                    row(T("tuup_gym_mark_none"), "TrainClose", Palette.textSecondary, false) { mark(nil) }
                }
            }
        }
    }
    private func row(_ text: String, _ icon: String, _ tint: Color, _ on: Bool, _ action: @escaping () -> Void) -> some View {
        SetRow(text, icon: icon, tint: tint, chevron: false, onTap: action) { if on { TIcon("TrainCheck", 22, Palette.accent) } }
    }
}

// MARK: - Every training day of the last months

/// Effort is stored from 0 to 100. Below the first number a workout is as light as it gets, above the second as hard.
private let easy = 24.0
private let hard = 76.0

/// Stronger for a harder workout. One the strap has no heart rate for sits in the middle.
private func effortTone(_ effort: Double?) -> Color {
    let k = effort.map { min(1, max(0, ($0 - easy) / (hard - easy))) } ?? 0.5
    return Palette.surfaceRaised.mixed(with: TrainColors.main, 0.34 + 0.66 * k)
}

/// Stronger for a harder day, with the days marked as rest in outline.
private struct TrainMapCard: View {
    let c: TrainContext
    let today: TrainDay
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    @State private var efforts: [Int: Double] = [:]
    @State private var picked: String?

    var body: some View {
        // Nothing trained yet: the card would only be an empty box above the plans.
        if !c.data.workouts.isEmpty { card.task(id: c.data.workouts) { efforts = await c.hub.efforts() } }
    }

    private var card: some View {
        let byDay = Dictionary(grouping: c.data.workouts) { $0.day.key }.mapValues { all in
            all.sorted { (efforts[$0.start] ?? -1, -$0.start) > (efforts[$1.start] ?? -1, -$1.start) }
        }
        let first = byDay.keys.min() ?? today.key
        let start = DayMapMath.start(first: first, today: today.key)
        let shown = start...max(start, today.key)
        let day = (picked ?? byDay.keys.filter { shown.contains($0) }.max()).flatMap { shown.contains($0) ? $0 : nil } ?? today.key
        let here = byDay[day] ?? []
        let marks = c.data
        // The weekly plan says nothing about the time before the first workout.
        let rests: (String) -> Bool = { d in d >= first && byDay[d] == nil && TrainDay(d).map { marks.mark($0) == .rest } == true }
        let number = here.first.flatMap { efforts[$0.start] }.map { UnitFormatter.effortDisplay($0, scale: UnitPrefs.resolveEffortScale(scaleRaw)) } ?? "\u{2013}"
        let name: String = here.first.map { ($0.name.isEmpty ? T("tuup_gym_free") : $0.name) + (here.count > 1 ? " +\(here.count - 1)" : "") }
            ?? T(rests(day) ? "tuup_gym_day_rest" : "tuup_map_no_training")
        let date = day == today.key ? T("tuup_map_today") : dayAndMonth(day)
        let known = efforts
        return TCard {
            MapHeader(icon: "TrainDumbbell", tint: TrainColors.main, title: T("tuup_map_training"), under: name, number: number, date: here.isEmpty ? date : T("tuup_map_effort", date))
                .padding(.bottom, 12)
            DayMap(start: start, today: today.key, selected: day, title: T("tuup_map_training"), value: "\(weekdayAndDay(day)), \(name), \(number)",
                   color: { d in byDay[d].map { effortTone(known[$0[0].start]) } }, onSelect: { picked = $0 }, hollow: rests)
            HStack(spacing: 0) {
                HStack(spacing: 6) {
                    Caption(T("tuup_map_light"))
                    LinearGradient(colors: (0...4).map { effortTone(easy + (hard - easy) * Double($0) / 4) }, startPoint: .leading, endPoint: .trailing)
                        .frame(width: 48, height: 7).clipShape(RoundedRectangle(cornerRadius: 4))
                    Caption(T("tuup_map_hard"))
                }
                Spacer(minLength: 4)
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 3.5).strokeBorder(Palette.textTertiary, lineWidth: 1.5).frame(width: 13, height: 13)
                    Caption(T("tuup_map_rest"))
                }
                Spacer(minLength: 4)
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 3.5).fill(Palette.surfaceInset).frame(width: 13, height: 13)
                    Caption(T("tuup_map_none_short"))
                }
            }.padding(.top, 12)
        }
    }
}

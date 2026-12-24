import StrandAnalytics
import StrandDesign
import SwiftUI
import TupTrain

// Days, muscles, calisthenics and the tab's settings. Twin of the Android file TrainDays.kt.

struct DaysPage: View {
    let c: TrainContext
    @State private var month = DayKey.month(TrainDay.today.key)
    @State private var picking: TrainDay?

    var body: some View {
        let today = TrainDay.today
        let bounds = DayKey.bounds(month: month)
        let first = TrainDay(bounds.first) ?? today
        let last = TrainDay(bounds.last) ?? today
        let start = TrainMath.weekStart(first)
        let these = c.data.workouts.filter { DayKey.month($0.day.key) == month }
        TrainFrame(T("tuup_gym_days"), back: c.back) {
            TrainCard(8) {
                HStack(spacing: 8) {
                    Text("\(monthName(month).upperFirst) \(String(month.prefix(4)))").nt(.title2).frame(maxWidth: .infinity, alignment: .leading)
                    SquareButton("KeyboardArrowLeft", T("tuup_gym_month_before"), 44) { month = DayKey.month(bounds.first, -1) }
                    SquareButton("KeyboardArrowRight", T("tuup_gym_month_after"), 44) { month = DayKey.month(bounds.first, 1) }
                }
                HStack(spacing: 5) {
                    ForEach(0..<7, id: \.self) { Text(shortDay(start + $0)).nt(.caption, Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity) }
                }
                ForEach(Array(stride(from: start.number, through: last.number, by: 7)), id: \.self) { week in
                    HStack(spacing: 5) {
                        ForEach(0..<7, id: \.self) { n in
                            let day = TrainDay(number: week + n)
                            if day >= first && day <= last { DayBox(c: c, day: day, today: today, letter: false) { picking = day } } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 1) }
                        }
                    }
                }
                DayKeys().padding(.top, 4)
            }
            TrainWords(T("tuup_gym_days_hint"))
            TrainCard(6) {
                TrainHead(T("tuup_gym_month_workouts")) { if !these.isEmpty { Note("\(these.count)") } }
                if these.isEmpty { TrainWords(T("tuup_gym_month_empty")) }
                ForEach(Array(these.enumerated()), id: \.element.id) { i, w in
                    if i > 0 { RowLine() }
                    let volume = TrainMath.volume(w, c.catalog)
                    SetRow(w.name.isEmpty ? T("tuup_gym_free") : w.name,
                           ([dayWord(w.day), minutesWord(w.end - w.start), setsWord(w.sets.count)] + (volume > 0 ? [TrainText.kg(volume)] : [])).joined(separator: " \u{00B7} "),
                           icon: "TrainDumbbell", tint: Palette.chargeColor, onTap: { c.go(.workout(w.id)) })
                }
            }
        }
        .sheet(item: $picking) { DaySheet(c: c, day: $0) { picking = nil } }
    }
}

// MARK: - Muscles

struct MusclesPage: View {
    let c: TrainContext
    @State private var week = true
    @State private var open: MuscleGroup?

    var body: some View {
        let used = week ? TrainMath.inWeek(c.data.workouts, .today) : Array(c.data.workouts.prefix(1))
        let pairs = TrainMath.pairs(used, c.catalog)
        let sets = TrainMath.credit(pairs)
        TrainFrame(T("tuup_gym_muscles"), back: c.back) {
            TupSegments([true, false], week, label: { T($0 ? "tuup_gym_this_week" : "tuup_gym_last_workout") }) { week = $0 }
            drawing(pairs)
            if week { TrainCard { MissingWords(sets: sets, empty: pairs.isEmpty) } } else if pairs.isEmpty { TrainWords(T("tuup_gym_no_history")) }
            TrainCard(4) {
                TrainHead(T("tuup_gym_sets_per")) { if week { Note(T("tuup_gym_goal_10")) } }
                ForEach(groups(sets), id: \.self) { g in group(g, sets.of(g), pairs) }
            }
            TrainWords(T("tuup_gym_count_how"))
        }
    }

    private func groups(_ sets: [MuscleGroup: MuscleSets]) -> [MuscleGroup] {
        let extra = MuscleGroup.allCases.filter { sets[$0] != nil && !MuscleGroup.withGoal.contains($0) }
        return (MuscleGroup.withGoal + extra).filter { week || sets[$0] != nil }.stable { sets.of($0) > sets.of($1) }
    }

    private func drawing(_ pairs: [ExerciseSets]) -> some View {
        let regions = TrainMath.regions(pairs)
        let paint = exerciseColor(regionsOf(pairs, main: true), regionsOf(pairs, main: false))
        let weekly = week
        return TCard {
            VStack(spacing: 12) {
                BodyPair(300, T("tuup_gym_muscles")) { weekly ? TrainColors.heat(regions[$0] ?? 0) : paint($0) }
                if week {
                    HStack(spacing: 6) {
                        Note(T("tuup_gym_less"))
                        ForEach([0.0, 2, 5, 8, 10], id: \.self) { RoundedRectangle(cornerRadius: 3).fill(TrainColors.heat($0)).frame(width: 22, height: 10) }
                        Note(T("tuup_gym_ten_more"))
                    }
                } else {
                    HStack(spacing: 16) { TrainKey(TrainColors.main, T("tuup_gym_main")); TrainKey(TrainColors.helps, T("tuup_gym_helps")) }
                }
            }.frame(maxWidth: .infinity)
        }
    }

    private func group(_ g: MuscleGroup, _ sets: Double, _ pairs: [ExerciseSets]) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            SetsBar(T(g.label), sets)
            if open == g {
                let here = pairs.filter { $0.exercise.kind == .strength && ($0.exercise.groups.contains(g) || $0.exercise.alsoGroups.contains(g)) }
                    .stable { $0.exercise.groups.contains(g) && !$1.exercise.groups.contains(g) }
                if here.isEmpty { TrainWords(T("tuup_gym_none_yet")) }
                ForEach(here, id: \.exercise.id) { p in
                    let main = p.exercise.groups.contains(g)
                    HStack(spacing: 8) {
                        ColorDot(main ? TrainColors.main : TrainColors.helps)
                        TrainWords(p.exercise.name + (main ? "" : " (\(T("tuup_gym_half")))")).frame(maxWidth: .infinity, alignment: .leading)
                        Text(TrainText.number(main ? Double(p.sets) : Double(p.sets) / 2)).nt(.number(14))
                    }
                }
            }
        }.padding(.vertical, 6).tap { open = open == g ? nil : g }
    }
}

// MARK: - Calisthenics

struct LaddersPage: View {
    let c: TrainContext
    @State private var ladder = Ladder.push

    private func put(_ n: Int) {
        let key = ladder.key
        c.store.changeSettings { $0.ladders[key] = n }
    }
    var body: some View {
        let steps = ladder.steps.compactMap { c.catalog[$0] }
        let at = min(steps.count, max(0, c.data.settings.ladders[ladder.key] ?? 0))
        TrainFrame(T("tuup_gym_calisthenics"), back: c.back) {
            TrainWords(T("tuup_gym_ladder_note"))
            ChoiceRow { ForEach(Ladder.allCases, id: \.self) { l in TrainChoice(T(l.label), l == ladder) { ladder = l } } }
            if at < steps.count { step(steps[at], at, steps.count) } else {
                TrainCard {
                    TrainWords(T("tuup_gym_ladder_done"), .title2, Palette.textPrimary)
                    QuietButton(T("tuup_gym_ladder_again")) { put(0) }
                }
            }
            TrainCard(6) {
                TrainHead(T("tuup_gym_ladder_path"))
                ForEach(Array(steps.enumerated()), id: \.element.id) { i, e in
                    HStack(spacing: 12) {
                        ExerciseThumb(e, 46)
                        TrainWords(e.name, .headline, i == at ? Palette.accent : Palette.textPrimary).frame(maxWidth: .infinity, alignment: .leading)
                        if i < at { TIcon("TrainCheck", 22, Palette.chargeColor) } else if i == at { Note(T("tuup_gym_here"), Palette.accent) }
                    }.frame(minHeight: 56).tap { put(i) }
                }
            }
            QuietButton(T("tuup_gym_make_calis"), icon: "TrainAsk") { c.go(.make) }
        }
    }

    @ViewBuilder private func step(_ now: Exercise, _ at: Int, _ count: Int) -> some View {
        let reached = Ladder.reached(now, c.data.workouts)
        let goal = Ladder.goal(now)
        let train = { c.begin(Plan(id: "", name: now.name, items: [PlanItem(exercise: now.id, sets: 3, low: goal, high: goal, rest: c.data.settings.rest)])) }
        ExerciseMotion(e: now, size: 230).tap { c.go(.exercise(now.id)) }
        TrainCard {
            VStack(alignment: .leading, spacing: 3) {
                Text(T("tuup_gym_step_of", at + 1, count)).nt(.subhead, Palette.accent)
                TrainWords(now.name, .title1, Palette.textPrimary)
                MuscleLine(now)
            }
            RowLine()
            TrainWords(T("tuup_gym_ladder_goal", "3 \u{00D7} \(goal)" + (now.timed ? " s" : "")), .headline, Palette.textPrimary)
            if reached { TrainWords(T("tuup_gym_ladder_hit"), .body, Palette.chargeColor) }
            PrimaryPill(T(reached ? "tuup_gym_ladder_next" : "tuup_gym_ladder_train")) { if reached { put(at + 1) } else { train() } }
            QuietButton(T(reached ? "tuup_gym_ladder_train" : "tuup_gym_ladder_next")) { if reached { train() } else { put(at + 1) } }
        }
    }
}

// MARK: - Settings

struct TrainSettingsPage: View {
    let back: () -> Void
    @ObservedObject private var store = TrainHub.shared.store
    @ObservedObject private var tab = TrainTab.shared

    var body: some View {
        let s = store.data.settings
        TrainFrame(T("tuup_gym_tab"), back: back) {
            SetGroup(nil, [AnyView(SetSwitch(T("tuup_gym_s_tab"), T("tuup_gym_s_tab_n"), on: tab.on) { tab.on = $0 })])
            if tab.on && store.data.ready {
                SetGroup(T("tuup_gym_s_strap"), [
                    AnyView(SetSwitch(T("tuup_gym_s_tap"), T("tuup_gym_s_tap_n"), on: s.doubleTap) { v in store.changeSettings { $0.doubleTap = v } }),
                    s.doubleTap ? AnyView(TapTest()) : nil,
                    TrainHub.shared.canCount ? AnyView(SetSwitch(T("tuup_gym_s_count"), T("tuup_gym_s_count_n"), on: s.countReps) { v in store.changeSettings { $0.countReps = v } }) : nil,
                ])
                SetGroup(T("tuup_gym_rest_title"), [
                    AnyView(SetChoice(T("tuup_gym_s_rest"), T("tuup_gym_s_rest_n"), [60, 90, 120, 180], s.rest, label: { TrainText.clock($0) }) { v in store.changeSettings { $0.rest = v } }),
                    AnyView(SetSwitch(T("tuup_gym_s_buzz"), on: s.buzzStrap) { v in store.changeSettings { $0.buzzStrap = v } }),
                    AnyView(SetSwitch(T("tuup_gym_s_phone"), on: s.buzzPhone) { v in store.changeSettings { $0.buzzPhone = v } }),
                ])
                SetGroup(T("tuup_gym_weight"), [
                    AnyView(SetChoice(T("tuup_gym_s_step"), T("tuup_gym_s_step_n"), [1.0, 2, 2.5, 5], s.weightStep, label: { TrainText.kg($0) }) { v in store.changeSettings { $0.weightStep = v } }),
                ])
                SetNote(T("tuup_gym_s_note"))
            }
        }.task { await TrainHub.shared.prepare() }
    }
}

/// Tap the strap and see it answer, before trusting it in a workout.
private struct TapTest: View {
    @ObservedObject private var hub = TrainHub.shared
    @State private var on = false
    var body: some View {
        let taps = hub.testTaps
        SetRow(T("tuup_gym_s_test"), !on ? T("tuup_gym_s_test_n") : taps == 0 ? T("tuup_gym_s_test_wait") : T("tuup_gym_s_test_ok", taps), chevron: false) {
            TextLink(T(on ? "tuup_gym_s_test_stop" : "tuup_gym_s_test_go"), Palette.accent) { on.toggle(); hub.testTaps(on) }
        }.onDisappear { if on { on = false; hub.testTaps(false) } }
    }
}

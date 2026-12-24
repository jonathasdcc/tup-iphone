import StrandDesign
import SwiftUI
import TupTrain

// One exercise: how it is done and how it is going. Twin of the Android file TrainExercises.kt.

struct ExercisePage: View {
    let c: TrainContext
    let e: Exercise
    @State private var adding = false
    var body: some View {
        TrainFrame(e.name, back: c.back) { LikeButton(c: c, e: e) } content: {
            ExerciseFacts(e: e) { EmptyView() }
            if !TrainMath.history(c.data.workouts, e.id).isEmpty { QuietButton(T("tuup_gym_see_progress"), icon: "TupRise") { c.go(.progress(e.id)) } }
            PrimaryPill(T("tuup_gym_add_to_plan")) { adding = true }
        }
        .sheet(isPresented: $adding) { AddToPlan(c: c, e: e) { adding = false } }
    }
}

struct LikeButton: View {
    let c: TrainContext
    let e: Exercise
    var body: some View {
        let on = c.data.settings.favorites.contains(e.id)
        Button {
            c.store.changeSettings { s in if on { s.favorites.removeAll { $0 == e.id } } else { s.favorites.append(e.id) } }
        } label: { TIcon(on ? "Favorite" : "TrainLike", 24).frame(width: 44, height: 44).contentShape(Rectangle()) }
            .buttonStyle(.plain).accessibilityLabel(T("tuup_gym_c_like")).accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// Movement, muscles and steps: the same block in the list, while building and in the middle of a workout.
struct ExerciseFacts<After: View>: View {
    let e: Exercise
    @ViewBuilder let afterPicture: () -> After
    @Environment(\.openURL) private var openURL

    var body: some View {
        if !e.own { ExerciseMotion(e: e, size: 270) }
        afterPicture()
        TrainCard {
            HStack(spacing: 10) {
                BodyPair(164, mainNames(e), color: exerciseColor(e.regions, e.alsoRegions))
                VStack(alignment: .leading, spacing: 14) {
                    muscles(TrainColors.main, "tuup_gym_main", mainNames(e).isEmpty ? "\u{2013}" : mainNames(e))
                    if !helpNames(e).isEmpty { muscles(TrainColors.helps, "tuup_gym_helps", helpNames(e)) }
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
            if e.kind == .strength {
                RowLine()
                VStack(alignment: .leading, spacing: 3) {
                    TrainWords(T("tuup_gym_each_set"))
                    TrainWords((e.groups.map { T($0.label) + " +1" } + e.alsoGroups.map { T($0.label) + " +\u{00BD}" }).joined(separator: " \u{00B7} "), .body, Palette.textPrimary)
                }
            }
        }
        if !e.own { how }
    }

    private func muscles(_ color: Color, _ title: String, _ names: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ColorDot(color, 12).padding(.top, 5)
            VStack(alignment: .leading, spacing: 0) { TrainWords(T(title)); TrainWords(names, .headline, Palette.textPrimary) }
        }
    }

    private var how: some View {
        let levels = ["tuup_gym_easy", "tuup_gym_medium", "tuup_gym_hard"]
        return TrainCard {
            TrainHead(T("tuup_gym_how")) { Note(T(levels[min(2, max(0, e.level - 1))])) }
            ForEach(Array(e.steps.enumerated()), id: \.offset) { i, step in
                HStack(alignment: .top, spacing: 12) {
                    Text("\(i + 1)").nt(.number(13)).frame(width: 24, height: 24).background(Circle().fill(Palette.surfaceInset))
                    TrainWords(step, .body, Palette.textPrimary).frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            QuietButton(T("tuup_gym_video"), icon: "TrainPlay") {
                var link = URLComponents(string: "https://www.youtube.com/results")
                link?.queryItems = [URLQueryItem(name: "search_query", value: T("tuup_gym_video_query", e.name))]
                if let url = link?.url { openURL(url) }
            }
        }
    }
}

struct AddToPlan: View {
    let c: TrainContext
    let e: Exercise
    let onClose: () -> Void
    var body: some View {
        let item = PlanMaker.defaults(e, rest: c.data.settings.rest)
        TrainSheet {
            Text(T("tuup_gym_add_to_which")).nt(.title2)
            VStack(spacing: 0) {
                ForEach(c.data.plans) { p in
                    let has = p.items.contains { $0.exercise == e.id }
                    SetRow(p.name, has ? T("tuup_gym_already_in") : nil, icon: "TrainDumbbell", tint: TrainColors.main, chevron: false, onTap: has ? nil : {
                        var next = p
                        next.items.append(item)
                        c.store.savePlans([next])
                        onClose()
                    })
                    RowLine()
                }
                SetRow(T("tuup_gym_new_plan"), icon: "TupPlus", tint: Palette.accent, chevron: false, onTap: {
                    let plan = Plan(id: TrainStore.newId(), name: T("tuup_gym_plan_n", c.data.plans.count + 1), items: [item])
                    c.store.savePlans([plan])
                    onClose()
                    c.go(.plan(plan.id))
                })
            }
        }
    }
}

// MARK: - Progress in one exercise

struct ProgressPage: View {
    let c: TrainContext
    let e: Exercise

    var body: some View {
        let times = TrainMath.history(c.data.workouts, e.id)
        TrainFrame(e.name, back: c.back) {
            if times.isEmpty { TrainWords(T("tuup_gym_no_history")) } else {
                line(times)
                next
                TrainCard(8) {
                    TrainHead(T("tuup_gym_last_times"))
                    ForEach(Array(times.prefix(12).enumerated()), id: \.element.workout.id) { i, t in
                        if i > 0 { RowLine() }
                        HStack(spacing: 0) {
                            Text(dayAndMonth(t.workout.day.key)).nt(.body, Palette.textSecondary).lineLimit(1).frame(width: 66, alignment: .leading)
                            Text(t.best.weight > 0 ? TrainText.kg(t.best.weight) : "").nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                            Text(t.sets.map { "\($0.reps)" }.joined(separator: " \u{00B7} ") + (e.timed ? " s" : "")).nt(.subhead, Palette.textSecondary)
                        }.frame(minHeight: 38).tap { c.go(.workout(t.workout.id)) }
                    }
                }
            }
        }
    }

    private func line(_ times: [LastTime]) -> some View {
        let weighted = times.contains { $0.best.weight > 0 }
        let shown = Array(times.prefix(20).reversed())
        let points = shown.map { t in weighted ? t.best.weight : Double(t.sets.map(\.reps).max() ?? 0) }
        let unit = weighted ? " kg" : e.timed ? " s" : ""
        return TrainCard(10) {
            TrainHead(T(weighted ? "tuup_gym_weight" : e.timed ? "tuup_gym_seconds" : "tuup_gym_reps_title")) { Note(times.count == 1 ? T("tuup_gym_one_workout") : T("tuup_gym_n_workouts", times.count)) }
            if points.count > 1 {
                ProgressLine(values: points).frame(height: 120)
                HStack {
                    Text("\(dayAndMonth(shown[0].workout.day.key)): \(TrainText.number(points[0]))\(unit)").nt(.subhead, Palette.textSecondary).frame(maxWidth: .infinity, alignment: .leading)
                    Text(TrainText.number(points[points.count - 1]) + unit).nt(.headline)
                }
            } else { Text(TrainText.number(points[0]) + unit).nt(.number(28)) }
        }
    }

    private var next: some View {
        let item = c.data.plans.flatMap(\.items).first { $0.exercise == e.id } ?? PlanMaker.defaults(e, rest: c.data.settings.rest)
        let s = TrainMath.suggest(c.data.workouts, e, item, step: c.data.settings.weightStep)
        let why: String
        if let last = s.last {
            why = s.wentUp ? T("tuup_gym_why_up", TrainText.kg(last.best.weight)) : e.timed || s.weight == 0 ? T("tuup_gym_why_more") : T("tuup_gym_why_same", item.high)
        } else { why = T("tuup_gym_why_first") }
        return TCard {
            HStack(spacing: 12) {
                TileIcon("TupRise", Palette.chargeColor, 44)
                VStack(alignment: .leading, spacing: 0) {
                    TrainWords(T("tuup_gym_next_time", TrainText.load(s.weight, s.reps, e.timed)), .title2, Palette.textPrimary)
                    TrainWords(why)
                }
            }
        }
    }
}

private struct ProgressLine: View {
    let values: [Double]
    var body: some View {
        Canvas { ctx, size in
            guard let low = values.min(), let high = values.max() else { return }
            let span = high > low ? high - low : 1
            let r: CGFloat = 5
            let pts = values.enumerated().map { i, v in
                CGPoint(x: r + (size.width - 2 * r) * CGFloat(i) / CGFloat(max(1, values.count - 1)), y: size.height - 2 * r - CGFloat((v - low) / span) * (size.height - 4 * r))
            }
            ctx.stroke(straight(CGPoint(x: 0, y: size.height), CGPoint(x: size.width, y: size.height)), with: .color(Palette.hairline), lineWidth: 1)
            var line = Path()
            line.addLines(pts)
            ctx.stroke(line, with: .color(TrainColors.main), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))
            for (i, p) in pts.enumerated() { ctx.fill(dot(p, i == pts.count - 1 ? r : r * 0.7), with: .color(TrainColors.main)) }
        }.accessibilityHidden(true)
    }
}

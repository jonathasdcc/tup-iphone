#if DEBUG
import Foundation
import TupTrain

extension TrainHub {
    /// Made-up plans and two months of workouts, for screenshots. `--demo-train` fills them in, and
    /// `--demo-train run` or `--demo-train rest` also starts today's.
    func demo(_ stage: String?) async {
        TrainTab.shared.on = true
        await prepare()
        guard let catalog = store.catalog else { return }
        if store.data.plans.isEmpty { fill(catalog) }
        guard let first = store.data.plans.first else { return }
        if session == nil, stage == "run" || stage == "rest" { start(first) }
        if stage == "rest", session?.phase == .set { setDone() }
    }

    private func fill(_ catalog: Catalog) {
        var a = Answers()
        a.goal = .muscle; a.place = .gym; a.level = 2; a.weekdays = [0, 2, 4]; a.minutes = 60; a.focus = [.chest]; a.pain = []
        guard let made = PlanMaker.make(catalog.picked, a) else { return }
        let plans = made.days.map { d in Plan(id: TrainStore.newId(), name: [T(d.title), d.suffix].filter { !$0.isEmpty }.joined(separator: " "), items: d.items.map(\.item)) }
        store.savePlans(plans)
        store.changeSettings { s in s.week = (0..<7).map { n in made.days.firstIndex { $0.weekday == n }.map { .workout(plans[$0].id) } ?? .rest } }
        let monday = TrainMath.weekStart(.today)
        for week in 0..<8 {
            for (i, d) in made.days.enumerated() where !(week == 3 && i == 1) {
                let day = monday - 7 * week + d.weekday
                guard day < TrainDay.today else { continue }
                var at = Int(day.date.timeIntervalSince1970) + 18 * 3600
                let start = at
                var sets: [DoneSet] = []
                for item in plans[i].items {
                    let e = catalog[item.exercise]
                    let weight = e?.bodyweight == true ? 0 : 40 - Double(week) * 2.5
                    for n in 0..<item.sets {
                        sets.append(DoneSet(exercise: item.exercise, index: n, weight: weight, reps: item.high - n, start: at, end: at + 40, rest: item.rest))
                        at += 40 + item.rest
                    }
                }
                store.saveWorkout(DoneWorkout(id: TrainStore.newId(), planId: plans[i].id, name: plans[i].name, start: start, end: at, sets: sets), catalog)
            }
        }
    }
}
#endif

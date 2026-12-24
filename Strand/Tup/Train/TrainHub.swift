import AudioToolbox
import StrandAnalytics
import SwiftUI
import TupTrain
import UserNotifications
import WhoopProtocol
import WhoopStore

/// What the end screen shows beside the sets themselves.
struct Finished: Equatable {
    let workout: DoneWorkout
    var heart: [HRSample] = []
    var averageHr: Int?
    var peakHr: Int?
    var effort: Double?
    var calories: Double?
    var records: [NewRecord] = []
}

/// The strap during a workout, as far as the screen needs to know.
struct StrapView: Equatable {
    var connected = false
    /// Movement is arriving, so the next set will be counted.
    var counting = false
    var heart: Int?
}

/// Whether the tab shows, and what a notification asked to open.
@MainActor final class TrainTab: ObservableObject {
    static let shared = TrainTab()
    private static let key = "tup.train.tab"
    @Published var on = UserDefaults.standard.bool(forKey: key) {
        didSet { UserDefaults.standard.set(on, forKey: Self.key) }
    }
}

/// Runs the strength workout. It lives with the app and not with a screen, so the workout goes on when the phone is
/// locked: the strap's double tap, the rest clock and the lock screen all come through here.
@MainActor final class TrainHub: ObservableObject {
    static let shared = TrainHub()
    let store = TrainStore()

    @Published private(set) var session: Session?
    @Published private(set) var strap = StrapView()
    @Published private(set) var finished: Finished?
    /// Taps felt while the test screen is open.
    @Published private(set) var testTaps = 0

    private weak var app: AppModel?
    private var motion = MotionBuffer()
    private var heart: [HRSample] = []
    private var ticker: Task<Void, Never>?
    private var testing = false
    private var loading: Task<Void, Never>?
    /// Shows the running workout on the lock screen; nil takes it away.
    var onLockScreen: (LockScreen?) -> Void = { _ in }

    struct LockScreen: Equatable {
        var resting: Bool
        var title: String
        var status: String
        var detail: String?
        var next: String
        var since: Date
        var restEnds: Date?
        var heart: Int?
    }

    private static let sessionKey = "tup.train.session"
    private static let restNotice = "tup.train.rest"
    private static let maxSet = 4 * 60_000
    private static let lastPacket = 1.3
    private static let countingFor = 8_000
    private static let fewestReps = 3
    private static let forgotten = 45 * 60_000

    private var settings: TrainSettings { store.data.settings }
    private var now: Int { Int(Date().timeIntervalSince1970 * 1000) }

    func attach(_ app: AppModel) {
        self.app = app
        store.database = { [weak app] in await app?.repo.storeHandle() }
        let center = NotificationCenter.default
        center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { TrainHub.shared.noticeRest() }
        }
        center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { TrainHub.shared.dropNotice() }
        }
        restore()
    }

    /// Reads everything the tab needs, and picks up a workout that was running when the app was closed.
    func prepare() async {
        if loading == nil {
            loading = Task {
                await store.load()
                await Self.loadExercises()
                store.gatherExercises()
            }
        }
        await loading?.value
        // The database may not have been open yet.
        if !store.data.ready { loading = nil }
    }

    nonisolated static func loadExercises() async {
        guard Exercises.catalog == nil, let file = Bundle.main.url(forResource: "exercises", withExtension: "json", subdirectory: "train") else { return }
        _ = try? Exercises.load(file)
    }

    private func restore() {
        guard session == nil, let saved = Session(saved: UserDefaults.standard.data(forKey: Self.sessionKey)) else { return }
        begin(saved)
        Task { await prepare() }
    }

    // MARK: Running a workout

    func start(_ plan: Plan) {
        guard session == nil, let catalog = store.catalog else { return }
        let items = plan.items.compactMap { p in catalog[p.exercise].map { liveItem($0, p) } }
        heart = []
        if !CommandLine.arguments.contains("--demo-train") { UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in } }
        begin(Session(id: TrainStore.newId(), planId: plan.id.isEmpty ? nil : plan.id, name: plan.name, startedAt: now, items: items))
    }

    func liveItem(_ e: Exercise, _ p: PlanItem) -> LiveItem {
        let from = TrainMath.suggest(store.data.workouts, e, p, step: settings.weightStep)
        return LiveItem(exercise: e.id, sets: p.sets, low: p.low, high: p.high, rest: p.rest, timed: e.timed, weight: from.weight, reps: from.reps)
    }

    private func begin(_ s: Session) {
        finished = nil
        put(s)
        motion.clear()
        app?.ble.setWorkoutHeart(true)
        listen()
        ticker?.cancel()
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                self?.tick()
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    func change(_ edit: (Session, Int) -> Session) {
        if let s = session { put(edit(s, now)) }
    }

    private func put(_ s: Session?) {
        guard s != session else { return }
        session = s
        UserDefaults.standard.set(s?.saved, forKey: Self.sessionKey)
        showOnLockScreen()
        dropNotice()
        if UIApplication.shared.applicationState == .background { noticeRest() }
    }

    /// A set is done, by tap or by button. The count arrives a moment later, once the last movement is in.
    func setDone() {
        guard let before = session, let item = before.item else { return }
        let at = now
        put(before.setDone(at))
        guard settings.countReps, !item.timed else { return }
        let from = max(before.done.last?.end ?? before.startedAt, at - Self.maxSet)
        Task {
            try? await Task.sleep(for: .seconds(Self.lastPacket))
            guard let moves = motion.since(from) else { return }
            let counted = await Task.detached(priority: .userInitiated) { RepCounter.count(moves) }.value
            guard let counted, counted.reps >= Self.fewestReps, let s = session, let i = s.done.lastIndex(where: { $0.end == at }) else { return }
            // Whoever already typed the number knows better.
            if s.done[i].assumed { put(s.counted(i, counted.reps)) }
        }
    }

    private func tapped() {
        if testing {
            testTaps += 1
            app?.buzz(loops: 1)
            return
        }
        guard let s = session, settings.doubleTap, s.acceptsTap(now) else { return }
        app?.buzz(loops: 1)
        setDone()
    }

    private func tick() {
        guard let s = session, let app else { return }
        let time = now
        let connected = app.live.connected
        let bpm = connected ? app.bpm : nil
        if let bpm, bpm > 0, heart.last?.ts != time / 1000 { heart.append(HRSample(ts: time / 1000, bpm: bpm)) }
        if settings.countReps, time / 1000 % 3 == 0 { app.ble.keepWorkoutMotion() }
        let view = StrapView(connected: connected, counting: settings.countReps && time - motion.lastAt < Self.countingFor, heart: bpm)
        if view != strap {
            let beat = view.heart != strap.heart
            strap = view
            if beat { showOnLockScreen() }
        }
        if s.phase == .rest, time >= s.restEnd {
            put(s.startSet(s.restEnd))
            if settings.buzzStrap { app.buzz(loops: 3) }
            if settings.buzzPhone, UIApplication.shared.applicationState == .active { AudioServicesPlayAlertSound(kSystemSoundID_Vibrate) }
        }
        if time - s.lastActivity > Self.forgotten { finish(forgotten: true) }
    }

    func discard() { end() }

    /// Saves the workout. Without a single set there is nothing to save.
    func finish(forgotten: Bool = false) {
        guard let s = session else { return }
        guard let last = s.done.last else { end(); return }
        let endMs = forgotten ? last.end : now
        let samples = heart.filter { $0.ts <= endMs / 1000 }
        end()
        let done = s.finished(at: endMs)
        let before = store.data.workouts
        Task {
            await prepare()
            store.saveWorkout(done, store.catalog)
            finished = await score(done, samples, before)
            // The strap kept its history to itself during the workout.
            app?.ble.syncNow()
        }
    }

    private func end() {
        put(nil)
        ticker?.cancel()
        ticker = nil
        app?.ble.stopWorkoutMotion()
        app?.ble.setWorkoutHeart(false)
        if !testing { app?.strapDoubleTapOverride = nil }
        app?.ble.onMotionFrame = nil
        motion.clear()
        strap = StrapView()
    }

    func clearFinished() { finished = nil }

    private func score(_ w: DoneWorkout, _ live: [HRSample], _ before: [DoneWorkout]) async -> Finished {
        let catalog = store.catalog
        var f = Finished(workout: w, heart: live, records: TrainMath.records(before: before, now: w.sets, catalog))
        guard let app else { return f }
        let stored = await app.repo.hrSamples(from: w.start, to: w.end, limit: 50_000)
        if stored.count > live.count { f.heart = stored }
        let profile = app.profile
        let resting = app.repo.days.last { $0.restingHr != nil }?.restingHr.map(Double.init) ?? StrainScorer.defaultRestingHR
        if f.heart.count >= 2 {
            f.effort = StrainScorer.strain(f.heart, maxHR: Double(profile.hrMax), restingHR: resting, method: PuffinExperiment.effortMethod, sex: profile.sex)
            let user = UserProfile(weightKg: profile.weightKg, heightCm: profile.heightCm, age: Double(profile.age), sex: profile.sex)
            let kcal = Calories.estimateBoutCalories(f.heart, profile: user, hrmax: Double(profile.hrMax), restingHR: resting).0
            f.calories = kcal > 0 ? kcal : nil
            f.averageHr = f.heart.map(\.bpm).reduce(0, +) / f.heart.count
            f.peakHr = f.heart.map(\.bpm).max()
        }
        let row = WorkoutRow(
            startTs: w.start, endTs: w.end, sport: catalog.map(w.sport) ?? "Strength", source: "manual", durationS: Double(w.end - w.start),
            energyKcal: f.calories, avgHr: f.averageHr, maxHr: f.peakHr, strain: f.effort, distanceM: nil, zonesJSON: nil, notes: nil, steps: nil)
        if let db = await app.repo.storeHandle() {
            _ = try? await db.upsertWorkouts([row], deviceId: app.deviceId)
            await app.repo.refresh()
        }
        return f
    }

    private func rows(for starts: Set<Int>) async -> [WorkoutRow] {
        guard let app, !starts.isEmpty else { return [] }
        return await app.repo.workoutRows().filter { starts.contains($0.startTs) }
    }

    /// Opens a finished workout again, from what is stored.
    func review(_ w: DoneWorkout) async -> Finished {
        let before = store.data.workouts.filter { $0.start < w.start }
        var f = Finished(workout: w, records: TrainMath.records(before: before, now: w.sets, store.catalog))
        guard let app else { return f }
        f.heart = await app.repo.hrSamples(from: w.start, to: w.end, limit: 50_000)
        let row = await rows(for: [w.start]).first
        f.averageHr = row?.avgHr ?? (f.heart.count > 1 ? f.heart.map(\.bpm).reduce(0, +) / f.heart.count : nil)
        f.peakHr = row?.maxHr ?? f.heart.map(\.bpm).max()
        f.effort = row?.strain
        f.calories = row?.energyKcal
        return f
    }

    /// The Effort of each finished workout that has one, by its start.
    func efforts() async -> [Int: Double] {
        let found = await rows(for: Set(store.data.workouts.map(\.start)))
        return Dictionary(found.compactMap { r in r.strain.map { (r.startTs, $0) } }, uniquingKeysWith: { a, _ in a })
    }

    func delete(_ w: DoneWorkout) {
        store.deleteWorkout(w.id)
        Task {
            for row in await rows(for: [w.start]) where row.source == "manual" { await app?.repo.deleteWorkout(row) }
            await app?.repo.refresh()
        }
    }

    // MARK: The strap

    private func listen() {
        app?.strapDoubleTapOverride = { [weak self] in self?.tapped() }
        app?.ble.onMotionFrame = { [weak self] frame in
            guard let self, let second = MotionReader.read(frame) else { return }
            motion.add(second, now)
        }
    }

    func testTaps(_ on: Bool) {
        testing = on
        testTaps = 0
        if on || session != nil { listen() } else { app?.strapDoubleTapOverride = nil }
    }

    /// Only the WHOOP 4.0 sends movement this way.
    var canCount: Bool { app?.ble.isWhoop5 != true }

    // MARK: The locked phone

    /// With the app out of sight iOS lets no app vibrate, so the end of the rest is a notification.
    private func noticeRest() {
        guard let s = session, s.phase == .rest, settings.buzzPhone else { return }
        let left = Double(s.restLeft(now)) / 1000
        guard left > 1 else { return }
        let words = TrainText.notification(s.startSet(s.restEnd))
        let content = UNMutableNotificationContent()
        content.title = words.title
        content.body = words.text
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        UNUserNotificationCenter.current().add(UNNotificationRequest(
            identifier: Self.restNotice, content: content, trigger: UNTimeIntervalNotificationTrigger(timeInterval: left, repeats: false)))
    }

    private func dropNotice() {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [Self.restNotice])
    }

    private func showOnLockScreen() {
        guard let s = session else { onLockScreen(nil); return }
        let words = TrainText.notification(s)
        let since = Date(timeIntervalSince1970: Double(s.phaseStart) / 1000)
        onLockScreen(LockScreen(
            resting: s.phase == .rest, title: words.title, status: words.text, detail: nil, next: s.name, since: since,
            restEnds: s.phase == .rest ? Date(timeIntervalSince1970: Double(s.restEnd) / 1000) : nil, heart: strap.heart))
    }
}

/// Numbers and short phrases said the same way on every screen and on the lock screen.
enum TrainText {
    static func number(_ v: Double) -> String {
        v.formatted(.number.precision(.fractionLength(0...2)).grouping(v >= 1000 ? .automatic : .never).locale(AppLanguage.activeLocale))
    }

    static func kg(_ v: Double) -> String { number(v) + " kg" }

    static func clock(_ seconds: Int) -> String {
        seconds >= 3600 ? String(format: "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60) : String(format: "%d:%02d", seconds / 60, seconds % 60)
    }

    static func rest(_ seconds: Int) -> String { seconds < 60 ? "\(seconds) s" : clock(seconds) }

    /// "8 to 12", "20 to 40 s", "10 min".
    static func range(_ low: Int, _ high: Int, _ timed: Bool) -> String {
        if timed && low >= 120 { return (low == high ? "\(low / 60)" : T("tuup_gym_range", low / 60, high / 60)) + " min" }
        return (low == high ? "\(low)" : T("tuup_gym_range", low, high)) + (timed ? " s" : "")
    }

    /// "60 kg × 10", "12 repetitions", "35 s".
    static func load(_ weight: Double, _ reps: Int, _ timed: Bool) -> String {
        let amount = timed ? (reps >= 120 ? clock(reps) : "\(reps) s") : nil
        if weight > 0 { return kg(weight) + " \u{00D7} " + (amount ?? "\(reps)") }
        return amount ?? (reps == 1 ? T("tuup_gym_rep") : T("tuup_gym_reps", reps))
    }

    static func notification(_ s: Session) -> (title: String, text: String) {
        guard let item = s.item else { return (T("tuup_gym_running"), s.name) }
        let name = Exercises.name(item.exercise)
        let at = s.doneIn(s.current) + 1
        let set = T("tuup_gym_set_of", at, max(item.sets, at))
        switch s.phase {
        case .set: return (name, "\(set) \u{00B7} " + (item.timed ? range(item.low, item.high, true) : load(item.weight, item.reps, false)))
        case .rest: return (T("tuup_gym_resting"), T("tuup_gym_next_is", "\(name) \u{00B7} \(set)"))
        case .complete: return (T("tuup_gym_all_done"), T("tuup_gym_open_to_finish"))
        }
    }
}

import Combine
import StrandAnalytics
import SwiftUI
import WhoopProtocol
import WhoopStore

// Changing what a day holds: the data side. Finds naps when history arrives, saves and removes activities and
// naps, and keeps the way back open for a few seconds. Twin of the "Changing the day's activities" part of the
// Android AppViewModel, plus maybeDetectNaps, NapStore and NapPrefs.

@MainActor final class DayEdits: ObservableObject {
    static let shared = DayEdits()

    /// What a removal can take back.
    struct Undo: Identifiable {
        let id = UUID()
        let message: String
        let restore: @MainActor () async -> Void
    }

    @Published private(set) var undo: Undo?
    /// Naps the app is not sure about, the newest first.
    @Published private(set) var doubts: [NapCandidate] = []

    private weak var app: AppModel?
    private var watch: AnyCancellable?
    private var searching = false
    private static let doubtsKey = "noop.napPending"
    /// The "find my naps" switch in Settings.
    static let napsKey = "noop.napDetectionEnabled"
    private static let judgedKey = "noop.napHighWaterTs"
    /// A question nobody answered goes away by itself.
    private static let keepDoubts = 36 * 3_600

    private var now: Int { Int(Date().timeIntervalSince1970) }

    func attach(_ app: AppModel) {
        self.app = app
        if let kept = UserDefaults.standard.data(forKey: Self.doubtsKey), let list = try? JSONDecoder().decode([NapCandidate].self, from: kept) {
            doubts = list.filter { $0.end >= now - Self.keepDoubts }
        }
        // Each time the strap's history finishes arriving.
        watch = app.live.$lastSyncedAt.compactMap { $0 }.removeDuplicates().sink { [weak self] _ in Task { await self?.findNap() } }
    }

    private func keep(_ list: [NapCandidate]) {
        doubts = list.filter { $0.end >= now - Self.keepDoubts }.sorted { $0.start > $1.start }
        UserDefaults.standard.set(try? JSONEncoder().encode(doubts), forKey: Self.doubtsKey)
    }

    // MARK: Naps

    /// Looks for a nap in the day so far. A clear one is saved as sleep of its own and shows in the day by itself;
    /// one in doubt waits for the person to say. Neither touches the night or Recovery.
    private func findNap() async {
        guard let repo = app?.repo, !searching, UserDefaults.standard.object(forKey: Self.napsKey) as? Bool ?? true else { return }
        searching = true
        defer { searching = false }
        let now = now
        let defaults = UserDefaults.standard
        // The first search starts from now, so old afternoons never come up.
        if defaults.integer(forKey: Self.judgedKey) == 0 { defaults.set(now, forKey: Self.judgedKey) }
        let offset = TimeZone.current.secondsFromGMT()
        let today = dayStartSec(Repository.localDayKey(Date()))
        let sleeps = await repo.allSleepSessions(days: 2)
        // The night, not an earlier nap: a second nap may follow the first one closely.
        let woke = sleeps.filter { $0.endTs >= today && !DayNap.inDaytime($0.effectiveStartTs, offsetSec: offset) }.map(\.endTs).max()
        let from = max(DayNap.searchFrom(now: now, offsetSec: offset, wokeAt: woke), defaults.integer(forKey: Self.judgedKey))
        guard now - from >= DayNap.minMinutes * 60 else { return }
        let gravity = await repo.gravitySamplesUnion(from: from, to: now)
        guard !gravity.isEmpty else { return }
        let heart = await repo.hrSamples(from: from, to: now, limit: 100_000)
        // Short ones the sleep detector guessed do not count: this search is what confirms them.
        let slept = sleeps.filter { s in
            s.userEdited || !(s.deviceId?.hasSuffix("-noop") ?? true) || s.endTs - s.effectiveStartTs > DayNap.maxMinutes * 60
        }.map { (start: $0.effectiveStartTs, end: $0.endTs) }
        let trained = await repo.workoutRows(days: 2).map { (start: $0.startTs, end: $0.endTs) }
        let taken = slept + repo.dismissedSleepWindows() + trained
        let resting = repo.days.last { $0.restingHr != nil }?.restingHr
        let found = await Task.detached(priority: .utility) {
            DayNap.find(gravity: gravity, hr: heart, restingHr: resting, taken: taken)
        }.value
        guard let found, DayNap.inDaytime(found.nap.start, offsetSec: offset) else { return }
        defaults.set(found.nap.end, forKey: Self.judgedKey)
        if found.sure {
            await repo.addManualNap(startTs: found.nap.start, endTs: found.nap.end, asleep: true)
            await changed()
        } else if !doubts.contains(where: { $0.start == found.nap.start && $0.end == found.nap.end }) {
            keep([found.nap] + doubts)
        }
    }

    /// The nap in doubt on the day that starts at `dayStart`.
    func doubt(on dayStart: Int) -> NapCandidate? {
        let offset = TimeZone.current.secondsFromGMT()
        return doubts.first { $0.start >= dayStart && $0.start < dayStart + 86_400 && DayNap.inDaytime($0.start, offsetSec: offset) }
    }

    func answer(_ nap: NapCandidate, _ yes: Bool) {
        guard let repo = app?.repo else { return }
        keep(doubts.filter { $0 != nap })
        Task {
            if yes { await repo.addManualNap(startTs: nap.start, endTs: nap.end, asleep: true) } else {
                repo.refuseSleep(startTs: nap.start, endTs: nap.end)
                undo = Undo(message: T("tuup_ed_nap_removed")) { [weak self] in
                    await repo.allowSleepReDetection(startTs: nap.start, endTs: nap.end)
                    guard let self else { return }
                    self.keep(self.doubts + [nap])
                }
            }
            await changed()
        }
    }

    /// The nap as it is stored after the change, or `nap` itself when it could not be moved.
    func move(_ nap: CachedSleepSession, _ start: Int, _ end: Int) async -> CachedSleepSession {
        guard let repo = app?.repo else { return nap }
        let task = Task {
            await repo.deleteSleepSession(detectedStartTs: nap.startTs, endTs: nap.endTs)
            // The old stretch stays refused, so the sleep detector does not add it again beside the new one.
            repo.refuseSleep(startTs: nap.startTs, endTs: nap.endTs)
            await repo.addManualNap(startTs: start, endTs: end, asleep: true)
            return await repo.allSleepSessions(days: max(2, (now - start) / 86_400 + 2)).first { $0.startTs == start }
        }
        let moved = await task.value
        Task { await changed() }
        return moved ?? nap
    }

    func remove(_ nap: CachedSleepSession) {
        guard let repo = app?.repo else { return }
        Task {
            let snapshot = await repo.deleteSleepSession(detectedStartTs: nap.startTs, endTs: nap.endTs)
            // Also one the person or the app added, or the detector would find the same stretch again.
            repo.refuseSleep(startTs: nap.startTs, endTs: nap.endTs)
            if let snapshot { undo = Undo(message: T("tuup_ed_nap_removed")) { await repo.undoDeleteSleepSession(snapshot) } }
            await changed()
        }
    }

    // MARK: Activities

    /// Average, peak, Effort and energy of a stretch, from the strap's heart rate; nil without enough of it.
    func score(_ heart: [HRSample], _ start: Int, _ end: Int) async -> ManualWorkoutRescore.Scored? {
        guard let app else { return nil }
        let p = app.profile
        let user = UserProfile(weightKg: p.weightKg, heightCm: p.heightCm, age: Double(p.age), sex: p.sex)
        let hrMax = Double(p.hrMax)
        let resting = app.repo.days.last { $0.restingHr != nil }?.restingHr.map(Double.init)
        let method = PuffinExperiment.effortMethod
        return await Task.detached(priority: .userInitiated) {
            ManualWorkoutRescore.scored(windowSamples: heart.filter { $0.ts >= start && $0.ts <= end }, profile: user, hrMax: hrMax, restingHR: resting, effortMethod: method)
        }.value
    }

    /// `row` with the person's changes, stored as their own from now on. New times bring the numbers of the new
    /// stretch in `scored`; without heart rate for it the old ones stay, since nothing better is known. The old
    /// zones and steps belong to the old times, so they go.
    nonisolated static func changed(_ row: WorkoutRow, _ start: Int, _ end: Int, sport: String, distanceM: Double?, scored s: ManualWorkoutRescore.Scored?) -> WorkoutRow {
        let moved = start != row.startTs || end != row.endTs
        return WorkoutRow(startTs: start, endTs: end, sport: sport, source: "manual", durationS: moved ? Double(end - start) : row.durationS,
                          energyKcal: s == nil ? row.energyKcal : s?.kcal, avgHr: s?.avgHr ?? row.avgHr, maxHr: s?.maxHr ?? row.maxHr,
                          strain: s == nil ? row.strain : s?.strain, distanceM: distanceM, zonesJSON: moved ? nil : row.zonesJSON,
                          notes: row.notes, steps: moved ? nil : row.steps)
    }

    /// Saves new times, sport or distance and returns the activity as it is now stored.
    func change(_ row: WorkoutRow, _ start: Int, _ end: Int, sport: String, distanceM: Double?) async -> WorkoutRow {
        guard let repo = app?.repo else { return row }
        let moved = start != row.startTs || end != row.endTs
        let scored = moved ? await score(await repo.hrSamples(from: start, to: end, limit: 100_000), start, end) : nil
        let edited = Self.changed(row, start, end, sport: sport, distanceM: distanceM, scored: scored)
        // Outlives the sheet: a change half made must finish even when the person closes it.
        let saving = Task {
            await repo.replaceActivity(row, with: edited)
            if moved { TrainHub.shared.store.moveWorkout(row.startTs, to: start, end) }
        }
        await saving.value
        Task { await changed() }
        return edited
    }

    func remove(_ row: WorkoutRow) {
        guard let repo = app?.repo else { return }
        Task {
            let restore = await repo.removeActivity(row)
            undo = Undo(message: T("tuup_ed_removed"), restore: restore)
            await changed()
        }
    }

    // MARK: The way back

    func takeBack() {
        guard let u = undo else { return }
        undo = nil
        Task {
            await u.restore()
            await changed()
        }
    }

    func forget(_ u: Undo) { if undo?.id == u.id { undo = nil } }

    /// The list first, so the screen answers at once; the scores follow.
    private func changed() async {
        guard let app else { return }
        await app.repo.refresh()
        await app.intelligence.analyzeRecent()
        await app.repo.refresh()
    }
}

import Foundation
import GRDB

/// Bringing in the history kept by a NOOP app: its `.noopbak` is read table by table and ADDED to what is
/// here. Nothing already in the store is changed or deleted.
///
/// This is not a restore. A restore swaps the whole file, which only works when both apps know the same
/// tables. NOOP moves on by itself (version 13 numbers its migrations differently from ours), and its Android
/// app keeps a Room database, so only the tables and columns both sides know are read.
public enum NoopBackupMerge {
    /// The strap every WHOOP history is filed under, and what NOOP worked out from it.
    static let strap = "my-whoop"
    static let computed = "my-whoop" + DeviceRegistryStore.computedSuffix

    public struct Added: Equatable, Sendable {
        public var days = 0, nights = 0, workouts = 0, journal = 0
        /// Heart rate readings among the recordings.
        public var beats = 0
        /// Days of the backup left out because they are already here.
        public var alreadyHere = 0
        /// On the nights both know, the sleep does not match, so the backup is probably somebody else's.
        public var stranger = false
        public var first: String?, last: String?
        /// Rows of any kind, recordings included.
        public var rows = 0
        public var isEmpty: Bool { rows == 0 }
    }

    public enum Refusal: Error, Equatable { case notNoop, damaged }

    /// Second-by-second recordings, filed by device and moment.
    static let recordings = ["hrSample", "rrInterval", "ppgHrSample", "spo2Sample", "skinTempSample", "respSample",
                             "gravitySample", "stepSample", "sleepStateSample"]
    /// Things the person wrote, or another source brought in. The row that is already here wins.
    static let kept = ["journal", "labMarker", "appleDaily", "appleStepHour"]
    /// NOOP's own running notes (revisions, caches) mean nothing here; these figures do.
    static let sleepSeries = ["sleep_performance", "sleep_consistency", "sleep_need_min", "sleep_debt_min"]
    static let stepSeries = ["steps_est"]
}

extension WhoopStore {
    /// What `mergeNoopBackup` would add, without adding it.
    public func previewNoopBackup(at path: String, now: Date = Date(), zone: TimeZone = .current,
                                  removed: [ClosedRange<Int>] = []) async throws -> NoopBackupMerge.Added {
        try mergeNoopBackupImpl(at: path, now: now, zone: zone, removed: removed, keep: false)
    }

    /// Add the history in the NOOP database at `path`, a private copy taken out of the backup. `removed` are the
    /// nights the person took away here, which must not come back.
    @discardableResult
    public func mergeNoopBackup(at path: String, now: Date = Date(), zone: TimeZone = .current,
                                  removed: [ClosedRange<Int>] = []) async throws -> NoopBackupMerge.Added {
        try mergeNoopBackupImpl(at: path, now: now, zone: zone, removed: removed, keep: true)
    }

    /// Not async, so GRDB's blocking calls are the ones chosen (as in `checkpointWAL`).
    private func mergeNoopBackupImpl(at path: String, now: Date, zone: TimeZone, removed: [ClosedRange<Int>], keep: Bool) throws -> NoopBackupMerge.Added {
        guard DatabaseIntegrity.quickCheckFailure(atPath: path) == nil else { throw NoopBackupMerge.Refusal.damaged }
        return try dbWriter.writeWithoutTransaction { db in
            // A database can only be attached outside a transaction; the copying itself is all or nothing.
            try db.execute(sql: "ATTACH DATABASE ? AS noopbak", arguments: [path])
            defer { try? db.execute(sql: "DETACH DATABASE noopbak") }
            var added = NoopBackupMerge.Added()
            try db.inTransaction {
                added = try NoopBackupCopy(db: db, now: now, zone: zone).run(removed)
                return keep ? .commit : .rollback
            }
            return added
        }
    }
}

private struct NoopBackupCopy {
    let db: Database
    /// Seconds between the clock on the wall and UTC.
    private let offset: Int
    private let today: String
    private let midnight: Int

    init(db: Database, now: Date, zone: TimeZone) {
        self.db = db
        offset = zone.secondsFromGMT(for: now)
        let days = (Int(now.timeIntervalSince1970) + offset) / 86_400
        midnight = days * 86_400 - offset
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        f.dateFormat = "yyyy-MM-dd"
        today = f.string(from: Date(timeIntervalSince1970: Double(days) * 86_400))
    }

    func run(_ removed: [ClosedRange<Int>]) throws -> NoopBackupMerge.Added {
        let theirs = try Set(String.fetchAll(db, sql: "SELECT name FROM noopbak.sqlite_master WHERE type = 'table'"))
        guard theirs.contains("dailyMetric"), theirs.contains("sleepSession") else { throw NoopBackupMerge.Refusal.notNoop }
        try nameDevices(theirs)
        try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_removed")
        try db.execute(sql: "CREATE TEMP TABLE noopbak_removed (startTs INTEGER, endTs INTEGER)")
        for span in removed {
            try db.execute(sql: "INSERT INTO temp.noopbak_removed VALUES (?, ?)", arguments: [span.lowerBound, span.upperBound])
        }
        // The answers are about what was here before the copying began.
        try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_slept")
        try db.execute(sql: "CREATE TEMP TABLE noopbak_slept AS SELECT DISTINCT \(Self.dayOf("endTs", offset)) AS day FROM main.sleepSession WHERE \(Self.onTheWrist("deviceId"))")

        var added = NoopBackupMerge.Added()
        added.stranger = try isSomebodyElses(theirs)
        added.alreadyHere = try Int.fetchOne(db, sql: """
            SELECT COUNT(DISTINCT r.day) FROM noopbak.dailyMetric r JOIN temp.noopbak_names t ON t.old = r.deviceId
            WHERE \(Self.onTheWrist("t.id")) AND \(Self.full("r", Set(columns("noopbak", "dailyMetric")))) AND \(day) AND NOT (\(open))
            """) ?? 0
        // Days first: which ones are new decides what else of NOOP's own working-out is taken.
        let before = try days()
        // What was imported into NOOP, then what NOOP measured itself, filed as imported too: figures worked out
        // before Tup was installed are otherwise cleared away, and Tup must not count them as its own nights.
        added.rows += try copy("dailyMetric", theirs, [:], "NOT \(own) AND \(day) AND (t.id <> '\(strap)' OR \(open))")
        added.rows += try copy("dailyMetric", theirs, ["deviceId": "'\(strap)'"], "\(own) AND \(day) AND \(open)")
        let new = try days().subtracting(before).sorted()
        added.days = new.count
        (added.first, added.last) = (new.first, new.last)

        added.nights = try copy("sleepSession", theirs, ["stagesJSON": stages], "NOT \(own) AND \(span) AND \(freeNight)")
        added.nights += try copy("sleepSession", theirs, ["deviceId": "'\(strap)'", "stagesJSON": stages], "\(own) AND \(span) AND \(freeNight)")
        added.workouts = try copy("workout", theirs, ["source": sourceName], "\(span) AND \(freeWorkout)")
        added.rows += added.nights + added.workouts

        try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_new")
        try db.execute(sql: "CREATE TEMP TABLE noopbak_new (day TEXT PRIMARY KEY)")
        for day in new { try db.execute(sql: "INSERT INTO temp.noopbak_new VALUES (?)", arguments: [day]) }
        let isNew = "r.day IN (SELECT day FROM temp.noopbak_new)"
        added.rows += try copy("metricSeries", theirs, [:], "NOT \(own) AND \(day) AND (t.id <> '\(strap)' OR \(isNew))")
        added.rows += try copy("metricSeries", theirs, ["deviceId": "'\(strap)'"], "\(own) AND \(isNew) AND r.key IN (\(list(NoopBackupMerge.sleepSeries)))")
        added.rows += try copy("metricSeries", theirs, [:], "\(own) AND \(isNew) AND r.key IN (\(list(NoopBackupMerge.stepSeries)))")

        for table in NoopBackupMerge.kept {
            let n = try copy(table, theirs, [:], "1")
            if table == "journal" { added.journal = n }
            added.rows += n
        }
        for table in NoopBackupMerge.recordings where theirs.contains(table) {
            // Two apps listening at once heard the same beats: a minute that is already here is left alone.
            try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_minutes")
            try db.execute(sql: "CREATE TEMP TABLE noopbak_minutes (at INTEGER PRIMARY KEY)")
            try db.execute(sql: "INSERT OR IGNORE INTO temp.noopbak_minutes SELECT DISTINCT ts / 60 FROM main.\"\(table)\" WHERE \(Self.onTheWrist("deviceId"))")
            let n = try copy(table, theirs, [:], """
                r.ts > 1000000000 AND r.ts <= \(midnight + 2 * 86_400)
                AND (t.id <> '\(strap)' OR r.ts / 60 NOT IN (SELECT at FROM temp.noopbak_minutes))
                """)
            if table == "hrSample" { added.beats = n }
            added.rows += n
        }
        for name in ["names", "removed", "slept", "new", "minutes"] { try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_\(name)") }
        return added
    }

    // MARK: Pieces of the questions asked

    private var strap: String { NoopBackupMerge.strap }
    /// Worked out by NOOP from the strap itself, not brought into it from a WHOOP export.
    private var own: String { "(t.id = '\(NoopBackupMerge.computed)')" }
    /// Today is still being measured, and an imported day would stand in front of it.
    private var day: String { "(r.day GLOB '[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]' AND r.day < '\(today)')" }
    /// A day the strap has no figures for here.
    private var open: String {
        """
        NOT EXISTS (SELECT 1 FROM main.dailyMetric m WHERE m.day = r.day AND \(Self.onTheWrist("m.deviceId"))
                    AND \(Self.full("m")))
        """
    }
    /// Has something to show, and is not a row kept only for its bookkeeping.
    private static let shown = ["totalSleepMin", "recovery", "strain", "avgHrv"]
    private static func full(_ row: String, _ columns: Set<String> = Set(shown)) -> String {
        "COALESCE(NULL, NULL\(shown.filter(columns.contains).map { ", \(row).\($0)" }.joined())) IS NOT NULL"
    }
    private var span: String { "r.startTs > 1000000000 AND r.endTs > r.startTs AND r.endTs < \(midnight)" }
    /// Nothing slept, taken away or already counted at that time, whoever found it.
    private var freeNight: String {
        """
        \(Self.dayOf("r.endTs", offset)) NOT IN (SELECT day FROM temp.noopbak_slept)
        AND NOT EXISTS (SELECT 1 FROM main.sleepSession m WHERE m.startTs < r.endTs AND m.endTs > r.startTs AND \(Self.onTheWrist("m.deviceId")))
        AND NOT EXISTS (SELECT 1 FROM temp.noopbak_removed m WHERE m.startTs < r.endTs AND m.endTs > r.startTs)
        """
    }
    /// The same workout noted by both apps shares at least half its time.
    private var freeWorkout: String {
        """
        NOT EXISTS (SELECT 1 FROM main.workout m WHERE m.startTs < r.endTs AND m.endTs > r.startTs
                    AND 2 * (MIN(m.endTs, r.endTs) - MAX(m.startTs, r.startTs)) >= MIN(m.endTs - m.startTs, r.endTs - r.startTs))
        """
    }
    private static func onTheWrist(_ id: String) -> String {
        "(\(id) LIKE '\(NoopBackupMerge.strap)%' OR \(id) LIKE 'whoop-%')"
    }
    private static func dayOf(_ moment: String, _ offset: Int) -> String { "date(\(moment) + \(offset), 'unixepoch')" }
    private func list(_ keys: [String]) -> String { keys.map { "'\($0)'" }.joined(separator: ",") }
    /// A workout NOOP found by itself is signed with the strap's name.
    private var sourceName: String { "CASE WHEN r.source = r.deviceId THEN t.id ELSE r.source END" }

    /// The Android app writes an imported night as `[{"stage": "light", "min": 271}]`; the screens here read `{"light": 271}`.
    private var stages: String {
        """
        CASE WHEN r.stagesJSON LIKE '[%"min"%' AND json_valid(r.stagesJSON) THEN
            (SELECT json_group_object(json_extract(value, '$.stage'), json_extract(value, '$.min')) FROM json_each(r.stagesJSON))
        ELSE r.stagesJSON END
        """
    }

    /// Two apps on the same wrist find about the same bedtime and waking time. Main nights that end on the same day
    /// are compared; with enough of them and fewer than half alike, they are two people's.
    private func isSomebodyElses(_ theirs: Set<String>) throws -> Bool {
        typealias Night = (start: Int, end: Int)
        func main(_ schema: String, _ join: String, _ id: String) throws -> [String: [Night]] {
            let onset = try columns(schema, "sleepSession").contains("startTsAdjusted") ? "COALESCE(r.startTsAdjusted, r.startTs)" : "r.startTs"
            let rows = try Row.fetchAll(db, sql: """
                SELECT \(Self.dayOf("r.endTs", offset)) AS day, \(onset) AS at, r.endTs AS until FROM \(schema).sleepSession r \(join)
                WHERE \(Self.onTheWrist(id)) AND r.endTs - \(onset) >= 3 * 3600
                """)
            return Dictionary(grouping: rows) { $0["day"] as String }.mapValues { $0.map { ($0["at"], $0["until"]) } }
        }
        let mine = try main("main", "", "r.deviceId")
        let both = try main("noopbak", "JOIN temp.noopbak_names t ON t.old = r.deviceId", "t.id").filter { mine[$0.key] != nil }
        let alike = both.filter { day, nights in
            nights.contains { a in mine[day]!.contains { abs(a.start - $0.start) <= 45 * 60 && abs(a.end - $0.end) <= 45 * 60 } }
        }
        return both.count >= 4 && alike.count * 2 < both.count
    }

    private func days() throws -> Set<String> {
        try Set(String.fetchAll(db, sql: "SELECT DISTINCT day FROM main.dailyMetric m WHERE \(Self.full("m"))"))
    }

    /// Every WHOOP strap in the backup becomes the one history here; anything else keeps its name.
    private func nameDevices(_ theirs: Set<String>) throws {
        try db.execute(sql: "DROP TABLE IF EXISTS temp.noopbak_names")
        try db.execute(sql: "CREATE TEMP TABLE noopbak_names (old TEXT PRIMARY KEY, id TEXT NOT NULL)")
        var straps: Set<String> = [NoopBackupMerge.strap]
        if theirs.contains("pairedDevice") {
            straps.formUnion(try String.fetchAll(db, sql: "SELECT id FROM noopbak.pairedDevice WHERE upper(brand) = 'WHOOP'"))
        }
        let suffix = DeviceRegistryStore.computedSuffix
        for table in ["dailyMetric", "sleepSession", "workout", "metricSeries"] + NoopBackupMerge.kept + NoopBackupMerge.recordings
        where theirs.contains(table) {
            guard try columns("noopbak", table).contains("deviceId") else { continue }
            for old in try String.fetchAll(db, sql: "SELECT DISTINCT deviceId FROM noopbak.\"\(table)\" WHERE deviceId IS NOT NULL") {
                let own = old.hasSuffix(suffix)
                let base = own ? String(old.dropLast(suffix.count)) : old
                let isStrap = straps.contains(base) || base.hasPrefix("whoop-")
                try db.execute(sql: "INSERT OR IGNORE INTO temp.noopbak_names VALUES (?, ?)",
                               arguments: [old, isStrap ? (own ? NoopBackupMerge.computed : NoopBackupMerge.strap) : old])
            }
        }
    }

    private func columns(_ schema: String, _ table: String) throws -> [String] {
        try Row.fetchAll(db, sql: "PRAGMA \(schema).table_info(\"\(table)\")").map { $0["name"] }
    }

    /// Copy the rows `wanted` picks (r = their row, t.id = the device's name here) into the same table, only the
    /// columns both sides have. A row that is already here stays as it is. Returns how many were new.
    private func copy(_ table: String, _ theirs: Set<String>, _ changed: [String: String], _ wanted: String) throws -> Int {
        guard theirs.contains(table) else { return 0 }
        let there = try Set(columns("noopbak", table))
        // `synced` is the sender's bookkeeping, not the reading.
        let both = try columns("main", table).filter { there.contains($0) && $0 != "synced" }
        guard both.contains("deviceId") else { return 0 }
        let values = both.map { changed[$0] ?? ($0 == "deviceId" ? "t.id" : "r.\"\($0)\"") }
        try db.execute(sql: """
            INSERT OR IGNORE INTO main."\(table)" (\(both.map { "\"\($0)\"" }.joined(separator: ", ")))
            SELECT \(values.joined(separator: ", ")) FROM noopbak."\(table)" r
            JOIN temp.noopbak_names t ON t.old = r.deviceId WHERE \(wanted)
            """)
        return db.changesCount
    }
}

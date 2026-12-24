import Foundation
import GRDB
import XCTest
@testable import WhoopStore

/// A NOOP backup is added to what Tup has. Every value here is made up.
final class NoopBackupMergeTests: XCTestCase {
    private var folder: URL!
    private let now = Date(timeIntervalSince1970: 1_770_000_000)   // 2026-02-02, 02:40 UTC
    private let utc = TimeZone(identifier: "UTC")!

    override func setUpWithError() throws {
        folder = FileManager.default.temporaryDirectory.appendingPathComponent("noopbak-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    }
    override func tearDownWithError() throws { try FileManager.default.removeItem(at: folder) }

    private func day(_ key: String, _ sleep: Double) -> DailyMetric {
        DailyMetric(day: key, totalSleepMin: sleep, efficiency: nil, deepMin: nil, remMin: nil, lightMin: nil,
                    disturbances: nil, restingHr: 50, avgHrv: 60, recovery: 70, strain: nil, exerciseCount: nil,
                    spo2Pct: nil, skinTempDevC: nil, respRateBpm: nil)
    }

    /// A NOOP database: its own columns, tables and migration names on top of the ones we know.
    private func noop(_ fill: @escaping @Sendable (Database) throws -> Void) async throws -> String {
        let path = folder.appendingPathComponent("noop-backup.sqlite").path
        let store = try await WhoopStore(path: path)
        try await store.checkpointWAL()
        try await store.registryWriter.write { db in
            try db.execute(sql: "ALTER TABLE dailyMetric ADD COLUMN energyCoverageSeconds INTEGER")
            try db.execute(sql: "CREATE TABLE foodLog (id TEXT PRIMARY KEY, day TEXT)")
            try db.execute(sql: "INSERT INTO grdb_migrations VALUES ('v95-food-classification')")
        }
        try await store.registryWriter.write { db in try fill(db) }
        try await store.checkpointWAL()
        return path
    }
    private static func daily(_ db: Database, _ id: String, _ day: String, _ sleep: Double) throws {
        try db.execute(sql: "INSERT INTO dailyMetric (deviceId, day, totalSleepMin, energyCoverageSeconds) VALUES (?, ?, ?, 1)",
                       arguments: [id, day, sleep])
    }
    private static func night(_ db: Database, _ id: String, _ start: Int, _ hours: Int = 8) throws {
        try db.execute(sql: "INSERT INTO sleepSession (deviceId, startTs, endTs) VALUES (?, ?, ?)", arguments: [id, start, start + hours * 3600])
    }
    private func sleep(_ store: WhoopStore, _ id: String) async throws -> [String: Double] {
        let rows = try await store.dailyMetrics(deviceId: id, from: "2000-01-01", to: "2100-01-01")
        return Dictionary(uniqueKeysWithValues: rows.map { ($0.day, $0.totalSleepMin ?? -1) })
    }

    func testAddsWhatIsMissingAndChangesNothing() async throws {
        let path = try await noop { db in
            try Self.daily(db, "my-whoop", "2026-01-01", 401)
            try Self.daily(db, "my-whoop", "2026-01-02", 402)
            try Self.daily(db, "my-whoop-noop", "2026-01-02", 999)
            try Self.daily(db, "my-whoop-noop", "2026-01-03", 403)
            try Self.daily(db, "my-whoop-noop", "2026-01-20", 420)
            try Self.daily(db, "my-whoop-noop", "2026-02-02", 100)
            try Self.daily(db, "my-whoop", "not a day", 1)
            for (key, value) in [("steps_est", 9000.0), ("steps_motion_input_rev", 3)] {
                try db.execute(sql: "INSERT INTO metricSeries VALUES ('my-whoop-noop', '2026-01-03', ?, ?)", arguments: [key, value])
            }
            try db.execute(sql: "INSERT INTO journal (deviceId, day, question, answeredYes) VALUES ('my-whoop', '2026-01-01', 'Coffee', 1)")
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        try await store.upsertDailyMetrics([day("2026-01-01", 111)], deviceId: "my-whoop")
        try await store.upsertDailyMetrics([day("2026-01-20", 222)], deviceId: "my-whoop-noop")

        let added = try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        XCTAssertEqual(added.days, 2, "not the day already here, nor today")
        XCTAssertEqual([added.first, added.last], ["2026-01-02", "2026-01-03"])
        XCTAssertEqual(added.journal, 1)
        let imported = try await sleep(store, "my-whoop"), own = try await sleep(store, "my-whoop-noop")
        XCTAssertEqual(imported, ["2026-01-01": 111, "2026-01-02": 402, "2026-01-03": 403])
        XCTAssertEqual(own, ["2026-01-20": 222])

        // What Tup clears from before it was installed never includes a day somebody brought in.
        try await store.clearComputed(before: "2026-01-10", midnight: 1_768_003_200)
        let after = try await sleep(store, "my-whoop").count
        XCTAssertEqual(after, 3)
        let steps = try await store.metricSeries(deviceId: "my-whoop-noop", key: "steps_est", from: "2026-01-01", to: "2026-02-01")
        XCTAssertEqual(steps.map(\.value), [9000])
        let notes = try await store.metricSeries(deviceId: "my-whoop-noop", key: "steps_motion_input_rev", from: "2026-01-01", to: "2026-02-01")
        XCTAssertTrue(notes.isEmpty)
    }

    func testASecondTimeAddsNothing() async throws {
        let path = try await noop { db in
            try Self.daily(db, "my-whoop-noop", "2026-01-03", 403)
            try Self.night(db, "my-whoop-noop", 1_767_400_000)
            try db.execute(sql: "INSERT INTO hrSample (deviceId, ts, bpm, synced) VALUES ('my-whoop', 1767400000, 55, 1), ('my-whoop', 1967400000, 55, 1), ('my-whoop', 12, 55, 1)")
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        let look = try await store.previewNoopBackup(at: path, now: now, zone: utc)
        let empty = try await sleep(store, "my-whoop").isEmpty
        XCTAssertTrue(empty)
        let first = try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        XCTAssertEqual([first.days, first.nights, first.rows], [1, 1, 3], "the two readings with an impossible clock stay out")
        XCTAssertEqual(look, first)
        let again = try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        XCTAssertTrue(again.isEmpty)
        XCTAssertEqual(again.days, 0)
        let synced = try await store.registryWriter.read { db in try Int.fetchOne(db, sql: "SELECT synced FROM hrSample") }
        XCTAssertEqual(synced, 0)
    }

    func testNightsAndWorkoutsNeverOverlapOnesAlreadyHere() async throws {
        let path = try await noop { db in
            try Self.night(db, "my-whoop", 1_767_400_000)
            try Self.night(db, "my-whoop-noop", 1_767_403_600)
            try Self.night(db, "my-whoop-noop", 1_767_500_000)
            for (start, source) in [(1_767_600_000, "manual"), (1_767_700_000, "my-whoop-noop")] {
                try db.execute(sql: "INSERT INTO workout (deviceId, startTs, endTs, sport, source) VALUES (?, ?, ?, 'Running', ?)",
                               arguments: [source == "manual" ? "my-whoop" : source, start, start + 1800, source])
            }
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        try await store.registryWriter.write { db in
            try db.execute(sql: "INSERT INTO sleepSession (deviceId, startTs, endTs) VALUES ('my-whoop-noop', 1767499000, 1767520000)")
            try db.execute(sql: "INSERT INTO workout (deviceId, startTs, endTs, sport, source) VALUES ('my-whoop', 1767600300, 1767601000, 'Run', 'manual')")
        }
        let added = try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        XCTAssertEqual([added.nights, added.workouts], [1, 1])
        let nights = try await store.registryWriter.read { db in try Int.fetchAll(db, sql: "SELECT startTs FROM sleepSession ORDER BY 1") }
        XCTAssertEqual(nights, [1_767_400_000, 1_767_499_000])
    }

    func testTheSameMinuteIsNotCountedTwice() async throws {
        let path = try await noop { db in
            for ts in [1_767_400_020, 1_767_400_050, 1_767_400_090] {
                try db.execute(sql: "INSERT INTO rrInterval (deviceId, ts, rrMs) VALUES ('my-whoop', ?, 900)", arguments: [ts])
            }
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        try await store.registryWriter.write { db in
            try db.execute(sql: "INSERT INTO rrInterval (deviceId, ts, rrMs) VALUES ('my-whoop', 1767400021, 900)")
        }
        try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        let kept = try await store.registryWriter.read { db in try Int.fetchAll(db, sql: "SELECT ts FROM rrInterval ORDER BY 1") }
        XCTAssertEqual(kept, [1_767_400_021, 1_767_400_090])
    }

    func testANightTakenAwayDoesNotComeBack() async throws {
        let path = try await noop { db in try Self.night(db, "my-whoop-noop", 1_767_400_000) }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        let added = try await store.mergeNoopBackup(at: path, now: now, zone: utc, removed: [1_767_403_000...1_767_420_000])
        XCTAssertEqual(added.nights, 0)
    }

    func testAnotherStrapsNameBecomesTheOneHistory() async throws {
        let path = try await noop { db in
            try db.execute(sql: """
                INSERT INTO pairedDevice (id, brand, model, sourceKind, capabilities, status, addedAt, lastSeenAt)
                VALUES ('serial-1', 'WHOOP', 'WHOOP 4.0', 'liveBLE', 'hr', 'active', 1, 1)
                """)
            try Self.daily(db, "serial-1-noop", "2026-01-05", 405)
            try Self.daily(db, "apple-health", "2026-01-06", 406)
            try db.execute(sql: """
                INSERT INTO workout (deviceId, startTs, endTs, sport, source)
                VALUES ('serial-1-noop', 1767600000, 1767601800, 'detected', 'serial-1-noop')
                """)
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        let strap = try await sleep(store, "my-whoop"), apple = try await sleep(store, "apple-health")
        XCTAssertEqual(strap, ["2026-01-05": 405])
        XCTAssertEqual(apple, ["2026-01-06": 406])
        let source = try await store.registryWriter.read { db in try String.fetchOne(db, sql: "SELECT source FROM workout") }
        XCTAssertEqual(source, "my-whoop-noop")
    }

    /// NOOP for Android keeps its data in a Room database: no migration list, and fewer columns.
    func testReadsAnAndroidBackup() async throws {
        let path = folder.appendingPathComponent("room.sqlite").path
        try await DatabaseQueue(path: path).write { db in
            try db.execute(sql: "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            try db.execute(sql: "CREATE TABLE dailyMetric (deviceId TEXT NOT NULL, day TEXT NOT NULL, totalSleepMin REAL, PRIMARY KEY (deviceId, day))")
            try db.execute(sql: "CREATE TABLE sleepSession (deviceId TEXT NOT NULL, startTs INTEGER NOT NULL, endTs INTEGER NOT NULL, PRIMARY KEY (deviceId, startTs))")
            try db.execute(sql: "INSERT INTO dailyMetric VALUES ('my-whoop-noop', '2026-01-03', 403)")
            try db.execute(sql: "INSERT INTO sleepSession VALUES ('my-whoop-noop', 1767400000, 1767428800)")
        }
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        let added = try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        XCTAssertEqual([added.days, added.nights], [1, 1])
    }

    func testNightsOfSomebodyElseAreNoticed() async throws {
        let start = 1_768_000_000
        for (name, late, stranger) in [("same", 20 * 60, false), ("other", 2 * 3600, true)] {
            let path = folder.appendingPathComponent("\(name).sqlite").path
            let theirs = try await WhoopStore(path: path)
            try await theirs.registryWriter.write { db in
                for n in 0..<5 { try Self.night(db, "my-whoop-noop", start + n * 86_400 + late) }
            }
            try await theirs.checkpointWAL()
            let store = try await WhoopStore.inMemory()
            try await store.registryWriter.write { db in for n in 0..<5 { try Self.night(db, "my-whoop-noop", start + n * 86_400) } }
            let found = try await store.previewNoopBackup(at: path, now: now, zone: utc)
            XCTAssertEqual(found.stranger, stranger, name)
        }
    }

    func testAnImportedNightOfTheAndroidAppIsReadAsOneOfOurs() async throws {
        let path = try await noop { db in
            try db.execute(sql: "INSERT INTO sleepSession (deviceId, startTs, endTs, stagesJSON) VALUES ('my-whoop', 1768000000, 1768028800, ?)",
                           arguments: [#"[{"stage":"light","min":271},{"stage":"awake","min":12.5}]"#])
        }
        let store = try await WhoopStore.inMemory()
        try await store.mergeNoopBackup(at: path, now: now, zone: utc)
        let json = try await store.registryWriter.read { db in try String.fetchOne(db, sql: "SELECT stagesJSON FROM sleepSession") }
        let night = try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(try XCTUnwrap(json).utf8)) as? [String: Double])
        XCTAssertEqual(night, ["light": 271, "awake": 12.5])
    }

    func testRefusesOtherFilesAndLeavesTheStoreAlone() async throws {
        let store = try await WhoopStore(path: folder.appendingPathComponent("tup.sqlite").path)
        try await store.upsertDailyMetrics([day("2026-01-01", 111)], deviceId: "my-whoop")
        let other = folder.appendingPathComponent("other.sqlite").path
        try await DatabaseQueue(path: other).write { db in try db.execute(sql: "CREATE TABLE photos (id INTEGER)") }
        let text = folder.appendingPathComponent("text.sqlite")
        try Data("not a database, only words that go on for a while".utf8).write(to: text)
        for (path, why) in [(other, NoopBackupMerge.Refusal.notNoop), (text.path, .damaged)] {
            do { try await store.mergeNoopBackup(at: path, now: now, zone: utc); XCTFail("accepted \(path)") }
            catch { XCTAssertEqual(error as? NoopBackupMerge.Refusal, why) }
        }
        let left = try await sleep(store, "my-whoop")
        XCTAssertEqual(left, ["2026-01-01": 111])
        // And the store is still free to take a good one afterwards.
        let good = try await noop { db in try Self.daily(db, "my-whoop", "2026-01-02", 402) }
        let added = try await store.mergeNoopBackup(at: good, now: now, zone: utc)
        XCTAssertEqual(added.days, 1)
    }
}

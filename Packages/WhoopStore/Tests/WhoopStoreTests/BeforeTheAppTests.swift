import XCTest
@testable import WhoopStore

/// What the strap held from before the app was installed is not kept, unless the person brought it in.
final class BeforeTheAppTests: XCTestCase {
    private func day(_ key: String) -> DailyMetric {
        DailyMetric(day: key, totalSleepMin: 400, efficiency: nil, deepMin: nil, remMin: nil,
                    lightMin: nil, disturbances: nil, restingHr: 50, avgHrv: 60, recovery: 70,
                    strain: nil, exerciseCount: nil, spo2Pct: nil, skinTempDevC: nil, respRateBpm: nil)
    }

    func testOnlyOurOwnFiguresFromBeforeGo() async throws {
        let store = try await WhoopStore.inMemory()
        for id in ["my-whoop", "my-whoop-noop"] { try await store.upsertDevice(id: id, mac: nil, name: nil) }
        try await store.upsertDailyMetrics([day("2026-01-01")], deviceId: "my-whoop")
        try await store.upsertDailyMetrics([day("2026-01-01"), day("2026-01-02"), day("2026-01-10")], deviceId: "my-whoop-noop")
        try await store.upsertMetricSeries([MetricPoint(day: "2026-01-02", key: "steps_est", value: 9000),
                                            MetricPoint(day: "2026-01-10", key: "steps_est", value: 9000)], deviceId: "my-whoop-noop")
        try await store.upsertMetricSeries([MetricPoint(day: "2026-01-02", key: "body_age", value: 30)], deviceId: "my-whoop-noop")

        let imported = try await store.importedDays(before: "2026-01-10")
        XCTAssertEqual(imported, ["2026-01-01"])
        try await store.clearComputed(before: "2026-01-10", midnight: 1_768_003_200)

        let own = try await store.dailyMetrics(deviceId: "my-whoop-noop", from: "2026-01-01", to: "2026-12-31").map(\.day)
        XCTAssertEqual(own, ["2026-01-01", "2026-01-10"])
        let steps = try await store.metricSeries(deviceId: "my-whoop-noop", key: "steps_est", from: "2026-01-01", to: "2026-12-31").map(\.day)
        XCTAssertEqual(steps, ["2026-01-10"])
        let age = try await store.metricSeries(deviceId: "my-whoop-noop", key: "body_age", from: "2026-01-01", to: "2026-12-31")
        XCTAssertEqual(age.count, 1)
    }
}

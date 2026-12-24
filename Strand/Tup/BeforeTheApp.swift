import Foundation
import StrandAnalytics
import WhoopStore

/// The strap hands over everything it still holds, which can reach back about two weeks before the app was
/// installed. Those days are often cut short, and nobody expects them, so nothing worked out from them is
/// shown. The recordings themselves stay: the night that led into the first day needs them, and so does the
/// usual level the scores are measured against.
enum BeforeTheApp {
    struct Start: Sendable {
        let day: String
        let midnight: Int
        let imported: Set<String>
        /// A day somebody imported on purpose is theirs to see, however old.
        func hides(_ day: String) -> Bool { day < self.day && !imported.contains(day) }
    }

    /// The oldest device entry is written when the app creates its store, and travels with a backup.
    static func start(_ store: WhoopStore, offsetSec: Int) async -> Start? {
        let devices = (try? DeviceRegistryStore(dbQueue: store.registryWriter).all()) ?? []
        guard let first = devices.map(\.addedAt).filter({ $0 > 1_600_000_000 }).min() else { return nil }
        let day = AnalyticsEngine.dayString(first, offsetSec: offsetSec)
        let midnight = Int((Double(first + offsetSec) / 86_400).rounded(.down)) * 86_400 - offsetSec
        guard let imported = try? await store.importedDays(before: day) else { return nil }
        return Start(day: day, midnight: midnight, imported: imported)
    }

    @MainActor static func start(_ repo: Repository) async -> Start? {
        guard let store = await repo.storeHandle() else { return nil }
        return await start(store, offsetSec: TimeZone.current.secondsFromGMT())
    }
}

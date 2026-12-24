import Foundation

/// Whether someone asleep is already on the way up, for the alarm that may buzz a little before its time.
/// Twin of the Android file alarm/WakePlan.kt.
public enum WakeStir {
    public static let lookBackSec = 3 * 3_600
    private static let rise = 6.0

    /// The heart has left its floor: the last minutes sit 6 bpm above the low end of the last three hours. That is
    /// lighter sleep or waking, not deep sleep. It needs an hour of readings and fresh ones; with less it says no.
    public static func stirring(_ heart: [(ts: Int, bpm: Int)], now: Int) -> Bool {
        var sums: [Int: (Int, Int)] = [:]
        for h in heart where (30...220).contains(h.bpm) && h.ts <= now {
            let s = sums[h.ts / 60] ?? (0, 0)
            sums[h.ts / 60] = (s.0 + h.bpm, s.1 + 1)
        }
        let minutes = sums.map { (minute: $0.key, bpm: Double($0.value.0) / Double($0.value.1)) }.sorted { $0.minute < $1.minute }
        guard minutes.count >= 60, let last = minutes.last?.minute, now / 60 - last <= 12 else { return false }
        let recent = minutes.filter { last - $0.minute < 4 }.map(\.bpm).sorted()
        guard recent.count >= 3 else { return false }
        let floor = minutes.map(\.bpm).sorted()[minutes.count / 10]
        return recent[recent.count / 2] >= floor + rise && recent[0] > floor + rise / 2
    }
}

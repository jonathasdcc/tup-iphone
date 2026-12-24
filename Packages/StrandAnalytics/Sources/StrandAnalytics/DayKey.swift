import Foundation

/// Arithmetic on "yyyy-MM-dd" day keys, on the plain calendar (Tup). Keys compare in date order as text.
public enum DayKey {
    private static let utc: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(secondsFromGMT: 0)!
        return c
    }()

    /// Days since 1970-01-01, or nil for a malformed key.
    public static func epochDay(_ key: String) -> Int? {
        let p = key.split(separator: "-").compactMap { Int($0) }
        guard p.count == 3, let d = utc.date(from: DateComponents(year: p[0], month: p[1], day: p[2])) else { return nil }
        return Int((d.timeIntervalSince1970 / 86_400).rounded())
    }

    public static func key(epochDay: Int) -> String {
        let c = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(epochDay) * 86_400))
        return String(format: "%04d-%02d-%02d", c.year ?? 1970, c.month ?? 1, c.day ?? 1)
    }

    public static func shift(_ key: String, _ days: Int) -> String {
        epochDay(key).map { self.key(epochDay: $0 + days) } ?? key
    }

    /// "yyyy-MM" of a day, moved by whole months.
    public static func month(_ key: String, _ months: Int = 0) -> String {
        let p = key.split(separator: "-").compactMap { Int($0) }
        guard p.count >= 2 else { return key }
        let n = p[0] * 12 + p[1] - 1 + months
        return String(format: "%04d-%02d", n / 12, n % 12 + 1)
    }

    /// First and last day of a "yyyy-MM" month.
    public static func bounds(month: String) -> (first: String, last: String) {
        let first = month + "-01"
        return (first, shift(self.month(first, 1) + "-01", -1))
    }

    /// 1 for Monday to 7 for Sunday.
    public static func weekday(_ key: String) -> Int { epochDay(key).map { (($0 + 3) % 7 + 7) % 7 + 1 } ?? 1 }
}

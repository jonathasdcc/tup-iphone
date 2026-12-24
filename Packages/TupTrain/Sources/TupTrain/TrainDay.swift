import Foundation

/// A calendar day with no time and no zone, so days can be added and compared without a clock change in the way.
public struct TrainDay: Hashable, Comparable, Sendable {
    /// Days since 1970-01-01.
    public let number: Int

    public init(number: Int) { self.number = number }

    public init(_ year: Int, _ month: Int, _ day: Int) {
        let y = month <= 2 ? year - 1 : year
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let doy = (153 * (month > 2 ? month - 3 : month + 9) + 2) / 5 + day - 1
        number = era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    }

    /// "yyyy-MM-dd".
    public init?(_ key: String) {
        let parts = key.split(separator: "-").map { Int($0) }
        guard parts.count == 3, let y = parts[0], let m = parts[1], let d = parts[2] else { return nil }
        self.init(y, m, d)
        guard self.key == key else { return nil }
    }

    /// The local day of a moment, in epoch seconds.
    public init(ts: Int) { self.init(date: Date(timeIntervalSince1970: TimeInterval(ts))) }

    public init(date: Date) {
        let c = Calendar.gregorian.dateComponents([.year, .month, .day], from: date)
        self.init(c.year ?? 1970, c.month ?? 1, c.day ?? 1)
    }

    public static var today: TrainDay { TrainDay(date: Date()) }

    public var parts: (year: Int, month: Int, day: Int) {
        let z = number + 719_468
        let era = (z >= 0 ? z : z - 146_096) / 146_097
        let doe = z - era * 146_097
        let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let month = mp < 10 ? mp + 3 : mp - 9
        return (yoe + era * 400 + (month <= 2 ? 1 : 0), month, doy - (153 * mp + 2) / 5 + 1)
    }

    public var key: String {
        let p = parts
        return String(format: "%04d-%02d-%02d", p.year, p.month, p.day)
    }

    /// Monday = 0.
    public var weekday: Int { ((number + 3) % 7 + 7) % 7 }

    /// Noon of that day here, for showing it.
    public var date: Date {
        let p = parts
        return Calendar.gregorian.date(from: DateComponents(year: p.year, month: p.month, day: p.day, hour: 12)) ?? Date(timeIntervalSince1970: TimeInterval(number * 86_400 + 43_200))
    }

    public static func + (day: TrainDay, n: Int) -> TrainDay { TrainDay(number: day.number + n) }
    public static func - (day: TrainDay, n: Int) -> TrainDay { TrainDay(number: day.number - n) }
    public static func - (a: TrainDay, b: TrainDay) -> Int { a.number - b.number }
    public static func < (a: TrainDay, b: TrainDay) -> Bool { a.number < b.number }
}

extension Calendar {
    /// The calendar days are named in, whatever the phone shows.
    static var gregorian: Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = .current
        return c
    }
}

extension Array where Element: Hashable {
    /// The same list without repeats, in the same order.
    public func distinct() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}

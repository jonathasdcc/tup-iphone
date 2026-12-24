import Foundation

/// One second of wrist movement: 25 readings of six numbers, gravity units first, then turn rate.
public struct MotionSecond: Sendable {
    public let second: Int
    public let values: [Float]
}

/// Reads the live movement packets of the WHOOP 4.0 (docs/PROTOCOL_SENSORS.md, type 43): one second each,
/// 100 readings a second from the accelerometer and the gyroscope. Four are averaged into one, because arms do
/// not move at 100 times a second.
public enum MotionReader {
    public static let rate = 25
    public static let channels = 6
    public static let packetType: UInt8 = 43
    /// Declared length of the movement variant. The optical one declares 1,928 and is of no use here.
    private static let motionLength = 1920...1926
    private static let header = 4
    private static let secondAt = 15
    private static let axes = [89, 289, 489, 692, 892, 1092]
    private static let samples = 100
    private static let each = samples / rate
    private static let accelUnit: Float = 1 / 4096
    private static let gyroUnit: Float = 2000 / 32768

    public static func isMotion(_ frame: [UInt8]) -> Bool { frame.count > header && frame[header] == packetType }

    public static func read(_ frame: [UInt8]) -> MotionSecond? {
        guard isMotion(frame), motionLength.contains(Int(frame[1]) | Int(frame[2]) << 8), frame.count >= axes[5] + samples * 2 else { return nil }
        func i16(_ at: Int) -> Int { Int(Int16(bitPattern: UInt16(frame[at]) | UInt16(frame[at + 1]) << 8)) }
        var out = [Float](repeating: 0, count: rate * channels)
        for axis in 0..<channels {
            let unit = axis < 3 ? accelUnit : gyroUnit
            for i in 0..<rate {
                var sum = 0
                for k in 0..<each { sum += i16(axes[axis] + (i * each + k) * 2) }
                out[i * channels + axis] = Float(sum) / Float(each) * unit
            }
        }
        let second = (0..<4).reduce(0) { $0 | Int(frame[secondAt + $1]) << (8 * $1) }
        return MotionSecond(second: second, values: out)
    }
}

/// The movement since the last set, kept in memory only.
public struct MotionBuffer {
    private var seconds: [(at: Int, motion: MotionSecond)] = []
    private let keep: Int

    public init(keep: Int = 240) { self.keep = keep }

    /// `now` in milliseconds.
    public mutating func add(_ second: MotionSecond, _ now: Int) {
        seconds.append((now, second))
        if seconds.count > keep { seconds.removeFirst(seconds.count - keep) }
    }

    public mutating func clear() { seconds.removeAll() }
    public var lastAt: Int { seconds.last?.at ?? 0 }

    /// Everything that arrived from `from` on, lost seconds filled with stillness. Nil when most of it is missing.
    public func since(_ from: Int) -> [Float]? {
        let got = seconds.filter { $0.at >= from }.map(\.motion)
        guard got.count >= 4 else { return nil }
        var out: [Float] = []
        var previous: MotionSecond?
        var missing = 0
        for s in got {
            if let p = previous {
                let gap = min(max(s.second - p.second - 1, 0), 30)
                missing += gap
                let still = Array(p.values.suffix(MotionReader.channels))
                for _ in 0..<(gap * MotionReader.rate) { out += still }
            }
            out += s.values
            previous = s
        }
        return missing > got.count / 3 ? nil : out
    }
}

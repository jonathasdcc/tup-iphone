import Foundation

/// The stages of a night whose times a person set. Twin of the same rules in Android's `SleepStageHealer`.
public enum EditedNight {
    /// Pieces of one night are at most this far apart.
    public static let sameNight = SleepStageTotals.nightTailBridgeMaxMin * 60

    /// They said when they fell asleep and when they woke, so waking time at the very ends is sleep of no known
    /// stage; waking in the middle of the night stays. `openStart` and `openEnd` are false where the night goes
    /// on in another piece: that end is not theirs.
    public static func asleepAtEnds(_ segments: [StageSegment], openStart: Bool = true, openEnd: Bool = true) -> [StageSegment] {
        guard let first = segments.firstIndex(where: { $0.stage != "wake" }),
              let last = segments.lastIndex(where: { $0.stage != "wake" }) else {
            return segments
        }
        let from = openStart ? first : 0, to = openEnd ? last : segments.count - 1
        var out: [StageSegment] = []
        for (i, s) in segments.enumerated() {
            let stage = i < from || i > to ? "light" : s.stage
            if out.last?.stage == stage { out[out.count - 1].end = s.end } else { out.append(StageSegment(start: s.start, end: s.end, stage: stage)) }
        }
        return out
    }

    /// Known to be sleep: a staging that reads most of it as awake is the staging being wrong.
    public static func mostlyAwake(_ stagesJSON: String?) -> Bool {
        guard let m = SleepStageTotals.minutes(fromStagesJSON: stagesJSON) else { return true }
        return m.asleep < m.inBed / 2
    }
}

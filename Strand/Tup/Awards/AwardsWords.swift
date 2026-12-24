import StrandDesign
import SwiftUI
import TupTrain

// The words and colours of the awards.

@MainActor extension AwardItem {
    var name: String { secret ? T("tuup_aw_surprise") : T("tuup_aw_\(award.key)") }
    /// What it asks.
    var rule: String { secret ? T("tuup_aw_surprise_r") : T("tuup_aw_\(award.key)_r") }

    /// "31 of 50 nights".
    var progress: String {
        let key: String
        switch award.counts {
        case .none: key = "tuup_aw_n_none"
        case .days: key = "tuup_aw_n_days"
        case .nights: key = "tuup_aw_n_nights"
        case .mornings: key = "tuup_aw_n_mornings"
        case .inARow: key = "tuup_aw_n_row"
        case .minutes: key = "tuup_aw_n_minutes"
        case .steps: key = "tuup_aw_n_steps"
        case .km: key = "tuup_aw_n_km"
        case .weeks: key = "tuup_aw_n_weeks"
        case .workouts: key = "tuup_aw_n_workouts"
        case .kg: key = "tuup_aw_n_kg"
        case .groups: key = "tuup_aw_n_groups"
        }
        return T(key, grouped(Double(value)), grouped(Double(award.target)))
    }

    /// What is missing, or nothing when a figure would not say it.
    var leftText: String { left == 0 ? "" : left == 1 ? T("tuup_aw_left_one") : T("tuup_aw_left", grouped(Double(left))) }
}

private func shade(_ light: String, _ dark: String) -> Color {
    Color(uiColor: UIColor { UIColor(Color(hex: $0.userInterfaceStyle == .light ? light : dark)) })
}

@MainActor extension Awards.Family {
    private static let blue = shade("#4F6FE0", "#7D9BFF"), pink = shade("#D9405F", "#FF6B86"), cyan = shade("#0E93A8", "#35D0E6"), orange = shade("#D65A2A", "#FF8552")
    private static let yellow = shade("#B07A00", "#FFC24B"), violet = shade("#8E4FD6", "#C58CFF"), silver = shade("#5B6472", "#DDE3EC"), magenta = shade("#C63C97", "#FF7AD0")

    /// The colours the badges are drawn in, a shade darker on white so the bars still show.
    var color: Color {
        switch self {
        case .recovery: return Palette.chargeColor
        case .sleep: return Self.blue
        case .heart: return Self.pink
        case .steps: return Self.cyan
        case .effort: return Self.orange
        case .training: return Self.yellow
        case .habits: return Self.violet
        case .time: return Self.silver
        case .surprise: return Self.magenta
        }
    }
    var label: String {
        switch self {
        case .recovery: return T("tuup_aw_f_recovery")
        case .sleep: return T("tuup_aw_f_sleep")
        case .heart: return T("tuup_aw_f_heart")
        case .steps: return T("tuup_aw_f_steps")
        case .effort: return T("tuup_aw_f_effort")
        case .training: return T("tuup_aw_f_training")
        case .habits: return T("tuup_aw_f_habits")
        case .time: return T("tuup_aw_f_time")
        case .surprise: return T("tuup_aw_f_surprise")
        }
    }
}

@MainActor extension Awards.Tier {
    private static let silver = shade("#8793A3", "#A9B4C2"), ice = shade("#4FA3DB", "#A9DCFF")
    var label: String {
        switch self {
        case .bronze: return T("tuup_aw_t_bronze")
        case .silver: return T("tuup_aw_t_silver")
        case .gold: return T("tuup_aw_t_gold")
        case .diamond: return T("tuup_aw_t_diamond")
        }
    }
    var color: Color {
        switch self {
        case .bronze: return Color(hex: "#C47C48")
        case .silver: return Self.silver
        case .gold: return Color(hex: "#F0A81E")
        case .diamond: return Self.ice
        }
    }
}

import SwiftUI
import StrandAnalytics
import StrandDesign

// Twin of the Android StepsCalibrationScreen.kt.

/// What the strap's own step count is multiplied by, how it sits beside the phone's, and a way to change it.
struct StepsCalibrationSheet: View {
    let repo: Repository
    let onClose: () -> Void
    @EnvironmentObject private var profile: ProfileStore
    @State private var compared: [Compared] = []

    private struct Compared: Identifiable {
        let id: String
        let strap: Int
        let phone: Int
        var error: Double { Double(strap - phone) / Double(phone) * 100 }
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(T("tuup_steps")).nt(.title1).frame(maxWidth: .infinity, alignment: .leading)
                Button(action: onClose) { TIcon("Close", 22, Palette.textTertiary).frame(width: 44, height: 44) }
                    .buttonStyle(.plain).accessibilityLabel(T("l10n_steps_calibration_screen_close_bbfa773e"))
            }.padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 8)
            ScrollView {
                VStack(alignment: .leading, spacing: TM.sectionGap) {
                    TCard { Text(T("tuup_steps_from_strap")).nt(.subhead, Palette.textSecondary) }
                    if !profile.stepsHasBankedMotion { noMotion }
                    scale
                    if !compared.isEmpty { comparison }
                    adjust
                }.padding(20)
            }
            TButton(main: T("l10n_steps_calibration_screen_done_e9b450d1"), action: onClose).padding(.horizontal, 20).padding(.vertical, 12)
        }
        .background(Palette.surfaceBase.ignoresSafeArea())
        .task(id: profile.stepsScale) { await compare() }
    }

    private var noMotion: some View {
        TCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(T("l10n_steps_calibration_screen_no_motion_synced_yet_65106670")).nt(.headline, Palette.statusWarning)
                Text(T("l10n_steps_calibration_screen_we_re_not_seeing_any_motion_6ac8e092")).nt(.subhead, Palette.textSecondary)
                Text(T("l10n_steps_calibration_screen_open_noop_near_your_strap_and_e08ddd6d")).nt(.footnote, Palette.textTertiary)
            }
        }
    }

    private var origin: String {
        if profile.stepsManualCoefficient > 0 { return T("tuup_steps_scale_manual") }
        let days = profile.stepsCalibrationSampleDays
        return days >= StepsEstimateEngine.minCalibrationDays ? T("tuup_steps_scale_phone", days) : T("tuup_steps_scale_strap")
    }

    private var scale: some View {
        TCard {
            VStack(alignment: .leading, spacing: 8) {
                Text(T("tuup_steps_scale")).nt(.footnote, Palette.textTertiary)
                Text(Self.times(profile.stepsScale)).nt(.title1)
                Text(origin).nt(.footnote, Palette.textTertiary)
            }
        }
    }

    private var comparison: some View {
        TCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(T("tuup_steps_vs_phone")).nt(.headline)
                line(T("l10n_steps_calibration_screen_day_987b9ced"), T("tuup_strap"), T("l10n_steps_calibration_screen_phone_77064d52"), "Δ", ink: Palette.textTertiary, last: Palette.textTertiary)
                ForEach(compared) { row in
                    line(Self.day(row.id), grouped(Double(row.strap)), grouped(Double(row.phone)), String(format: "%+.0f%%", row.error),
                         ink: Palette.textPrimary, last: abs(row.error) <= 15 ? Palette.textPrimary : Palette.statusWarning)
                }
                Text(T("l10n_steps_calibration_screen_these_days_are_excluded_from_the_6bedabbf")).nt(.caption, Palette.textTertiary)
            }
        }
    }

    private func line(_ day: String, _ strap: String, _ phone: String, _ off: String, ink: Color, last: Color) -> some View {
        HStack {
            Text(day).nt(.footnote, Palette.textSecondary).frame(maxWidth: .infinity, alignment: .leading)
            Text(strap).nt(.footnote, ink).frame(width: 68, alignment: .trailing)
            Text(phone).nt(.footnote, ink).frame(width: 68, alignment: .trailing)
            Text(off).nt(.footnote, last).frame(width: 52, alignment: .trailing)
        }.accessibilityElement(children: .combine)
    }

    /// Nudges the strap's count up or down. Going below the smallest scale returns to automatic.
    private var adjust: some View {
        TCard {
            VStack(alignment: .leading, spacing: 12) {
                Text(T("tuup_steps_adjust")).nt(.headline)
                Text(T("tuup_steps_adjust_hint")).nt(.footnote, Palette.textTertiary)
                StepperField(value: profile.stepsManualCoefficient > 0 ? Self.times(profile.stepsManualCoefficient) : T("tuup_automatic"),
                             name: T("tuup_steps_adjust"), less: { step(-0.05) }, more: { step(0.05) })
                    .frame(maxWidth: .infinity)
            }
        }
    }

    private func step(_ by: Double) {
        let next = ((profile.stepsScale + by) * 100).rounded() / 100
        profile.stepsManualCoefficient = next < WristSteps.manualScale.lowerBound ? 0 : min(next, WristSteps.manualScale.upperBound)
    }

    /// What the strap would have said on the latest days the phone counted too.
    private func compare() async {
        let counted = await repo.appleDailyRows().compactMap { row in row.steps.flatMap { $0 > 0 ? (day: row.day, steps: $0) : nil } }
            .sorted { $0.day > $1.day }
        let used = StepsEstimateEngine.Calibration(coefficient: profile.stepsScale, sampleDays: 0, confidence: 1, manual: false)
        var rows: [Compared] = []
        for entry in counted.prefix(10) {            // a few extra, for the days without the strap
            guard !Task.isCancelled else { return }
            let from = dayStartSec(entry.day)
            let moved = await repo.gravitySamplesUnion(from: from, to: from + 86_400 - 1)
            let steps = await Task.detached(priority: .utility) { WristSteps.estimate(moved) }.value
            guard let steps, let strap = StepsEstimateEngine.estimate(motion: steps, calibration: used) else { continue }
            rows.append(Compared(id: entry.day, strap: strap, phone: entry.steps))
            if rows.count >= 7 { break }
        }
        compared = rows
    }

    private static func times(_ v: Double) -> String {
        v.formatted(.number.precision(.fractionLength(2)).locale(AppLanguage.activeLocale)) + "×"
    }

    private static func day(_ key: String) -> String {
        Date(timeIntervalSince1970: TimeInterval(dayStartSec(key)))
            .formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).locale(AppLanguage.activeLocale))
    }
}

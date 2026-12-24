import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// What helps you: how each habit goes along with the next morning, and the pages behind it, each one
// answering one question. Twin of the Android files Helps.kt and HelpsParts.kt.

/// The parts of the journal that open on a page of their own, from the journal or from What helps you.
enum InsightsPart: Hashable {
    case questions, mood, caffeine, test, cost, links, dose
    var title: String {
        switch self {
        case .questions: return T("tuup_aj_d_more")
        case .mood: return T("tuup_aj_d_mood")
        case .caffeine: return T("tuup_aj_c_title")
        case .test: return T("tuup_aj_h_test")
        case .cost: return T("tuup_aj_h_cost")
        case .links: return T("tuup_aj_h_links")
        case .dose: return T("tuup_aj_h_dose")
        }
    }
}

/// The short name of a habit, for a title.
func habitName(_ question: String) -> String {
    switch MorningCheck.questions.firstIndex(of: question) {
    case 0: return T("tuup_aj_hn_ate")
    case 1: return T("tuup_aj_hn_alcohol")
    case 2: return T("tuup_aj_hn_coffee")
    case 3: return T("tuup_aj_hn_screen")
    case 4: return T("tuup_aj_hn_stress")
    default: break
    }
    switch question {
    case "Did you take magnesium?": return T("tuup_aj_hn_magnesium")
    case "Did you use a sauna?": return T("tuup_aj_hn_sauna")
    case "Did you share your bed?": return T("tuup_aj_hn_bed")
    case "Did you read before bed?": return T("tuup_aj_hn_read")
    case "Did you feel sick or ill?": return T("tuup_aj_hn_ill")
    default: return NSLocalizedString(question, comment: "")
    }
}

/// What a habit is measured against.
enum HelpOutcome: CaseIterable {
    case recovery, hrv, sleep, rhr
    var label: String {
        switch self {
        case .recovery: return T("tuup_le_recovery")
        case .hrv: return T("tuup_aj_h_hrv")
        case .sleep: return T("tuup_aj_h_sleep")
        case .rhr: return T("tuup_aj_h_heart")
        }
    }
    var note: String {
        switch self {
        case .recovery: return T("tuup_aj_h_n1")
        case .sleep: return T("tuup_aj_h_n2")
        case .rhr: return T("tuup_aj_h_n3")
        case .hrv: return T("tuup_aj_h_n4")
        }
    }
    var higherIsBetter: Bool { self != .rhr }
    var isPercent: Bool { self == .recovery || self == .sleep }
    func pick(_ d: DailyMetric) -> Double? {
        switch self {
        case .recovery: return d.recovery
        case .hrv: return d.avgHrv
        case .sleep: return d.efficiency.map { $0 <= 1 ? $0 * 100 : $0 }
        case .rhr: return d.restingHr.map(Double.init)
        }
    }
    func format(_ v: Double) -> String { "\(whole(v))" + (isPercent ? "%" : self == .hrv ? " ms" : " bpm") }
}

struct WhatHelpsPage: View {
    @EnvironmentObject private var repo: Repository
    @Environment(\.tupOpen) private var open
    @StateObject private var catalog = JournalCatalogStore()
    @State private var outcome = HelpOutcome.recovery
    @State private var journal: [JournalEntry]?

    private var habits: [MorningCheck.Habit]? {
        guard let journal else { return nil }
        let values = Dictionary(repo.days.compactMap { d in outcome.pick(d).map { (d.day, $0) } }, uniquingKeysWith: { $1 })
        return MorningCheck.habits(journal, outcome: values, today: Repository.localDayKey(Date()))
    }
    private func name(_ question: String) -> String { catalog.item(for: question)?.displayName ?? habitName(question) }

    var body: some View {
        let all = habits
        let known = (all ?? []).filter { $0.delta != nil }
        let waiting = (all ?? []).filter { $0.delta == nil && $0.yes + $0.no > 0 }.prefix(5)
        SettingsFrame(T("tuup_aj_helps")) {
            TupSegments(HelpOutcome.allCases, outcome, label: { $0.label }) { outcome = $0 }
            SetNote(outcome.note)
            ForEach(known, id: \.question) { HabitCard(habit: $0, outcome: outcome, name: name($0.question)) }
            if all != nil && known.isEmpty {
                SetCard {
                    Text(T("tuup_aj_h_none")).nt(.headline)
                    Text(T("tuup_aj_h_none_n")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }
            }
            SetGroup(T("tuup_aj_h_soon"), waiting.map { SetRow(name($0.question), need($0)).row })
            SetGroup(nil, [
                SetRow(T("tuup_aj_h_test"), T("tuup_aj_h_test_n"), onTap: { open(.insight(.test)) }).row,
                SetRow(T("tuup_aj_h_cost"), T("tuup_aj_h_cost_n"), onTap: { open(.insight(.cost)) }).row,
                SetRow(T("tuup_aj_h_dose"), T("tuup_aj_h_dose_n"), onTap: { open(.insight(.dose)) }).row,
                SetRow(T("tuup_aj_h_links"), T("tuup_aj_h_links_n"), onTap: { open(.insight(.links)) }).row,
                SetRow(T("tuup_aj_h_diary"), T("tuup_aj_h_diary_n"), onTap: { open(.diary) }).row,
            ])
        }
        .task(id: repo.refreshSeq) { journal = await repo.journalEntries() }
    }

    private func need(_ h: MorningCheck.Habit) -> String {
        if h.missingYes == 0 { return T("tuup_aj_h_need_no", "\(h.missingNo)") }
        if h.missingNo == 0 { return T("tuup_aj_h_need_yes", "\(h.missingYes)") }
        return T("tuup_aj_h_need", "\(h.missingYes)", "\(h.missingNo)")
    }
}

private struct HabitCard: View {
    let habit: MorningCheck.Habit
    let outcome: HelpOutcome
    let name: String
    /// Days on each side from which a difference stops being called early.
    private static let sureDays = 10

    var body: some View {
        if let delta = habit.delta, let with = habit.withIt, let without = habit.withoutIt {
            let step = Int(delta.rounded())
            let sure = min(habit.yes, habit.no) >= Self.sureDays
            let color = tint(step, sure)
            // Percentages fill to 100; the others to a little past the larger of the two.
            let top = outcome.isPercent ? 100 : max(with, without) * 1.15
            SetCard {
                HStack {
                    Text(name).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                    Text(signed(step)).nt(.headline, color)
                }
                HabitBar(label: T("tuup_aj_h_with"), value: with, top: top, color: color, text: outcome.format(with))
                HabitBar(label: T("tuup_aj_h_without"), value: without, top: top, color: Palette.textTertiary, text: outcome.format(without))
                Text(T(sure ? "tuup_aj_h_sure" : "tuup_aj_h_early", "\(habit.yes + habit.no)")).nt(.footnote, Palette.textSecondary)
            }
        }
    }
    private func tint(_ step: Int, _ sure: Bool) -> Color {
        if step == 0 { return Palette.textSecondary }
        if (step > 0) == outcome.higherIsBetter { return Palette.chargeColor }
        return sure ? Palette.metricRose : Palette.statusWarning
    }
}

/// A line that fills to `value` out of `top`, with its name before and its figure after.
struct HabitBar: View {
    let label: String
    let value: Double
    let top: Double
    let color: Color
    let text: String
    var body: some View {
        HStack(spacing: 10) {
            Text(label).nt(.footnote, Palette.textSecondary).lineLimit(1).frame(width: 38, alignment: .leading)
            PartBar(part: value / max(top, 0.001), color: color)
            Text(text).nt(.footnote).lineLimit(1).frame(width: 56, alignment: .trailing)
        }.accessibilityElement(children: .combine)
    }
}

private struct PartBar: View {
    let part: Double
    let color: Color
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(Palette.surfaceInset)
                Capsule().fill(color).frame(width: g.size.width * min(1, max(0.02, part)))
            }
        }.frame(height: 10)
    }
}

private func signed(_ n: Int, ms: Bool = false) -> String { (n > 0 ? "+\(n)" : n < 0 ? "\u{2212}\(-n)" : "0") + (ms ? " ms" : "") }
private func effectTint(_ n: Int) -> Color { n > 0 ? Palette.chargeColor : n < 0 ? Palette.metricRose : Palette.textSecondary }

// MARK: - The pages behind it

/// How much one more drink, or a later coffee, weighs the next day.
struct DosePart: View {
    @EnvironmentObject private var repo: Repository
    @StateObject private var hub = InsightsHubViewModel()
    var body: some View {
        VStack(alignment: .leading, spacing: TM.gap) {
            if hub.loaded {
                ForEach(hub.doseCards) { DoseCardView(card: $0) }
                if hub.doseCards.isEmpty { SetNote(T("tuup_aj_o_none")) }
            }
        }.frame(maxWidth: .infinity, alignment: .leading)
        .task(id: repo.refreshSeq) { await hub.load(repo: repo) }
    }
}

private struct DoseCardView: View {
    let card: InsightsHubViewModel.DoseCard
    @State private var dose = 2
    private var drinks: Bool { card.behavior == .alcohol }
    private var variation: Bool { card.outcomeName == "HRV" }

    private func word(_ d: Int) -> String {
        if drinks { return d == DoseResponseEngine.maxCurveDose ? "\(d)+" : "\(d)" }
        return T(d == 0 ? "tuup_aj_o_am" : d == 1 ? "tuup_aj_o_noon" : d == 2 ? "tuup_aj_o_pm" : "tuup_aj_o_eve")
    }

    var body: some View {
        let each = Int(card.response.perUnit.rounded())
        SetCard {
            HStack {
                Text(T(drinks ? "tuup_aj_hn_alcohol" : "tuup_aj_c_title")).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                Text(signed(each, ms: variation)).nt(.headline, effectTint(each))
            }
            Text(T(drinks ? "tuup_aj_o_each" : variation ? "tuup_aj_o_later_hrv" : "tuup_aj_o_later")).nt(.subhead, Palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
            TupSegments(card.doseChoices, dose, label: { word($0) }) { dose = $0 }
            // The latest score already carries the usual first drink, so the choice is measured from there.
            if let latest = card.latestOutcome {
                let then = min(max(latest + card.response.delta(fromDose: 1, toDose: dose), 0), card.outcomeCeiling)
                RowLine()
                HStack {
                    Text(T("tuup_aj_o_tomorrow")).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
                    Text("\(whole(then))" + (variation ? " ms" : "%")).nt(.headline)
                }
            }
            Text(T(card.response.priorDominated ? "tuup_aj_o_typical" : "tuup_aj_o_yours")).nt(.footnote, Palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// What each kind of workout costs the next morning.
struct CostPart: View {
    let costs: [ActivityCost]
    var body: some View {
        SetNote(T(costs.isEmpty ? "tuup_aj_w_none" : "tuup_aj_w_note"))
        ForEach(costs, id: \.sport) { c in
            let points = -Int(c.delta.rounded())
            SetCard {
                HStack(spacing: 10) {
                    TileIcon(tupSportIcon(c.sport), effectTint(points), 30)
                    Text(NSLocalizedString(c.sport, comment: "")).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                    Text(signed(points)).nt(.headline, effectTint(points))
                }
                HabitBar(label: T("tuup_aj_h_with"), value: c.meanNextMorning, top: 100, color: effectTint(points), text: "\(whole(c.meanNextMorning))%")
                HabitBar(label: T("tuup_aj_h_without"), value: c.baselineMean, top: 100, color: Palette.textTertiary, text: "\(whole(c.baselineMean))%")
                Text(back(c) + " " + T(c.confidence == .solid ? "tuup_aj_w_sure" : "tuup_aj_w_early", "\(c.n)")).nt(.footnote, Palette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
    private func back(_ c: ActivityCost) -> String {
        guard let days = c.daysToBaseline else { return T("tuup_aj_w_slow") }
        return days <= 1 ? T("tuup_aj_w_one") : T("tuup_aj_w_back", "\(days)")
    }
}

/// How closely two measures move together. `r` runs from -1 to 1.
struct InsightLink: Identifiable {
    let id: String
    let title: String
    let about: String
    let r: Double
    let days: Int
}

struct LinksPart: View {
    let links: [InsightLink]
    var body: some View {
        SetNote(T(links.isEmpty ? "tuup_aj_k_none" : "tuup_aj_k_note"))
        ForEach(links) { l in
            SetCard {
                HStack {
                    Text(l.title).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                    Note(linkWord(l.r))
                }
                PartBar(part: abs(l.r), color: Palette.chargeColor)
                Text(l.about + " " + T("tuup_aj_k_days", "\(l.days)")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// How strong a link is, in one word.
func linkWord(_ r: Double) -> String {
    let m = abs(r)
    return T(m < 0.1 ? "tuup_aj_k_no" : m < 0.3 ? "tuup_aj_k_little" : m < 0.5 ? "tuup_aj_k_some" : "tuup_aj_k_much")
}

import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The journal: mood, the questions and caffeine of one day. Twin of the Android file Diary.kt.

private enum Mood: Int, CaseIterable {
    case awful = 1, low, okay, good, great
    var label: String {
        switch self {
        case .awful: return T("tuup_aj_d_m1")
        case .low: return T("tuup_aj_d_m2")
        case .okay: return T("tuup_aj_d_m3")
        case .good: return T("tuup_aj_d_m4")
        case .great: return T("tuup_aj_d_m5")
        }
    }
    /// The face in a 44 point square: two eyes and the mouth.
    var face: Path {
        var p = Path()
        for x in [15.5, 28.5] {
            p.move(to: CGPoint(x: x, y: 17))
            p.addLine(to: CGPoint(x: x, y: 18.5))
        }
        func mouth(_ x: Double, _ y: Double, _ dx: Double, _ dy: Double, _ wide: Double) {
            p.move(to: CGPoint(x: x, y: y))
            p.addCurve(to: CGPoint(x: x + wide, y: y), control1: CGPoint(x: x + dx, y: y + dy), control2: CGPoint(x: x + wide - dx, y: y + dy))
        }
        switch self {
        case .awful: mouth(14.5, 30, 3, -5, 15)
        case .low: mouth(15.5, 29, 3, -2.5, 13)
        case .okay: mouth(15.5, 28, 3, 0, 13)
        case .good: mouth(15.5, 26, 3, 3, 13)
        case .great: mouth(14.5, 25, 3, 6, 15)
        }
        return p
    }
}

private struct MoodFace: View {
    let mood: Mood
    let picked: Bool
    let onTap: () -> Void
    var body: some View {
        Button(action: onTap) {
            VStack(spacing: 6) {
                mood.face.stroke(picked ? Palette.surfaceBase : Palette.textPrimary, style: StrokeStyle(lineWidth: 2.6, lineCap: .round))
                    .frame(width: 44, height: 44).background(Circle().fill(picked ? Palette.accent : Palette.surfaceInset))
                Text(mood.label).nt(.caption, picked ? Palette.textPrimary : Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8)
            }.padding(.vertical, 4).frame(maxWidth: .infinity).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityElement(children: .ignore).accessibilityLabel(mood.label).accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

struct DiaryPage: View {
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var router: NavRouter
    @Environment(\.tupOpen) private var open
    @Environment(\.scenePhase) private var phase
    @StateObject private var catalog = JournalCatalogStore()
    @State private var offset = 0
    @State private var today = Date()
    @State private var mood: Int?
    @State private var answers: [String: Bool] = [:]
    @State private var adding = false
    @State private var draft = ""
    /// How far back a day can still be answered.
    private static let backfillDays = 6

    private var date: Date { Calendar.current.date(byAdding: .day, value: -offset, to: today) ?? today }
    private var key: String { Repository.localDayKey(date) }

    var body: some View {
        SettingsFrame(T("tuup_aj_diary")) {
            TCard(padding: 4) {
                HStack(spacing: 0) {
                    step("ChevronLeft", T("tuup_aj_d_before"), offset < Self.backfillDays) { offset += 1 }
                    Text(dayWord(sec: Int(date.timeIntervalSince1970))).nt(.headline).frame(maxWidth: .infinity)
                    step("ChevronRight", T("tuup_aj_d_after"), offset > 0) { offset -= 1 }
                }
            }
            SetCard {
                Text(T(offset == 0 ? "tuup_aj_d_how" : "tuup_aj_d_how_was")).nt(.subhead, Palette.textSecondary)
                HStack(spacing: 0) {
                    ForEach(Mood.allCases, id: \.self) { m in
                        MoodFace(mood: m, picked: mood == m.rawValue) {
                            mood = m.rawValue
                            let day = key
                            Task { await repo.saveMood(day: day, value: m.rawValue) }
                        }
                    }
                }
            }
            SetGroup(T(offset == 0 ? "tuup_aj_d_when" : "tuup_aj_d_when_past"), questionRows)
            CaffeineGroup { open(.insight(.caffeine)) }
            SetGroup(nil, [SetRow(T("tuup_aj_d_mood"), T("tuup_aj_d_mood_n"), onTap: { open(.insight(.mood)) }).row])
        }
        .task(id: key) { await load(key) }
        .onAppear {
            today = Date()
            // A bar tapped on Today opens the journal on its own day.
            if let asked = router.pendingJournalDayOffset {
                offset = min(max(asked, 0), Self.backfillDays)
                router.pendingJournalDayOffset = nil
            }
        }
        .onChange(of: phase) { _, now in if now == .active { today = Date() } }
        .alert(T("tuup_aj_d_new"), isPresented: $adding) {
            TextField(T("tuup_aj_d_new_hint"), text: $draft)
            Button(T("tuup_aj_cancel"), role: .cancel) {}
            Button(T("tuup_aj_s_save")) { catalog.addCustom(String(draft.prefix(60))) }
        } message: { Text(T("tuup_aj_d_new_note")) }
    }

    private func load(_ day: String) async {
        mood = nil
        answers = [:]
        let feeling = await repo.mood(day: day)
        let given = await repo.nativeJournalAnswers(day: day)
        guard !Task.isCancelled else { return }
        mood = feeling
        answers = given
    }

    private var questionRows: [AnyView?] {
        let order = MorningCheck.questions
        func place(_ i: JournalCatalogItem) -> Int { order.firstIndex(of: i.canonical) ?? order.count }
        let asking = catalog.resolvedItems(imported: []).filter { place($0) < order.count || ($0.custom && $0.kind == .bool) }
        let sorted = asking.enumerated().sorted { (place($0.element), $0.offset) < (place($1.element), $1.offset) }.map(\.element)
        var rows: [AnyView?] = sorted.map { item in
            let label = item.displayName ?? habitLook(item.canonical).name ?? NSLocalizedString(item.canonical, comment: "")
            return SetRow(label, trailing: { YesNo(question: label, yes: answers[item.canonical]) { answer(item.canonical, $0) } }).row
        }
        rows.append(SetRow(T("tuup_aj_d_more"), T("tuup_aj_d_more_n"), onTap: { open(.insight(.questions)) }).row)
        rows.append(SetRow(T("tuup_aj_d_new"), titleColor: Palette.accent, chevron: false, onTap: { draft = ""; adding = true }).row)
        return rows
    }

    /// Tapping the same answer again takes it back.
    private func answer(_ question: String, _ yes: Bool) {
        let again = answers[question] == yes
        answers[question] = again ? nil : yes
        let day = key
        Task {
            if again { await repo.clearJournalAnswer(day: day, question: question) } else { await repo.saveJournalAnswer(day: day, question: question, answeredYes: yes) }
        }
    }

    private func step(_ icon: String, _ label: String, _ on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            TIcon(icon, 24, on ? Palette.textPrimary : Palette.hairlineStrong).frame(width: 48, height: 48).contentShape(Rectangle())
        }.buttonStyle(.plain).disabled(!on).accessibilityLabel(label)
    }
}

private struct CaffeineGroup: View {
    let more: () -> Void
    @ObservedObject private var store = CaffeineLogStore.shared
    @AppStorage(CaffeineLogCard.cutoffEnabledKey) private var warn = false
    @AppStorage(CaffeineLogCard.bedtimeMinutesKey) private var bed = 23 * 60
    @State private var other = false
    @State private var draft = ""
    @State private var said: String?
    private static let coffee = 95, tea = 45

    var body: some View {
        let active = store.estimate()
        SetGroup(T("tuup_aj_c_title"), [
            drinks.row,
            active.hasActive ? left(active).row : nil,
            SetSwitch(T("tuup_aj_c_warn"), T("tuup_aj_c_warn_n"), on: warn) { warn = $0 }.row,
            SetRow(T("tuup_aj_c_all"), onTap: more).row,
        ])
        .alert(T("tuup_aj_c_other_title"), isPresented: $other) {
            TextField(T("tuup_aj_c_mg_hint"), text: $draft).numberPad()
            Button(T("tuup_aj_cancel"), role: .cancel) {}
            Button(T("tuup_aj_s_save")) { took(Double(draft.filter(\.isNumber).prefix(4))) }
        } message: { Text(T("tuup_aj_c_mg_n")) }
    }

    private var drinks: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text(T("tuup_aj_c_now")).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
                Note(said ?? T("tuup_aj_c_count", "\(Self.coffee)", "\(Self.tea)")).minimumScaleFactor(0.8)
            }
            HStack(spacing: 8) {
                TButton(T("tuup_aj_c_coffee"), nil, Palette.textPrimary) { took(Double(Self.coffee)) }
                TButton(T("tuup_aj_c_tea"), nil, Palette.textPrimary) { took(Double(Self.tea)) }
                TButton(T("tuup_aj_c_other"), nil, Palette.textPrimary) { draft = ""; other = true }
            }
        }.padding(.vertical, 12)
    }

    private func left(_ active: CaffeineActiveEstimate) -> some View {
        let last = store.intakes.map(\.at).filter { $0 <= Date() }.max() ?? Date()
        // Below a quarter of a cup, two half-lives after the last one, it no longer counts.
        let until = last.addingTimeInterval(2 * CaffeineDecay.defaultHalfLifeHours * 3_600)
        return SetRow(T("tuup_aj_c_left"), T("tuup_aj_c_until", minutesClock(Calendar.current.component(.hour, from: until) * 60)),
                      value: active.totalRemainingMg.map { "\(whole($0)) mg" } ?? T("tuup_aj_yes_some"))
    }

    private func took(_ mg: Double?) {
        let now = Date()
        store.log(at: now, mg: mg)
        let at = Calendar.current.dateComponents([.hour, .minute], from: now)
        let late = warn && CaffeineDecay.isPastCutoff(intakeMinutes: (at.hour ?? 0) * 60 + (at.minute ?? 0), bedtimeMinutes: bed)
        said = T(late ? "tuup_aj_c_late" : "tuup_aj_c_ok")
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(4))
            said = nil
        }
    }
}

private extension View {
    @ViewBuilder func numberPad() -> some View {
        #if os(iOS)
        keyboardType(.numberPad)
        #else
        self
        #endif
    }
}

import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The page that meets the person after waking: the night, five questions already answered as last time, OK.
// When to show it and what it opens with are decided in MorningCheck. Twin of the Android MorningCheckIn.kt.

struct Morning: Equatable {
    let day: String
    let night: MorningCheck.Night
    let answers: MorningCheck.Answers
}

/// Watches for the moment and puts the page over the app, once a day.
@MainActor final class MorningWatch: ObservableObject {
    static let shared = MorningWatch()
    private static let askedKey = "tup.lastMorningCheck"
    @Published private(set) var morning: Morning?
    /// A night that seems to be missing may only be on its way: it has to stay missing for a minute.
    private var missingSince: Date?
    private var looking = false

    func look(_ repo: Repository, lastSyncAt: Int?, pendingSync: Bool, busy: Bool) async {
        let today = Repository.localDayKey(Date())
        guard !looking, !busy, PuffinExperiment.journalReminderEnabled, UserDefaults.standard.string(forKey: Self.askedKey) != today else { return }
        looking = true
        defer { looking = false }
        guard let m = await read(repo, today, lastSyncAt, pendingSync) else {
            missingSince = nil
            return
        }
        if !m.night.found && morning == nil {
            let since = missingSince ?? Date()
            missingSince = since
            if Date().timeIntervalSince(since) < 55 { return }
        }
        if morning != m { morning = m }
    }

    /// Everything the page needs right now, or nil while there is nothing to ask.
    private func read(_ repo: Repository, _ today: String, _ lastSyncAt: Int?, _ pendingSync: Bool) async -> Morning? {
        let journal = await repo.journalEntries()
        if journal.contains(where: { $0.day == today && MorningCheck.questions.contains($0.question) }) { return nil }
        let now = Int(Date().timeIntervalSince1970)
        let evening = dayStartSec(today) - 6 * 3_600
        let heart = await repo.hrBuckets(from: evening, to: now).map(\.ts)
        let sessions = await repo.allSleepSessions(days: 30)
        let midsleep = await repo.habitualMidsleepSec()
        guard let night = MorningCheck.night(sessions, strap: .init(heart: heart, lastSyncAt: lastSyncAt, pendingSync: pendingSync), now: now, calendar: .current, midsleep: midsleep) else { return nil }
        return Morning(day: today, night: night, answers: MorningCheck.answers(journal, today: today))
    }

    func done() {
        guard let m = morning else { return }
        UserDefaults.standard.set(m.day, forKey: Self.askedKey)
        morning = nil
    }

    func save(_ repo: Repository, _ intelligence: IntelligenceEngine, _ yes: [Bool], _ times: (start: Int, end: Int)?) {
        guard let m = morning else { return }
        done()
        Task {
            for (q, y) in zip(MorningCheck.questions, yes) { await repo.saveJournalAnswer(day: m.day, question: q, answeredYes: y) }
            if let times {
                let inside = MorningCheck.overlapping(await repo.allSleepSessions(days: 3), times.start, times.end).sorted { $0.startTs < $1.startTs }
                if let first = inside.first {
                    // One night in pieces becomes one: the first carries the new times and the rest go.
                    for s in inside.dropFirst() { await repo.deleteSleepSession(detectedStartTs: s.startTs, endTs: s.endTs) }
                    await repo.editSleepTimes(detectedStartTs: first.startTs, oldEndTs: first.endTs, storedStagesJSON: first.stagesJSON, newStartTs: times.start, newEndTs: times.end)
                } else {
                    await repo.addManualNap(startTs: times.start, endTs: times.end, asleep: true)
                }
                await intelligence.analyzeRecent()
            }
            await repo.refresh()
        }
    }

    #if DEBUG
    /// `--demo-morning [doubt]` puts a made-up morning on screen.
    func demo(doubt: Bool) {
        let start = dayStartSec(Repository.localDayKey(Date())) - 40 * 60
        let night = MorningCheck.Night(start: start, end: start + 27_300, asleepMin: 428, doubtful: doubt, blocks: [], found: true)
        let today = Repository.localDayKey(Date())
        morning = Morning(day: today, night: night, answers: .init(yes: [false, false, true, true, false], from: DayKey.shift(today, -1)))
    }
    #endif
}

/// The page itself, and what asks for it. Goes over the whole app.
struct MorningCheckIn: View {
    /// False while something else has the screen.
    let free: Bool
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var intelligence: IntelligenceEngine
    @EnvironmentObject private var live: LiveState
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var watch = MorningWatch.shared
    @Environment(\.scenePhase) private var phase

    var body: some View {
        ZStack {
            if free, let m = watch.morning {
                MorningPage(m: m, onSkip: { watch.done() }) { yes, times in watch.save(repo, intelligence, yes, times) }.id(m.day).transition(.opacity)
            }
        }
        .animation(poseStill ? nil : .easeInOut(duration: 0.24), value: watch.morning == nil)
        .task(id: "\(repo.refreshSeq)|\(live.backfilling || live.historyPendingSync)|\(live.lastSyncedAt ?? 0)|\(phase == .active)") {
            #if DEBUG
            if CommandLine.arguments.contains("--demo-seed") {
                if CommandLine.arguments.contains("--demo-morning") { watch.demo(doubt: CommandLine.arguments.contains("doubt")) }
                return
            }
            #endif
            while phase == .active && !Task.isCancelled {
                await watch.look(repo, lastSyncAt: live.lastSyncedAt.map { Int($0) }, pendingSync: live.backfilling || live.historyPendingSync, busy: model.activeWorkout != nil)
                try? await Task.sleep(for: .seconds(60))
            }
        }
    }
}

let nightBlue = Color(hex: "#0B1236")
private let nightBlueDeep = Color(hex: "#1D2A6B")
let onNight = Color(hex: "#F5F6F8")
private let stepSec = 600

/// `onOk` gets the answers, and the night's times only when they were changed or asked for.
struct MorningPage: View {
    let m: Morning
    let onSkip: () -> Void
    let onOk: ([Bool], (start: Int, end: Int)?) -> Void
    @State private var yes: [Bool]
    @State private var start: Int
    @State private var end: Int
    @State private var moved = false

    init(m: Morning, onSkip: @escaping () -> Void, onOk: @escaping ([Bool], (start: Int, end: Int)?) -> Void) {
        self.m = m; self.onSkip = onSkip; self.onOk = onOk
        _yes = State(initialValue: m.answers.yes)
        _start = State(initialValue: m.night.start)
        _end = State(initialValue: m.night.end)
    }

    private func move(_ dStart: Int, _ dEnd: Int) {
        let (a, b) = (start + dStart, end + dEnd)
        if (3_600...57_600).contains(b - a) && b <= Int(Date().timeIntervalSince1970) { start = a; end = b; moved = true }
    }

    private var note: String {
        if m.answers.from == nil { return "" }
        if yes != m.answers.yes { return T("tuup_mo_changed") }
        return m.answers.from == DayKey.shift(m.day, -1) ? T("tuup_mo_as_yesterday") : T("tuup_mo_as_last")
    }

    var body: some View {
        // Time awake found inside the night stays out of the total while the edges move.
        let total = max(0, m.night.asleepMin + Double((end - start) - (m.night.end - m.night.start)) / 60)
        VStack(spacing: 0) {
            HStack {
                Text(T("tuup_mo_title")).nt(NT.title1.sized(26)).lineLimit(1).minimumScaleFactor(0.8).accessibilityAddTraits(.isHeader)
                Spacer(minLength: 8)
                Button(action: onSkip) { Text(T("tuup_mo_skip")).nt(.headline, Palette.textSecondary).padding(.leading, 16).padding(.trailing, 4).frame(height: 48).contentShape(Rectangle()) }.buttonStyle(.plain)
            }.frame(height: 48)
            ScrollView {
                VStack(spacing: TM.gap) {
                    if m.night.doubtful { ConfirmNight(total: total, start: start, end: end, move: move) } else { FoundNight(total: total, start: start, end: end, move: move) }
                    Questions(yes: $yes, note: note)
                }.padding(.top, 8).padding(.bottom, 12)
            }.scrollBounceBehavior(.basedOnSize)
            PrimaryPill("OK") { onOk(yes, moved || m.night.doubtful ? (start, end) : nil) }
        }
        .padding(.horizontal, TM.screenPadding).padding(.top, 8).padding(.bottom, 14)
        .background(Palette.surfaceBase.ignoresSafeArea())
        // The last minutes of the night can still arrive while the page is open; hands off once it was adjusted.
        .onChange(of: m.night) { _, night in if !moved { start = night.start; end = night.end } }
        .accessibilityAddTraits(.isModal)
    }
}

private struct FoundNight: View {
    let total: Double
    let start: Int
    let end: Int
    let move: (Int, Int) -> Void
    @State private var adjusting = false
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 4) {
                    Text(T("tuup_mo_slept")).nt(.body, onNight).lineLimit(1)
                    Text(spanText(total)).nt(.number(44), onNight).lineLimit(1)
                }
                Spacer(minLength: 8)
                MorningMoon().frame(width: 96, height: 62)
            }
            if adjusting {
                NightStepper(name: T("tuup_mo_fell_asleep"), at: start, fill: nightBlueDeep, ink: onNight) { move($0, 0) }
                NightStepper(name: T("tuup_mo_woke"), at: end, fill: nightBlueDeep, ink: onNight) { move(0, $0) }
            } else {
                HStack {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(clockOf(start)) \u{2013} \(clockOf(end))").nt(.number(18), onNight).lineLimit(1)
                        if let awake = awakeMinutes(start, end, total) {
                            Text(T("tuup_awake_min", spanShort(awake))).nt(.subhead, onNight.opacity(0.75)).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 8)
                    Button { adjusting = true } label: {
                        Text(T("tuup_mo_adjust")).nt(.headline, onNight).lineLimit(1).padding(.horizontal, 18).frame(height: 44).background(RoundedRectangle(cornerRadius: 14).fill(nightBlueDeep))
                    }.buttonStyle(TupPress())
                }.frame(minHeight: 48)
            }
        }.padding(16).background(RoundedRectangle(cornerRadius: TM.cardRadius).fill(nightBlue))
    }
}

private struct ConfirmNight: View {
    let total: Double
    let start: Int
    let end: Int
    let move: (Int, Int) -> Void
    var body: some View {
        TCard {
            VStack(spacing: 14) {
                HStack(spacing: 10) {
                    TIcon("TupWarn", 22, Palette.statusWarning)
                    Text(T("tuup_mo_confirm")).nt(.headline).lineLimit(2).frame(maxWidth: .infinity, alignment: .leading)
                    Text(spanText(total)).nt(.number(22)).lineLimit(1).fixedSize()
                }
                NightStepper(name: T("tuup_mo_fell_asleep"), at: start, fill: Palette.surfaceInset, ink: Palette.textPrimary) { move($0, 0) }
                NightStepper(name: T("tuup_mo_woke"), at: end, fill: Palette.surfaceInset, ink: Palette.textPrimary) { move(0, $0) }
            }
        }
    }
}

private struct NightStepper: View {
    let name: String
    let at: Int
    let fill: Color
    let ink: Color
    let move: (Int) -> Void
    var body: some View {
        HStack(spacing: 0) {
            Text(name).nt(.body, ink).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            StepButton(icon: "TupMinus", label: "\(name): \(T("tuup_mo_earlier"))", fill: fill, ink: ink) { move(-stepSec) }
            Text(clockOf(at)).nt(.number(22), ink).lineLimit(1).frame(minWidth: 84)
            StepButton(icon: "TupPlus", label: "\(name): \(T("tuup_mo_later"))", fill: fill, ink: ink) { move(stepSec) }
        }
    }
}

/// One step a tap; held down it keeps going, so an hour is not six taps.
struct StepButton: View {
    let icon: String
    let label: String
    var fill: Color = Palette.surfaceInset
    var ink: Color = Palette.textPrimary
    let step: () -> Void
    var body: some View {
        Button(action: step) {
            TIcon(icon, 22, ink).frame(width: 48, height: 48).background(RoundedRectangle(cornerRadius: 14).fill(fill)).contentShape(Rectangle())
        }.buttonStyle(TupPress()).buttonRepeatBehavior(.enabled).accessibilityLabel(label)
    }
}

private struct Questions: View {
    @Binding var yes: [Bool]
    let note: String
    var body: some View {
        TCard(padding: 0) {
            VStack(spacing: 0) {
                CardHead(T("tuup_mo_day_before")) { Note(note) }.padding(.bottom, 6)
                ForEach(Array(MorningCheck.questions.enumerated()), id: \.offset) { i, q in
                    if i > 0 { RowLine() }
                    let look = habitLook(q)
                    HStack(spacing: 10) {
                        TIcon(look.icon, 22, Palette.textSecondary)
                        Text(look.name ?? q).nt(NT.body.bold(.medium)).lineLimit(2).frame(maxWidth: .infinity, alignment: .leading)
                        YesNo(question: look.name ?? q, yes: yes[i]) { yes[i] = $0 }
                    }.frame(minHeight: 64)
                }
            }.padding(.horizontal, 16).padding(.top, 14).padding(.bottom, 6)
        }
    }
}

struct YesNo: View {
    let question: String
    let yes: Bool?
    let pick: (Bool) -> Void
    var body: some View {
        HStack(spacing: 0) {
            ForEach([false, true], id: \.self) { side in
                let on = yes == side
                Button { pick(side) } label: {
                    Text(T(side ? "tuup_mo_yes" : "tuup_mo_no")).nt(.headline, !on ? Palette.textSecondary : side ? Color(hex: "#0B0C0F") : Palette.textPrimary).lineLimit(1).fixedSize()
                        .frame(width: 48, height: 44)
                        .background(RoundedRectangle(cornerRadius: 11).fill(!on ? .clear : side ? Palette.accent : Palette.hairlineStrong))
                        .contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityLabel("\(question) \(T(side ? "tuup_mo_yes" : "tuup_mo_no"))").accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(3).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceBase))
        .animation(.easeOut(duration: 0.14), value: yes)
    }
}

private struct MorningMoon: View {
    var body: some View {
        Canvas { ctx, size in
            ctx.scaleBy(x: size.width / 96, y: size.height / 62)
            // The large circle less the small one over its corner.
            var moon = Path()
            moon.addEllipse(in: CGRect(x: 37.3, y: 3.8, width: 52, height: 52))
            var cut = Path()
            cut.addEllipse(in: CGRect(x: 52, y: -1, width: 44, height: 44))
            ctx.fill(moon.subtracting(cut), with: .color(Color(hex: "#FFE09A")))
            for (x, y, r) in [(8.0, 12.0, 1.6), (24, 38, 1.3), (90, 9, 1.6)] { ctx.fill(dot(CGPoint(x: x, y: y), r), with: .color(.white)) }
        }.accessibilityHidden(true)
    }
}

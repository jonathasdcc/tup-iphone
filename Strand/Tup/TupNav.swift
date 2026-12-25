import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// Moving around: the bottom bar, opening a page from a card, and the pages Today shares its loaded day with.

/// Opens a page on the current tab, or another tab. Cards take it from the environment.
struct TupOpen {
    var go: (TabRoute) -> Void = { _ in }
    var tab: (TupTab) -> Void = { _ in }
    /// Puts these pages on top of the tab's first one, whatever was open before.
    var reset: ([TabRoute]) -> Void = { _ in }
    func callAsFunction(_ route: TabRoute) { go(route) }
    /// A metric by the name Android's pages give it.
    func metric(_ key: String) {
        switch key {
        case "rest": go(.metric(HeroRingMetric.rest))
        case "resp": go(.metric("resp_rate"))
        case "skin": go(.metric("skin_temp"))
        case "active_kcal": go(.metric("energy_kcal"))
        default: go(.metric(key))
        }
    }
}

private struct TupOpenKey: EnvironmentKey { static let defaultValue = TupOpen() }
extension EnvironmentValues {
    var tupOpen: TupOpen {
        get { self[TupOpenKey.self] }
        set { self[TupOpenKey.self] = newValue }
    }
}

/// The destinations of the bottom bar. Training is there only when it is turned on. The raw values index the shell's navigation paths.
enum TupTab: Int, CaseIterable {
    case today = 0, trends = 1, sleep = 2, live = 3, settings = 4, train = 5
    static func bar(training: Bool) -> [TupTab] { [.today, .sleep] + (training ? [.train] : []) + [.trends, .live, .settings] }
    /// Apple's own symbols: outlined, and filled for the open tab where there is a filled one.
    func icon(on: Bool) -> String {
        switch self {
        case .today: return on ? "house.fill" : "house"
        case .sleep: return on ? "moon.fill" : "moon"
        case .trends: return "chart.line.uptrend.xyaxis"
        case .live: return on ? "heart.fill" : "heart"
        case .settings: return on ? "gearshape.fill" : "gearshape"
        case .train: return on ? "dumbbell.fill" : "dumbbell"
        }
    }
    var label: String {
        switch self {
        case .today: return T("nav_today")
        case .sleep: return T("nav_sleep")
        case .trends: return T("nav_trends")
        case .live: return T("nav_live")
        case .settings: return T("tuup_settings")
        case .train: return T("tuup_gym_tab")
        }
    }
}

/// Flat bar with a line on top; the open tab is lit and marked.
struct TupBar: View {
    let selection: Int
    let onSelect: (TupTab) -> Void
    @ObservedObject private var training = TrainTab.shared
    var body: some View {
        HStack(spacing: 0) {
            ForEach(TupTab.bar(training: training.on), id: \.self) { tab in
                let on = tab.rawValue == selection
                Button { onSelect(tab) } label: {
                    VStack(spacing: 0) {
                        UnevenRoundedRectangle(bottomLeadingRadius: 3, bottomTrailingRadius: 3).fill(Palette.accent)
                            .frame(width: 24, height: 3).scaleEffect(x: on ? 1 : 0.001).padding(.bottom, 8)
                        Image(systemName: tab.icon(on: on)).font(.system(size: 19, weight: on ? .semibold : .regular)).foregroundStyle(on ? Palette.textPrimary : Palette.textSecondary)
                            .frame(height: 22).accessibilityHidden(true)
                        Text(tab.label).nt(NT(size: 11, weight: on ? .semibold : .medium), on ? Palette.textPrimary : Palette.textSecondary).lineLimit(1)
                            .padding(.top, 4).padding(.bottom, 8)
                    }
                    .frame(maxWidth: .infinity)
                    .contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityAddTraits(on ? [.isSelected, .isButton] : .isButton)
            }
        }
        .padding(.top, 1).padding(.horizontal, 4)
        .animation(poseStill ? nil : .timingCurve(0.22, 1, 0.36, 1, duration: 0.26), value: selection)
        .background(alignment: .top) { Rectangle().fill(Palette.hairline).frame(height: 1) }
        .background(Palette.surfaceRaised.ignoresSafeArea(edges: .bottom))
    }
}

/// The day Today has on screen, for the two score pages it opens.
@MainActor final class TodayPages: ObservableObject {
    static let shared = TodayPages()
    struct Recovery {
        var day = Date()
        var score: Double?
        var empty = ""
        var row: DailyMetric?
        /// The row the number came from, which today may still be an earlier night.
        var scored: DailyMetric?
        var learning: Int?
    }
    struct Effort {
        var day = Date()
        var effort: Double?
        var recovery: Double?
        var heart = TupDayHeart()
        var dayStart = 0
        var isToday = true
    }
    @Published var recovery = Recovery()
    @Published var effort = Effort()
    @Published var restByDay: [String: Double] = [:]
    /// A day another tab asks Today to show; Today clears it.
    @Published var requestedDay: String?
}

/// A tab's own page: avatar, title in the middle, and something on the right.
struct TupTabPage<Trailing: View, Content: View>: View {
    let title: String
    let onRefresh: () async -> Void
    /// Live has nothing on the left, as on Android.
    var avatar = true
    /// Where the picture leads; Settings, unless the page is Settings itself.
    var onAvatar: (() -> Void)?
    @ViewBuilder let trailing: () -> Trailing
    @ViewBuilder let content: () -> Content
    @EnvironmentObject private var profile: ProfileStore
    @Environment(\.tupOpen) private var open
    @Environment(\.scrollToTopSignal) private var scrollToTop
    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: TM.gap) {
                    ZStack {
                        Text(title).nt(NT.headline.sized(17)).lineLimit(1).frame(maxWidth: 230)
                        HStack(spacing: 0) {
                            if avatar { TupAvatar(data: profile.avatarImageData) { if let onAvatar { onAvatar() } else { open.tab(.settings) } } }
                            Spacer(minLength: 0)
                            trailing()
                        }
                    }.frame(minHeight: 44).id("top")
                    content()
                }
                .padding(.horizontal, TM.screenPadding).padding(.top, 10).padding(.bottom, 28)
            }
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            // A point of its own keeps the scroll out of the status bar, so nothing runs under the clock.
            .padding(.top, 1)
            .refreshable { await onRefresh() }
            .onChange(of: scrollToTop) { _, _ in withAnimation(.easeOut(duration: 0.35)) { proxy.scrollTo("top", anchor: .bottom) } }
        }
        .background { if BackgroundImageStore.shared.isActive { BackgroundImageBackdrop() } else { Palette.surfaceBase.ignoresSafeArea() } }
        .toolbar(.hidden, for: .navigationBar)
    }
}

/// The profile picture that leads to Settings.
struct TupAvatar: View {
    let data: Data?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            ZStack {
                Circle().fill(Palette.surfaceInset)
                if let data, let image = UIImage(data: data) { Image(uiImage: image).resizable().scaledToFill() } else { TIcon("Person", 20, Palette.textSecondary) }
            }.frame(width: 34, height: 34).clipShape(Circle())
        }.buttonStyle(.plain).accessibilityLabel(T("l10n_today_screen_profile_and_settings_9b3d12f2"))
    }
}

struct RecoveryHost: View {
    @EnvironmentObject private var repo: Repository
    @ObservedObject private var pages = TodayPages.shared
    @Environment(\.tupOpen) private var open
    @State private var guide = false
    var body: some View {
        let p = pages.recovery
        RecoveryPage(day: p.day, score: p.score, empty: p.empty, row: p.row, days: repo.days, restByDay: pages.restByDay,
                     why: ScoreReasons.recovery(day: p.scored, baselines: repo.chargeBaselines), learning: p.learning,
                     onOpenMetric: { open.metric($0) }, onInfo: { guide = true }) { EmptyView() }
            .sheet(isPresented: $guide) { GuideSheet(section: .charge) }
    }
}

struct EffortHost: View {
    @EnvironmentObject private var repo: Repository
    @ObservedObject private var pages = TodayPages.shared
    @Environment(\.tupOpen) private var open
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    @State private var guide = false
    @State private var workout: OpenWorkout?
    var body: some View {
        let p = pages.effort
        EffortPage(day: p.day, effort: p.effort, recovery: p.recovery, scale: UnitPrefs.resolveEffortScale(scaleRaw), heart: p.heart,
                   dayStart: p.dayStart, isToday: p.isToday, days: repo.days, onOpenWorkout: { workout = OpenWorkout(row: $0) },
                   onOpenHeart: { open(.fullDayChart) }, onOpenMetric: { open.metric($0) }, onInfo: { guide = true })
            .sheet(isPresented: $guide) { GuideSheet(section: .effort) }
            .workoutSheet($workout)
    }
}

private struct GuideSheet: View {
    let section: ScoreSection
    @Environment(\.dismiss) private var dismiss
    var body: some View { NavigationStack { ScoringGuideView(initialSection: section, onClose: { dismiss() }) } }
}

/// A workout tapped in a list, for its sheet.
struct OpenWorkout: Identifiable {
    let row: WorkoutRow
    var id: String { "\(row.startTs)-\(row.endTs)-\(row.sport)" }
}

private struct WorkoutSheet: ViewModifier {
    @Binding var item: OpenWorkout?
    @EnvironmentObject private var repo: Repository
    func body(content: Content) -> some View {
        content.sheet(item: $item) { it in
            ActivitySheet(row: it.row).environmentObject(repo)
        }
    }
}

extension View {
    func workoutSheet(_ item: Binding<OpenWorkout?>) -> some View { modifier(WorkoutSheet(item: item)) }
}

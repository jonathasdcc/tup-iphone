#if os(iOS)
import SwiftUI
import StrandDesign

/// iOS navigation shell. macOS uses a `NavigationSplitView` sidebar (`RootView`); on iPhone the
/// natural analogue is a `TabView` with the most-used screens as tabs and everything else under a
/// "More" list. Every screen is the same `StrandDesign`-built view the macOS app uses.
struct RootTabView: View {
    /// The Coach master switch, under the same `noop.` key Android writes. Default ON, so every install
    /// that shipped with the tab is unchanged.
    ///
    /// Not tab chrome: with this off the AI is off. The tab goes, the Today launcher card goes, and the
    /// daily brief is cancelled, because the brief calls a provider from the BACKGROUND with no UI
    /// attached and would otherwise keep posting AI notifications for a feature the wearer switched off.
    @AppStorage("noop.coachEnabled") private var coachEnabled = true

    /// The live gym session, owned at the app root — see `LiftSessionController`.
    @EnvironmentObject private var liftSession: LiftSessionController
    /// External entry points must wait until the mandatory first-run gates have completed. The root owns
    /// that state; keeping it explicit here prevents this shell's window-level sheet from covering a gate.
    let homeScreenQuickActionsEnabled: Bool

    @EnvironmentObject private var repo: Repository
    /// Cross-screen navigation requests (e.g. Live → "Manage devices"). Devices isn't a tab — it lives
    /// behind the More list — so a request presents it as a sheet, matching the quick-action screens.
    @EnvironmentObject private var router: NavRouter
    /// The scene-local receiver for actions chosen from NOOP's Home Screen icon menu.
    @EnvironmentObject private var homeScreenQuickActions: HomeScreenQuickActionSceneDelegate

    /// Which quick-action screen the centre FAB is presenting (nil = sheet closed).
    @State private var quickAction: QuickAction?
    /// Presents the Devices manager (pair / switch bands) when a screen asks the shell to open it.
    @State private var showDevices = false
    /// A routed v5 pillar screen (Insights hub / Lab Book / fused record / Rhythm) presented as a sheet
    /// when a hub row deep-links to it via NavRouter. nil = closed.
    @State private var routedPillar: NavRouter.Destination?
    /// Selected tab — bound so tab switches can crossfade (README §Motion: ~240ms opacity swap
    /// between tab roots, calm easing). Defaults to Today.
    @State private var selectedTab: Int = 0
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var trainHub = TrainHub.shared
    /// Something is running or open that a greeting must not cover.
    private var busy: Bool {
        model.activeWorkout != nil || trainHub.session != nil || liftSession.isActive || quickAction != nil || showDevices || routedPillar != nil || !homeScreenQuickActionsEnabled
    }
    /// The Training tab is there only when it is turned on in Settings.
    @ObservedObject private var training = TrainTab.shared
    /// The bar steps aside while the keyboard is up.
    @State private var typing = false
    /// One `NavigationPath` per tab, indexed by tab tag. Re-tapping the already-active tab pops
    /// that tab's stack to its root (#135) by clearing its path — an animated pop that leaves the
    /// root view alive, so an at-root re-tap keeps scroll position and never re-runs `.task`
    /// (#198; the #197 resetID/`.id()` rebuild reset both). Requires the tab roots' first-hop
    /// links to push `TabRoute`/`MoreDestination` VALUES — closure-destination links bypass the path.
    @State private var tabPaths: [NavigationPath] = Array(repeating: NavigationPath(), count: TupTab.allCases.count)
    /// One scroll-to-top token per tab. Bumped when the user re-taps the active tab while it's ALREADY
    /// at its root — the other half of the iOS convention #197/#198 left unserved (an at-root re-tap was
    /// a no-op). Threaded into each tab's root via `\.scrollToTopSignal`; ScreenScaffold / LiquidTodayView
    /// scroll to their top anchor when their tab's token changes.
    /// The tab to stand behind Training while it is open.
    @State private var lastTab = TupTab.today.rawValue
    @State private var scrollTop: [Int] = Array(repeating: 0, count: TupTab.allCases.count)

    /// V8 liquid redesign is the default Today; the Settings toggle lets a user fall back to the classic
    /// Today if they prefer it (keyed identically to the SettingsView toggle). Default ON.
    @AppStorage("noop.liquidTodayEnabled") private var liquidTodayEnabled = true

    /// The Today tab root, honouring the liquid/classic preference.
    @ViewBuilder private var todayTabRoot: some View {
        if liquidTodayEnabled { LiquidTodayView() } else { TodayView() }
    }

    #if DEBUG
    /// `--demo-tab sleep` opens a tab, `--demo-push recovery` a page on it and `--demo-scroll 600` goes down it, for screenshots.
    private func showDemoPage() async {
        func value(_ name: String) -> String? {
            let args = CommandLine.arguments
            return args.firstIndex(of: name).flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil }
        }
        if CommandLine.arguments.contains("--demo-train") {
            TrainTab.shared.on = true
            try? await Task.sleep(for: .seconds(1))
        }
        if let name = value("--demo-tab"), let tab = TupTab.allCases.first(where: { "\($0)" == name }) { selectedTab = tab.rawValue }
        if CommandLine.arguments.contains("--demo-train") { await TrainHub.shared.demo(value("--demo-train")) }
        let pages: [String: TabRoute] = ["recovery": .recovery, "effort": .effort, "health": .health, "stress": .stress, "strong": .trends(.strong), "still": .trends(.still),
                                         "energy": .trends(.energy), "age": .trends(.bodyAge), "night": .trends(.nightHeart), "records": .trends(.records),
                                         "helps": .trends(.helps), "zones": .trends(.zones), "load": .trends(.load), "gymrun": .train(.run), "gymmake": .train(.make), "gymlist": .train(.list), "gymladders": .train(.ladders),
                                         "gymmuscles": .train(.muscles), "gymdays": .train(.days), "gymplan": .train(.plan("")), "gymset": .train(.settings), "awards": .awards, "tools": .settings(.tools), "strap": .settings(.strap), "profile": .settings(.profile), "alarm": .settings(.alarm),
                                         "alerts": .settings(.alerts), "personal": .settings(.personal), "look": .settings(.look), "data": .settings(.data), "about": .settings(.about),
                                         "advanced": .settings(.advanced), "learn": .learn(nil), "learnrecovery": .learn(.recovery), "learnstages": .learn(.stages), "chart": .trends(.figure(.hrv)),
                                         "forecast": .forecast, "livedetails": .liveDetails, "whathelps": .helps, "diary": .diary, "workouts": .workouts, "devices": .old(.devices), "tests": .old(.testCentre), "saving": .saving, "questions": .insight(.questions), "mood": .insight(.mood),
                                         "caffeine": .insight(.caffeine), "test": .insight(.test), "cost": .insight(.cost), "links": .insight(.links), "dose": .insight(.dose)]
        try? await Task.sleep(for: .seconds(6))
        if let page = value("--demo-push").flatMap({ pages[$0] }) { tabPaths[selectedTab].append(page) }
        if let path = value("--demo-import") {
            try? await Task.sleep(for: .seconds(2))
            await model.bringHistory(url: URL(fileURLWithPath: path))
        }
        guard let y = value("--demo-scroll").flatMap(Double.init) else { return }
        try? await Task.sleep(for: .seconds(4))
        func scrolls(_ v: UIView) -> [UIScrollView] { ((v as? UIScrollView).map { [$0] } ?? []) + v.subviews.flatMap(scrolls) }
        let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
        let shown = window.map(scrolls)?.filter { $0.window != nil && !$0.isHidden && $0.contentSize.height > $0.bounds.height && $0.bounds.width > 300 }
        for v in shown ?? [] { v.setContentOffset(CGPoint(x: 0, y: min(y, v.contentSize.height - v.bounds.height)), animated: false) }
    }
    #endif

    /// Opens pages from the cards of tab `tag`, on that tab.
    private func open(on tag: Int) -> TupOpen {
        TupOpen(go: { tabPaths[tag].append($0) }, tab: { selectedTab = $0.rawValue },
                reset: { tabPaths[tag] = NavigationPath($0) })
    }

    private func reselectTab(_ tag: Int) {
        Task { await repo.refresh() }
        if !tabPaths[tag].isEmpty {
            tabPaths[tag] = NavigationPath()
        } else {
            scrollTop[tag] += 1
        }
    }

    @ObservedObject private var morning = MorningWatch.shared
    @ObservedObject private var widgetTap = WidgetTap.shared

    /// Each widget opens its own subject, as on Android.
    private func openFromWidget(_ kind: TupWidgetKind) {
        let to: (tab: TupTab, page: TabRoute?)
        switch kind {
        case .today, .day: to = (.today, nil)
        case .recovery: to = (.today, .recovery)
        case .effort: to = (.today, .effort)
        case .stress: to = (.today, .stress)
        case .sleep: to = (.sleep, nil)
        case .heart: to = (.live, nil)
        case .energy: to = (.trends, .trends(.energy))
        case .steps: to = (.trends, .trends(.figure(.steps)))
        case .week: to = (.trends, nil)
        case .strap: to = (.settings, .settings(.strap))
        }
        selectedTab = to.tab.rawValue
        tabPaths[to.tab.rawValue] = to.page.map { NavigationPath([$0]) } ?? NavigationPath()
    }

    var body: some View {
        VStack(spacing: 0) {
            // Training sits in a tab view of its own: a sixth tab in one view goes under the system's
            // "More" list, which draws a second back button and loses pages.
            TabView(selection: Binding(get: { selectedTab == TupTab.train.rawValue }, set: { _ in })) {
                TabView(selection: Binding(get: { selectedTab == TupTab.train.rawValue ? lastTab : selectedTab }, set: { selectedTab = $0 })) {
                    tab(todayTabRoot, .today)
                    tab(TupTrendsView(), .trends)
                    tab(SleepView(), .sleep)
                    tab(LiveView(), .live)
                    moreTab.tag(TupTab.settings.rawValue).toolbar(.hidden, for: .tabBar)
                }
                .toolbar(.hidden, for: .tabBar).tag(false)
                if training.on { tab(TrainHome(), .train).tag(true) }
            }
            .onChange(of: selectedTab, initial: true) { _, tag in if tag != TupTab.train.rawValue { lastTab = tag } }
            .overlay(alignment: .bottom) { DayUndoStrip() }
            // The running gym session, reachable from any tab: a workout outlives whichever screen the person
            // wandered to, and swiping its sheet away minimises the session rather than ending it.
            if liftSession.isActive {
                LiftSessionBar().padding(.horizontal, 14).padding(.vertical, 8).transition(.move(edge: .bottom).combined(with: .opacity))
            }
            if !typing {
                TupBar(selection: selectedTab) { tab in
                    if tab.rawValue == selectedTab { reselectTab(selectedTab) } else { selectedTab = tab.rawValue }
                }
            }
        }
        .overlay {
            NewAwards(free: selectedTab == TupTab.today.rawValue && tabPaths[TupTab.today.rawValue].isEmpty && !busy && morning.morning == nil) {
                tabPaths[TupTab.today.rawValue].append(TabRoute.awards)
            }
        }
        .onChange(of: widgetTap.open, initial: true) { _, kind in
            guard let kind else { return }
            widgetTap.open = nil
            openFromWidget(kind)
        }
        .tint(StrandPalette.accent)
        .onAppear {
            let pages = SettingsReturn.take()
            guard !pages.isEmpty else { return }
            selectedTab = TupTab.settings.rawValue
            tabPaths[TupTab.settings.rawValue] = NavigationPath(pages.map { TabRoute.settings($0) })
        }
        #if DEBUG
        .task { await showDemoPage() }
        #endif
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in typing = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in typing = false }
        .task {
            await repo.refresh()
            // Backup & Sync: on-launch catch-up (see RootView). Detached + utility priority so a
            // 100MB+ whole-DB ZIP never blocks startup; gated on the auto toggle (default OFF). (Must-fix #4.)
            let backupRepo = repo
            Task.detached(priority: .utility) {
                await FolderBackup.catchUpIfDue(checkpoint: { await backupRepo.checkpointForBackup() })
            }
        }
        // Quick-action sheet presents with the calm easing (~0.42s) per the README sheet spec —
        // the easing is applied where `quickAction` is set (see `presentQuickAction`), keeping the
        // animation scoped to the sheet rather than the whole shell.
        .sheet(item: $quickAction) { action in
            quickActionDestination(action)
        }
        // Live's "Manage devices" affordance (and any future cross-screen link to Devices) routes here:
        // present the Devices manager in its own nav stack, the same way the quick-action screens do.
        .sheet(isPresented: $showDevices) {
            devicesScreen
        }
        // v5 pillar deep-links (Insights hub / Lab Book / fused record / Rhythm) present as a sheet in
        // their own nav stack — the same idiom the quick-action + Devices screens use on iPhone.
        .sheet(item: $routedPillar) { dest in
            pillarScreen(dest)
        }
        // Honour a router request: Devices keeps its dedicated sheet; the v5 pillars route through the
        // shared pillar sheet. Cleared so the same tap can fire again later.
        .onChange(of: router.requestedDestination) { _, dest in
            switch dest {
            case .devices:
                showDevices = true
                router.requestedDestination = nil
            case .insightsHub, .labBook, .fusedRecord, .rhythm, .alarms:
                routedPillar = dest
                router.requestedDestination = nil
            case .coach:
                // Guarded on the master switch, because this route is reachable with Coach OFF. A brief
                // notification already sitting in Notification Centre still calls `openCoach()` when it is
                // tapped (StrandApp wires `onCoachBriefTapped` to it). Dropping the request leaves them where
                // they were, which is the honest answer for a feature that is switched off.
                guard coachEnabled else {
                    router.requestedDestination = nil
                    break
                }
                routedPillar = .coach
                router.requestedDestination = nil
            case .trends:
                // Trends is a primary tab on iPhone (not a pillar sheet) — switch to it.
                withAnimation(.timingCurve(0.22, 1, 0.36, 1, duration: 0.24)) { selectedTab = 1 }
                router.requestedDestination = nil
            case .activeWorkout:
                // The Today active-workout indicator opens Live through the quick-action Live sheet; once
                // it's up, LiveView consumes the one-shot `presentActiveWorkout` flag and presents the
                // in-exercise screen. Calm sheet easing, matching the other quick-action presents.
                withAnimation(Self.sheetEase) { quickAction = .live }
                router.requestedDestination = nil
            case .liveSession:
                // Live Sessions is presented from Today's own Start entry (a cover, not a routed sheet),
                // so a deep-link lands on the Today tab where that entry lives.
                withAnimation(.timingCurve(0.22, 1, 0.36, 1, duration: 0.24)) { selectedTab = 0 }
                router.requestedDestination = nil
            case .journal:
                // The #627 Today journal widget opens the journal through the quick-action Journal sheet
                // (InsightsView), matching the FAB's "Log journal" action. Calm sheet easing.
                withAnimation(Self.sheetEase) { quickAction = .journal }
                router.requestedDestination = nil
            case nil:
                break
            }
        }
        // A screen's top-bar "+" routes here: open the quick-action sheet, then clear the flag.
        .onChange(of: router.quickActionsRequested) { _, req in
            if req {
                withAnimation(Self.sheetEase) { quickAction = .menu }
                router.quickActionsRequested = false
            }
        }
        // A cold-launch selection is already pending when this shell appears; a warm selection arrives
        // through the change callback. Both route through the same screens as the centre FAB.
        .onAppear {
            presentPendingHomeScreenQuickActionIfPossible()
        }
        .onChange(of: homeScreenQuickActions.pendingAction) { _, _ in
            presentPendingHomeScreenQuickActionIfPossible()
        }
        .onChange(of: homeScreenQuickActionsEnabled) { _, _ in
            presentPendingHomeScreenQuickActionIfPossible()
        }
        .animation(.easeInOut(duration: 0.25), value: liftSession.isActive)
        // A session left running by a previous launch is back before this view exists
        // (`LiftSessionController.resumeSaved`, from `StrandiOSApp.init`), as the BAR — not as a sheet
        // thrown in the user's face; they open it when they want it.
        .sheet(isPresented: $liftSession.isPresented) {
            LiftSessionView { }
        }
    }

    /// Mandatory launch gates defer an external action. Once the shell is available, an explicit Home
    /// Screen choice supersedes any ordinary shell sheet; choosing the already-open destination simply
    /// consumes the request and leaves that screen in place.
    private func presentPendingHomeScreenQuickActionIfPossible() {
        guard homeScreenQuickActionsEnabled,
              let action = homeScreenQuickActions.pendingAction else { return }

        let destination: QuickAction = switch action {
        case .liveHeartRate: .live
        case .startWorkout: .workout
        case .logJournal: .journal
        case .breathe: .breathe
        }
        homeScreenQuickActions.consume(action)
        withAnimation(Self.sheetEase) {
            showDevices = false
            routedPillar = nil
            quickAction = destination
        }
    }

    /// A routed v5 pillar screen wrapped in its own nav stack + Done button (mirrors `quickScreen`).
    @ViewBuilder
    private func pillarScreen(_ dest: NavRouter.Destination) -> some View {
        NavigationStack {
            Group {
                switch dest {
                case .insightsHub: WhatHelpsPage()
                case .labBook: LabBookView()
                case .fusedRecord: FusedRecordHost()
                case .rhythm: RhythmHost(onClose: { routedPillar = nil })
                case .devices: DevicesView()
                // .trends is never presented as a pillar sheet on iPhone (it's a primary tab — the
                // requestedDestination handler switches `selectedTab` instead), but the switch must stay
                // exhaustive. Fall back to Trends inside the sheet host if it ever arrives here.
                case .trends: TupTrendsView()
                // .activeWorkout routes through the quick-action Live sheet (handled above); this keeps the
                // switch exhaustive and falls back to Live if it ever reaches the pillar host.
                case .activeWorkout: LiveView()
                // .liveSession routes to the Today tab (handled above — its Start entry owns the cover);
                // this keeps the switch exhaustive and falls back to Today if it ever reaches the host.
                case .liveSession: LiquidTodayView()
                // .journal opens through the quick-action Journal sheet (handled above); this keeps the
                // switch exhaustive and falls back to the journal's Insights host if it ever reaches here.
                case .journal: DiaryPage()
                case .coach: CoachView()
                case .alarms: SmartAlarmView()
                }
            }
            // The Trends/Today fallbacks above emit TabRoute value pushes (#198), which need a
            // destination registered in THIS sheet's stack to resolve.
            .tabRouteDestinations()
            .background(StrandPalette.surfaceBase.ignoresSafeArea())
            .navigationBarTitleDisplayMode(.inline)
            // #1027: same fix as quickScreen — the pillar screens draw the full-bleed liquid sky, so a
            // transparent nav bar keeps it edge-to-edge instead of an opaque band clipping the top on scroll.
            .toolbarBackground(.hidden, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { routedPillar = nil }
                        .foregroundStyle(StrandPalette.accent)
                }
            }
        }
    }

    /// Calm-easing curve (cubic-bezier(0.22,1,0.36,1)) at the README sheet-present duration.
    private static let sheetEase = Animation.timingCurve(0.22, 1, 0.36, 1, duration: 0.42)

    // MARK: - Quick-action sheet

    /// Routes a chosen quick action to the existing screen, or shows the action menu itself.
    @ViewBuilder
    private func quickActionDestination(_ action: QuickAction) -> some View {
        switch action {
        case .menu:
            QuickActionSheet { picked in
                // Swap the menu for the chosen destination on the next runloop so the sheet
                // re-presents cleanly (avoids dismiss/re-present races). Calm easing on re-present.
                quickAction = nil
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.05) {
                    withAnimation(Self.sheetEase) { quickAction = picked }
                }
            }
            .presentationDetents([.height(344)])
            .presentationDragIndicator(.hidden)
        case .live:
            quickScreen(LiveView())
        case .workout:
            quickScreen(WorkoutsView())
        case .journal:
            quickScreen(DiaryPage())
        case .breathe:
            quickScreen(BreathingView())
        }
    }

    /// Wraps a routed quick-action screen in its own nav stack so it has a title bar + the
    /// shared surface background, matching how the More-tab links present these same views.
    private func quickScreen<V: View>(_ view: V) -> some View {
        NavigationStack {
            view
                .background(StrandPalette.surfaceBase.ignoresSafeArea())
                .navigationBarTitleDisplayMode(.inline)
                // #1027: these screens draw a full-bleed liquid sky (ScreenScaffold topBackground) that runs
                // edge-to-edge under a transparent bar — exactly how the tab roots present it. An OPAQUE
                // surfaceBase toolbar background sat on top of that sky and, as the content scrolled up, its
                // extended status-bar band CLIPPED the sky + the in-content header ("Live Body Console").
                // Hiding the bar background lets the sky stay continuous under the floating Done button.
                .toolbarBackground(.hidden, for: .navigationBar)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Done") { quickAction = nil }
                            .foregroundStyle(StrandPalette.accent)
                    }
                }
        }
    }

    /// The Devices manager wrapped in its own nav stack + Done button (mirrors `quickScreen`, but
    /// dismisses the dedicated `showDevices` sheet rather than the quick-action item).
    private var devicesScreen: some View {
        NavigationStack {
            DevicesView()
                .background(StrandPalette.surfaceBase.ignoresSafeArea())
                .navigationBarTitleDisplayMode(.inline)
                // #1027: same fix as quickScreen — Devices draws the full-bleed liquid sky, so a transparent
                // nav bar keeps it edge-to-edge instead of an opaque band clipping the top on scroll.
                .toolbarBackground(.hidden, for: .navigationBar)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Done") { showDevices = false }
                            .foregroundStyle(StrandPalette.accent)
                    }
                }
        }
    }

    private func tab<V: View>(_ view: V, _ tab: TupTab) -> some View {
        let tag = tab.rawValue
        return NavigationStack(path: $tabPaths[tag]) {
            view
                .background(StrandPalette.surfaceBase.ignoresSafeArea())
                .toolbar(.hidden, for: .navigationBar)
                .tabRouteDestinations()
        }
        .environment(\.scrollToTopSignal, scrollTop[tag])
        .environment(\.tupOpen, open(on: tag))
        .toolbar(.hidden, for: .tabBar)
        .tag(tag)
    }

    private var moreTab: some View {
        NavigationStack(path: $tabPaths[TupTab.settings.rawValue]) {
            SettingsIndex().tabRouteDestinations()
        }
        .environment(\.scrollToTopSignal, scrollTop[TupTab.settings.rawValue])
        .environment(\.tupOpen, open(on: TupTab.settings.rawValue))
    }
}

/// The app draws its own headers, and hiding the system's bar also turns off the swipe from the left edge.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
    }
    public func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool { viewControllers.count > 1 }
}

/// Every screen the More index links to, as a `Hashable` value the tab's `NavigationPath` can carry
/// (#198): a closure-destination push would bypass the path and be un-poppable on tab re-tap. The
/// per-screen chrome the old inline links applied lives at the single `navigationDestination(for:)`
/// registration in `moreTab`.
enum MoreDestination: Hashable {
    case insightsHub, intelligence, coach, insights, explore, compare, review
    case live, workouts, liftLog, health, labBook, stress, breathe, intervals, rhythm
    case devices, fusedRecord, appleHealth, miBand, dataSources, backupSync, shortcutsExport, noopLimitations
    case alarms, automations, testCentre, siriShortcuts, powerSaving, settings

    @ViewBuilder var destination: some View {
        switch self {
        case .insightsHub:     WhatHelpsPage()
        case .intelligence:    ForecastPage()
        case .coach:           CoachView()
        case .insights:        DiaryPage()
        case .explore:         MetricExplorerView()
        case .compare:         CompareView()
        case .review:          TrendsView()
        case .live:            LiveView()
        case .workouts:        WorkoutsView()
        case .liftLog:         LiftLogView()
        case .health:          HealthView()
        case .labBook:         LabBookView()
        case .stress:          StressView()
        case .breathe:         BreathingView()
        case .intervals:       IntervalTimerView()
        case .rhythm:          RhythmHost()
        case .devices:         DevicesView()
        case .fusedRecord:     FusedRecordHost()
        case .appleHealth:     AppleHealthView()
        case .miBand:          XiaomiBandView()
        case .dataSources:     DataSourcesView()
        case .noopLimitations: NoopLimitationsView()
        case .backupSync:      BackupSyncView()
        case .shortcutsExport: ShortcutExportSettingsView()
        case .alarms:          SmartAlarmView()
        case .automations:     AutomationsView()
        case .testCentre:      TestCentreView()
        case .siriShortcuts:   SiriShortcutsSettingsView()
        case .powerSaving:     PowerSavingPage()
        case .settings:        SettingsView()
        }
    }
}


// MARK: - Quick actions (centre FAB)

/// The destinations the centre FAB can present. `.menu` is the action sheet itself; the rest
/// route to existing screens. `Identifiable` so it drives `.sheet(item:)`.
private enum QuickAction: Int, Identifiable {
    case menu, live, workout, journal, breathe
    var id: Int { rawValue }
}

/// The bottom sheet of quick actions presented by the centre FAB. Spec bottom sheet: surfaceOverlay
/// fill, gold hairline top edge, grab handle, three flat action rows that route to existing screens.
private struct QuickActionSheet: View {
    /// Called with the picked destination (the host swaps the menu for that screen).
    let onPick: (QuickAction) -> Void

    var body: some View {
        VStack(spacing: 0) {
            // Grab handle (36×4) in the slate hairline tone.
            Capsule()
                .fill(StrandPalette.hairlineStrong)
                .frame(width: 36, height: 4)
                .padding(.top, 10)
                .padding(.bottom, 14)

            Text("QUICK ACTIONS")
                .font(StrandFont.overline)
                .foregroundStyle(StrandPalette.textTertiary)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 16)
                .padding(.bottom, 10)

            VStack(spacing: 8) {
                row("Live HR", icon: "waveform.path.ecg", tint: StrandPalette.metricRose) { onPick(.live) }
                row("Start workout", icon: "figure.run", tint: StrandPalette.effortColor) { onPick(.workout) }
                row("Log journal", icon: "square.and.pencil", tint: StrandPalette.accent) { onPick(.journal) }
                row("Breathe", icon: "wind", tint: StrandPalette.restColor) { onPick(.breathe) }
            }
            .padding(.horizontal, 16)

            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(
            NoopChromeSurface()
                .overlay(alignment: .top) {
                    // Gold hairline top edge per the bottom-sheet spec.
                    Rectangle()
                        .fill(StrandPalette.gold.opacity(0.35))
                        .frame(height: 1)
                }
                .ignoresSafeArea()
        )
    }

    /// One flat action row: hued line-icon tile + title, inset surface, hairline border.
    private func row(_ title: LocalizedStringKey, icon: String, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 13) {
                Image(systemName: icon)
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(tint)
                    .frame(width: 38, height: 38)
                    .background(RoundedRectangle(cornerRadius: 11, style: .continuous).fill(StrandPalette.surfaceInset))
                Text(title)
                    .font(StrandFont.headline)
                    .foregroundStyle(StrandPalette.textPrimary)
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(StrandPalette.textTertiary)
            }
            .padding(.vertical, 10)
            .padding(.horizontal, 12)
            .background(NoopPanelSurface(cornerRadius: 14))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

#endif

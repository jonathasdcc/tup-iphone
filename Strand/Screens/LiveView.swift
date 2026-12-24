import SwiftUI
#if os(macOS)
import AppKit
#endif
import StrandDesign
import StrandAnalytics
import WhoopProtocol
import WhoopStore
import OuraProtocol

/// Live, in Android's design: the heart rate now, its last minutes and what they say, with a workout or a still
/// reading one tap away. The figures behind it are on `LiveDetailsPage`, the strap's controls on its own page in
/// Settings. The cards are in Strand/Tup/TupLive.swift.
struct LiveView: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    /// Cross-screen navigation — drives the "Manage devices" affordance to the first-class Devices
    /// manager (where bands are paired / switched). The shell (sidebar on macOS, a sheet on iOS) routes
    /// the request; LiveView never needs to know which.
    @EnvironmentObject private var router: NavRouter
    @EnvironmentObject private var repo: Repository
    @Environment(\.tupOpen) private var open
    @Environment(\.scenePhase) private var scenePhase

    /// Which strap the user is pairing — persists across launches. Drives which
    /// BLE service we scan for so a WHOOP 4.0 scan never hangs on a WHOOP 5 wrist.
    @AppStorage("selectedWhoopModel") private var selectedModelRaw = WhoopModel.whoop4.rawValue
    private var selectedModel: WhoopModel { WhoopModel(rawValue: selectedModelRaw) ?? .whoop4 }

    /// Maps the picked strap model to the HRV-reading source so the spot caveat is honest (#537): a
    /// WHOOP 5/MG's R-R is optical PPG (noisier), a WHOOP 4 is electrical R-R. Mirrors the Android
    /// `LiveScreen` mapping.
    private var hrvSnapshotSource: SpotHrvReading.Source {
        switch selectedModel {
        case .whoop5mg: return .opticalPPG
        case .whoop4:   return .chestStrap
        }
    }

    /// Effort display scale (#268) — routes the live + saved workout Effort read-outs. Display-only.
    @AppStorage(UnitPrefs.effortScaleKey) private var effortScaleRaw = EffortScale.whoop.rawValue
    private var effortScale: EffortScale { UnitPrefs.resolveEffortScale(effortScaleRaw) }

    /// Whether the ACTIVE registry device is a WHOOP, resolved once and handed to the leaves.
    private var activeIsWhoop: Bool {
        LiveConsoleReadout.activeIsWhoop(
            devices: model.deviceRegistry?.devices ?? [],
            activeId: model.deviceRegistry?.activeDeviceId,
        )
    }

    /// Whether the ACTIVE registry device is an Oura ring (#2305) — the ring-only affordances below.
    private var activeIsOura: Bool {
        LiveConsoleReadout.activeIsOura(
            devices: model.deviceRegistry?.devices ?? [],
            activeId: model.deviceRegistry?.activeDeviceId,
        )
    }

    /// The live ring's link phase, mirrored off the Oura source (#2305). Meaningful only under
    /// `activeIsOura`; `.disconnected` otherwise.
    private var ringPhase: OuraLiveSource.LinkPhase { model.ouraLinkPhase }

    /// A trusted WHOOP link, for the console readouts and the bond-only controls.
    ///
    /// Gated on the active device actually BEING a WHOOP (#2075). `LiveState` is one object that every
    /// live source writes into, so `connected && bonded` stays true for a bonded strap while an Oura
    /// ring is the device on screen. That showed the WHOOP pill, the WHOOP charge and live WHOOP-only
    /// controls under the ring's name, and made the pill's own ring branch unreachable, because this one
    /// is tested first.
    private var activeConnection: Bool { activeIsWhoop && live.connected && live.bonded }

    /// A non-WHOOP live source (the Oura ring) that is connected and actively streaming live HR. It
    /// authenticates and streams but never reaches a WHOOP encrypted bond, so `bonded` stays false and
    /// `activeConnection` never trips — which left the console reading "stream not yet trusted" for a
    /// perfectly good ring stream. The status copy below treats this as a trusted live stream; the
    /// bond-only feature gates (buzz, alarm, HRV snapshot) keep keying off `activeConnection`. (#69 twin.)
    private var ringStreaming: Bool { live.connected && live.streamingLiveHR }

    /// The display name of the active device from the registry ("WHOOP", a strap's nickname, …) — what
    /// the user is connected to, or would connect to. Falls back to "WHOOP" before the registry opens or
    /// when none is resolvable, keeping the WHOOP-first tone. Drives the active-device readout + copy.
    private var activeDeviceName: String {
        guard let registry = model.deviceRegistry,
              let active = registry.devices.first(where: { $0.id == registry.activeDeviceId })
        else { return "WHOOP" }
        return active.displayName
    }

    /// Live workout mode (#238) — presents the full in-exercise screen while a manual workout is
    /// active. Auto-opens when a workout begins; closing just hides it (the workout keeps recording).
    @State private var showLiveWorkout = false
    @State private var showStartSport = false
    @State private var confirmingEndWorkout = false

    /// Manual HRV snapshot (#127) — presents the "Take an HRV reading" screen as a sheet. Entry sits in
    /// the Session console and is only enabled while bonded (the reading needs the live R-R stream).
    @State private var showHRVSnapshot = false

    /// Whether the app still expects to reach the strap by itself; past that, the page offers a button.
    @State private var patient = true
    private struct Wait: Equatable { let connected: Bool; let onScreen: Bool; let asked: Int }
    @State private var asked = 0
    private var connecting: Bool { !live.connected && patient }

    private func connect() {
        model.scan(model: selectedModel)
        asked += 1
    }

    private var waiting: String {
        T(live.connected ? "tuup_live_hold_still" : connecting ? "tuup_live_connecting" : "tuup_live_away")
    }

    var body: some View {
        TupTabPage(title: T("nav_live"), onRefresh: { model.getBattery() }, avatar: false) { EmptyView() } content: {
            // The four cards below are always here, each at the height it will keep: a strap that connects fills them
            // in. Whatever only shows at times (a warning, the last workout) goes under them, never between.
            let resting = repo.days.last { $0.restingHr != nil }?.restingHr
            let bpm = live.connected ? model.bpm : nil
            TimelineView(.periodic(from: .now, by: 1)) { t in
                let now = Int(t.date.timeIntervalSince1970)
                let points = model.pulse.points.filter { now - $0.sec < LivePulse.window }
                VStack(spacing: TM.gap) {
                    LivePulseCard(bpm: bpm, waiting: waiting, zones: model.profile.hrZoneSet, points: points, now: now) { open(.liveDetails) }
                    LiveDuo(bpm: bpm, resting: resting, points: points, now: now)
                }
            }
            session
            LiveStrapRow(name: activeIsWhoop ? T("tuup_strap") : activeDeviceName, state: liveLink(live, connecting: connecting),
                         battery: live.connected || !activeIsWhoop ? LiveConsoleReadout.batteryPercent(activeIsWhoop: activeIsWhoop, whoopPct: live.batteryPct, ringPct: live.ouraBatteryPct) : nil) {
                if activeIsWhoop { open(.settings(.strap)) } else { router.openDevices() }
            }
            notices
        }
        .onAppear { refreshLiveSession(); consumeActiveWorkoutRequest() }
        .onDisappear { model.stopRealtimeHR() }
        // Counted afresh every time the app comes back, since the strap may be let go while it is away.
        .task(id: Wait(connected: live.connected, onScreen: scenePhase != .background, asked: asked)) {
            patient = !model.strapLetGo
            try? await Task.sleep(for: .seconds(20))
            if !Task.isCancelled { patient = false }
        }
        // A fresh bond/connection re-arms the BLE stream (Apple must re-send startRealtime on a new
        // connection) WITHOUT bumping the ref-count — `refreshLiveSession`'s `startRealtimeHR` already
        // counted this screen once on `.onAppear`, balanced by the single `stopRealtimeHR` above.
        // Re-counting here (multiple bonded/connected events per appearance, one disappear) would leave
        // the stream stuck armed after leaving Live (#681 ref-count balance).
        .onChangeCompat(of: live.bonded) { _ in reconnectLiveSession() }
        .onChangeCompat(of: live.connected) { _ in reconnectLiveSession() }
        // Live workout mode (#238): open the in-exercise screen the moment a workout starts.
        .onChangeCompat(of: model.activeWorkout != nil) { active in if active { showLiveWorkout = true } }
        .sheet(isPresented: $showLiveWorkout) {
            LiveWorkoutView(onClose: { showLiveWorkout = false })
                .environmentObject(model)
                .environmentObject(live)
        }
        // Pick a named sport before starting (#519) — the live workout view then opens
        // off the activeWorkout change above, so no extra navigation is needed here.
        .workoutSelectionCover(isPresented: $showStartSport) {
            StartWorkoutSheet { name in model.startWorkout(sport: name) }
        }
        // Manual HRV snapshot (#127) — a still, seated 60s R-R reading.
        .sheet(isPresented: $showHRVSnapshot) {
            // Tell the reading where its R-R is coming from so the caveat is honest (#537): a WHOOP 5/MG
            // derives R-R from the optical pulse signal (noisier) while a WHOOP 4 / chest strap is
            // electrical R-R. Driven off the picked strap model, mirroring the Android twin.
            HRVSnapshotView(onClose: { showHRVSnapshot = false }, source: hrvSnapshotSource)
                .environmentObject(model)
                .environmentObject(live)
        }
        .alert(T("l10n_live_workout_screen_end_this_workout_4869c76a"), isPresented: $confirmingEndWorkout) {
            Button("Cancel", role: .cancel) { }
            Button(T("l10n_live_workout_screen_end_workout_3e8d6238"), role: .destructive) {
                model.endWorkout()
            }
        } message: {
            Text(T("l10n_live_workout_screen_this_stops_recording_and_saves_what_3e17a23e"))
        }
    }

    // MARK: - The page's parts

    /// What stands between the strap and a working link, and what to do about it.
    @ViewBuilder private var notices: some View {
        if activeIsOura {
            Text(LiveRingCopy.status(ringPhase, streaming: ringStreaming)).nt(.footnote, Palette.textSecondary)
            TButton(main: T("l10n_live_screen_reconnect_ring_3111ab8f"), "Refresh") { model.reconnectOuraRing() }
        }
        if let guide = live.reconnectGuide { LiveNotice(title: T("l10n_live_screen_can_t_connect_your_strap_s_cf78be83"), text: guide) }
        if let hint = live.pairingHint { LiveNotice(title: T("ios_live_unlock"), text: hint) }
        if Self.shouldShowStandardHRNote(live.standardHRMode) {
            LiveNotice(title: T("ios_live_standard"), text: live.standardHRMode ?? "", edge: Palette.accent)
        }
        if !live.backfilling, let error = live.lastSyncError {
            Text(error).nt(.footnote, Palette.statusWarning).fixedSize(horizontal: false, vertical: true)
        }
        if model.activeWorkout == nil, let row = model.lastWorkout {
            Text(saved(row)).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private var session: some View {
        if let w = model.activeWorkout {
            LiveWorkoutCard(workout: w, scale: effortScale, onOpen: { showLiveWorkout = true }, onEnd: { confirmingEndWorkout = true })
        } else if activeIsWhoop && !live.connected && !connecting {
            // Both need the live link. Without one, and once the app stopped trying by itself, the same row offers it.
            TButton(main: T("tuup_connect")) { connect() }
        } else {
            HStack(spacing: TM.gap) {
                TButton(main: T("l10n_live_screen_start_workout_d0f3f2cd")) { showStartSport = true }
                TButton(T("tuup_measure_hrv"), nil, Palette.textPrimary) { showHRVSnapshot = true }
            }.disabled(!activeConnection)
        }
    }

    private func saved(_ row: WorkoutRow) -> String {
        let parts = ["\(Int((row.durationS ?? 0) / 60)) min", row.avgHr.map { "\($0) bpm" },
                     row.strain.map { T("today_metric_effort") + " " + UnitFormatter.effortDisplay($0, scale: effortScale) }].compactMap { $0 }
        return T("live_workout_saved_summary", WorkoutSource.displaySport(row.sport), parts.joined(separator: " · "))
    }

    /// Whether the low-bandwidth standard-HR fallback note should render. The note explains that live HR
    /// is coming over the standard BLE Heart-Rate profile because the radio couldn't sustain the full
    /// stream (#80). Shown only when LiveState carries a non-empty note string; pure so it's unit-testable
    /// without standing up a SwiftUI view.
    static func shouldShowStandardHRNote(_ note: String?) -> Bool {
        guard let note, !note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return false }
        return true
    }

    /// Live tab appeared: take a ref-count on the realtime stream (arms it on the 0→1 edge) and pull a
    /// battery reading. Balanced by the single `stopRealtimeHR()` on `.onDisappear`.
    private func refreshLiveSession() {
        model.startRealtimeHR()
        if activeConnection { model.getBattery() }
    }

    /// Honour a one-shot "Return to workout" from the Today indicator card: present the in-exercise screen
    /// for an already-running workout, then clear the flag. The #238 "a workout just started" transition
    /// trigger never fires for a session that is already in flight, so this is the path that re-opens it.
    /// Guarded on a live `activeWorkout` so a stale flag can never present an empty live-workout sheet, and
    /// it sets the SAME `showLiveWorkout` one-shot the manual re-open button uses (no new sheet machinery).
    private func consumeActiveWorkoutRequest() {
        guard router.presentActiveWorkout else { return }
        router.presentActiveWorkout = false
        if model.activeWorkout != nil { showLiveWorkout = true }
    }

    /// A fresh bond/connection landed while the Live tab is up: re-arm the BLE stream (Apple re-sends
    /// startRealtime on a new connection) and refresh battery — WITHOUT taking another ref-count, since
    /// these events can fire several times per appearance against the single `.onDisappear` release.
    private func reconnectLiveSession() {
        guard activeConnection else { return }
        model.rearmRealtimeIfWanted()
        model.getBattery()
    }
}

/// The strap log + export controls, shown in the Test Centre. Wrapped in the liquid frosted card style.
///
/// This observes `LiveState` rather than scoping anything: a published change there invalidates every
/// observer, so what this card controls is the COST of its own re-evaluation, not whether it happens.
struct LiveLogCard: View {
    /// How many trailing lines the card RENDERS. The buffer stays `LiveState.maxLogLines` (5,000) and Copy /
    /// Save / the export still read all of it, so nothing is lost by drawing less.
    ///
    /// #2521: this card used to render the whole buffer in a non-lazy `VStack`, so every appended line built
    /// and diffed up to 5,000 rows while the visible viewport is 200pt, about fifteen lines. A history drain
    /// plus a re-score burst emits hundreds of lines a minute, and the 80%-of-a-core CPU limit is per
    /// process, so that cost landed on the main thread and the app was killed with `cpu_resource_fatal`
    /// while it was not even frontmost.
    private static let renderedTailLines = 200

    @EnvironmentObject private var live: LiveState
    @EnvironmentObject private var model: AppModel
    /// Backgrounded, nothing is on screen to keep current, and a `LiveState` publish still re-evaluates this
    /// body because an `ObservableObject` invalidates every observer on ANY published change, not only the
    /// property a view reads. So what is cut is the COST of that re-evaluation, which is what the CPU limit
    /// measures: roughly fifteen built rows instead of five thousand, and none at all here.
    ///
    /// Not free, to be exact about what remains: the header, the `Divider` and the `NavigationLink` are still
    /// built per line, and `NavigationLink(destination:)` constructs `TestCentreView()` eagerly, which
    /// evaluates its `@State` defaults (three `UserDefaults` reads). Microseconds against the five thousand
    /// `Text` views this removes, but the place to look first if a background cost survives this.
    ///
    /// Gated on `.background` rather than `!= .active` deliberately: `.inactive` is also when iOS takes the
    /// app-switcher snapshot, and blanking the log there would be visible for no benefit. The kill needs
    /// sustained non-frontmost CPU, which is `.background`.
    @Environment(\.scenePhase) private var scenePhase
    @AppStorage(CardAppearancePrefs.opacityKey) private var cardOpacityPercent = CardAppearancePrefs.defaultPercent
    private var cardOpacity: Double { max(0, min(1, Double(cardOpacityPercent) / 100)) }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                Text("STRAP LOG").font(StrandFont.overline).tracking(StrandFont.overlineTracking)
                    .foregroundStyle(StrandPalette.textSecondary)
                Spacer()
                // Export the log so people can attach it to a bug report (issue #17 — macOS users
                // had no way to share it). Copy → clipboard; Save… → a .txt file.
                Button("Copy") { copyStrapLog() }
                    .buttonStyle(.plain).font(StrandFont.mono).foregroundStyle(StrandPalette.accent)
                Button("Save…") { saveStrapLog() }
                    .buttonStyle(.plain).font(StrandFont.mono).foregroundStyle(StrandPalette.accent)
            }
            if scenePhase == .background {
                // Same height so returning to the app does not shift the card's layout.
                Color.clear.frame(height: 200)
            } else {
                logScroller
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(NoopPanelSurface(cornerRadius: 22, surfaceOpacity: cardOpacity))
    }

    /// The tail of the log, lazily.
    ///
    /// The slice comes from `LiveState.renderedTail`, which snapshots the buffer so a lazily-realized row
    /// cannot index a trimmed array. Its indices are ABSOLUTE positions in `live.log`, which is what makes
    /// them usable as identity: BETWEEN trims, appending a line leaves every other row's id alone, so SwiftUI adds one row
    /// and drops one instead of re-identifying the list. A trim still renumbers, because `Array.removeFirst`
    /// shifts every element down, but that is once per `LiveState.trimSlack` lines and now touches 200 ids
    /// rather than rebuilding 5,000 rows.
    ///
    /// The old `id: \.offset` over `Array(live.log.enumerated())` paid on every line instead: a fresh
    /// 5,000-element array allocated per body evaluation, and a non-lazy `VStack` that built every row even
    /// though the 200pt viewport shows about fifteen.
    ///
    /// `scrollTo` still addresses the true last index, which is always inside the tail.
    private var logScroller: some View {
        let tail = LiveState.renderedTail(live.log, tailLines: Self.renderedTailLines)
        return ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 2) {
                    ForEach(tail.indices, id: \.self) { idx in
                        Text(tail[idx]).font(StrandFont.mono)
                            .foregroundStyle(StrandPalette.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .id(idx)
                    }
                }
            }
            #if os(iOS)
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            #endif
            .frame(height: 200)
            // On `logRevision`, not `log.count` (#2547). The revision is monotonic and ticks exactly once per
            // coalesced publish; the count plateaus while the ring trims, so it can stay equal across an
            // append and skip a scroll.
            .onChangeCompat(of: live.logRevision) { _ in
                if let last = live.log.indices.last { proxy.scrollTo(last, anchor: .bottom) }
            }
        }
    }

    // MARK: - Strap-log export (issue #17 — let macOS users share the log for bug reports)

    // The strap-log text builder lives on LiveState (`exportableLogText()`) so the macOS Settings
    // shortcut shares the exact same output (#17 / #507). These stay as thin wrappers.
    private func copyStrapLog() {
        PlatformPasteboard.copy(live.exportableLogText())
    }

    private func saveStrapLog() {
        Task {
            // Settings (#507) and Test Centre fetch these extras before exporting; without them this
            // site wrote a same-named file silently missing the "Strap & data" + funnel sections, so
            // which button someone pressed changed what a triager received.
            let extra = await DebugDataDiagnostics.dynamicLines(repo: model.repo)
            FileExport.exportText(live.exportableLogText(extraHeaderLines: extra),
                                  suggestedName: FileExport.timestampedName("noop-strap-log", ext: "txt"))
        }
    }
}

/// One line per ring link phase, shared by the console centrepiece caption, the above-the-fold callout
/// and the controls row so the three never disagree about what the ring is doing.
enum LiveRingCopy {
    static func status(_ phase: OuraLiveSource.LinkPhase, streaming: Bool) -> String {
        switch phase {
        case .disconnected:   return String(localized: "Ring not connected.")
        case .connecting:     return String(localized: "Connecting to the ring…")
        case .authenticating: return String(localized: "Connected, authenticating…")
        case .authenticated:
            return streaming
                ? String(localized: "Live heart rate is flowing from the ring.")
                : String(localized: "Connected, waiting for live heart rate.")
        }
    }
}

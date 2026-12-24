import SwiftUI
import StrandAnalytics
import StrandDesign
import UniformTypeIdentifiers
import UserNotifications

// Twin of the Android OnboardingScreen.kt: the photos, what to do before connecting, the strap, the person, the
// history and the notices. Each permission is asked for as the page that explains it is left.

struct Onboarding: View {
    enum Page: Int, CaseIterable {
        case welcome, copy, bluetooth, connect, bonded, profile, history, alerts
        /// Lays itself out over the whole height instead of scrolling.
        var fills: Bool { self == .welcome || self == .copy || self == .connect || self == .bonded }
        var action: String? {
            switch self {
            case .welcome, .copy, .connect: return nil
            case .bonded, .alerts: return "tuup_enter"
            case .profile: return "onboarding_cta_save_continue"
            case .bluetooth, .history: return "onboarding_cta_continue"
            }
        }
    }

    @State var page: Page = .welcome
    let onFinished: () -> Void
    @EnvironmentObject private var model: AppModel

    var body: some View {
        ZStack {
            Palette.surfaceBase.ignoresSafeArea()
            if page == .welcome {
                IntroPhotos { advance() }
            } else {
                VStack(spacing: 0) {
                    ZStack {
                        if !page.fills || page == .copy { StepDots(index: page.rawValue, count: Page.allCases.count) }
                        if page != .bonded { TupBack { back() }.frame(maxWidth: .infinity, alignment: .leading) }
                    }.frame(height: 44)
                    if page.fills { content.frame(maxWidth: .infinity, maxHeight: .infinity) } else {
                        ScrollView { content.padding(.top, 20).padding(.bottom, 18) }.scrollIndicators(.hidden).id(page)
                    }
                    if let action = page.action { PrimaryPill(T(action)) { advance() }.padding(.top, TM.gap) }
                }.padding(.horizontal, TM.screenPadding).padding(.top, 8).padding(.bottom, 16)
            }
        }
        .background(BondWatch { if page == .connect { go(.bonded) } })
    }

    @ViewBuilder private var content: some View {
        switch page {
        case .welcome: EmptyView()
        case .copy: CopyStep(onNext: advance)
        case .bluetooth: BeforePage()
        case .connect: ConnectPage(onNext: advance)
        case .bonded: BondedPage()
        case .profile: YouPage()
        case .history: HistoryPage()
        case .alerts: AlertsStep()
        }
    }

    private func go(_ to: Page) { withAnimation(poseStill ? nil : .easeInOut(duration: 0.25)) { page = to } }

    private func advance() {
        switch page {
        // Without a strap there is nothing to celebrate: straight to the person.
        case .connect: go(model.live.bonded ? .bonded : .profile)
        case .alerts:
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in
                Task { @MainActor in onFinished() }
            }
        default: go(Page(rawValue: page.rawValue + 1) ?? page)
        }
    }

    private func back() {
        var to = page.rawValue - 1
        if to == Page.bonded.rawValue && !model.live.bonded { to -= 1 }
        if let p = Page(rawValue: to) { go(p) }
    }
}

/// Watches for the strap on its own, so the whole flow is not redrawn at every heartbeat.
private struct BondWatch: View {
    let onBonded: () -> Void
    @EnvironmentObject private var live: LiveState
    var body: some View { Color.clear.onChange(of: live.bonded) { _, on in if on { onBonded() } } }
}

private struct StepDots: View {
    let index: Int
    let count: Int
    var body: some View {
        HStack(spacing: 6) {
            ForEach(0..<count, id: \.self) { i in
                Capsule().fill(i <= index ? Palette.accent : Palette.surfaceInset).frame(width: i == index ? 18 : 6, height: 6)
            }
        }.accessibilityHidden(true)
    }
}

private struct StepShell<Content: View>: View {
    let title: String
    var why: String?
    @ViewBuilder let content: () -> Content
    var body: some View {
        VStack(spacing: 20) {
            VStack(spacing: 8) {
                Text(title).nt(.title1)
                if let why { Text(why).nt(.body, Palette.textSecondary) }
            }.multilineTextAlignment(.center)
            content()
        }.frame(maxWidth: .infinity)
    }
}

private struct PrepRow: View {
    let icon: String
    let tint: Color
    let text: String
    init(_ icon: String, _ tint: Color, _ text: String) { self.icon = icon; self.tint = tint; self.text = text }
    var body: some View {
        HStack(spacing: 13) {
            TileIcon(icon, tint, 34)
            Text(text).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

// MARK: - Before connecting

/// What the app can and cannot measure stays one tap away.
private struct BeforePage: View {
    @State private var open = false
    var body: some View {
        StepShell(title: T("tuup_before_connecting")) {
            StrapPicture().containerRelativeFrame(.horizontal) { w, _ in w * 0.62 }
            TCard {
                VStack(spacing: 16) {
                    PrepRow("TupStrap", Palette.chargeColor, T("tuup_prep_wear"))
                    PrepRow("Bluetooth", Palette.restColor, T("tuup_prep_bluetooth"))
                    PrepRow("Sensors", Palette.statusWarning, T("tuup_prep_other_app"))
                    PrepRow("Lock", Palette.chargeColor, T("tuup_prep_private"))
                }
            }
            Button { open = true } label: {
                Text(T("l10n_onboarding_screen_what_to_expect_ed98f851")).nt(.subhead, Palette.textSecondary)
                    .padding(.horizontal, 16).frame(minHeight: 44).contentShape(Rectangle())
            }.buttonStyle(.plain)
        }
        .sheet(isPresented: $open) {
            ScrollView {
                VStack(spacing: TM.gap) { ForEach(AppChangelog.expectations) { Expected(item: $0) } }
                    .padding(.horizontal, TM.screenPadding).padding(.vertical, 32)
            }
            .presentationDragIndicator(.visible).presentationBackground(Palette.surfaceBase).presentationCornerRadius(28)
        }
    }
}

private struct Expected: View {
    let item: AppChangelog.Expectation
    var body: some View {
        TCard(padding: 14) {
            HStack(alignment: .top, spacing: 14) {
                Image(systemName: item.icon).font(.system(size: 18)).foregroundStyle(Palette.accent).frame(width: 22)
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.title).nt(.headline)
                    Text(item.body).nt(.subhead, Palette.textSecondary)
                }
            }
        }
    }
}

// MARK: - The strap

private struct ConnectPage: View {
    let onNext: () -> Void
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @AppStorage("selectedWhoopModel") private var modelRaw = WhoopModel.whoop4.rawValue
    @State private var scanning = false
    @State private var turn = 0
    private var chosen: WhoopModel { WhoopModel(rawValue: modelRaw) ?? .whoop4 }

    private func search() { scanning = true; turn += 1; model.scan(model: chosen) }
    private func stop() { scanning = false; model.disconnect() }

    private var state: String {
        if live.encryptedBond { return T("onboarding_state_bonded_streaming") }
        if live.bonded { return T("onboarding_state_live_hr_unpaired") }
        if live.connected { return T("tuup_found") }
        return T(scanning ? "onboarding_state_searching" : "onboarding_state_ready_scan")
    }

    var body: some View {
        let busy = scanning || live.connected, found = live.connected || live.bonded
        VStack(spacing: 0) {
            StrapFinder(searching: busy, found: found).frame(maxHeight: .infinity)
            Text(T(live.connected ? "tuup_connecting" : "tuup_bring_strap")).nt(.title1).multilineTextAlignment(.center).padding(.bottom, 18)
            TCard {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 13) {
                        TileIcon("TupStrap", Palette.chargeColor, 42)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(chosen.displayName).nt(.headline)
                            Text(state).nt(.subhead, found ? Palette.chargeColor : Palette.textSecondary)
                        }
                    }
                    if !live.bonded {
                        TupSegments(WhoopModel.allCases, chosen, label: { $0.displayName }) { new in
                            modelRaw = new.rawValue
                            model.disconnect()
                            search()
                        }
                    }
                    if live.bonded { PrimaryPill(T("onboarding_cta_continue"), action: onNext) } else if busy {
                        PrimaryPill(T("l10n_onboarding_screen_stop_9e253470"), fill: Palette.surfaceInset, ink: Palette.textPrimary, action: stop)
                    } else { PrimaryPill(T("tuup_connect"), action: search) }
                }
            }
            // A strap is not required: history can be imported and a strap paired later.
            if !live.bonded {
                Button(action: onNext) {
                    Text(T("tuup_without_strap")).nt(.subhead, Palette.textSecondary).padding(.horizontal, 16).frame(minHeight: 44).contentShape(Rectangle())
                }.buttonStyle(.plain).padding(.top, 6)
            }
        }
        .onAppear { if !live.bonded && !live.connected && !scanning { search() } }
        // A search that has found nothing after a while says so, by offering to start again.
        .task(id: turn) {
            guard turn > 0 else { return }
            try? await Task.sleep(for: .seconds(45))
            if !Task.isCancelled && !live.connected { scanning = false }
        }
    }
}

private struct BondedPage: View {
    @EnvironmentObject private var live: LiveState
    var body: some View {
        VStack(spacing: 0) {
            StrapConnected().frame(maxHeight: .infinity)
            Text(T("tuup_connected")).nt(.title1).padding(.bottom, 18)
            TCard {
                HStack {
                    Text(T("tuup_now")).nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                    ValueUnit(live.heartRate.map { "\($0)" } ?? "\u{2013}", "bpm", 26)
                }
                PulseTrace(bpm: live.heartRate, color: Palette.metricRose, height: 62).padding(.top, 10)
            }.padding(.bottom, 8)
        }
    }
}

// MARK: - The person

private struct YouPage: View {
    @EnvironmentObject private var profile: ProfileStore
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric
    @AppStorage(UnitPrefs.distanceSystemKey) private var distanceRaw = ""
    private static let ages = Array(13...100)
    private static let weights = Array(stride(from: 30.0, through: 250.0, by: 0.5))
    private static let heights = Array(120...230)

    private func nearest(_ all: [Double], _ v: Double) -> Int { all.indices.min { abs(all[$0] - v) < abs(all[$1] - v) } ?? 0 }

    var body: some View {
        StepShell(title: T("tuup_about_you"), why: T("tuup_about_you_why")) {
            TCard(padding: 18) {
                VStack(alignment: .leading, spacing: 14) {
                    WheelField(name: T("l10n_onboarding_screen_age_ff9f1ff3"), value: "\(profile.age)", unit: T("onboarding_years"),
                               options: Self.ages.map(String.init), index: Self.ages.firstIndex(of: profile.age) ?? 0) {
                        profile.dateOfBirth = ProfileStore.dateOfBirth(forAge: Self.ages[$0])
                    }
                    line
                    choice(T("onboarding_sex")) {
                        TupSegments(["male", "female", "nonbinary"], profile.sex, label: { T($0 == "male" ? "onboarding_male" : $0 == "female" ? "onboarding_female" : "onboarding_other") }) { profile.sex = $0 }
                    }
                    line
                    choice(T("units_body_measurements")) {
                        TupSegments([UnitSystem.metric, .imperial], system, label: { T($0 == .metric ? "onboarding_metric" : "onboarding_imperial") }) { system = $0 }
                    }
                    line
                    choice(T("units_exercise_distance_pace")) {
                        TupSegments([UnitSystem.metric, .imperial], UnitSystem(rawValue: distanceRaw) ?? system, label: { T($0 == .metric ? "units_kilometres" : "units_miles") }) { distanceRaw = $0.rawValue }
                    }
                    line
                    WheelField(name: T("l10n_onboarding_screen_weight_69c0b815"), value: UnitFormatter.massFromKilograms(profile.weightKg, system: system),
                               options: Self.weights.map { UnitFormatter.massFromKilograms($0, system: system) }, index: nearest(Self.weights, profile.weightKg)) {
                        profile.weightKg = Self.weights[$0]
                    }
                    line
                    WheelField(name: T("l10n_onboarding_screen_height_3f608b49"), value: UnitFormatter.heightFromCentimeters(profile.heightCm, system: system),
                               options: Self.heights.map { UnitFormatter.heightFromCentimeters(Double($0), system: system) },
                               index: nearest(Self.heights.map(Double.init), profile.heightCm)) {
                        profile.heightCm = Double(Self.heights[$0])
                    }
                }
            }
            HStack(spacing: 8) {
                TIcon("FavoriteBorder", 17, Palette.accent)
                Text(T("l10n_onboarding_screen_estimated_max_heart_rate_profile_hrmax_06356290", "\(profile.hrMax)")).nt(.footnote, Palette.textTertiary)
            }
        }
    }
    private var line: some View { Rectangle().fill(Palette.hairline).frame(height: 1) }
    private func choice<C: View>(_ name: String, @ViewBuilder _ control: () -> C) -> some View {
        VStack(alignment: .leading, spacing: 8) { Text(name).nt(.overline, Palette.textTertiary); control() }
    }
}

/// A value that opens a wheel to choose another.
private struct WheelField: View {
    let name: String
    let value: String
    var unit: String?
    let options: [String]
    let index: Int
    let onPick: (Int) -> Void
    @State private var open = false
    @State private var chosen = 0
    var body: some View {
        Button { chosen = index; open = true } label: {
            HStack(spacing: 8) {
                Text(name).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
                Text(value).nt(.bodyNumber)
                if let unit { Text(unit).nt(.caption, Palette.textTertiary) }
                TIcon("KeyboardArrowDown", 18, Palette.textTertiary)
            }.frame(minHeight: 44).contentShape(Rectangle())
        }.buttonStyle(.plain)
        .sheet(isPresented: $open) {
            VStack(spacing: 12) {
                Text(name).nt(.headline)
                Picker(name, selection: $chosen) { ForEach(options.indices, id: \.self) { Text(options[$0]).tag($0) } }.pickerStyle(.wheel).labelsHidden()
                PrimaryPill(T("l10n_steps_calibration_screen_done_e9b450d1")) { onPick(chosen); open = false }
            }.padding(20).presentationDetents([.height(340)]).presentationDragIndicator(.visible).presentationBackground(Palette.surfaceOverlay).presentationCornerRadius(28)
        }
    }
}

// MARK: - What was measured before

private struct HistoryPage: View {
    @EnvironmentObject private var model: AppModel
    @State private var picking = false
    @State private var apple = false

    private var words: (text: String, bad: Bool)? {
        if model.hasActiveImport { return (T("onboarding_importing"), false) }
        let kind: DataSourceImportKind = apple ? .appleHealth : .whoop
        return (apple ? model.appleHealthImportSummary : model.whoopImportSummary).map { ($0, model.importFailed(kind)) }
    }

    var body: some View {
        StepShell(title: T("tuup_history"), why: T("tuup_history_why")) {
            TCard {
                VStack(spacing: 10) {
                    TButton(T("l10n_onboarding_screen_import_whoop_export_zip_16f4176b"), "FileUpload") { apple = false; picking = true }
                    // Either button takes either file.
                    TButton(T("tuup_nh_button"), "FileUpload") { apple = false; picking = true }
                    TButton(T("l10n_onboarding_screen_import_apple_health_export_077b5624"), "FavoriteBorder") { apple = true; picking = true }
                }.disabled(model.hasActiveImport)
            }
            if let words { Text(words.text).nt(.footnote, words.bad ? Palette.statusWarning : Palette.textSecondary).multilineTextAlignment(.center) }
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: apple ? [.zip, .xml] : NoopImport.fileTypes) { result in
            guard case .success(let url) = result else { return }
            if apple { model.importAppleHealth(url: url) } else { model.importWhoop(url: url) }
        }
    }
}

// MARK: - Notices

private struct AlertsStep: View {
    var body: some View {
        StepShell(title: T("tuup_alerts_title")) {
            TIcon("Notifications", 39, Palette.statusWarning).frame(width: 92, height: 92)
                .background(Circle().fill(Palette.statusWarning.opacity(0.13))).overlay(Circle().strokeBorder(Palette.statusWarning.opacity(0.28)))
            TCard {
                VStack(spacing: 16) {
                    PrepRow("CheckCircle", Palette.chargeColor, T("tuup_alerts_what"))
                    PrepRow("Notifications", Palette.statusWarning, T("tuup_alerts_permission"))
                }
            }
        }
    }
}

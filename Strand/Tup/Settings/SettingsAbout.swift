import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// About the app, help, and what only the curious need. Twin of the Android file SettingsAbout.kt.

struct AboutPage: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @EnvironmentObject private var updates: UpdateStore
    @Environment(\.tupOpen) private var open
    @State private var reading: Reading?
    @State private var sending = false
    @State private var again = false
    @State private var started = false
    private enum Reading: Int, Identifiable { case news, inbox, scores, how; var id: Int { rawValue } }

    var body: some View {
        SetCard {
            VStack(spacing: 6) {
                AppIconImage(icon: AppIcon.current, size: 72)
                Text("Tup").nt(.title1)
                Note(T("tuup_aj_ab_version", UpdateWatch.installedVersion))
            }.frame(maxWidth: .infinity).padding(.vertical, 6)
        }
        SetGroup(nil, [
            SetRow(T("tuup_aj_ab_news"), onTap: { reading = .news }).row,
            SetRow(T("tuup_aj_ab_inbox"), value: updates.unreadCount > 0 ? T("tuup_aj_ab_unread", "\(updates.unreadCount)") : nil, valueColor: Palette.chargeColor, onTap: { reading = .inbox }).row,
            SetRow(T("tuup_aj_ab_scores"), onTap: { reading = .scores }).row,
            SetRow(T("tuup_aj_ab_how"), T("tuup_aj_ab_how_n"), onTap: { reading = .how }).row,
            SetRow(T("tuup_aj_ab_straps"), T("tuup_aj_ab_straps_n"), onTap: { open(.old(.noopLimitations)) }).row,
            SetRow(SettingsPage.credits.title, onTap: { open(.settings(.credits)) }).row,
        ])
        .sheet(item: $reading) { page in
            switch page {
            case .news: WhatsNewView(onClose: { reading = nil })
            case .inbox: UpdatesInboxView(onClose: { reading = nil })
            case .scores: ScoringGuideView(onClose: { reading = nil })
            case .how: HowNoopWorksView(onClose: { reading = nil })
            }
        }
        SetGroup(T("tuup_aj_ab_wrong"), [
            SetRow(T("tuup_aj_ab_log"), T("tuup_aj_ab_log_n"), value: sending ? "\u{2026}" : nil, onTap: { send() }).row,
            SetRow(T("tuup_aj_ab_again"), T("tuup_aj_ab_again_n"), onTap: { again = true }).row,
        ])
        .alert(T("tuup_aj_ab_again"), isPresented: $again) {
            Button(T("tuup_aj_ab_again_ok")) { startAgain() }
            Button(T("tuup_aj_cancel"), role: .cancel) {}
        } message: { Text(T("tuup_aj_ab_again_ask")) }
        SetNote(T("tuup_aj_ab_medical"))
            .alert(T("tuup_aj_ab_again_done"), isPresented: $started) { Button("OK") {} }
    }

    private func send() {
        guard !sending else { return }
        sending = true
        Task { @MainActor in
            let extra = await DebugDataDiagnostics.dynamicLines(repo: model.repo)
            FileExport.exportText(live.exportableLogText(extraHeaderLines: extra), suggestedName: FileExport.timestampedName("tup-strap-log", ext: "txt"))
            sending = false
        }
    }
    private func startAgain() {
        Baselines.recalibrateRecoveryBaselines()
        Task { @MainActor in
            await model.intelligence.analyzeRecent()
            await model.repo.refresh()
        }
        started = true
    }
}

struct CreditsPage: View {
    private func protocolBy(_ name: String, _ what: String) -> some View {
        HStack(spacing: 8) {
            Text("\u{203a}").nt(.headline, Palette.accent)
            Text(name).nt(.captionNumber)
            Text(what).nt(.footnote, Palette.textTertiary)
        }.accessibilityElement(children: .combine)
    }
    var body: some View {
        SetCard {
            Text(T("tuup_credits_title")).nt(.headline)
            ForEach([
                T("tuup_credits_body"), "Required Notice: Copyright 2026 NoopApp", "PolyForm Noncommercial 1.0.0 \u{b7} polyformproject.org/licenses/noncommercial/1.0.0",
                "Exercise data by RepDB (repdb.co)", "Body drawing \u{b7} Copyright (c) 2022 ELABBASSI Hicham \u{b7} MIT License", "Figtree \u{b7} SIL Open Font License 1.1", T("tuup_not_whoop"),
            ], id: \.self) { Text($0).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true) }
            protocolBy("my-whoop", "WHOOP 4.0 protocol")
            protocolBy("goose", "WHOOP 5.0 protocol")
        }
    }
}

// MARK: - Advanced

struct AdvancedPage: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.tupOpen) private var open
    @AppStorage(UnitPrefs.effortScaleKey) private var scale = EffortScale.whoop
    @AppStorage(UnitPrefs.hrvWindowKey) private var window = HrvWindow.whole
    @AppStorage(DayCycleMode.storageKey) private var day = DayCycleMode.sleepOnset
    @State private var exporting = false
    @State private var failed: String?

    /// Nights already scored are scored again.
    private func again() {
        Task { @MainActor in
            await model.intelligence.analyzeRecent()
            await model.repo.refresh()
        }
    }
    var body: some View {
        SetNote(T("tuup_aj_ad_note"))
        SetGroup(T("tuup_aj_ad_collect"), [
            PrefSwitch(T("tuup_aj_ad_find"), T("tuup_aj_ad_find_n"), PuffinExperiment.autoDetectWorkoutsKey, true).row,
            PrefSwitch(T("tuup_aj_ad_naps"), T("tuup_aj_ad_naps_n"), DayEdits.napsKey, true).row,
            PrefSwitch(T("tuup_aj_ad_screen"), nil, "workoutKeepScreenOn", false).row,
            PrefSwitch(T("ios_sync_screen"), T("ios_sync_screen_n"), ScreenIdle.strapSyncKeepAwakeKey, false).row,
        ])
        SetGroup(T("tuup_aj_ad_math"), [
            SetChoice(T("tuup_aj_ad_scale"), nil, [EffortScale.whoop, .hundred], scale, label: { T($0 == .whoop ? "tuup_aj_ad_21" : "tuup_aj_ad_100") }) { scale = $0 }.row,
            SetChoice(T("tuup_aj_ad_hrv"), T("tuup_aj_ad_hrv_n"), [HrvWindow.whole, .deep], window, label: { T($0 == .whole ? "tuup_aj_ad_night" : "tuup_aj_ad_deep") }) { window = $0; again() }.row,
            SetChoice(T("tuup_aj_ad_day"), nil, [DayCycleMode.midnight, .sleepOnset], day, label: { T($0 == .midnight ? "tuup_aj_ad_midnight" : "tuup_aj_ad_asleep") }) { day = $0; again() }.row,
        ])
        SetGroup(T("ios_live_title"), [
            PrefSwitch(T("ios_live_heart"), T("ios_live_heart_n"), UnitPrefs.liveActivityKey, true).row,
            PrefSwitch(T("ios_live_sync"), nil, UnitPrefs.syncLiveActivityKey, true).row,
            PrefSwitch(T("ios_live_gym"), nil, UnitPrefs.liftLiveActivityKey, true).row,
        ])
        SetGroup(T("tuup_aj_ad_tech"), [
            SetRow(SettingsPage.experiments.title, T("tuup_aj_ad_exp_n"), onTap: { open(.settings(.experiments)) }).row,
            SetRow(T("tuup_aj_ad_tests"), T("tuup_aj_ad_tests_n"), onTap: { open(.old(.testCentre)) }).row,
            SetRow(T("tuup_aj_ad_raw"), T("tuup_aj_ad_raw_n"), value: exporting ? "\u{2026}" : nil, onTap: { exportRaw() }).row,
            SetRow(T("ios_automations"), T("ios_automations_n"), onTap: { open(.old(.automations)) }).row,
            SetRow(T("ios_saving"), T("ios_saving_n"), onTap: { open(.old(.powerSaving)) }).row,
            SetRow(T("ios_all_settings"), T("ios_all_settings_n"), onTap: { open(.old(.settings)) }).row,
        ])
        .alert(T("tuup_aj_ad_raw"), isPresented: Binding(get: { failed != nil }, set: { if !$0 { failed = nil } }), presenting: failed) { _ in Button("OK") {} } message: { Text($0) }
    }

    private func exportRaw() {
        guard !exporting else { return }
        exporting = true
        // The strap in use, which may have been paired again since the first one.
        let strap = model.repo.deviceId
        Task { @MainActor in
            defer { exporting = false }
            guard let store = await model.repo.storeHandle() else { return }
            do { FileExport.exportFile(at: try await store.exportRawCSV(deviceId: strap, since: Date().timeIntervalSince1970 - 86_400)) }
            catch { failed = error.localizedDescription }
        }
    }
}

struct ExperimentsPage: View {
    @EnvironmentObject private var model: AppModel
    private func again(_ on: Bool) { Task { @MainActor in await model.intelligence.analyzeRecent(); await model.repo.refresh() } }
    var body: some View {
        SetNote(T("tuup_aj_ex_note"))
        SetGroup(nil, [
            PrefSwitch(T("tuup_aj_ex_live"), T("tuup_aj_ex_live_n"), LiveSessionPrefs.betaKey, false).row,
            PrefSwitch(T("tuup_aj_ex_curve"), T("tuup_aj_ex_curve_n"), PuffinExperiment.banisterEffortKey, true, onChange: again).row,
            PrefSwitch(T("tuup_aj_ex_stages"), T("tuup_aj_ex_stages_n"), PuffinExperiment.experimentalSleepV2Key, true).row,
            PrefSwitch(T("tuup_aj_ex_wake"), T("tuup_aj_ex_wake_n"), PuffinExperiment.motionAwareWakeKey, false).row,
            PrefSwitch(T("tuup_aj_ex_stress"), T("tuup_aj_ex_stress_n"), PuffinExperiment.stressPersonalBaselineKey, false).row,
            PrefSwitch(T("tuup_aj_ex_oxygen"), T("tuup_aj_ex_oxygen_n"), PuffinExperiment.spo2CandidateDisplayKey, false, onChange: again).row,
            PrefSwitch(T("tuup_aj_ex_rhythm"), T("tuup_aj_ex_rhythm_n"), RhythmConsent.enabledKey, false).row,
            PrefSwitch(T("tuup_aj_ex_water"), T("tuup_aj_ex_water_n"), HydrationStore.enabledKey, false).row,
        ])
    }
}

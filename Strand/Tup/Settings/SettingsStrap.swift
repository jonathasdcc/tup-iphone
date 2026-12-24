import PhotosUI
import StrandAnalytics
import StrandDesign
import SwiftUI

// The strap, and the person wearing it. Twin of the Android file SettingsStrap.kt.

struct StrapPage: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @Environment(\.tupOpen) private var open
    @AppStorage(PuffinExperiment.powerSavingKey) private var saving = false
    @AppStorage(PuffinExperiment.broadcastHrKey) private var sending = false
    @State private var naming = false
    @State private var name = ""

    private var left: String? {
        guard live.connected, live.charging != true, !live.batterySamples.isEmpty,
              let hours = BatteryEstimator.estimate(samples: live.batterySamples, ratedHours: live.batteryRatedHours)?.hoursRemaining, hours.isFinite, hours > 0 else { return nil }
        return hours < 48 ? T("ios_strap_hours", "\(whole(hours))") : T("ios_strap_days", "\(whole(hours / 24))")
    }

    var body: some View {
        let charging = live.connected && live.charging == true
        let pct = live.connected ? live.batteryPct : nil
        SetCard {
            StrapPicture(charging: charging).frame(width: 204).frame(maxWidth: .infinity)
            HStack {
                Text(live.whoop5Variant != nil ? "WHOOP 5.0" : "WHOOP 4.0").nt(.headline).frame(maxWidth: .infinity, alignment: .leading)
                Note(strapState(live), live.connected ? Palette.chargeColor : Palette.textSecondary)
            }
            if let pct {
                HStack(spacing: 12) {
                    BatteryCapsule(percent: pct, charging: charging)
                    Text("\(whole(pct))%").nt(.number(20))
                }
                if let left { Note(left) }
            }
            HStack(spacing: 10) {
                TButton(main: T(live.connected ? "tuup_aj_s_rescan" : "tuup_aj_s_connect")) { model.scan() }
                TButton(T("tuup_aj_s_disconnect"), nil, Palette.textPrimary) { model.disconnect() }.disabled(!live.connected && !live.bonded)
            }
        }
        StrapNow()
        SetGroup(nil, [
            live.whoop5Variant != nil ? nil : SetRow(T("tuup_aj_s_name"), live.bonded ? nil : T("tuup_aj_s_name_off"), value: live.advertisingName, onTap: live.bonded ? { name = live.advertisingName ?? ""; naming = true } : nil).row,
            SetRow(T("tuup_aj_s_swap"), onTap: { open(.old(.devices)) }).row,
            SetSwitch(T("tuup_aj_s_send"), T(sending ? "tuup_aj_s_send_wait" : "ios_aj_s_send_n"), on: sending) { sending = $0; model.ble.setBroadcastHr($0) }.row,
        ])
        SetGroup(nil, [SetRow(T("tuup_aj_s_power"), T("tuup_aj_s_power_n"), value: T(saving ? "tuup_aj_s_saving" : "tuup_aj_s_not_saving"), onTap: { open(.saving) }).row])
        .alert(T("tuup_aj_s_name"), isPresented: $naming) {
            TextField(T("tuup_aj_s_name_ph"), text: $name)
            Button(T("tuup_aj_cancel"), role: .cancel) {}
            Button(T("tuup_aj_s_save")) { let n = String(name.trimmingCharacters(in: .whitespaces).prefix(24)); if !n.isEmpty { model.ble.renameStrap(n) } }
        } message: { Text(live.renameStatus ?? "") }
    }
}

/// What the strap is doing and what can be asked of it now; without a link, which model to look for and why it may not answer.
private struct StrapNow: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var live: LiveState
    @AppStorage("selectedWhoopModel") private var chosen = WhoopModel.whoop4.rawValue
    var body: some View {
        let linked = live.connected && live.bonded
        let ready = live.bonded && live.historyReady && !live.backfilling
        let chunks = live.backfilling && live.syncChunksThisSession > 0 ? " \u{00B7} \(live.syncChunksThisSession)" : ""
        SetGroup(nil, [
            SetRow(T("tuup_sync"), live.lastSyncedAt.map { agoLabel($0) } ?? T("tuup_never"), value: T(live.backfilling ? "tuup_syncing_now" : "tuup_sync_now") + chunks,
                   valueColor: ready ? Palette.accent : Palette.textTertiary, chevron: false, onTap: ready ? { model.ble.syncNow() } : nil).row,
            SetRow(T("tuup_live_buzz"), value: T("tuup_buzz"), valueColor: live.bonded ? Palette.accent : Palette.textTertiary, chevron: false,
                   onTap: live.bonded ? { model.buzzStrapOnce() } : nil).row,
            linked ? SetRow(T("tuup_worn"), value: T((live.ouraWearState.map { $0 == .worn } ?? live.worn) ? "tuup_yes" : "tuup_no")).row : nil,
        ])
        if !linked {
            let selection = WhoopModel(rawValue: chosen) ?? .whoop4
            TupSegments(WhoopModel.allCases, selection, label: { $0.displayName }) { picked in
                guard picked.rawValue != chosen else { return }
                chosen = picked.rawValue
                model.prepareStrapSwitch()   // the next search must not cling to the strap left behind
            }
            if selection == .whoop5mg { SetNote(T("l10n_live_screen_whoop_5_0_mg_pairs_with_b93143f2")) }
            ConnectionHelp { model.scan(model: selection) }
        }
    }
}

// MARK: - Less and more

/// A figure with less and more beside it.
struct StepperField: View {
    let value: String
    var unit: String?
    var name = ""
    var enabled = true
    let less: () -> Void
    let more: () -> Void
    private func button(_ sign: String, _ label: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(sign).nt(NT.body.bold()).frame(width: 30, height: 30)
                .background(RoundedRectangle(cornerRadius: 8).fill(Palette.surfaceInset)).overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(Palette.hairline))
                .padding(.vertical, 7).contentShape(Rectangle())
        }.buttonStyle(.plain).buttonRepeatBehavior(.enabled).accessibilityLabel("\(name), \(label)")
    }
    var body: some View {
        HStack(spacing: 8) {
            Text(value).nt(.bodyNumber).frame(minWidth: 44, alignment: .leading)
            if let unit { Text(unit).nt(.caption, Palette.textTertiary) }
            button("\u{2212}", T("ios_less"), less)
            button("+", T("ios_more"), more)
        }.fixedSize().opacity(enabled ? 1 : Palette.disabledOpacity).disabled(!enabled)
    }
}

func setStep(_ title: String, _ sub: String? = nil, _ value: String, _ unit: String? = nil, enabled: Bool = true, less: @escaping () -> Void, more: @escaping () -> Void) -> some View {
    SetRow(title, sub, trailing: { StepperField(value: value, unit: unit, name: title, enabled: enabled, less: less, more: more) })
}

// MARK: - The person

struct ProfilePage: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @Environment(\.tupOpen) private var open
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric
    @AppStorage(AppModel.cycleAwarenessKey) private var tracking = false
    @AppStorage(AppModel.cycleAwarenessHiddenKey) private var hidden = false
    @State private var picked: PhotosPickerItem?
    @State private var steps = false
    @State private var streak = StreakCalculator.Streaks(current: 0, longest: 0)

    private var imperial: Bool { system == .imperial }
    private func age(_ way: Int) {
        let next = min(max(profile.age + way, 10), 100)
        profile.dateOfBirth = Calendar.current.date(byAdding: .year, value: profile.age - next, to: profile.dateOfBirth) ?? profile.dateOfBirth
    }
    private func weight(_ way: Double) {
        let kg = imperial ? (UnitFormatter.kgToPounds(profile.weightKg).rounded() + way) / UnitFormatter.poundsPerKilogram : profile.weightKg + way * 0.5
        profile.weightKg = min(max(kg, 25), 300)
    }
    private func height(_ way: Double) {
        let cm = imperial ? (UnitFormatter.cmToInches(profile.heightCm).rounded() + way) * UnitFormatter.centimetersPerInch : profile.heightCm + way
        profile.heightCm = min(max(cm, 100), 250)
    }
    /// The first tap up starts from an ordinary waist; under the least, it is not set again.
    private func waist(_ way: Double) {
        let now = profile.waistCm
        if now <= 0 { if way > 0 { profile.waistCm = imperial ? 32 * UnitFormatter.centimetersPerInch : 80 }; return }
        let cm = imperial ? (UnitFormatter.cmToInches(now).rounded() + way) * UnitFormatter.centimetersPerInch : now + way
        profile.waistCm = cm < 40 ? 0 : min(cm, 200)
    }
    private func top(_ way: Int) { profile.hrMaxOverride = min(max(profile.hrMax + way, 100), 230) }

    var body: some View {
        photo
        let sexes = ["male", "female", "nonbinary"]
        let lb = UnitFormatter.kgToPounds(profile.weightKg)
        let inches = whole(UnitFormatter.cmToInches(profile.heightCm))
        SetGroup(nil, [
            setStep(T("tuup_aj_p_age"), nil, "\(profile.age)", less: { age(-1) }, more: { age(1) }).row,
            SetChoice(T("tuup_aj_p_sex"), T("tuup_aj_p_sex_n"), sexes, sexes.contains(profile.sex) ? profile.sex : sexes[0],
                      label: { T($0 == "male" ? "tuup_aj_p_male" : $0 == "female" ? "tuup_aj_p_female" : "tuup_aj_p_other") }) { profile.sex = $0 }.row,
            setStep(T("tuup_aj_p_weight"), nil, imperial ? "\(whole(lb))" : oneDecimal(profile.weightKg), imperial ? "lb" : "kg", less: { weight(-1) }, more: { weight(1) }).row,
            setStep(T("tuup_aj_p_height"), nil, imperial ? "\(inches / 12)\u{2032} \(inches % 12)\u{2033}" : "\(whole(profile.heightCm))", imperial ? nil : "cm", less: { height(-1) }, more: { height(1) }).row,
        ])
        exact
        if tracking || ProfileStore.cycleAwarenessApplies(sex: profile.sex) {
            SetGroup(nil, [SetRow(SettingsPage.cycle.title, T("tuup_aj_p_cycle_n"), value: T(tracking && !hidden ? "tuup_on" : "tuup_off"), onTap: { open(.settings(.cycle)) }).row])
        }
        SetGroup(nil, [SetRow(T("tuup_aj_p_streak"), T("tuup_aj_p_streak_best", "\(streak.longest)"), value: "\(streak.current)", icon: "TupFlame", tint: Palette.effortColor).row])
            .task { streak = Self.streaks(repo) }
            .sheet(isPresented: $steps) { StepsCalibrationSheet(repo: repo, onClose: { steps = false }) }
    }

    @MainActor private static func streaks(_ repo: Repository) -> StreakCalculator.Streaks {
        let days = repo.days
        return StreakCalculator.streaks(dayKeys: days.map(\.day), qualified: days.map { $0.recovery != nil || $0.avgHrv != nil }, today: Repository.logicalDayKey(Date()))
    }

    private var photo: some View {
        SetCard {
            HStack(spacing: 14) {
                ZStack {
                    Circle().fill(Palette.surfaceInset)
                    if let data = profile.avatarImageData, let image = UIImage(data: data) { Image(uiImage: image).resizable().scaledToFill() } else { TIcon("Person", 34, Palette.textSecondary) }
                }.frame(width: 60, height: 60).clipShape(Circle())
                VStack(alignment: .leading, spacing: 0) {
                    Text(T("tuup_aj_p_photo")).nt(.body)
                    Text(T("ios_aj_p_photo_n")).nt(.footnote, Palette.textSecondary)
                }.frame(maxWidth: .infinity, alignment: .leading)
                PhotosPicker(selection: $picked, matching: .images) { PillLabel(T(profile.hasAvatar ? "tuup_aj_p_photo_change" : "tuup_aj_p_photo_pick")) }.buttonStyle(TupPress())
            }
            if profile.hasAvatar {
                Button { profile.clearAvatar() } label: { Text(T("tuup_aj_p_photo_drop")).nt(.subhead, Palette.textSecondary).padding(.vertical, 6).contentShape(Rectangle()) }.buttonStyle(.plain)
            }
        }
        .onChange(of: picked) { _, item in
            guard let item else { return }
            Task { @MainActor in
                if let data = try? await item.loadTransferable(type: Data.self) { profile.setAvatar(data) }
                picked = nil
            }
        }
    }

    private var exact: some View {
        let waistNow = profile.waistCm
        let own = profile.hrMaxOverride > 0
        let auto = whole(208 - 0.7 * Double(profile.age))
        return SetGroup(T("tuup_aj_p_exact"), [
            setStep(T("tuup_aj_p_waist"), T("tuup_aj_p_waist_n"), waistNow <= 0 ? "\u{2013}" : "\(whole(imperial ? UnitFormatter.cmToInches(waistNow) : waistNow))",
                    waistNow <= 0 ? nil : imperial ? "in" : "cm", less: { waist(-1) }, more: { waist(1) }).row,
            VStack(alignment: .leading, spacing: 0) {
                setStep(T("tuup_aj_p_max"), T(own ? "tuup_aj_p_max_own" : "tuup_aj_p_max_n"), "\(profile.hrMax)", "bpm", less: { top(-1) }, more: { top(1) })
                if own {
                    Button { profile.hrMaxOverride = 0 } label: { Text(T("tuup_aj_p_max_auto", "\(auto)")).nt(.subhead, Palette.accent).padding(.vertical, 10).contentShape(Rectangle()) }.buttonStyle(.plain)
                }
            }.row,
            SetRow(SettingsPage.zones.title, T("tuup_aj_p_zones_n"), value: T(profile.hasCustomHRZones ? "tuup_aj_p_zones_own" : "tuup_aj_auto"), onTap: { open(.settings(.zones)) }).row,
            SetRow(T("tuup_aj_p_steps"), T("tuup_aj_p_steps_n"), value: T(profile.stepsManualCoefficient > 0 ? "tuup_steps_scale_manual" : "tuup_automatic"), onTap: { steps = true }).row,
        ])
    }
}

/// The look of a flat button, for what is not a plain button underneath.
struct PillLabel: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).nt(.captionNumber).lineLimit(1).padding(.horizontal, 16).frame(height: 40).background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset)).contentShape(Rectangle())
    }
}

struct ZonesPage: View {
    private static let names = ["tuup_aj_z_1", "tuup_aj_z_2", "tuup_aj_z_3", "tuup_aj_z_4", "tuup_aj_z_5"]
    @EnvironmentObject private var profile: ProfileStore
    var body: some View {
        SetNote(T("tuup_aj_z_note"))
        SetGroup(nil, [SetSwitch(T("tuup_aj_z_own"), T("tuup_aj_z_own_n"), on: profile.hasCustomHRZones) { profile.setCustomHRZonesEnabled($0) }.row])
        if profile.hasCustomHRZones {
            SetGroup(T("tuup_aj_z_starts"), profile.hrZoneThresholds.enumerated().map { i, v in
                setStep(T("tuup_aj_z_zone", "\(i + 1)"), T(Self.names[min(i, 4)]), "\(v)", "bpm", less: { profile.stepHRZoneThreshold(at: i, up: false) }, more: { profile.stepHRZoneThreshold(at: i, up: true) }).row
            })
        }
    }
}

struct CyclePage: View {
    @EnvironmentObject private var model: AppModel
    @AppStorage(AppModel.cycleAwarenessKey) private var tracking = false
    @AppStorage(AppModel.cycleAwarenessHiddenKey) private var hidden = false
    var body: some View {
        SetGroup(nil, [
            SetSwitch(T("tuup_aj_c_show"), T("tuup_aj_c_show_n"), on: !hidden) { hidden = !$0 }.row,
            hidden ? nil : SetSwitch(T("tuup_aj_c_track"), T("tuup_aj_c_track_n"), on: tracking) { tracking = $0; Task { await model.intelligence.analyzeRecent() } }.row,
        ])
        SetNote(T("tuup_aj_c_note"))
    }
}

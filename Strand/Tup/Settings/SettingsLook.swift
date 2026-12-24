import PhotosUI
import StrandAnalytics
import StrandDesign
import SwiftUI
import UIKit
import UniformTypeIdentifiers

// How the app looks. Twin of the Android file SettingsLook.kt.

/// A change of colours rebuilds the whole app; this brings the person back to the page they made it on.
@MainActor enum SettingsReturn {
    private static var pages: [SettingsPage] = []
    static func keep(_ pages: SettingsPage...) { self.pages = pages }
    static func take() -> [SettingsPage] { defer { pages = [] }; return pages }
}

// MARK: - The icon

/// The app icons to choose from; each name is an icon set in the asset catalog.
enum AppIcon: String, CaseIterable {
    case allBlack = "AllBlack", blackGreen = "Navy", whiteBlack = "WhiteBlack", blackWhite = "BlackWhite"
    case whiteGreen = "WhiteGreen", greenWhite = "GreenWhite", silverBlack = "SilverBlack", greenBlack = "GreenBlack"

    var label: String {
        switch self {
        case .allBlack: return T("tuup_icon_all_black")
        case .blackGreen: return T("tuup_icon_black_green")
        case .whiteBlack: return T("tuup_icon_white_black")
        case .blackWhite: return T("tuup_icon_black_white")
        case .whiteGreen: return T("tuup_icon_white_green")
        case .greenWhite: return T("tuup_icon_green_white")
        case .silverBlack: return T("tuup_icon_silver_black")
        case .greenBlack: return T("tuup_icon_green_black")
        }
    }
    var picture: String { "icon_" + rawValue }
    /// The black one is the app's own icon, which iOS calls nil.
    var alternate: String? { self == .allBlack ? nil : "AppIcon-" + rawValue }
    @MainActor static var current: AppIcon {
        let name = UIApplication.shared.alternateIconName
        return allCases.first { $0.alternate == name } ?? .allBlack
    }
}

struct AppIconImage: View {
    let icon: AppIcon
    var size: CGFloat
    var body: some View {
        let shape = RoundedRectangle(cornerRadius: size * 0.235, style: .continuous)
        Image(icon.picture).resizable().scaledToFit().frame(width: size, height: size).clipShape(shape).overlay(shape.strokeBorder(Palette.hairline))
    }
}

private struct AppIconPicker: View {
    @State private var chosen = AppIcon.current
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8, alignment: .top), count: 4), spacing: 18) {
            ForEach(AppIcon.allCases, id: \.self) { icon in
                let on = icon == chosen
                Button { pick(icon) } label: {
                    VStack(spacing: 6) {
                        AppIconImage(icon: icon, size: 58).padding(5)
                            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(on ? Palette.accent : .clear, lineWidth: 2))
                        Text(icon.label).nt(.caption, on ? Palette.accent : Palette.textSecondary).multilineTextAlignment(.center)
                    }.frame(maxWidth: .infinity).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        Text(T("ios_icon_hint")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
    }
    private func pick(_ icon: AppIcon) {
        guard icon != chosen, UIApplication.shared.supportsAlternateIcons else { return }
        let before = chosen
        chosen = icon
        Task { @MainActor in
            do { try await UIApplication.shared.setAlternateIconName(icon.alternate) } catch { chosen = before }
        }
    }
}

// MARK: - Personalize

struct PersonalPage: View {
    @Environment(\.tupOpen) private var open
    @AppStorage(AppearanceMode.storageKey) private var theme = AppearanceMode.dark
    @AppStorage(AppLanguage.storageKey) private var language = AppLanguage.system.rawValue
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric
    @AppStorage(UnitPrefs.distanceSystemKey) private var distance = ""
    @State private var reopen = false

    private func themeName(_ mode: AppearanceMode) -> String {
        switch mode {
        case .dark: return T("tuup_aj_l_dark")
        case .night: return T("tuup_aj_l_night_mode")
        case .light: return T("tuup_aj_l_light")
        case .system: return T("tuup_aj_l_auto")
        }
    }

    var body: some View {
        SetCard {
            Text(T("tuup_aj_l_icon")).nt(.subhead, Palette.textSecondary)
            AppIconPicker()
        }
        SetGroup(nil, [
            SetChoice(T("tuup_aj_l_theme"), T("tuup_aj_l_theme_n"), [AppearanceMode.dark, .night, .light, .system], theme, label: themeName) { mode in
                SettingsReturn.keep(.personal)
                theme = mode
            }.row,
        ])
        SetGroup(nil, [
            languageRow.row,
            SetChoice(T("tuup_aj_l_units"), nil, [UnitSystem.metric, .imperial], system, label: { T($0 == .metric ? "tuup_aj_l_metric" : "tuup_aj_l_imperial") }) { picked in
                system = picked
                distance = picked.rawValue
            }.row,
        ])
        .alert(T("tuup_language"), isPresented: $reopen) { Button("OK") {} } message: { Text(T("ios_language_reopen")) }
        SetGroup(nil, [SetRow(SettingsPage.look.title, T("tuup_aj_l_look_n"), onTap: { open(.settings(.look)) }).row])
    }

    private func name(_ l: AppLanguage) -> String { l == .system ? T("tuup_aj_l_phone") : l.autonym }
    private var languageRow: some View {
        Menu {
            Picker("", selection: Binding(get: { language }, set: { language = $0; reopen = true })) {
                ForEach(AppLanguage.allCases) { Text(name($0)).tag($0.rawValue) }
            }
        } label: {
            SetRow(T("tuup_language"), value: name(AppLanguage(rawValue: language) ?? .system)) { Chevron() }
        }.buttonStyle(.plain)
    }
}

// MARK: - Every colour, chart and number

struct LookPage: View {
    @AppStorage(AppearanceMode.storageKey) private var theme = AppearanceMode.dark
    @AppStorage(AccentColor.storageKey) private var accent = AccentColor.mint
    @AppStorage(AccentColor.customHexKey) private var custom = AccentColor.defaultCustomHex
    @AppStorage(ChartStyle.storageKey) private var colors = ChartStyle.titanium
    @AppStorage(SceneBackgroundPrefs.enabledKey) private var sky = false
    @AppStorage(SkyBehindCardsPrefs.enabledKey) private var behind = true
    @AppStorage(CardAppearancePrefs.opacityKey) private var opacity = CardAppearancePrefs.defaultPercent
    @AppStorage(UnitPrefs.trendChartStyleKey) private var trend = TrendChartStyle.line
    @AppStorage(SleepChartStyle.storageKey) private var night = SleepChartStyle.classic
    @AppStorage(ClockFormatPreference.defaultsKey) private var clock = ClockFormatPreference.system
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric
    @AppStorage(UnitPrefs.distanceSystemKey) private var distance = ""
    @AppStorage(UnitPrefs.temperatureKey) private var temperature = ""
    @AppStorage(UnitPrefs.skinTempDisplayKey) private var skin = ""
    @AppStorage(QuietMotionPrefs.enabledKey) private var still = false
    @AppStorage("noop.coachEnabled") private var coach = true
    @State private var ownColor = Color.white

    private func stay() { SettingsReturn.keep(.personal, .look) }

    var body: some View {
        colorGroup
        chartGroup
        backGroup
        BackgroundPhoto()
        numberGroup
        SetGroup(nil, [
            SetSwitch(T("tuup_aj_l_still"), T("tuup_aj_l_still_n"), on: still) { still = $0 }.row,
            SetSwitch(T("tuup_aj_l_coach"), T("tuup_aj_l_coach_n"), on: coach) { coach = $0 }.row,
        ])
    }

    private var preset: ThemePreset { ThemePreset.matching(accent: accent, chart: colors, backdrop: sky, cardOpacity: opacity) }
    private func use(_ p: ThemePreset) {
        guard let r = p.recipe else { return }
        stay()
        accent = r.accent; colors = r.chart; sky = r.backdrop; opacity = r.cardOpacity
    }
    private var presetRow: some View {
        Menu {
            ForEach(ThemePreset.selectable) { p in Button(p.label) { use(p) } }
        } label: {
            SetRow(T("tuup_aj_l_preset"), T("tuup_aj_l_preset_n"), value: preset.label) { Chevron() }
        }.buttonStyle(.plain)
    }
    private func accentName(_ c: AccentColor) -> String {
        switch c {
        case .mint: return T(theme == .dark || theme == .system ? "tuup_aj_l_white" : "tuup_aj_l_green")
        case .whoopBlue: return T("tuup_aj_l_blue")
        case .custom: return T("tuup_aj_l_own")
        }
    }
    private var colorGroup: some View {
        SetGroup(T("tuup_aj_l_colors"), [
            presetRow.row,
            SetChoice(T("tuup_aj_l_accent"), nil, [AccentColor.mint, .whoopBlue, .custom], accent, label: accentName) { stay(); accent = $0 }.row,
            accent == .custom ? ownRow.row : nil,
            SetChoice(T("tuup_aj_l_chart_colors"), nil, [ChartStyle.titanium, .classic], colors, label: { T($0 == .classic ? "tuup_aj_l_classic" : "tuup_aj_l_default") }) { stay(); colors = $0 }.row,
        ])
    }
    /// The colour is applied when the finger rests, so sliding through colours never rebuilds the app at each step.
    private var ownRow: some View {
        SetRow(T("tuup_aj_l_own"), trailing: { ColorPicker("", selection: $ownColor, supportsOpacity: false).labelsHidden() })
            .onAppear { ownColor = Color(hex: custom) }
            .task(id: ownColor) {
                try? await Task.sleep(for: .seconds(0.8))
                guard !Task.isCancelled, let hex = Self.hex(ownColor), hex != custom.uppercased() else { return }
                stay()
                custom = hex
            }
    }
    private static func hex(_ color: Color) -> String? {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        guard UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a) else { return nil }
        func byte(_ v: CGFloat) -> Int { Int((min(max(v, 0), 1) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", byte(r), byte(g), byte(b))
    }

    private func nightName(_ s: SleepChartStyle) -> String {
        switch s {
        case .filled: return T("tuup_aj_l_filled")
        case .garminFilled: return "Garmin"
        case .ribbon: return T("tuup_aj_l_ribbon")
        case .classic: return T("tuup_aj_l_classic_one")
        }
    }
    private var chartGroup: some View {
        SetGroup(T("tuup_aj_l_charts"), [
            SetChoice(T("tuup_aj_l_trend"), nil, [TrendChartStyle.line, .bar], trend, label: { T($0 == .bar ? "tuup_aj_l_bars" : "tuup_aj_l_line") }) { trend = $0 }.row,
            SetChoice(T("tuup_aj_l_night"), nil, [SleepChartStyle.classic, .filled, .garminFilled, .ribbon], night, label: nightName) { night = $0 }.row,
        ])
    }

    private var clear: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack { Text(T("tuup_aj_l_clear")).nt(.body); Spacer(); Note("\(100 - opacity)%") }
            Slider(value: Binding(get: { Double(100 - opacity) }, set: { opacity = 100 - Int($0.rounded()) }), in: 0...100, step: 1).tint(Palette.accent)
                .accessibilityLabel(T("tuup_aj_l_clear"))
        }.padding(.vertical, 12)
    }
    private var backGroup: some View {
        SetGroup(T("tuup_aj_l_back"), [
            SetSwitch(T("tuup_aj_l_sky"), T("tuup_aj_l_sky_n"), on: sky) { sky = $0 }.row,
            SetSwitch(T("tuup_aj_l_behind"), nil, on: behind && sky, enabled: sky) { behind = $0 }.row,
            clear.row,
        ])
    }

    private var numberGroup: some View {
        let degrees = SkinTempDisplay.Kind.absolute.rawValue, change = SkinTempDisplay.Kind.deviation.rawValue
        return SetGroup(T("tuup_aj_l_numbers_shown"), [
            SetChoice(T("tuup_aj_l_clock"), nil, [ClockFormatPreference.system, .twelveHour, .twentyFourHour], clock, label: {
                T($0 == .twelveHour ? "tuup_aj_l_h12" : $0 == .twentyFourHour ? "tuup_aj_l_h24" : "tuup_aj_l_phone")
            }) { clock = $0 }.row,
            SetChoice(T("tuup_aj_l_distance"), nil, [UnitSystem.metric, .imperial], UnitPrefs.resolveDistance(system: system, override: distance),
                      label: { $0 == .metric ? "km" : T("tuup_aj_l_miles") }) { distance = $0.rawValue }.row,
            SetChoice(T("tuup_aj_l_temp"), nil, ["", TemperatureUnit.celsius.rawValue, TemperatureUnit.fahrenheit.rawValue], temperature, label: {
                $0.isEmpty ? T("tuup_aj_auto_one") : $0 == TemperatureUnit.celsius.rawValue ? "\u{b0}C" : "\u{b0}F"
            }) { temperature = $0 }.row,
            SetChoice(T("tuup_aj_l_skin"), nil, [degrees, change], skin == change ? change : degrees, label: { T($0 == degrees ? "tuup_aj_l_degrees" : "tuup_aj_l_change") }) { skin = $0 }.row,
        ])
    }
}

// MARK: - A photo behind the pages

private struct BackgroundPhoto: View {
    @ObservedObject private var store = BackgroundImageStore.shared
    @State private var picked: PhotosPickerItem?
    @State private var files = false
    @State private var bad = false

    private func look(_ text: String) -> some View {
        Text(text).nt(.captionNumber, Palette.textPrimary).lineLimit(1).frame(maxWidth: .infinity).frame(height: 40)
            .background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset)).contentShape(Rectangle())
    }
    private func use(_ data: Data?) {
        guard let data, UIImage(data: data) != nil else { bad = true; return }
        store.setImage(from: data)
        store.enabled = true
    }
    private func fit(_ mode: BackgroundFillMode) -> String {
        switch mode {
        case .fill: return T("tuup_aj_l_fill")
        case .fit: return T("tuup_aj_l_fits")
        case .stretch: return T("tuup_aj_l_stretch")
        case .tile: return T("tuup_aj_l_tile")
        }
    }

    var body: some View {
        SetCard {
            VStack(alignment: .leading, spacing: 0) {
                Text(T("tuup_aj_l_photo")).nt(.body)
                Text(T("tuup_aj_l_photo_n")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            }
            HStack(spacing: 10) {
                PhotosPicker(selection: $picked, matching: .images) { look(T(store.hasImage ? "tuup_aj_p_photo_change" : "tuup_aj_l_gallery")) }.buttonStyle(.plain)
                Button { files = true } label: { look(T("tuup_aj_l_files")) }.buttonStyle(.plain)
            }
            if store.hasImage {
                SetSwitch(T("tuup_aj_l_photo_on"), nil, on: store.enabled) { store.enabled = $0 }
                SetChoice(T("tuup_aj_l_fit"), nil, [BackgroundFillMode.fill, .fit, .stretch, .tile], store.fillMode, label: fit) { store.setFillMode($0) }
                if store.recents.count > 1 { recents }
                TButton(T("tuup_aj_p_photo_drop"), nil, Palette.statusCritical) { store.clearImage() }
            }
        }
        .onChange(of: picked) { _, item in
            guard let item else { return }
            picked = nil
            Task { use(try? await item.loadTransferable(type: Data.self)) }
        }
        .fileImporter(isPresented: $files, allowedContentTypes: [.image]) { result in
            guard case .success(let url) = result else { return }
            let opened = url.startAccessingSecurityScopedResource()
            defer { if opened { url.stopAccessingSecurityScopedResource() } }
            use(try? Data(contentsOf: url))
        }
        .alert(T("tuup_aj_p_photo_bad"), isPresented: $bad) { Button("OK") {} }
    }
    private var recents: some View {
        HStack(spacing: 10) {
            ForEach(Array(store.thumbnails.enumerated()), id: \.offset) { i, thumb in
                Button { store.applyRecent(i) } label: {
                    Group { if let thumb { thumb.resizable().scaledToFill() } else { Palette.surfaceInset } }
                        .frame(width: 52, height: 76).clipShape(RoundedRectangle(cornerRadius: 10))
                        .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(i == 0 ? Palette.accent : Palette.hairline, lineWidth: i == 0 ? 2 : 1))
                }.buttonStyle(.plain)
            }
        }
    }
}

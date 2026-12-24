import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// Settings: the first page, "More tools" and the map of the pages under them. Twin of the Android file SettingsIndex.kt.

enum SettingsPage: Hashable {
    case tools, strap, profile, zones, cycle, train, alarm, alarmDays, alerts, sitting, personal, look, data, about, credits, advanced, experiments

    var title: String {
        switch self {
        case .tools: return T("tuup_aj_tools")
        case .strap: return T("tuup_strap")
        case .profile: return T("tuup_aj_profile")
        case .zones: return T("tuup_aj_zones")
        case .cycle: return T("tuup_aj_cycle")
        case .train: return T("tuup_gym_s_title")
        case .alarm: return T("tuup_alarm")
        case .alarmDays: return T("tuup_aj_days_time")
        case .alerts: return T("tuup_aj_alerts")
        case .sitting: return T("tuup_aj_sit")
        case .personal: return T("tuup_personal")
        case .look: return T("tuup_aj_look")
        case .data: return T("tuup_aj_data")
        case .about: return T("tuup_aj_about")
        case .credits: return T("tuup_aj_credits")
        case .advanced: return T("tuup_aj_adv")
        case .experiments: return T("tuup_aj_exp")
        }
    }
}

struct SettingsPageView: View {
    let page: SettingsPage
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        if page == .train { TrainSettingsPage(back: { dismiss() }) }
        else { SettingsFrame(page.title) { inside } }
    }
    @ViewBuilder private var inside: some View {
        switch page {
        case .tools: ToolsPage()
        case .strap: StrapPage()
        case .profile: ProfilePage()
        case .zones: ZonesPage()
        case .cycle: CyclePage()
        case .alarm: AlarmPage()
        case .alarmDays: AlarmDaysPage()
        case .alerts: AlertsPage()
        case .sitting: SittingPage()
        case .personal: PersonalPage()
        case .look: LookPage()
        case .data: DataPage()
        case .about: AboutPage()
        case .credits: CreditsPage()
        case .advanced: AdvancedPage()
        case .experiments: ExperimentsPage()
        case .train: EmptyView()
        }
    }
}

/// A page with only a way back in its header.
struct SettingsFrame<Content: View>: View {
    let title: String
    @ViewBuilder let content: () -> Content
    init(_ title: String, @ViewBuilder content: @escaping () -> Content) { self.title = title; self.content = content }
    var body: some View { TupPage(title: title) { EmptyView() } content: { content() } }
}

extension View {
    /// One row of a SetGroup.
    var row: AnyView { AnyView(self) }
}

/// "6:30", from the minutes since midnight.
func minutesClock(_ minutes: Int) -> String {
    let m = ((minutes % 1440) + 1440) % 1440
    return "\(m / 60):" + String(format: "%02d", m % 60)
}

/// "Today", "Yesterday" or the date.
func dayWord(sec: Int) -> String {
    let date = Date(timeIntervalSince1970: TimeInterval(sec))
    if Calendar.current.isDateInToday(date) { return T("tuup_aj_today") }
    if Calendar.current.isDateInYesterday(date) { return T("tuup_aj_yesterday") }
    return dated("d MMM", date)
}

// MARK: - The first page

/// What the cards on top say right now, read once each time the page opens.
private struct Featured {
    var habit: MorningCheck.Habit?
    var missing: Int?
    var stress: Double?
    var workout: WorkoutRow?
    var signs: [HealthSigns.Reading] = []

    @MainActor static func read(_ repo: Repository) async -> Featured {
        let today = Repository.logicalDayKey(Date())
        let days = repo.days
        let journal = await repo.journalEntries()
        let recovery = Dictionary(days.compactMap { d in d.recovery.map { (d.day, $0) } }, uniquingKeysWith: { $1 })
        let found = MorningCheck.habits(journal, outcome: recovery, today: today).filter { abs(($0.withIt ?? 0) - ($0.withoutIt ?? 0)) >= 1 && $0.withIt != nil && $0.withoutIt != nil }
        let gain = { (h: MorningCheck.Habit) -> Double in (h.withIt ?? 0) - (h.withoutIt ?? 0) }
        let best = found.filter { gain($0) > 0 }.max { gain($0) < gain($1) } ?? found.first
        let answered = Set(journal.filter { $0.day == today }.map(\.question))
        var out = Featured(habit: best, missing: MorningCheck.questions.filter { !answered.contains($0) }.count)
        out.workout = await repo.workoutRows(days: 400).max { $0.startTs < $1.startTs }
        out.signs = HealthSigns.latest(days: days, today: today, own: Set(repo.vitalRows.filter { $0.source == .noopComputed }.map(\.metric.day)))
        let curve = await StressDayCurve.today(repo: repo, now: Date(), personalBaseline: PuffinExperiment.stressPersonalBaselineEnabled)
        let now = Int(Date().timeIntervalSince1970)
        let last = curve?.result.timeline.filter { $0.level != nil && $0.startTs <= now }.max { $0.startTs < $1.startTs }
        if let last, now - last.startTs < 2 * 3600 { out.stress = last.level }
        return out
    }
}

/// The forecast for sleeping `hours` tonight, or nil under 5 recent nights with a Recovery.
func tomorrowForecast(_ days: [DailyMetric], hours: Double) -> RecoveryForecast? {
    guard let last = days.last else { return nil }
    if let night = days.last(where: { $0.avgHrv != nil }), night.recovery == nil { return nil }
    let from = DayKey.shift(last.day, -RecoveryForecaster.baselineWindow)
    return RecoveryForecaster.forecast(recentCharge: days.filter { $0.day >= from }.compactMap(\.recovery), recentEffort: days.compactMap(\.strain),
                                       todayEffort: last.strain, plannedSleepHours: hours)
}

struct SettingsIndex: View {
    @EnvironmentObject private var model: AppModel
    var body: some View { SettingsIndexBody(behavior: model.behavior) }
}

private struct SettingsIndexBody: View {
    @ObservedObject var behavior: BehaviorStore
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @Environment(\.tupOpen) private var open
    @ObservedObject private var training = TrainTab.shared
    @AppStorage(UnitPrefs.systemKey) private var system = UnitSystem.metric
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    @AppStorage("inactivity.enabled") private var sitting = false
    @State private var seen: Featured?
    @State private var backedUp = FolderBackup.autoEnabled && FolderBackup.hasFolder

    var body: some View {
        TupTabPage(title: T("tuup_settings"), onRefresh: { await repo.refresh(); await load() }, onAvatar: { open(.settings(.profile)) }) { EmptyView() } content: {
            StrapSummaryCard { open(.settings(.strap)) }
            SetSection(T("tuup_aj_sec_body"))
            tomorrow
            features
            SetGroup(nil, [SetRow(SettingsPage.tools.title, T("tuup_aj_tools_note"), icon: "GridViewOutline", onTap: { open(.settings(.tools)) }).row])
            SetSection(T("tuup_aj_sec_you"))
            you
            more
        }
        .task(id: repo.days.last?.day) { await load() }
        .onAppear { backedUp = FolderBackup.autoEnabled && FolderBackup.hasFolder }
    }

    private func load() async { seen = await Featured.read(repo) }

    private var tomorrow: some View {
        let forecast = tomorrowForecast(repo.days, hours: 7)
        return TapCard({ open(.old(.intelligence)) }) {
            HStack(spacing: 16) {
                if let forecast {
                    ZStack {
                        Circle().stroke(Palette.surfaceInset, lineWidth: 8)
                        Circle().trim(from: 0, to: forecast.charge / 100).stroke(Palette.recoveryColor(forecast.charge), style: StrokeStyle(lineWidth: 8, lineCap: .round)).rotationEffect(.degrees(-90))
                        Text("\(whole(forecast.charge))").nt(.number(24))
                    }.padding(4).frame(width: 76, height: 76)
                } else { TileIcon("TupRings", Palette.chargeColor, 52) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(T("tuup_aj_tomorrow")).nt(.headline)
                    Text(T(forecast != nil ? "tuup_aj_tomorrow_note" : "tuup_aj_tomorrow_wait")).nt(.subhead, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                }.multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                Chevron()
            }
        }
    }

    private var features: some View {
        let waiting = T("tuup_aj_wait")
        let habit = seen?.habit
        let points = habit.map { whole(($0.withIt ?? 0) - ($0.withoutIt ?? 0)) }
        let left = seen?.missing
        let signs = seen?.signs ?? []
        let off = signs.contains { $0.level != nil && $0.level != .normal }
        let scale = UnitPrefs.resolveEffortScale(scaleRaw)
        let last = seen?.workout
        let lastNote = last.map { w in [dayWord(sec: w.startTs), w.strain.map { T("tuup_aj_effort_x", UnitFormatter.effortDisplay($0, scale: scale)) }].compactMap { $0 }.joined(separator: ", ") }
        return VStack(spacing: TM.gap) {
            pair(
                FeatureCard("LightbulbOutline", Palette.chargeColor, T("tuup_aj_helps"), habit.map { habitLook($0.question).name ?? $0.question } ?? waiting,
                            points.map { $0 > 0 ? T("tuup_aj_helps_up", "\($0)") : T("tuup_aj_helps_down", "\(-$0)") } ?? T("tuup_aj_helps_wait")) { open(.old(.insightsHub)) },
                FeatureCard("MenuBookOutline", Palette.restColor, T("tuup_aj_diary"), left.map { $0 == 0 ? T("tuup_aj_diary_done") : T("tuup_aj_diary_left", "\($0)") } ?? "\u{2013}",
                            T("tuup_aj_diary_note")) { open(.old(.insights)) })
            pair(
                FeatureCard("FitnessCenterOutline", Palette.effortColor, T("tuup_aj_workouts"), last.map { "\(WorkoutSource.displaySport($0.sport)), \(minutesOf($0)) min" } ?? T("tuup_aj_workouts_none"),
                            lastNote ?? T("tuup_aj_workouts_note")) { open(.workouts) },
                FeatureCard("FavoriteBorderOutline", off ? Palette.statusWarning : Palette.metricRose, T("tuup_aj_health"),
                            signs.allSatisfy { $0.level == nil } ? waiting : T(off ? "tuup_aj_health_off" : "tuup_aj_health_ok"), T("tuup_aj_health_note")) { open(.health) })
            pair(
                FeatureCard("SpaOutline", Palette.statusWarning, T("tuup_aj_stress"), stressWord, T("tuup_aj_stress_note")) { open(.stress) },
                FeatureCard("TupBreath", Palette.metricCyan, T("tuup_aj_breathe"), T("tuup_aj_breathe_calm"), T("tuup_aj_breathe_note")) { open(.old(.breathe)) })
        }
    }
    private var stressWord: String {
        guard let level = seen?.stress else { return T("tuup_aj_stress_none") }
        return T(level < 1 ? "tuup_aj_stress_low" : level < 2 ? "tuup_aj_stress_mid" : "tuup_aj_stress_high")
    }
    private func pair(_ a: FeatureCard, _ b: FeatureCard) -> some View {
        HStack(spacing: TM.gap) { a; b }.fixedSize(horizontal: false, vertical: true)
    }

    private func link(_ page: SettingsPage, _ value: String? = nil, _ icon: String, _ tint: Color = Palette.textSecondary, valueColor: Color = Palette.textSecondary) -> AnyView {
        SetRow(page.title, value: value, valueColor: valueColor, icon: icon, tint: tint, onTap: { open(.settings(page)) }).row
    }
    private var you: some View {
        let weight = system == .imperial ? "\(whole(UnitFormatter.kgToPounds(profile.weightKg))) lb" : "\(whole(profile.weightKg)) kg"
        return SetGroup(nil, [
            link(.profile, T("tuup_aj_profile_sum", "\(profile.age)", weight), "PersonOutline", Palette.restColor),
            link(.train, T(training.on ? "tuup_on" : "tuup_off"), "FitnessCenterOutline", TrainColors.main),
            link(.alarm, behavior.smartAlarmEnabled ? minutesClock(behavior.smartAlarmMinutes) : T("tuup_off"), "AlarmOutline", Palette.chargeColor),
            link(.alerts, T("tuup_aj_alerts_on", "\(Alerts.count(behavior, sitting: sitting))"), "NotificationsOutline", Palette.effortColor),
            link(.personal, T("tuup_aj_personal_sum"), "PaletteOutline", Palette.sleepREM),
        ])
    }
    private var more: some View {
        SetGroup(nil, [
            SetRow(T("tuup_le_title"), value: T("tuup_aj_learn_sum"), icon: "SchoolOutline", tint: Palette.statusWarning, onTap: { open(.learn(nil)) }).row,
            link(.data, T(backedUp ? "tuup_aj_data_auto" : "tuup_aj_data_none"), "CloudUploadOutline", Palette.metricCyan, valueColor: backedUp ? Palette.textSecondary : Palette.statusWarning),
            link(.about, nil, "InfoOutline"),
            link(.advanced, nil, "BuildOutline"),
        ])
    }
}

private struct FeatureCard: View {
    let icon: String, tint: Color, title: String, value: String, note: String
    let action: () -> Void
    init(_ icon: String, _ tint: Color, _ title: String, _ value: String, _ note: String, action: @escaping () -> Void) {
        self.icon = icon; self.tint = tint; self.title = title; self.value = value; self.note = note; self.action = action
    }
    var body: some View {
        TapCard(action, fill: true) {
            HStack(spacing: 8) {
                TileIcon(icon, tint, 30)
                Text(title).nt(.subhead).lineLimit(1)
            }
            Text(value).nt(.headline).lineLimit(2).padding(.top, 10)
            Text(note).nt(.footnote, Palette.textSecondary).padding(.top, 2).fixedSize(horizontal: false, vertical: true)
        }.multilineTextAlignment(.leading)
    }
}

// MARK: - More tools

private struct ToolsPage: View {
    @Environment(\.tupOpen) private var open
    @AppStorage("noop.coachEnabled") private var coach = true
    private func tool(_ icon: String, _ tint: Color, _ key: String, _ to: TabRoute) -> AnyView {
        SetRow(T(key), T(key + "_n"), icon: icon, tint: tint, onTap: { open(to) }).row
    }
    var body: some View {
        let grey = Palette.textSecondary
        SetGroup(T("tuup_aj_t_numbers"), [
            tool("ShowChartOutline", Palette.chargeColor, "tuup_aj_t_explore", .metricExplorer),
            tool("CompareArrowsOutline", Palette.restColor, "tuup_aj_t_compare", .old(.compare)),
            tool("TupPulse", Palette.metricRose, "tuup_aj_t_vitals", .old(.health)),
            tool("CalendarMonth", Palette.sleepREM, "ios_aj_t_week", .old(.review)),
            tool("HubOutline", grey, "tuup_aj_t_fused", .old(.fusedRecord)),
        ])
        SetGroup(T("tuup_aj_t_log"), [
            tool("TupDrop", Palette.metricCyan, "tuup_aj_t_water", .hydration),
            tool("ScienceOutline", Palette.statusWarning, "tuup_aj_t_lab", .old(.labBook)),
            tool("FitnessCenterOutline", Palette.effortColor, "ios_aj_t_lift", .old(.liftLog)),
        ])
        SetGroup(T("tuup_aj_t_train"), [
            tool("TimerOutline", Palette.effortColor, "tuup_aj_t_intervals", .old(.intervals)),
            tool("TupPulse", Palette.sleepREM, "tuup_aj_t_rhythm", .old(.rhythm)),
            coach ? tool("ChatBubbleOutlineOutline", Palette.chargeColor, "tuup_aj_t_coach", .old(.coach)) : nil,
        ])
        SetGroup(T("tuup_aj_t_look"), [
            tool("TupStrap", grey, "tuup_aj_t_limits", .old(.noopLimitations)),
            tool("FavoriteBorderOutline", grey, "ios_aj_t_apple", .old(.appleHealth)),
            tool("Watch", grey, "ios_aj_t_mi", .old(.miBand)),
            tool("Mic", grey, "ios_aj_t_siri", .old(.siriShortcuts)),
            tool("IosShare", grey, "ios_aj_t_shortcuts", .old(.shortcutsExport)),
        ])
    }
}

// MARK: - The strap at a glance

/// Our own drawing of the strap; while it charges, the charger is on it with a green bolt.
struct StrapPicture: View {
    var charging = false
    var body: some View {
        ZStack {
            Image("strap_band").resizable().scaledToFit()
            if charging {
                Image("strap_battery").resizable().scaledToFit()
                Canvas { ctx, size in
                    let w = size.width, k = w / 32
                    let m = CGAffineTransform(a: 0.2069 * k, b: 0.0385 * k, c: 0.0068 * k, d: 0.3120 * k,
                                              tx: 0.155 * w - 12 * (0.2069 + 0.0068) * k, ty: 0.538 * w - 12 * (0.0385 + 0.3120) * k)
                    ctx.fill(StrapPicture.bolt.applying(m), with: .color(Palette.chargeColor))
                }
            }
        }
        .aspectRatio(1, contentMode: .fit).frame(maxWidth: .infinity).aspectRatio(1.2, contentMode: .fit)
        .animation(.easeOut(duration: 0.25), value: charging).accessibilityHidden(true)
    }
    static let bolt = Path { p in
        p.move(to: CGPoint(x: 13.4, y: 1.6)); p.addLine(to: CGPoint(x: 4.6, y: 13.8)); p.addLine(to: CGPoint(x: 11.3, y: 13.8))
        p.addLine(to: CGPoint(x: 10.2, y: 22.4)); p.addLine(to: CGPoint(x: 19.4, y: 10)); p.addLine(to: CGPoint(x: 12.6, y: 10)); p.closeSubpath()
    }
}

/// The charge as a full bar. While charging, points of light run to its end.
struct BatteryCapsule: View {
    let percent: Double
    let charging: Bool
    var height: CGFloat = 24
    @Environment(\.accessibilityReduceMotion) private var still
    private var color: Color { percent < 15 ? Palette.statusCritical : percent < 35 ? Palette.statusWarning : Palette.chargeColor }
    private static func scatter(_ i: Int, _ seed: Double) -> Double { let v = sin(Double(i + 1) * seed) * 437.585; return v - v.rounded(.down) }
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !charging || still)) { time in
            Canvas { ctx, size in
                let w = max(size.width * min(max(percent / 100, 0), 1), size.height)
                let body = Path(roundedRect: CGRect(x: 0, y: 0, width: w, height: size.height), cornerRadius: 8)
                ctx.fill(body, with: .color(color))
                guard charging, !still else { return }
                ctx.clip(to: body)
                let t = time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 10_000)
                let count = min(max(Int(w / 13), 4), 26)
                for i in 0..<count { Self.particle(ctx, i, count, t, w, size.height) }
            }
        }
        .frame(height: height).background(Palette.surfaceInset).clipShape(RoundedRectangle(cornerRadius: 8)).accessibilityHidden(true)
    }
    private static func particle(_ ctx: GraphicsContext, _ i: Int, _ count: Int, _ t: Double, _ w: Double, _ h: Double) {
        let a = scatter(i, 12.99), b = scatter(i, 78.23)
        let r = 1 + 1.3 * b
        let start = (Double(i) + 0.8 * scatter(i, 37.72)) / Double(count) * w
        let x = (t * (46 + 44 * a) + start).truncatingRemainder(dividingBy: w)
        let y = h * (0.16 + 0.68 * a)
        let seen = min(max(x / 14, 0), 1) * min(max((w - x) / 10, 0), 1)
        let tail = 9 + 9 * b
        let shade = Gradient(colors: [.white.opacity(0), .white.opacity(0.45 * seen)])
        ctx.stroke(straight(CGPoint(x: x - tail, y: y), CGPoint(x: x, y: y)), with: .linearGradient(shade, startPoint: CGPoint(x: x - tail, y: y), endPoint: CGPoint(x: x, y: y)),
                   style: StrokeStyle(lineWidth: r * 1.2, lineCap: .round))
        ctx.fill(dot(CGPoint(x: x, y: y), r), with: .color(.white.opacity(0.95 * seen)))
    }
}

/// Between visits the strap is let go on purpose; "disconnected" would read as something broken.
@MainActor func strapState(_ live: LiveState) -> String {
    if live.connected { return T(live.charging == true ? "apple_strap_charging" : "tuup_connected") }
    return T("tuup_aj_resting")
}

private struct StrapSummaryCard: View {
    let action: () -> Void
    @EnvironmentObject private var live: LiveState
    var body: some View {
        let charging = live.connected && live.charging == true
        let pct = live.connected ? live.batteryPct : nil
        TapCard(action) {
            HStack(spacing: 14) {
                StrapPicture(charging: charging).frame(width: 84)
                VStack(alignment: .leading, spacing: 7) {
                    HStack(alignment: .lastTextBaseline) {
                        Text(T("tuup_strap")).nt(.body).frame(maxWidth: .infinity, alignment: .leading)
                        if let pct { Text("\(whole(pct))%").nt(.number(24)) }
                    }
                    if let pct { BatteryCapsule(percent: pct, charging: charging, height: 14) }
                    (Text(strapState(live)).foregroundStyle(live.connected ? Palette.chargeColor : Palette.textSecondary)
                        + Text(live.lastSyncedAt.map { T("tuup_aj_ago", agoText(max(0, Int(Date().timeIntervalSince1970 - $0)))) } ?? "")).nt(.footnote, Palette.textSecondary)
                }
            }
        }
    }
}

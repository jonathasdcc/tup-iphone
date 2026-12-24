import SwiftUI
import WidgetKit

/// The eleven Tup widgets, the same as on Android. Each one changes its format with the size it is given.
struct TupEntry: TimelineEntry {
    let date: Date
    let day: TupWidgetDay
}

struct TupProvider: TimelineProvider {
    func placeholder(in context: Context) -> TupEntry { TupEntry(date: Date(), day: TupWidgetDay(day: TupWidgetDay.today())) }
    func getSnapshot(in context: Context, completion: @escaping (TupEntry) -> Void) { completion(TupEntry(date: Date(), day: .load())) }
    /// The app asks for a new drawing when something changes. The hours in between only move the clock on and
    /// say when a reading has grown old.
    func getTimeline(in context: Context, completion: @escaping (Timeline<TupEntry>) -> Void) {
        let now = Date()
        let entries = (0..<3).map { i -> TupEntry in
            let at = now.addingTimeInterval(Double(i) * 3_600)
            return TupEntry(date: at, day: .load(now: at))
        }
        completion(Timeline(entries: entries, policy: .after(now.addingTimeInterval(3 * 3_600))))
    }
}

private struct TupWidgetView: View {
    let kind: TupWidgetKind
    let entry: TupEntry
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        GeometryReader { g in
            let painter = TupWidgetPainter(look: entry.day.look, language: entry.day.language, phoneIsDark: scheme == .dark, now: entry.date)
            picture(Image(uiImage: painter.draw(kind, entry.day, g.size)))
                .accessibilityLabel(painter.describe(kind, entry.day))
        }
        .widgetURL(kind.link)
        .containerBackground(for: .widget) {
            Color(uiColor: TupWidgetPainter(look: entry.day.look, language: nil, phoneIsDark: scheme == .dark).edge(kind, entry.day, CGSize(width: 160, height: 160)))
        }
    }
    @ViewBuilder private func picture(_ image: Image) -> some View {
        if #available(iOS 18.0, *) { image.widgetAccentedRenderingMode(.fullColor) } else { image }
    }
}

private func words(_ key: String) -> LocalizedStringResource { LocalizedStringResource(String.LocalizationValue(key), table: "Tup") }

private func tup(_ kind: TupWidgetKind, _ sizes: [WidgetFamily] = [.systemSmall, .systemMedium, .systemLarge]) -> some WidgetConfiguration {
    StaticConfiguration(kind: "Tup.\(kind.rawValue)", provider: TupProvider()) { TupWidgetView(kind: kind, entry: $0) }
        .configurationDisplayName(Text(words(kind.title)))
        .description(Text(words(kind.about)))
        .supportedFamilies(sizes)
        .contentMarginsDisabled()
}

struct TupTodayWidget: Widget { var body: some WidgetConfiguration { tup(.today) } }
struct TupDayWidget: Widget { var body: some WidgetConfiguration { tup(.day, [.systemMedium]) } }
struct TupRecoveryWidget: Widget { var body: some WidgetConfiguration { tup(.recovery) } }
struct TupSleepWidget: Widget { var body: some WidgetConfiguration { tup(.sleep) } }
struct TupEffortWidget: Widget { var body: some WidgetConfiguration { tup(.effort) } }
struct TupHeartWidget: Widget { var body: some WidgetConfiguration { tup(.heart) } }
struct TupStressWidget: Widget { var body: some WidgetConfiguration { tup(.stress) } }
struct TupEnergyWidget: Widget { var body: some WidgetConfiguration { tup(.energy) } }
struct TupStepsWidget: Widget { var body: some WidgetConfiguration { tup(.steps) } }
struct TupStrapWidget: Widget { var body: some WidgetConfiguration { tup(.strap) } }
struct TupWeekWidget: Widget { var body: some WidgetConfiguration { tup(.week) } }

struct TupWidgetsOne: WidgetBundle {
    var body: some Widget {
        TupTodayWidget()
        TupDayWidget()
        TupRecoveryWidget()
        TupSleepWidget()
        TupEffortWidget()
        TupHeartWidget()
    }
}

struct TupWidgetsTwo: WidgetBundle {
    var body: some Widget {
        TupStressWidget()
        TupEnergyWidget()
        TupStepsWidget()
        TupStrapWidget()
        TupWeekWidget()
    }
}

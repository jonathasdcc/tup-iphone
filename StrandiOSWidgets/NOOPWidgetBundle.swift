import WidgetKit
import SwiftUI

/// The widget extension entry point: the Tup widgets for the Home Screen, NOOP's scores for the Lock Screen,
/// the coach's brief, and the Live Activities (live heart rate, a gym session, the strap's sync).
@main
struct NOOPWidgetBundle: WidgetBundle {
    var body: some Widget {
        TupWidgetsOne().body
        TupWidgetsTwo().body
        NOOPWidget()
        CoachBriefWidget()
        NOOPLiveActivity()
        LiftLiveActivity()
        SyncLiveActivity()
    }
}

import Foundation

/// Single source of truth for the in-app "What's New" screen and the expectation-setting copy used
/// in onboarding. These are Tup's own iPhone releases; NOOP's notes up to 12.0.0 are in its own repository.
enum AppChangelog {

    /// Bump this when you add a release below. The "What's New" sheet shows automatically when the
    /// stored last-seen version is behind this. (Decoupled from the bundle version on purpose.)
    static let currentVersion = "0.3.0"

    struct Release: Identifiable {
        let version: String
        let title: String
        let date: String
        let items: [String]
        var id: String { version }
    }

    /// Newest first.
    static let releases: [Release] = [
        Release(
            version: "0.3.0",
            title: T("ios_v030_title"),
            date: "12/2026",
            items: [T("ios_v030_a"), T("ios_v030_b"), T("ios_v030_c"), T("tuup_v445_a"), T("tuup_v445_b"), T("tuup_v445_c"), T("tuup_v445_sono"),
                    T("ios_v030_d"), T("ios_v030_g"), T("ios_v030_e"), T("ios_v030_f"), T("tuup_v43_a"), T("tuup_v43_b"), T("tuup_v44_f")]
        ),
        Release(
            version: "0.2.0",
            title: T("ios_v020_title"),
            date: "12/2026",
            items: [T("ios_v020_a"), T("ios_v020_b"), T("ios_v020_c"), T("ios_v020_d"), T("ios_v020_e")]
        ),
        Release(
            version: "0.1.0",
            title: String(localized: "Tup on iPhone"),
            date: "12/2026",
            items: [
                String(localized: "The first Tup for iPhone, with its own name, icon and black look."),
                String(localized: "Recovery, Effort and Sleep are worked out the way Tup does it on Android."),
                String(localized: "Recovery shows a number from the 14th night on. Until then Tup is learning what is normal for you."),
                String(localized: "In Brazilian Portuguese."),
            ]
        ),
    ]

    /// Expectation-setting points shown during onboarding and at the top of "What's New". This is the
    /// “what is this and what should I expect” story, so people don't have to go read GitHub.
    struct Expectation: Identifiable {
        let icon: String      // SF Symbol
        let title: String
        let body: String
        var id: String { title }
    }

    static let expectations: [Expectation] = [
        Expectation(
            icon: "flask",
            title: String(localized: "Independent, and experimental"),
            body: String(localized: "NOOP is a personal, open project: not the WHOOP app, and not affiliated with WHOOP. It reads a strap you own, on your own device. Treat it as a capable work-in-progress rather than a finished product.")),
        Expectation(
            icon: "checkmark.seal",
            title: String(localized: "WHOOP 4.0 is the supported path"),
            body: String(localized: "WHOOP 4.0 is tested and works end to end. WHOOP 5.0/MG is newer: live heart rate works today, but deeper metrics (recovery, strain, sleep) for 5/MG are still being figured out. NOOP always tells you what's live versus still building.")),
        Expectation(
            icon: "hourglass",
            title: String(localized: "Your scores build over a few nights"),
            body: String(localized: "Live heart rate is instant. Recovery, strain and sleep sharpen as NOOP learns your baseline over your first nights of wear. Want your history now? Import your WHOOP export in Data Sources and it backfills in about a minute.")),
        Expectation(
            icon: "lock.shield",
            title: String(localized: "Everything stays on your device"),
            body: T("ios_cp_local")),
    ]
}

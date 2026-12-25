import Foundation
import UniformTypeIdentifiers
import WhoopStore
#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

// Bringing in the history of somebody who used NOOP: the days, nights and workouts in its `.noopbak` are added to
// what Tup already has. The copying itself is `WhoopStore.mergeNoopBackup`; here is the file, the question before
// it and what is said after it.

/// A private copy of what is inside a NOOP backup. [remove] once it has been read.
struct NoopCopy: @unchecked Sendable {
    let database: URL
    /// The profile that came along, by the names of `BackupSettings`.
    let settings: [String: Any]
    let folder: URL?
    func remove() { if let folder { try? FileManager.default.removeItem(at: folder) } }
}

enum NoopImport {
    /// What the history picker offers: the WHOOP export and the NOOP backup. `.data` keeps a `.noopbak` that
    /// arrived through a chat or a cloud app, with a type of its own, from being greyed out.
    static var fileTypes: [UTType] {
        [.zip] + [UTType(filenameExtension: "noopbak")].compactMap { $0 } + [.data]
    }

    /// Whether a restore must be an addition instead: a database our migrations did not write cannot take the
    /// place of ours, or the app would no longer open.
    static func isFromAnotherApp(migrations: Set<String>, tables: Set<String>) -> Bool {
        if DataBackup.backupOrigin(of: tables) == .android { return true }
        return !migrations.isSubset(of: WhoopStoreInfo.knownMigrations)
    }

    /// Fills in only what the person has not said here.
    @MainActor
    static func fill(_ profile: ProfileStore, from settings: [String: Any], defaults: UserDefaults = .standard) {
        func number(_ key: String) -> Double? { (settings[key] as? NSNumber)?.doubleValue }
        if profile.age == 30, let age = number("profile.age"), (13...100).contains(age) {
            profile.dateOfBirth = ProfileStore.dateOfBirth(forAge: Int(age))
        }
        if defaults.object(forKey: "profile.sex") == nil, let sex = settings["profile.sex"] as? String,
           ["male", "female", "nonbinary"].contains(sex) { profile.sex = sex }
        if defaults.object(forKey: "profile.weightKg") == nil, let kg = number("profile.weightKg"), (25...300).contains(kg) { profile.weightKg = kg }
        if defaults.object(forKey: "profile.heightCm") == nil, let cm = number("profile.heightCm"), (100...250).contains(cm) { profile.heightCm = cm }
        if profile.hrMaxOverride == 0, let top = number("profile.hrMax"), (100...230).contains(top) { profile.hrMaxOverride = Int(top) }
    }

    /// "28 days · 24 nights · 12 workouts", without what there is none of.
    private static func counted(_ parts: [(Int, String, String)]) -> String {
        parts.filter { $0.0 > 0 }.map { n, one, many in T(n == 1 ? one : many, n) }.joined(separator: " \u{00B7} ")
    }
    private static func days(_ a: NoopBackupMerge.Added) -> [(Int, String, String)] {
        [(a.days, "tuup_nh_day", "tuup_nh_days"), (a.nights, "tuup_nh_night", "tuup_nh_nights"), (a.workouts, "tuup_nh_workout", "tuup_nh_workouts")]
    }

    /// What came in, and what was left as it was.
    static func summary(_ a: NoopBackupMerge.Added) -> String {
        let kept = a.alreadyHere > 0 ? T(a.alreadyHere == 1 ? "tuup_nh_kept_one" : "tuup_nh_kept", a.alreadyHere) : ""
        return [counted(days(a) + [(a.journal, "tuup_nh_answer", "tuup_nh_answers"), (a.beats, "tuup_nh_beat", "tuup_nh_beats")]), kept]
            .filter { !$0.isEmpty }.joined(separator: "\n")
    }

    /// Asks with what would come in. Two histories joined cannot be told apart afterwards.
    @MainActor
    static func confirm(_ a: NoopBackupMerge.Added) async -> Bool {
        #if DEBUG
        if CommandLine.arguments.contains("--demo-yes") { return true }
        #endif
        let span = a.first.flatMap { from in a.last.map { T("tuup_nh_span", dayAndMonth(from), dayAndMonth($0)) } } ?? ""
        let held = [span, counted(days(a))].filter { !$0.isEmpty }.joined(separator: "\n")
        let text = [held, T("tuup_nh_keeps"), T(a.stranger ? "tuup_nh_stranger" : "tuup_nh_yours")].filter { !$0.isEmpty }.joined(separator: "\n\n")
        #if canImport(UIKit)
        // The file picker may still be sliding away, and nothing can be shown on top of a screen that is leaving.
        for _ in 0..<30 where DocumentPicker.topViewController().map({ $0.isBeingDismissed || $0.isBeingPresented }) ?? true {
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        guard let top = DocumentPicker.topViewController(), !top.isBeingDismissed else { return false }
        return await withCheckedContinuation { (done: CheckedContinuation<Bool, Never>) in
            let box = UIAlertController(title: T("tuup_nh_ask"), message: text, preferredStyle: .alert)
            box.addAction(UIAlertAction(title: T("tuup_aj_cancel"), style: .cancel) { _ in done.resume(returning: false) })
            box.addAction(UIAlertAction(title: T("tuup_nh_bring"), style: .default) { _ in done.resume(returning: true) })
            top.present(box, animated: true)
        }
        #else
        let box = NSAlert()
        box.messageText = T("tuup_nh_ask")
        box.informativeText = text
        box.addButton(withTitle: T("tuup_nh_bring"))
        box.addButton(withTitle: T("tuup_aj_cancel"))
        return box.runModal() == .alertFirstButtonReturn
        #endif
    }
}

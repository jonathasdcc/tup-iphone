import StrandDesign
import SwiftUI

// The safety copy on screen: what is known about it, the card on top of Settings and its step in the introduction.
// Twin of the Android files SafeCopy.kt and SafeCopyUi.kt; here the copy goes to a folder, which may be in iCloud Drive.

@MainActor final class SafeCopy: ObservableObject {
    static let shared = SafeCopy()

    enum Look { case notSet, off, saved, late, failed }

    /// What is remembered about the copy.
    struct Now {
        let folder = FolderBackup.hasFolder ? FolderBackup.folderLabel() ?? T("tuup_aj_d_folder") : nil
        let auto = FolderBackup.autoEnabled
        let every = FolderBackup.everyDays
        let last = FolderBackup.lastBackupMs
        let look: Look

        init() {
            look = Now.look(folder: folder != nil, auto: auto, last: last, every: every, failed: FolderBackup.failed, now: Int(Date().timeIntervalSince1970 * 1000))
        }

        static func look(folder: Bool, auto: Bool, last: Int, every: Int, failed: Bool, now: Int) -> Look {
            if !folder { return .notSet }
            if failed { return .failed }
            if last == 0 { return .late }
            if !auto { return .off }
            return now - last > (every + 2) * 86_400_000 ? .late : .saved
        }

        private var lastOne: String? { last > 0 ? T("tuup_cp_last", momentWords(last)) : nil }
        var title: String {
            switch look {
            case .notSet: return T("tuup_cp_t_none")
            case .failed: return T("ios_cp_failed")
            case .late: return T(last == 0 ? "tuup_cp_t_first" : "tuup_cp_t_late")
            case .off: return T("tuup_cp_t_off")
            case .saved: return T("tuup_cp_t_folder")
            }
        }
        var detail: String {
            switch look {
            case .notSet: return T("tuup_cp_none_n")
            case .failed: return [T("tuup_cp_p_gone"), lastOne].compactMap { $0 }.joined(separator: " ")
            case .late: return [T("tuup_cp_wait"), lastOne].compactMap { $0 }.joined(separator: " ")
            case .off: return lastOne ?? ""
            case .saved: return "\(folder ?? "") \u{b7} \(momentWords(last))"
            }
        }
    }

    @Published private(set) var now = Now()
    @Published private(set) var running = false

    func refresh() { now = Now() }

    /// One copy, now. False when it could not be written.
    @discardableResult
    func start(_ checkpoint: @escaping () async -> Bool) async -> Bool {
        guard !running else { return true }
        running = true
        let ok = await FolderBackup.backupNow(checkpoint: checkpoint)
        running = false
        refresh()
        return ok
    }

    /// Nil when no folder was picked. Choosing where to save is asking for the copy: it starts now and repeats by itself.
    func choose(_ checkpoint: @escaping () async -> Bool) async -> Bool? {
        guard await FolderBackup.pickFolder() != nil else { return nil }
        FolderBackup.autoEnabled = true
        refresh()
        return await start(checkpoint)
    }
}

/// The day and time of a moment: "Today, 3:10".
func momentWords(_ ms: Int) -> String {
    let parts = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: Double(ms) / 1000))
    return "\(dayWord(sec: ms / 1000)), \(minutesClock((parts.hour ?? 0) * 60 + (parts.minute ?? 0)))"
}

/// How often the copy is made; `off` offers to stop it too.
struct CopyEvery: View {
    let off: Bool
    let pick: () -> Void
    @ObservedObject private var copy = SafeCopy.shared
    var body: some View {
        SetChoice(T("tuup_cp_auto"), T("ios_cp_open"), off ? [1, 7, 0] : [1, 7], off && !copy.now.auto ? 0 : copy.now.every,
                  label: { T($0 == 1 ? "tuup_cp_daily" : $0 == 7 ? "tuup_cp_weekly" : "tuup_cp_off") }) { days in
            if days > 0 { FolderBackup.everyDays = days }
            if off {
                FolderBackup.autoEnabled = days > 0
                if days > 0, copy.now.folder == nil { pick() }
            }
            copy.refresh()
        }
    }
}

/// The round mark: amber for what needs the person. Never green, because the arrival in iCloud is not ours to confirm.
private struct CopyMark: View {
    let size: CGFloat
    @ObservedObject private var copy = SafeCopy.shared
    var body: some View {
        if copy.running { ProgressView().controlSize(.large).tint(Palette.accent).frame(width: size, height: size) } else {
            let saved = copy.now.look == .saved
            Image(systemName: saved ? "checkmark" : "exclamationmark").font(.system(size: size * 0.45, weight: .bold)).foregroundStyle(Palette.surfaceBase)
                .frame(width: size, height: size).background(Circle().fill(saved ? Palette.textSecondary : Palette.statusWarning)).accessibilityHidden(true)
        }
    }
}

/// On top of Settings: whether the data is safe, and what to do when it is not.
struct CopyCard: View {
    let open: () -> Void
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var copy = SafeCopy.shared
    var body: some View {
        let now = copy.now
        let ask = !copy.running && (now.look == .notSet || now.look == .failed)
        TapCard(open) {
            HStack(spacing: 14) {
                CopyMark(size: 44)
                VStack(alignment: .leading, spacing: 2) {
                    Text(copy.running ? T("tuup_cp_sending") : now.title).nt(.headline)
                    Text(copy.running ? now.folder ?? "" : now.detail).nt(.footnote, Palette.textSecondary)
                }.multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
                if !ask { Chevron() }
            }
            if ask {
                TButton(main: T(now.look == .notSet ? "tuup_cp_keep" : "tuup_cp_choose")) { Task { await copy.choose(model.copyCheckpoint) } }.padding(.top, 14)
            }
        }
        .onAppear { copy.refresh() }
    }
}

/// On the first screen, only when the copy stopped working: swiped away, it stays quiet until tomorrow.
struct CopyNotice: View {
    let open: () -> Void
    @ObservedObject private var copy = SafeCopy.shared
    @AppStorage("noop.copyNotice.hushedDay") private var hushed = ""
    var body: some View {
        let now = copy.now
        let day = Repository.localDayKey(Date())
        ZStack {
            if !copy.running, hushed != day, now.look == .failed || (now.look == .late && now.last > 0) {
                SwipeAway(label: T("tuup_swipe_away"), onGone: { hushed = day }) {
                    TapCard(open) {
                        HStack(spacing: 14) {
                            CopyMark(size: 36)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(now.title).nt(.headline)
                                Text(now.detail).nt(.footnote, Palette.textSecondary)
                            }.multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
                            Chevron()
                        }
                    }.padding(.top, TM.gap)
                }.id(day)
            }
        }.onAppear { copy.refresh() }
    }
}

extension AppModel {
    /// Closes what is open in the file before it is copied.
    var copyCheckpoint: () async -> Bool {
        let repo = self.repo
        return { await repo.checkpointForBackup() }
    }
}

// MARK: - The step in the introduction

struct CopyStep: View {
    let onNext: () -> Void
    @EnvironmentObject private var model: AppModel
    @ObservedObject private var copy = SafeCopy.shared

    private func choose() { Task { await copy.choose(model.copyCheckpoint) } }

    var body: some View {
        let now = copy.now
        let set = now.folder != nil
        VStack(spacing: 0) {
            ScrollView {
                VStack(spacing: 12) {
                    if set { CopyMark(size: 84) } else {
                        TIcon("CloudUploadOutline", 44, Palette.metricCyan).frame(width: 84, height: 84).background(Circle().fill(Palette.metricCyan.opacity(0.16)))
                    }
                    Text(copy.running ? T("tuup_cp_sending") : set ? now.title : T("tuup_cp_intro")).nt(.title1).padding(.top, 6)
                    Text(copy.running ? now.folder ?? "" : set ? now.detail : T("ios_cp_intro_n")).nt(.body, Palette.textSecondary)
                    SetGroup(nil, [
                        SetRow("iCloud Drive", T("ios_cp_cloud_n"), icon: "CloudUploadOutline", tint: Palette.metricCyan, onTap: { choose() }).row,
                        SetRow(T("tuup_cp_phone"), T("tuup_cp_phone_n"), icon: "PhoneIphoneOutline", onTap: { phone() }).row,
                        CopyEvery(off: false) {}.row,
                    ]).disabled(copy.running).multilineTextAlignment(.leading).padding(.top, 2)
                }.multilineTextAlignment(.center).padding(.vertical, 14)
            }.scrollIndicators(.hidden)
            if set, now.look != .failed { PrimaryPill(T("onboarding_cta_continue"), action: onNext) } else {
                PrimaryPill(T("ios_cp_connect")) { choose() }.disabled(copy.running)
                Button(action: onNext) {
                    Text(T("tuup_cp_later")).nt(.subhead, Palette.textSecondary).padding(.horizontal, 16).frame(minHeight: 44).contentShape(Rectangle())
                }.buttonStyle(.plain).padding(.top, 4)
            }
        }
    }

    private func phone() {
        FolderBackup.useNoopFolder()
        FolderBackup.autoEnabled = true
        copy.refresh()
        Task { await copy.start(model.copyCheckpoint) }
    }
}

import StrandDesign
import SwiftUI
import WhoopStore

// Copies, bringing history in and taking it out. Twin of the Android file SettingsData.kt.

/// "5 minutes ago", in the app's language.
private func since(_ ms: Int) -> String {
    let f = RelativeDateTimeFormatter()
    f.locale = AppLanguage.activeLocale
    return f.localizedString(for: Date(timeIntervalSince1970: Double(ms) / 1000), relativeTo: Date())
}

struct DataPage: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var repo: Repository
    @Environment(\.tupOpen) private var open
    @State private var auto = FolderBackup.autoEnabled
    @State private var folder = FolderBackup.hasFolder ? FolderBackup.folderLabel() : nil
    @State private var last = FolderBackup.lastBackupMs
    @State private var keep = FolderBackup.keepCount
    @State private var busy = false
    @State private var found: [FolderBackup.Snapshot] = []
    @State private var choosing = false
    /// The copy waiting for a yes; an empty name is a file still to be picked.
    @State private var restoring: String?
    @State private var tooBig = false
    @State private var report = false
    @State private var said: Said?
    private struct Said { let title: String; let text: String }

    private var stale: Bool { auto && folder != nil && last > 0 && BackupSync.isBackupStale(lastBackupMs: last, nowMs: Int(Date().timeIntervalSince1970 * 1000)) }

    var body: some View {
        copyGroup
        HStack(spacing: 10) {
            TButton(main: T("tuup_aj_d_now")) { if folder == nil { pick() } else { copyNow() } }
            TButton(T("tuup_aj_d_restore"), nil, Palette.textPrimary) { chooseCopy() }
        }.disabled(busy)
        if busy { ProgressView().frame(maxWidth: .infinity) }
        SetNote(T("tuup_aj_d_open"))
        keepGroup
        bringGroup
        SetGroup(T("tuup_aj_d_out"), [
            SetRow(T("ios_report"), T("ios_report_n"), onTap: { report = true }).row,
            SetRow(T("tuup_aj_d_sheet"), T("tuup_aj_d_sheet_n"), onTap: { if !busy { sheet() } }).row,
        ])
        .sheet(isPresented: $report) { TrendsReportSheet(days: repo.days) }
    }

    // MARK: The groups

    private var copyGroup: some View {
        SetGroup(T("tuup_aj_d_copy"), [
            SetSwitch(T("tuup_aj_d_auto"), T("tuup_aj_d_auto_n"), on: auto && folder != nil, enabled: !busy) { on in
                if on && folder == nil { pick() } else { auto = on; FolderBackup.autoEnabled = on }
            }.row,
            SetRow(T("tuup_aj_d_folder"), folder == nil ? T("ios_folder_n") : nil, value: folder ?? T("tuup_aj_p_photo_pick"), onTap: { pick() }).row,
            SetRow(T("tuup_aj_d_last"), stale ? T("tuup_aj_d_stale") : nil, value: last > 0 ? since(last) : T("tuup_aj_d_never"), valueColor: stale ? Palette.statusWarning : Palette.textSecondary).row,
        ])
        .confirmationDialog(T("tuup_aj_d_which"), isPresented: $choosing, titleVisibility: .visible) {
            ForEach(Array(found.prefix(14)), id: \.name) { s in Button(s.timeMs > 0 ? since(s.timeMs) : s.name) { restoring = s.name } }
            Button(T("tuup_aj_d_other_file")) { restoring = "" }
            Button(T("tuup_aj_cancel"), role: .cancel) {}
        }
    }

    private var keepGroup: some View {
        let options = FolderBackup.keepOptions
        let at = options.firstIndex { $0 >= keep } ?? options.count - 1
        func set(_ i: Int) { keep = options[min(max(i, 0), options.count - 1)]; FolderBackup.keepCount = keep }
        return SetGroup(nil, [
            setStep(T("tuup_aj_d_keep"), T("tuup_aj_d_keep_n"), "\(keep)", less: { set(at - 1) }, more: { set(at + 1) }).row,
            SetRow(T("tuup_aj_d_file"), T("tuup_aj_d_file_n"), onTap: { if !busy { saveFile() } }).row,
        ])
        .alert(T("tuup_aj_d_sure"), isPresented: Binding(get: { restoring != nil }, set: { if !$0 { restoring = nil } }), presenting: restoring) { name in
            Button(T("tuup_aj_d_replace"), role: .destructive) { restore(name) }
            Button(T("tuup_aj_cancel"), role: .cancel) {}
        } message: { name in
            Text(T("tuup_aj_d_sure_n", found.first { $0.name == name }.map { $0.timeMs > 0 ? since($0.timeMs) : $0.name } ?? T("tuup_aj_d_that_file")))
        }
    }

    private var bringGroup: some View {
        SetGroup(T("tuup_aj_d_bring"), [
            SetRow(T("tuup_aj_d_whoop"), T("tuup_aj_d_whoop_n"), onTap: { open(.dataSources) }).row,
            SetRow(T("ios_health"), T("tuup_aj_d_hc_n"), onTap: { open(.old(.appleHealth)) }).row,
            SetRow(T("tuup_aj_d_apps"), T("tuup_aj_d_apps_n"), onTap: { open(.dataSources) }).row,
        ])
        .alert(T("tuup_aj_d_big"), isPresented: $tooBig) {
            Button(T("tuup_aj_d_try")) { importFile(oversize: true) }
            Button(T("tuup_aj_cancel"), role: .cancel) {}
        } message: { Text(T("tuup_aj_d_big_n")) }
        .background {
            Color.clear.alert(said?.title ?? "", isPresented: Binding(get: { said != nil }, set: { if !$0 { said = nil } }), presenting: said) { _ in Button("OK") {} } message: { Text($0.text) }
        }
    }

    // MARK: What the buttons do

    private var checkpoint: () async -> Bool {
        let repo = model.repo
        return { await repo.checkpointForBackup() }
    }
    private func work(_ job: @escaping @MainActor () async -> Void) {
        guard !busy else { return }
        busy = true
        Task { @MainActor in await job(); busy = false }
    }
    private func pick() {
        Task { @MainActor in
            guard await FolderBackup.pickFolder() != nil else { return }
            // Choosing where to save is asking for the copy: it starts now and repeats every day.
            FolderBackup.autoEnabled = true
            auto = true
            folder = FolderBackup.folderLabel()
            copyNow()
        }
    }
    private func copyNow() {
        work {
            let ok = await FolderBackup.backupNow(checkpoint: checkpoint)
            last = FolderBackup.lastBackupMs
            said = Said(title: T("tuup_aj_d_copy"), text: T(ok ? "tuup_aj_d_done" : "tuup_aj_d_failed"))
        }
    }
    private func chooseCopy() {
        found = FolderBackup.hasFolder ? FolderBackup.listSnapshots() : []
        if found.isEmpty { restoring = "" } else { choosing = true }
    }
    private func restore(_ name: String) {
        guard !name.isEmpty else { importFile(oversize: false); return }
        work { finish(await Task.detached(priority: .utility) { FolderBackup.restore(snapshotNamed: name) }.value) }
    }
    private func importFile(oversize: Bool) { work { finish(await DataBackup.runImport(allowOversize: oversize)) } }
    private func saveFile() { work { finish(await DataBackup.runExport(checkpoint: checkpoint)) } }
    private func finish(_ result: DataBackup.BackupResult) {
        switch result {
        case .cancelled: break
        case .exported, .exportedOversize: said = Said(title: T("tuup_aj_d_file"), text: T("tuup_aj_d_exported"))
        case .imported: said = Said(title: T("tuup_aj_d_restore"), text: T("ios_restored"))
        case .restoreTooLarge: tooBig = true
        case .failure(let message): said = Said(title: T("tuup_aj_d_copy"), text: message)
        }
    }
    private func sheet() {
        work {
            switch await CsvExport.run(repo: model.repo) {
            case .cancelled: break
            case .exported: said = Said(title: T("tuup_aj_d_sheet"), text: T("tuup_aj_d_sheet_ok"))
            case .failure(let message): said = Said(title: T("tuup_aj_d_sheet"), text: T("tuup_aj_d_sheet_bad", message))
            }
        }
    }
}

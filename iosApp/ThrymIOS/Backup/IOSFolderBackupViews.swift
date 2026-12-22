import SwiftUI

extension IOSFolderBackupFailure {
    var text: String {
        switch self {
        case .folderMissing: String(localized: "Der gewählte Ordner wurde gelöscht oder ist nicht mehr da.")
        case .noAccess: String(localized: "Thrym hat keinen Zugriff auf den Ordner.")
        case .diskFull: String(localized: "Es ist kein Speicherplatz mehr frei.")
        case .notResponding: String(localized: "Der Ordner antwortet nicht.")
        case .damaged: String(localized: "Die geschriebene Datei ließ sich nicht fehlerfrei zurücklesen.")
        case .other: String(localized: "Das Backup konnte nicht geschrieben werden.")
        }
    }
}

private extension IOSFolderBackup.State.Folder {
    /// "Auf meinem iPhone" itself has only this internal name.
    var displayName: String {
        name == "File Provider Storage" ? String(localized: "Auf diesem Gerät") : name
    }
}

/// What a folder can and cannot do; shown wherever one is picked.
private struct IOSBackupFolderNote: View {
    var body: some View {
        Text("Ein Ordner, der nur auf diesem Gerät liegt, hilft nicht, wenn das Gerät weg ist. Thrym selbst sendet nichts. Ob der Ordner in eine Cloud übertragen wird, hängt davon ab, welchen du wählst.")
            .font(.geist(.footnote))
            .thrymSecondaryText()
    }
}

/// "Automatische Sicherung" in the settings.
struct IOSFolderBackupSection: View {
    let onChooseFolder: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme
    private let backup = IOSFolderBackup.shared

    fileprivate static let id = "folderBackup"

    var body: some View {
        Section("Automatische Sicherung") {
            if let folder = backup.state.folder {
                LabeledContent("Ordner", value: folder.displayName)
                    .accessibilityIdentifier("backupFolder")
                if let failure = backup.failure {
                    VStack(alignment: .leading, spacing: 4) {
                        Label("Automatische Sicherung fehlgeschlagen", systemImage: "exclamationmark.triangle.fill")
                            .font(.geist(.body, weight: .semibold))
                            .foregroundStyle(theme.palette(for: colorScheme).warning)
                        Text(failure.text)
                            .font(.geist(.subheadline))
                        Text("Thrym versucht es beim nächsten Öffnen der App wieder. Hilft das nicht, wähle den Ordner neu.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("folderBackupFailure")
                }
                Text(backup.lastSuccess.map {
                    String(localized: "Zuletzt gesichert: \($0.formatted(date: .abbreviated, time: .shortened))")
                } ?? String(localized: "Noch nichts gesichert"))
                    .accessibilityIdentifier("lastFolderBackup")
                Button(backup.failure == nil ? "Anderen Ordner wählen" : "Ordner neu wählen", action: onChooseFolder)
                    .accessibilityIdentifier("chooseBackupFolder")
                Button("Ausschalten") { backup.turnOff() }
                    .accessibilityIdentifier("turnOffFolderBackup")
                Text("Im Ordner liegen normale Backups, die „Backup importieren“ wieder einliest. Ältere löscht Thrym selbst, andere Dateien rührt es nicht an. Ausschalten löscht nichts im Ordner.")
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
            } else {
                Text("Nach jedem Training legt Thrym ein Backup in einen Ordner, den du einmal auswählst.")
                Button("Ordner wählen", action: onChooseFolder)
                    .accessibilityIdentifier("chooseBackupFolder")
            }
            IOSBackupFolderNote()
        }
        .id(Self.id)
    }
}

/// The last automatic backup failed. Tapping leads to the settings, where a folder can be picked.
struct IOSFolderBackupFailureCard: View {
    let failure: IOSFolderBackupFailure
    let action: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme

    var body: some View {
        ThrymCard {
            Button(action: action) {
                HStack(spacing: 12) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundStyle(theme.palette(for: colorScheme).warning)
                        .frame(minWidth: 24).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("Automatische Sicherung fehlgeschlagen").font(.geist(.body, weight: .semibold))
                        Text(failure.text).font(.geist(.subheadline)).thrymSecondaryText()
                    }
                    Spacer(minLength: 4)
                    Image(systemName: "chevron.right").font(.caption.weight(.semibold))
                        .thrymSecondaryText().accessibilityHidden(true)
                }
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .foregroundStyle(.primary)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("folderBackupFailureCard")
        }
    }
}

/// Says once what happens to the workouts when the device is lost.
struct IOSFolderBackupHintCard: View {
    let onChooseFolder: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        ThrymCard(title: String(localized: "Trainings automatisch sichern")) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Geht dein Gerät verloren, sind deine Trainings weg, wenn du weder das iCloud-Backup des Geräts noch ein eigenes Backup hast. Thrym kann nach jedem Training eines in einen Ordner legen, den du auswählst.")
                    .font(.geist(.subheadline))
                IOSBackupFolderNote()
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) { buttons }
                    VStack(alignment: .leading, spacing: 8) { buttons }
                }
            }
        }
        .accessibilityIdentifier("folderBackupHint")
    }

    @ViewBuilder private var buttons: some View {
        Button("Ordner wählen", action: onChooseFolder)
            .buttonStyle(.borderedProminent).thrymButtonText()
        Button("Nicht jetzt", action: onDismiss)
            .buttonStyle(.bordered)
    }
}

extension View {
    /// Scrolls the settings to "Automatische Sicherung" for every new `request`.
    func scrollsToFolderBackup(request: Int) -> some View {
        ScrollViewReader { proxy in
            onChange(of: request, initial: true) { _, request in
                guard request > 0 else { return }
                // The first time the list does not have its rows yet. At the top the title
                // of the section would be hidden above its first row.
                Task { proxy.scrollTo(IOSFolderBackupSection.id, anchor: .center) }
            }
        }
    }

    /// Goes back from a screen below the settings when "Automatische Sicherung" is to be shown.
    func closesForFolderBackup() -> some View {
        modifier(IOSClosesForFolderBackup())
    }

    /// The folder picker of the system. `onChosen` runs once the folder is taken over.
    func backupFolderPicker(isPresented: Binding<Bool>, onChosen: @escaping () -> Void = {}) -> some View {
        modifier(IOSBackupFolderPicker(isPresented: isPresented, onChosen: onChosen))
    }
}

private struct IOSClosesForFolderBackup: ViewModifier {
    @Environment(IOSTrainingStore.self) private var training
    @Environment(\.dismiss) private var dismiss

    func body(content: Content) -> some View {
        content.onChange(of: training.folderBackupRequest) { dismiss() }
    }
}

private struct IOSBackupFolderPicker: ViewModifier {
    @Binding var isPresented: Bool
    let onChosen: () -> Void
    @State private var error: String?

    func body(content: Content) -> some View {
        // On its own view: a screen can have other file dialogs and alerts.
        content.background {
            Color.clear
                .fileImporter(isPresented: $isPresented, allowedContentTypes: [.folder]) { result in
                    Task {
                        do {
                            try await IOSFolderBackup.shared.choose(result.get())
                            onChosen()
                        } catch {
                            self.error = error.localizedDescription
                        }
                    }
                }
                .alert(
                    "Ordner konnte nicht übernommen werden",
                    isPresented: Binding(get: { error != nil }, set: { if !$0 { error = nil } }),
                    presenting: error
                ) { _ in
                    Button("OK") {}
                } message: { Text(verbatim: $0) }
        }
    }
}

import Shared
import SwiftUI

/// All internal copies of the training data, newest first. A damaged one is only found when it is
/// restored; the others stay usable.
struct IOSRestorePointsScreen: View {
    @EnvironmentObject private var viewModel: IOSSettingsViewModel
    @Environment(IOSTrainingStore.self) private var training
    @State private var selected: IosSafetyCopy?

    var body: some View {
        Form {
            Section {
                ForEach(viewModel.restorePoints ?? [], id: \.id) { copy in
                    Button { selected = copy } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(copy.date.formatted(date: .abbreviated, time: .shortened))
                                .font(.geist(.body, weight: .semibold))
                            Text(verbatim: "\(copy.reason) · \(ilWorkoutCountText(Int(copy.workoutCount)))")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(.isButton)
                    .accessibilityIdentifier("restorePoint")
                }
            } footer: {
                Text("Die App legt diese Punkte selbst an und löscht alte wieder. Sie liegen nur auf diesem Gerät und gehen verloren, wenn du die App löschst.")
                    .font(.geist(.footnote))
            }
            .thrymListRows()
        }
        .thrymScreenBackground()
        .navigationTitle("Wiederherstellungspunkte")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { viewModel.refreshRestorePoints() }
        .disabled(viewModel.isBusy)
        .confirmationDialog(
            "Vorherige Trainingsdaten wiederherstellen?",
            isPresented: Binding(get: { selected != nil }, set: { if !$0 { selected = nil } }),
            titleVisibility: .visible,
            presenting: selected
        ) { copy in
            Button("Wiederherstellung durchführen", role: .destructive) { viewModel.restore(copy) }
            Button("Abbrechen", role: .cancel) { }
        } message: { copy in
            Text(verbatim: """
            \(copy.date.formatted(date: .abbreviated, time: .shortened)), \(ilWorkoutCountText(Int(copy.workoutCount)))
            \(training.data == nil
                ? String(localized: "Eine nicht lesbare Datei bleibt unter anderem Namen auf dem Gerät.")
                : String(localized: "Der aktuelle Trainingsstand wird zuvor wieder als neuer Wiederherstellungspunkt gesichert."))
            """)
        }
    }
}

extension IosSafetyCopy {
    var date: Date { Date(timeIntervalSince1970: TimeInterval(timestampMillis) / 1_000) }

    /// Why the app saved this copy (`SafetyCopyKind`).
    var reason: String {
        switch kind {
        case "BEFORE_UPGRADE": String(localized: "Vor einem App-Update")
        case "DAILY": String(localized: "Nach einem Training oder Import")
        default: String(localized: "Vor Import, Wiederherstellung oder Zurücksetzen")
        }
    }
}

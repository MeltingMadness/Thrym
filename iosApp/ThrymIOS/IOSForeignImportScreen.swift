import Shared
import SwiftUI

/// Identifies the row whose exercise is being chosen or created.
private struct IOSForeignImportRowKey: Identifiable {
    let id: String
}

/// Review of an import from another app: what would be added, what is skipped and why, and the
/// exercise assignment, which can be changed before "Importieren" merges it into the data.
struct IOSForeignImportReviewScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.colorScheme) private var colorScheme
    @ObservedObject var viewModel: IOSForeignImportViewModel
    @State private var pickerRow: IOSForeignImportRowKey?
    @State private var editorRow: IOSForeignImportRowKey?
    /// The row whose actions are offered.
    @State private var actionRow: IosForeignImportRow?

    var body: some View {
        NavigationStack {
            Group {
                if let review = viewModel.review {
                    content(review)
                } else {
                    ProgressView()
                }
            }
            .thrymScreenBackground()
            .navigationTitle(viewModel.review.map { String(localized: "Import aus \($0.appName)") } ?? "")
            // Large: inline, "Import aus Alpha Progression" did not fit between the two buttons.
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") { viewModel.cancel() }
                        .disabled(viewModel.isBusy)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Importieren") { viewModel.confirmImport() }
                        .disabled(viewModel.isBusy || (viewModel.review?.workoutCount ?? 0) == 0)
                        .accessibilityIdentifier("foreignImportConfirm")
                }
            }
            .overlay {
                if viewModel.isBusy {
                    ProgressView()
                        .padding(22)
                        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
            .alert(item: $viewModel.reviewAlert) { alert in
                Alert(title: Text(alert.title), message: Text(alert.message), dismissButton: .default(Text("OK")))
            }
        }
        .interactiveDismissDisabled(viewModel.isBusy)
        .sheet(item: $pickerRow) { row in
            IOSWorkoutExercisePicker(
                exercises: (store.data?.exercises ?? []).filter { !$0.isArchived }.sortedByDisplayName(),
                excludedIDs: [],
                singleSelection: true
            ) { exercise in
                viewModel.chooseExisting(key: row.id, exerciseId: exercise.id)
            }
        }
        .sheet(item: $editorRow) { row in
            NavigationStack {
                IOSExerciseEditorScreen(
                    exercise: nil,
                    draft: viewModel.draft(for: row.id),
                    onDraft: { draft in viewModel.apply(draft, to: row.id) }
                )
            }
        }
    }

    private func content(_ review: IosForeignImportReview) -> some View {
        List {
            Section("Überblick") {
                if let range = IOSForeignImportTexts.dateRange(review) {
                    LabeledContent("Zeitraum", value: range)
                }
                LabeledContent("Trainings", value: "\(Int(review.workoutCount))")
                LabeledContent("Sätze", value: "\(Int(review.setCount))")
                LabeledContent("Neue eigene Übungen", value: "\(Int(review.newExerciseCount))")
                if review.duplicateWorkoutCount > 0 {
                    Text("\(Int(review.duplicateWorkoutCount)) Trainings sind schon in Thrym und werden übersprungen.")
                        .font(.geist(.footnote))
                        .thrymSecondaryText()
                }
                if review.workoutCount == 0 {
                    Text("Nichts Neues zu importieren.")
                        .font(.geist(.footnote, weight: .semibold))
                }
                Text("Deine vorhandenen Daten bleiben. Vor dem Speichern legt Thrym einen Wiederherstellungspunkt an.")
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
            }
            .thrymListRows()

            if !review.skipped.isEmpty {
                Section("Nicht übernommen") {
                    ForEach(review.skipped, id: \.reason) { skip in
                        Text(IOSForeignImportTexts.skipped(reason: skip.reason, count: Int(skip.count)))
                            .font(.geist(.subheadline))
                    }
                }
                .thrymListRows()
            }

            Section {
                ForEach(review.rows, id: \.key) { row in
                    rowMenu(row)
                }
            } header: {
                Text("Übungen")
            } footer: {
                Text("Tippe auf eine Übung, um zu ändern, wohin ihre Sätze gehen. Unsichere Vorschläge sind markiert.")
            }
            .thrymListRows()
        }
        .listStyle(.insetGrouped)
    }

    private func rowMenu(_ row: IosForeignImportRow) -> some View {
        // The warning colour of the design system: legible as text in both schemes.
        let ink = ThrymSemanticInk.forDark(colorScheme == .dark)
        return Button {
            actionRow = row
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .firstTextBaseline) {
                    Text(verbatim: row.sourceName).font(.geist(.headline)).foregroundStyle(.primary)
                    Spacer(minLength: 8)
                    Text("\(Int(row.setCount)) Sätze").font(.geist(.caption)).thrymSecondaryText()
                }
                Text(verbatim: "→ \(targetName(row))").font(.geist(.subheadline)).foregroundStyle(.primary)
                if row.createsExercise {
                    Text("Neu").font(.geist(.caption, weight: .semibold)).thrymAccentText()
                } else if row.needsCheck {
                    Text("Bitte prüfen").font(.geist(.caption, weight: .semibold)).foregroundStyle(ink.warning)
                }
                if row.isAssisted {
                    Text("Unterstützt: wird mit 0 kg gespeichert, die Unterstützung steht in der Trainingsnotiz.")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .disabled(viewModel.isBusy)
        .accessibilityHint(Text("Zuordnung ändern"))
        // On the row, so the dialog points at it.
        .confirmationDialog(
            row.sourceName,
            isPresented: Binding(
                get: { actionRow?.key == row.key },
                set: { if !$0 { actionRow = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("Übung wählen") { pickerRow = IOSForeignImportRowKey(id: row.key) }
            Button(row.createsExercise ? String(localized: "Neue Übung bearbeiten") : String(localized: "Als eigene Übung anlegen")) {
                editorRow = IOSForeignImportRowKey(id: row.key)
            }
            if row.needsCheck {
                Button("Vorschlag passt") { viewModel.confirmSuggestion(key: row.key) }
            }
            Button("Abbrechen", role: .cancel) {}
        }
        // Only uncertain rows get their own background: a tint over the row of the appearance.
        .thrymListRows(tint: row.needsCheck ? ink.warningFill.opacity(0.14) : nil)
        .accessibilityIdentifier("foreignImportRow.\(row.sourceName)")
    }

    /// Built-in exercises show in the app language, custom and new ones as named.
    private func targetName(_ row: IosForeignImportRow) -> String {
        if row.targetExerciseId >= 0,
           let exercise = store.data?.exercises.first(where: { $0.id == row.targetExerciseId }) {
            return exercise.displayName
        }
        return row.targetName
    }
}

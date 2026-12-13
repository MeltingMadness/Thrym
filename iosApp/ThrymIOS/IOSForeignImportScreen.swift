import Shared
import SwiftUI

/// Identifies the row whose exercise is being chosen or created.
private struct IOSForeignImportRowKey: Identifiable {
    let id: String
}

/// Review of an import from another app: what would be added, what is skipped and why, and the
/// exercise assignment, which can be changed before "Importieren" merges it into the data.
/// For Alpha Progression's plan export it first lists the plans of the file to pick from; the
/// assignment then covers the exercises of the picked plans only.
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
                } else if let planReview = viewModel.planReview {
                    planContent(planReview)
                } else {
                    ProgressView()
                }
            }
            .thrymScreenBackground()
            .navigationTitle(title)
            // Large: inline, "Import aus Alpha Progression" did not fit between the two buttons.
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") { viewModel.cancel() }
                        .thrymToolbarDismiss()
                        .disabled(viewModel.isBusy)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Importieren") { viewModel.confirm() }
                        .disabled(!viewModel.canConfirm)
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
                exercises: (store.data?.exercises ?? [])
                    .filter { !$0.isArchived && (allowsCardio || !$0.isCardio) }
                    .sortedByDisplayName(),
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
                    onDraft: { draft in viewModel.apply(draft, to: row.id) },
                    allowsCardio: allowsCardio
                )
            }
        }
    }

    /// Recorded sets have reps and weight, so only a plan can use cardio exercises.
    private var allowsCardio: Bool { viewModel.planReview != nil }

    private var title: String {
        if let review = viewModel.review {
            return String(localized: "Import aus \(review.appName)")
        }
        if viewModel.planReview != nil {
            // Short: a title does not wrap, "Pläne aus Alpha Progression" was cut off.
            return String(localized: "Planimport")
        }
        return ""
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

    /// The plan review: the plans of the file to pick from, what they become, the hints and the
    /// assignment of their exercises.
    private func planContent(_ review: IosForeignPlanImportReview) -> some View {
        List {
            Section {
                ForEach(review.plans, id: \.index) { plan in
                    planRow(plan)
                }
            } header: {
                Text("Pläne")
            } footer: {
                Text("Der neueste Plan ist ausgewählt. Wähle weitere Pläne, um sie mit zu importieren.")
            }
            .thrymListRows()

            Section("Überblick") {
                if review.selectedPlanCount == 0 {
                    Text("Wähle mindestens einen Plan.")
                        .font(.geist(.footnote, weight: .semibold))
                } else {
                    LabeledContent("Tagespläne", value: "\(Int(review.trainingPlanCount))")
                    LabeledContent("Meta-Pläne", value: "\(Int(review.metaPlanCount))")
                    LabeledContent("Übungen in den Plänen", value: "\(Int(review.planExerciseCount))")
                    LabeledContent("Neue eigene Übungen", value: "\(Int(review.newExerciseCount))")
                }
                Text("Jeder Tag eines Plans wird ein eigener Tagesplan; ein Plan mit mehreren Tagen bekommt dazu einen Meta-Plan, der sie abwechselt. Dauer und Startdatum werden nicht übernommen.")
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
                Text("Deine vorhandenen Daten bleiben. Vor dem Speichern legt Thrym einen Wiederherstellungspunkt an.")
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
            }
            .thrymListRows()

            if !review.notes.isEmpty {
                Section("Hinweise") {
                    ForEach(review.notes, id: \.reason) { note in
                        Text(IOSForeignImportTexts.planNote(reason: note.reason, count: Int(note.count)))
                            .font(.geist(.subheadline))
                    }
                }
                .thrymListRows()
            }

            if !review.rows.isEmpty {
                Section {
                    ForEach(review.rows, id: \.key) { row in
                        rowMenu(row)
                    }
                } header: {
                    Text("Übungen")
                } footer: {
                    Text("Tippe auf eine Übung, um zu ändern, welche Thrym-Übung in den Plänen steht. Unsichere Vorschläge sind markiert.")
                }
                .thrymListRows()
            }
        }
        .listStyle(.insetGrouped)
    }

    /// One plan of the file; tapping it adds it to the import or takes it out.
    private func planRow(_ plan: IosForeignImportPlan) -> some View {
        Button {
            viewModel.togglePlan(index: Int(plan.index))
        } label: {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Image(systemName: plan.isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.geist(.title3))
                    .foregroundStyle(plan.isSelected ? Color.accentColor : Color.secondary)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    // The text colour, not the tint a button label gets: the mark shows the selection.
                    Text(verbatim: plan.name)
                        .font(.geist(.headline))
                        .foregroundStyle(Color.primary)
                    Text(IOSForeignImportTexts.planDetails(plan))
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .contentShape(Rectangle())
        }
        .disabled(viewModel.isBusy)
        .accessibilityLabel(Text(verbatim: IOSForeignImportTexts.planAccessibilityLabel(plan)))
        .accessibilityAddTraits(plan.isSelected ? .isSelected : [])
        .accessibilityHint(Text(plan.isSelected ? "Nimmt den Plan aus dem Import." : "Nimmt den Plan in den Import auf."))
        .accessibilityIdentifier("foreignImportPlan.\(plan.index)")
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
                    Text("Unterstützt: Die Unterstützung wird vom Körpergewicht abgezogen.")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .disabled(viewModel.isBusy)
        .accessibilityLabel(Text(verbatim: IOSForeignImportTexts.rowAccessibilityLabel(row, target: targetName(row))))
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

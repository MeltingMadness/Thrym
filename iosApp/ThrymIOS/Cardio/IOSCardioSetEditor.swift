import Shared
import SwiftUI

/// What the sheet of a cardio block works on. Shared by the running workout and the history.
struct IOSCardioSetEditorContext {
    let exercise: ILExercise
    /// Nil for a further block.
    var stored: ILWorkoutSet?
    /// Start of a further block; a stored one brings its own values.
    var prefill = IOSCardioDraft()
    var distanceHint: IOSCardioDistanceHint?
    let unitSystem: String
    var showsRPE = true
}

/// Corrects a cardio block or adds a further one. What was not touched keeps its exact value.
struct IOSCardioSetEditor: View {
    let context: IOSCardioSetEditorContext
    /// Returns whether the block was saved; the sheet closes only then.
    let onSave: (ILCardioBlock, Double?) async -> Bool
    let onDelete: (() -> Void)?

    @Environment(\.dismiss) private var dismiss
    @State private var draft: IOSCardioDraft
    @State private var rpe: Double?
    @State private var problem: IOSCardioProblem?
    @State private var error: String?
    @State private var isSaving = false
    @FocusState private var focus: CardioField?

    private let format: IOSCardioFormat
    private let initialDraft: IOSCardioDraft

    init(
        context: IOSCardioSetEditorContext,
        onSave: @escaping (ILCardioBlock, Double?) async -> Bool,
        onDelete: (() -> Void)? = nil
    ) {
        self.context = context
        self.onSave = onSave
        self.onDelete = onDelete
        let format = IOSCardioFormat(exercise: context.exercise, unitSystem: context.unitSystem)
        self.format = format
        initialDraft = context.stored?.cardio.map { IOSCardioDraft(block: $0, format: format) } ?? context.prefill
        _draft = State(initialValue: initialDraft)
        _rpe = State(initialValue: context.stored?.rpe)
    }

    private var title: String {
        context.stored == nil ? String(localized: "Weiterer Block") : String(localized: "Block bearbeiten")
    }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section {
                        IOSCardioFields(
                            draft: $draft, format: format, distanceHint: context.distanceHint,
                            focus: $focus, problem: $problem
                        )
                        .padding(.vertical, 4)
                        if context.showsRPE {
                            IOSCardioRPEPicker(rpe: $rpe)
                        }
                    } header: {
                        Text(context.exercise.displayName).textCase(nil)
                    } footer: {
                        Text(IOSCardioFields.hint(isInterval: draft.isInterval))
                    }
                    if let error {
                        Section {
                            Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red)
                        }
                    }
                    if let onDelete {
                        Section {
                            Button("Block löschen", systemImage: "trash", role: .destructive) {
                                dismiss()
                                onDelete()
                            }
                            .disabled(isSaving)
                        }
                    }
                }
                .thrymListRows()
            }
            .scrollDismissesKeyboard(.interactively)
            .thrymScreenBackground()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: draft != initialDraft || rpe != context.stored?.rpe, isBusy: isSaving) { dismiss() }
            .toolbar {
                // Between two text buttons the title would be cut off.
                ToolbarItem(placement: .principal) {
                    Text(title).font(.geist(.headline)).lineLimit(1).minimumScaleFactor(0.7)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(isSaving ? String(localized: "Speichern …") : String(localized: "Speichern")) { Task { await save() } }
                        .disabled(isSaving)
                }
            }
            .modifier(IOSCardioKeyboardBar(focus: $focus, isInterval: draft.isInterval))
        }
    }

    private func save() async {
        guard !isSaving else { return }
        error = nil
        switch draft.read(format: format, stored: context.stored?.cardio) {
        case .failure(let found):
            problem = found
            focus = found.field
        case .success(let block):
            isSaving = true
            defer { isSaving = false }
            if await onSave(block, context.showsRPE ? rpe : context.stored?.rpe) {
                dismiss()
            } else {
                error = String(localized: "Speichern fehlgeschlagen. Bitte erneut versuchen.")
            }
        }
    }
}

/// Effort of a cardio block on the RPE scale, also for those who rate sets by RIR: there are no
/// reps to have in reserve.
struct IOSCardioRPEPicker: View {
    @Binding var rpe: Double?

    var body: some View {
        Picker("RPE (optional)", selection: $rpe) {
            Text("Nicht angegeben").tag(Double?.none)
            ForEach(options, id: \.self) { value in
                Text(value.formatted(.number.precision(.fractionLength(0...2)))).tag(Double?.some(value))
            }
        }
    }

    private var options: [Double] {
        let whole = (1...10).map(Double.init)
        guard let rpe, !whole.contains(rpe) else { return whole }
        return (whole + [rpe]).sorted()
    }
}

/// The number pads have no return key. Only the entry that holds the focus adds the buttons.
struct IOSCardioKeyboardBar: ViewModifier {
    let focus: FocusState<CardioField?>.Binding
    let isInterval: Bool

    func body(content: Content) -> some View {
        content.toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                if let current = focus.wrappedValue {
                    Spacer()
                    if let next = Self.next(after: current, isInterval: isInterval) {
                        Button("Nächstes Feld") { focus.wrappedValue = next }
                    }
                    Button("Fertig") { focus.wrappedValue = nil }
                }
            }
        }
    }

    static func next(after field: CardioField, isInterval: Bool) -> CardioField? {
        let order: [CardioField] = isInterval ? [.rounds, .work, .rest, .distance] : [.time, .distance]
        guard let index = order.firstIndex(of: field), index + 1 < order.count else { return nil }
        return order[index + 1]
    }
}

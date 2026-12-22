import Shared
import SwiftUI

/// What the sheet below edits: how many blocks a cardio exercise has and the target of each.
struct IOSCardioTargetDraft: Equatable {
    var blockCount: Int
    var hasTarget: Bool
    var entry: IOSCardioDraft
    /// The stored blocks have different targets; the fields show the first one.
    let isMixed: Bool
    private let stored: ILCardioBlock?

    init(row: IOSPlanExerciseDraft, format: IOSCardioFormat) {
        let blocks = row.setTargets.compactMap(\.cardio)
        blockCount = row.cardioBlockCount
        stored = blocks.first
        hasTarget = stored != nil
        isMixed = blocks.contains { $0 != blocks.first }
        entry = stored.map { IOSCardioDraft(block: $0, format: format) } ?? IOSCardioDraft()
    }

    /// Fills an empty entry with the usual suggestion: 20 minutes, or 8 rounds of 0:30 and 1:30.
    mutating func suggest(format: IOSCardioFormat, intervals: Bool? = nil) {
        guard entry.isModeEmpty, entry.distance.isEmpty || entry.isInterval else { return }
        let isInterval = intervals ?? format.profile.startsWithIntervals
        let block = isInterval ? CardioPlan.shared.DEFAULT_INTERVALS : CardioPlan.shared.DEFAULT_STEADY
        var suggestion = IOSCardioDraft(block: ILCardioBlock(block), format: format)
        suggestion.distance = entry.distance
        if suggestion.isInterval {
            suggestion.time = entry.time
        } else {
            (suggestion.rounds, suggestion.work, suggestion.rest) = (entry.rounds, entry.work, entry.rest)
        }
        entry = suggestion
    }

    /// The block to save, nil without a target.
    func block(format: IOSCardioFormat) -> Result<ILCardioBlock?, IOSCardioProblem> {
        guard hasTarget else { return .success(nil) }
        return entry.read(format: format, stored: stored).map { $0 }
    }
}

/// Blocks and target of a cardio exercise in a plan. Leaving the sheet changes nothing
/// in the plan, but asks first when something was entered.
struct IOSCardioTargetEditor: View {
    @Environment(\.dismiss) private var dismiss
    let exerciseName: String
    let format: IOSCardioFormat
    let onApply: (_ blockCount: Int, _ block: ILCardioBlock?) -> Void

    private let initial: IOSCardioTargetDraft
    @State private var draft: IOSCardioTargetDraft
    @State private var problem: IOSCardioProblem?
    @FocusState private var focus: CardioField?

    init(
        exerciseName: String,
        row: IOSPlanExerciseDraft,
        format: IOSCardioFormat,
        onApply: @escaping (_ blockCount: Int, _ block: ILCardioBlock?) -> Void
    ) {
        self.exerciseName = exerciseName
        self.format = format
        self.onApply = onApply
        initial = IOSCardioTargetDraft(row: row, format: format)
        _draft = State(initialValue: initial)
    }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section {
                        Stepper(value: $draft.blockCount, in: 1...Int(CardioPlan.shared.MAX_BLOCKS)) {
                            LabeledContent("Blöcke") { Text("\(draft.blockCount)").monospacedDigit() }
                        }
                        Toggle("Mit Ziel", isOn: $draft.hasTarget)
                    } header: {
                        Text(exerciseName).textCase(nil)
                    } footer: {
                        if draft.hasTarget {
                            Text("Zeit und Intervalle stehen im Training schon im Feld. Die Strecke trägst du selbst ein.")
                        }
                    }
                    if draft.hasTarget {
                        Section {
                            IOSCardioFields(draft: $draft.entry, format: format, focus: $focus, problem: $problem)
                                .padding(.vertical, 4)
                        } footer: {
                            VStack(alignment: .leading, spacing: 4) {
                                if draft.isMixed {
                                    Text("Die Blöcke haben verschiedene Ziele. Wenn du etwas änderst, gilt es für alle.")
                                }
                                Text(IOSCardioFields.hint(isInterval: draft.entry.isInterval))
                            }
                        }
                    }
                }
                .thrymListRows()
            }
            .scrollDismissesKeyboard(.interactively)
            .thrymScreenBackground()
            .navigationTitle("Ziel je Block")
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: draft != initial) { dismiss() }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Übernehmen", action: apply) }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("Fertig") { focus = nil }
                }
            }
        }
        .onChange(of: draft.hasTarget) { _, hasTarget in
            problem = nil
            if hasTarget { draft.suggest(format: format) }
        }
        .onChange(of: draft.entry.isInterval) { _, isInterval in
            draft.suggest(format: format, intervals: isInterval)
        }
    }

    private func apply() {
        // Untouched targets stay as they are, also those that differ from block to block.
        guard draft != initial else {
            dismiss()
            return
        }
        switch draft.block(format: format) {
        case .success(let block):
            onApply(draft.blockCount, block)
            dismiss()
        case .failure(let found):
            problem = found
            focus = found.field
        }
    }
}

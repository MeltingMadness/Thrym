import Shared
import SwiftUI

// Replacing the exercise of an open plan slot in a running workout ("Übung ersetzen"): the slot
// keeps its place, target and rest; the sets of the replacement are free sets of that exercise.
// Rules: `ExerciseSwapRules` in `:shared`, store: `SharedStateStore.replaceExercise`.

extension ILTrainingData {
    /// Whether `exerciseID` has a set that counts toward its history in a finished workout other
    /// than `excludingSessionID`, whatever its type. Only then the swap asks "Verlauf übernehmen?".
    func hasCountedHistory(exerciseID: Int64, excludingSessionID: Int64) -> Bool {
        let finished = Set(workoutSessions.filter { $0.endTime != nil && $0.id != excludingSessionID }.map(\.id))
        return workoutSets.contains {
            $0.exerciseId == exerciseID && !$0.excludedFromExerciseHistory && finished.contains($0.sessionId)
        }
    }
}

extension ILTrainingData {
    /// The exercises currently replacing a plan slot of `sessionID`.
    func replacementIDs(of sessionID: Int64) -> Set<Int64> {
        Set(workoutPlanTargets.filter { $0.sessionId == sessionID }.compactMap(\.replacementExerciseId))
    }
}

extension Array where Element == ILWorkoutSet {
    /// "Zählt nicht zum Verlauf von B" when a set of the exercise is kept out of its history.
    func historyExclusionHint(exerciseName: String) -> String? {
        guard contains(where: \.excludedFromExerciseHistory) else { return nil }
        return String(localized: "Zählt nicht zum Verlauf von \(exerciseName)")
    }
}

enum IOSWorkoutReplacement {
    /// The slots of `original` (the planned exercise with the sets logged at its slot) still open
    /// when it is replaced, without weights, percentages or program fields: they belonged to the
    /// planned exercise. Kind, reps and a cardio block stay.
    static func openSlots(of original: IOSWorkoutExerciseRow) -> [ILPlannedSet] {
        let slots = original.loggingSlots, matched = original.matchedSlots
        return slots.indices
            .filter { matched[$0] == nil }
            .map { ILPlannedSet(kind: slots[$0].kind, reps: slots[$0].reps, cardio: slots[$0].cardio) }
    }

    /// The card a set's rest timer belongs to: its plan slot, also for a free set of the exercise
    /// replacing that slot in the same workout, else the added exercise.
    static func restTimerRowKey(for set: ILWorkoutSet, targets: [ILWorkoutPlanTarget]) -> String {
        if let targetID = set.planTargetSnapshotId { return "target-\(targetID)" }
        if let slot = targets.first(where: { $0.sessionId == set.sessionId && $0.replacementExerciseId == set.exerciseId }) {
            return "target-\(slot.id)"
        }
        return "adhoc-\(set.exerciseId)"
    }

    /// Whether picking `exercise` from the list asks "Verlauf übernehmen?": only when it was
    /// trained before and has no free set in this workout yet (`ExerciseSwapRules`). A chip never
    /// asks.
    static func asksHistoryQuestion(exercise: ILExercise, session: ILWorkoutSession, data: ILTrainingData) -> Bool {
        ExerciseSwapRules.shared.asksHistoryQuestion(
            viaAlternativeChip: false,
            existingFreeSetsInSession: data.sets(for: session).contains {
                $0.exerciseId == exercise.id && $0.planTargetSnapshotId == nil
            },
            hasCountedHistory: data.hasCountedHistory(exerciseID: exercise.id, excludingSessionID: session.id)
        )
    }

    /// The chips under a plan slot: while it is replaced the planned exercise first ("Zurück zu
    /// A"), then the plan exercise's alternatives that can replace it now. Left out are archived
    /// exercises, another kind (cardio or strength), the planned and the current exercise and
    /// the ones in `blocked`, which replace another slot. A finished workout has none.
    static func alternativeChips(
        target: ILWorkoutPlanTarget,
        original: ILExercise,
        exercisesByID: [Int64: ILExercise],
        blocked: Set<Int64>,
        sessionActive: Bool
    ) -> [IOSWorkoutAlternativeChip] {
        guard sessionActive else { return [] }
        var seen: Set<Int64> = blocked.union([original.id])
        if let current = target.replacementExerciseId { seen.insert(current) }
        let alternatives = target.alternativeExerciseIds
            .compactMap { exercisesByID[$0] }
            .filter { !$0.isArchived && $0.isCardio == original.isCardio && seen.insert($0.id).inserted }
            .map { IOSWorkoutAlternativeChip(exercise: $0, isOriginal: false) }
        guard target.replacementExerciseId != nil else { return alternatives }
        return [IOSWorkoutAlternativeChip(exercise: original, isOriginal: true)] + alternatives
    }
}

/// A chip under a plan slot: an alternative of the plan exercise, or the planned exercise itself
/// while the slot is replaced.
struct IOSWorkoutAlternativeChip: Identifiable, Equatable {
    let exercise: ILExercise
    let isOriginal: Bool

    var id: Int64 { exercise.id }

    var title: String {
        isOriginal ? String(localized: "Zurück zu \(exercise.displayName)") : exercise.displayName
    }

    var accessibilityLabel: String {
        isOriginal ? title : String(localized: "Zu \(exercise.displayName) wechseln")
    }
}

/// A replaced slot in the finish sheet: what happens to its plan row. The first option is
/// preselected.
struct IOSWorkoutReplacementChoice: Identifiable, Equatable {
    let targetID: Int64
    /// "B statt A"
    let title: String
    let originalName: String
    let replacementName: String
    let options: [ReplacementDecision]

    var id: Int64 { targetID }

    func text(of option: ReplacementDecision) -> String {
        switch option {
        case .rememberAsAlternative: String(localized: "Als Alternative merken")
        case .replaceInPlan: String(localized: "\(originalName) durch \(replacementName) ersetzen")
        default: String(localized: "Nicht ändern")
        }
    }
}

extension IOSWorkoutReplacement {
    /// The replaced slots of `session` to decide on when finishing, in plan order, by the plan as
    /// it is now: a slot whose plan row (same place, same planned exercise) is gone has nothing to
    /// decide. "Ersetzen" is not offered for a slot or plan row with a training max or percentages.
    static func finishChoices(session: ILWorkoutSession, data: ILTrainingData) -> [IOSWorkoutReplacementChoice] {
        let byID = Dictionary(data.exercises.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return data.workoutPlanTargets
            .filter { $0.sessionId == session.id && $0.replacementExerciseId != nil }
            .sorted { ($0.orderIndex, $0.id) < ($1.orderIndex, $1.id) }
            .compactMap { target in
                guard let replacementID = target.replacementExerciseId,
                      let replacement = byID[replacementID],
                      let original = byID[target.exerciseId],
                      let planRow = data.planExercises.first(where: {
                          $0.planId == target.planId && $0.orderIndex == target.orderIndex && $0.exerciseId == target.exerciseId
                      })
                else { return nil }
                let trainingMax = ExerciseSwapRules.shared.isTrainingMaxOrPercentSlot(
                    scheme: target.progression.scheme, setTargets: target.setTargets.shared
                ) || ExerciseSwapRules.shared.isTrainingMaxOrPercentSlot(
                    scheme: planRow.progression.scheme, setTargets: planRow.setTargets.shared
                )
                return IOSWorkoutReplacementChoice(
                    targetID: target.id,
                    title: String(localized: "\(replacement.displayName) statt \(original.displayName)"),
                    originalName: original.displayName,
                    replacementName: replacement.displayName,
                    options: ExerciseSwapRules.shared.decisionOptions(
                        alreadyAlternativeInPlan: planRow.alternativeExerciseIds.contains(replacementID),
                        isTrainingMaxOrPercentSlot: trainingMax
                    )
                )
            }
    }
}

/// The plan slot whose exercise is being replaced from the list.
struct IOSWorkoutReplacementPickerRequest: Identifiable {
    let targetID: Int64
    var id: Int64 { targetID }
}

/// A picked replacement waiting for the answer to "Verlauf übernehmen?".
struct IOSWorkoutPendingReplacement: Equatable {
    let targetID: Int64
    let exercise: ILExercise
}

/// Under the name of a replaced slot: "statt A", whether it counts toward the history, and what
/// was logged with the planned exercise before. VoiceOver hears "B, ersetzt A" on the name. An
/// added exercise whose sets are kept out (B after "Zurück zu A") keeps the history note.
struct IOSWorkoutReplacementLines: View {
    let row: IOSWorkoutExerciseRow

    var body: some View {
        if row.isReplacement || row.showsHistoryExclusionNote {
            VStack(alignment: .leading, spacing: 2) {
                if let replaced = row.replacedExercise {
                    Text("statt \(replaced.displayName)")
                        .font(.geist(.caption, weight: .semibold))
                        .thrymSecondaryText()
                        .accessibilityHidden(true)
                }
                if row.showsHistoryExclusionNote {
                    Text("Zählt nicht zum Verlauf von \(row.exercise.displayName)")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
                if let replaced = row.replacedExercise, row.priorWorkSetCount > 0 {
                    Text("Vorher: \(replaced.displayName) · \(row.priorWorkSetCount) Sätze")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }
}

/// The chips of a plan slot, wrapped to the next line where they do not fit.
struct IOSWorkoutAlternativeChips: View {
    let chips: [IOSWorkoutAlternativeChip]
    let onSelect: (IOSWorkoutAlternativeChip) -> Void

    @Environment(IOSTrainingStore.self) private var store

    var body: some View {
        if !chips.isEmpty {
            IOSButtonRow(spacing: 8) {
                ForEach(chips) { chip in
                    ThrymFilterChip(title: chip.title, isSelected: false) { onSelect(chip) }
                        .accessibilityLabel(chip.accessibilityLabel)
                }
            }
            .disabled(store.isBusy)
        }
    }
}

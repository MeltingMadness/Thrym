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

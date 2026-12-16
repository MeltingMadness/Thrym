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

extension Array where Element == ILWorkoutSet {
    /// "Zählt nicht zum Verlauf von B" when a set of the exercise is kept out of its history.
    func historyExclusionHint(exerciseName: String) -> String? {
        guard contains(where: \.excludedFromExerciseHistory) else { return nil }
        return String(localized: "Zählt nicht zum Verlauf von \(exerciseName)")
    }
}

import Shared
import SwiftUI

/// A stored alternative of a plan exercise as the editor shows it.
struct IOSPlanAlternativeChip: Identifiable, Equatable {
    let id: Int64
    let name: String
    let isArchived: Bool
}

/// Alternatives of a plan exercise: exercises of the same kind the workout offers as chips
/// instead of it. The shared store removes the own exercise and duplicates as well and rejects
/// unknown ones and the other kind; these rules keep the editor from offering them at all.
enum IOSPlanAlternatives {
    /// What the picker offers: the same kind, without the exercise itself and archived ones.
    static func offered(for exerciseID: Int64, isCardio: Bool, in exercises: [ILExercise]) -> [ILExercise] {
        exercises
            .filter { $0.id != exerciseID && !$0.isArchived && $0.isCardio == isCardio }
            .sortedByDisplayName()
    }

    /// `current` with the picked exercises appended in the order they were picked. Skips the
    /// exercise itself, ones already listed, the other kind and archived ones, so an exercise of
    /// the other kind created in the picker does not end up here.
    static func adding(_ picked: [ILExercise], to current: [Int64], exerciseID: Int64, isCardio: Bool) -> [Int64] {
        picked.reduce(into: current) { ids, exercise in
            guard exercise.id != exerciseID, !ids.contains(exercise.id),
                  exercise.isCardio == isCardio, !exercise.isArchived else { return }
            ids.append(exercise.id)
        }
    }

    /// The list to save: order kept, without the exercise itself and later duplicates. Archived
    /// alternatives stay, they are still part of the plan.
    static func sanitized(_ ids: [Int64], exerciseID: Int64) -> [Int64] {
        ids.reduce(into: []) { result, id in
            if id != exerciseID, !result.contains(id) { result.append(id) }
        }
    }

    /// The chips in stored order; an exercise missing from the catalog shows its ID.
    static func chips(_ ids: [Int64], exercises: [ILExercise]) -> [IOSPlanAlternativeChip] {
        ids.map { id in
            let exercise = exercises.first { $0.id == id }
            return IOSPlanAlternativeChip(
                id: id,
                name: exercise?.displayName ?? String(localized: "Übung nicht gefunden (ID \(id))"),
                isArchived: exercise?.isArchived ?? false
            )
        }
    }
}

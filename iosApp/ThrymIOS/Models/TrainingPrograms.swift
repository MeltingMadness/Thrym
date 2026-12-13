import Foundation

// Results of the program queries of `IosTrainingFeature`. The rules are in `:shared`
// (`com.thrym.shared.trainingmax`), see `docs/features/trainingsmaximum.md`.

/// What a start needs to be asked first (`WorkoutStartPreparation`). First come the choices: one of
/// `programIds`, or with `chooseWeek` a week up to `weekCount` with `week` preselected. Then every
/// training max in `missingExerciseIds`.
struct ILWorkoutStartPreparation: Decodable, Equatable {
    var planId: Int64
    var metaPlanId: Int64?
    var programIds: [Int64] = []
    var chooseWeek = false
    var week: Int?
    var weekCount = 1
    var cycle: Int?
    var requiredExerciseIds: [Int64] = []
    var missingExerciseIds: [Int64] = []
    /// Percentages of an exercise without external load: the start is refused.
    var unsupportedExerciseIds: [Int64] = []

    /// Whether the user has to answer something. A start that is refused anyway asks nothing.
    var asks: Bool {
        !programIds.isEmpty || chooseWeek || (unsupportedExerciseIds.isEmpty && !missingExerciseIds.isEmpty)
    }
}

/// A program as it stands now (`ProgramStatus`). `donePlanIds` are its plans done for this week.
struct ILProgramStatus: Decodable, Equatable {
    var metaPlanId: Int64
    var cycle: Int
    var week: Int
    var weekCount: Int
    var donePlanIds: [Int64]
}

/// A suggestion nobody has decided yet (`OpenTrainingMaxSuggestion`). `metaPlanId` is the program
/// whose cycle ended; nil for a suggestion after a single workout.
struct ILOpenTrainingMaxSuggestion: Decodable, Equatable, Identifiable {
    var metaPlanId: Int64?
    var suggestion: ILTrainingMaxSuggestion

    var id: String { "\(metaPlanId ?? 0)-\(suggestion.exerciseId)" }
}

struct ILTrainingMaxSuggestion: Decodable, Equatable {
    enum Change: String, Decodable {
        case increase = "INCREASE"
        case keep = "KEEP"
        case reduce = "REDUCE"
    }

    enum Reason: String, Decodable {
        case cycleCompleted = "CYCLE_COMPLETED"
        case weekMissed = "WEEK_MISSED"
        case weeksMissed = "WEEKS_MISSED"
        case topSetMissing = "TOP_SET_MISSING"
        case repsReached = "REPS_REACHED"
        case stalled = "STALLED"
    }

    var exerciseId: Int64
    var scheme: String
    var currentKg: Double
    var suggested: Change
    var reason: Reason
    var increasedKg: Double
    var reducedKg: Double
    var decisionNotBefore: Int64
    var missedWeeks: Int
    var sourceSessionId: Int64?
    var topSetReps: Int?

    func valueKg(_ change: Change) -> Double {
        switch change {
        case .increase: return increasedKg
        case .keep: return currentKg
        case .reduce: return reducedKg
        }
    }

    var suggestedKg: Double { valueKg(suggested) }

    /// Nothing is preselected with good reason: the user has to choose.
    var needsChoice: Bool { reason == .topSetMissing }
}

extension ILPlannedSet {
    var isWorkSet: Bool { kind != "WARMUP" }
    /// Weight or choice of sets comes from a program; same rule as `TrainingPrograms.usesWeeksOrPercent`.
    var usesWeekOrPercent: Bool { percent != nil || week != nil }
}

extension ILTrainingData {
    /// Same rule as `currentTrainingMax` in `:shared`.
    func currentTrainingMax(exerciseID: Int64) -> ILTrainingMax? {
        trainingMaxes
            .filter { $0.exerciseId == exerciseID }
            .max { ($0.recordedAt, $0.id) < ($1.recordedAt, $1.id) }
    }

    /// Whether any plan has weeks or percentages. Without one a start never asks anything.
    var hasPrograms: Bool {
        planExercises.contains { $0.progression.scheme == "TM_CYCLE" || $0.setTargets.contains(where: \.usesWeekOrPercent) }
    }

    func exerciseName(_ id: Int64) -> String {
        exercises.first { $0.id == id }?.displayName ?? String(localized: "Übung")
    }
}

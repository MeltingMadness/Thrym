import Foundation

/// What a meta-plan shows on top if its plans go by weeks or by a training max.
struct IOSMetaPlanProgram: Equatable {
    /// Where a workout stands in the current week.
    enum WorkoutState: Equatable {
        case open, done, skipped

        var systemImage: String {
            switch self {
            case .open: return "circle"
            case .done: return "checkmark.circle.fill"
            case .skipped: return "forward.end.fill"
            }
        }

        var spoken: String {
            switch self {
            case .open: return String(localized: "Diese Woche noch offen")
            case .done: return String(localized: "Diese Woche erledigt")
            case .skipped: return String(localized: "Diese Woche übersprungen")
            }
        }
    }

    struct Week: Equatable {
        let number: Int
        let count: Int
        let cycle: Int
        /// By plan id.
        let states: [Int64: WorkoutState]

        /// "Woche 2 von 3 · Zyklus 4"
        var title: String { String(localized: "Woche \(number) von \(count) · Zyklus \(cycle)") }

        /// "1 von 3 Workouts erledigt"; a skipped one is done for this week as well.
        var progress: String {
            String(localized: "\(states.values.filter { $0 != .open }.count) von \(states.count) Workouts erledigt")
        }
    }

    /// The training max of one exercise of the program.
    struct TrainingMax: Identifiable, Equatable {
        let exerciseID: Int64
        let name: String
        /// Every stored value, the current one first.
        let history: [ILTrainingMax]
        /// Other exercises of the program that take their weights from this one.
        let dependents: [String]

        var id: Int64 { exerciseID }
        var currentKg: Double? { history.first?.valueKg }
    }

    /// Nil for a program that is the same every week.
    let week: Week?
    /// In the order of the plans; empty for a program without percentages.
    let trainingMaxes: [TrainingMax]
    let suggestionCount: Int

    /// Nil for a meta-plan that is no program. It then looks as it always did.
    init?(
        entry: IOSMetaPlanEntry,
        data: ILTrainingData,
        statuses: [ILProgramStatus],
        suggestions: [ILOpenTrainingMaxSuggestion]
    ) {
        let status = statuses.first { $0.metaPlanId == entry.id && $0.weekCount > 1 }
        let users = Self.trainingMaxUsers(workouts: entry.workouts, data: data)
        guard status != nil || !users.isEmpty else { return nil }

        week = status.map { status in
            Week(
                number: status.week,
                count: status.weekCount,
                cycle: status.cycle,
                states: Dictionary(entry.workouts.map { workout in
                    let isDone = status.donePlanIds.contains(workout.id)
                    return (workout.id, isDone ? data.lastRotationEvent(planID: workout.id, metaPlanID: entry.id) : .open)
                }, uniquingKeysWith: { first, _ in first })
            )
        }
        trainingMaxes = users.map { exerciseID, users in
            TrainingMax(
                exerciseID: exerciseID,
                name: data.exerciseName(exerciseID),
                history: data.trainingMaxes
                    .filter { $0.exerciseId == exerciseID }
                    .sorted { ($0.recordedAt, $0.id) > ($1.recordedAt, $1.id) },
                dependents: users.filter { $0 != exerciseID }.map(data.exerciseName)
            )
        }
        suggestionCount = IOSTrainingMaxReview.suggestions(suggestions, scope: .program(entry.id), data: data).count
    }

    /// The exercises whose training max the workouts use, each with the exercises that use it.
    private static func trainingMaxUsers(workouts: [ILTrainingPlan], data: ILTrainingData) -> [(Int64, [Int64])] {
        var result: [(Int64, [Int64])] = []
        for workout in workouts {
            let exercises = data.planExercises
                .filter { $0.planId == workout.id }
                .sorted { ($0.orderIndex, $0.id) < ($1.orderIndex, $1.id) }
            for exercise in exercises {
                for set in exercise.setTargets where set.percent != nil {
                    let id = set.percentOfExerciseId ?? exercise.exerciseId
                    if let index = result.firstIndex(where: { $0.0 == id }) {
                        if !result[index].1.contains(exercise.exerciseId) { result[index].1.append(exercise.exerciseId) }
                    } else {
                        result.append((id, [exercise.exerciseId]))
                    }
                }
            }
        }
        return result
    }
}

private extension ILTrainingData {
    /// Whether a workout that is done for this week was trained or skipped last.
    func lastRotationEvent(planID: Int64, metaPlanID: Int64) -> IOSMetaPlanProgram.WorkoutState {
        let trained = workoutSessions
            .filter { $0.planId == planID && $0.metaPlanId == metaPlanID && $0.endTime != nil && $0.isDeload != true }
            .map(\.startTime).max()
        let skipped = metaPlanSkips
            .filter { $0.trainingPlanId == planID && $0.metaPlanId == metaPlanID }
            .map(\.skippedAt).max()
        guard let skipped else { return .done }
        return trained.map { $0 >= skipped } == true ? .done : .skipped
    }
}

extension IOSTrainingStore {
    /// The programs among `entries` by meta-plan id. Without one nothing is asked of the core.
    func programs(of entries: [IOSMetaPlanEntry]) -> [Int64: IOSMetaPlanProgram] {
        guard let data, data.hasPrograms || !data.trainingMaxes.isEmpty else { return [:] }
        let statuses = programStatuses
        let suggestions = trainingMaxSuggestions
        return Dictionary(uniqueKeysWithValues: entries.compactMap { entry in
            IOSMetaPlanProgram(entry: entry, data: data, statuses: statuses, suggestions: suggestions).map { (entry.id, $0) }
        })
    }

    /// The chosen week begins anew, all its workouts are open again. The cycle stays.
    func setProgramWeek(_ week: Int, metaPlanID: Int64) async -> Bool {
        await command("metaplan.setWeek", fields: ["metaPlanId": metaPlanID, "week": week])
    }
}

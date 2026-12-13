import Foundation

/// One choice of the filter in the exercise library and in the exercise picker. Cardio exercises
/// have a muscle group too, but they are only found under "Cardio".
enum IOSExerciseGroup: Hashable, CaseIterable, Identifiable {
    case cardio
    case muscle(String)

    static var allCases: [IOSExerciseGroup] { [.cardio] + ILMuscleGroups.selectable.map(IOSExerciseGroup.muscle) }

    var id: Self { self }

    var title: String {
        switch self {
        case .cardio: String(localized: "Cardio")
        case .muscle(let code): ILMuscleGroups.displayName(code)
        }
    }

    func contains(_ exercise: ILExercise) -> Bool {
        switch self {
        case .cardio: exercise.isCardio
        case .muscle(let code): !exercise.isCardio && ILMuscleGroups.code(exercise.primaryMuscleGroup) == code
        }
    }
}

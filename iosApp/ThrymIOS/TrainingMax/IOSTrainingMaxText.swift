import Foundation

/// Texts around the training max that several screens share.
enum IOSTrainingMaxText {
    /// "85 %" or "85%", depending on the locale; also "87,5 %".
    static func percent(_ value: Double) -> String {
        (value / 100).formatted(.percent.precision(.fractionLength(0...1)))
    }

    static func weight(_ kilograms: Double, unitSystem: String) -> String {
        iosWorkoutDisplayWeight(kilograms: kilograms, unitSystem: unitSystem)
    }

    /// "3+" for as many reps as possible, else "3".
    static func reps(_ reps: Int, amrap: Bool) -> String {
        amrap ? "\(reps)+" : "\(reps)"
    }

    /// "127,5 → 130 kg"
    static func change(from currentKg: Double, to valueKg: Double, unitSystem: String) -> String {
        let current = iosWorkoutDecimal(IOSWeight.display(kg: currentKg, unit: unitSystem))
        return "\(current) → \(weight(valueKg, unitSystem: unitSystem))"
    }

    /// Why a new value is suggested. `topSetMinimum` and `stallThreshold` come from the plan target
    /// the suggestion is based on.
    static func reason(
        _ suggestion: ILTrainingMaxSuggestion,
        topSetMinimum: Int?,
        stallThreshold: Int?
    ) -> String {
        switch suggestion.reason {
        case .cycleCompleted: return String(localized: "In allen Wochen geschafft")
        case .weekMissed, .weeksMissed: return String(localized: "\(max(1, suggestion.missedWeeks)) Wochen verfehlt")
        case .topSetMissing: return String(localized: "In mindestens einer Woche fehlt der schwerste Satz. Entscheide selbst.")
        case .repsReached:
            guard let reps = suggestion.topSetReps, let topSetMinimum else { return String(localized: "Alle Sätze geschafft") }
            return String(localized: "\(reps) Wdh. im \(self.reps(topSetMinimum, amrap: true))-Satz")
        case .stalled: return String(localized: "\(stallThreshold ?? 2) Trainings in Folge ohne Steigerung")
        }
    }
}

extension ILWorkoutPlanTarget {
    /// Minimum of the set that decides about the training max: as many reps as possible at the
    /// highest percentage of the own one (`TrainingMaxSuggestions.controllingTarget`).
    var controllingMinimum: Int? {
        setTargets
            .filter {
                $0.isWorkSet && $0.amrap && $0.percent != nil
                    && ($0.percentOfExerciseId == nil || $0.percentOfExerciseId == exerciseId)
            }
            .max { ($0.percent ?? 0) < ($1.percent ?? 0) }?
            .reps
    }
}

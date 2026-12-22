import XCTest
@testable import ThrymIOS

/// The rows of the plan editor: what they keep, show and refuse.
final class PlanExerciseDraftTests: XCTestCase {
    private func row(
        weightKg: Double = 60, reps: Int = 8, superset: Int? = nil, category: String = "LANGHANTEL",
        progression: ILProgressionConfig = ILProgressionConfig(), unitSystem: String = "METRIC"
    ) -> IOSPlanExerciseDraft {
        IOSPlanExerciseDraft(
            record: ILPlanExercise(
                exerciseId: 1, supersetGroupId: superset, targetSets: 3, targetReps: reps, targetWeightKg: weightKg,
                progression: progression
            ),
            category: category,
            unitSystem: unitSystem
        )
    }

    private func saved(_ row: IOSPlanExerciseDraft, unitSystem: String) throws -> ILPlanExercise {
        try row.record(planID: 1, orderIndex: 0, exerciseName: "Kniebeuge", unitSystem: unitSystem).get()
    }

    // MARK: - Target weight

    /// An open suggestion and the row of successes compare the target exactly.
    func testAnUntouchedTargetWeightIsSavedExactly() throws {
        for kilograms in [100, 83.9145884, -20.3] {
            let row = row(weightKg: kilograms, category: kilograms < 0 ? "ASSISTIERT" : "LANGHANTEL", unitSystem: "IMPERIAL")
            XCTAssertEqual(try saved(row, unitSystem: "IMPERIAL").targetWeightKg, kilograms)
        }
    }

    func testAnEditedTargetWeightIsConverted() throws {
        var row = row(weightKg: 100, unitSystem: "IMPERIAL")
        row.targetWeight = "225"
        XCTAssertEqual(try saved(row, unitSystem: "IMPERIAL").targetWeightKg, IOSWeight.kilograms(value: 225, unit: "LB"))
        row.targetWeight = ""
        XCTAssertEqual(try saved(row, unitSystem: "IMPERIAL").targetWeightKg, 0)
    }

    /// The same field in the history and in the editor of a suggestion.
    func testAnUntouchedWeightFieldKeepsTheStoredWeight() {
        let entry = IOSWeightEntry(category: "LANGHANTEL", prefilledKg: 100)
        let text = IOSWeightEntry.text(kilograms: 100, unitSystem: "IMPERIAL")
        XCTAssertEqual(entry.kilograms(text: text, unitSystem: "IMPERIAL"), 100)
        XCTAssertEqual(entry.kilograms(text: "225", unitSystem: "IMPERIAL"), IOSWeight.kilograms(value: 225, unit: "LB"))
        XCTAssertNil(entry.kilograms(text: "", unitSystem: "IMPERIAL"))
        XCTAssertNil(entry.kilograms(text: "-5", unitSystem: "IMPERIAL"))
    }

    func testUntouchedSetTargetsKeepTheirExactWeight() throws {
        let sets = [ILPlannedSet(reps: 5, weightKg: 100), ILPlannedSet(reps: 5, weightKg: 80)]
        let draft = IOSSetTargetsDraft(sets: sets, category: "LANGHANTEL", unitSystem: "IMPERIAL")
        XCTAssertEqual(try draft.targets(ownExerciseID: 1, unitSystem: "IMPERIAL").get().map(\.weightKg), [100, 80])
    }
}

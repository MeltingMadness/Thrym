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

    // MARK: - Double progression

    func testDoubleProgressionNeedsTheTargetRepsInItsRange() throws {
        var row = row(reps: 5)
        row.progression.scheme = .double // 8 to 12

        guard case .failure(let error) = row.record(planID: 1, orderIndex: 0, exerciseName: "Kniebeuge", unitSystem: "METRIC") else {
            return XCTFail("5 reps are outside of 8 to 12")
        }
        let reason = String(localized: "Die Zielwiederholungen müssen zwischen Min-Reps und Max-Reps liegen.")
        XCTAssertEqual(error.message, "Kniebeuge: \(reason)")

        row.targetReps = "8"
        XCTAssertEqual(try saved(row, unitSystem: "METRIC").progression.minReps, 8)
        row.targetReps = "12"
        XCTAssertEqual(try saved(row, unitSystem: "METRIC").progression.maxReps, 12)
        row.targetReps = "13"
        XCTAssertThrowsError(try saved(row, unitSystem: "METRIC"))
    }

    /// Like Android: the range starts at the target.
    func testTheRepRangeIsOfferedFromTheTargetReps() {
        var fresh = IOSProgressionDraft()
        fresh.choose(.double, targetReps: 5)
        XCTAssertEqual([fresh.minReps, fresh.maxReps], ["5", "7"])
        fresh.maxReps = "9"
        fresh.choose(.linear, targetReps: 5)
        fresh.choose(.double, targetReps: 5)
        XCTAssertEqual([fresh.minReps, fresh.maxReps], ["5", "9"], "a typed range stays")

        var stored = IOSProgressionDraft(record: ILProgressionConfig(scheme: "DOUBLE", minReps: 6, maxReps: 10))
        stored.choose(.linear, targetReps: 8)
        stored.choose(.double, targetReps: 8)
        XCTAssertEqual([stored.minReps, stored.maxReps], ["6", "10"])
    }

    // MARK: - Supersets

    func testSupersetsThatWereBrokenUpLoseTheirLabel() {
        var rows = [row(superset: 1), row(), row(superset: 1)]
        rows.normalizeSupersets()
        XCTAssertEqual(rows.map(\.supersetGroupID), [nil, nil, nil])
    }

    func testRemainingSupersetsAreNumberedInPlanOrder() {
        var rows = [row(superset: 4), row(superset: 4), row(superset: 2), row(superset: 3), row(superset: 3)]
        rows.normalizeSupersets()
        XCTAssertEqual(rows.map(\.supersetGroupID), [1, 1, nil, 2, 2])
    }
}

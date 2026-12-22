import XCTest
@testable import ThrymIOS

/// What the workout list and the details of a workout show and accept.
final class HistoryScreenTests: XCTestCase {
    private func set(_ id: Int64, exercise: Int64, number: Int, at completedAt: Int64, type: String = "NORMAL") -> ILWorkoutSet {
        ILWorkoutSet(id: id, sessionId: 1, exerciseId: exercise, setNumber: number, reps: 5, weightKg: 60, setType: type, completedAt: completedAt)
    }

    func testExercisesOfAWorkoutFollowTheirFirstSet() {
        // A custom exercise first, then a built-in one, and its last set after that.
        let sets = [
            set(1, exercise: 900, number: 1, at: 100),
            set(2, exercise: 4, number: 1, at: 200),
            set(3, exercise: 900, number: 2, at: 300)
        ]

        let groups = IOSHistoryExerciseGroup.groups(of: sets.reversed())

        XCTAssertEqual(groups.map(\.exerciseID), [900, 4])
        XCTAssertEqual(groups.first?.sets.map(\.id), [1, 3])
        XCTAssertTrue(IOSHistoryExerciseGroup.groups(of: []).isEmpty)
    }

    func testADeletedPlanNoLongerFiltersTheHistory() {
        let plans = [ILTrainingPlan(id: 2, name: "Push", createdAt: 1)]

        XCTAssertEqual(IOSHistoryPlanFilter.active(2, plans: plans), 2)
        XCTAssertNil(IOSHistoryPlanFilter.active(nil, plans: plans))
        XCTAssertNil(IOSHistoryPlanFilter.active(3, plans: plans))
    }
}

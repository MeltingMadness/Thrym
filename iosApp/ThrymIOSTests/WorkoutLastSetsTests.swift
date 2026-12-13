import XCTest
@testable import ThrymIOS

/// The line "Letztes Training: …" of the exercise card.
final class WorkoutLastSetsTests: XCTestCase {
    func testSummaryNamesTheLastWorkSet() {
        let last = ILWorkoutSet(id: 3, setNumber: 3, reps: 7, weightKg: 60, setType: "NORMAL", completedAt: 300)
        let sets = [
            ILWorkoutSet(id: 1, setNumber: 1, reps: 10, weightKg: 20, setType: "WARMUP", completedAt: 100),
            ILWorkoutSet(id: 2, setNumber: 2, reps: 8, weightKg: 60, setType: "NORMAL", completedAt: 200),
            last,
            ILWorkoutSet(id: 4, setNumber: 4, reps: 12, weightKg: 45, setType: "DROP_SET", completedAt: 400)
        ]
        let value = iosSetValueText(set: last, unitSystem: "METRIC", addedLoad: false)
        XCTAssertEqual(
            IOSWorkoutLastSets.summary(of: sets, unitSystem: "METRIC", addedLoad: false),
            String(localized: "Letztes Training: \(value)")
        )
    }

    func testWithoutAWorkSetTheSummaryNamesNoValue() {
        let sets = [ILWorkoutSet(id: 1, setNumber: 1, reps: 10, weightKg: 20, setType: "WARMUP", completedAt: 100)]
        XCTAssertEqual(
            IOSWorkoutLastSets.summary(of: sets, unitSystem: "METRIC", addedLoad: false),
            String(localized: "Letztes Training")
        )
    }
}

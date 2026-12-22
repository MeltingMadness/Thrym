import XCTest
@testable import ThrymIOS

/// What the summary of a finished workout counts and remembers.
final class WorkoutSummaryTests: XCTestCase {
    /// A deleted, reset or imported workout frees its id. The next one with it is celebrated again.
    func testAReusedWorkoutIDIsAnotherWorkout() {
        let first = ILWorkoutSession(id: 3, startTime: 1_000)
        XCTAssertNotEqual(first.instanceKey, ILWorkoutSession(id: 3, startTime: 2_000).instanceKey)
        XCTAssertNotEqual(first.instanceKey, ILWorkoutSession(id: 4, startTime: 1_000).instanceKey)
        // Finishing or renaming it changes nothing.
        XCTAssertEqual(first.instanceKey, ILWorkoutSession(id: 3, startTime: 1_000, endTime: 5_000, name: "Push").instanceKey)
    }

    /// The running workout, the celebration and the summary show the volume the history shows later.
    func testVolumeLeavesWarmUpsOut() {
        let sets = [
            ILWorkoutSet(id: 1, reps: 10, weightKg: 40, setType: "WARMUP"),
            ILWorkoutSet(id: 2, reps: 10, weightKg: 40, isWarmup: true),
            ILWorkoutSet(id: 3, reps: 5, weightKg: 100, setType: "NORMAL"),
            ILWorkoutSet(id: 4, reps: 4, weightKg: 100, setType: "FAILURE"),
            ILWorkoutSet(id: 5, reps: 10, weightKg: 50, setType: "BACKOFF"),
        ]
        XCTAssertEqual(sets.workVolumeKg, 1_400)
        XCTAssertEqual([ILWorkoutSet]().workVolumeKg, 0)
    }
}

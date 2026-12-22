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
}

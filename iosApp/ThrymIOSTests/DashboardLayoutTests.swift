import XCTest
@testable import ThrymIOS

final class DashboardLayoutTests: XCTestCase {
    func testOpenItemsAreOrderedAndAbsentWhenNothingIsPending() {
        XCTAssertEqual(IOSDashboardLayout.openItems(pendingProgressions: 0, deloadSuggested: false, activeDeloadMode: "NONE", hasTrend: true, hasComeback: false), [])
        XCTAssertEqual(IOSDashboardLayout.openItems(pendingProgressions: 2, deloadSuggested: true, activeDeloadMode: "NONE", hasTrend: true, hasComeback: true), [.progression, .deload, .comeback])
    }

    func testDeloadIncludesActiveModeAndSuggestionButRequiresTrendForSheet() {
        for (suggested, mode) in [(true, "NONE"), (false, "HALVE_SET_VOLUME")] {
            XCTAssertEqual(IOSDashboardLayout.openItems(pendingProgressions: 0, deloadSuggested: suggested, activeDeloadMode: mode, hasTrend: true, hasComeback: false), [.deload])
            XCTAssertEqual(IOSDashboardLayout.openItems(pendingProgressions: 0, deloadSuggested: suggested, activeDeloadMode: mode, hasTrend: false, hasComeback: false), [])
        }
    }

    /// `deloadActive` of the trend only says that the last evaluated workout was a deload, so the
    /// row does not know it.
    func testNoDeloadRowAfterTheDeloadModeWasSwitchedOff() {
        XCTAssertEqual(IOSDashboardLayout.openItems(pendingProgressions: 0, deloadSuggested: false, activeDeloadMode: "NONE", hasTrend: true, hasComeback: false), [])
    }

    func testTheBackupHintComesOnceAfterThreeWorkoutsAndNeverWithAFailure() {
        func item(_ finished: Int, running: Bool = false, state: IOSFolderBackup.State = .init(),
                  failure: IOSFolderBackupFailure? = nil) -> IOSDashboardBackupItem? {
            var sessions = (0..<finished).map { ILWorkoutSession(id: Int64($0) + 1, startTime: 0, endTime: 100) }
            if running { sessions.append(ILWorkoutSession(id: 99, startTime: 200)) }
            return IOSDashboardLayout.backupItem(state: state, failure: failure, sessions: sessions)
        }
        let folder = IOSFolderBackup.State.Folder(name: "Backups", deviceTag: "abc123")

        XCTAssertNil(item(2))
        XCTAssertEqual(item(3), .hint)
        XCTAssertNil(item(3, running: true))
        XCTAssertNil(item(2, running: true))
        XCTAssertNil(item(3, state: .init(isHintAnswered: true)))
        XCTAssertNil(item(3, state: .init(folder: folder)))
        XCTAssertEqual(item(3, failure: .folderMissing), .failure(.folderMissing))
    }

    func testMusclesPutPlannedFirstAndExpandWithoutLosingAny() {
        func muscle(_ name: String, _ planned: Bool?) -> ILMuscleGroupContext {
            ILMuscleGroupContext(muscleGroup: name, lastTrainedEpochMillis: nil, setsInWindow: 3, setsToday: 0, soreness: nil, flags: [], plannedToday: planned)
        }
        let muscles = [muscle("a", false), muscle("b", true), muscle("c", nil), muscle("d", true), muscle("e", false), muscle("f", true)]
        XCTAssertEqual(IOSDashboardLayout.orderedMuscles(muscles, expanded: false).map(\.muscleGroup), ["b", "d", "f", "a"])
        XCTAssertEqual(IOSDashboardLayout.orderedMuscles(muscles, expanded: true).map(\.muscleGroup), ["b", "d", "f", "a", "c", "e"])
        XCTAssertTrue(IOSDashboardLayout.orderedMuscles([], expanded: false).isEmpty)
        let stale = ILMuscleGroupContext(muscleGroup: "stale", lastTrainedEpochMillis: 1, setsInWindow: 0, setsToday: 0, soreness: nil, flags: [], plannedToday: false)
        XCTAssertTrue(IOSDashboardLayout.orderedMuscles([stale], expanded: true).isEmpty)
        XCTAssertEqual(IOSDashboardLayout.orderedMuscles(Array(muscles.prefix(2)), expanded: false).count, 2)
    }
}

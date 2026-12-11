import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// The rest timer on the lock screen and in the Dynamic Island: when the Live Activity starts,
/// changes and ends, and when the end-of-rest notification is scheduled. ActivityKit and the
/// notification center are replaced by recording fakes.
@MainActor
final class RestTimerLockScreenTests: XCTestCase {
    private let start = Date(timeIntervalSince1970: 1_800_000_000)
    private var now = Date(timeIntervalSince1970: 1_800_000_000)
    private var activities: FakeActivities!
    private var notifications: FakeNotifications!
    private var lockScreen: IOSRestTimerLockScreen!

    override func setUp() async throws {
        try await super.setUp()
        now = start
        activities = FakeActivities()
        notifications = FakeNotifications()
        lockScreen = IOSRestTimerLockScreen(activities: activities, notifications: notifications) { [unowned self] in now }
    }

    private func countdown(_ key: String = "planned-1", name: String = "Bankdrücken", nextSet: Int = 2, seconds: Int = 90, startedAt: Date? = nil) -> LockScreenRestTimerCandidate {
        LockScreenRestTimerCandidate(
            key: key,
            exerciseName: name,
            nextSetNumber: Int32(nextSet),
            startEpochMillis: IOSRestTimerLockScreen.millis(startedAt ?? start),
            durationSeconds: Int32(seconds)
        )
    }

    private func countUp(_ key: String = "planned-1") -> LockScreenRestTimerCandidate {
        LockScreenRestTimerCandidate(
            key: key,
            exerciseName: "Kniebeuge",
            nextSetNumber: 3,
            startEpochMillis: IOSRestTimerLockScreen.millis(start),
            durationSeconds: 0
        )
    }

    func testFirstRestStartsTheActivityAndSchedulesTheEndSignal() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)

        XCTAssertEqual(activities.started.count, 1)
        let started = activities.started[0]
        XCTAssertEqual(started.sessionID, 7)
        XCTAssertEqual(started.state.key, "planned-1")
        XCTAssertEqual(started.state.exerciseName, "Bankdrücken")
        XCTAssertEqual(started.state.nextSetNumber, 2)
        XCTAssertEqual(started.state.endDate, start.addingTimeInterval(90))
        XCTAssertFalse(started.state.isFinished)
        XCTAssertEqual(started.staleDate, start.addingTimeInterval(90))
        XCTAssertEqual(notifications.authorizationRequests, 1)
        XCTAssertEqual(notifications.scheduled.map(\.date), [start.addingTimeInterval(90)])
    }

    func testAdjustingTheRestUpdatesInsteadOfStartingAgain() {
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 90)], enabled: true)
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 120)], enabled: true)

        XCTAssertEqual(activities.started.count, 1)
        XCTAssertEqual(activities.updates.last?.state.endDate, start.addingTimeInterval(120))
        XCTAssertEqual(notifications.scheduled.map(\.date).last, start.addingTimeInterval(120))
        XCTAssertEqual(notifications.authorizationRequests, 1)
    }

    func testUnchangedInputSchedulesTheNotificationOnlyOnce() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)

        XCTAssertEqual(notifications.scheduled.count, 1)
    }

    func testSkippingEndsTheActivityImmediatelyAndCancelsTheSignal() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        now = start.addingTimeInterval(20)
        lockScreen.sync(sessionID: 7, candidates: [], enabled: true)

        XCTAssertEqual(activities.ended.count, 1)
        XCTAssertNil(activities.ended[0].finalState)
        XCTAssertNil(activities.ended[0].dismissAt)
        XCTAssertEqual(notifications.cancelCount, 1)
    }

    func testRunOutRestShowsRestOverBriefly() {
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 60)], enabled: true)
        now = start.addingTimeInterval(62)
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 60)], enabled: true)

        XCTAssertEqual(activities.ended.count, 1)
        let end = activities.ended[0]
        XCTAssertEqual(end.finalState?.isFinished, true)
        XCTAssertEqual(end.dismissAt, start.addingTimeInterval(60 + 15))
    }

    func testRestOverIsNotShownWhenItsTimeHasAlreadyPassed() {
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 60)], enabled: true)
        now = start.addingTimeInterval(600)
        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 60)], enabled: true)

        XCTAssertEqual(activities.ended.count, 1)
        XCTAssertNil(activities.ended[0].finalState)
    }

    func testCountUpRestShowsWithoutEndAndWithoutSignal() {
        lockScreen.sync(sessionID: 7, candidates: [countUp()], enabled: true)

        XCTAssertEqual(activities.started.count, 1)
        XCTAssertNil(activities.started[0].state.endDate)
        XCTAssertNil(activities.started[0].staleDate)
        XCTAssertTrue(notifications.scheduled.isEmpty)
    }

    func testRunningCountdownWinsOverCountUp() {
        lockScreen.sync(sessionID: 7, candidates: [countUp("planned-2"), countdown("planned-1")], enabled: true)

        XCTAssertEqual(activities.started.first?.state.key, "planned-1")
    }

    func testSwitchedOffSettingShowsNothingAndRemovesTheActivity() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: false)
        XCTAssertTrue(activities.started.isEmpty)
        XCTAssertTrue(notifications.scheduled.isEmpty)
        XCTAssertEqual(notifications.authorizationRequests, 0)

        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: false)
        XCTAssertEqual(activities.ended.count, 1)
        XCTAssertNil(activities.ended[0].finalState)
        XCTAssertEqual(notifications.cancelCount, 1)
    }

    func testLiveActivitiesSwitchedOffStillGiveTheEndSignal() {
        activities.activitiesEnabled = false
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)

        XCTAssertTrue(activities.started.isEmpty)
        XCTAssertEqual(notifications.scheduled.count, 1)
    }

    func testFailedStartTriesAgainAtTheNextChange() {
        activities.failStart = true
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        XCTAssertTrue(activities.started.isEmpty)

        activities.failStart = false
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        XCTAssertEqual(activities.started.count, 1)
    }

    func testFinishedWorkoutEndsEverything() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        lockScreen.reconcile(activeSessionID: nil)

        XCTAssertEqual(activities.ended.count, 1)
        XCTAssertNil(activities.ended[0].finalState)
        XCTAssertEqual(notifications.cancelCount, 1)
    }

    func testReconcileKeepsTheRestOfTheRunningWorkout() {
        lockScreen.sync(sessionID: 7, candidates: [countdown()], enabled: true)
        lockScreen.reconcile(activeSessionID: 7)

        XCTAssertTrue(activities.ended.isEmpty)
        XCTAssertEqual(notifications.cancelCount, 0)
    }

    func testActivityFromBeforeARestartIsUpdatedNotDoubled() {
        let surviving = IOSRestTimerLockScreen.content(
            for: LockScreenRestTimerState(
                key: "planned-1",
                exerciseName: "Bankdrücken",
                nextSetNumber: 2,
                startEpochMillis: IOSRestTimerLockScreen.millis(start),
                endEpochMillis: KotlinLong(value: IOSRestTimerLockScreen.millis(start.addingTimeInterval(90)))
            ),
            finished: false
        )
        activities.running = [
            RestTimerRunningActivity(id: "old", sessionID: 7, state: surviving),
            RestTimerRunningActivity(id: "extra", sessionID: 7, state: surviving),
        ]

        lockScreen.sync(sessionID: 7, candidates: [countdown(seconds: 120)], enabled: true)

        XCTAssertTrue(activities.started.isEmpty)
        XCTAssertEqual(activities.ended.map(\.id), ["extra"])
        XCTAssertEqual(activities.updates.map(\.id), ["old"])
    }

    func testActivityOfAnotherWorkoutEndsAfterARestart() {
        let state = IOSRestTimerLockScreen.content(
            for: LockScreenRestTimerState(
                key: "planned-1",
                exerciseName: "Bankdrücken",
                nextSetNumber: 2,
                startEpochMillis: IOSRestTimerLockScreen.millis(start),
                endEpochMillis: nil
            ),
            finished: false
        )
        activities.running = [RestTimerRunningActivity(id: "old", sessionID: 3, state: state)]

        lockScreen.reconcile(activeSessionID: 7)

        XCTAssertEqual(activities.ended.map(\.id), ["old"])
    }

    func testCandidatesComeFromTheWorkoutTimers() {
        let countdown = IOSWorkoutRestTimer.make(sessionID: 7, rowKey: "planned-1", durationSeconds: 90, now: start)
        let countUp = IOSWorkoutRestTimer.make(sessionID: 7, rowKey: "adhoc-4", durationSeconds: 0, now: start)

        let candidates = IOSRestTimerLockScreen.candidates(
            timers: [countdown, countUp],
            exerciseName: { $0 == "planned-1" ? "Bankdrücken" : nil },
            nextSetNumber: { $0 == "planned-1" ? 3 : 1 }
        )

        XCTAssertEqual(candidates.map(\.key), ["adhoc-4", "planned-1"])
        XCTAssertEqual(candidates[1].exerciseName, "Bankdrücken")
        XCTAssertEqual(candidates[1].nextSetNumber, 3)
        XCTAssertEqual(candidates[1].durationSeconds, 90)
        XCTAssertTrue(candidates[1].isCountdown)
        XCTAssertFalse(candidates[0].isCountdown)
    }

    /// The App Store rejects an app whose extension has another version than the app itself.
    func testEmbeddedWidgetExtensionHasTheAppVersion() throws {
        let pluginsURL = try XCTUnwrap(Bundle.main.builtInPlugInsURL)
        let widgets = try XCTUnwrap(Bundle(url: pluginsURL.appendingPathComponent("ThrymWidgets.appex")))
        for key in ["CFBundleShortVersionString", "CFBundleVersion"] {
            let app = Bundle.main.object(forInfoDictionaryKey: key) as? String
            XCTAssertNotNil(app)
            XCTAssertEqual(widgets.object(forInfoDictionaryKey: key) as? String, app, key)
        }
        XCTAssertEqual(Bundle.main.object(forInfoDictionaryKey: "NSSupportsLiveActivities") as? Bool, true)
    }
}

@MainActor
private final class FakeActivities: RestTimerActivityControlling {
    struct Started { let sessionID: Int64; let state: RestTimerActivityAttributes.ContentState; let staleDate: Date? }
    struct Updated { let id: String; let state: RestTimerActivityAttributes.ContentState; let staleDate: Date? }
    struct Ended { let id: String; let finalState: RestTimerActivityAttributes.ContentState?; let dismissAt: Date? }
    struct StartFailed: Error {}

    var activitiesEnabled = true
    var failStart = false
    var running: [RestTimerRunningActivity] = []
    private(set) var started: [Started] = []
    private(set) var updates: [Updated] = []
    private(set) var ended: [Ended] = []

    func runningActivities() -> [RestTimerRunningActivity] { running }

    func start(sessionID: Int64, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) throws -> String {
        if failStart { throw StartFailed() }
        started.append(Started(sessionID: sessionID, state: state, staleDate: staleDate))
        return "activity-\(started.count)"
    }

    func update(id: String, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) {
        updates.append(Updated(id: id, state: state, staleDate: staleDate))
    }

    func end(id: String, finalState: RestTimerActivityAttributes.ContentState?, dismissAt: Date?) {
        ended.append(Ended(id: id, finalState: finalState, dismissAt: dismissAt))
    }
}

@MainActor
private final class FakeNotifications: RestTimerEndNotifying {
    private(set) var authorizationRequests = 0
    private(set) var scheduled: [(date: Date, title: String, body: String)] = []
    private(set) var cancelCount = 0

    func requestAuthorizationIfNeeded() { authorizationRequests += 1 }

    func schedule(at date: Date, title: String, body: String) {
        scheduled.append((date, title, body))
    }

    func cancel() { cancelCount += 1 }
}

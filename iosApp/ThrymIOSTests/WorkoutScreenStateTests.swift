import ActivityKit
import Shared
import SwiftUI
import UIKit
import XCTest
@testable import ThrymIOS

/// What the workout screen keeps besides the store, across a reset, a deletion and a restart.
/// Hosts the real screen with the real store.
@MainActor
final class WorkoutScreenStateTests: XCTestCase {
    private var window: UIWindow?

    override func tearDown() async throws {
        window?.isHidden = true
        window = nil
        try await super.tearDown()
    }

    /// The store starts counting at 1 again after a reset.
    func testAResetForgetsTheAddedExercises() async throws {
        let store = try await resetStore()
        try await startWorkout(in: store)
        // As written by the versions before `IOSWorkoutAddedExercisePersistence`.
        UserDefaults.standard.set("1,2", forKey: "thrym.workout.adhocExercises.1")
        try await showWorkout(store)
        XCTAssertGreaterThan(fieldCount, 0, "the workout that is running keeps its exercises")

        let wasReset = await store.command("data.reset")
        XCTAssertTrue(wasReset, store.errorMessage ?? "data.reset failed")
        try await settle()
        try await startWorkout(in: store)
        try await settle()
        XCTAssertEqual(fieldCount, 0, "a new free workout is empty")
        XCTAssertNil(UserDefaults.standard.string(forKey: "thrym.workout.adhocExercises.1"))
    }

    /// The next new exercise gets the id of the deleted one.
    func testADeletedExerciseLeavesTheWorkoutForGood() async throws {
        let store = try await resetStore()
        try await startWorkout(in: store)
        let first = try await saveExercise("XCTest A", in: store)
        UserDefaults.standard.set("\(first)", forKey: "thrym.workout.adhocExercises.1")
        try await showWorkout(store)
        XCTAssertGreaterThan(fieldCount, 0)

        let deleted = await store.deleteExercise(id: first)
        XCTAssertTrue(deleted, store.errorMessage ?? "exercise.delete failed")
        let second = try await saveExercise("XCTest B", in: store)
        XCTAssertEqual(second, first)
        try await settle()
        XCTAssertEqual(fieldCount, 0, "B was never added")
    }

    private func saveExercise(_ name: String, in store: IOSTrainingStore) async throws -> Int64 {
        let saved = await store.saveExercise(ILExercise(name: name, category: "LANGHANTEL", isCustom: true))
        XCTAssertTrue(saved, store.errorMessage ?? "exercise.save failed")
        return try XCTUnwrap(store.data?.exercises.first { $0.name == name }?.id)
    }

    /// After a restart the Live Activity of the running rest is adopted before the workout opens.
    /// The screen then goes on with it instead of ending it and starting another one.
    func testTheFirstAppearanceKeepsTheRunningLiveActivity() async throws {
        try XCTSkipUnless(ActivityAuthorizationInfo().areActivitiesEnabled)
        let store = try await resetStore()
        IOSWorkoutRestTimerPersistence.clear()
        addTeardownBlock { @MainActor in
            IOSWorkoutRestTimerPersistence.clear()
            IOSRestTimerLockScreen.shared.reconcile(activeSessionID: nil)
        }
        try await startWorkout(in: store)
        let session = try XCTUnwrap(store.data?.activeSession)
        IOSWorkoutAddedExercisePersistence.save([1], for: session)
        let timer = IOSWorkoutRestTimer.make(sessionID: session.id, rowKey: "adhoc-1", durationSeconds: 300)
        IOSWorkoutRestTimerPersistence.upsert(timer)
        IOSRestTimerLockScreen.shared.sync(
            sessionID: session.id,
            candidates: IOSRestTimerLockScreen.candidates(timers: [timer], exerciseName: { _ in "XCTest" }, nextSetNumber: { _ in 1 }),
            enabled: true
        )
        try await settle()
        let before = activeRestActivityIDs
        XCTAssertEqual(before.count, 1)

        try await showWorkout(store)
        try await settle()
        XCTAssertEqual(activeRestActivityIDs, before)
    }

    /// The bar with "Fertig" floats above the keyboard; the check has to stay clear of both.
    func testTheWholeSimpleLineRisesAboveTheKeyboard() async throws {
        try await checkTheLineRises(loadDistribution: false)
    }

    /// The three load fields keep their focus to themselves.
    func testTheLineRisesForTheLoadFieldsToo() async throws {
        try await checkTheLineRises(loadDistribution: true)
    }

    private func checkTheLineRises(loadDistribution: Bool) async throws {
        let store = try await resetStore()
        if loadDistribution {
            for var exercise in store.data?.exercises.filter({ (1...5).contains($0.id) }) ?? [] {
                exercise.loadDistribution = true
                let saved = await store.saveExercise(exercise)
                XCTAssertTrue(saved, store.errorMessage ?? "exercise.save failed")
            }
        }
        IOSWorkoutRestTimerPersistence.clear()
        try await startWorkout(in: store)
        IOSWorkoutAddedExercisePersistence.save([1, 2, 3, 4, 5], for: try XCTUnwrap(store.data?.activeSession))
        let settings = IOSSettingsViewModel()
        try await showWorkout(store, settings: settings)
        // Saved as in the app: the view model gets the stored settings once more a moment after its
        // start, and on a slow machine that would take back what was only written into `state`.
        let previousStyle = settings.state.workoutLoggingStyle
        addTeardownBlock { @MainActor in settings.updateWorkoutLoggingStyle(previousStyle) }
        settings.updateWorkoutLoggingStyle("SIMPLE")
        let openFields = loadDistribution ? 4 : 2
        try await waitUntil { self.textFields.count == openFields }

        var keyboardTop: CGFloat?
        let observer = NotificationCenter.default.addObserver(
            forName: UIResponder.keyboardDidShowNotification, object: nil, queue: .main
        ) { note in
            let frame = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect
            MainActor.assumeIsolated { keyboardTop = frame?.minY }
        }
        defer { NotificationCenter.default.removeObserver(observer) }
        XCTAssertEqual(textFields.count, openFields, "one open line with weight and reps")
        // The load fields are the lowest ones, in a row below the check.
        func midY(_ field: UITextField) -> CGFloat { field.convert(field.bounds, to: nil).midY }
        let weight = try XCTUnwrap(loadDistribution ? textFields.max { midY($0) < midY($1) } : textFields.first)
        weight.becomeFirstResponder()
        try await settle()
        try await settle()

        guard let keyboardTop, keyboardTop < window?.bounds.height ?? 0 else {
            throw XCTSkip("The simulator uses a hardware keyboard")
        }
        // The check is 56 points high and sits on the same centre line as the weight and the reps.
        let checkBottom = midY(weight) + 28
        XCTAssertLessThanOrEqual(checkBottom + 48, keyboardTop)
    }

    func testAnEntryTallerThanTheRoomAboveTheKeyboardStays() {
        XCTAssertTrue(IOSWorkoutKeyboardClearance.fits(height: 90, keyboardTop: 407))
        XCTAssertFalse(IOSWorkoutKeyboardClearance.fits(height: 300, keyboardTop: 407))
    }

    // MARK: Helpers

    private var activeRestActivityIDs: [String] {
        Activity<RestTimerActivityAttributes>.activities.filter { $0.activityState == .active }.map(\.id)
    }

    /// An empty store; the data the app had before comes back after the test.
    private func resetStore() async throws -> IOSTrainingStore {
        IOSWorkoutAddedExercisePersistence.clear()
        let store = IOSTrainingStore()
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let previousJSON = try XCTUnwrap(feature.currentJson(), "The shared store must be bootstrapped in the host app")
        addTeardownBlock { @MainActor in
            let restored = await store.command("backup.import", fields: ["json": previousJSON])
            XCTAssertTrue(restored, store.errorMessage ?? "restore failed")
        }
        let wasReset = await store.command("data.reset")
        XCTAssertTrue(wasReset, store.errorMessage ?? "data.reset failed")
        return store
    }

    private func startWorkout(in store: IOSTrainingStore) async throws {
        let started = await store.startWorkout(name: "XCTest", planId: nil)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        XCTAssertEqual(store.data?.activeSession?.id, 1)
    }

    private func showWorkout(_ store: IOSTrainingStore, settings: IOSSettingsViewModel? = nil) async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: NavigationStack { IOSWorkoutScreen() }
            .environment(store)
            .environmentObject(settings ?? IOSSettingsViewModel()))
        window.makeKeyAndVisible()
        self.window = window
        try await settle()
    }

    private func settle() async throws { try await Task.sleep(for: .seconds(1)) }

    /// Gives up after 15 seconds; the assertion that follows then says what is wrong.
    private func waitUntil(_ condition: () -> Bool) async throws {
        for _ in 0..<150 where !condition() { try await Task.sleep(for: .milliseconds(100)) }
    }

    /// Each strength exercise that is open for logging has two fields.
    private var fieldCount: Int { textFields.count }

    private var textFields: [UITextField] {
        func all(in view: UIView) -> [UITextField] {
            (view as? UITextField).map { [$0] } ?? view.subviews.flatMap(all(in:))
        }
        return window.map(all(in:)) ?? []
    }
}

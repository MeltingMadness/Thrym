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

    // MARK: Helpers

    /// An empty store; the data the app had before comes back after the test.
    private func resetStore() async throws -> IOSTrainingStore {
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

    private func showWorkout(_ store: IOSTrainingStore) async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: NavigationStack { IOSWorkoutScreen() }
            .environment(store)
            .environmentObject(IOSSettingsViewModel()))
        window.makeKeyAndVisible()
        self.window = window
        try await settle()
    }

    private func settle() async throws { try await Task.sleep(for: .seconds(1)) }

    /// Each strength exercise that is open for logging has two fields.
    private var fieldCount: Int {
        func all(in view: UIView) -> [UITextField] {
            (view as? UITextField).map { [$0] } ?? view.subviews.flatMap(all(in:))
        }
        return window.map(all(in:))?.count ?? 0
    }
}

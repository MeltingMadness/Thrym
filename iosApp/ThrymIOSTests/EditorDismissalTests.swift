import SwiftUI
import XCTest
@testable import ThrymIOS

/// Leaving an editor without saving: it asks when something was changed, and only then.
@MainActor
final class EditorDismissalTests: XCTestCase {
    // MARK: - What counts as a change

    func testANewMetaPlanHasNoChangesUntilSomethingIsEntered() {
        let stored = IOSMetaPlanForm(plan: nil, items: [])

        XCTAssertEqual(IOSMetaPlanForm(name: "", category: nil, planIDs: []), stored)
        XCTAssertEqual(IOSMetaPlanForm(name: " ", category: nil, planIDs: []), stored)
        XCTAssertNotEqual(IOSMetaPlanForm(name: "PPL", category: nil, planIDs: []), stored)
        XCTAssertNotEqual(IOSMetaPlanForm(name: "", category: nil, planIDs: [1]), stored)
    }

    func testAMetaPlanIsComparedWithItsStoredRotation() {
        let stored = IOSMetaPlanForm(
            plan: ILMetaTrainingPlan(id: 1, name: "PPL"),
            items: [ILMetaPlanItem(metaPlanId: 1, trainingPlanId: 2), ILMetaPlanItem(metaPlanId: 1, trainingPlanId: 3)]
        )

        XCTAssertEqual(IOSMetaPlanForm(name: "PPL", category: nil, planIDs: [2, 3]), stored)
        XCTAssertNotEqual(IOSMetaPlanForm(name: "PPL", category: nil, planIDs: [3, 2]), stored)
        XCTAssertNotEqual(IOSMetaPlanForm(name: "PPL", category: "Aufbau", planIDs: [2, 3]), stored)
    }

    func testAPlanChangedBackHasNoChanges() {
        let row = IOSPlanExerciseDraft(record: ILPlanExercise(exerciseId: 1, targetWeightKg: 60), unitSystem: "METRIC")
        let loaded = IOSPlanForm(name: "Push", category: nil, rows: [row])
        var form = loaded

        form.rows[0].targetWeight = "62,5"
        XCTAssertNotEqual(form, loaded)
        form.rows[0].targetWeight = "60"
        XCTAssertEqual(form, loaded)
        form.rows[0].restSeconds = 90
        XCTAssertNotEqual(form, loaded)
    }

    func testChangingTheShownWeekOfSetTargetsIsNoChange() {
        let sets = [ILPlannedSet(reps: 5, weightKg: 100, week: 1), ILPlannedSet(reps: 3, weightKg: 110, week: 2)]
        let loaded = IOSSetTargetsDraft(sets: sets, category: "LANGHANTEL", unitSystem: "METRIC")
        var draft = loaded

        draft.selectedWeek = 2
        XCTAssertFalse(draft.hasChanges(since: loaded))
        draft.remove([draft.rows[0].id])
        XCTAssertTrue(draft.hasChanges(since: loaded))
    }

    // MARK: - Swiping the sheet down

    func testASwipeAsksOnlyWithChanges() async throws {
        let unchanged = try await present(hasChanges: false)
        XCTAssertFalse(unchanged.isModalInPresentation)

        let changed = try await present(hasChanges: true)
        XCTAssertTrue(changed.isModalInPresentation, "The sheet must not close by a swipe")
        let controller = try XCTUnwrap(changed.presentationController)
        // UIKit reports a swipe on such a sheet this way.
        controller.delegate?.presentationControllerDidAttemptToDismiss?(controller)

        try await wait("The question must appear") { changed.presentedViewController is UIAlertController }
    }

    /// An editor in a sheet of the running app; it is gone after the test.
    private func present(hasChanges: Bool) async throws -> UIViewController {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let host = UIHostingController(rootView: Color.clear.sheet(isPresented: .constant(true)) {
            NavigationStack { Text(verbatim: "Editor").editorDismissal(hasChanges: hasChanges) {} }
        })
        window.rootViewController = host
        window.isHidden = false
        addTeardownBlock { @MainActor in
            host.dismiss(animated: false)
            window.isHidden = true
        }
        try await wait("The sheet must open") { host.presentedViewController?.viewIfLoaded?.window != nil }
        try await Task.sleep(for: .seconds(1))
        return try XCTUnwrap(host.presentedViewController)
    }

    private func wait(_ message: String, until condition: () -> Bool) async throws {
        for _ in 0..<50 where !condition() { try await Task.sleep(for: .milliseconds(100)) }
        XCTAssertTrue(condition(), message)
    }
}

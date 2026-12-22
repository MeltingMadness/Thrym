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

    /// Fields that only another rule uses are not saved.
    func testLookingAtAnotherProgressionRuleIsNoChange() {
        let stored = IOSProgressionDraft(record: ILProgressionConfig(scheme: "LINEAR", incrementValue: 2.5, incrementUnit: "METRIC", incrementKg: 2.5))
        var draft = stored
        draft.choose(.double, targetReps: 5)
        XCTAssertTrue(draft.hasChanges(since: stored))
        draft.choose(.linear, targetReps: 5)
        XCTAssertNotEqual(draft, stored)
        XCTAssertFalse(draft.hasChanges(since: stored))
        draft.successThreshold = "2"
        XCTAssertTrue(draft.hasChanges(since: stored))
        draft.successThreshold = ""
        XCTAssertTrue(draft.hasChanges(since: stored), "an unfinished entry")

        let unknown = IOSProgressionDraft(record: ILProgressionConfig(scheme: "FUTURE"))
        XCTAssertFalse(unknown.hasChanges(since: unknown))
        XCTAssertTrue(IOSProgressionDraft().hasChanges(since: unknown), "manual replaces the unknown rule")
    }

    func testAPlanWithTheSameProgressionHasNoChanges() {
        let row = IOSPlanExerciseDraft(record: ILPlanExercise(exerciseId: 1, targetReps: 5), unitSystem: "METRIC")
        let loaded = IOSPlanForm(name: "Push", category: nil, rows: [row])
        var form = loaded
        form.rows[0].progression.choose(.double, targetReps: 5)
        XCTAssertTrue(form.hasChanges(since: loaded))
        form.rows[0].progression.choose(.manual, targetReps: 5)
        XCTAssertFalse(form.hasChanges(since: loaded))
        form.rows[0].targetReps = "6"
        XCTAssertTrue(form.hasChanges(since: loaded))
        XCTAssertTrue(IOSPlanForm(name: "Push", category: nil, rows: []).hasChanges(since: loaded))
        XCTAssertTrue(IOSPlanForm(name: "Pull", category: nil, rows: [row]).hasChanges(since: loaded))
    }

    func testACheckInIsComparedWithItsStoredAnswers() {
        let stored = IOSCheckInAnswers(ILReadinessCheckIn(localDate: "2026-12-21", energy: 3, muscleSoreness: ["BRUST": 2]))
        var answers = stored
        answers.energy = nil
        XCTAssertNotEqual(answers, stored)
        answers.energy = 3
        XCTAssertEqual(answers, stored)
        answers.soreness["RUECKEN"] = 1
        XCTAssertNotEqual(answers, stored)
        XCTAssertFalse(IOSCheckInAnswers(nil).hasAnyAnswer)
    }

    /// The offered value and an empty field are nothing that could get lost.
    func testOnlyATypedTrainingMaxIsAChange() {
        var draft = IOSTrainingMaxDraft(exerciseID: 1, name: "Kniebeuge", suggestions: [.usual: 100, .careful: 95], unitSystem: "METRIC")
        XCTAssertFalse(draft.hasTypedInput)
        draft.offer(share: .careful, unitSystem: "METRIC")
        XCTAssertFalse(draft.hasTypedInput)
        draft.valueText = "105"
        XCTAssertTrue(draft.hasTypedInput)
        draft.valueText = ""
        XCTAssertFalse(draft.hasTypedInput)
        draft.repsText = "5"
        XCTAssertTrue(draft.hasTypedInput)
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

    func testTheSmallSheetsAskOnceSomethingIsTyped() async throws {
        let choose = IOSPlanCategoryRequest(kind: .plan, entryID: 1, entryName: "Push", current: nil, existing: ["Kraft"])
        let rename = IOSPlanCategoryRenameRequest(kind: .plan, name: "Kraft", existing: ["Kraft"])
        let sheets: [(String, AnyView)] = [
            ("category", AnyView(IOSPlanCategorySheet(request: choose) { _ in true })),
            ("new name of a category", AnyView(IOSPlanCategoryRenameSheet(request: rename))),
            ("training max", AnyView(IOSTrainingMaxSheet(exerciseID: 1, name: "Kniebeuge", startKg: 100, unitSystem: "METRIC")))
        ]
        for (name, view) in sheets {
            let sheet = try await present(view.environment(IOSTrainingStore()))
            XCTAssertFalse(sheet.isModalInPresentation, name)
            let field = try XCTUnwrap(textField(in: sheet.view), name)
            field.becomeFirstResponder()
            field.insertText("5")
            try await wait("\(name): the sheet must not close by a swipe") { sheet.isModalInPresentation }
        }
    }

    private func textField(in view: UIView) -> UITextField? {
        (view as? UITextField) ?? view.subviews.lazy.compactMap(textField(in:)).first
    }

    private func present(hasChanges: Bool) async throws -> UIViewController {
        try await present(NavigationStack { Text(verbatim: "Editor").editorDismissal(hasChanges: hasChanges) {} })
    }

    /// An editor in a sheet of the running app; it is gone after the test.
    private func present(_ editor: some View) async throws -> UIViewController {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let host = UIHostingController(rootView: Color.clear.sheet(isPresented: .constant(true)) {
            editor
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

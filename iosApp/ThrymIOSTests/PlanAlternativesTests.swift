import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Alternatives of a plan exercise in the plan editor: the pure rules, the draft and the strict
/// `plan.save` bridge.
final class PlanAlternativesTests: XCTestCase {
    private let bench = ILExercise(id: 1, name: "Bankdrücken", category: "LANGHANTEL")
    private let dumbbellBench = ILExercise(id: 2, name: "Kurzhantel-Bankdrücken", category: "KURZHANTEL")
    private let incline = ILExercise(id: 3, name: "Schrägbank", category: "LANGHANTEL", isArchived: true)
    private let running = ILExercise(id: 4, name: "Laufen", category: "CARDIO")
    private var all: [ILExercise] { [bench, dumbbellBench, incline, running] }

    // MARK: - Rules

    func testOfferedKeepsSameKindWithoutOwnAndArchived() {
        XCTAssertTrue(running.isCardio)
        XCTAssertEqual(IOSPlanAlternatives.offered(for: 1, isCardio: false, in: all).map(\.id), [2])
        XCTAssertEqual(IOSPlanAlternatives.offered(for: 4, isCardio: true, in: all).map(\.id), [])
    }

    func testAddingAppendsInPickOrderWithoutDuplicatesOwnOrOtherKind() {
        XCTAssertEqual(
            IOSPlanAlternatives.adding([dumbbellBench, bench, running, dumbbellBench], to: [5], exerciseID: 1, isCardio: false),
            [5, 2]
        )
        XCTAssertEqual(IOSPlanAlternatives.adding([dumbbellBench], to: [2], exerciseID: 1, isCardio: false), [2])
        XCTAssertEqual(IOSPlanAlternatives.adding([incline], to: [], exerciseID: 1, isCardio: false), [])
    }

    func testSanitizedKeepsOrderAndArchivedDropsOwnAndDuplicates() {
        XCTAssertEqual(IOSPlanAlternatives.sanitized([3, 2, 1, 3], exerciseID: 1), [3, 2])
    }

    func testChipsFollowStoredOrderAndMarkArchived() {
        XCTAssertEqual(
            IOSPlanAlternatives.chips([3, 2], exercises: all),
            [
                IOSPlanAlternativeChip(id: 3, name: incline.displayName, isArchived: true),
                IOSPlanAlternativeChip(id: 2, name: dumbbellBench.displayName, isArchived: false),
            ]
        )
        XCTAssertEqual(
            IOSPlanAlternatives.chips([99], exercises: all),
            [IOSPlanAlternativeChip(id: 99, name: String(localized: "Übung nicht gefunden (ID \(Int64(99)))"), isArchived: false)]
        )
    }

    // MARK: - Draft

    func testDraftLoadsAlternativesFromRecordAndStartsEmptyForNewRow() {
        let loaded = IOSPlanExerciseDraft(
            record: ILPlanExercise(id: 4, exerciseId: 1, alternativeExerciseIds: [3, 2]),
            category: "LANGHANTEL",
            unitSystem: "METRIC"
        )
        XCTAssertEqual(loaded.alternativeExerciseIDs, [3, 2])
        XCTAssertEqual(IOSPlanExerciseDraft(exerciseID: 1, unitSystem: "METRIC").alternativeExerciseIDs, [])
    }

    func testRecordWritesAlternativesForStrengthAndCardio() throws {
        var strength = IOSPlanExerciseDraft(exerciseID: 1, category: "LANGHANTEL", unitSystem: "METRIC")
        strength.alternativeExerciseIDs = [3, 2]
        XCTAssertEqual(try record(strength).alternativeExerciseIds, [3, 2])

        var cardio = IOSPlanExerciseDraft(exerciseID: 4, category: "CARDIO", unitSystem: "METRIC")
        XCTAssertTrue(cardio.isCardio)
        cardio.alternativeExerciseIDs = [5]
        XCTAssertEqual(try record(cardio).alternativeExerciseIds, [5])
    }

    func testRecordSanitizesOwnAndDuplicates() throws {
        var draft = IOSPlanExerciseDraft(exerciseID: 1, category: "LANGHANTEL", unitSystem: "METRIC")
        draft.alternativeExerciseIDs = [2, 1, 2]
        XCTAssertEqual(try record(draft).alternativeExerciseIds, [2])
    }

    func testAddAndRemoveAlternativeOnDraft() {
        var draft = IOSPlanExerciseDraft(exerciseID: 1, category: "LANGHANTEL", unitSystem: "METRIC")
        let empty = draft
        draft.addAlternatives([dumbbellBench, running, bench])
        XCTAssertEqual(draft.alternativeExerciseIDs, [2])
        // The editor marks edits through `.onChange(of: row)`, so the draft has to differ.
        XCTAssertNotEqual(empty, draft)

        let before = draft
        draft.removeAlternative(2)
        XCTAssertEqual(draft.alternativeExerciseIDs, [])
        XCTAssertNotEqual(before, draft)
    }

    func testRecordKeepsAlternativesWhenOtherFieldsChange() throws {
        var draft = IOSPlanExerciseDraft(
            record: ILPlanExercise(id: 4, exerciseId: 1, alternativeExerciseIds: [3, 2]),
            category: "LANGHANTEL",
            unitSystem: "METRIC"
        )
        draft.restSeconds = 90
        draft.targetSets = "4"
        let saved = try record(draft)
        XCTAssertEqual(saved.alternativeExerciseIds, [3, 2])
        XCTAssertEqual(saved.restSeconds, 90)
        XCTAssertEqual(saved.targetSets, 4)
    }

    func testInvalidTargetsStillFailBeforeAlternativesMatter() {
        var draft = IOSPlanExerciseDraft(exerciseID: 1, category: "LANGHANTEL", unitSystem: "METRIC")
        draft.alternativeExerciseIDs = [2]
        draft.targetReps = "0"
        XCTAssertEqual(
            draft.record(planID: 7, orderIndex: 0, exerciseName: "X", unitSystem: "METRIC"),
            .failure(IOSPlanDraftError(message: String(localized: "Sätze, Wiederholungen und Gewicht müssen gültige Zielwerte sein.")))
        )
    }

    // MARK: - plan.save

    /// `plan.save` decodes strictly in Kotlin. Each row keeps its own alternatives in order through
    /// a save, a reload and a save of the loaded records as the editor does it.
    @MainActor
    func testPlanSaveRoundTripKeepsAlternativesPerRow() async throws {
        let store = IOSTrainingStore()
        let data = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let strength = data.exercises.filter { !$0.isArchived && !$0.isCardio }
        XCTAssertGreaterThanOrEqual(strength.count, 3)
        let (a, b, c) = (strength[0].id, strength[1].id, strength[2].id)
        let cardio = try XCTUnwrap(data.exercises.first { !$0.isArchived && $0.isCardio }).id
        let name = "XCTest Alternativen \(UUID().uuidString)"

        let saved = await store.savePlan(
            ILTrainingPlan(id: 0, name: name, createdAt: 0),
            exercises: [
                ILPlanExercise(exerciseId: a, orderIndex: 0, alternativeExerciseIds: [b, c]),
                ILPlanExercise(exerciseId: a, orderIndex: 1, alternativeExerciseIds: [c]),
            ]
        )
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first { $0.name == name })
        addTeardownBlock { @MainActor in
            _ = await store.command("plan.delete", fields: ["id": plan.id])
        }
        func rows() -> [ILPlanExercise] {
            (store.data?.planExercises ?? []).filter { $0.planId == plan.id }.sorted { $0.orderIndex < $1.orderIndex }
        }
        XCTAssertEqual(rows().map(\.alternativeExerciseIds), [[b, c], [c]])

        // As the editor does it: draft from the record, remove one, back to a record, save.
        var drafts = rows().map { IOSPlanExerciseDraft(record: $0, unitSystem: "METRIC") }
        drafts[0].removeAlternative(b)
        let edited = try drafts.enumerated().map { index, draft in
            try draft.record(planID: plan.id, orderIndex: index, exerciseName: "X", unitSystem: "METRIC").get()
        }
        let resaved = await store.savePlan(plan, exercises: edited)
        XCTAssertTrue(resaved, store.errorMessage ?? "second plan.save failed")
        XCTAssertEqual(rows().map(\.alternativeExerciseIds), [[c], [c]])

        // Saving the loaded records again loses nothing.
        let unchanged = await store.savePlan(plan, exercises: rows())
        XCTAssertTrue(unchanged, store.errorMessage ?? "third plan.save failed")
        XCTAssertEqual(rows().map(\.alternativeExerciseIds), [[c], [c]])

        // The other kind is rejected and leaves the plan as it was.
        var otherKind = rows()
        otherKind[0].alternativeExerciseIds = [cardio]
        let rejected = await store.savePlan(plan, exercises: otherKind)
        XCTAssertFalse(rejected)
        XCTAssertEqual(rows().map(\.alternativeExerciseIds), [[c], [c]])

        // Duplicates, bypassing `record` on purpose, are removed by the shared store.
        var duplicates = rows()
        duplicates[0].alternativeExerciseIds = [b, b]
        let normalized = await store.savePlan(plan, exercises: duplicates)
        XCTAssertTrue(normalized, store.errorMessage ?? "plan.save with duplicates failed")
        XCTAssertEqual(rows().map(\.alternativeExerciseIds), [[b], [c]])
    }

    private func record(_ draft: IOSPlanExerciseDraft) throws -> ILPlanExercise {
        try draft.record(planID: 7, orderIndex: 0, exerciseName: "X", unitSystem: "METRIC").get()
    }
}

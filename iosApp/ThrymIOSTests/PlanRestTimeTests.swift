import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Rest time per plan exercise: Swift models, the timer rule and the strict `plan.save` bridge.
final class PlanRestTimeTests: XCTestCase {
    func testPlanExerciseDecodesWithoutRestTimeAndOmitsItWhenUnset() throws {
        let legacy = Data(#"{"id":1,"planId":1,"exerciseId":1,"orderIndex":0,"targetSets":3,"targetReps":10,"targetWeightKg":60}"#.utf8)
        XCTAssertNil(try JSONDecoder().decode(ILPlanExercise.self, from: legacy).restSeconds)

        let unset = try JSONEncoder().encode(ILPlanExercise(id: 1))
        XCTAssertFalse(String(decoding: unset, as: UTF8.self).contains("restSeconds"))

        let plan = ILPlanExercise(id: 1, restSeconds: 150)
        let decoded = try JSONDecoder().decode(ILPlanExercise.self, from: JSONEncoder().encode(plan))
        XCTAssertEqual(decoded.restSeconds, 150)
        XCTAssertEqual(decoded, plan)
    }

    func testWorkoutPlanTargetCarriesTheFrozenRestTime() throws {
        let json = Data(#"{"id":3,"sessionId":1,"planId":1,"exerciseId":1,"orderIndex":0,"target":{"sets":3,"reps":8,"weightKg":60},"progression":{"scheme":"MANUAL"},"restSeconds":45}"#.utf8)
        let target = try JSONDecoder().decode(ILWorkoutPlanTarget.self, from: json)
        XCTAssertEqual(target.restSeconds, 45)
        XCTAssertEqual(try JSONDecoder().decode(ILWorkoutPlanTarget.self, from: JSONEncoder().encode(target)), target)
    }

    func testPlanValueAlwaysCountsDownOtherwiseTheSettingDecides() {
        XCTAssertEqual(IOSWorkoutRestTimer.durationSeconds(planRestSeconds: 150, autoRestTimerEnabled: false, defaultRestSeconds: 120), 150)
        XCTAssertEqual(IOSWorkoutRestTimer.durationSeconds(planRestSeconds: 45, autoRestTimerEnabled: true, defaultRestSeconds: 120), 45)
        XCTAssertEqual(IOSWorkoutRestTimer.durationSeconds(planRestSeconds: nil, autoRestTimerEnabled: true, defaultRestSeconds: 120), 120)
        XCTAssertEqual(IOSWorkoutRestTimer.durationSeconds(planRestSeconds: nil, autoRestTimerEnabled: false, defaultRestSeconds: 120), 0)
    }

    func testEditorOffersDefaultPlusFifteenSecondStepsUpToTenMinutes() {
        XCTAssertEqual(IOSPlanRestTime.options.first, 15)
        XCTAssertEqual(IOSPlanRestTime.options.last, 600)
        XCTAssertEqual(IOSPlanRestTime.options.count, 40)
        XCTAssertFalse(IOSPlanRestTime.options.contains(0), "0 means counting up and is offered as Default")
    }

    func testDraftKeepsTheRestTimeOfTheRecord() {
        let draft = IOSPlanExerciseDraft(record: ILPlanExercise(id: 4, exerciseId: 1, restSeconds: 90), unitSystem: "METRIC")
        XCTAssertEqual(draft.restSeconds, 90)
        XCTAssertNil(IOSPlanExerciseDraft(exerciseID: 1, unitSystem: "METRIC").restSeconds)
    }

    /// `plan.save` decodes strictly in Kotlin. The value must survive a save, a reload and a
    /// second save of the loaded record, otherwise every iOS plan edit would drop it.
    @MainActor
    func testPlanSaveRoundTripKeepsTheRestTime() async throws {
        let store = IOSTrainingStore()
        let data = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let exercise = try XCTUnwrap(data.exercises.first { !$0.isArchived })
        let name = "XCTest Pause \(UUID().uuidString)"

        let saved = await store.savePlan(
            ILTrainingPlan(id: 0, name: name, createdAt: 0),
            exercises: [
                ILPlanExercise(exerciseId: exercise.id, orderIndex: 0, restSeconds: 150),
                ILPlanExercise(exerciseId: exercise.id, orderIndex: 1),
            ]
        )
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first { $0.name == name })
        addTeardownBlock { @MainActor in
            _ = await store.command("plan.delete", fields: ["id": plan.id])
        }

        var rows = (store.data?.planExercises ?? []).filter { $0.planId == plan.id }.sorted { $0.orderIndex < $1.orderIndex }
        XCTAssertEqual(rows.map(\.restSeconds), [150, nil])

        // Save the loaded records again, as the editor does, with one value changed.
        rows[1].restSeconds = 45
        let resaved = await store.savePlan(plan, exercises: rows)
        XCTAssertTrue(resaved, store.errorMessage ?? "second plan.save failed")
        rows = (store.data?.planExercises ?? []).filter { $0.planId == plan.id }.sorted { $0.orderIndex < $1.orderIndex }
        XCTAssertEqual(rows.map(\.restSeconds), [150, 45])

        // A value outside the editor's list is rejected by the shared store.
        rows[0].restSeconds = 0
        let rejected = await store.savePlan(plan, exercises: rows)
        XCTAssertFalse(rejected)
        XCTAssertEqual(
            (store.data?.planExercises ?? []).filter { $0.planId == plan.id }.sorted { $0.orderIndex < $1.orderIndex }.map(\.restSeconds),
            [150, 45]
        )
    }
}

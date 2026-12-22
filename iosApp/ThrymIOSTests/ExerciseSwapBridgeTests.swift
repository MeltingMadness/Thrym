import Shared
import XCTest
@testable import ThrymIOS

/// The exercise swap through the raw bridge commands. The state is read as raw JSON so the test
/// does not depend on the Swift models of the swap.
@MainActor
final class ExerciseSwapBridgeTests: XCTestCase {
    func testReplaceAddAndFinishWithDecisionThroughTheBridge() async throws {
        let store = try await emptyStore()
        let (session, target, replacement) = try await startReplaceableWorkout(in: store)

        let replaced = await store.command("workout.replaceExercise", fields: [
            "sessionId": session, "targetId": target, "exerciseId": replacement, "countsForHistory": false,
        ])
        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise failed")
        var state = try rawState()
        let swappedTarget = try XCTUnwrap(objects("workoutPlanTargets", in: state).first)
        XCTAssertEqual(swappedTarget["replacementExerciseId"] as? Int64, replacement)
        XCTAssertEqual(swappedTarget["replacementCountsForHistory"] as? Bool, false)

        let added = await store.command("set.add", fields: [
            "set": try store.encoded(ILWorkoutSet(
                sessionId: session, exerciseId: replacement, setNumber: 1, reps: 8, weightKg: 30,
                setType: "NORMAL", completedAt: 1_000
            )),
            "restoredExcludedFromExerciseHistory": true,
        ])
        XCTAssertTrue(added, store.errorMessage ?? "set.add failed")
        state = try rawState()
        let set = try XCTUnwrap(objects("workoutSets", in: state).first)
        XCTAssertEqual(set["excludedFromExerciseHistory"] as? Bool, true)

        let refused = await store.command("workout.finish", fields: [
            "sessionId": session, "replacementDecisions": [["targetId": target, "decision": "MAYBE"]],
        ])
        XCTAssertFalse(refused)
        state = try rawState()
        XCTAssertNil(try XCTUnwrap(objects("workoutSessions", in: state).first)["endTime"] as? Int64)

        let finished = await store.command("workout.finish", fields: [
            "sessionId": session, "autoApplyProgression": false, "unitSystem": "METRIC",
            "replacementDecisions": [["targetId": target, "decision": "REMEMBER_AS_ALTERNATIVE"]],
        ])
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        state = try rawState()
        XCTAssertNotNil(try XCTUnwrap(objects("workoutSessions", in: state).first)["endTime"] as? Int64)
        let row = try XCTUnwrap(objects("planExercises", in: state).first)
        XCTAssertEqual(row["alternativeExerciseIds"] as? [Int64], [replacement])
    }

    /// "Trotzdem beenden" without a single set discards the workout, also with everything switched on.
    func testFinishingWithoutASetDiscardsTheWorkoutThroughTheBridge() async throws {
        let store = try await emptyStore()
        let (session, target, _) = try await startReplaceableWorkout(in: store)

        let finished = await store.command("workout.finish", fields: [
            "sessionId": session, "autoApplyProgression": true, "unitSystem": "METRIC",
            "replacementDecisions": [["targetId": target, "decision": "REPLACE_IN_PLAN"]],
        ])

        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        let state = try rawState()
        XCTAssertEqual(try objects("workoutSessions", in: state).count, 0)
        XCTAssertEqual(try objects("workoutPlanTargets", in: state).count, 0)
        XCTAssertEqual(try objects("trainingPlans", in: state).count, 1)
    }

    /// Undo restores a deleted set with its flag even where the swap's answer says otherwise:
    /// with no other free set of the exercise the restored flag alone decides.
    func testRestoredFlagAloneDecidesThroughTheBridge() async throws {
        let store = try await emptyStore()
        let (session, target, replacement) = try await startReplaceableWorkout(in: store)
        let replaced = await store.command("workout.replaceExercise", fields: [
            "sessionId": session, "targetId": target, "exerciseId": replacement, "countsForHistory": true,
        ])
        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise failed")

        let restored = await store.command("set.add", fields: [
            "set": try store.encoded(ILWorkoutSet(
                sessionId: session, exerciseId: replacement, setNumber: 1, reps: 8, weightKg: 30,
                setType: "NORMAL", completedAt: 1_000
            )),
            "restoredExcludedFromExerciseHistory": true,
        ])

        XCTAssertTrue(restored, store.errorMessage ?? "set.add failed")
        let set = try XCTUnwrap(objects("workoutSets", in: try rawState()).first)
        XCTAssertEqual(set["excludedFromExerciseHistory"] as? Bool, true)
    }

    /// "Zurück zu A", then undo of B's deleted set: B replaces nothing any more, and its restored
    /// flag still comes through.
    func testRestoredFlagSurvivesAfterBackToOriginal() async throws {
        let store = try await emptyStore()
        let (session, target, replacement) = try await startReplaceableWorkout(in: store)
        let replaced = await store.command("workout.replaceExercise", fields: [
            "sessionId": session, "targetId": target, "exerciseId": replacement, "countsForHistory": false,
        ])
        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise failed")
        let back = await store.command("workout.replaceExercise", fields: ["sessionId": session, "targetId": target])
        XCTAssertTrue(back, store.errorMessage ?? "workout.replaceExercise back failed")

        let restored = await store.command("set.add", fields: [
            "set": try store.encoded(ILWorkoutSet(
                sessionId: session, exerciseId: replacement, setNumber: 1, reps: 8, weightKg: 30,
                setType: "NORMAL", completedAt: 1_000
            )),
            "restoredExcludedFromExerciseHistory": true,
        ])

        XCTAssertTrue(restored, store.errorMessage ?? "set.add failed")
        let set = try XCTUnwrap(objects("workoutSets", in: try rawState()).first)
        XCTAssertEqual(set["excludedFromExerciseHistory"] as? Bool, true)
    }

    /// An imported workout can hold values that nobody can enter. Undo brings them back in a plan slot too.
    func testUndoRestoresAnImportedSetOfAPlanSlot() async throws {
        let store = try await emptyStore()
        let (session, target, _) = try await startReplaceableWorkout(in: store)
        let barbell = try id("Bankdrücken (Langhantel)", in: try XCTUnwrap(store.data))
        let added = await store.saveSet(ILWorkoutSet(
            sessionId: session, exerciseId: barbell, setNumber: 1, reps: 8, weightKg: 60,
            setType: "NORMAL", completedAt: 1_000, rpe: 8, planTargetSnapshotId: target
        ))
        XCTAssertTrue(added, store.errorMessage ?? "set.add failed")
        var state = try rawState()
        var sets = try objects("workoutSets", in: state)
        sets[0]["reps"] = 0
        sets[0]["rpe"] = 0
        state["workoutSets"] = sets
        let json = String(decoding: try JSONSerialization.data(withJSONObject: state), as: UTF8.self)
        let imported = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")
        let stored = try XCTUnwrap(store.data?.workoutSets.first)
        let deleted = await store.command("set.delete", fields: ["id": stored.id])
        XCTAssertTrue(deleted, store.errorMessage ?? "set.delete failed")

        let restored = await store.restoreSet(stored, intention: nil)

        XCTAssertTrue(restored, store.errorMessage ?? "restoreSet failed")
        let set = try XCTUnwrap(store.data?.workoutSets.first)
        XCTAssertEqual(set.reps, 0)
        XCTAssertEqual(set.rpe, 0)
        XCTAssertEqual(set.planTargetSnapshotId, target)
    }

    func testBackToOriginalWithoutExerciseId() async throws {
        let store = try await emptyStore()
        let (session, target, replacement) = try await startReplaceableWorkout(in: store)
        let replaced = await store.command("workout.replaceExercise", fields: [
            "sessionId": session, "targetId": target, "exerciseId": replacement,
        ])
        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise failed")

        let back = await store.command("workout.replaceExercise", fields: ["sessionId": session, "targetId": target])

        XCTAssertTrue(back, store.errorMessage ?? "workout.replaceExercise back failed")
        let swappedTarget = try XCTUnwrap(objects("workoutPlanTargets", in: try rawState()).first)
        XCTAssertNil(swappedTarget["replacementExerciseId"])
        XCTAssertNil(swappedTarget["replacementCountsForHistory"])
    }

    // MARK: - Helpers

    /// A plan with the barbell bench press, started; returns session, target and the dumbbell bench press.
    private func startReplaceableWorkout(in store: IOSTrainingStore) async throws -> (Int64, Int64, Int64) {
        let data = try XCTUnwrap(store.data)
        let barbell = try id("Bankdrücken (Langhantel)", in: data)
        let dumbbell = try id("Bankdrücken (Kurzhantel)", in: data)
        let planned = await store.savePlan(ILTrainingPlan(id: 0, name: "XCTest", createdAt: 1), exercises: [
            ILPlanExercise(id: 0, exerciseId: barbell, orderIndex: 0, targetSets: 3, targetReps: 8, targetWeightKg: 60),
        ])
        XCTAssertTrue(planned, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first)
        let outcome = await store.requestWorkoutStart(name: plan.name, planId: plan.id)
        XCTAssertEqual(outcome, .started)
        let session = try XCTUnwrap(store.data?.activeSession)
        let target = try XCTUnwrap(store.data?.workoutPlanTargets.first)
        return (session.id, target.id, dumbbell)
    }

    private func rawState() throws -> [String: Any] {
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let json = try XCTUnwrap(feature.currentJson())
        return try XCTUnwrap(try JSONSerialization.jsonObject(with: Data(json.utf8)) as? [String: Any])
    }

    private func objects(_ key: String, in state: [String: Any]) throws -> [[String: Any]] {
        try XCTUnwrap(state[key] as? [[String: Any]], key)
    }

    private func emptyStore() async throws -> IOSTrainingStore {
        let store = IOSTrainingStore()
        let previous = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let previousJSON = try XCTUnwrap(feature.currentJson())
        addTeardownBlock { @MainActor in
            let restored = await store.command("backup.import", fields: ["json": previousJSON])
            XCTAssertTrue(restored, store.errorMessage ?? "restore failed")
        }
        let content = ILTrainingData(schemaVersion: previous.schemaVersion, exercises: previous.exercises)
        let json = String(decoding: try JSONEncoder().encode(content), as: UTF8.self)
        let imported = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")
        return store
    }

    private func id(_ name: String, in data: ILTrainingData) throws -> Int64 {
        try XCTUnwrap(data.exercises.first { $0.name == name && !$0.isCustom }?.id, name)
    }
}

import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Replacing an exercise in a running plan workout and the alternatives of a plan exercise: the
/// Swift models, the store commands, the history rules, the rows of a replaced slot, the chips, the
/// finish choices and the whole flow through the real store.
@MainActor
final class ExerciseReplacementTests: XCTestCase {
    // MARK: - Models (schema 19)

    func testWorkoutSetEncodesTheFlagOnlyWhenTrue() throws {
        var set = ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 2, setNumber: 1)
        XCTAssertFalse(try json(set).contains("excludedFromExerciseHistory"))

        set.excludedFromExerciseHistory = true
        XCTAssertTrue(try json(set).contains(#""excludedFromExerciseHistory":true"#))
        XCTAssertEqual(try JSONDecoder().decode(ILWorkoutSet.self, from: JSONEncoder().encode(set)), set)

        let legacy = Data(#"{"id":1,"sessionId":1,"exerciseId":2,"setNumber":1,"reps":0,"weightKg":0,"completedAt":0}"#.utf8)
        XCTAssertFalse(try JSONDecoder().decode(ILWorkoutSet.self, from: legacy).excludedFromExerciseHistory)
    }

    func testPlanTargetDecodesReplacementFields() throws {
        let base = #""id":7,"sessionId":1,"planId":3,"exerciseId":1,"orderIndex":0,"target":{"sets":3,"reps":8,"weightKg":100},"progression":{"scheme":"MANUAL"}"#
        let swapped = Data(("{" + base + #","replacementExerciseId":3,"replacementCountsForHistory":false,"alternativeExerciseIds":[2,4]}"#).utf8)
        let target = try JSONDecoder().decode(ILWorkoutPlanTarget.self, from: swapped)
        XCTAssertEqual(target.replacementExerciseId, 3)
        XCTAssertEqual(target.replacementCountsForHistory, false)
        XCTAssertEqual(target.alternativeExerciseIds, [2, 4])
        XCTAssertEqual(try JSONDecoder().decode(ILWorkoutPlanTarget.self, from: JSONEncoder().encode(target)), target)

        let plain = try JSONDecoder().decode(ILWorkoutPlanTarget.self, from: Data(("{" + base + "}").utf8))
        XCTAssertNil(plain.replacementExerciseId)
        XCTAssertNil(plain.replacementCountsForHistory)
        XCTAssertEqual(plain.alternativeExerciseIds, [])
        let encoded = try json(plain)
        for key in ["replacementExerciseId", "replacementCountsForHistory", "alternativeExerciseIds"] {
            XCTAssertFalse(encoded.contains(key), key)
        }
    }

    /// `plan.save` decodes strictly in Kotlin: the alternatives must survive a save, a reload and a
    /// second save of the loaded record.
    func testPlanExerciseAlternativesSurvivePlanSave() async throws {
        let store = try await emptyStore()
        let data = try XCTUnwrap(store.data)
        let a = try id("Bankdrücken (Langhantel)", in: data)
        let b = try id("Schrägbankdrücken (Langhantel)", in: data)
        let c = try id("Bankdrücken (Kurzhantel)", in: data)
        XCTAssertFalse(try json(ILPlanExercise(exerciseId: a)).contains("alternativeExerciseIds"))

        let saved = await store.savePlan(ILTrainingPlan(id: 0, name: "XCTest", createdAt: 1), exercises: [
            ILPlanExercise(exerciseId: a, orderIndex: 0, targetSets: 3, targetReps: 8, alternativeExerciseIds: [b, c]),
        ])
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        var row = try XCTUnwrap(store.data?.planExercises.first)
        XCTAssertEqual(row.alternativeExerciseIds, [b, c])

        let plan = try XCTUnwrap(store.data?.trainingPlans.first)
        let resaved = await store.savePlan(plan, exercises: [row])
        XCTAssertTrue(resaved, store.errorMessage ?? "second plan.save failed")
        row = try XCTUnwrap(store.data?.planExercises.first)
        XCTAssertEqual(row.alternativeExerciseIds, [b, c])
    }

    // MARK: - Store commands

    func testFinishFieldsCarryDecisionsOnlyWhenPresent() throws {
        let plain = iosWorkoutFinishFields(sessionID: 5, autoApplyProgression: false, unitSystem: "METRIC", decisions: [])
        XCTAssertNil(plain["replacementDecisions"])
        XCTAssertEqual(plain["sessionId"] as? Int64, 5)
        XCTAssertEqual(plain["autoApplyProgression"] as? Bool, false)
        XCTAssertEqual(plain["unitSystem"] as? String, "METRIC")

        let fields = iosWorkoutFinishFields(
            sessionID: 5, autoApplyProgression: false, unitSystem: "METRIC",
            decisions: [ReplacementDecisionInput(targetId: 7, decision: .rememberAsAlternative)]
        )
        let decisions = try XCTUnwrap(fields["replacementDecisions"] as? [[String: Any]])
        XCTAssertEqual(decisions.count, 1)
        XCTAssertEqual(decisions.first?["targetId"] as? Int64, 7)
        XCTAssertEqual(decisions.first?["decision"] as? String, "REMEMBER_AS_ALTERNATIVE")
    }

    func testReplaceFieldsLeaveOutNilValues() {
        let back = iosReplaceExerciseFields(sessionID: 5, targetID: 7, exerciseID: nil, countsForHistory: nil)
        XCTAssertEqual(Set(back.keys), ["sessionId", "targetId"])
        XCTAssertEqual(back["sessionId"] as? Int64, 5)
        XCTAssertEqual(back["targetId"] as? Int64, 7)

        let swap = iosReplaceExerciseFields(sessionID: 5, targetID: 7, exerciseID: 3, countsForHistory: false)
        XCTAssertEqual(Set(swap.keys), ["sessionId", "targetId", "exerciseId", "countsForHistory"])
        XCTAssertEqual(swap["exerciseId"] as? Int64, 3)
        XCTAssertEqual(swap["countsForHistory"] as? Bool, false)
    }

    // MARK: - History rules

    private let a = ILExercise(id: 1, name: "Bankdrücken (Langhantel)", category: "LANGHANTEL")
    private let b = ILExercise(id: 3, name: "Schrägbankdrücken (Langhantel)", category: "LANGHANTEL")
    private let c = ILExercise(id: 2, name: "Bankdrücken (Kurzhantel)", category: "KURZHANTEL")

    func testPreviousSetsSkipSessionsWithOnlyExcludedSets() {
        var excluded = ILWorkoutSet(id: 2, sessionId: 2, exerciseId: 3, setNumber: 1, reps: 8, weightKg: 70, completedAt: 2_100)
        excluded.excludedFromExerciseHistory = true
        let current = ILWorkoutSession(id: 3, startTime: 3_000, planId: 9)
        let data = ILTrainingData(
            workoutSessions: [
                ILWorkoutSession(id: 1, startTime: 1_000, endTime: 1_500, planId: 9),
                ILWorkoutSession(id: 2, startTime: 2_000, endTime: 2_500, planId: 9),
                current
            ],
            workoutSets: [
                ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1, reps: 8, weightKg: 80, completedAt: 1_100),
                excluded
            ]
        )

        let previous = IOSWorkoutScreen.previousExerciseSets(exerciseID: 3, currentSession: current, data: data, sharesHistory: false)

        XCTAssertEqual(previous.map(\.weightKg), [80])
    }

    func testPreviousSetsFallBackToAllHistoryOnlyWhenAsked() {
        let current = ILWorkoutSession(id: 3, startTime: 3_000, planId: 9)
        let data = ILTrainingData(
            workoutSessions: [ILWorkoutSession(id: 1, startTime: 1_000, endTime: 1_500), current],
            workoutSets: [ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1, reps: 8, weightKg: 60, completedAt: 1_100)]
        )

        XCTAssertEqual(IOSWorkoutScreen.previousExerciseSets(exerciseID: 3, currentSession: current, data: data, sharesHistory: false), [])
        XCTAssertEqual(
            IOSWorkoutScreen.previousExerciseSets(
                exerciseID: 3, currentSession: current, data: data, sharesHistory: false, fallbackToGlobal: true
            ).map(\.weightKg),
            [60]
        )
    }

    func testHasCountedHistory() {
        var excluded = ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1, reps: 8, weightKg: 70, completedAt: 1_100)
        excluded.excludedFromExerciseHistory = true
        let sessions = [ILWorkoutSession(id: 1, startTime: 1_000, endTime: 1_500), ILWorkoutSession(id: 3, startTime: 3_000, planId: 9)]

        XCTAssertFalse(ILTrainingData(workoutSessions: sessions, workoutSets: [excluded]).hasCountedHistory(exerciseID: 3, excludingSessionID: 3))
        XCTAssertTrue(ILTrainingData(
            workoutSessions: sessions,
            workoutSets: [excluded, ILWorkoutSet(id: 2, sessionId: 1, exerciseId: 3, setNumber: 2, reps: 0, setType: "WARMUP", completedAt: 1_200)]
        ).hasCountedHistory(exerciseID: 3, excludingSessionID: 3))
        XCTAssertFalse(ILTrainingData(
            workoutSessions: sessions,
            workoutSets: [ILWorkoutSet(id: 3, sessionId: 3, exerciseId: 3, setNumber: 1, reps: 8, weightKg: 80, completedAt: 3_100)]
        ).hasCountedHistory(exerciseID: 3, excludingSessionID: 3))
    }

    func testHistoryHintOnlyForExcludedSets() {
        var set = ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1)
        XCTAssertNil([set].historyExclusionHint(exerciseName: "B"))
        set.excludedFromExerciseHistory = true
        XCTAssertEqual([set].historyExclusionHint(exerciseName: "B"), String(localized: "Zählt nicht zum Verlauf von \("B")"))
    }

    /// The store's cardio records carry the flag; the statistics list only offers exercises with a
    /// counted block (the figures filter themselves in `CardioFigures`).
    func testCountedCardioRecordsLeaveOutExcludedBlocks() async throws {
        let store = try await emptyStore()
        var data = try XCTUnwrap(store.data)
        let jogging = try id("Joggen", in: data)
        let rowing = try id("Rudergerät", in: data)
        func block(_ id: Int64, _ exercise: Int64, excluded: Bool) -> ILWorkoutSet {
            ILWorkoutSet(
                id: id, sessionId: 1, exerciseId: exercise, setNumber: Int(id), setType: "NORMAL", completedAt: 1_100 + id,
                cardio: ILCardioBlock(durationSeconds: 1_800), excludedFromExerciseHistory: excluded
            )
        }
        data.workoutSessions = [ILWorkoutSession(id: 1, startTime: 1_000, endTime: 5_000)]
        data.workoutSets = [block(1, jogging, excluded: false), block(2, jogging, excluded: true), block(3, rowing, excluded: true)]
        let imported = await store.command("backup.import", fields: ["json": String(decoding: try JSONEncoder().encode(data), as: UTF8.self)])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")

        let records = store.cardioSets()

        XCTAssertEqual(records.map(\.countsForExerciseHistory), [true, false, false])
        XCTAssertEqual(IOSStatisticsScreen.countedCardioExerciseIDs(records), [jogging])
    }

    // MARK: - Helpers

    private func json<T: Encodable>(_ value: T) throws -> String {
        String(decoding: try JSONEncoder().encode(value), as: UTF8.self)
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

import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Schema 18 on iOS: training maxes, sets in percent, AMRAP, program weeks, categories and cardio.
/// The Swift models mirror the shared payload; a field missing here would be lost with the next save.
@MainActor
final class TrainingMaxModelTests: XCTestCase {
    private let cycle = ILProgressionConfig(
        scheme: "TM_CYCLE", incrementValue: 5, incrementUnit: "METRIC", incrementKg: 5
    )

    private func wave(bench: Int64) -> [ILPlannedSet] {
        [
            ILPlannedSet(reps: 5, percent: 85, amrap: true, week: 1),
            ILPlannedSet(reps: 3, percent: 90, amrap: true, week: 2),
            ILPlannedSet(reps: 5, percent: 62.5, percentOfExerciseId: bench),
        ]
    }

    private let intervals = ILCardioBlock(rounds: 8, workSeconds: 30, restSeconds: 0)

    // MARK: - Models

    func testUnusedFieldsStayOutOfTheJSON() throws {
        func keys(_ value: some Encodable) throws -> Set<String> {
            let object = try JSONSerialization.jsonObject(with: JSONEncoder().encode(value))
            return Set(try XCTUnwrap(object as? [String: Any]).keys)
        }
        XCTAssertEqual(try keys(ILPlannedSet()), ["kind", "reps", "weightKg"])
        XCTAssertEqual(try keys(ILTrainingPlan(id: 1)), ["id", "name", "createdAt"])
        XCTAssertEqual(try keys(ILMetaTrainingPlan(id: 1)), ["id", "name", "createdAt"])
        XCTAssertFalse(try keys(ILWorkoutSet(id: 1)).contains("cardio"))
        XCTAssertFalse(try keys(ILTrainingData()).contains("trainingMaxes"))
        XCTAssertEqual(try keys(ILCardioBlock(durationSeconds: 60)), ["durationSeconds"])
    }

    /// Swift and Kotlin read each other's set targets and agree on which ones the editor may change.
    func testPlannedSetsMatchTheSharedFormat() throws {
        let sets = wave(bench: 7) + [
            ILPlannedSet(kind: "WARMUP", reps: 10, weightKg: 20),
            ILPlannedSet(reps: 5, weightKg: 77.5, percent: 85, week: 2, trainingMaxKg: 90),
            ILPlannedSet(reps: 1, cardio: ILCardioBlock(durationSeconds: 1200, distanceMeters: 5000.5)),
            ILPlannedSet(reps: 1, cardio: intervals),
        ]
        let shared = PlannedSets.shared.decode(value: String(decoding: try JSONEncoder().encode(sets), as: UTF8.self))
        XCTAssertEqual(
            try JSONDecoder().decode([ILPlannedSet].self, from: Data(PlannedSets.shared.encode(sets: shared).utf8)),
            sets
        )
        XCTAssertEqual(sets.map(\.usesTrainingMaxFields), shared.map(\.usesTrainingMaxFields))
        XCTAssertEqual(sets.map(\.usesTrainingMaxFields), [true, true, true, false, true, true, true])
    }

    // MARK: - Plan editor

    func testEditorKeepsAnUntouchedExerciseWithATrainingMaxExactly() throws {
        let stored = ILPlanExercise(
            id: 4, planId: 2, exerciseId: 1, orderIndex: 0, targetSets: 2, targetReps: 5,
            setTargets: wave(bench: 7), progression: cycle, restSeconds: 180
        )
        // Pounds: converting the step to the input unit and back would change it.
        var draft = IOSPlanExerciseDraft(record: stored, unitSystem: "IMPERIAL")
        XCTAssertFalse(draft.isCardio)
        XCTAssertEqual(draft.progression.scheme, .trainingMaxCycle)
        XCTAssertEqual(try record(draft, orderIndex: 0), stored)

        draft.restSeconds = 90
        draft.supersetGroupID = 1
        var expected = stored
        expected.orderIndex = 3
        expected.restSeconds = 90
        expected.supersetGroupId = 1
        XCTAssertEqual(try record(draft, orderIndex: 3), expected)
    }

    func testCardioKeepsItsTargetsAndHasNoProgression() throws {
        let stored = ILPlanExercise(
            id: 4, planId: 2, exerciseId: 1, targetSets: 1, targetReps: 1,
            setTargets: [ILPlannedSet(reps: 1, cardio: intervals)]
        )
        var draft = IOSPlanExerciseDraft(record: stored, category: "CARDIO", unitSystem: "METRIC")
        XCTAssertTrue(draft.isCardio)
        XCTAssertFalse(draft.canChooseProgression(category: "CARDIO"))
        draft.targetReps = "12"
        XCTAssertEqual(try record(draft, orderIndex: 0), stored)
    }

    func testOrdinaryTargetsStayEditable() throws {
        let stored = ILPlanExercise(
            id: 4, planId: 2, exerciseId: 1, targetSets: 1, targetReps: 8, targetWeightKg: 60,
            setTargets: [ILPlannedSet(kind: "WARMUP", reps: 10, weightKg: 20), ILPlannedSet(reps: 8, weightKg: 60)]
        )
        var draft = IOSPlanExerciseDraft(record: stored, unitSystem: "METRIC")
        XCTAssertFalse(draft.isCardio)
        XCTAssertEqual(try record(draft, orderIndex: 0), stored)

        draft.setTargets = []
        draft.targetSets = "4"
        draft.progression.scheme = .linear
        let edited = try record(draft, orderIndex: 0)
        XCTAssertEqual(edited.targetSets, 4)
        XCTAssertEqual(edited.setTargets, [])
        XCTAssertEqual(edited.progression.scheme, "LINEAR")
        XCTAssertEqual(edited.progression.ruleRevision, 2)

        draft.targetReps = "0"
        XCTAssertThrowsError(try record(draft, orderIndex: 0))
    }

    func testTrainingMaxRulesAreNotOfferedForEqualSets() {
        XCTAssertEqual(IOSProgressionScheme.selectable, [.manual, .linear, .double, .totalReps, .rpeRir])
        let name = String(localized: "Trainingsmaximum")
        for scheme in ["TM_CYCLE", "TM_AMRAP"] {
            XCTAssertEqual(IOSProgressionScheme(rawValue: scheme)?.title, name)
            XCTAssertTrue(IOSProgressionScheme(rawValue: scheme)?.summary.hasPrefix("\(name) · ") == true)
            XCTAssertEqual(ILProgressionConfig(scheme: scheme).schemeDisplayName, name)
        }
        XCTAssertEqual(ILExercise(category: "CARDIO").categoryDisplayName, String(localized: "Cardio"))
    }

    func testDeloadKeepsTheOtherFieldsOfASlot() {
        let slot = ILPlannedSet(reps: 5, weightKg: 100, percent: 85, amrap: true, week: 2, trainingMaxKg: 117.5)
        let target = ILProgressionTarget(sets: 1, reps: 5, weightKg: 100)
        var row = IOSWorkoutExerciseRow(
            id: "test", exercise: ILExercise(),
            target: ILWorkoutPlanTarget(id: 1, target: target, setTargets: [slot]),
            displayTarget: target, sets: [], previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
        XCTAssertEqual(row.loggingSlots, [slot])
        row.deloadMode = "REDUCE_INTENSITY_BY_15_PERCENT"
        var lighter = slot
        lighter.weightKg = 85
        XCTAssertEqual(row.loggingSlots, [lighter])
    }

    // MARK: - Shared store

    /// Load, edit and save as the plan editor does it, through the strict `plan.save` command.
    func testPlanSurvivesLoadEditAndSave() async throws {
        let (store, content) = try await importedStore()
        let plan = try XCTUnwrap(store.data?.trainingPlans.first)
        XCTAssertEqual(plan.category, "Kraft")
        let before = planExercises(of: plan, in: store)
        XCTAssertEqual(before, content.planExercises)

        var rows = before.map { IOSPlanExerciseDraft(record: $0, unitSystem: "METRIC") }
        XCTAssertEqual(rows.map(\.isCardio), [false, before[1].setTargets.contains { $0.cardio != nil }, false])
        rows.swapAt(0, 1)
        rows[1].restSeconds = 240
        rows[2].targetReps = "12"
        var renamed = plan
        renamed.name = "XCTest umbenannt"
        let records = try rows.enumerated().map { try record($1, planID: plan.id, orderIndex: $0) }
        let saved = await store.savePlan(renamed, exercises: records)
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")

        XCTAssertEqual(store.data?.trainingPlans.first, renamed)
        let after = planExercises(of: plan, in: store)
        var expected = [before[1], before[0], before[2]]
        for index in expected.indices { expected[index].orderIndex = index }
        expected[1].restSeconds = 240
        expected[2].targetReps = 12
        XCTAssertEqual(after, expected)
    }

    func testMetaPlanSaveKeepsTheCategoryAndNeverMovesTheProgram() async throws {
        let (store, content) = try await importedStore()
        let stored = try XCTUnwrap(store.data?.metaTrainingPlans.first)
        XCTAssertEqual(stored, content.metaTrainingPlans.first)

        // An editor that was opened a week ago still holds the old position.
        var stale = stored
        stale.name = "XCTest umbenannt"
        stale.programCycle = 1
        stale.programWeek = 1
        stale.programWeekStartedAt = nil
        stale.programCycleStartedAt = nil
        let saved = await store.saveMetaPlan(stale, items: store.data?.metaPlanItems ?? [])
        XCTAssertTrue(saved, store.errorMessage ?? "metaplan.save failed")
        var expected = stored
        expected.name = stale.name
        XCTAssertEqual(store.data?.metaTrainingPlans.first, expected)
    }

    /// Everything the shared core sends comes back unchanged from the Swift models.
    func testSwiftModelsDropNothingOfASchema18Snapshot() async throws {
        let (store, content) = try await importedStore()
        XCTAssertEqual(store.data?.trainingMaxes, content.trainingMaxes)
        XCTAssertEqual(store.data?.workoutPlanTargets, content.workoutPlanTargets)
        XCTAssertEqual(store.data?.workoutSets, content.workoutSets)

        let feature = IosTrainingFeature()
        defer { feature.close() }
        let snapshot = Data(try XCTUnwrap(feature.currentJson()).utf8)
        let mirrored = try JSONEncoder().encode(JSONDecoder().decode(ILTrainingData.self, from: snapshot))
        XCTAssertEqual(
            try JSONSerialization.jsonObject(with: mirrored) as? NSDictionary,
            try JSONSerialization.jsonObject(with: snapshot) as? NSDictionary
        )
    }

    func testCategoryLockIsTranslated() async throws {
        let (store, content) = try await importedStore()
        var bench = try XCTUnwrap(store.data?.exercises.first { $0.id == content.planExercises[2].exerciseId })
        bench.category = "CARDIO"
        let saved = await store.saveExercise(bench)
        XCTAssertFalse(saved)
        try assertTranslated("Zwischen Kraft und Cardio kannst du nicht wechseln, solange es Sätze oder Pläne zu dieser Übung gibt.", shown: store.errorMessage)
    }

    func testDataOfANewerAppVersionGetsAnUnderstandableMessage() async throws {
        let store = IOSTrainingStore()
        let before = try XCTUnwrap(store.data)
        let current = try JSONSerialization.jsonObject(with: JSONEncoder().encode(before))
        var newer = try XCTUnwrap(current as? [String: Any])
        newer["schemaVersion"] = before.schemaVersion + 1
        newer["unknownField"] = 1
        let bytes = try JSONSerialization.data(withJSONObject: newer)
        let message = "Diese Daten stammen aus einer neueren App-Version. Aktualisiere die App, um sie zu verwenden."

        // Settings check a backup before they offer the import.
        let settings = IosSettingsFeature()
        defer { settings.close() }
        let error: String? = await withCheckedContinuation { continuation in
            settings.inspectBackup(base64Data: bytes.base64EncodedString()) { _, error in
                continuation.resume(returning: error)
            }
        }
        XCTAssertEqual(error, message)

        let imported = await store.command("backup.import", fields: ["json": String(decoding: bytes, as: UTF8.self)])
        XCTAssertFalse(imported)
        try assertTranslated(message, shown: store.errorMessage)
        XCTAssertEqual(store.data, before)
    }

    // MARK: - Programs

    /// The commands and queries of the bridge, from a missing training max to the next week.
    func testProgramRunsThroughTheBridge() async throws {
        let (store, content) = try await importedStore()
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let squat = content.planExercises[0].exerciseId
        let bench = content.planExercises[2].exerciseId
        func object(_ json: String?) throws -> [String: Any] {
            try XCTUnwrap(JSONSerialization.jsonObject(with: Data(try XCTUnwrap(json).utf8)) as? [String: Any])
        }

        let before = store.data
        let rejected = await store.startWorkout(name: "XCTest", planId: 1)
        XCTAssertFalse(rejected)
        try assertTranslated("Für dieses Training fehlt ein Trainingsmaximum.", shown: store.errorMessage)
        XCTAssertEqual(store.data, before)
        let preparation = try object(feature.workoutStartJson(planId: 1, metaPlanId: 0, week: 0))
        XCTAssertEqual(preparation["metaPlanId"] as? Int, 1)
        XCTAssertEqual(preparation["requiredExerciseIds"] as? [Int64], [squat, bench])
        XCTAssertEqual(preparation["missingExerciseIds"] as? [Int64], [bench])

        let set = await store.command("trainingmax.set", fields: ["values": [["exerciseId": bench, "valueKg": 60]]])
        XCTAssertTrue(set, store.errorMessage ?? "trainingmax.set failed")
        let invalidWeek = await store.command("metaplan.setWeek", fields: ["metaPlanId": 1, "week": 3])
        XCTAssertFalse(invalidWeek)
        try assertTranslated("Diese Woche gibt es in diesem Programm nicht.", shown: store.errorMessage)
        let week = await store.command("metaplan.setWeek", fields: ["metaPlanId": 1, "week": 1])
        XCTAssertTrue(week, store.errorMessage ?? "metaplan.setWeek failed")

        let started = await store.startWorkout(name: "XCTest", planId: 1)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        XCTAssertEqual(session.metaPlanId, 1)
        let target = try XCTUnwrap(store.data?.workoutPlanTargets.first { $0.sessionId == session.id && $0.exerciseId == squat })
        XCTAssertEqual(target.setTargets.map(\.weightKg), [77.5, 37.5])
        XCTAssertEqual(target.setTargets.map(\.trainingMaxKg), [90, 60])
        XCTAssertNil(IOSWorkoutNextSetCoach.evaluate(
            sets: [ILWorkoutSet(id: 9, sessionId: session.id, exerciseId: squat, setNumber: 1, reps: 5, weightKg: 77.5, setType: "NORMAL", rpe: 9.5)],
            target: target, intensitySystem: "RPE"
        ))

        let logged = await store.saveSet(ILWorkoutSet(
            sessionId: session.id, exerciseId: squat, setNumber: 1, reps: 5, weightKg: 77.5,
            setType: "NORMAL", completedAt: session.startTime, planTargetSnapshotId: target.id
        ))
        XCTAssertTrue(logged, store.errorMessage ?? "set.add failed")
        let finished = await store.command("workout.finish", fields: [
            "sessionId": session.id, "autoApplyProgression": true, "unitSystem": "METRIC",
        ])
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        let programs = try JSONSerialization.jsonObject(with: Data(try XCTUnwrap(feature.programsJson()).utf8)) as? [[String: Any]]
        XCTAssertEqual(programs?.first?["week"] as? Int, 2)
        XCTAssertEqual(programs?.first?["weekCount"] as? Int, 2)
        XCTAssertEqual(feature.trainingMaxSuggestionsJson(unitSystem: "METRIC"), "[]")
    }

    /// The setting travels with the start: a cycle that ended with a skip has no finish to do it.
    func testAStartTakesOverOpenIncreases() async throws {
        let (store, imported) = try await importedStore()
        let squat = imported.planExercises[0].exerciseId
        let bench = imported.planExercises[2].exerciseId
        // Both weeks of the last cycle are done and nobody has decided yet.
        var content = imported
        content.workoutSessions.append(ILWorkoutSession(
            id: 2, startTime: 2_100, endTime: 2_400, durationSeconds: 1, name: "XCTest", planId: 1, metaPlanId: 1
        ))
        content.workoutPlanTargets.append(ILWorkoutPlanTarget(
            id: 2, sessionId: 2, planId: 1, exerciseId: squat,
            target: ILProgressionTarget(sets: 1, reps: 3, weightKg: 80),
            setTargets: [ILPlannedSet(reps: 3, weightKg: 80, percent: 90, amrap: true, week: 2, trainingMaxKg: 90)],
            progression: cycle
        ))
        content.workoutSets.append(ILWorkoutSet(
            id: 3, sessionId: 2, exerciseId: squat, setNumber: 1, reps: 5, weightKg: 80, setType: "NORMAL",
            completedAt: 2_300, planTargetSnapshotId: 2
        ))
        content.metaTrainingPlans[0].programCycleStartedAt = 2_500
        content.metaTrainingPlans[0].programWeek = 1
        content.trainingMaxes.append(ILTrainingMax(id: 3, exerciseId: bench, valueKg: 60, recordedAt: 900))
        let json = String(decoding: try JSONEncoder().encode(content), as: UTF8.self)
        let changed = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(changed, store.errorMessage ?? "backup.import failed")
        let step = try XCTUnwrap(cycle.incrementValue)

        store.autoApplyProgression = true
        let started = await store.startWorkout(name: "XCTest", planId: 1)

        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        XCTAssertEqual(store.data?.trainingMaxes.last?.exerciseId, squat)
        XCTAssertEqual(store.data?.trainingMaxes.last?.valueKg, 90 + step)
        let session = try XCTUnwrap(store.data?.activeSession)
        let target = store.data?.workoutPlanTargets.first { $0.sessionId == session.id && $0.exerciseId == squat }
        XCTAssertEqual(target?.setTargets.first?.trainingMaxKg, 90 + step)
    }

    func testMessagesOfProgramsAreTranslated() throws {
        for message in [
            "Für dieses Training fehlt ein Trainingsmaximum.",
            "Prozente vom Trainingsmaximum gehen nicht bei Übungen mit Körpergewicht oder Unterstützung.",
            "Dieser Plan gehört zu mehreren Programmen. Starte ihn aus dem Meta-Plan.",
            "Wähle zuerst die Woche für dieses Training.",
            "Diese Woche gibt es in diesem Programm nicht.",
            "Das ist kein gültiges Trainingsmaximum.",
        ] {
            try assertTranslated(message, shown: ilSharedMessage(message))
        }
    }

    // MARK: - Helpers

    private func record(_ draft: IOSPlanExerciseDraft, planID: Int64 = 2, orderIndex: Int) throws -> ILPlanExercise {
        try draft.record(planID: planID, orderIndex: orderIndex, exerciseName: "Test", unitSystem: "METRIC").get()
    }

    private func planExercises(of plan: ILTrainingPlan, in store: IOSTrainingStore) -> [ILPlanExercise] {
        (store.data?.planExercises ?? []).filter { $0.planId == plan.id }.sorted { $0.orderIndex < $1.orderIndex }
    }

    /// A fixed German text of the shared core: shown in the app language, with its own
    /// translation in every language.
    private func assertTranslated(_ key: String, shown: String?, line: UInt = #line) throws {
        XCTAssertEqual(shown, ilSharedMessage(key), line: line)
        for language in ["en", "fr", "es", "pt", "ru", "zh-Hans", "ja"] {
            let path = try XCTUnwrap(Bundle.main.path(forResource: language, ofType: "lproj"))
            let text = try XCTUnwrap(Bundle(path: path)).localizedString(forKey: key, value: nil, table: nil)
            XCTAssertNotEqual(text, key, language, line: line)
        }
    }

    /// Replaces the history of the simulator with one that uses every schema 18 field and puts
    /// the previous one back after the test.
    private func importedStore() async throws -> (store: IOSTrainingStore, content: ILTrainingData) {
        let store = IOSTrainingStore()
        let previous = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let previousJSON = try XCTUnwrap(feature.currentJson())
        addTeardownBlock { @MainActor in
            let restored = await store.command("backup.import", fields: ["json": previousJSON])
            XCTAssertTrue(restored, store.errorMessage ?? "restore failed")
        }

        let strength = previous.exercises.filter { !$0.isCustom && $0.category == "LANGHANTEL" }
        let squat = try XCTUnwrap(strength.first).id
        let bench = try XCTUnwrap(strength.dropFirst().first).id
        let row = (previous.exercises.map(\.id).max() ?? 0) + 1
        let cardio = ILExercise(id: row, name: "XCTest Rudern", primaryMuscleGroup: "RUECKEN", category: "CARDIO", isCustom: true)

        var content = ILTrainingData(schemaVersion: 18, exercises: previous.exercises + [cardio])
        content.trainingPlans = [ILTrainingPlan(id: 1, name: "XCTest Plan", createdAt: 1, category: "Kraft")]
        content.planExercises = [
            ILPlanExercise(id: 1, planId: 1, exerciseId: squat, orderIndex: 0, targetSets: 2, targetReps: 5,
                           setTargets: wave(bench: bench), progression: cycle, restSeconds: 180),
            ILPlanExercise(id: 2, planId: 1, exerciseId: row, orderIndex: 1, targetSets: 1, targetReps: 1,
                           setTargets: [ILPlannedSet(reps: 1, cardio: intervals)]),
            ILPlanExercise(id: 3, planId: 1, exerciseId: bench, orderIndex: 2, targetSets: 3, targetReps: 10, targetWeightKg: 40),
        ]
        content.metaTrainingPlans = [ILMetaTrainingPlan(
            id: 1, name: "XCTest Programm", createdAt: 1, programCycle: 2, programWeek: 2,
            programWeekStartedAt: 2_500, programCycleStartedAt: 900, category: "5-3-1"
        )]
        content.metaPlanItems = [ILMetaPlanItem(id: 1, metaPlanId: 1, trainingPlanId: 1, orderIndex: 0)]
        content.trainingMaxes = [
            ILTrainingMax(id: 1, exerciseId: squat, valueKg: 87.5, recordedAt: 500),
            ILTrainingMax(id: 2, exerciseId: squat, valueKg: 90, recordedAt: 900),
        ]
        content.workoutSessions = [ILWorkoutSession(id: 1, startTime: 1_000, endTime: 2_000, durationSeconds: 1, name: "XCTest", planId: 1, metaPlanId: 1)]
        content.workoutPlanTargets = [ILWorkoutPlanTarget(
            id: 1, sessionId: 1, planId: 1, exerciseId: squat,
            target: ILProgressionTarget(sets: 1, reps: 5, weightKg: 77.5),
            setTargets: [ILPlannedSet(reps: 5, weightKg: 77.5, percent: 85, amrap: true, week: 1, trainingMaxKg: 90)],
            progression: cycle
        )]
        content.workoutSets = [
            ILWorkoutSet(id: 1, sessionId: 1, exerciseId: squat, setNumber: 1, reps: 8, weightKg: 77.5, setType: "NORMAL", completedAt: 1_500, planTargetSnapshotId: 1),
            ILWorkoutSet(id: 2, sessionId: 1, exerciseId: row, setNumber: 1, setType: "NORMAL", completedAt: 1_800,
                         cardio: ILCardioBlock(durationSeconds: 1_200, distanceMeters: 4_800)),
        ]

        let json = String(decoding: try JSONEncoder().encode(content), as: UTF8.self)
        let imported = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")
        return (store, content)
    }
}

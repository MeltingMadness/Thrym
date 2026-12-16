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

    // MARK: - Rows of a replaced slot

    func testOpenSlotsSubtractWorkSetsOfTheOriginalAndDropWeights() {
        let original = targetRow(a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100), logged: [set(1, of: a, number: 1, target: 7)])

        let open = IOSWorkoutReplacement.openSlots(of: original)

        XCTAssertEqual(open.count, 2)
        XCTAssertEqual(open.map(\.weightKg), [0, 0])
        XCTAssertEqual(open.map(\.reps), [8, 8])
    }

    func testOpenSlotsTakeTheRemainingIndividualTargets() {
        var percent = ILPlannedSet(kind: "NORMAL", reps: 8, weightKg: 100)
        percent.percent = 80
        percent.percentOfExerciseId = 1
        percent.trainingMaxKg = 125
        percent.week = 2
        var amrap = ILPlannedSet(kind: "NORMAL", reps: 4, weightKg: 120)
        amrap.amrap = true
        amrap.week = 2
        let original = targetRow(
            a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100),
            setTargets: [ILPlannedSet(kind: "WARMUP", reps: 5, weightKg: 40), percent, ILPlannedSet(kind: "NORMAL", reps: 6, weightKg: 110), amrap],
            logged: [set(1, of: a, number: 1, type: "WARMUP", target: 7), set(2, of: a, number: 2, target: 7)]
        )

        let open = IOSWorkoutReplacement.openSlots(of: original)

        XCTAssertEqual(open.map(\.reps), [6, 4])
        XCTAssertEqual(open.map(\.weightKg), [0, 0])
        XCTAssertTrue(open.allSatisfy { $0.percent == nil && $0.percentOfExerciseId == nil && $0.trainingMaxKg == nil && !$0.amrap && $0.week == nil })
    }

    func testOpenSlotsKeepWarmupsWhileTheOriginalHasNoSets() {
        let original = targetRow(
            a, target: ILProgressionTarget(sets: 2, reps: 8, weightKg: 100),
            setTargets: [ILPlannedSet(kind: "WARMUP", reps: 5, weightKg: 40), ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(reps: 8, weightKg: 100)]
        )

        XCTAssertEqual(IOSWorkoutReplacement.openSlots(of: original).map(\.kind), ["WARMUP", "NORMAL", "NORMAL"])
    }

    func testCardioSlotKeepsItsBlockTarget() {
        let jogging = ILExercise(id: 117, name: "Joggen", category: "CARDIO")
        var slot = ILPlannedSet(reps: 1)
        slot.cardio = ILCardioBlock(durationSeconds: 1_800)
        let original = targetRow(jogging, target: ILProgressionTarget(sets: 1, reps: 1, weightKg: 0), setTargets: [slot])

        XCTAssertEqual(IOSWorkoutReplacement.openSlots(of: original).map(\.cardio), [ILCardioBlock(durationSeconds: 1_800)])
    }

    func testReplacementRowPrefill() {
        let slots = [ILPlannedSet(reps: 8, weightKg: 0), ILPlannedSet(reps: 8, weightKg: 0)]
        var separate = replacementRow(slots: slots, countsForHistory: false, previousWorkWeightKg: nil)
        XCTAssertEqual(separate.defaultWeightKg, 0)
        XCTAssertEqual(separate.prefilledReps, 0)
        XCTAssertNil(separate.targetID)
        XCTAssertEqual(separate.remainingPlannedSets, 2)

        let counted = replacementRow(slots: slots, countsForHistory: true, previousWorkWeightKg: 80)
        XCTAssertEqual(counted.defaultWeightKg, 80)
        XCTAssertEqual(counted.prefilledReps, 8)

        var percent = ILPlannedSet(reps: 8, weightKg: 100)
        percent.percent = 80
        percent.trainingMaxKg = 125
        percent.week = 1
        let program = replacementRow(slots: slots, countsForHistory: true, previousWorkWeightKg: nil, setTargets: [percent, percent])
        XCTAssertFalse(program.usesPercent)
        XCTAssertFalse(program.hasProgramTargets)
        XCTAssertFalse(program.takesPerformedValues)
        XCTAssertFalse(program.hasBodyweightTarget)
        XCTAssertNil(program.progressionTarget)
        XCTAssertNil(program.programWeek)
        XCTAssertNil(program.trainingMaxKg)
        XCTAssertEqual(program.nextSetNumber, 1)

        separate = replacementRow(
            slots: slots, countsForHistory: false, previousWorkWeightKg: nil,
            sets: [ILWorkoutSet(id: 5, sessionId: 1, exerciseId: b.id, setNumber: 1, reps: 7, weightKg: 85, completedAt: 1)]
        )
        XCTAssertEqual(separate.defaultWeightKg, 85)
        XCTAssertEqual(separate.prefilledReps, 7)
        XCTAssertEqual(separate.remainingPlannedSets, 1)
    }

    /// Simple view, A had individual set targets: the lines after the active one carry B's own
    /// prefill and the slot's reps, never A's plan weights (Android's `replacementSlotDraft`).
    func testUpcomingLinesOfAReplacementUseItsOwnPrefill() {
        let row = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 6), ILPlannedSet(reps: 4)],
            countsForHistory: true, previousWorkWeightKg: 40,
            setTargets: [ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(reps: 6, weightKg: 110), ILPlannedSet(reps: 4, weightKg: 120)]
        )

        XCTAssertEqual(row.tableRows.map(\.state), [.active, .upcoming(weightKg: 40, reps: 6), .upcoming(weightKg: 40, reps: 4)])
        XCTAssertEqual(row.prefilledReps, 8)
        XCTAssertEqual(row.defaultWeightKg, 40)

        let separate = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 6)], countsForHistory: false, previousWorkWeightKg: nil,
            setTargets: [ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(reps: 6, weightKg: 110)]
        )
        XCTAssertEqual(separate.tableRows.map(\.state), [.active, .upcoming(weightKg: 0, reps: 0)])
    }

    /// "Nein, getrennt halten": once B has a set, the reps follow the plan slot like on Android:
    /// with individual set targets the next slot's, otherwise B's last work set, else the slot's.
    func testRepsOfAReplacementKeptApartFollowTheSlotsOnceBHasASet() {
        let warmup = ILWorkoutSet(id: 5, sessionId: 1, exerciseId: b.id, setNumber: 1, reps: 12, weightKg: 20, setType: "WARMUP", completedAt: 1)
        let onlyWarmup = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil, sets: [warmup]
        )
        XCTAssertEqual(onlyWarmup.prefilledReps, 8)

        let first = ILWorkoutSet(id: 6, sessionId: 1, exerciseId: b.id, setNumber: 1, reps: 7, weightKg: 85, setType: "NORMAL", completedAt: 2)
        let individual = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 5), ILPlannedSet(reps: 3)], countsForHistory: false, previousWorkWeightKg: nil,
            setTargets: [ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(reps: 5, weightKg: 110), ILPlannedSet(reps: 3, weightKg: 120)],
            sets: [first]
        )
        XCTAssertEqual(individual.prefilledReps, 5)
        XCTAssertEqual(individual.tableRows.map(\.state).suffix(2), [.active, .upcoming(weightKg: 85, reps: 3)])

        let plain = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil, sets: [first]
        )
        XCTAssertEqual(plain.prefilledReps, 7)
    }

    /// A's plan settings stay with A: an RPE/RIR slot does not ask B for the effort, and the
    /// entry does not say that the values come from A's set targets.
    func testReplacementTakesNoPlanSettingsOfA() {
        var rpe = planTarget(exercise: a, setTargets: [ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(reps: 8, weightKg: 100)])
        rpe.progression.scheme = "RPE_RIR"
        let planned = IOSWorkoutExerciseRow(
            id: "target-7", exercise: a, target: rpe, displayTarget: rpe.target, sets: [],
            previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
        XCTAssertTrue(planned.showsTableIntensity)
        XCTAssertEqual(planned.entrySourceCaption, String(localized: "Satzvorgabe aus dem Plan · editierbar"))

        let row = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: nil,
            setTargets: rpe.setTargets, scheme: "RPE_RIR"
        )
        XCTAssertEqual(row.target?.progression.scheme, "RPE_RIR")
        XCTAssertFalse(row.showsTableIntensity)
        // Nothing comes from the plan: the caption of an added exercise.
        XCTAssertEqual(row.entrySourceCaption, String(localized: "Werte für diesen Satz"))
        let separate = replacementRow(slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil)
        XCTAssertEqual(separate.entrySourceCaption, String(localized: "Werte für diesen Satz"))
        let afterSet = replacementRow(
            slots: [ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil,
            sets: [ILWorkoutSet(id: 6, sessionId: 1, exerciseId: b.id, setNumber: 1, reps: 8, weightKg: 22.5, setType: "NORMAL", completedAt: 2)]
        )
        XCTAssertEqual(afterSet.entrySourceCaption, String(localized: "Werte aus dem letzten Satz übernommen · editierbar"))

        let withHistory = replacementRow(
            slots: [ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: 40, setTargets: [ILPlannedSet(reps: 8, weightKg: 100)]
        )
        XCTAssertEqual(withHistory.entrySourceCaption, String(localized: "Gewicht aus dem letzten Training · editierbar"))
    }

    /// A replacement that knows no weight of its own starts with an empty weight field, as on
    /// Android, and its upcoming lines leave the weight open instead of naming the body weight.
    func testReplacementWithoutOwnWeightStartsEmpty() {
        let separate = replacementRow(slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil)
        XCTAssertEqual(separate.entryWeightText(unitSystem: "METRIC"), "")
        XCTAssertEqual(IOSWorkoutSimplePrefill(row: separate, unitSystem: "METRIC").weight, "")
        XCTAssertFalse(separate.upcomingShowsWeight(0))

        let withHistory = replacementRow(slots: [ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: 40)
        XCTAssertEqual(withHistory.entryWeightText(unitSystem: "METRIC"), "40")

        let afterSet = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: false, previousWorkWeightKg: nil,
            sets: [ILWorkoutSet(id: 6, sessionId: 1, exerciseId: b.id, setNumber: 1, reps: 8, weightKg: 22.5, setType: "NORMAL", completedAt: 2)]
        )
        XCTAssertEqual(afterSet.entryWeightText(unitSystem: "METRIC"), IOSNumber.format(22.5))
        XCTAssertTrue(afterSet.upcomingShowsWeight(22.5))

        // A bodyweight exercise means 0 kg once it has done a set so, not before.
        let dips = ILExercise(id: 9, name: "Dips", category: "EIGENGEWICHT")
        let freshDips = replacementRow(slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: nil, exercise: dips)
        XCTAssertEqual(freshDips.entryWeightText(unitSystem: "METRIC"), "")
        XCTAssertEqual(IOSWorkoutSimplePrefill(row: freshDips, unitSystem: "METRIC").weight, "")
        XCTAssertFalse(freshDips.upcomingShowsWeight(0))
        let doneDips = replacementRow(
            slots: [ILPlannedSet(reps: 8), ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: nil,
            sets: [ILWorkoutSet(id: 7, sessionId: 1, exerciseId: dips.id, setNumber: 1, reps: 8, weightKg: 0, setType: "NORMAL", completedAt: 2)],
            exercise: dips
        )
        XCTAssertEqual(doneDips.entryWeightText(unitSystem: "METRIC"), "0")
        XCTAssertTrue(doneDips.upcomingShowsWeight(0))

        // Outside a replacement nothing changes.
        let plain = targetRow(a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100))
        XCTAssertEqual(plain.entryWeightText(unitSystem: "METRIC"), "100")
    }

    func testSpokenTitleNamesTheReplacedExercise() {
        let row = replacementRow(slots: [ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: nil)
        XCTAssertEqual(row.spokenTitle, String(localized: "\(b.displayName), ersetzt \(a.displayName)"))

        let plain = targetRow(a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100))
        XCTAssertEqual(plain.spokenTitle, plain.listTitle)
    }

    // MARK: - Row building, added exercises, rest timer, chips

    func testRowsBuildTheReplacedSlot() throws {
        let rowing = ILExercise(id: 5, name: "Rudern eng", category: "LANGHANTEL", isCustom: true)
        var slot = planTarget(exercise: a)
        slot.supersetGroupId = 4
        slot.replacementExerciseId = b.id
        slot.replacementCountsForHistory = false
        slot.alternativeExerciseIds = [c.id]
        let session = ILWorkoutSession(id: 1, startTime: 1_000, planId: 9)
        let data = ILTrainingData(
            exercises: [a, b, c, rowing],
            workoutSessions: [session],
            workoutSets: [
                set(1, of: a, number: 1, target: 7),
                set(2, of: b, number: 1, weightKg: 70),
                set(3, of: rowing, number: 1, weightKg: 50)
            ],
            workoutPlanTargets: [slot]
        )

        let rows = IOSWorkoutScreen.exerciseRows(
            session: session, data: data, addedAdHocIDs: [3, 5], deloadMode: "NONE",
            sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
        )

        XCTAssertEqual(rows.map(\.id), ["target-7", "adhoc-5"])
        let row = rows[0]
        XCTAssertEqual(row.exercise.id, b.id)
        XCTAssertEqual(row.replacedExercise?.id, a.id)
        XCTAssertEqual(row.priorSets.count, 1)
        XCTAssertEqual(row.sets.count, 1)
        XCTAssertEqual(row.loggingSlots.count, 2)
        XCTAssertEqual(row.remainingPlannedSets, 1)
        XCTAssertEqual(row.displayTarget?.sets, 2)
        XCTAssertEqual(row.displayTarget?.weightKg, 0)
        XCTAssertEqual(row.previousSets, [])
        XCTAssertNil(row.part)
        XCTAssertFalse(row.countsForHistory)
        XCTAssertEqual(row.target?.supersetGroupId, 4)
        XCTAssertEqual(row.alternativeChips.map(\.exercise.id), [a.id, c.id])
    }

    /// Plan 3 × 8: A logs one set, then B takes the slot. The progress stays 1/3 and reaches 3/3
    /// with B's two sets, like Android's `plannedSlotCount()`.
    func testPlannedSetsOfAReplacedSlotKeepWhatAFilled() throws {
        var slot = planTarget(exercise: a)
        slot.replacementExerciseId = b.id
        let session = ILWorkoutSession(id: 1, startTime: 1_000, planId: 9)
        func rows(_ sets: [ILWorkoutSet]) -> [IOSWorkoutExerciseRow] {
            IOSWorkoutScreen.exerciseRows(
                session: session,
                data: ILTrainingData(exercises: [a, b], workoutSessions: [session], workoutSets: sets, workoutPlanTargets: [slot]),
                addedAdHocIDs: [], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
            )
        }
        let prior = set(1, of: a, number: 1, target: 7)

        let swapped = rows([prior])
        XCTAssertEqual(swapped[0].priorSlotCount, 1)
        XCTAssertEqual(swapped.plannedSetCount, 3)
        let afterSwap = IOSWorkoutBlockProgress(rows: swapped)
        XCTAssertEqual(afterSwap.planned, 3)
        XCTAssertEqual(afterSwap.logged, 1)
        XCTAssertFalse(swapped.allPlannedSetsDone)

        let done = rows([prior, set(2, of: b, number: 1, weightKg: 70), set(3, of: b, number: 2, weightKg: 70)])
        XCTAssertEqual(done.plannedSetCount, 3)
        let finished = IOSWorkoutBlockProgress(rows: done)
        XCTAssertEqual(finished.planned, 3)
        XCTAssertEqual(finished.logged, 3)
        XCTAssertTrue(done.allPlannedSetsDone)
    }

    /// The summary shows A with its sets before the swap as a row of its own, then B; without
    /// such sets only B is left. Like Android's `forSummary()`.
    func testSummaryRowsSplitAReplacedSlotIntoAAndB() throws {
        var slot = planTarget(exercise: a)
        slot.replacementExerciseId = b.id
        let session = ILWorkoutSession(id: 1, startTime: 1_000, endTime: 2_000, planId: 9)
        let prior = set(1, of: a, number: 1, target: 7)
        let bSets = [set(2, of: b, number: 1, weightKg: 70), set(3, of: b, number: 2, weightKg: 70)]
        let rows = IOSWorkoutScreen.exerciseRows(
            session: session,
            data: ILTrainingData(exercises: [a, b], workoutSessions: [session], workoutSets: [prior] + bSets, workoutPlanTargets: [slot]),
            addedAdHocIDs: [], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
        )

        let summary = rows.forSummary
        XCTAssertEqual(summary.map(\.exercise.id), [a.id, b.id])
        XCTAssertEqual(summary.map(\.sets.count), [1, 2])
        XCTAssertEqual(Set(summary.map(\.id)).count, 2)
        XCTAssertNil(summary[0].replacedExercise)
        XCTAssertNil(summary[0].target)
        XCTAssertEqual(summary[1], rows[0])
        XCTAssertEqual(rows[0].sessionSets.map(\.id), [1, 2, 3])

        let onlyB = IOSWorkoutScreen.exerciseRows(
            session: session,
            data: ILTrainingData(exercises: [a, b], workoutSessions: [session], workoutSets: bSets, workoutPlanTargets: [slot]),
            addedAdHocIDs: [], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
        )
        XCTAssertEqual(onlyB.forSummary, onlyB)
    }

    /// A deload does not shorten B: like an added exercise it gets the planned open sets, as on
    /// Android (`replacementTarget` works on the raw snapshot).
    func testDeloadLeavesTheSlotsOfAReplacementAsPlanned() {
        var slot = planTarget(exercise: a, target: ILProgressionTarget(sets: 4, reps: 8, weightKg: 100))
        slot.replacementExerciseId = b.id
        let session = ILWorkoutSession(id: 1, startTime: 1_000, planId: 9)
        let rows = IOSWorkoutScreen.exerciseRows(
            session: session,
            data: ILTrainingData(exercises: [a, b], workoutSessions: [session], workoutSets: [set(1, of: a, number: 1, target: 7)], workoutPlanTargets: [slot]),
            addedAdHocIDs: [], deloadMode: "HALVE_SET_VOLUME", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
        )

        XCTAssertEqual(rows[0].loggingSlots.count, 3)
        XCTAssertEqual(rows[0].remainingPlannedSets, 3)
        XCTAssertEqual(rows[0].priorSlotCount, 1)
        XCTAssertEqual(rows.plannedSetCount, 4)
        XCTAssertEqual(rows[0].displayTarget?.sets, 3)
        XCTAssertEqual(rows[0].displayTarget?.reps, 8)
    }

    /// After "Zurück zu A" B's sets stay as an added exercise and keep saying that they do not
    /// count; "Vorher: A" counts only A's work sets and is left out for warm-ups alone.
    func testNotesOfAReplacementAndOfTheSetsItLeftBehind() {
        var slot = planTarget(exercise: a)
        let session = ILWorkoutSession(id: 1, startTime: 1_000, planId: 9)
        var excluded = set(2, of: b, number: 1, weightKg: 70)
        excluded.excludedFromExerciseHistory = true
        func rows(_ slot: ILWorkoutPlanTarget, _ sets: [ILWorkoutSet]) -> [IOSWorkoutExerciseRow] {
            IOSWorkoutScreen.exerciseRows(
                session: session,
                data: ILTrainingData(exercises: [a, b], workoutSessions: [session], workoutSets: sets, workoutPlanTargets: [slot]),
                addedAdHocIDs: [], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
            )
        }

        let back = rows(slot, [excluded])
        XCTAssertEqual(back.map(\.id), ["target-7", "adhoc-\(b.id)"])
        XCTAssertFalse(back[0].showsHistoryExclusionNote)
        XCTAssertTrue(back[1].showsHistoryExclusionNote)

        slot.replacementExerciseId = b.id
        slot.replacementCountsForHistory = false
        let warmup = set(1, of: a, number: 1, type: "WARMUP", target: 7)
        let swapped = rows(slot, [warmup, excluded])
        XCTAssertTrue(swapped[0].showsHistoryExclusionNote)
        XCTAssertEqual(swapped[0].priorWorkSetCount, 0)
        XCTAssertEqual(rows(slot, [warmup, set(3, of: a, number: 2, target: 7), excluded])[0].priorWorkSetCount, 1)

        slot.replacementCountsForHistory = true
        XCTAssertFalse(rows(slot, [set(4, of: b, number: 1, weightKg: 70)])[0].showsHistoryExclusionNote)
    }

    /// Marks at the end of the workout look at A too, whose sets before the swap are logged, like
    /// Android's completion screen, which gets the summary rows.
    func testMarksOfTheCompletionCoverTheReplacedExercise() {
        var slot = planTarget(exercise: a)
        slot.replacementExerciseId = b.id
        let session = ILWorkoutSession(id: 1, startTime: 1_000, endTime: 2_000, planId: 9)
        let rows = IOSWorkoutScreen.exerciseRows(
            session: session,
            data: ILTrainingData(
                exercises: [a, b], workoutSessions: [session],
                workoutSets: [set(1, of: a, number: 1, target: 7), set(2, of: b, number: 1, weightKg: 70)], workoutPlanTargets: [slot]
            ),
            addedAdHocIDs: [], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
        )

        XCTAssertEqual(IOSWorkoutCompletionScreen.markExercises(of: rows).map(\.id), [a.id, b.id])
    }

    func testAdHocIDsLeaveOutCurrentReplacements() {
        let free = [
            ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1, completedAt: 10),
            ILWorkoutSet(id: 2, sessionId: 1, exerciseId: 6, setNumber: 1, completedAt: 20)
        ]

        XCTAssertEqual(IOSWorkoutExerciseLayout.adHocExerciseIDs(added: [3, 5], sets: free, replacing: [3]), [5, 6])
    }

    func testRestTimerKeyMapsFreeReplacementSetsToTheirSlot() {
        var first = planTarget(exercise: a)
        first.replacementExerciseId = 3
        var second = ILWorkoutPlanTarget(id: 8, sessionId: 2, planId: 9, exerciseId: 1, orderIndex: 0)
        second.replacementExerciseId = 4
        let targets = [first, second]

        XCTAssertEqual(IOSWorkoutReplacement.restTimerRowKey(for: ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 3, setNumber: 1), targets: targets), "target-7")
        XCTAssertEqual(IOSWorkoutReplacement.restTimerRowKey(for: ILWorkoutSet(id: 2, sessionId: 1, exerciseId: 4, setNumber: 1), targets: targets), "adhoc-4")
        XCTAssertEqual(
            IOSWorkoutReplacement.restTimerRowKey(for: ILWorkoutSet(id: 3, sessionId: 1, exerciseId: 3, setNumber: 1, planTargetSnapshotId: 9), targets: targets),
            "target-9"
        )
    }

    func testChipsOfAReplacedSlot() {
        let archived = ILExercise(id: 10, name: "Bankdrücken alt", category: "LANGHANTEL", isCustom: true, isArchived: true)
        let jogging = ILExercise(id: 11, name: "Joggen", category: "CARDIO")
        let elsewhere = ILExercise(id: 12, name: "Fliegende", category: "KURZHANTEL")
        let byID = Dictionary(uniqueKeysWithValues: [a, b, c, archived, jogging, elsewhere].map { ($0.id, $0) })
        var slot = planTarget(exercise: a)
        slot.alternativeExerciseIds = [c.id, 10, 11, 12, b.id]
        slot.replacementExerciseId = b.id

        let chips = IOSWorkoutReplacement.alternativeChips(target: slot, original: a, exercisesByID: byID, blocked: [12], sessionActive: true)

        XCTAssertEqual(chips.map(\.exercise.id), [a.id, c.id])
        XCTAssertEqual(chips.map(\.isOriginal), [true, false])
        XCTAssertEqual(chips[0].title, String(localized: "Zurück zu \(a.displayName)"))
        XCTAssertEqual(chips[1].accessibilityLabel, String(localized: "Zu \(c.displayName) wechseln"))

        slot.replacementExerciseId = nil
        let plain = IOSWorkoutReplacement.alternativeChips(target: slot, original: a, exercisesByID: byID, blocked: [12], sessionActive: true)
        XCTAssertEqual(plain.map(\.exercise.id), [c.id, b.id])
        XCTAssertFalse(plain.contains(where: \.isOriginal))
        XCTAssertEqual(IOSWorkoutReplacement.alternativeChips(target: slot, original: a, exercisesByID: byID, blocked: [], sessionActive: false), [])
    }

    // MARK: - Exercise picker

    /// A new exercise from the picker of a slot starts as the slot's kind, like Android's
    /// `newExerciseForm`: a cardio slot creates cardio, not a barbell exercise.
    func testNewExerciseStartsAsTheKindOfTheSlot() {
        let jogging = ILExercise(id: 117, name: "Joggen", primaryMuscleGroup: "GANZKOERPER", category: "CARDIO")
        let withCardio = ["LANGHANTEL", "KURZHANTEL", "CARDIO"]
        let start = IOSExerciseEditorScreen.startingKind(of: jogging, categories: withCardio, muscleGroups: ILMuscleGroups.selectable)
        XCTAssertEqual(start.category, "CARDIO")

        let bench = IOSExerciseEditorScreen.startingKind(of: c, categories: withCardio, muscleGroups: ILMuscleGroups.selectable)
        XCTAssertEqual(bench.category, "KURZHANTEL")
        XCTAssertEqual(bench.primaryMuscle, ILMuscleGroups.code(c.primaryMuscleGroup))

        let none = IOSExerciseEditorScreen.startingKind(of: nil, categories: withCardio, muscleGroups: ILMuscleGroups.selectable)
        XCTAssertEqual(none.category, "LANGHANTEL")
        XCTAssertEqual(none.primaryMuscle, "BRUST")
        XCTAssertEqual(
            IOSExerciseEditorScreen.startingKind(of: jogging, categories: ["LANGHANTEL"], muscleGroups: ILMuscleGroups.selectable).category,
            "LANGHANTEL"
        )
    }

    func testCreatedExerciseIsPickedInSingleSelection() {
        let single = IOSWorkoutExercisePicker.afterCreating(b, singleSelection: true, selected: [])
        XCTAssertEqual(single.pick?.id, b.id)
        XCTAssertEqual(single.selected, [])

        let multi = IOSWorkoutExercisePicker.afterCreating(b, singleSelection: false, selected: [])
        XCTAssertNil(multi.pick)
        XCTAssertEqual(multi.selected, [b.id])
        XCTAssertEqual(IOSWorkoutExercisePicker.afterCreating(b, singleSelection: false, selected: multi.selected).selected, [b.id])
    }

    // MARK: - Swap in the workout

    func testHistoryQuestionOnlyForCountedHistoryWithoutFreeSets() {
        let current = ILWorkoutSession(id: 3, startTime: 3_000, planId: 9)
        let earlier = ILWorkoutSession(id: 1, startTime: 1_000, endTime: 1_500)
        let counted = set(1, of: b, session: 1, number: 1)
        var excluded = counted
        excluded.excludedFromExerciseHistory = true

        XCTAssertTrue(IOSWorkoutReplacement.asksHistoryQuestion(
            exercise: b, session: current, data: ILTrainingData(workoutSessions: [earlier, current], workoutSets: [counted])
        ))
        XCTAssertFalse(IOSWorkoutReplacement.asksHistoryQuestion(
            exercise: b, session: current,
            data: ILTrainingData(workoutSessions: [earlier, current], workoutSets: [counted, set(2, of: b, session: 3, number: 1)])
        ))
        XCTAssertFalse(IOSWorkoutReplacement.asksHistoryQuestion(
            exercise: b, session: current, data: ILTrainingData(workoutSessions: [earlier, current], workoutSets: [excluded])
        ))
    }

    func testDraftsOfARowAreRemoved() {
        let drafts = IOSWorkoutEntryDrafts()
        let row = targetRow(a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100))
        let draft = IOSWorkoutEntryDraft(prefill: IOSWorkoutSimplePrefill(row: row, unitSystem: "METRIC"), intensityScale: "RPE")
        drafts["1-target-7-2-METRIC-false-false"] = draft
        drafts["1-target-8-1-METRIC-false-false"] = draft
        drafts["1-target-70-1-METRIC-false-false"] = draft
        drafts.cardio["1-target-7-cardio-METRIC"] = IOSCardioEntry(prefill: IOSCardioPrefill())

        drafts.remove(rowID: "target-7", sessionID: 1)

        XCTAssertNil(drafts["1-target-7-2-METRIC-false-false"])
        XCTAssertNil(drafts.cardio["1-target-7-cardio-METRIC"])
        XCTAssertEqual(drafts["1-target-8-1-METRIC-false-false"], draft)
        XCTAssertEqual(drafts["1-target-70-1-METRIC-false-false"], draft)
    }

    /// A replacement picked while another write runs waits for it instead of being dropped.
    func testReplaceWaitsForTheWriteInFlight() async throws {
        let store = try await emptyStore()
        let data = try XCTUnwrap(store.data)
        let a = try id("Bankdrücken (Langhantel)", in: data)
        let b = try id("Schrägbankdrücken (Langhantel)", in: data)
        let saved = await store.savePlan(ILTrainingPlan(id: 0, name: "XCTest", createdAt: 1), exercises: [
            ILPlanExercise(exerciseId: a, orderIndex: 0, targetSets: 3, targetReps: 8, targetWeightKg: 100)
        ])
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first)
        let started = await store.startWorkout(name: plan.name, planId: plan.id)
        XCTAssertTrue(started, store.errorMessage ?? "plan start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        let target = try XCTUnwrap(store.data?.workoutPlanTargets.first { $0.sessionId == session.id })

        let write = Task { @MainActor in
            await store.saveSet(ILWorkoutSet(
                sessionId: session.id, exerciseId: a, setNumber: 1, reps: 8, weightKg: 100, setType: "NORMAL",
                completedAt: Int64(Date().timeIntervalSince1970 * 1_000), planTargetSnapshotId: target.id
            ))
        }
        var spins = 0
        while !store.isBusy && spins < 1_000 { await Task.yield(); spins += 1 }
        XCTAssertTrue(store.isBusy, "the set is still being written")

        let replaced = await store.replaceExercise(sessionID: session.id, targetID: target.id, exerciseID: b, countsForHistory: true)

        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise was dropped")
        let logged = await write.value
        XCTAssertTrue(logged)
        XCTAssertEqual(store.data?.workoutPlanTargets.first { $0.id == target.id }?.replacementExerciseId, b)
    }

    // MARK: - Finish

    func testFinishChoicesFollowThePlanAtFinish() {
        let session = ILWorkoutSession(id: 1, startTime: 1_000, planId: 9)
        var slot = planTarget(exercise: a)
        slot.replacementExerciseId = b.id
        func data(planRows: [ILPlanExercise], slot: ILWorkoutPlanTarget) -> ILTrainingData {
            ILTrainingData(exercises: [a, b, c], workoutSessions: [session], planExercises: planRows, workoutPlanTargets: [slot])
        }

        let choices = IOSWorkoutReplacement.finishChoices(
            session: session, data: data(planRows: [ILPlanExercise(id: 1, planId: 9, exerciseId: a.id, orderIndex: 0)], slot: slot)
        )
        XCTAssertEqual(choices.count, 1)
        XCTAssertEqual(choices.first?.targetID, 7)
        XCTAssertEqual(choices.first?.options, [.rememberAsAlternative, .replaceInPlan, .keepPlan])
        XCTAssertEqual(choices.first?.title, String(localized: "\(b.displayName) statt \(a.displayName)"))

        let known = IOSWorkoutReplacement.finishChoices(
            session: session,
            data: data(planRows: [ILPlanExercise(id: 1, planId: 9, exerciseId: a.id, orderIndex: 0, alternativeExerciseIds: [b.id])], slot: slot)
        )
        XCTAssertEqual(known.first?.options, [.keepPlan, .replaceInPlan])

        var percentSlot = slot
        var percent = ILPlannedSet(reps: 5, weightKg: 80)
        percent.percent = 80
        percentSlot.setTargets = [percent]
        let program = IOSWorkoutReplacement.finishChoices(
            session: session, data: data(planRows: [ILPlanExercise(id: 1, planId: 9, exerciseId: a.id, orderIndex: 0)], slot: percentSlot)
        )
        XCTAssertEqual(program.first?.options, [.rememberAsAlternative, .keepPlan])

        XCTAssertEqual(IOSWorkoutReplacement.finishChoices(
            session: session, data: data(planRows: [ILPlanExercise(id: 1, planId: 9, exerciseId: 5, orderIndex: 0)], slot: slot)
        ), [])
        XCTAssertEqual(IOSWorkoutReplacement.finishChoices(session: session, data: data(planRows: [], slot: slot)), [])
    }

    func testPlanChangesLeaveOutReplacedRows() {
        let plain = targetRow(a, target: ILProgressionTarget(sets: 3, reps: 8, weightKg: 100))
        let replaced = replacementRow(slots: [ILPlannedSet(reps: 8)], countsForHistory: true, previousWorkWeightKg: nil)

        XCTAssertEqual([plain, replaced].filter(\.takesPerformedValues).map(\.exercise.id), [a.id])
    }

    // MARK: - Flow through the real store (stands in for a UI test)

    /// Replace, log, finish, remember and the chip at the next start, through the store and the
    /// same functions the screen uses.
    func testReplaceLogFinishRememberAndChipOnNextStart() async throws {
        let store = try await emptyStore()
        let catalog = try XCTUnwrap(store.data)
        let a = try id("Bankdrücken (Langhantel)", in: catalog)
        let b = try id("Schrägbankdrücken (Langhantel)", in: catalog)
        let c = try id("Bankdrücken (Kurzhantel)", in: catalog)
        let original = try XCTUnwrap(catalog.exercises.first { $0.id == a })
        let replacement = try XCTUnwrap(catalog.exercises.first { $0.id == b })
        func now() -> Int64 { Int64(Date().timeIntervalSince1970 * 1_000) }
        func rows(_ session: ILWorkoutSession) throws -> [IOSWorkoutExerciseRow] {
            IOSWorkoutScreen.exerciseRows(
                session: session, data: try XCTUnwrap(store.data), addedAdHocIDs: [], deloadMode: "NONE",
                sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF"
            )
        }

        // 1. A free workout with B 80 × 8.
        let startedFree = await store.startWorkout(name: "XCTest frei")
        XCTAssertTrue(startedFree, store.errorMessage ?? "workout.start failed")
        let free = try XCTUnwrap(store.data?.activeSession)
        let loggedFree = await store.saveSet(ILWorkoutSet(
            sessionId: free.id, exerciseId: b, setNumber: 1, reps: 8, weightKg: 80, setType: "NORMAL", completedAt: now()
        ))
        XCTAssertTrue(loggedFree, store.errorMessage ?? "set.add failed")
        let finishedFree = await store.finishWorkout(sessionID: free.id)
        XCTAssertTrue(finishedFree, store.errorMessage ?? "workout.finish failed")

        // 2. A plan: A 3 × 8 @ 100 with the alternative C.
        let saved = await store.savePlan(ILTrainingPlan(id: 0, name: "XCTest", createdAt: 1), exercises: [
            ILPlanExercise(exerciseId: a, orderIndex: 0, targetSets: 3, targetReps: 8, targetWeightKg: 100, alternativeExerciseIds: [c])
        ])
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first)

        // 3. Start: the slot offers C.
        let started = await store.startWorkout(name: plan.name, planId: plan.id)
        XCTAssertTrue(started, store.errorMessage ?? "plan start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        let t = try XCTUnwrap(store.data?.workoutPlanTargets.first { $0.sessionId == session.id }?.id)
        XCTAssertEqual(try rows(session).first { $0.id == "target-\(t)" }?.alternativeChips.map(\.exercise.id), [c])

        // 4. A 100 × 8 at the slot.
        let loggedA = await store.saveSet(ILWorkoutSet(
            sessionId: session.id, exerciseId: a, setNumber: 1, reps: 8, weightKg: 100, setType: "NORMAL",
            completedAt: now(), planTargetSnapshotId: t
        ))
        XCTAssertTrue(loggedA, store.errorMessage ?? "set.add A failed")

        // 5. and 6. B from the list asks; "Nein, getrennt halten".
        XCTAssertTrue(IOSWorkoutReplacement.asksHistoryQuestion(exercise: replacement, session: session, data: try XCTUnwrap(store.data)))
        let replaced = await store.replaceExercise(sessionID: session.id, targetID: t, exerciseID: b, countsForHistory: false)
        XCTAssertTrue(replaced, store.errorMessage ?? "workout.replaceExercise failed")

        // 7. The slot now shows B with the two open sets, without last time's numbers.
        var row = try XCTUnwrap(try rows(session).first { $0.id == "target-\(t)" })
        XCTAssertEqual(row.exercise.id, b)
        XCTAssertEqual(row.priorSets.count, 1)
        XCTAssertEqual(row.remainingPlannedSets, 2)
        XCTAssertEqual(row.defaultWeightKg, 0)
        XCTAssertTrue(row.previousSets.isEmpty)
        XCTAssertEqual(row.alternativeChips.map(\.isOriginal), [true, false])
        XCTAssertEqual(row.alternativeChips.first?.title, String(localized: "Zurück zu \(original.displayName)"))
        let english = try XCTUnwrap(Bundle.main.path(forResource: "en", ofType: "lproj").flatMap(Bundle.init(path:)))
        XCTAssertEqual(english.localizedString(forKey: "Zurück zu %@", value: "<missing>", table: nil), "Back to %@")

        // 8. B 85 × 8 is a free set kept out of B's history, timed at the slot.
        let loggedB = await store.saveSet(ILWorkoutSet(
            sessionId: session.id, exerciseId: b, setNumber: row.nextSetNumber, reps: 8, weightKg: 85, setType: "NORMAL",
            completedAt: now(), planTargetSnapshotId: row.targetID
        ))
        XCTAssertTrue(loggedB, store.errorMessage ?? "set.add B failed")
        var data = try XCTUnwrap(store.data)
        let setB = try XCTUnwrap(data.workoutSets.first { $0.sessionId == session.id && $0.exerciseId == b })
        XCTAssertEqual(row.nextSetNumber, 1)
        XCTAssertTrue(setB.excludedFromExerciseHistory)
        XCTAssertNil(setB.planTargetSnapshotId)
        XCTAssertEqual(IOSWorkoutReplacement.restTimerRowKey(for: setB, targets: data.workoutPlanTargets), "target-\(t)")
        XCTAssertFalse(try rows(session).contains { $0.id == "adhoc-\(b)" })
        XCTAssertFalse(IOSWorkoutRecords.recordInputs(exerciseID: b, data: data).contains { $0.id == setB.id })

        // 9. Deleted and brought back by undo: the flag stays.
        let deleted = await store.command("set.delete", fields: ["id": setB.id])
        XCTAssertTrue(deleted, store.errorMessage ?? "set.delete failed")
        var restored = setB
        restored.id = 0
        let undone = await store.saveSet(restored, restoredExcludedFromExerciseHistory: restored.excludedFromExerciseHistory)
        XCTAssertTrue(undone, store.errorMessage ?? "restore failed")
        data = try XCTUnwrap(store.data)
        XCTAssertEqual(data.workoutSets.filter { $0.sessionId == session.id && $0.exerciseId == b }.map(\.excludedFromExerciseHistory), [true])
        row = try XCTUnwrap(try rows(session).first { $0.id == "target-\(t)" })
        XCTAssertEqual(row.remainingPlannedSets, 1)

        // 10. and 11. Finish with "Als Alternative merken".
        let choices = IOSWorkoutReplacement.finishChoices(session: session, data: data)
        XCTAssertEqual(choices.map(\.targetID), [t])
        XCTAssertEqual(choices.first?.options.first, .rememberAsAlternative)
        let finished = await store.finishWorkout(
            sessionID: session.id, decisions: [ReplacementDecisionInput(targetId: t, decision: .rememberAsAlternative)]
        )
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")

        // 12. The plan keeps A and has B as the second alternative.
        XCTAssertEqual(store.data?.planExercises.first?.exerciseId, a)
        XCTAssertEqual(store.data?.planExercises.first?.alternativeExerciseIds, [c, b])

        // 13. The next start offers both; B's numbers come from the workout that counted.
        let again = await store.startWorkout(name: plan.name, planId: plan.id)
        XCTAssertTrue(again, store.errorMessage ?? "second plan start failed")
        let next = try XCTUnwrap(store.data?.activeSession)
        let nextRow = try XCTUnwrap(try rows(next).first { $0.target != nil })
        XCTAssertEqual(nextRow.alternativeChips.map(\.exercise.id), [c, b])
        XCTAssertEqual(
            IOSWorkoutScreen.previousExerciseSets(
                exerciseID: b, currentSession: next, data: try XCTUnwrap(store.data), sharesHistory: false, fallbackToGlobal: true
            ).map(\.weightKg),
            [80]
        )
    }

    // MARK: - Helpers

    private func set(
        _ id: Int64, of exercise: ILExercise, session: Int64 = 1, number: Int, type: String = "NORMAL",
        reps: Int = 8, weightKg: Double = 100, target: Int64? = nil
    ) -> ILWorkoutSet {
        ILWorkoutSet(
            id: id, sessionId: session, exerciseId: exercise.id, setNumber: number, reps: reps, weightKg: weightKg,
            setType: type, completedAt: 1_000 + id, planTargetSnapshotId: target
        )
    }

    private func planTarget(
        id: Int64 = 7, exercise: ILExercise, target: ILProgressionTarget = ILProgressionTarget(sets: 3, reps: 8, weightKg: 100),
        setTargets: [ILPlannedSet] = []
    ) -> ILWorkoutPlanTarget {
        ILWorkoutPlanTarget(
            id: id, sessionId: 1, planId: 9, exerciseId: exercise.id, orderIndex: 0,
            target: target, setTargets: setTargets
        )
    }

    private func targetRow(
        _ exercise: ILExercise, target: ILProgressionTarget, setTargets: [ILPlannedSet] = [], logged: [ILWorkoutSet] = []
    ) -> IOSWorkoutExerciseRow {
        let planned = planTarget(exercise: exercise, target: target, setTargets: setTargets)
        return IOSWorkoutExerciseRow(
            id: "target-7", exercise: exercise, target: planned, displayTarget: target, sets: logged,
            previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
    }

    /// Slot 7 of A, logged with B.
    private func replacementRow(
        slots: [ILPlannedSet], countsForHistory: Bool, previousWorkWeightKg: Double?,
        setTargets: [ILPlannedSet] = [], sets: [ILWorkoutSet] = [], scheme: String = "MANUAL", exercise: ILExercise? = nil
    ) -> IOSWorkoutExerciseRow {
        var target = planTarget(exercise: a, setTargets: setTargets)
        target.progression.scheme = scheme
        var row = IOSWorkoutExerciseRow(
            id: "target-7", exercise: exercise ?? b, target: target,
            displayTarget: ILProgressionTarget(sets: slots.filter { $0.kind != "WARMUP" }.count, reps: 8, weightKg: 0),
            sets: sets, previousWorkWeightKg: previousWorkWeightKg, nextSetRecommendation: nil
        )
        row.replacedExercise = a
        row.countsForHistory = countsForHistory
        row.replacementSlots = slots
        return row
    }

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

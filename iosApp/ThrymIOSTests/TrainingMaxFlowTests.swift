import Shared
import XCTest
@testable import ThrymIOS

/// Programs from the first start to the new training max, through the real bridge: the questions
/// before a start, the cards of the workout and the suggestions after it.
@MainActor
final class TrainingMaxFlowTests: XCTestCase {
    // MARK: - Start

    /// Adds "5-3-1 für Einsteiger", enters the training maxes, trains the first day and ends it.
    func testBeginnerProgramFromTemplateToFinishedWorkout() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_drei_eins_einsteiger", in: store)
        let data = try XCTUnwrap(store.data)
        let plan = try XCTUnwrap(data.trainingPlans.first { $0.id == program.planID })

        // The start stores nothing yet, it asks.
        let outcome = await store.requestWorkoutStart(name: plan.name, planId: plan.id)
        XCTAssertEqual(outcome, .asking)
        XCTAssertEqual(store.data, data)
        let request = try XCTUnwrap(store.startRequest)
        XCTAssertEqual(request.preparation.metaPlanId, program.metaPlanID)
        XCTAssertEqual(request.preparation.missingExerciseIds.map(data.exerciseName), [
            data.exerciseName(try id("Kniebeuge (Langhantel)", in: data)), data.exerciseName(try id("Bankdrücken (Langhantel)", in: data)),
        ])
        // A second tap does not open a second sheet or start anyway.
        let again = await store.requestWorkoutStart(name: plan.name, planId: plan.id)
        XCTAssertEqual(again, .asking)
        XCTAssertEqual(store.startRequest, request)
        XCTAssertNil(store.data?.activeSession)
        store.startRequest = nil

        // What the sheet does: one typed value, one calculated from a set (60 kg × 1 at 90 %).
        var squat = draft(request.preparation.missingExerciseIds[0])
        squat.valueText = "90"
        var bench = draft(request.preparation.missingExerciseIds[1])
        bench.mode = .fromSet
        XCTAssertNil(bench.valueKg(share: .usual, unitSystem: "METRIC"))
        bench.weightText = "60"
        bench.repsText = "1"
        XCTAssertEqual(bench.valueKg(share: .usual, unitSystem: "METRIC"), 55)
        let values = try [squat, bench].map { ($0.exerciseID, try XCTUnwrap($0.valueKg(share: .usual, unitSystem: "METRIC"))) }
        let saved = await store.setTrainingMaxes(values)
        XCTAssertTrue(saved, store.errorMessage ?? "trainingmax.set failed")
        let started = await store.startWorkout(name: plan.name, planId: plan.id)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")

        let session = try XCTUnwrap(store.data?.activeSession)
        XCTAssertEqual(session.metaPlanId, program.metaPlanID)
        let rows = try rows(of: session, in: store)
        XCTAssertEqual(rows[0].loggingSlots.map(\.weightKg), [57.5, 67.5, 77.5] + Array(repeating: 57.5, count: 5))
        XCTAssertEqual(rows[1].loggingSlots.map(\.weightKg), [35, 42.5, 47.5] + Array(repeating: 35, count: 5))
        XCTAssertEqual(rows[0].programWeek, 1)
        XCTAssertEqual(rows[0].trainingMaxKg, 90)
        XCTAssertNil(rows[0].part)

        // Two sets as planned; the third asks for the reps and never logs the minimum by itself.
        for number in 1...2 {
            try await log(rows[0], number: number, reps: 5, in: store, session: session)
        }
        let top = try self.rows(of: session, in: store)[0]
        XCTAssertEqual(top.amrapMinimum, 5)
        let prefill = IOSWorkoutSimplePrefill(row: top, unitSystem: "METRIC")
        XCTAssertEqual(prefill.weight, IOSNumber.format(77.5))
        XCTAssertEqual(prefill.reps, "")
        try await log(top, number: 3, reps: 8, in: store, session: session)
        let next = try self.rows(of: session, in: store)[0]
        XCTAssertNil(next.amrapMinimum)
        XCTAssertEqual(next.defaultWeightKg, 57.5)
        XCTAssertEqual(next.prefilledReps, 5)

        let finished = await store.finishWorkout(sessionID: session.id)
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        XCTAssertNil(store.data?.activeSession)
        XCTAssertEqual(store.trainingMaxSuggestions, [])
        XCTAssertEqual(store.programStatuses.first?.donePlanIds, [plan.id])

        // The next day only asks for what is still missing.
        let second = try XCTUnwrap(dayPlans(program, in: store).dropFirst().first)
        let preparation = try XCTUnwrap(store.startPreparation(planId: second, metaPlanId: program.metaPlanID))
        XCTAssertEqual(preparation.missingExerciseIds, try [id("Kreuzheben", in: data), id("Schulterdrücken (Langhantel)", in: data)])
    }

    func testAnOrdinaryPlanStartsWithoutAnyQuestion() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_mal_fuenf", in: store)
        XCTAssertFalse(try XCTUnwrap(store.data).hasPrograms)
        XCTAssertNil(store.startPreparation(planId: program.planID))

        let outcome = await store.requestWorkoutStart(name: "XCTest", planId: program.planID)

        XCTAssertEqual(outcome, .started)
        XCTAssertNil(store.startRequest)
        XCTAssertNotNil(store.data?.activeSession)
        XCTAssertNil(try rows(of: XCTUnwrap(store.data?.activeSession), in: store).first?.amrapMinimum)
    }

    func testAPlanInTwoProgramsAsksForTheProgram() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_drei_eins_einsteiger", in: store)
        let saved = await store.saveMetaPlan(
            ILMetaTrainingPlan(name: "XCTest Zweites", createdAt: 1),
            items: [ILMetaPlanItem(trainingPlanId: program.planID, orderIndex: 0)]
        )
        XCTAssertTrue(saved, store.errorMessage ?? "metaplan.save failed")

        let outcome = await store.requestWorkoutStart(name: "XCTest", planId: program.planID)

        XCTAssertEqual(outcome, .asking)
        let preparation = try XCTUnwrap(store.startRequest?.preparation)
        XCTAssertEqual(preparation.programIds.count, 2)
        // Started from a program nobody has to choose.
        let direct = store.startPreparation(planId: program.planID, metaPlanId: program.metaPlanID)
        XCTAssertEqual(direct?.programIds, [])
    }

    func testAPlanWithWeeksOutsideAProgramAsksForTheWeek() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_drei_eins_einsteiger", in: store)
        let deleted = await store.deleteMetaPlan(id: try XCTUnwrap(program.metaPlanID), withPlans: false)
        XCTAssertTrue(deleted, store.errorMessage ?? "metaplan.delete failed")

        let preparation = try XCTUnwrap(store.startPreparation(planId: program.planID))
        XCTAssertTrue(preparation.chooseWeek)
        XCTAssertEqual(preparation.weekCount, 3)
        XCTAssertEqual(preparation.week, 1)
        let chosen = try XCTUnwrap(store.startPreparation(planId: program.planID, week: 2))
        XCTAssertFalse(chosen.chooseWeek)
        XCTAssertEqual(chosen.missingExerciseIds.count, 2)
    }

    /// The store opens the same plan or declines another one, so no answer would count.
    func testDuringAWorkoutAPlanStartAsksNothing() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_drei_eins_einsteiger", in: store)
        let free = await store.startWorkout(name: "XCTest")
        XCTAssertTrue(free, store.errorMessage ?? "workout.start failed")
        let running = try XCTUnwrap(store.data?.activeSession)

        let other = await store.requestWorkoutStart(name: "XCTest", planId: program.planID, metaPlanId: program.metaPlanID)

        XCTAssertEqual(other, .failed)
        XCTAssertNotNil(store.errorMessage)
        XCTAssertNil(store.startRequest)
        XCTAssertEqual(store.data?.trainingMaxes, [])
        XCTAssertEqual(store.data?.activeSession, running)
        store.errorMessage = nil

        // The same plan with weeks outside of a program: opened without asking for the week again.
        let discarded = await store.command("workout.cancel", fields: ["sessionId": running.id])
        XCTAssertTrue(discarded, store.errorMessage ?? "workout.cancel failed")
        let deleted = await store.deleteMetaPlan(id: try XCTUnwrap(program.metaPlanID), withPlans: false)
        XCTAssertTrue(deleted, store.errorMessage ?? "metaplan.delete failed")
        try await setMissingTrainingMaxes(planID: program.planID, week: 1, in: store)
        let started = await store.startWorkout(name: "XCTest", planId: program.planID, week: 1)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let first = try XCTUnwrap(store.data?.activeSession)

        let same = await store.requestWorkoutStart(name: "XCTest", planId: program.planID)

        XCTAssertEqual(same, .started)
        XCTAssertNil(store.startRequest)
        XCTAssertEqual(store.data?.activeSession?.id, first.id)
    }

    // MARK: - Cards of one exercise

    func testVolumeProgramKeepsItsTwoCardsApart() async throws {
        let store = try await emptyStore()
        let program = try await install("fuenf_drei_eins_volumen", in: store)
        let data = try XCTUnwrap(store.data)
        let squatDay = try XCTUnwrap(dayPlans(program, in: store).first { planID in
            data.planExercises.contains { $0.planId == planID && $0.exerciseId == (try? id("Kniebeuge (Langhantel)", in: data)) }
        })
        let squat = try id("Kniebeuge (Langhantel)", in: data)
        await store.setTrainingMaxes([(squat, 90)])
        let started = await store.startWorkout(name: "XCTest", planId: squatDay)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let first = try XCTUnwrap(store.data?.activeSession)

        let cards = try rows(of: first, in: store).filter { $0.exercise.id == squat }
        XCTAssertEqual(cards.map(\.part), [IOSWorkoutCardPart(number: 1, count: 2), IOSWorkoutCardPart(number: 2, count: 2)])
        XCTAssertEqual(cards[1].listTitle, "\(cards[1].exercise.displayName) · \(String(localized: "Teil \(2) von \(2)"))")
        XCTAssertEqual(cards[1].loggingSlots.map(\.weightKg), Array(repeating: 45, count: 5))
        try await log(cards[0], number: 1, reps: 5, in: store, session: first)
        try await log(cards[1], number: 1, reps: 10, in: store, session: first)
        let finished = await store.finishWorkout(sessionID: first.id)
        XCTAssertTrue(finished)

        // "Letzte Sätze" of a card come from the same card.
        let restarted = await store.startWorkout(name: "XCTest", planId: squatDay)
        XCTAssertTrue(restarted, store.errorMessage ?? "workout.start failed")
        let after = try XCTUnwrap(store.data)
        let second = try XCTUnwrap(after.activeSession)
        for (card, weight) in [(cards[0], 57.5), (cards[1], 45)] {
            let previous = IOSWorkoutScreen.previousExerciseSets(
                exerciseID: squat, currentSession: second, data: after, sharesHistory: false,
                position: card.target?.orderIndex
            )
            XCTAssertEqual(previous.map(\.weightKg), [weight])
        }
    }

    // MARK: - After the cycle

    func testACompletedCycleSuggestsEveryExerciseOnceAndADecisionClosesIt() async throws {
        let store = try await emptyStore()
        let (program, last) = try await trainCycle(in: store)
        let data = try XCTUnwrap(store.data)
        let squat = try id("Kniebeuge (Langhantel)", in: data)

        var review = IOSTrainingMaxReview()
        review.update(scope: .session(last), store: store)
        XCTAssertEqual(review.completedCycle, 1)
        XCTAssertEqual(review.entries.count, 4)
        XCTAssertEqual(review.acceptable.count, 4)
        let entry = try XCTUnwrap(review.entries.first { $0.exerciseID == squat })
        XCTAssertEqual(entry.open.suggestion.suggested, .increase)
        XCTAssertEqual(entry.open.suggestion.suggestedKg, 95)
        XCTAssertEqual(entry.reason, String(localized: "In allen Wochen geschafft"))
        // Every other workout of the cycle has nothing to show.
        let earlier = try XCTUnwrap(data.workoutSessions.first { $0.id != last })
        var other = IOSTrainingMaxReview()
        other.update(scope: .session(earlier.id), store: store)
        XCTAssertTrue(other.isEmpty)
        var page = IOSTrainingMaxReview()
        page.update(scope: .program(try XCTUnwrap(program.metaPlanID)), store: store)
        XCTAssertEqual(page.entries.count, 4)

        // "Unverändert" closes it as well and stays on the card as a line.
        let kept = await store.setTrainingMaxes([(squat, 90)])
        XCTAssertTrue(kept, store.errorMessage ?? "trainingmax.set failed")
        review.decide([entry], data: store.data)
        review.update(scope: .session(last), store: store)
        XCTAssertEqual(review.entries.first { $0.exerciseID == squat }?.decidedKg, 90)
        XCTAssertEqual(review.entries.count, 4)
        XCTAssertEqual(review.undecided.count, 3)
    }

    func testAutomaticIncreasesAreNamedOnTheCard() async throws {
        let store = try await emptyStore()
        store.autoApplyProgression = true
        let (_, last) = try await trainCycle(in: store)
        let squat = try id("Kniebeuge (Langhantel)", in: XCTUnwrap(store.data))

        var review = IOSTrainingMaxReview()
        review.update(scope: .session(last), store: store)

        XCTAssertEqual(review.entries, [])
        XCTAssertEqual(review.completedCycle, 1)
        XCTAssertEqual(review.automatic.count, 4)
        XCTAssertEqual(
            review.automatic.first { $0.exerciseID == squat },
            IOSAutomaticTrainingMax(exerciseID: squat, previousKg: 90, valueKg: 95)
        )
    }

    /// The discarded workout frees its id, and the next one gets it again.
    func testTheIncreasesOfADiscardedWorkoutAreNotNamedInTheNextOne() async throws {
        let store = try await emptyStore()
        let program = try await install("nsuns_4", in: store)
        let data = try XCTUnwrap(store.data)
        let squat = try id("Kniebeuge (Langhantel)", in: data)
        let plan = try XCTUnwrap(dayPlans(program, in: store).first { planID in
            data.planExercises.contains { $0.planId == planID && $0.exerciseId == squat && $0.progression.scheme == "TM_AMRAP" }
        })
        try await setMissingTrainingMaxes(planID: plan, metaPlanID: program.metaPlanID, in: store)
        _ = try await trainTopSet(of: squat, reps: 3, planID: plan, program: program, in: store)
        store.autoApplyProgression = true
        let started = await store.startWorkout(planId: plan, metaPlanId: program.metaPlanID)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let discarded = try XCTUnwrap(store.data?.activeSession?.id)
        XCTAssertNotNil(store.automaticTrainingMaxes[discarded])
        let finished = await store.finishWorkout(sessionID: discarded, decisions: [])
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")

        let startedFree = await store.startWorkout(name: "Frei")
        XCTAssertTrue(startedFree, store.errorMessage ?? "workout.start failed")
        XCTAssertEqual(store.data?.activeSession?.id, discarded)
        XCTAssertNil(store.automaticTrainingMaxes[discarded])
    }

    /// nSuns suggests after the top set. Left for later, the first increase is taken over at the next
    /// start and the second one at its end; the card shows both as one change.
    func testAnExerciseRaisedAtTheStartAndAtTheEndIsOneLine() async throws {
        let store = try await emptyStore()
        let program = try await install("nsuns_4", in: store)
        let data = try XCTUnwrap(store.data)
        let squat = try id("Kniebeuge (Langhantel)", in: data)
        let plan = try XCTUnwrap(dayPlans(program, in: store).first { planID in
            data.planExercises.contains { $0.planId == planID && $0.exerciseId == squat && $0.progression.scheme == "TM_AMRAP" }
        })
        try await setMissingTrainingMaxes(planID: plan, metaPlanID: program.metaPlanID, in: store)
        let last = try await trainTopSet(of: squat, reps: 3, planID: plan, program: program, in: store)

        var review = IOSTrainingMaxReview()
        review.update(scope: .session(last), store: store)
        XCTAssertNil(review.completedCycle)
        XCTAssertTrue(review.undecided.contains { $0.exerciseID == squat })
        // "Später" leaves the card with the hint where the suggestions are.
        XCTAssertTrue(review.isAlsoAtMetaPlan)
        review.isPostponed = true
        XCTAssertFalse(review.isEmpty)
        XCTAssertEqual(review.shownEntries, [])

        store.autoApplyProgression = true
        let next = try await trainTopSet(of: squat, reps: 3, planID: plan, program: program, in: store)

        let raised = try XCTUnwrap(store.automaticTrainingMaxes[next]).filter { $0.exerciseID == squat }
        XCTAssertEqual(store.data?.trainingMaxes.filter { $0.exerciseId == squat }.count, 3)
        XCTAssertEqual(raised, [IOSAutomaticTrainingMax(
            exerciseID: squat, previousKg: 90, valueKg: try XCTUnwrap(store.data?.currentTrainingMax(exerciseID: squat)?.valueKg)
        )])
    }

    // MARK: - Rows and texts

    func testDeloadOfAPercentCardUsesTheSharedRule() throws {
        let target = ILWorkoutPlanTarget(
            id: 1, exerciseId: 1, target: ILProgressionTarget(sets: 3, reps: 5, weightKg: 57.5),
            setTargets: [(65.0, 57.5, false), (75, 67.5, false), (85, 77.5, true)].map {
                ILPlannedSet(reps: 5, weightKg: $0.1, percent: $0.0, amrap: $0.2, week: 1, trainingMaxKg: 90)
            }
        )
        XCTAssertNil(IOSWorkoutProgramDeload.slots(of: target, deloadMode: "NONE", unitSystem: "METRIC"))
        let slots = try XCTUnwrap(IOSWorkoutProgramDeload.slots(
            of: target, deloadMode: "REDUCE_SETS_BY_HALF", unitSystem: "METRIC"
        ))
        XCTAssertEqual(slots.map(\.percent), [40, 50, 60])
        XCTAssertEqual(slots.map(\.weightKg), [35, 45, 55])
        XCTAssertEqual(slots.map(\.amrap), [false, false, false])

        let row = IOSWorkoutExerciseRow(
            id: "t", exercise: ILExercise(id: 1), target: target,
            displayTarget: IOSWorkoutProgramDeload.summary(of: slots), sets: [], previousWorkWeightKg: nil,
            nextSetRecommendation: nil, deloadMode: "REDUCE_SETS_BY_HALF", deloadSlots: slots
        )
        XCTAssertEqual(row.loggingSlots, slots)
        XCTAssertEqual(row.remainingPlannedSets, 3)
        XCTAssertEqual(row.defaultWeightKg, 35)
        XCTAssertTrue(row.showsProgramDeload)

        var fixed = target
        fixed.setTargets = [ILPlannedSet(reps: 5, weightKg: 60)]
        XCTAssertNil(IOSWorkoutProgramDeload.slots(of: fixed, deloadMode: "REDUCE_SETS_BY_HALF", unitSystem: "METRIC"))
    }

    func testPlusStartsAnEmptyOpenEndedSetAtItsMinimum() {
        XCTAssertEqual(IOSWorkoutSimpleEntry.adjustedReps("", by: 1, amrapMinimum: 3), "3")
        XCTAssertEqual(IOSWorkoutSimpleEntry.adjustedReps("3", by: 1, amrapMinimum: 3), "4")
        XCTAssertEqual(IOSWorkoutSimpleEntry.adjustedReps("", by: -1, amrapMinimum: 3), "")
        XCTAssertEqual(IOSWorkoutSimpleEntry.adjustedReps("", by: 1, amrapMinimum: nil), "1")
        XCTAssertEqual(IOSWorkoutSimpleEntry.adjustedReps("1", by: -1, amrapMinimum: nil), "")
    }

    func testDraftKeepsAnUntouchedSuggestionExactlyAndFollowsTheShare() {
        var draft = IOSTrainingMaxDraft(
            exerciseID: 1, name: "X", suggestions: [.careful: 100, .usual: 105], unitSystem: "IMPERIAL"
        )
        XCTAssertTrue(draft.showsOffer)
        XCTAssertEqual(draft.valueKg(share: .usual, unitSystem: "IMPERIAL"), 105)
        draft.offer(share: .careful, unitSystem: "IMPERIAL")
        XCTAssertEqual(draft.valueKg(share: .careful, unitSystem: "IMPERIAL"), 100)
        draft.valueText = "200"
        draft.offer(share: .usual, unitSystem: "IMPERIAL")
        XCTAssertEqual(draft.valueText, "200")
        XCTAssertEqual(draft.valueKg(share: .usual, unitSystem: "IMPERIAL") ?? 0, 90.718, accuracy: 0.001)
        for invalid in ["", "0", "-5", "abc", "9999999"] {
            draft.valueText = invalid
            XCTAssertNil(draft.valueKg(share: .usual, unitSystem: "IMPERIAL"), invalid)
        }
    }

    func testTheShareIsOnlyOfferedWhereItChangesTheValue() {
        func draft(_ suggestions: [IOSTrainingMaxShare: Double], fromSets: Bool = true) -> IOSTrainingMaxDraft {
            IOSTrainingMaxDraft(
                exerciseID: 1, name: "X", suggestions: suggestions, suggestionIsFromSets: fromSets, unitSystem: "METRIC"
            )
        }
        XCTAssertFalse(draft([:]).usesShare)
        XCTAssertTrue(draft([.careful: 85, .usual: 90]).usesShare)
        var correction = draft([.careful: 90, .usual: 90], fromSets: false)
        XCTAssertFalse(correction.usesShare)
        correction.mode = .fromSet
        XCTAssertTrue(correction.usesShare)
    }

    func testReasonsNameTheDeciding() {
        func reason(_ reason: ILTrainingMaxSuggestion.Reason, missed: Int = 0, reps: Int? = nil, minimum: Int? = nil) -> String {
            IOSTrainingMaxText.reason(ILTrainingMaxSuggestion(
                exerciseId: 1, scheme: "TM_AMRAP", currentKg: 90, suggested: .keep, reason: reason, increasedKg: 92.5,
                reducedKg: 80, decisionNotBefore: 0, missedWeeks: missed, sourceSessionId: nil, topSetReps: reps
            ), topSetMinimum: minimum, stallThreshold: 3)
        }
        XCTAssertEqual(reason(.repsReached, reps: 3, minimum: 1), String(localized: "\(3) Wdh. im \("1+")-Satz"))
        XCTAssertEqual(reason(.repsReached), String(localized: "Alle Sätze geschafft"))
        XCTAssertEqual(reason(.weekMissed, missed: 1), String(localized: "\(1) Wochen verfehlt"))
        XCTAssertNotEqual(reason(.weekMissed, missed: 1), reason(.weeksMissed, missed: 2))
        XCTAssertEqual(reason(.stalled), String(localized: "\(3) Trainings in Folge ohne Steigerung"))
    }

    // MARK: - Helpers

    /// A store without plans and history; the previous content comes back after the test.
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

    private func install(_ id: String, in store: IOSTrainingStore) async throws -> IOSInstalledPlanTemplate {
        let template = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: id))
        let days = Dictionary(uniqueKeysWithValues: template.workouts.map { ($0.dayCode, $0.dayCode) })
        let added = await store.installPlanTemplate(id: id, title: "XCTest", dayNames: days, unitSystem: "METRIC")
        return try XCTUnwrap(added, store.errorMessage ?? "not installed")
    }

    private func dayPlans(_ program: IOSInstalledPlanTemplate, in store: IOSTrainingStore) -> [Int64] {
        (store.data?.metaPlanItems ?? []).filter { $0.metaPlanId == program.metaPlanID }
            .sorted { $0.orderIndex < $1.orderIndex }
            .map(\.trainingPlanId)
    }

    private func id(_ name: String, in data: ILTrainingData) throws -> Int64 {
        try XCTUnwrap(data.exercises.first { $0.name == name && !$0.isCustom }?.id, name)
    }

    private func draft(_ exerciseID: Int64) -> IOSTrainingMaxDraft {
        IOSTrainingMaxDraft(exerciseID: exerciseID, name: "X", suggestions: [:], unitSystem: "METRIC")
    }

    /// The cards of a workout as the training view builds them.
    private func rows(of session: ILWorkoutSession, in store: IOSTrainingStore) throws -> [IOSWorkoutExerciseRow] {
        let data = try XCTUnwrap(store.data)
        let targets = data.workoutPlanTargets.filter { $0.sessionId == session.id }.sorted { $0.orderIndex < $1.orderIndex }
        let parts = IOSWorkoutCardPart.parts(of: targets)
        return try targets.map { target in
            IOSWorkoutExerciseRow(
                id: "target-\(target.id)",
                exercise: try XCTUnwrap(data.exercises.first { $0.id == target.exerciseId }),
                target: target,
                displayTarget: target.target,
                sets: data.workoutSets.filter { $0.planTargetSnapshotId == target.id }.sorted { $0.setNumber < $1.setNumber },
                previousWorkWeightKg: nil,
                nextSetRecommendation: nil,
                part: parts[target.id]
            )
        }
    }

    private func log(
        _ row: IOSWorkoutExerciseRow, number: Int, reps: Int, in store: IOSTrainingStore, session: ILWorkoutSession
    ) async throws {
        let target = try XCTUnwrap(row.target)
        let saved = await store.saveSet(ILWorkoutSet(
            sessionId: session.id, exerciseId: row.exercise.id, setNumber: number, reps: reps,
            weightKg: row.loggingSlots[number - 1].weightKg, setType: "NORMAL",
            completedAt: Int64(Date().timeIntervalSince1970 * 1_000), planTargetSnapshotId: target.id
        ))
        XCTAssertTrue(saved, store.errorMessage ?? "set.add failed")
    }

    private func setMissingTrainingMaxes(
        planID: Int64, metaPlanID: Int64? = nil, week: Int? = nil, in store: IOSTrainingStore
    ) async throws {
        let preparation = try XCTUnwrap(store.startPreparation(planId: planID, metaPlanId: metaPlanID, week: week))
        XCTAssertFalse(preparation.missingExerciseIds.isEmpty)
        let saved = await store.setTrainingMaxes(preparation.missingExerciseIds.map { ($0, 90) })
        XCTAssertTrue(saved, store.errorMessage ?? "trainingmax.set failed")
    }

    /// Starts the plan, logs only the set that decides about the training max and ends the workout.
    private func trainTopSet(
        of exerciseID: Int64, reps: Int, planID: Int64, program: IOSInstalledPlanTemplate, in store: IOSTrainingStore
    ) async throws -> Int64 {
        let started = await store.startWorkout(name: "XCTest", planId: planID, metaPlanId: program.metaPlanID)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        let row = try XCTUnwrap(rows(of: session, in: store).first { $0.exercise.id == exerciseID })
        let slots = row.loggingSlots
        let top = try XCTUnwrap(slots.indices.filter { slots[$0].amrap }.max { (slots[$0].percent ?? 0) < (slots[$1].percent ?? 0) })
        try await log(row, number: top + 1, reps: reps, in: store, session: session)
        let finished = await store.finishWorkout(sessionID: session.id)
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        return session.id
    }

    /// Three weeks of "5-3-1 für Einsteiger", every top set one rep over its minimum.
    private func trainCycle(in store: IOSTrainingStore) async throws -> (IOSInstalledPlanTemplate, Int64) {
        let program = try await install("fuenf_drei_eins_einsteiger", in: store)
        let data = try XCTUnwrap(store.data)
        await store.setTrainingMaxes(try [
            (id("Kniebeuge (Langhantel)", in: data), 90), (id("Bankdrücken (Langhantel)", in: data), 55),
            (id("Kreuzheben", in: data), 107.5), (id("Schulterdrücken (Langhantel)", in: data), 45),
        ])
        var last: Int64 = 0
        for _ in 1...3 {
            for planID in dayPlans(program, in: store) {
                let started = await store.startWorkout(name: "XCTest", planId: planID, metaPlanId: program.metaPlanID)
                XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
                let session = try XCTUnwrap(store.data?.activeSession)
                last = session.id
                for row in try rows(of: session, in: store) where row.usesPercent {
                    let top = try XCTUnwrap(row.loggingSlots.firstIndex(where: \.amrap))
                    try await log(row, number: top + 1, reps: row.loggingSlots[top].reps + 1, in: store, session: session)
                }
                let finished = await store.finishWorkout(sessionID: session.id)
                XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
            }
        }
        return (program, last)
    }
}

import Shared
import XCTest
@testable import ThrymIOS

/// Percentages, weeks and the training max rules in the plan editor, and what the plans tab shows
/// about a program.
@MainActor
final class ProgramEditorTests: XCTestCase {
    private let metric = "METRIC"
    private let barbell = "LANGHANTEL"

    private func draft(_ sets: [ILPlannedSet], category: String = "LANGHANTEL") -> IOSSetTargetsDraft {
        IOSSetTargetsDraft(sets: sets, category: category, unitSystem: metric)
    }

    private func problem(_ draft: IOSSetTargetsDraft) -> IOSSetTargetsProblem? {
        if case .failure(let problem) = draft.targets(ownExerciseID: 1, unitSystem: metric) { return problem }
        return nil
    }

    private func edit(_ draft: inout IOSSetTargetsDraft, _ index: Int, _ change: (inout IOSSetDraft) -> Void) {
        var row = draft.rows[index]
        change(&row)
        draft[row.id] = row
    }

    // MARK: - Form

    func testStoredSetsComeBackUnchanged() throws {
        let sets = [
            ILPlannedSet(kind: "WARMUP", reps: 10, weightKg: 20),
            ILPlannedSet(reps: 5, percent: 62.5, percentOfExerciseId: 7, week: 1),
            ILPlannedSet(reps: 3, percent: 90, amrap: true, week: 2),
            ILPlannedSet(kind: "BACKOFF", reps: 8, weightKg: 55),
        ]
        XCTAssertEqual(try draft(sets).targets(ownExerciseID: 1, unitSystem: metric).get(), sets)
        // A reference to the exercise itself is stored as "own".
        let own = try draft(sets).targets(ownExerciseID: 7, unitSystem: metric).get()
        XCTAssertNil(own[1].percentOfExerciseId)
    }

    func testPercentIsReadWithCommaAndDotInHalfSteps() throws {
        var form = draft([ILPlannedSet(reps: 5, weightKg: 80)])
        form.usePercent(true)
        XCTAssertEqual(problem(form), .percent(week: 1))
        for (text, value) in [("62,5", 62.5), ("62.5", 62.5), ("5", 5), ("150", 150)] {
            edit(&form, 0) { $0.percent = text }
            let sets = try form.targets(ownExerciseID: 1, unitSystem: metric).get()
            XCTAssertEqual(sets, [ILPlannedSet(reps: 5, percent: value)], text)
        }
        for text in ["4,5", "150,5", "62,3", "", "x"] {
            edit(&form, 0) { $0.percent = text }
            XCTAssertEqual(problem(form), .percent(week: 1), text)
        }
        // Back to kilograms: the weight is still there.
        form.usePercent(false)
        XCTAssertEqual(try form.targets(ownExerciseID: 1, unitSystem: metric).get(), [ILPlannedSet(reps: 5, weightKg: 80)])
    }

    func testAddedWeekCopiesTheLastOneAndRemovingMovesTheOthersUp() throws {
        var form = draft([ILPlannedSet(reps: 5, percent: 85, amrap: true)])
        XCTAssertEqual(form.weekCount, 0)
        form.addWeek()
        XCTAssertEqual(form.weekCount, 2)
        XCTAssertEqual(form.selectedWeek, 2)
        edit(&form, 1) { $0.reps = "3"; $0.percent = "90" }
        form.addWeek()
        edit(&form, 2) { $0.reps = "1"; $0.percent = "95" }
        XCTAssertEqual(try form.targets(ownExerciseID: 1, unitSystem: metric).get(), [
            ILPlannedSet(reps: 5, percent: 85, amrap: true, week: 1),
            ILPlannedSet(reps: 3, percent: 90, amrap: true, week: 2),
            ILPlannedSet(reps: 1, percent: 95, amrap: true, week: 3),
        ])

        form.removeWeek(1)
        XCTAssertEqual(form.rows.map(\.week), [1, 2])
        XCTAssertEqual(form.rows.map(\.reps), ["3", "1"])
        XCTAssertEqual(form.selectedWeek, 2)
        // The last one left counts for every week.
        form.removeWeek(2)
        XCTAssertEqual(form.weekCount, 0)
        XCTAssertEqual(form.selectedWeek, 1)
        XCTAssertEqual(try form.targets(ownExerciseID: 1, unitSystem: metric).get(), [ILPlannedSet(reps: 3, percent: 90, amrap: true)])
    }

    func testWeeksEndAtTwelveAndAtAHundredSets() {
        var weeks = draft([ILPlannedSet()])
        for _ in 1...20 { weeks.addWeek() }
        XCTAssertEqual(weeks.weekCount, 12)
        XCTAssertFalse(weeks.canAddWeek)

        var sets = draft(Array(repeating: ILPlannedSet(), count: 40))
        sets.addWeek()
        XCTAssertEqual(sets.rows.count, 80)
        XCTAssertFalse(sets.canAddWeek)
        for _ in 1...30 { sets.addWorkSet(category: barbell) }
        XCTAssertEqual(sets.rows.count, 100)
    }

    func testIncompleteWeeksAreNamed() {
        let warmUp = ILPlannedSet(kind: "WARMUP", reps: 5, weightKg: 20, week: 2)
        XCTAssertEqual(problem(draft([ILPlannedSet(week: 1), warmUp])), .weekEmpty(2))
        XCTAssertEqual(problem(draft([ILPlannedSet(), ILPlannedSet(week: 1), ILPlannedSet(week: 3)])), .weekMissing(2))
        XCTAssertEqual(problem(draft([ILPlannedSet(kind: "WARMUP", reps: 5, weightKg: 20)])), .values(week: nil))
        XCTAssertEqual(problem(draft([ILPlannedSet(week: 1), ILPlannedSet(reps: 0, week: 2)])), .values(week: 2))
    }

    func testNewSetsBelongToTheSelectedWeekAndTakeItsKindOfLoad() {
        var form = draft([
            ILPlannedSet(reps: 5, percent: 85, percentOfExerciseId: 7, amrap: true, week: 1),
            ILPlannedSet(reps: 3, percent: 90, percentOfExerciseId: 7, week: 2),
        ])
        form.addWorkSet(category: barbell)
        form.addWarmUp(category: barbell)
        XCTAssertEqual(form.rows.map(\.week), [1, 1, 1, 2])
        XCTAssertEqual(form.rows.map(\.kind), ["WARMUP", "NORMAL", "NORMAL", "NORMAL"])
        XCTAssertEqual(form.rows.map(\.amrap), [false, true, false, false])
        XCTAssertTrue(form.rows.allSatisfy { $0.usesPercent && $0.referenceID == 7 })
        edit(&form, 1) { $0.kind = "WARMUP" }
        XCTAssertFalse(form.rows[1].amrap)
    }

    // MARK: - Rule

    func testARuleForTheTrainingMaxStaysWithAPercentageOfTheOwnOne() throws {
        let cycle = ILProgressionConfig(scheme: "TM_CYCLE", incrementValue: 5, incrementUnit: "METRIC", incrementKg: 5)
        let stored = ILPlanExercise(
            id: 4, planId: 2, exerciseId: 1, targetSets: 1, targetReps: 5,
            setTargets: [ILPlannedSet(reps: 5, percent: 85, amrap: true)], progression: cycle
        )
        var row = IOSPlanExerciseDraft(record: stored, category: barbell, unitSystem: metric)
        XCTAssertTrue(row.canChooseProgression(category: barbell))
        row.apply([
            ILPlannedSet(kind: "WARMUP", reps: 5, percent: 40, week: 1), ILPlannedSet(reps: 3, percent: 80, week: 1),
            ILPlannedSet(reps: 3, percent: 85, week: 1), ILPlannedSet(reps: 1, percent: 90, week: 2),
        ], category: barbell, unitSystem: metric)
        let saved = try row.record(planID: 2, orderIndex: 0, exerciseName: "X", unitSystem: metric).get()
        XCTAssertEqual(saved.progression, cycle)
        XCTAssertEqual([saved.targetSets, saved.targetReps], [2, 3])
        XCTAssertEqual(saved.targetWeightKg, 0)

        var reference = row
        reference.apply([ILPlannedSet(reps: 5, percent: 60, percentOfExerciseId: 7)], category: barbell, unitSystem: metric)
        XCTAssertEqual(reference.progression.scheme, .manual)
        XCTAssertTrue(reference.canChooseProgression(category: barbell))
        XCTAssertFalse(reference.allowsTrainingMaxRules(category: barbell))

        var simple = row
        simple.useEqualSets(unitSystem: metric)
        XCTAssertEqual(simple.progression.scheme, .manual)
        var linear = IOSPlanExerciseDraft(exerciseID: 1, category: barbell, unitSystem: metric)
        linear.progression.scheme = .linear
        linear.useEqualSets(unitSystem: metric)
        XCTAssertEqual(linear.progression.scheme, .linear)
    }

    func testBodyweightHasNoRuleForATrainingMax() {
        var row = IOSPlanExerciseDraft(exerciseID: 1, category: "EIGENGEWICHT", unitSystem: metric)
        row.setTargets = [ILPlannedSet(reps: 5, percent: 85)]
        for category in ["EIGENGEWICHT", "ASSISTIERT", "CARDIO"] {
            XCTAssertFalse(IOSPlanExerciseDraft.hasExternalLoad(category: category))
            XCTAssertFalse(row.allowsTrainingMaxRules(category: category))
        }
        XCTAssertTrue(row.allowsTrainingMaxRules(category: barbell))
    }

    func testAnUntouchedStepStaysExactInTheOtherUnit() throws {
        let stored = ILProgressionConfig(scheme: "TM_AMRAP", incrementValue: 2.5, incrementUnit: "METRIC", incrementKg: 2.5, stallThreshold: 3)
        var rule = IOSProgressionDraft(record: stored, unitSystem: "IMPERIAL")
        XCTAssertEqual(try rule.validatedConfig().get(), stored)
        rule.stepValue = "5"
        XCTAssertEqual(try rule.validatedConfig().get().incrementUnit, "IMPERIAL")

        var new = IOSProgressionDraft(unitSystem: "IMPERIAL")
        new.choose(.trainingMaxCycle)
        XCTAssertEqual(try new.validatedConfig().get().incrementValue, 5)
    }

    // MARK: - Summary

    func testSummaryNamesTheHeaviestSetOfTheWeek() throws {
        let sets = [
            ILPlannedSet(kind: "WARMUP", reps: 5, percent: 40), ILPlannedSet(reps: 5, percent: 75, week: 1),
            ILPlannedSet(reps: 5, percent: 85, amrap: true, week: 1), ILPlannedSet(reps: 3, percent: 90, amrap: true, week: 2),
        ]
        func text(_ week: Int) throws -> String {
            try XCTUnwrap(IOSPlannedSetsText.summary(of: sets, week: week, unitSystem: metric)).text
        }
        XCTAssertEqual(try text(1), "\(String(localized: "\(2) Sätze")) · 5+ × \(IOSTrainingMaxText.percent(85))")
        XCTAssertEqual(try text(2), "\(String(localized: "\(1) Sätze")) · 3+ × \(IOSTrainingMaxText.percent(90))")
        // With fewer weeks than the program it starts again.
        XCTAssertEqual(try text(3), try text(1))
        XCTAssertEqual(IOSPlannedSetsText.lines(of: sets, unitSystem: metric).count, 2)
    }

    // MARK: - Shared store

    /// What the editor does with a new plan: percentages, a second week, the rule; then opened again.
    func testEditedPlanIsStoredAndOpensTheSame() async throws {
        let store = try await emptyStore()
        let bench = try id("Bankdrücken (Langhantel)", in: store)
        var row = IOSPlanExerciseDraft(exerciseID: bench, category: barbell, unitSystem: metric)
        var form = draft(row.startingTargets(unitSystem: metric))
        XCTAssertEqual(form.rows.count, 3)
        form.usePercent(true)
        for (index, percent) in ["65", "75", "85"].enumerated() { edit(&form, index) { $0.percent = percent; $0.reps = "5" } }
        edit(&form, 2) { $0.amrap = true }
        form.addWeek()
        row.apply(try form.targets(ownExerciseID: bench, unitSystem: metric).get(), category: barbell, unitSystem: metric)
        row.progression.choose(.trainingMaxCycle)

        let record = try row.record(planID: 0, orderIndex: 0, exerciseName: "X", unitSystem: metric).get()
        let saved = await store.savePlan(ILTrainingPlan(name: "XCTest"), exercises: [record])
        XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        let stored = try XCTUnwrap(store.data?.planExercises.first)
        XCTAssertEqual(stored.setTargets, record.setTargets)
        XCTAssertEqual(stored.setTargets.count, 6)
        XCTAssertEqual(stored.progression, record.progression)
        let reopened = IOSPlanExerciseDraft(record: stored, category: barbell, unitSystem: metric)
        XCTAssertEqual(try reopened.record(planID: stored.planId, orderIndex: 0, exerciseName: "X", unitSystem: metric).get(), stored)
    }

    func testAMetaPlanShowsItsWeekItsWorkoutsAndItsTrainingMaxes() async throws {
        let store = try await emptyStore()
        let installed = try await install("fuenf_drei_eins_einsteiger", in: store)
        let metaPlanID = try XCTUnwrap(installed.metaPlanID)
        func program() throws -> IOSMetaPlanProgram {
            try XCTUnwrap(store.programs(of: store.planOverview.metaPlans)[metaPlanID])
        }
        let workouts = try XCTUnwrap(store.planOverview.metaPlans.first).workouts.map(\.id)

        var week = try XCTUnwrap(program().week)
        XCTAssertEqual(week.title, String(localized: "Woche \(1) von \(3) · Zyklus \(1)"))
        XCTAssertEqual(workouts.map { week.states[$0] }, [.open, .open, .open])
        XCTAssertEqual(try program().trainingMaxes.count, 4)
        XCTAssertTrue(try program().trainingMaxes.allSatisfy { $0.currentKg == nil })

        let ids = try program().trainingMaxes.map(\.exerciseID)
        let set = await store.setTrainingMaxes(ids.map { ($0, 80) })
        let corrected = await store.setTrainingMaxes([(ids[0], 90)])
        XCTAssertTrue(set && corrected)
        XCTAssertEqual(try program().trainingMaxes[0].history.map(\.valueKg), [90, 80])

        let started = await store.startWorkout(name: "XCTest", planId: workouts[0], metaPlanId: metaPlanID)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        let target = try XCTUnwrap(store.data?.workoutPlanTargets.first { $0.sessionId == session.id })
        let logged = await store.saveSet(ILWorkoutSet(
            sessionId: session.id, exerciseId: target.exerciseId, setNumber: 1, reps: 5, weightKg: 60,
            setType: "NORMAL", completedAt: session.startTime, planTargetSnapshotId: target.id
        ))
        XCTAssertTrue(logged, store.errorMessage ?? "set.add failed")
        let finished = await store.finishWorkout(sessionID: session.id)
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        let skipped = await store.command("metaplan.skip", fields: ["metaPlanId": metaPlanID, "expectedTrainingPlanId": workouts[1]])
        XCTAssertTrue(skipped, store.errorMessage ?? "metaplan.skip failed")
        week = try XCTUnwrap(program().week)
        XCTAssertEqual(workouts.map { week.states[$0] }, [.done, .skipped, .open])
        XCTAssertEqual(week.progress, String(localized: "\(2) von \(3) Workouts erledigt"))

        // The chosen week begins anew; a week that does not exist changes nothing.
        let invalid = await store.setProgramWeek(4, metaPlanID: metaPlanID)
        XCTAssertFalse(invalid)
        let changed = await store.setProgramWeek(3, metaPlanID: metaPlanID)
        XCTAssertTrue(changed, store.errorMessage ?? "metaplan.setWeek failed")
        week = try XCTUnwrap(program().week)
        XCTAssertEqual([week.number, week.cycle], [3, 1])
        XCTAssertEqual(workouts.map { week.states[$0] }, [.open, .open, .open])
    }

    func testOnlyProgramsShowAnythingAboutTrainingMaxes() async throws {
        let store = try await emptyStore()
        let ordinary = try await install("gzclp", in: store)
        let nsuns = try await install("nsuns_4", in: store)
        let programs = store.programs(of: store.planOverview.metaPlans)

        XCTAssertNil(programs[try XCTUnwrap(ordinary.metaPlanID)])
        let program = try XCTUnwrap(programs[try XCTUnwrap(nsuns.metaPlanID)])
        XCTAssertNil(program.week, "Every week is the same")
        let deadlift = try id("Kreuzheben", in: store)
        let dependents = try XCTUnwrap(program.trainingMaxes.first { $0.exerciseID == deadlift }).dependents
        XCTAssertFalse(dependents.isEmpty)
        XCTAssertEqual(program.suggestionCount, 0)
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
        let added = await store.installPlanTemplate(id: id, title: "XCTest \(id)", dayNames: days, unitSystem: metric)
        return try XCTUnwrap(added, store.errorMessage ?? "not installed")
    }

    private func id(_ name: String, in store: IOSTrainingStore) throws -> Int64 {
        try XCTUnwrap(store.data?.exercises.first { $0.name == name && !$0.isCustom }?.id, name)
    }
}

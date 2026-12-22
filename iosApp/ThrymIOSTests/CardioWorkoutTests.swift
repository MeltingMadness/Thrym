import Shared
import XCTest
@testable import ThrymIOS

/// Cardio from the start of a workout to the history, through the real bridge, and the figures of
/// the summary, the history and the statistics.
@MainActor
final class CardioWorkoutTests: XCTestCase {
    private let rowing = ILCardioBlock(rounds: 8, workSeconds: 60, restSeconds: 60)
    private let jogging = ILCardioBlock(durationSeconds: 1_800)

    // MARK: - From the plan to the history

    /// Squats, eight times one minute on the rowing machine and 30 minutes of jogging.
    func testPlanWithStrengthAndCardioFromStartToHistory() async throws {
        let store = try await emptyStore()
        let data = try XCTUnwrap(store.data)
        let squat = try id("Kniebeuge (Langhantel)", in: data)
        let machine = try id("Rudergerät", in: data)
        let jog = try id("Joggen", in: data)
        let planned = await store.savePlan(ILTrainingPlan(id: 0, name: "XCTest", createdAt: 1), exercises: [
            ILPlanExercise(id: 0, exerciseId: squat, orderIndex: 0, targetSets: 1, targetReps: 5, targetWeightKg: 60),
            ILPlanExercise(
                id: 0, exerciseId: machine, orderIndex: 1, targetSets: 1, targetReps: 1,
                setTargets: [ILPlannedSet(reps: 1, cardio: rowing)]
            ),
            ILPlanExercise(
                id: 0, exerciseId: jog, orderIndex: 2, targetSets: 1, targetReps: 1,
                setTargets: [ILPlannedSet(reps: 1, cardio: jogging)]
            ),
        ])
        XCTAssertTrue(planned, store.errorMessage ?? "plan.save failed")
        let plan = try XCTUnwrap(store.data?.trainingPlans.first)
        let outcome = await store.requestWorkoutStart(name: plan.name, planId: plan.id)
        XCTAssertEqual(outcome, .started)
        let session = try XCTUnwrap(store.data?.activeSession)

        var rows = try rows(of: session, in: store)
        XCTAssertEqual(rows.map(\.exercise.id), [squat, machine, jog])
        XCTAssertEqual(rows.map(\.isCardio), [false, true, true])
        XCTAssertEqual(rows.compactMap(\.remainingPlannedSets).reduce(0, +), 3)
        // The plan fills the time, never a distance.
        XCTAssertEqual(try block(of: rows[1]), rowing)
        XCTAssertEqual(try block(of: rows[2]), jogging)
        XCTAssertEqual(rows[2].cardioPrefill.draft.distance, "")

        try await save(ILWorkoutSet(
            sessionId: session.id, exerciseId: squat, setNumber: 1, reps: 5, weightKg: 60, setType: "NORMAL",
            completedAt: 1_000, planTargetSnapshotId: rows[0].targetID
        ), in: store)
        try await save(rows[1].cardioSet(try block(of: rows[1]), rpe: 7, sessionID: session.id, completedAt: 2_000), in: store)
        var done = try block(of: rows[2])
        done.distanceMeters = 5_000
        try await save(rows[2].cardioSet(done, rpe: nil, sessionID: session.id, completedAt: 3_000), in: store)

        rows = try self.rows(of: session, in: store)
        XCTAssertEqual(rows.compactMap(\.remainingPlannedSets).reduce(0, +), 0)
        let logged = try XCTUnwrap(rows[1].sets.first)
        XCTAssertEqual([logged.setType, logged.cardio == rowing ? "same" : "other"], ["NORMAL", "same"])
        XCTAssertEqual([logged.weightKg, logged.rpe], [0, 7])
        XCTAssertEqual(logged.reps, 0)
        XCTAssertTrue(logged.isLogged)

        let finished = await store.finishWorkout(sessionID: session.id)
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        let after = try XCTUnwrap(store.data)
        XCTAssertNotNil(after.workoutSessions.first { $0.id == session.id }?.endTime)
        let sets = after.workoutSets.filter { $0.sessionId == session.id }
        XCTAssertEqual(sets.filter(\.iosVisibleInHistory).count, 3)
        XCTAssertEqual(sets.reduce(0) { $0 + $1.volumeKg }, 300)
        // "Satzwerte übernehmen" never offers cardio.
        XCTAssertFalse(rows[1].takesPerformedValues)
        XCTAssertFalse(rows[2].takesPerformedValues)

        let summary = try XCTUnwrap(IOSCardioSummary(sets: sets, exercises: after.exercises, unitSystem: "METRIC"))
        XCTAssertFalse(summary.isOnlyCardio)
        // Eight minutes and the seven rests between them, then 30 minutes.
        XCTAssertEqual(summary.time?.text, IOSCardioFormat.shortTime(45 * 60))
        XCTAssertEqual(summary.distance?.text, format(jog, in: after).distance(5_000).text)

        // Cardio has its own figures and no part in the others.
        let records = store.cardioSets()
        XCTAssertEqual(Set(records.map(\.exerciseId)), [machine, jog])
        XCTAssertEqual(store.analytics?.exerciseStatistics.map(\.exerciseId), [squat])
        XCTAssertNil(IOSCardioSummary(sets: sets.filter { $0.exerciseId == squat }, exercises: after.exercises, unitSystem: "METRIC"))

        // Next time the plan still wins; the last distance is only a hint.
        let again = await store.startWorkout(name: plan.name, planId: plan.id)
        XCTAssertTrue(again, store.errorMessage ?? "workout.start failed")
        let next = try self.rows(of: try XCTUnwrap(store.data?.activeSession), in: store)[2]
        XCTAssertEqual(next.previousCardioBlocks, [done])
        XCTAssertEqual(next.cardioPrefill.draft.distance, "")
        XCTAssertEqual(next.cardioPrefill.distanceHint, IOSCardioDistanceHint(meters: 5_000))
    }

    /// A workout of nothing but jogging: log, correct, delete, bring back, end, correct again.
    func testWorkoutOfCardioOnly() async throws {
        let store = try await emptyStore()
        let data = try XCTUnwrap(store.data)
        let jog = try id("Joggen", in: data)
        let started = await store.startWorkout(name: "XCTest", planId: nil)
        XCTAssertTrue(started, store.errorMessage ?? "workout.start failed")
        let session = try XCTUnwrap(store.data?.activeSession)
        let exercise = try XCTUnwrap(data.exercises.first { $0.id == jog })

        // Without a plan and a last time the fields are empty and cannot be logged.
        let empty = freeRow(exercise, sets: [])
        XCTAssertEqual(empty.cardioPrefill, IOSCardioPrefill())
        XCTAssertThrowsError(try block(of: empty))

        let run = ILCardioBlock(durationSeconds: 1_800, distanceMeters: 5_000)
        try await save(empty.cardioSet(run, rpe: 6, sessionID: session.id, completedAt: 1_000), in: store)
        var stored = try XCTUnwrap(store.data?.workoutSets.first)
        XCTAssertEqual(stored.cardio, run)

        // A further block starts like the last one, without its distance.
        let second = freeRow(exercise, sets: [stored])
        XCTAssertEqual(second.nextSetNumber, 2)
        XCTAssertEqual(try block(of: second), jogging)
        XCTAssertEqual(second.cardioPrefill.distanceHint, IOSCardioDistanceHint(meters: 5_000))

        // Correcting to intervals keeps the rest of the set.
        stored.cardio = ILCardioBlock(distanceMeters: 4_000, rounds: 4, workSeconds: 120, restSeconds: 60)
        try await save(stored, in: store)
        XCTAssertEqual(store.data?.workoutSets, [stored])

        // Deleting and the undo bring back every value.
        let deleted = await store.command("set.delete", fields: ["id": stored.id])
        XCTAssertTrue(deleted, store.errorMessage ?? "set.delete failed")
        XCTAssertEqual(store.data?.workoutSets, [])
        var restored = stored
        restored.id = 0
        try await save(restored, in: store)
        let back = try XCTUnwrap(store.data?.workoutSets.first)
        XCTAssertEqual(back.cardio, stored.cardio)
        XCTAssertEqual(back.rpe, 6)

        let finished = await store.finishWorkout(sessionID: session.id)
        XCTAssertTrue(finished, store.errorMessage ?? "workout.finish failed")
        let after = try XCTUnwrap(store.data)
        XCTAssertEqual(after.workoutSessions.map(\.id), [session.id])
        let summary = try XCTUnwrap(IOSCardioSummary(sets: after.workoutSets, exercises: after.exercises, unitSystem: "METRIC"))
        XCTAssertTrue(summary.isOnlyCardio)
        XCTAssertEqual(summary.figures.map(\.title), [String(localized: "Cardio-Zeit"), String(localized: "Strecke")])
        XCTAssertEqual(summary.time?.text, IOSCardioFormat.shortTime(11 * 60))

        // Editing it in the history goes the same way.
        var corrected = back
        corrected.cardio = run
        corrected.rpe = nil
        try await save(corrected, in: store)
        XCTAssertEqual(store.data?.workoutSets, [corrected])

        // The workout earns its XP like any other, and no record.
        let state = IOSGamification.evaluate(data: try XCTUnwrap(store.data), settings: .empty)
        XCTAssertGreaterThan(state.totalXp, 0)
        XCTAssertFalse(state.sessions.flatMap(\.entries).contains { $0.source == .record })
    }

    // MARK: - Rows

    func testADeloadLeavesCardioAsPlanned() throws {
        let exercise = ILExercise(id: 1, name: "Rudergerät", primaryMuscleGroup: "RUECKEN", category: "CARDIO")
        let targets = [ILPlannedSet(reps: 1, cardio: rowing), ILPlannedSet(reps: 1, cardio: jogging)]
        var row = targetRow(exercise, setTargets: targets, sets: 2)
        row.deloadMode = "HALVE_SET_VOLUME"
        XCTAssertEqual(row.loggingSlots, targets)
        XCTAssertEqual(row.remainingPlannedSets, 2)
        // Blocks without a target are still counted.
        row = targetRow(exercise, setTargets: [], sets: 3)
        XCTAssertEqual(row.loggingSlots.count, 3)
        XCTAssertEqual(row.cardioPrefill, IOSCardioPrefill())
        XCTAssertFalse(row.takesPerformedValues)
    }

    /// In a superset a logged block leads to the next exercise like a set does, and back.
    func testASupersetGoesOnAfterABlock() {
        let machine = ILExercise(id: 1, name: "Rudergerät", primaryMuscleGroup: "RUECKEN", category: "CARDIO")
        let bench = ILExercise(id: 2, name: "Bankdrücken (Langhantel)", primaryMuscleGroup: "BRUST", category: "LANGHANTEL")
        let first = targetRow(
            machine, setTargets: [ILPlannedSet(reps: 1, cardio: rowing), ILPlannedSet(reps: 1, cardio: rowing)], sets: 2,
            logged: [cardioSet(id: 1, exercise: 1, rowing)], superset: 1
        )
        let second = targetRow(bench, id: 2, setTargets: [], sets: 2, superset: 1)
        let layout = IOSWorkoutExerciseLayout(rowsInDefaultOrder: [first, second], storedKeys: [])
        XCTAssertEqual(first.remainingPlannedSets, 1)
        XCTAssertEqual(layout.nextSupersetRowID(after: first.id), second.id)
        XCTAssertEqual(layout.nextSupersetRowID(after: second.id), first.id)
    }

    func testATypedEntryOutlivesAChangedPrefill() {
        var prefill = IOSCardioPrefill()
        prefill.draft.time = "20:00"
        var entry = IOSCardioEntry(prefill: prefill)
        var other = prefill
        other.draft.time = "25:00"
        XCTAssertEqual(entry.restored(prefill: other).draft.time, "25:00")
        entry.draft.time = "22"
        entry.rpe = 8
        let kept = entry.restored(prefill: other)
        XCTAssertEqual(kept.draft.time, "22")
        XCTAssertEqual(kept.rpe, 8)
    }

    /// Deleting an earlier block renumbers the open one; what was typed belongs to it all the same.
    func testATypedEntryFollowsTheOpenBlock() async {
        let machine = ILExercise(id: 1, name: "Rudergerät", primaryMuscleGroup: "RUECKEN", category: "CARDIO")
        let drafts = IOSWorkoutEntryDrafts()
        let entry = { drafts.cardioEntry(for: $0, sessionID: 1, unitSystem: "METRIC") }
        let second = freeRow(machine, sets: [cardioSet(id: 1, exercise: 1, ILCardioBlock(distanceMeters: 2_050))])
        let entryID = second.cardioEntryID(sessionID: 1, unitSystem: "METRIC")
        var typed = entry(second)
        typed.draft.distance = "333"
        typed.rpe = 7
        drafts.cardio[entryID] = typed

        let first = freeRow(machine, sets: [])
        XCTAssertEqual(first.nextSetNumber, 1)
        XCTAssertEqual(entry(first).draft.distance, "333")
        XCTAssertEqual(entry(first).rpe, 7)

        // A failed save keeps it.
        let failed = await drafts.logCardio(entryID: entryID) { false }
        XCTAssertFalse(failed)
        XCTAssertEqual(entry(first).draft.distance, "333")

        // The next block starts empty, even if it is on screen before the save returns.
        let logged = await drafts.logCardio(entryID: entryID) {
            XCTAssertEqual(entry(second), IOSCardioEntry(prefill: second.cardioPrefill))
            return true
        }
        XCTAssertTrue(logged)
        XCTAssertEqual(entry(second), IOSCardioEntry(prefill: second.cardioPrefill))
        XCTAssertEqual(entry(second).draft.distance, "")
    }

    func testTheGreyDistanceSaysWhereItComesFrom() {
        let pool = ILExercise(id: 1, name: "Schwimmen", primaryMuscleGroup: "RUECKEN", category: "CARDIO")
        let planned = targetRow(pool, setTargets: [ILPlannedSet(reps: 1, cardio: ILCardioBlock(distanceMeters: 1_000))], sets: 1)
        XCTAssertEqual(planned.cardioPrefill.distanceHint, IOSCardioDistanceHint(meters: 1_000, isTarget: true))
        let distance = format(pool).distance(1_000).spoken
        XCTAssertEqual(planned.cardioPrefill.distanceHint?.spoken(format: format(pool)), String(localized: "Ziel \(distance)"))
        let free = freeRow(pool, sets: [cardioSet(id: 1, exercise: 1, ILCardioBlock(distanceMeters: 1_000))])
        XCTAssertEqual(free.cardioPrefill.distanceHint?.spoken(format: format(pool)), String(localized: "Letztes Mal \(distance)"))
    }

    // MARK: - Figures

    func testSummaryUsesMetersOnlyForMachinesThatCountThem() throws {
        let machine = ILExercise(id: 1, name: "Rudergerät", primaryMuscleGroup: "RUECKEN", category: "CARDIO")
        let run = ILExercise(id: 2, name: "Joggen", primaryMuscleGroup: "QUADRIZEPS", category: "CARDIO")
        let row = cardioSet(id: 1, exercise: 1, ILCardioBlock(distanceMeters: 2_000))
        let jog = cardioSet(id: 2, exercise: 2, ILCardioBlock(durationSeconds: 600, distanceMeters: 2_000))
        let rowOnly = try XCTUnwrap(IOSCardioSummary(sets: [row], exercises: [machine, run], unitSystem: "METRIC"))
        XCTAssertNil(rowOnly.time)
        XCTAssertEqual(rowOnly.line.text, format(machine).distance(2_000).text)
        let both = try XCTUnwrap(IOSCardioSummary(sets: [row, jog], exercises: [machine, run], unitSystem: "METRIC"))
        XCTAssertEqual(both.distance?.text, format(run).distance(4_000).text)
        XCTAssertEqual(both.time?.spoken, IOSCardioFormat.spokenTime(600))
    }

    /// A workout over midnight at the week change: the block belongs to the week it was done in, as
    /// in the statistics and on Android.
    func testCardioThisWeekCountsTheDayOfTheBlockNotTheStartOfTheWorkout() throws {
        let weekStart = Date(timeIntervalSince1970: 1_800_000_000)
        let millis = { (hours: Double) in Int64((weekStart.timeIntervalSince1970 + hours * 3_600) * 1_000) }
        let run = ILExercise(id: 2, name: "Joggen", primaryMuscleGroup: "QUADRIZEPS", category: "CARDIO")
        var before = cardioSet(id: 1, exercise: 2, ILCardioBlock(durationSeconds: 600))
        before.completedAt = millis(-0.25)
        var after = cardioSet(id: 2, exercise: 2, ILCardioBlock(durationSeconds: 1_200))
        after.completedAt = millis(0.25)
        var data = ILTrainingData(
            exercises: [run],
            workoutSessions: [ILWorkoutSession(id: 1, startTime: millis(-0.5), endTime: millis(0.5))],
            workoutSets: [before, after]
        )
        let now = weekStart.addingTimeInterval(3_600)

        let summary = try XCTUnwrap(IOSCardioSummary(since: weekStart, now: now, data: data, unitSystem: "METRIC"))
        XCTAssertEqual(summary.time?.spoken, IOSCardioFormat.spokenTime(1_200))

        data.workoutSessions[0].endTime = nil
        XCTAssertNil(IOSCardioSummary(since: weekStart, now: now, data: data, unitSystem: "METRIC"), "still running")
    }

    func testValueAndUnitForTheLenses() {
        let line = { IOSPlannedSetsLine(text: $0, spoken: $0) }
        XCTAssertEqual(line("45 min").valueAndUnit.value, "45")
        XCTAssertEqual(line("45 min").valueAndUnit.unit, "min")
        XCTAssertEqual(line("45分").valueAndUnit.value, "45分")
        XCTAssertEqual(line("45分").valueAndUnit.unit, "")
    }

    // MARK: - Helpers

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

    private func format(_ exercise: ILExercise) -> IOSCardioFormat {
        IOSCardioFormat(exercise: exercise, unitSystem: "METRIC")
    }

    private func format(_ exerciseID: Int64, in data: ILTrainingData) -> IOSCardioFormat {
        IOSCardioFormat(exercise: data.exercises.first { $0.id == exerciseID }, unitSystem: "METRIC")
    }

    /// What the check of an untouched open block logs.
    private func block(of row: IOSWorkoutExerciseRow) throws -> ILCardioBlock {
        try row.cardioPrefill.draft.read(format: row.cardioFormat(unitSystem: "METRIC")).get()
    }

    private func save(_ set: ILWorkoutSet, in store: IOSTrainingStore) async throws {
        let saved = await store.saveSet(set)
        XCTAssertTrue(saved, store.errorMessage ?? "saving the set failed")
    }

    private func cardioSet(id: Int64, exercise: Int64, _ block: ILCardioBlock) -> ILWorkoutSet {
        ILWorkoutSet(id: id, sessionId: 1, exerciseId: exercise, setNumber: 1, setType: "NORMAL", completedAt: 1, cardio: block)
    }

    private func freeRow(_ exercise: ILExercise, sets: [ILWorkoutSet]) -> IOSWorkoutExerciseRow {
        IOSWorkoutExerciseRow(
            id: "adhoc-\(exercise.id)", exercise: exercise, target: nil, displayTarget: nil, sets: sets,
            previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
    }

    private func targetRow(
        _ exercise: ILExercise, id: Int64 = 1, setTargets: [ILPlannedSet], sets: Int,
        logged: [ILWorkoutSet] = [], superset: Int? = nil
    ) -> IOSWorkoutExerciseRow {
        let target = ILWorkoutPlanTarget(
            id: id, sessionId: 1, exerciseId: exercise.id, orderIndex: Int(id), supersetGroupId: superset,
            target: ILProgressionTarget(sets: sets, reps: 1, weightKg: 0), setTargets: setTargets
        )
        return IOSWorkoutExerciseRow(
            id: "target-\(id)", exercise: exercise, target: target, displayTarget: target.target, sets: logged,
            previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
    }

    /// The cards of a plan workout as the training view builds them.
    private func rows(of session: ILWorkoutSession, in store: IOSTrainingStore) throws -> [IOSWorkoutExerciseRow] {
        let data = try XCTUnwrap(store.data)
        return try data.workoutPlanTargets.filter { $0.sessionId == session.id }.sorted { $0.orderIndex < $1.orderIndex }.map { target in
            IOSWorkoutExerciseRow(
                id: "target-\(target.id)",
                exercise: try XCTUnwrap(data.exercises.first { $0.id == target.exerciseId }),
                target: target, displayTarget: target.target,
                sets: data.workoutSets.filter { $0.planTargetSnapshotId == target.id }.sorted { $0.setNumber < $1.setNumber },
                previousWorkWeightKg: nil, nextSetRecommendation: nil,
                previousSets: IOSWorkoutScreen.previousExerciseSets(
                    exerciseID: target.exerciseId, currentSession: session, data: data, sharesHistory: false
                )
            )
        }
    }
}

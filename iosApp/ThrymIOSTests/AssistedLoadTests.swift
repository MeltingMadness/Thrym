import XCTest
@testable import ThrymIOS

/// Support is stored as a negative weight (`SetLoad` in `:shared`), but nobody types or reads a
/// sign: the field asks for the support and the app shows "Körpergewicht − 20 kg".
final class AssistedLoadTests: XCTestCase {
    private let assisted = ILExercise(id: 82, name: "Klimmzug (assistiert)", category: "ASSISTIERT")
    private let supportText = String(localized: "Körpergewicht − \(iosWorkoutDisplayWeight(kilograms: 20, unitSystem: "METRIC"))")

    // MARK: Text

    func testSupportReadsAsBodyweightMinusLoad() {
        XCTAssertEqual(iosSetLoadText(weightKg: -20, unitSystem: "METRIC", addedLoad: true), supportText)
        // The sign of the stored weight wins, also in an exercise without added load.
        XCTAssertEqual(iosSetLoadText(weightKg: -20, unitSystem: "METRIC"), supportText)
        XCTAssertTrue(supportText.contains("\u{2212}"))
        XCTAssertFalse(supportText.contains("-"))
        XCTAssertEqual(
            iosSetValueText(set: ILWorkoutSet(reps: 8, weightKg: -20), unitSystem: "METRIC", addedLoad: true),
            String(localized: "\(supportText) × \(8) Wdh")
        )
    }

    func testPlainNumbersNameTheSupport() {
        XCTAssertEqual(ilLoadText(-20, unitSystem: "METRIC"), supportText)
        XCTAssertEqual(ilLoadText(-20, unitSystem: "METRIC", compact: true), "\u{2212}" + ilWeightText(20, unitSystem: "METRIC"))
        XCTAssertEqual(ilLoadText(20, unitSystem: "METRIC"), ilWeightText(20, unitSystem: "METRIC"))
        XCTAssertEqual(ilRecordValueText(type: "MAX_WEIGHT", value: -20, unitSystem: "METRIC"), supportText)
        XCTAssertEqual(ilRecordValueText(type: "MAX_WEIGHT", value: 0, unitSystem: "METRIC"), String(localized: "Körpergewicht"))
    }

    func testCategoryIsNamedAndHasNoLoadDistribution() {
        XCTAssertTrue(assisted.tracksAddedLoad)
        XCTAssertEqual(assisted.categoryDisplayName, String(localized: "Assistiert"))
        var exercise = assisted
        exercise.loadDistribution = true
        XCTAssertFalse(exercise.usesLoadDistribution)
        exercise.category = "MASCHINE"
        XCTAssertTrue(exercise.usesLoadDistribution)
    }

    // MARK: Input

    func testAssistedExerciseStoresTheEnteredSupportAsNegativeWeight() throws {
        let entry = IOSWeightEntry(category: "ASSISTIERT", prefilledKg: 0)
        XCTAssertTrue(entry.assistance)
        XCTAssertEqual(entry.label(addedLoad: true), String(localized: "Unterstützung"))
        XCTAssertEqual(entry.kilograms(entered: 20, unitSystem: "METRIC"), -20)
        XCTAssertEqual(try XCTUnwrap(entry.kilograms(entered: 44.092, unitSystem: "IMPERIAL")), -20, accuracy: 0.001)
        XCTAssertNil(entry.kilograms(entered: -20, unitSystem: "METRIC"))
        XCTAssertNil(entry.kilograms(entered: 5_000, unitSystem: "METRIC"))
        XCTAssertNil(entry.kilograms(entered: nil, unitSystem: "METRIC"))
        // Never a negative zero, which would break equality in backups.
        for zero in [0, -0.0] {
            XCTAssertEqual(try XCTUnwrap(entry.kilograms(entered: zero, unitSystem: "METRIC")).sign, .plus)
        }
    }

    func testThePrefilledSignDecidesWhatTheFieldMeans() {
        // A set with support in a bodyweight exercise, e.g. from an import, stays one.
        let imported = IOSWeightEntry(category: "EIGENGEWICHT", prefilledKg: -15)
        XCTAssertTrue(imported.assistance)
        XCTAssertEqual(IOSWeightEntry.text(kilograms: -15, unitSystem: "METRIC"), "15")
        XCTAssertEqual(imported.kilograms(entered: 10, unitSystem: "METRIC"), -10)

        let added = IOSWeightEntry(category: "EIGENGEWICHT", prefilledKg: 0)
        XCTAssertFalse(added.assistance)
        XCTAssertEqual(added.label(addedLoad: true), String(localized: "Zusatzgewicht"))
        XCTAssertEqual(added.kilograms(entered: 10, unitSystem: "METRIC"), 10)
        XCTAssertFalse(IOSWeightEntry(category: "ASSISTIERT", prefilledKg: 10).assistance)
        XCTAssertFalse(IOSWeightEntry(category: "LANGHANTEL", prefilledKg: 0).assistance)
    }

    func testPlanDraftKeepsTheSupport() {
        let record = ILPlanExercise(id: 4, exerciseId: 82, targetWeightKg: -20)
        var draft = IOSPlanExerciseDraft(record: record, category: "ASSISTIERT", unitSystem: "METRIC")
        XCTAssertEqual(draft.targetWeight, "20")
        XCTAssertEqual(draft.targetWeightKg(unitSystem: "METRIC"), -20)
        draft.targetWeight = "17,5"
        XCTAssertEqual(draft.targetWeightKg(unitSystem: "METRIC"), -17.5)
        draft.targetWeight = ""
        XCTAssertEqual(draft.targetWeightKg(unitSystem: "METRIC"), 0)
    }

    func testNextSetPrefillsSupportAndNeverAnAddedLoad() {
        XCTAssertEqual(row(targetWeightKg: -20, previousWorkWeightKg: -25).defaultWeightKg, -20)
        XCTAssertEqual(row(targetWeightKg: 0, previousWorkWeightKg: -25).defaultWeightKg, -25)
        // Sets logged before the category changed to assisted.
        let changed = row(targetWeightKg: 0, previousWorkWeightKg: 10)
        XCTAssertEqual(changed.defaultWeightKg, 0)
        XCTAssertTrue(changed.weightEntry.assistance)
    }

    func testSupportOfAnEarlierCategoryIsNotPrefilledForAMachine() {
        let machine = ILExercise(id: 200, name: "Eigene Übung", category: "MASCHINE")
        for target in [0.0, -20.0] {
            let changed = row(targetWeightKg: target, previousWorkWeightKg: -20, exercise: machine)
            XCTAssertEqual(changed.defaultWeightKg, 0)
            XCTAssertFalse(changed.weightEntry.assistance)
            XCTAssertEqual(changed.weightEntry.kilograms(entered: 40, unitSystem: "METRIC"), 40)
        }
    }

    // MARK: Volume, progression, records

    func testSupportAddsNoVolume() {
        let sets = [ILWorkoutSet(reps: 8, weightKg: -20), ILWorkoutSet(reps: 5, weightKg: 0), ILWorkoutSet(reps: 5, weightKg: 10)]
        XCTAssertEqual(sets.reduce(0) { $0 + $1.volumeKg }, 50)
    }

    func testLessSupportIsAnIncrease() {
        let change = IOSProgressionChange.between(
            ILProgressionTarget(sets: 3, reps: 8, weightKg: -20),
            ILProgressionTarget(sets: 3, reps: 8, weightKg: -17.5),
            unitSystem: "METRIC"
        )
        XCTAssertEqual(change.direction, .up)
        XCTAssertEqual(change.from, "\u{2212}" + IOSWeightFormatter.format(20, unitSystem: "METRIC"))
        XCTAssertEqual(change.to, "\u{2212}" + IOSWeightFormatter.format(17.5, unitSystem: "METRIC"))
        XCTAssertEqual(change.delta, "+" + IOSWeightFormatter.format(2.5, unitSystem: "METRIC"))
    }

    func testTheFirstSupportTargetStartsFromTheSupportUsed() {
        let change = IOSProgressionChange.between(
            ILProgressionTarget(sets: 3, reps: 8, weightKg: 0),
            ILProgressionTarget(sets: 3, reps: 8, weightKg: -17.5),
            actualWeightKg: -20,
            unitSystem: "METRIC"
        )
        XCTAssertEqual(change.direction, .up)
        XCTAssertEqual(change.from, "\u{2212}" + IOSWeightFormatter.format(20, unitSystem: "METRIC"))
        XCTAssertEqual(change.delta, "+" + IOSWeightFormatter.format(2.5, unitSystem: "METRIC"))
    }

    func testLessSupportIsARecordWithItsGain() throws {
        let data = recordData(weightKg: -17.5)
        let session = try XCTUnwrap(data.workoutSessions.last)
        let row = IOSWorkoutExerciseRow(
            id: "assisted", exercise: assisted, target: nil, displayTarget: nil,
            sets: data.sets(for: session), previousWorkWeightKg: nil, nextSetRecommendation: nil
        )

        let summary = IOSWorkoutRecords.summary(session: session, rows: [row], data: data)

        let line = try XCTUnwrap(summary.exercises.first?.lines.first)
        XCTAssertEqual(summary.recordCount, 1)
        XCTAssertEqual(line.type, "MAX_WEIGHT")
        let load = String(localized: "Körpergewicht − \(iosRecordWeightText(17.5, unitSystem: "METRIC"))")
        let gain = iosRecordWeightText(2.5, unitSystem: "METRIC", signed: true)
        XCTAssertEqual(IOSWorkoutRecords.detailText(line, unitSystem: "METRIC"), "\(load) (\(gain))")

        let reps = IOSWorkoutRecordLine(type: "MAX_REPS", value: 12, previous: 10, set: ILWorkoutSet(reps: 12, weightKg: -20), addedLoad: true)
        XCTAssertEqual(iosRecordContext(reps, unitSystem: "METRIC"), String(localized: "bei \(supportText)"))
    }

    func testTheFirstSetWithoutSupportIsARecordToo() throws {
        let data = recordData(weightKg: 0)
        let lines = IOSWorkoutRecords.liveImprovements(
            sessionID: 2,
            before: IOSWorkoutRecords.recordInputs(exerciseID: 82, data: data).filter { $0.sessionId == 1 },
            after: IOSWorkoutRecords.recordInputs(exerciseID: 82, data: data),
            addedLoad: true,
            data: data
        )
        let line = try XCTUnwrap(lines.first)
        XCTAssertEqual(iosRecordValueText(type: line.type, value: line.value, unitSystem: "METRIC", addedLoad: true), String(localized: "Körpergewicht"))
        XCTAssertEqual(line.previous, -20)
    }

    private func recordData(weightKg: Double) -> ILTrainingData {
        var data = ILTrainingData()
        data.exercises = [assisted]
        data.workoutSessions = [
            ILWorkoutSession(id: 1, startTime: 100, endTime: 150),
            ILWorkoutSession(id: 2, startTime: 200, endTime: 250)
        ]
        data.workoutSets = [
            ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 82, setNumber: 1, reps: 8, weightKg: -20, completedAt: 110),
            ILWorkoutSet(id: 2, sessionId: 2, exerciseId: 82, setNumber: 1, reps: 8, weightKg: weightKg, completedAt: 210)
        ]
        return data
    }

    /// The last step out of support sets the target to 0 kg; the old support must not come back.
    func testTheStepToTheOwnBodyWeightIsATarget() {
        let reached = row(targetWeightKg: 0, previousWorkWeightKg: -2.5, incrementKg: 2.5)
        XCTAssertTrue(reached.hasBodyweightTarget)
        XCTAssertEqual(reached.defaultWeightKg, 0)

        // Far from it, 0 kg still means that the plan sets no weight.
        let open = row(targetWeightKg: 0, previousWorkWeightKg: -20, incrementKg: 2.5)
        XCTAssertFalse(open.hasBodyweightTarget)
        XCTAssertEqual(open.defaultWeightKg, -20)
        XCTAssertFalse(row(targetWeightKg: 0, previousWorkWeightKg: -2.5).hasBodyweightTarget)
    }

    func testAnAddedLoadComesFromThePlanButNotFromHistory() {
        let planned = row(targetWeightKg: 2.5, previousWorkWeightKg: 0, incrementKg: 2.5)
        XCTAssertEqual(planned.defaultWeightKg, 2.5)
        XCTAssertFalse(planned.weightEntry.assistance)
        let history = row(targetWeightKg: 0, previousWorkWeightKg: 40, incrementKg: 2.5)
        XCTAssertEqual(history.defaultWeightKg, 0)
        XCTAssertTrue(history.weightEntry.assistance)
    }

    private func row(targetWeightKg: Double, previousWorkWeightKg: Double?, incrementKg: Double? = nil, exercise: ILExercise? = nil) -> IOSWorkoutExerciseRow {
        let target = ILProgressionTarget(sets: 3, reps: 8, weightKg: targetWeightKg)
        return IOSWorkoutExerciseRow(
            id: "assisted", exercise: exercise ?? assisted,
            target: ILWorkoutPlanTarget(id: 1, target: target, progression: ILProgressionConfig(incrementKg: incrementKg)),
            displayTarget: target,
            sets: [], previousWorkWeightKg: previousWorkWeightKg, nextSetRecommendation: nil
        )
    }
}

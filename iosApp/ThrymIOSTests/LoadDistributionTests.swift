import XCTest
@testable import ThrymIOS

/// Load distribution ("Lastverteilung") on iOS: the transport models must carry the schema 17
/// fields, or a full-object save would drop the switch or the parts.
final class LoadDistributionTests: XCTestCase {
    func testExerciseSwitchRoundTripsAndStaysOutOfTheJSONWhileOff() throws {
        let off = try JSONSerialization.jsonObject(with: JSONEncoder().encode(ILExercise(id: 1, name: "Brustpresse"))) as? [String: Any]
        XCTAssertNil(off?["loadDistribution"])

        let on = ILExercise(id: 2, name: "Prime Row", loadDistribution: true)
        let decoded = try JSONDecoder().decode(ILExercise.self, from: JSONEncoder().encode(on))
        XCTAssertTrue(decoded.loadDistribution)

        let legacy = #"{"id":3,"name":"Alt","primaryMuscleGroup":"BRUST","secondaryMuscleGroups":"","category":"MASCHINE","isCustom":true}"#
        XCTAssertFalse(try JSONDecoder().decode(ILExercise.self, from: Data(legacy.utf8)).loadDistribution)
    }

    func testSetPartsRoundTripAndSetTheTotal() throws {
        let plain = ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 1, setNumber: 1, reps: 10, weightKg: 80)
        let plainJSON = try JSONSerialization.jsonObject(with: JSONEncoder().encode(plain)) as? [String: Any]
        XCTAssertNil(plainJSON?["loadMidKg"])
        XCTAssertNil(plain.loadParts)

        let distributed = plain.withLoadParts(ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        XCTAssertEqual(distributed.weightKg, 50)
        let decoded = try JSONDecoder().decode(ILWorkoutSet.self, from: JSONEncoder().encode(distributed))
        XCTAssertEqual(decoded.loadParts, ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        XCTAssertNil(decoded.withLoadParts(nil).loadParts)
    }

    func testDisplayKeepsTheOrderTopMidBottom() {
        let parts = ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)
        let total = iosWorkoutDisplayWeight(kilograms: 50, unitSystem: "METRIC")
        XCTAssertEqual(IOSLoadDistribution.display(parts, unitSystem: "METRIC"), "\(total) (\(["20", "20", "10"].joined(separator: IOSLoadDistribution.separator)))")
        let spoken = IOSLoadDistribution.accessibilityText(parts, unitSystem: "METRIC")
        XCTAssertTrue(spoken.hasPrefix(total))
        XCTAssertTrue(spoken.contains(iosWorkoutDisplayWeight(kilograms: 10, unitSystem: "METRIC")))
    }

    func testInputTreatsEmptyAsZeroAndRejectsNegativeValues() {
        var input = IOSLoadPartsInput(top: "20", mid: "", bottom: "10,5")
        XCTAssertEqual(input.kilograms(unitSystem: "METRIC"), ILLoadParts(topKg: 20, midKg: 0, bottomKg: 10.5))
        input[.mid] = "-5"
        XCTAssertTrue(input.isInvalid(.mid))
        XCTAssertNil(input.kilograms(unitSystem: "METRIC"))
    }

    func testPrefillUsesTheSharedRule() {
        let previous = [
            ILWorkoutSet(id: 1, sessionId: 9, exerciseId: 1, setNumber: 1, reps: 10, weightKg: 0, setType: "NORMAL", completedAt: 1)
                .withLoadParts(ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)),
            ILWorkoutSet(id: 2, sessionId: 9, exerciseId: 1, setNumber: 2, reps: 10, weightKg: 40, setType: "NORMAL", completedAt: 2)
        ]
        XCTAssertEqual(
            IOSLoadDistribution.prefill(currentSets: [], previousSets: previous, fallbackTotalKg: 0),
            ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)
        )
        XCTAssertEqual(
            IOSLoadDistribution.prefill(currentSets: Array(previous.prefix(1)), previousSets: previous, fallbackTotalKg: 0),
            ILLoadParts(topKg: 0, midKg: 40, bottomKg: 0)
        )
        XCTAssertEqual(
            IOSLoadDistribution.prefill(currentSets: [], previousSets: [], fallbackTotalKg: 60),
            ILLoadParts(topKg: 0, midKg: 60, bottomKg: 0)
        )
    }

    // MARK: - Display of logged sets

    private func set(_ id: Int64, number: Int, weight: Double, parts: ILLoadParts? = nil, type: String = "NORMAL") -> ILWorkoutSet {
        ILWorkoutSet(id: id, sessionId: 1, exerciseId: 1, setNumber: number, reps: 10, weightKg: weight, setType: type, completedAt: id)
            .withLoadParts(parts)
    }

    func testSetTextShowsTheDistributionBehindTheTotal() {
        let distributed = set(1, number: 1, weight: 0, parts: ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        let total = iosWorkoutDisplayWeight(kilograms: 50, unitSystem: "METRIC")
        XCTAssertEqual(iosSetLoadText(set: distributed, unitSystem: "METRIC"), "\(total) (\(["20", "20", "10"].joined(separator: IOSLoadDistribution.separator)))")
        XCTAssertEqual(
            iosSetValueText(set: distributed, unitSystem: "METRIC"),
            iosSetValueText(weightKg: 50, reps: 10, unitSystem: "METRIC").replacingOccurrences(of: total, with: "\(total) (\(["20", "20", "10"].joined(separator: IOSLoadDistribution.separator)))")
        )

        // Without distribution, or with 0 kg in all three, the text stays as before.
        let plain = set(2, number: 1, weight: 50)
        XCTAssertEqual(iosSetValueText(set: plain, unitSystem: "METRIC"), iosSetValueText(weightKg: 50, reps: 10, unitSystem: "METRIC"))
        let empty = set(3, number: 1, weight: 0, parts: .zero)
        XCTAssertEqual(iosSetLoadText(set: empty, unitSystem: "METRIC"), iosSetLoadText(weightKg: 0, unitSystem: "METRIC"))
    }

    func testSetTextConvertsEachPartToPounds() {
        let distributed = set(1, number: 1, weight: 0, parts: ILLoadParts(topKg: 10, midKg: 0, bottomKg: 5))
        let compact = IOSLoadDistribution.compactParts(distributed.loadParts!, unitSystem: "IMPERIAL")
        XCTAssertEqual(compact, [10, 0, 5].map { iosWorkoutDecimal($0 * IOSWeight.poundsPerKilogram) }.joined(separator: IOSLoadDistribution.separator))
        XCTAssertTrue(iosSetLoadText(set: distributed, unitSystem: "IMPERIAL").hasPrefix(iosWorkoutDisplayWeight(kilograms: 15, unitSystem: "IMPERIAL")))
    }

    func testSpokenSetTextNamesTheThreePositions() {
        let distributed = set(1, number: 1, weight: 0, parts: ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        let spoken = iosSetValueAccessibilityText(set: distributed, unitSystem: "METRIC")
        XCTAssertEqual(
            spoken,
            String(localized: "\(10) Wiederholungen, \(IOSLoadDistribution.accessibilityText(distributed.loadParts!, unitSystem: "METRIC"))")
        )
        XCTAssertFalse(spoken.contains("·"))
        XCTAssertEqual(
            iosSetLoadAccessibilityText(set: set(2, number: 1, weight: 50), unitSystem: "METRIC"),
            iosSetLoadText(weightKg: 50, unitSystem: "METRIC")
        )
    }

    func testBodyweightPrefixStaysInTheVisibleAndTheSpokenText() {
        let distributed = set(1, number: 1, weight: 0, parts: ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        let prefixed = iosSetLoadText(weightKg: 50, unitSystem: "METRIC", addedLoad: true)
        XCTAssertNotEqual(prefixed, iosSetLoadText(weightKg: 50, unitSystem: "METRIC"))
        XCTAssertTrue(iosSetLoadText(set: distributed, unitSystem: "METRIC", addedLoad: true).hasPrefix("\(prefixed) ("))
        XCTAssertEqual(
            iosSetLoadAccessibilityText(set: distributed, unitSystem: "METRIC", addedLoad: true),
            IOSLoadDistribution.accessibilityText(distributed.loadParts!, unitSystem: "METRIC", totalText: prefixed)
        )
    }

    // MARK: - Input

    func testUnchangedFieldsKeepTheStoredKilograms() throws {
        let original = ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)
        let initial = IOSLoadPartsInput(parts: original, unitSystem: "IMPERIAL")
        var input = initial
        // Shown rounded in lb; read back unchanged it must not drift away from 20 kg.
        XCTAssertNotEqual(input.kilograms(unitSystem: "IMPERIAL")?.topKg, 20)
        XCTAssertEqual(input.kilograms(unitSystem: "IMPERIAL", unchangedFrom: initial, original: original), original)

        input[.bottom] = "0"
        let edited = try XCTUnwrap(input.kilograms(unitSystem: "IMPERIAL", unchangedFrom: initial, original: original))
        XCTAssertEqual(edited, ILLoadParts(topKg: 20, midKg: 20, bottomKg: 0))
        XCTAssertEqual(edited.totalKg, 40)

        input[.mid] = "abc"
        XCTAssertFalse(input.isValid)

        // A position without load is prefilled empty, not "0", and still reads as 0 kg.
        let midOnly = IOSLoadPartsInput(parts: ILLoadParts(topKg: 0, midKg: 60, bottomKg: 0), unitSystem: "METRIC")
        XCTAssertEqual(midOnly.top, "")
        XCTAssertEqual(midOnly.bottom, "")
        XCTAssertEqual(midOnly.kilograms(unitSystem: "METRIC"), ILLoadParts(topKg: 0, midKg: 60, bottomKg: 0))
        XCTAssertNil(input.kilograms(unitSystem: "IMPERIAL", unchangedFrom: initial, original: original))
    }

    // MARK: - Prefill of the workout row

    private func row(
        loadDistribution: Bool = true,
        sets: [ILWorkoutSet] = [],
        previousSets: [ILWorkoutSet] = [],
        target: ILProgressionTarget? = nil,
        setTargets: [ILPlannedSet] = []
    ) -> IOSWorkoutExerciseRow {
        IOSWorkoutExerciseRow(
            id: "row",
            exercise: ILExercise(id: 1, name: "Prime Row", category: "MASCHINE", isCustom: true, loadDistribution: loadDistribution),
            target: target.map { ILWorkoutPlanTarget(id: 1, target: $0, setTargets: setTargets) },
            displayTarget: target,
            sets: sets,
            previousWorkWeightKg: IOSWorkoutScreen.lastWorkSet(of: previousSets)?.weightKg,
            nextSetRecommendation: nil,
            previousSets: previousSets
        )
    }

    func testRowPrefillsFromTheSameSetOfThePreviousWorkout() {
        let previous = [
            set(11, number: 1, weight: 0, parts: ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)),
            set(12, number: 2, weight: 0, parts: ILLoadParts(topKg: 25, midKg: 20, bottomKg: 10))
        ]
        XCTAssertTrue(row(previousSets: previous).usesLoadDistribution)
        XCTAssertFalse(row(loadDistribution: false).usesLoadDistribution)
        XCTAssertEqual(row(previousSets: previous).defaultLoadParts, ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))
        let afterFirst = row(sets: [set(21, number: 1, weight: 50)], previousSets: previous)
        XCTAssertEqual(afterFirst.defaultLoadParts, ILLoadParts(topKg: 25, midKg: 20, bottomKg: 10))
        // A third set follows the last set of the previous workout.
        let afterSecond = row(sets: [set(21, number: 1, weight: 50), set(22, number: 2, weight: 55)], previousSets: previous)
        XCTAssertEqual(afterSecond.defaultLoadParts, ILLoadParts(topKg: 25, midKg: 20, bottomKg: 10))
        XCTAssertEqual(afterSecond.previousWorkSet?.id, 12)
    }

    func testRowPrefillPutsAPlainTotalIntoMid() {
        // Switch just turned on: the previous workout has totals only.
        XCTAssertEqual(
            row(previousSets: [set(11, number: 1, weight: 60)]).defaultLoadParts,
            ILLoadParts(topKg: 0, midKg: 60, bottomKg: 0)
        )
        // No previous workout: the plan target lands in "Ladung Mitte", never spread.
        XCTAssertEqual(
            row(target: ILProgressionTarget(sets: 3, reps: 10, weightKg: 70)).defaultLoadParts,
            ILLoadParts(topKg: 0, midKg: 70, bottomKg: 0)
        )
        // A plan target that differs does not change a prefill from the previous workout.
        let previous = [set(11, number: 1, weight: 0, parts: ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10))]
        XCTAssertEqual(
            row(previousSets: previous, target: ILProgressionTarget(sets: 3, reps: 10, weightKg: 70)).defaultLoadParts,
            ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)
        )
        // Warm-ups of the previous workout are no model.
        XCTAssertEqual(
            row(previousSets: [set(11, number: 1, weight: 20, type: "WARMUP")]).defaultLoadParts,
            ILLoadParts(topKg: 0, midKg: 0, bottomKg: 0)
        )
    }

    func testAWarmUpOrBackoffSlotNeverStartsWithAWorkSetsWeight() {
        let work = ILLoadParts(topKg: 40, midKg: 30, bottomKg: 30)
        let slots = [
            ILPlannedSet(kind: "WARMUP", reps: 10, weightKg: 20), ILPlannedSet(reps: 8, weightKg: 100), ILPlannedSet(kind: "BACKOFF", reps: 10, weightKg: 70)
        ]
        let previous = [set(11, number: 1, weight: 0, parts: work)]
        let plan = row(previousSets: previous, target: ILProgressionTarget(sets: 2, reps: 8, weightKg: 100), setTargets: slots)
        XCTAssertEqual(plan.defaultLoadParts, ILLoadParts(topKg: 0, midKg: 20, bottomKg: 0))
        XCTAssertEqual(plan.entrySourceCaption, String(localized: "Satzvorgabe aus dem Plan · editierbar"))
        XCTAssertEqual(plan.tableRows.dropFirst().map(\.state), [.upcoming(weightKg: 100, reps: 8), .upcoming(weightKg: 70, reps: 10)])

        let warm = [set(21, number: 1, weight: 20, type: "WARMUP")]
        let work1 = row(sets: warm, previousSets: previous, target: ILProgressionTarget(sets: 2, reps: 8, weightKg: 100), setTargets: slots)
        XCTAssertEqual(work1.defaultLoadParts, work)
        XCTAssertEqual(work1.entrySourceCaption, String(localized: "Gewicht aus dem letzten Training · editierbar"))
    }

    func testAPercentageKeepsTheWeightOfThisWeek() {
        let slots = [85.0, 90].map { ILPlannedSet(reps: 5, weightKg: $0, percent: $0, week: 2, trainingMaxKg: 100) }
        let previous = [65.0, 75].enumerated().map { index, kg in
            set(Int64(index + 11), number: index + 1, weight: 0, parts: ILLoadParts(topKg: kg - 20, midKg: 10, bottomKg: 10))
        }
        let plan = row(previousSets: previous, target: ILProgressionTarget(sets: 2, reps: 5, weightKg: 0), setTargets: slots)
        XCTAssertEqual(plan.defaultLoadParts, ILLoadParts(topKg: 0, midKg: 85, bottomKg: 0))
        XCTAssertEqual(plan.tableRows.last?.state, .upcoming(weightKg: 90, reps: 5))
    }

    // MARK: - Switch on and off

    func testSwitchedOffTheRowHasOneWeightFieldAndLoggedSetsKeepTheirParts() {
        let parts = ILLoadParts(topKg: 20, midKg: 20, bottomKg: 10)
        let logged = set(31, number: 1, weight: 0, parts: parts)
        let off = row(loadDistribution: false, sets: [logged], previousSets: [logged])
        XCTAssertFalse(off.usesLoadDistribution)
        XCTAssertTrue(row(loadDistribution: true, sets: [logged]).usesLoadDistribution)
        // The logged set still shows and speaks its distribution.
        XCTAssertEqual(logged.loadParts, parts)
        let total = iosWorkoutDisplayWeight(kilograms: 50, unitSystem: "METRIC")
        XCTAssertEqual(iosSetLoadText(set: logged, unitSystem: "METRIC"), "\(total) (\(["20", "20", "10"].joined(separator: IOSLoadDistribution.separator)))")
        XCTAssertEqual(iosSetLoadAccessibilityText(set: logged, unitSystem: "METRIC"), IOSLoadDistribution.accessibilityText(parts, unitSystem: "METRIC"))
    }

    /// The exercise editor saves a built-in exercise as a whole (`exercise.save`). Switching the
    /// distribution on and off must keep it built-in and change nothing else; the shared store's
    /// `exercise.setLoadDistribution` does the same.
    @MainActor
    func testBuiltInExerciseSwitchesOnAndOff() async throws {
        let store = IOSTrainingStore()
        let data = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let original = try XCTUnwrap(data.exercises.first { !$0.isCustom && !$0.loadDistribution })
        addTeardownBlock { @MainActor in
            _ = await store.setLoadDistribution(exerciseID: original.id, enabled: original.loadDistribution)
        }
        func stored() throws -> ILExercise {
            try XCTUnwrap(store.data?.exercises.first { $0.id == original.id })
        }

        var switchedOn = original
        switchedOn.loadDistribution = true
        let savedOn = await store.saveExercise(switchedOn)
        XCTAssertTrue(savedOn, store.errorMessage ?? "exercise.save failed")
        XCTAssertEqual(try stored(), switchedOn)
        XCTAssertFalse(try stored().isCustom)

        let savedOff = await store.saveExercise(original)
        XCTAssertTrue(savedOff, store.errorMessage ?? "exercise.save failed")
        XCTAssertEqual(try stored(), original)

        let bridgeOn = await store.setLoadDistribution(exerciseID: original.id, enabled: true)
        XCTAssertTrue(bridgeOn, store.errorMessage ?? "exercise.setLoadDistribution failed")
        XCTAssertEqual(try stored(), switchedOn)
        let bridgeOff = await store.setLoadDistribution(exerciseID: original.id, enabled: false)
        XCTAssertTrue(bridgeOff, store.errorMessage ?? "exercise.setLoadDistribution failed")
        XCTAssertEqual(try stored(), original)
    }
}

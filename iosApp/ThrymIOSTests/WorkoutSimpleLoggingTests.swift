import XCTest
@testable import ThrymIOS

/// Rules of the simple workout view: the lines of the set table, what the check may log, which
/// exercise is open and what a correction keeps.
final class WorkoutSimpleLoggingTests: XCTestCase {
    private let barbell = ILExercise(id: 1, name: "Bankdrücken", category: "LANGHANTEL")
    private let bodyweight = ILExercise(id: 1, name: "Klimmzug", category: "EIGENGEWICHT")
    private let assisted = ILExercise(id: 1, name: "Klimmzug (assistiert)", category: "ASSISTIERT")

    // MARK: Table lines

    func testPlanLinesAreNumberedBySlotAndExactlyOneIsActive() {
        let rows = planRow(sets: [set(1, type: "NORMAL"), set(2, type: "NORMAL")]).tableRows

        XCTAssertEqual(rows.map(\.number), [1, 2, 3, 4])
        XCTAssertEqual(rows.map(\.id), ["set-1", "set-2", "active", "slot-3"])
        XCTAssertEqual(rows.filter(\.isActive).map(\.number), [3])
        XCTAssertEqual(rows[3].state, .upcoming(weightKg: 60, reps: 8))
    }

    func testSetsWithoutASlotFollowThePlanAndDoNotShiftItsNumbers() {
        // An extra warm-up logged first makes nextSetNumber 3 while slot 2 is the next one.
        let row = planRow(sets: [set(1, type: "WARMUP"), set(2, type: "NORMAL")])
        let rows = row.tableRows

        XCTAssertEqual(row.nextSetNumber, 3)
        XCTAssertEqual(row.activeTableNumber, 2)
        XCTAssertEqual(rows.map(\.id), ["set-2", "active", "slot-2", "slot-3", "set-1"])
        XCTAssertEqual(rows.map(\.number), [1, 2, 3, 4, 5])
        XCTAssertEqual(rows.last?.type, .warmup)
    }

    func testAFinishedPlanHasNoActiveLine() {
        let sets = (1...5).map { set(Int64($0), type: "NORMAL") }
        let rows = planRow(sets: sets).tableRows
        XCTAssertTrue(rows.allSatisfy { !$0.isActive })
        XCTAssertEqual(rows.map(\.number), [1, 2, 3, 4, 5])
        XCTAssertNil(planRow(sets: sets).activeTableNumber)
    }

    func testIndividualTargetsKeepPlanOrderTypesAndSlotValues() {
        // The work set came first: the warm-up slot stays open in its place and is the active one.
        let rows = planRow(sets: [set(7, type: "NORMAL")], setTargets: pyramid).tableRows

        XCTAssertEqual(rows.map(\.id), ["active", "set-7", "slot-2", "slot-3"])
        XCTAssertEqual(rows.map(\.type), [.warmup, .normal, .normal, .backoff])
        XCTAssertEqual(rows[2].state, .upcoming(weightKg: 80, reps: 6))
        XCTAssertEqual(rows[3].state, .upcoming(weightKg: 55, reps: 12))
        XCTAssertEqual(rows.compactMap(\.type.tableWord), [String(localized: "Aufwärmsatz"), String(localized: "Backoff")])
    }

    func testUpcomingLinesFollowThePrefillOfTheActiveLine() {
        let row = planRow(sets: [set(1, type: "NORMAL", reps: 7, weightKg: 62.5)])
        let prefill = IOSWorkoutSimplePrefill(row: row, unitSystem: "METRIC")
        XCTAssertEqual(prefill.weight, IOSNumber.format(62.5))
        XCTAssertEqual(prefill.reps, "7")
        XCTAssertEqual(row.tableRows.last?.state, .upcoming(weightKg: 62.5, reps: 7))
    }

    func testUpcomingLoadDistributionFollowsThePreviousWorkoutSetBySet() {
        var machine = ILExercise(id: 1, name: "Presse", category: "MASCHINE")
        machine.loadDistribution = true
        let previous = [30.0, 45, 60].enumerated().map { index, total in
            set(Int64(index + 10), type: "NORMAL", number: index + 1)
                .withLoadParts(ILLoadParts(topKg: total - 10, midKg: 10, bottomKg: 0))
        }
        var row = planRow(exercise: machine)
        row.previousSets = previous

        XCTAssertEqual(row.defaultLoadParts.totalKg, 30)
        XCTAssertEqual(row.tableRows.dropFirst().map(\.state), [
            .upcoming(weightKg: 45, reps: 8), .upcoming(weightKg: 60, reps: 8), .upcoming(weightKg: 60, reps: 8)
        ])
    }

    func testFreeExerciseListsItsSetsAndOneActiveNormalLine() {
        // Set 2 was deleted: the table counts positions, the stored numbers stay.
        let row = freeRow(sets: [set(1, type: "WARMUP", number: 1), set(3, type: "DROP_SET", number: 3)])
        XCTAssertEqual(row.tableRows.map(\.id), ["set-1", "set-3", "active"])
        XCTAssertEqual(row.tableRows.map(\.number), [1, 2, 3])
        XCTAssertEqual(row.tableRows.last?.type, .normal)
        XCTAssertEqual(row.nextSetNumber, 4)
        XCTAssertEqual(freeRow().tableRows.map(\.number), [1])
    }

    func testADeletedSetIsAnnouncedWithTheNumberOfItsLine() {
        let sets = [set(1, type: "NORMAL", number: 1), set(3, type: "NORMAL", number: 3)]
        XCTAssertEqual(freeRow(sets: sets).tableNumber(of: sets[1]), 2)
        XCTAssertEqual(planRow(sets: sets).tableNumber(of: sets[1]), 2)
        XCTAssertNil(freeRow().tableNumber(of: sets[1]))
    }

    func testTheSummaryNumbersTheSetsWithoutTheGapOfADeletion() {
        let kept = set(3, type: "NORMAL", number: 3)
        let line = IOSWorkoutCompletionScreen.setLineText(kept, number: 2, addedLoad: false, unitSystem: "METRIC")
        let value = iosSetValueText(set: kept, unitSystem: "METRIC", addedLoad: false)
        XCTAssertEqual(line.visible, String(localized: "Satz \(2) · \(value)"))
        XCTAssertEqual(line.spoken, line.visible)
        let distributed = ILWorkoutSet(id: 4, setNumber: 4, reps: 8, weightKg: 50, setType: "NORMAL", completedAt: 4,
                                       loadTopKg: 20, loadMidKg: 20, loadBottomKg: 10)
        let spoken = iosSetValueAccessibilityText(set: distributed, unitSystem: "METRIC", addedLoad: false)
        XCTAssertEqual(
            IOSWorkoutCompletionScreen.setLineText(distributed, number: 3, addedLoad: false, unitSystem: "METRIC").spoken,
            String(localized: "Satz \(3) · \(spoken)")
        )
    }

    func testWeightCellsCarryASignOnlyAgainstTheirColumn() {
        XCTAssertEqual(iosTableWeightText(kilograms: -20, assistanceColumn: true, unitSystem: "METRIC"), "20")
        XCTAssertEqual(iosTableWeightText(kilograms: 5, assistanceColumn: true, unitSystem: "METRIC"), "+5")
        XCTAssertEqual(iosTableWeightText(kilograms: -20, assistanceColumn: false, unitSystem: "METRIC"), "\u{2212}20")
        XCTAssertEqual(iosTableWeightText(kilograms: 0, assistanceColumn: true, unitSystem: "METRIC"), "0")
    }

    // MARK: Logging

    func testTheSetTypeComesFromThePlanSlot() {
        XCTAssertEqual(planRow(setTargets: pyramid).tableSetType, .warmup)
        XCTAssertEqual(planRow().tableSetType, .normal)
        XCTAssertEqual(freeRow().tableSetType, .normal)
    }

    func testEquipmentWithoutAKnownWeightAsksForItButATypedZeroLogs() {
        let row = freeRow()
        let prefill = IOSWorkoutSimplePrefill(row: row, unitSystem: "METRIC")
        XCTAssertEqual(prefill.weight, "")
        XCTAssertEqual(missing(row, weight: prefill.weight, reps: "8"), .weight)
        XCTAssertNil(missing(row, weight: "0", reps: "8"))
    }

    func testBodyweightAssistedAndBodyweightTargetsLogThePrefilledZero() {
        for exercise in [bodyweight, assisted] {
            let row = freeRow(exercise: exercise)
            let prefill = IOSWorkoutSimplePrefill(row: row, unitSystem: "METRIC")
            XCTAssertEqual(prefill.weight, "0")
            XCTAssertNil(missing(row, weight: prefill.weight, reps: "8"))
            XCTAssertEqual(missing(row, weight: "", reps: "8"), .weight)
        }
        // The progression took the last support away: 0 kg is the plan's own body weight.
        let row = planRow(weightKg: 0, previousWorkWeightKg: -2.5, progression: ILProgressionConfig(scheme: "LINEAR_WEIGHT", incrementKg: 2.5))
        XCTAssertTrue(row.hasBodyweightTarget)
        XCTAssertEqual(IOSWorkoutSimplePrefill(row: row, unitSystem: "METRIC").weight, "0")
    }

    func testMissingOrInvalidFieldsDoNotLog() {
        let row = planRow()
        XCTAssertNil(missing(row, weight: "60", reps: "8"))
        XCTAssertEqual(missing(row, weight: "60", reps: ""), .reps)
        XCTAssertEqual(missing(row, weight: "60", reps: "0"), .reps)
        XCTAssertEqual(missing(row, weight: "abc", reps: "8"), .weight)
        XCTAssertEqual(missing(row, weight: "-5", reps: "8"), .weight)
        // The weight comes first when both are missing.
        XCTAssertEqual(missing(row, weight: "", reps: ""), .weight)
    }

    func testLoadDistributionNeedsOneEnteredPart() {
        var machine = ILExercise(id: 1, name: "Presse", category: "MASCHINE")
        machine.loadDistribution = true
        let row = freeRow(exercise: machine)
        XCTAssertEqual(missing(row, loads: IOSLoadPartsInput(), reps: "8"), .weight)
        XCTAssertEqual(missing(row, loads: IOSLoadPartsInput(top: "x"), reps: "8"), .weight)
        XCTAssertNil(missing(row, loads: IOSLoadPartsInput(mid: "20"), reps: "8"))
        XCTAssertNil(missing(row, loads: IOSLoadPartsInput(mid: "0"), reps: "8"))
    }

    func testIntensityIsAskedOnlyForWorkSetsOfAnRPEPlan() {
        let rpe = ILProgressionConfig(scheme: "RPE_RIR", targetRpe: 8)
        XCTAssertTrue(planRow(progression: rpe).showsTableIntensity)
        XCTAssertFalse(planRow(setTargets: pyramid, progression: rpe).showsTableIntensity)
        XCTAssertFalse(planRow().showsTableIntensity)
        XCTAssertFalse(freeRow().showsTableIntensity)
    }

    @MainActor
    func testTheSecondTapOfADoubleTapIsIgnored() {
        let guardian = IOSWorkoutLogTapGuard()
        XCTAssertTrue(guardian.isOpen(now: 100))
        guardian.block(now: 100)
        XCTAssertFalse(guardian.isOpen(now: 100.3))
        // The save took a moment; the next line waits again.
        guardian.block(now: 100.4)
        XCTAssertFalse(guardian.isOpen(now: 100.8))
        XCTAssertTrue(guardian.isOpen(now: 100.9))
    }

    /// A swap reorders the chips under the finger: "Zurück zu A" moves to the front.
    @MainActor
    func testADoubleTapOnAChipSwapsOnce() {
        let guardian = IOSWorkoutLogTapGuard()
        XCTAssertTrue(guardian.accept(now: 100))
        XCTAssertFalse(guardian.accept(now: 100.2))
        // A refused tap does not extend the wait.
        XCTAssertTrue(guardian.accept(now: 100.5))
    }

    // MARK: Drafts

    func testADraftKeepsTouchedFieldsAndFollowsThePrefillInTheOthers() {
        let old = IOSWorkoutSimplePrefill(row: planRow(), unitSystem: "METRIC")
        let new = IOSWorkoutSimplePrefill(row: planRow(weightKg: 50), unitSystem: "METRIC")
        var draft = IOSWorkoutEntryDraft(prefill: old, intensityScale: "RPE")
        draft.reps = "9"
        draft.intensity = "8"

        let restored = draft.restored(prefill: new, intensityScale: "RPE")
        XCTAssertEqual(restored.weight, "50")
        XCTAssertEqual(restored.reps, "9")
        XCTAssertEqual(restored.intensity, "8")
        // 8 on the RPE scale is not 8 reps in reserve.
        XCTAssertEqual(draft.restored(prefill: old, intensityScale: "RIR").intensity, "")
    }

    func testADraftBelongsToOneSetOfOneWorkoutInOneUnit() {
        func id(_ row: IOSWorkoutExerciseRow, session: Int64 = 1, unit: String = "METRIC") -> String {
            IOSWorkoutEntryDrafts.entryID(row: row, sessionID: session, unitSystem: unit)
        }
        let row = freeRow()
        XCTAssertEqual(id(row), id(freeRow()))
        XCTAssertNotEqual(id(row), id(freeRow(sets: [set(1, type: "NORMAL")])))
        XCTAssertNotEqual(id(row), id(row, session: 2))
        XCTAssertNotEqual(id(row), id(row, unit: "IMPERIAL"))
    }

    // MARK: Correction

    func testCorrectionKeepsWhatItDoesNotShowOrWasNotChanged() throws {
        let rated = ILWorkoutSet(id: 1, reps: 8, weightKg: 60, rpe: 8.25)
        XCTAssertTrue(IOSWorkoutSimpleCorrection.showsIntensity(set: rated, target: nil, intensitySystem: "RPE"))
        XCTAssertFalse(IOSWorkoutSimpleCorrection.showsIntensity(set: rated, target: nil, intensitySystem: "OFF"))
        let unrated = ILWorkoutSet(id: 1, reps: 8, weightKg: 60)
        XCTAssertFalse(IOSWorkoutSimpleCorrection.showsIntensity(set: unrated, target: nil, intensitySystem: "RPE"))
        let rpeTarget = ILWorkoutPlanTarget(progression: ILProgressionConfig(scheme: "RPE_RIR"))
        XCTAssertTrue(IOSWorkoutSimpleCorrection.showsIntensity(set: unrated, target: rpeTarget, intensitySystem: "RPE"))

        // Hidden or untouched: exactly the stored value. Changed or cleared: what was entered.
        XCTAssertEqual(IOSWorkoutSimpleCorrection.value(stored: 8.25, text: "", initialText: "8,3", isShown: false, entered: { nil }), 8.25)
        XCTAssertEqual(IOSWorkoutSimpleCorrection.value(stored: 8.25, text: "8,3", initialText: "8,3", entered: { 8.3 }), 8.25)
        XCTAssertEqual(IOSWorkoutSimpleCorrection.value(stored: 8.25, text: "9", initialText: "8,3", entered: { 9 }), 9)
        XCTAssertNil(IOSWorkoutSimpleCorrection.value(stored: 8.25, text: "", initialText: "8,3", entered: { nil }))
    }

    // MARK: Open block

    func testTheTappedBlockIsOpenUntilItIsDone() {
        let rows = [planRow(id: 1, sets: (1...4).map { set(Int64($0), type: "NORMAL") }), planRow(id: 2), planRow(id: 3)]
        let layout = IOSWorkoutExerciseLayout(rowsInDefaultOrder: rows, storedKeys: [])
        func open(_ tapped: String?, added: String? = nil) -> String? {
            layout.openGroupID(tappedRowID: tapped, addedFocusRowID: added, lastAddedRowID: nil)
        }
        XCTAssertEqual(open(nil), "single-target-2")
        XCTAssertEqual(open("target-3"), "single-target-3")
        XCTAssertEqual(open("target-3", added: "target-2"), "single-target-3")
        XCTAssertEqual(open("target-1"), "single-target-1")
        XCTAssertEqual(open("target-99"), "single-target-2")

        let before = IOSWorkoutTappedBlock(rowID: "target-3", hasOpenSets: true)
        XCTAssertEqual(layout.tappedBlock(rowID: "target-3"), before)
        XCTAssertTrue(IOSWorkoutTappedBlock(rowID: "target-3", hasOpenSets: false).isFinished(after: before))
        // Tapping from an open block to a finished one opens it.
        XCTAssertFalse(layout.tappedBlock(rowID: "target-1").isFinished(after: before))
        XCTAssertFalse(layout.tappedBlock(rowID: nil).isFinished(after: before))
    }

    func testAMovedOpenBlockStaysOpen() throws {
        let rows = [planRow(id: 1), planRow(id: 2), planRow(id: 3)]
        let before = IOSWorkoutExerciseLayout(rowsInDefaultOrder: rows, storedKeys: [])
        let openID = before.openGroupID(tappedRowID: nil, addedFocusRowID: nil, lastAddedRowID: nil)
        let marked = try XCTUnwrap(before.firstRowID(groupID: openID))
        XCTAssertEqual(marked, "target-1")

        let order = try XCTUnwrap(before.move(key: "target-1", direction: .down))
        let after = IOSWorkoutExerciseLayout(rowsInDefaultOrder: rows, storedKeys: order)
        // The plan's focus is now the other block; the mark keeps the moved one open.
        XCTAssertEqual(after.planFocusGroupID, "single-target-2")
        XCTAssertEqual(after.openGroupID(tappedRowID: marked, addedFocusRowID: nil, lastAddedRowID: nil), openID)
        XCTAssertNil(before.firstRowID(groupID: nil))
    }

    func testFreeWorkoutOpensTheExerciseAddedLastAndAFinishedPlanNone() {
        let free = IOSWorkoutExerciseLayout(rowsInDefaultOrder: [freeRow(id: 8), freeRow(id: 9)], storedKeys: ["adhoc-9", "adhoc-8"])
        XCTAssertEqual(free.openGroupID(tappedRowID: nil, addedFocusRowID: nil, lastAddedRowID: "adhoc-9"), "single-adhoc-9")
        XCTAssertEqual(free.openGroupID(tappedRowID: "adhoc-8", addedFocusRowID: "adhoc-9", lastAddedRowID: "adhoc-9"), "single-adhoc-8")

        let done = planRow(sets: (1...4).map { set(Int64($0), type: "NORMAL") })
        let finished = IOSWorkoutExerciseLayout(rowsInDefaultOrder: [done, freeRow(id: 9)], storedKeys: [])
        XCTAssertNil(finished.openGroupID(tappedRowID: nil, addedFocusRowID: nil, lastAddedRowID: "adhoc-9"))
    }

    func testCollapsedProgressCountsSlotsOrLoggedSets() {
        let open = IOSWorkoutBlockProgress(rows: [planRow(id: 1, sets: [set(1, type: "NORMAL"), set(2, type: "WARMUP")]), planRow(id: 2)])
        XCTAssertEqual(open.text, "1/8")
        XCTAssertFalse(open.isDone)
        let done = IOSWorkoutBlockProgress(rows: [planRow(sets: (1...5).map { set(Int64($0), type: "NORMAL") })])
        XCTAssertEqual(done.text, "4/4")
        XCTAssertTrue(done.isDone)
        let free = IOSWorkoutBlockProgress(rows: [freeRow(sets: [set(1, type: "NORMAL")])])
        XCTAssertEqual(free.text, ilSetCountText(1))
        XCTAssertFalse(free.isDone)
    }

    // MARK: Helpers

    private let pyramid = [
        ILPlannedSet(kind: "WARMUP", reps: 10, weightKg: 40),
        ILPlannedSet(kind: "NORMAL", reps: 8, weightKg: 70),
        ILPlannedSet(kind: "NORMAL", reps: 6, weightKg: 80),
        ILPlannedSet(kind: "BACKOFF", reps: 12, weightKg: 55)
    ]

    private func missing(
        _ row: IOSWorkoutExerciseRow,
        weight: String = "",
        loads: IOSLoadPartsInput = IOSLoadPartsInput(),
        reps: String
    ) -> IOSWorkoutSimpleEntry.Field? {
        IOSWorkoutSimpleEntry.missingField(row: row, weight: weight, loads: loads, reps: reps, unitSystem: "METRIC")
    }

    private func set(_ id: Int64, type: String, number: Int? = nil, reps: Int = 8, weightKg: Double = 60) -> ILWorkoutSet {
        ILWorkoutSet(id: id, setNumber: number ?? Int(id), reps: reps, weightKg: weightKg, setType: type, completedAt: id)
    }

    /// Four planned sets of 8 × 60 kg, or `setTargets`.
    private func planRow(
        id: Int64 = 1,
        exercise: ILExercise? = nil,
        sets: [ILWorkoutSet] = [],
        weightKg: Double = 60,
        setTargets: [ILPlannedSet] = [],
        previousWorkWeightKg: Double? = nil,
        progression: ILProgressionConfig = ILProgressionConfig()
    ) -> IOSWorkoutExerciseRow {
        let target = ILProgressionTarget(sets: 4, reps: 8, weightKg: weightKg)
        return IOSWorkoutExerciseRow(
            id: "target-\(id)",
            exercise: exercise ?? barbell,
            target: ILWorkoutPlanTarget(id: id, target: target, setTargets: setTargets, progression: progression),
            displayTarget: target,
            sets: sets,
            previousWorkWeightKg: previousWorkWeightKg,
            nextSetRecommendation: nil
        )
    }

    private func freeRow(id: Int64 = 1, exercise: ILExercise? = nil, sets: [ILWorkoutSet] = []) -> IOSWorkoutExerciseRow {
        IOSWorkoutExerciseRow(
            id: "adhoc-\(id)",
            exercise: exercise ?? barbell,
            target: nil,
            displayTarget: nil,
            sets: sets,
            previousWorkWeightKg: nil,
            nextSetRecommendation: nil
        )
    }
}

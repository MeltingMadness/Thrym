import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Cardio in plans and the library, and categories of plans and meta-plans.
@MainActor
final class CardioPlanAndCategoryTests: XCTestCase {
    private let run = IOSCardioFormat(profile: .pace, unitSystem: "METRIC")
    private let row = IOSCardioFormat(profile: .row, unitSystem: "IMPERIAL")

    // MARK: - Texts

    func testTargetsReadShort() {
        XCTAssertEqual(run.target(ILCardioBlock(durationSeconds: 1_800)).text, IOSCardioFormat.shortTime(1_800))
        XCTAssertEqual(run.target(ILCardioBlock(distanceMeters: 5_250)).text, String(localized: "\(iosWorkoutDecimal(5.25)) km"))
        XCTAssertEqual(
            run.target(ILCardioBlock(rounds: 8, workSeconds: 60, restSeconds: 60)).text, "8 × 1:00 / 1:00"
        )
        XCTAssertEqual(
            run.result(ILCardioBlock(durationSeconds: 1_800, distanceMeters: 5_000)).text,
            ["30:00", String(localized: "\("5") km"), String(localized: "\("6:00") min/km")].joined(separator: " · ")
        )
        // Rowing machines count meters, whatever the unit setting says.
        XCTAssertEqual(row.target(ILCardioBlock(distanceMeters: 500)).text, String(localized: "\("500") m"))
    }

    func testSpokenTimesUseWords() {
        XCTAssertEqual(run.target(ILCardioBlock(durationSeconds: 1_800)).spoken, String(localized: "\(30) Minuten"))
        XCTAssertFalse(run.target(ILCardioBlock(rounds: 8, workSeconds: 30, restSeconds: 0)).spoken.contains(":"))
        XCTAssertFalse(IOSCardioFormat.spokenTime(3_900).contains(":"))
    }

    func testBlocksOfAnExercise() {
        let easy = ILPlannedSet(reps: 1, cardio: ILCardioBlock(durationSeconds: 1_200))
        let fast = ILPlannedSet(reps: 1, cardio: ILCardioBlock(rounds: 4, workSeconds: 30, restSeconds: 90))
        let short = IOSCardioFormat.shortTime(1_200)
        XCTAssertEqual(run.target(blockCount: 1, setTargets: [easy]).text, short)
        XCTAssertEqual(run.target(blockCount: 2, setTargets: [easy, easy]).text, "2 × \(short)")
        XCTAssertEqual(run.target(blockCount: 2, setTargets: [fast, fast]).text, "2 × (4 × 0:30 / 1:30)")
        XCTAssertEqual(
            run.target(blockCount: 2, setTargets: [easy, fast]).text,
            [short, "4 × 0:30 / 1:30"].joined(separator: IOSPlannedSetsText.separator)
        )
        XCTAssertEqual(run.target(blockCount: 3, setTargets: []).text, String(localized: "\(3) Blöcke"))
    }

    // MARK: - Entry

    func testEntryReadsTimesAndNamesTheFieldThatIsWrong() throws {
        var draft = IOSCardioDraft()
        XCTAssertEqual(problem(of: draft)?.field, .time)
        draft.time = "30"
        XCTAssertEqual(try draft.read(format: run).get(), ILCardioBlock(durationSeconds: 1_800))
        draft.time = "12,30"
        draft.distance = "2.5"
        XCTAssertEqual(try draft.read(format: run).get(), ILCardioBlock(durationSeconds: 750, distanceMeters: 2_500))
        draft.distance = "0"
        XCTAssertEqual(problem(of: draft)?.field, .distance)

        var intervals = IOSCardioDraft()
        intervals.isInterval = true
        intervals.rounds = "8"
        XCTAssertEqual(problem(of: intervals)?.field, .work)
        intervals.work = "30"
        intervals.rest = "1:30"
        XCTAssertEqual(
            try intervals.read(format: run).get(), ILCardioBlock(rounds: 8, workSeconds: 30, restSeconds: 90)
        )
    }

    func testEditingTheTimeKeepsTheExactDistance() throws {
        let stored = ILCardioBlock(durationSeconds: 1_800, distanceMeters: 5_003.4)
        var draft = IOSCardioDraft(block: stored, format: run)
        draft.time = "31:00"
        XCTAssertEqual(
            try draft.read(format: run, stored: stored).get(),
            ILCardioBlock(durationSeconds: 1_860, distanceMeters: 5_003.4)
        )
    }

    // MARK: - Plan editor

    func testNewCardioExerciseStartsWithOneBlockAndNoTarget() throws {
        var draft = IOSPlanExerciseDraft(exerciseID: 115, category: "CARDIO", unitSystem: "METRIC")
        XCTAssertFalse(draft.canChooseProgression(category: "CARDIO"))
        var stored = try record(draft)
        XCTAssertEqual([stored.targetSets, stored.targetReps], [1, 1])
        XCTAssertEqual(stored.targetWeightKg, 0)
        XCTAssertEqual(stored.setTargets, [])
        XCTAssertEqual(stored.progression.scheme, "MANUAL")

        let block = ILCardioBlock(durationSeconds: 1_200)
        draft.applyCardio(blockCount: 2, block: block)
        stored = try record(draft)
        XCTAssertEqual(stored.targetSets, 2)
        XCTAssertEqual(stored.setTargets, [ILPlannedSet(reps: 1, cardio: block), ILPlannedSet(reps: 1, cardio: block)])
        XCTAssertTrue(PlannedSets.shared.valid(sets: stored.setTargets.shared))

        draft.applyCardio(blockCount: 3, block: nil)
        stored = try record(draft)
        XCTAssertEqual(stored.targetSets, 3)
        XCTAssertEqual(stored.setTargets, [])
    }

    func testTheSheetSuggestsAndKeepsWhatWasTyped() throws {
        var target = IOSCardioTargetDraft(
            row: IOSPlanExerciseDraft(exerciseID: 115, category: "CARDIO", unitSystem: "METRIC"), format: run
        )
        XCTAssertFalse(target.hasTarget)
        XCTAssertNil(try target.block(format: run).get())
        target.hasTarget = true
        target.suggest(format: run)
        XCTAssertEqual(try target.block(format: run).get(), ILCardioBlock(durationSeconds: 1_200))

        target.entry.time = "45"
        target.entry.isInterval = true
        target.suggest(format: run, intervals: true)
        XCTAssertEqual(try target.block(format: run).get(), ILCardioBlock(rounds: 8, workSeconds: 30, restSeconds: 90))
        target.entry.isInterval = false
        target.suggest(format: run, intervals: false)
        XCTAssertEqual(try target.block(format: run).get(), ILCardioBlock(durationSeconds: 2_700))
    }

    /// Targets of the other kind are dropped, never read as reps or as a time.
    func testAStrengthExerciseIgnoresCardioTargets() throws {
        let stored = ILPlanExercise(
            id: 1, exerciseId: 1, targetSets: 2, targetReps: 8,
            setTargets: [ILPlannedSet(reps: 1, cardio: ILCardioBlock(durationSeconds: 60))]
        )
        let draft = IOSPlanExerciseDraft(record: stored, category: "LANGHANTEL", unitSystem: "METRIC")
        XCTAssertFalse(draft.isCardio)
        XCTAssertEqual(try record(draft).setTargets, [])
    }

    func testCardioHasAFilterOfItsOwn() {
        let bike = ILExercise(id: 1, name: "Fahrrad", primaryMuscleGroup: "QUADRIZEPS", category: "CARDIO")
        let squat = ILExercise(id: 2, name: "Kniebeuge", primaryMuscleGroup: "QUADRIZEPS", category: "LANGHANTEL")
        XCTAssertEqual([bike, squat].filter(IOSExerciseGroup.cardio.contains), [bike])
        XCTAssertEqual([bike, squat].filter(IOSExerciseGroup.muscle("QUADRIZEPS").contains), [squat])
    }

    // MARK: - Categories

    func testGroupsAreSortedAndKeepTheOrderInside() {
        let entries: [(Int, String?)] = [(1, nil), (2, "Reha"), (3, "kraft"), (4, "  "), (5, "Kraft")]
        let groups = IOSPlanCategories.groups(entries, category: \.1)
        XCTAssertEqual(groups.map(\.name), ["kraft", "Reha", nil])
        XCTAssertEqual(groups.map { $0.entries.map(\.0) }, [[3, 5], [2], [1, 4]])
        XCTAssertTrue(IOSPlanCategories.showsHeadings(groups))

        let plain = IOSPlanCategories.groups([1, 2], category: { _ in nil })
        XCTAssertEqual(plain.map(\.entries), [[1, 2]])
        XCTAssertFalse(IOSPlanCategories.showsHeadings(plain))
        XCTAssertTrue(IOSPlanCategories.groups([Int](), category: { _ in nil }).isEmpty)
    }

    func testNamesOfCategories() {
        XCTAssertNotNil(IOSPlanCategories.problem("   "))
        XCTAssertNil(IOSPlanCategories.problem(String(repeating: "a", count: 40)))
        XCTAssertNotNil(IOSPlanCategories.problem(String(repeating: "a", count: 41)))
        XCTAssertEqual(IOSPlanCategories.resolved(" KRAFT ", existing: ["Kraft"]), "Kraft")
        XCTAssertNil(IOSPlanCategories.resolved(String(repeating: "a", count: 41), existing: []))
    }

    /// Through the strict commands of the shared store: only the category changes.
    func testCategoryCommandsChangeNothingElse() async throws {
        let store = IOSTrainingStore()
        let previousData = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let previousJSON = try XCTUnwrap(feature.currentJson())
        addTeardownBlock { @MainActor in
            let restored = await store.command("backup.import", fields: ["json": previousJSON])
            XCTAssertTrue(restored, store.errorMessage ?? "restore failed")
        }
        var content = ILTrainingData(schemaVersion: 18, exercises: previousData.exercises)
        content.trainingPlans = [
            ILTrainingPlan(id: 1, name: "A", createdAt: 1), ILTrainingPlan(id: 2, name: "B", createdAt: 2, category: "Kraft"),
        ]
        content.metaTrainingPlans = [ILMetaTrainingPlan(id: 1, name: "M", createdAt: 1, programCycle: 2, programWeek: 3)]
        content.metaPlanItems = [ILMetaPlanItem(id: 1, metaPlanId: 1, trainingPlanId: 1, orderIndex: 0)]
        let json = String(decoding: try JSONEncoder().encode(content), as: UTF8.self)
        let imported = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")
        let before = try XCTUnwrap(store.data)

        var done = await store.setCategory("kraft", of: .plan, id: 1)
        XCTAssertTrue(done)
        XCTAssertEqual(store.data?.trainingPlans.map(\.category), ["Kraft", "Kraft"])
        done = await store.setCategory("Reha", of: .metaPlan, id: 1)
        XCTAssertTrue(done)
        done = await store.renameCategory("Kraft", to: "Muskeln", of: .plan)
        XCTAssertTrue(done)
        XCTAssertEqual(store.data?.trainingPlans.map(\.category), ["Muskeln", "Muskeln"])

        var expected = before.metaTrainingPlans[0]
        expected.category = "Reha"
        XCTAssertEqual(store.data?.metaTrainingPlans, [expected])
        XCTAssertEqual(store.data?.metaPlanItems, before.metaPlanItems)

        done = await store.setCategory(nil, of: .plan, id: 1)
        XCTAssertTrue(done)
        XCTAssertEqual(store.data?.trainingPlans.map(\.category), [nil, "Muskeln"])
        done = await store.setCategory("X", of: .plan, id: 99)
        XCTAssertFalse(done)
        XCTAssertNil(store.errorMessage)
    }

    // MARK: - Helpers

    private func record(_ draft: IOSPlanExerciseDraft) throws -> ILPlanExercise {
        try draft.record(planID: 1, orderIndex: 0, exerciseName: "XCTest", unitSystem: "METRIC").get()
    }

    private func problem(of draft: IOSCardioDraft) -> IOSCardioProblem? {
        if case .failure(let problem) = draft.read(format: run) { return problem }
        return nil
    }
}

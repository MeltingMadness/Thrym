import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// The review of an import from another app, through the same bridge the settings use. The
/// tests only inspect; nothing is imported into the test host's data. They do read that data,
/// so the new exercise has a name no library contains, even after a manual import on the device.
@MainActor
final class ForeignImportTests: XCTestCase {
    /// Synthetic Liftin export: an exact match, an uncertain suggestion, a new and an assisted
    /// exercise, and one set without reps.
    private let liftinCsv = """
    Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception
    2025-03-03 18:00;1h 2m;Upper;Bankdrücken;1;;60 kg;8;8;
    2025-03-03 18:00;1h 2m;Upper;Bankdrücken;2;;62.5 kg;6;8;
    2025-03-03 18:00;1h 2m;Upper;Latzug;1;;55 kg;10;10;
    2025-03-03 18:00;1h 2m;Upper;Qxv Testmove;1;;20 kg;10;10;
    2025-03-03 18:00;1h 2m;Upper;Klimmzug hoch (assistiert);1;;-14 kg;8;8;
    2025-03-05 07:30;45m;Lower;Kniebeugen;1;;100 kg;5;5;
    2025-03-05 07:30;45m;Lower;Kniebeugen;2;;100 kg;0;5;

    """

    /// Synthetic Alpha Progression plan export (BOM, CRLF): the newest plan has two days, a
    /// superset, a drop set and an exercise with 0 sets; the older one has one day.
    private let plansCsv = "\u{FEFF}" + [
        #""Block B · 8 Wochen";2026-03-01"#,
        #""Tag 1 · A""#,
        #""1. Bankdrücken · Langhantel · Superset 1";"3 Sätze";"8 Wdh""#,
        #""2. Qxv Planmove · Kurzhanteln · Superset 1";"3 Sätze";"1 Dropset";"10 Wdh""#,
        #""Tag 2 · Tag 2: Beine""#,
        #""1. Kniebeugen · Langhantel";"4 Sätze";"6-8 Wdh""#,
        #""2. Beinpresse · Maschine";"0 Sätze";"12 Wdh""#,
        "",
        #""Block A · 4 Wochen";2025-11-01"#,
        #""Tag 1 · Ganzkörper""#,
        #""1. Latzug · Kabelzug";"3 Sätze";"10 Wdh""#,
        "",
    ].joined(separator: "\r\n")

    private func inspect(
        _ text: String,
        using feature: IosForeignImportFeature
    ) async -> (IosForeignImportReview?, IosForeignImportFailure?) {
        let (review, _, failure) = await inspectAny(text, using: feature)
        return (review, failure)
    }

    private func inspectAny(
        _ text: String,
        using feature: IosForeignImportFeature
    ) async -> (IosForeignImportReview?, IosForeignPlanImportReview?, IosForeignImportFailure?) {
        await withCheckedContinuation { continuation in
            feature.inspect(
                base64Data: Data(text.utf8).base64EncodedString(),
                assistedNameSuffix: "assisted",
                localizedBuiltInNames: IOSExerciseCreation.storedNamesByLocalizedName
            ) { review, planReview, failure in
                continuation.resume(returning: (review, planReview, failure))
            }
        }
    }

    func testPlanExportOpensAPlanReviewWithTheNewestPlanSelected() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }

        let (workouts, result, failure) = await inspectAny(plansCsv, using: feature)
        XCTAssertNil(workouts)
        let review = try XCTUnwrap(result, "Fehler: \(failure?.reason ?? "-")")

        XCTAssertEqual(review.appName, "Alpha Progression")
        XCTAssertEqual(review.plans.map(\.name), ["Block B", "Block A"])
        XCTAssertEqual(review.plans.map(\.isSelected), [true, false])
        XCTAssertEqual(review.plans.first?.startDate, "2026-03-01")
        XCTAssertEqual(review.plans.first?.durationWeeks, 8)
        XCTAssertEqual(review.trainingPlanCount, 2)
        XCTAssertEqual(review.metaPlanCount, 1)
        XCTAssertEqual(review.notes.map(\.reason), ["ZERO_SET_EXERCISES", "DROP_SETS_NOT_IMPORTED"])
        XCTAssertFalse(review.rows.contains { $0.sourceName.hasPrefix("Latzug") })
        XCTAssertTrue(try XCTUnwrap(review.rows.first { $0.sourceName.hasPrefix("Qxv Planmove") }).createsExercise)

        let both = try XCTUnwrap(feature.togglePlan(index: 1))
        XCTAssertEqual(both.plans.map(\.isSelected), [true, true])
        XCTAssertEqual(both.trainingPlanCount, 3)
        let latzug = try XCTUnwrap(both.rows.first { $0.sourceName.hasPrefix("Latzug") })
        let confirmed = try XCTUnwrap(feature.planConfirmSuggestion(key: latzug.key))
        XCTAssertFalse(try XCTUnwrap(confirmed.rows.first { $0.key == latzug.key }).needsCheck)
        XCTAssertEqual(
            feature.planSetNewExercise(key: latzug.key, name: "Kreuzheben", primaryMuscleGroup: "RUECKEN",
                                       category: "LANGHANTEL", secondaryMuscleGroups: [], notes: ""),
            "TAKEN"
        )
        XCTAssertNotNil(feature.planDraftForNewExercise(key: latzug.key))

        feature.cancel()
        XCTAssertNil(feature.currentPlanReview())
    }

    func testPlanExportWithoutPlansIsRefusedWithItsOwnReason() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }
        let text = "\"Block · 4 Wochen\";2026-01-05\n\"Tag 1 · A\"\n\"1. Kniebeugen · Langhantel\";\"0 Sätze\";\"8 Wdh\"\n"

        let (_, planReview, failure) = await inspectAny(text, using: feature)

        XCTAssertNil(planReview)
        XCTAssertEqual(failure?.reason, "NO_PLANS")
    }

    func testLiftinReviewMarksOnlyTheUncertainSuggestion() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }

        let (result, failure) = await inspect(liftinCsv, using: feature)
        let review = try XCTUnwrap(result, "Fehler: \(failure?.reason ?? "-")")

        XCTAssertEqual(review.appName, "Liftin")
        XCTAssertEqual(review.workoutCount + review.duplicateWorkoutCount, 2)
        XCTAssertEqual(review.skipped.map(\.reason), ["NOT_COMPLETED"])
        let rows = Dictionary(uniqueKeysWithValues: review.rows.map { ($0.sourceName, $0) })
        let bench = try XCTUnwrap(rows["Bankdrücken"])
        XCTAssertEqual(bench.proposedConfidence, "CERTAIN")
        XCTAssertEqual(bench.targetName, "Bankdrücken (Langhantel)")
        XCTAssertFalse(bench.needsCheck)
        XCTAssertTrue(try XCTUnwrap(rows["Latzug"]).needsCheck)
        XCTAssertTrue(try XCTUnwrap(rows["Qxv Testmove"]).createsExercise)
        XCTAssertEqual(try XCTUnwrap(rows["Qxv Testmove"]).targetExerciseId, -1)
        let assisted = try XCTUnwrap(rows["Klimmzug hoch (assistiert)"])
        XCTAssertTrue(assisted.isAssisted)
        XCTAssertEqual(feature.draftForNewExercise(key: assisted.key)?.category, "ASSISTIERT")

        let latzug = try XCTUnwrap(rows["Latzug"])
        let confirmed = try XCTUnwrap(feature.confirmSuggestion(key: latzug.key))
        XCTAssertFalse(try XCTUnwrap(confirmed.rows.first { $0.key == latzug.key }).needsCheck)
    }

    func testNewExerciseNameIsCheckedAndCounted() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }
        let (result, _) = await inspect(liftinCsv, using: feature)
        let review = try XCTUnwrap(result)
        let bench = try XCTUnwrap(review.rows.first { $0.sourceName == "Bankdrücken" })
        let draft = try XCTUnwrap(feature.draftForNewExercise(key: bench.key))
        XCTAssertEqual(draft.name, "Bankdrücken")

        XCTAssertEqual(
            feature.setNewExercise(key: bench.key, name: "Kreuzheben", primaryMuscleGroup: "RUECKEN",
                                   category: "LANGHANTEL", secondaryMuscleGroups: [], notes: ""),
            "TAKEN"
        )
        // The name of a built-in exercise in another app language is taken as well.
        XCTAssertEqual(
            feature.setNewExercise(key: bench.key, name: "Développé couché (barre)", primaryMuscleGroup: "BRUST",
                                   category: "LANGHANTEL", secondaryMuscleGroups: [], notes: ""),
            "TAKEN"
        )
        XCTAssertEqual(
            feature.setNewExercise(key: bench.key, name: " ", primaryMuscleGroup: "BRUST",
                                   category: "LANGHANTEL", secondaryMuscleGroups: [], notes: ""),
            "EMPTY"
        )
        let before = Int(try XCTUnwrap(feature.currentReview()).newExerciseCount)
        XCTAssertNil(
            feature.setNewExercise(key: bench.key, name: "Bankdrücken Liftin-Test", primaryMuscleGroup: "BRUST",
                                   category: "LANGHANTEL", secondaryMuscleGroups: ["BRUST", "TRIZEPS"], notes: "")
        )
        let after = try XCTUnwrap(feature.currentReview())
        XCTAssertEqual(Int(after.newExerciseCount), before + 1)
        let row = try XCTUnwrap(after.rows.first { $0.key == bench.key })
        XCTAssertTrue(row.createsExercise)
        XCTAssertEqual(row.targetName, "Bankdrücken Liftin-Test")
    }

    func testThrymBackupAndUnknownFilesAreRefusedWithReasonCodes() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }

        let (backup, backupFailure) = await inspect(#"{"formatVersion":1,"schemaVersion":16,"workoutSessions":[]}"#, using: feature)
        XCTAssertNil(backup)
        XCTAssertEqual(backupFailure?.reason, "THRYM_BACKUP")

        let (unknown, unknownFailure) = await inspect("hello;world\n1;2\n", using: feature)
        XCTAssertNil(unknown)
        XCTAssertEqual(unknownFailure?.reason, "UNSUPPORTED_FORMAT")
        XCTAssertEqual(unknownFailure?.supportedApps, ["Liftin", "Alpha Progression", "Boostcamp"])
    }

    func testEveryReasonCodeHasItsOwnMessage() {
        let failures = ["EMPTY_FILE", "FILE_TOO_LARGE", "THRYM_BACKUP", "UNSUPPORTED_FORMAT", "NO_WORKOUTS", "NO_PLANS", "STORE_UNAVAILABLE", "UNREADABLE"]
            .map { IOSForeignImportTexts.failureMessage(reason: $0, supportedApps: ["Liftin"]) }
        XCTAssertEqual(Set(failures).count, failures.count)
        XCTAssertTrue(IOSForeignImportTexts.failureMessage(reason: "UNSUPPORTED_FORMAT", supportedApps: ["Liftin", "Boostcamp"])
            .contains("Liftin, Boostcamp"))

        let skips = ["NOT_COMPLETED", "TIMED_SET", "INVALID_DATE", "INVALID_WEIGHT", "INVALID_REPS",
                     "IMPLAUSIBLE_VALUE", "MISSING_EXERCISE", "UNREADABLE_LINE", "EMPTY_WORKOUT"]
            .map { IOSForeignImportTexts.skipped(reason: $0, count: 3) }
        XCTAssertEqual(Set(skips).count, skips.count)
        XCTAssertTrue(skips.allSatisfy { $0.contains("3") })
        XCTAssertNotEqual(IOSForeignImportTexts.nameProblem("EMPTY"), IOSForeignImportTexts.nameProblem("TAKEN"))

        let failed = ["DATA_CHANGED", nil].map(IOSForeignImportTexts.importFailed)
        XCTAssertEqual(Set(failed).count, failed.count)

        let notes = ["ZERO_SET_EXERCISES", "DROP_SETS_NOT_IMPORTED", "TIME_GOALS_NOT_IMPORTED", "MISSING_GOAL",
                     "EMPTY_DAYS", "EMPTY_PLANS", "UNREADABLE_LINES"]
            .map { IOSForeignImportTexts.planNote(reason: $0, count: 3) }
        XCTAssertEqual(Set(notes).count, notes.count)
        XCTAssertTrue(notes.allSatisfy { $0.contains("3") })
        let plansDone = IOSForeignImportTexts.plansImportDone(
            IosForeignPlanImportSummary(trainingPlanCount: 5, metaPlanCount: 2, createdExerciseCount: 1)
        )
        XCTAssertTrue(plansDone.contains("5") && plansDone.contains("2"))
    }

    func testImportMessageMentionsAFailedProgressionCatchUp() {
        let done = IosForeignImportSummary(workoutCount: 2, setCount: 11, createdExerciseCount: 3, progressionRecoveryFailed: false)
        let partly = IosForeignImportSummary(workoutCount: 2, setCount: 11, createdExerciseCount: 3, progressionRecoveryFailed: true)
        let message = IOSForeignImportTexts.importDone(done)
        XCTAssertTrue(message.contains("11"))
        XCTAssertTrue(IOSForeignImportTexts.importDone(partly).hasPrefix(message))
        XCTAssertGreaterThan(IOSForeignImportTexts.importDone(partly).count, message.count)
    }

    func testViewModelOpensPlanReviewAndTogglesPlans() async throws {
        let viewModel = IOSForeignImportViewModel()
        viewModel.inspect(base64Data: Data(plansCsv.utf8).base64EncodedString())
        for _ in 0..<100 where viewModel.planReview == nil {
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertTrue(viewModel.isShowingPlanReview)
        XCTAssertFalse(viewModel.isShowingReview)
        XCTAssertNil(viewModel.review)
        XCTAssertEqual(viewModel.planReview?.selectedPlanCount, 1)

        viewModel.togglePlan(index: 1)
        XCTAssertEqual(viewModel.planReview?.selectedPlanCount, 2)
        let details = IOSForeignImportTexts.planDetails(try XCTUnwrap(viewModel.planReview?.plans.first))
        XCTAssertTrue(details.contains("8"))

        viewModel.cancel()
        viewModel.reviewDismissed()
        XCTAssertFalse(viewModel.isShowingPlanReview)
        XCTAssertNil(viewModel.planReview)
    }

    func testPlanReviewCanConfirmOnlyWithASelectedPlanAndClosesByOneBinding() async throws {
        let viewModel = IOSForeignImportViewModel()
        XCTAssertFalse(viewModel.canConfirm)
        viewModel.inspect(base64Data: Data(plansCsv.utf8).base64EncodedString())
        for _ in 0..<100 where viewModel.planReview == nil {
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertTrue(viewModel.isShowingAnyReview)
        XCTAssertTrue(viewModel.canConfirm)

        // Deselecting the only selected plan leaves nothing to import.
        viewModel.togglePlan(index: 0)
        XCTAssertEqual(viewModel.planReview?.selectedPlanCount, 0)
        XCTAssertFalse(viewModel.canConfirm)
        XCTAssertTrue(try XCTUnwrap(viewModel.planReview?.rows).isEmpty)
        viewModel.confirmPlanImport()
        XCTAssertFalse(viewModel.isBusy)

        viewModel.togglePlan(index: 1)
        XCTAssertTrue(viewModel.canConfirm)
        XCTAssertEqual(viewModel.planReview?.trainingPlanCount, 1)
        XCTAssertEqual(viewModel.planReview?.metaPlanCount, 0)

        // Swiping the sheet down sets the combined binding to false.
        viewModel.isShowingAnyReview = false
        XCTAssertFalse(viewModel.isShowingPlanReview)
        XCTAssertFalse(viewModel.isShowingReview)
        viewModel.reviewDismissed()
        XCTAssertNil(viewModel.planReview)
        XCTAssertFalse(viewModel.canConfirm)
    }

    func testVoiceOverLabelsNameThePlanAndTheAssignment() async throws {
        let feature = IosForeignImportFeature()
        defer { feature.close() }
        let (_, result, _) = await inspectAny(plansCsv, using: feature)
        let review = try XCTUnwrap(result)

        let plan = try XCTUnwrap(review.plans.first)
        let planLabel = IOSForeignImportTexts.planAccessibilityLabel(plan)
        XCTAssertTrue(planLabel.hasPrefix("Block B, "))
        XCTAssertTrue(planLabel.hasSuffix(IOSForeignImportTexts.planDetails(plan)))

        let row = try XCTUnwrap(review.rows.first { $0.sourceName.hasPrefix("Qxv Planmove") })
        let rowLabel = IOSForeignImportTexts.rowAccessibilityLabel(row, target: row.targetName)
        XCTAssertTrue(rowLabel.hasPrefix(row.sourceName))
        XCTAssertTrue(rowLabel.contains(row.targetName))
        XCTAssertTrue(rowLabel.hasSuffix(String(localized: "Neu")))
        XCTAssertFalse(rowLabel.contains("→"))
    }

    func testViewModelOpensReviewAndCancelClosesIt() async throws {
        let viewModel = IOSForeignImportViewModel()
        viewModel.inspect(base64Data: Data(liftinCsv.utf8).base64EncodedString())
        for _ in 0..<100 where viewModel.review == nil {
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTAssertTrue(viewModel.isShowingReview)
        XCTAssertNotNil(viewModel.review)

        viewModel.cancel()
        viewModel.reviewDismissed()
        XCTAssertFalse(viewModel.isShowingReview)
        XCTAssertNil(viewModel.review)
        XCTAssertNil(viewModel.alert)
    }
}

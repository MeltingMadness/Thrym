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

    private func inspect(
        _ text: String,
        using feature: IosForeignImportFeature
    ) async -> (IosForeignImportReview?, IosForeignImportFailure?) {
        await withCheckedContinuation { continuation in
            feature.inspect(base64Data: Data(text.utf8).base64EncodedString(), assistedNameSuffix: "assisted") { review, failure in
                continuation.resume(returning: (review, failure))
            }
        }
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
        XCTAssertTrue(try XCTUnwrap(rows["Klimmzug hoch (assistiert)"]).isAssisted)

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
        let failures = ["EMPTY_FILE", "FILE_TOO_LARGE", "THRYM_BACKUP", "UNSUPPORTED_FORMAT", "NO_WORKOUTS", "STORE_UNAVAILABLE", "UNREADABLE"]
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
    }

    func testImportMessageMentionsAFailedProgressionCatchUp() {
        let done = IosForeignImportSummary(workoutCount: 2, setCount: 11, createdExerciseCount: 3, progressionRecoveryFailed: false)
        let partly = IosForeignImportSummary(workoutCount: 2, setCount: 11, createdExerciseCount: 3, progressionRecoveryFailed: true)
        let message = IOSForeignImportTexts.importDone(done)
        XCTAssertTrue(message.contains("11"))
        XCTAssertTrue(IOSForeignImportTexts.importDone(partly).hasPrefix(message))
        XCTAssertGreaterThan(IOSForeignImportTexts.importDone(partly).count, message.count)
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

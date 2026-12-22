import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// The training data on a real file system: `TrainingDataVaultTest` in `:shared` covers the rules
/// with files in memory, these tests what Foundation does.
final class TrainingDataFilesTests: XCTestCase {
    private final class CatalogVersion: BuiltInCatalogVersionStore {
        private var version: KotlinInt?
        func readVersion() -> KotlinInt? { version }
        func writeVersion(version: Int32) { self.version = KotlinInt(int: version) }
    }

    private let catalogVersion = CatalogVersion()
    private var folder: URL!
    private var stateFile: URL { folder.appendingPathComponent("training-state.json") }

    override func setUpWithError() throws {
        folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    }

    override func tearDownWithError() throws {
        guard FileManager.default.fileExists(atPath: folder.path) else { return }
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: folder.path)
        try FileManager.default.removeItem(at: folder)
    }

    private func open() -> TrainingDataVault {
        IosTrainingFeatureKt.iosTrainingDataVault(folderPath: folder.path, catalogVersionStore: catalogVersion)
    }

    private func names() throws -> [String] {
        try FileManager.default.contentsOfDirectory(atPath: folder.path).sorted()
    }

    private func exerciseCount(_ vault: TrainingDataVault) -> Int? {
        vault.store?.snapshot().exercises.count
    }

    func testFirstLaunchCreatesTheFolderAndResetSavesACopy() async throws {
        let vault = open()
        XCTAssertNil(vault.problem)
        XCTAssertEqual(try names(), ["training-state.json"])

        try await vault.resetUserData()

        let copy = try XCTUnwrap(vault.copies().first)
        XCTAssertEqual(copy.kind, .beforeChange)
        XCTAssertEqual(try names(), [copy.fileName, "training-state.json"])
        XCTAssertNil(open().problem)
    }

    func testAFolderThatRefusesWritesKeepsTheOldFile() async throws {
        let vault = open()
        try await vault.saveDailyCopy()
        let copy = try XCTUnwrap(vault.copies().first)
        let bytes = try Data(contentsOf: stateFile)
        let before = try names()
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: folder.path)

        await XCTAssertThrowsErrorAsync(try await vault.resetUserData())
        await XCTAssertThrowsErrorAsync(try await vault.restore(fileName: copy.fileName))
        await XCTAssertThrowsErrorAsync(try await vault.saveDailyCopy())

        XCTAssertEqual(try Data(contentsOf: stateFile), bytes)
        XCTAssertEqual(try names(), before)
    }

    func testADamagedFileIsPutAsideBeforeACopyReplacesIt() async throws {
        try await open().saveDailyCopy()
        let truncated = try Data(contentsOf: stateFile).dropLast(100)
        // Neither JSON nor UTF-8 text.
        for damaged in [Data(truncated), Data([0xFF, 0xFE, 0x00, 0xD8])] {
            try damaged.write(to: stateFile)

            let vault = open()

            XCTAssertEqual(vault.problem, .damaged)
            XCTAssertNil(vault.store)
            XCTAssertEqual(try Data(contentsOf: stateFile), damaged)
            let copy = try XCTUnwrap(vault.newestGoodCopy())
            try await vault.restore(fileName: copy.fileName)
            XCTAssertNil(vault.problem)
            XCTAssertNotNil(exerciseCount(vault))
            let aside = try names().filter { $0.hasPrefix("training-state.damaged-") }
                .map { try Data(contentsOf: folder.appendingPathComponent($0)) }
            XCTAssertTrue(aside.contains(damaged))
        }
    }

    func testAFileThatCannotBeOpenedIsNotDamaged() async throws {
        let expected = exerciseCount(open())
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: stateFile.path)

        let vault = open()
        XCTAssertEqual(vault.problem, .unavailable)
        await XCTAssertThrowsErrorAsync(try await vault.resetUserData())

        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: stateFile.path)
        try await vault.reopen()
        XCTAssertNil(vault.problem)
        XCTAssertEqual(exerciseCount(vault), expected)
        XCTAssertEqual(try names(), ["training-state.json"])
    }

    func testOldRestorePointsGetTheirOwnFiles() throws {
        _ = open()
        let state = try String(contentsOf: stateFile, encoding: .utf8)
        let point: [String: Any] = [
            "timestampMillis": 1_790_000_000_000, "sizeBytes": state.utf8.count, "workoutSessionCount": 0,
            "serializedPayload": state,
        ]
        try JSONSerialization.data(withJSONObject: ["backups": [point]])
            .write(to: folder.appendingPathComponent("recovery-backups.json"))

        let vault = open()

        let copy = try XCTUnwrap(vault.copies().first)
        XCTAssertEqual(copy.timestampMillis, 1_790_000_000_000)
        XCTAssertEqual(try names(), [copy.fileName, "training-state.json"])
        XCTAssertEqual(
            try String(contentsOf: folder.appendingPathComponent(copy.fileName), encoding: .utf8),
            state
        )
    }

    /// The one hook after a workout (`IosTrainingStore.onWorkoutFinished`) in the real app store.
    @MainActor
    func testAFinishedWorkoutLeavesADailyCopyThatCanBeRestored() async throws {
        let store = IOSTrainingStore()
        await store.reload()
        if let active = store.data?.activeSession {
            _ = await store.command("workout.cancel", fields: ["sessionId": active.id])
        }
        let started = await store.startWorkout(name: "Tageskopie")
        XCTAssertTrue(started, store.errorMessage ?? "")
        let id = try XCTUnwrap(store.data?.activeSession?.id)
        let exercise = try XCTUnwrap(store.data?.exercises.first)
        let added = await store.saveSet(ILWorkoutSet(
            sessionId: id, exerciseId: exercise.id, setNumber: 1, reps: 8, weightKg: 50, setType: "NORMAL",
            completedAt: Int64(Date().timeIntervalSince1970 * 1_000)
        ))
        XCTAssertTrue(added, store.errorMessage ?? "")
        let settings = IosSettingsFeature()
        defer { settings.close() }

        let finished = await store.finishWorkout(sessionID: id)
        XCTAssertTrue(finished, store.errorMessage ?? "")

        let count = try XCTUnwrap(store.data?.workoutSessions.count)
        var daily: IosSafetyCopy?
        for _ in 0..<100 where daily == nil {
            daily = settings.safetyCopies()?.first { $0.kind == "DAILY" && Int($0.workoutCount) == count }
            try await Task.sleep(for: .milliseconds(50))
        }
        let copy = try XCTUnwrap(daily, "No daily copy of \(count) workouts")

        let deleted = await store.command("workout.delete", fields: ["sessionId": id])
        XCTAssertTrue(deleted, store.errorMessage ?? "")
        await store.restore(copy)

        XCTAssertNil(store.errorMessage)
        XCTAssertNotNil(store.data?.workoutSessions.first { $0.id == id })
    }
}

private func XCTAssertThrowsErrorAsync(
    _ expression: @autoclosure () async throws -> Void,
    file: StaticString = #filePath,
    line: UInt = #line
) async {
    do {
        try await expression()
        XCTFail("No error", file: file, line: line)
    } catch {}
}

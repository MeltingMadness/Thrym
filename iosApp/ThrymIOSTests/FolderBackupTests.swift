import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// The order of writing, checking and tidying up, with a folder that fails on command.
final class FolderBackupWriterTests: XCTestCase {
    private let tag = "abc123"
    private let now: Int64 = 1_797_962_100_000 // 2026-12-22 17:55:00 UTC
    private let content = Data("{\"workouts\":3}".utf8)

    private func name(_ millis: Int64, tag: String? = nil) -> String {
        FolderBackupPolicy.shared.fileName(deviceTag: tag ?? self.tag, timestampMillis: millis)
    }

    /// Twelve own backups of one month, so two have to go, and files of others.
    private func filledFolder() -> UnreliableFolder {
        var files = ["notes.txt": Data("x".utf8), name(1_000_000, tag: "zzzzzz"): Data("other device".utf8)]
        for day in 1...12 { files[name(now - Int64(day) * 86_400_000)] = Data("old \(day)".utf8) }
        return UnreliableFolder(files)
    }

    func testOldBackupsGoOnlyAfterTheNewOneWasReadBack() throws {
        let folder = filledFolder()
        let writer = IOSFolderBackupWriter(files: folder, deviceTag: tag)

        let written = try writer.write(content, at: now)

        XCTAssertEqual(written, name(now))
        XCTAssertEqual(folder.calls, ["names", "create \(written)", "read \(written)"])
        XCTAssertEqual(folder.files.count, 15)

        writer.deleteExpired(justWritten: written)

        XCTAssertEqual(folder.files.count, 12)
        XCTAssertEqual(folder.files[written], content)
        XCTAssertNotNil(folder.files["notes.txt"])
        XCTAssertNotNil(folder.files[name(1_000_000, tag: "zzzzzz")])
        XCTAssertNil(folder.files[name(now - 12 * 86_400_000)])
    }

    func testAFailureLeavesTheFolderAsItWas() {
        let diskFull = CocoaError(.fileWriteOutOfSpace)
        let cases: [(UnreliableFolder.Fault, IOSFolderBackupFailure)] = [
            (.namesFail(CocoaError(.fileNoSuchFile)), .folderMissing),
            (.createFails(CocoaError(.fileWriteNoPermission)), .noAccess),
            (.createStopsHalfway(diskFull), .diskFull),
            (.createLosesTheEnd, .damaged),
            (.createLeavesNothing, .folderMissing),
            (.readFails(CocoaError(.fileReadUnknown)), .other),
        ]
        for (fault, expected) in cases {
            let folder = filledFolder()
            let before = folder.files
            folder.fault = fault

            XCTAssertThrowsError(
                try IOSFolderBackupWriter(files: folder, deviceTag: tag).write(content, at: now), "\(fault)"
            ) { XCTAssertEqual(IOSFolderBackupFailure($0), expected, "\(fault)") }

            XCTAssertEqual(folder.files, before, "\(fault)")
        }
    }

    func testASecondBackupInTheSameSecondReplacesNothing() throws {
        let folder = UnreliableFolder([name(now): Data("first".utf8)])

        let written = try IOSFolderBackupWriter(files: folder, deviceTag: tag).write(content, at: now + 1)

        XCTAssertEqual(written, name(now + 1_000))
        XCTAssertEqual(folder.files[name(now)], Data("first".utf8))
    }

    func testOldBackupsThatCannotBeDeletedStay() throws {
        let folder = filledFolder()
        folder.fault = .deleteFails
        let writer = IOSFolderBackupWriter(files: folder, deviceTag: tag)

        let written = try writer.write(content, at: now)
        writer.deleteExpired(justWritten: written)

        XCTAssertEqual(folder.files.count, 15)
    }

    func testTheCauseCountsWhenAProviderWrapsIt() {
        let quota = NSError(domain: NSFileProviderErrorDomain, code: -1003)
        let wrapped = NSError(domain: NSCocoaErrorDomain, code: 512, userInfo: [NSUnderlyingErrorKey: quota])
        XCTAssertEqual(IOSFolderBackupFailure(wrapped), .diskFull)
        XCTAssertEqual(IOSFolderBackupFailure(NSError(domain: NSPOSIXErrorDomain, code: Int(ENOSPC))), .diskFull)
        XCTAssertEqual(IOSFolderBackupFailure(NSError(domain: "x", code: 1)), .other)
    }
}

/// The whole way with real folders: bookmark, coordination, state.
@MainActor
final class FolderBackupTests: XCTestCase {
    private var root: URL!
    private var folder: URL!
    private var defaults: UserDefaults!
    private var suite: String!
    private let source = FakeSource()

    override func setUp() async throws {
        root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        folder = root.appending(path: "Backups")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        suite = UUID().uuidString
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() async throws {
        defaults.removePersistentDomain(forName: suite)
        try? FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: folder.path)
        try? FileManager.default.removeItem(at: root)
    }

    private func makeBackup(
        timeLimit: Duration = .seconds(20),
        openFolder: @escaping @Sendable (URL) -> IOSBackupFolderFiles = { IOSCoordinatedBackupFolder(folder: $0) }
    ) -> IOSFolderBackup {
        IOSFolderBackup(
            defaults: defaults, directory: root.appending(path: "App"), source: source.source,
            timeLimit: timeLimit, openFolder: openFolder
        )
    }

    private func names() throws -> [String] {
        try FileManager.default.contentsOfDirectory(atPath: folder.path).sorted()
    }

    private func waitForTheRun(_ backup: IOSFolderBackup, file: StaticString = #filePath, line: UInt = #line) async throws {
        for _ in 0..<500 where backup.isRunning { try await Task.sleep(for: .milliseconds(10)) }
        XCTAssertFalse(backup.isRunning, "The run does not end", file: file, line: line)
    }

    func testChoosingAFolderWritesACheckedBackupAtOnce() async throws {
        let backup = makeBackup()

        try await backup.choose(folder)
        try await waitForTheRun(backup)

        let name = try XCTUnwrap(names().first)
        let tag = try XCTUnwrap(backup.state.folder?.deviceTag)
        XCTAssertNotNil(FolderBackupPolicy.shared.timestampOf(fileName: name, deviceTag: tag))
        XCTAssertEqual(try names().count, 1)
        XCTAssertEqual(try Data(contentsOf: folder.appending(path: name)), source.content)
        XCTAssertEqual(backup.state.folder?.name, "Backups")
        XCTAssertNotNil(backup.lastSuccess)
        XCTAssertNil(backup.failure)
        XCTAssertFalse(backup.state.isPending)
    }

    func testWithoutAWorkoutNothingIsWritten() async throws {
        source.newestEnd = nil
        let backup = makeBackup()

        try await backup.choose(folder)
        backup.backUp()
        backup.catchUp()

        XCTAssertFalse(backup.isRunning)
        XCTAssertEqual(try names(), [])
        XCTAssertNil(backup.lastSuccess)
        XCTAssertNil(backup.failure)
    }

    func testAReadOnlyFolderIsAVisibleFailureUntilTheNextSuccess() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let before = try names()
        let success = backup.lastSuccess
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: folder.path)

        backup.backUp()
        try await waitForTheRun(backup)

        XCTAssertEqual(backup.failure, .noAccess)
        XCTAssertEqual(backup.lastSuccess, success, "Only a checked backup may count as a success")
        XCTAssertEqual(try names(), before)
        XCTAssertEqual(makeBackup().failure, .noAccess, "It has to survive a restart")

        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: folder.path)
        let restarted = makeBackup()
        restarted.catchUp()
        try await waitForTheRun(restarted)

        XCTAssertNil(restarted.failure)
        XCTAssertEqual(try names().count, 2)
    }

    func testADeletedFolderIsNotCreatedAgain() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        try FileManager.default.removeItem(at: folder)

        backup.backUp()
        try await waitForTheRun(backup)

        XCTAssertEqual(backup.failure, .folderMissing)
        XCTAssertFalse(FileManager.default.fileExists(atPath: folder.path))
    }

    func testAFolderInTheTrashCountsAsGone() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let trash = root.appending(path: ".Trash")
        try FileManager.default.createDirectory(at: trash, withIntermediateDirectories: true)
        let trashed = trash.appending(path: "Backups")
        try FileManager.default.moveItem(at: folder, to: trashed)

        backup.backUp()
        try await waitForTheRun(backup)

        XCTAssertEqual(backup.failure, .folderMissing)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: trashed.path).count, 1)
    }

    func testARenamedFolderIsFollowed() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let renamed = root.appending(path: "Training")
        try FileManager.default.moveItem(at: folder, to: renamed)

        backup.backUp()
        try await waitForTheRun(backup)

        XCTAssertNil(backup.failure)
        XCTAssertEqual(backup.state.folder?.name, "Training")
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: renamed.path).count, 2)
    }

    /// iCloud Drive lists a file that is not on the device as ".name.icloud".
    func testOldBackupsThatAreNotDownloadedCountAndGo() async throws {
        source.newestEnd = nil
        let backup = makeBackup()
        try await backup.choose(folder)
        let tag = try XCTUnwrap(backup.state.folder?.deviceTag)
        let now = Int64(Date().timeIntervalSince1970 * 1_000)
        // All in one month, so that only the newest ten stay.
        let old = (1...12).map { FolderBackupPolicy.shared.fileName(deviceTag: tag, timestampMillis: 1_700_000_000_000 + Int64($0) * 60_000) }
        for name in old { try Data().write(to: folder.appending(path: ".\(name).icloud")) }
        try Data("x".utf8).write(to: folder.appending(path: ".foreign.icloud"))
        source.newestEnd = now

        backup.backUp()
        try await waitForTheRun(backup)

        let left = try names()
        XCTAssertEqual(left.count, 11)
        XCTAssertTrue(left.contains(".foreign.icloud"))
        for name in old.prefix(3) { XCTAssertFalse(left.contains(".\(name).icloud"), name) }
        XCTAssertTrue(left.contains(".\(old[3]).icloud"))
    }

    func testAFolderThatNeverAnswersIsGivenUp() async throws {
        let blocked = BlockedFolder()
        let backup = makeBackup(timeLimit: .milliseconds(200), openFolder: { _ in blocked })

        try await backup.choose(folder)
        XCTAssertTrue(backup.isRunning)
        try await waitForTheRun(backup)

        XCTAssertEqual(backup.failure, .notResponding)
        XCTAssertNil(backup.lastSuccess)
        XCTAssertTrue(backup.state.isPending)

        // The answer comes at last: it writes nothing any more and changes no state.
        blocked.answer.signal()
        try await Task.sleep(for: .milliseconds(200))
        // On a slow machine the time is up before the folder was asked; then there is nothing to cancel.
        XCTAssertTrue(blocked.isCancelled || !blocked.isWaiting)
        XCTAssertEqual(blocked.created, 0)
        XCTAssertEqual(backup.failure, .notResponding)
    }

    func testARunGivenUpBeforeItOpensTheFolderWritesNothing() async throws {
        source.exportSeconds = 0.5
        let blocked = BlockedFolder()
        blocked.answer.signal()
        let backup = makeBackup(timeLimit: .milliseconds(50), openFolder: { _ in blocked })

        try await backup.choose(folder)
        try await waitForTheRun(backup)
        try await Task.sleep(for: .milliseconds(700))

        XCTAssertEqual(blocked.created, 0)
        XCTAssertEqual(backup.failure, .notResponding)
        XCTAssertTrue(backup.state.isPending)
    }

    func testARunThatRunsOutOfBackgroundTimeIsMadeUpFor() async throws {
        let blocked = BlockedFolder()
        let backup = makeBackup(openFolder: { _ in blocked })
        try await backup.choose(folder)
        for _ in 0..<500 where !blocked.isWaiting { try await Task.sleep(for: .milliseconds(10)) }

        backup.backgroundTimeEnded()

        XCTAssertTrue(blocked.isCancelled)
        XCTAssertFalse(backup.isRunning)
        XCTAssertNil(backup.failure)
        XCTAssertNil(backup.lastSuccess)
        blocked.answer.signal()
        let reopened = makeBackup()
        reopened.catchUp()
        try await waitForTheRun(reopened)
        XCTAssertNotNil(reopened.lastSuccess)
        XCTAssertEqual(try names().count, 1)
        XCTAssertEqual(blocked.created, 0)
    }

    func testAnImportWhileTidyingUpIsNotForgottenWhenTheTimeEnds() async throws {
        let blocked = BlockedFolder(blocksOnlyTidyingUp: true)
        let backup = makeBackup(openFolder: { _ in blocked })
        try await backup.choose(folder)
        for _ in 0..<500 where !blocked.isWaiting { try await Task.sleep(for: .milliseconds(10)) }
        backup.backUp()

        backup.backgroundTimeEnded()

        XCTAssertFalse(backup.isRunning)
        XCTAssertNotNil(backup.lastSuccess)
        XCTAssertTrue(backup.state.isPending)
        blocked.answer.signal()
    }

    func testDataThatChangeDuringARunGetTheirOwnBackup() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        XCTAssertTrue(backup.isRunning)
        source.content = Data("newer".utf8)

        backup.backUp()
        backup.backUp()
        try await waitForTheRun(backup)

        let contents = try names().map { try Data(contentsOf: folder.appending(path: $0)) }
        XCTAssertEqual(contents.count, 2)
        XCTAssertEqual(contents.last, Data("newer".utf8))
        XCTAssertFalse(backup.state.isPending)
    }

    func testTheAppCatchesUpOnlyWhatIsMissing() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)

        backup.catchUp()
        XCTAssertFalse(backup.isRunning)

        source.newestEnd = try XCTUnwrap(backup.state.lastSuccessMillis) + 1
        let restarted = makeBackup()
        restarted.catchUp()
        XCTAssertTrue(restarted.isRunning)
        try await waitForTheRun(restarted)
    }

    func testEveryChoiceGetsANewTagAndTurningOffDeletesNothing() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let firstTag = backup.state.folder?.deviceTag
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        XCTAssertNotEqual(backup.state.folder?.deviceTag, firstTag)
        let before = try names()
        XCTAssertEqual(before.count, 2)

        backup.turnOff()
        backup.backUp()
        backup.catchUp()

        XCTAssertFalse(backup.isRunning)
        XCTAssertEqual(try names(), before)
        XCTAssertNil(makeBackup().state.folder)
        XCTAssertTrue(makeBackup().state.isHintAnswered)
    }

    /// A workout can end, or the app can come back, while the new folder is being taken over.
    func testARunThatStartsDuringTheChoiceWritesNothingIntoTheNewFolder() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let oldTag = try XCTUnwrap(backup.state.folder?.deviceTag)
        let next = try makeNextFolder()
        // Slow enough to look for its folder only after the choice.
        source.exportSeconds = 0.3

        let choice = Task { try await backup.choose(next) }
        await Task.yield()
        backup.backUp()
        try await choice.value
        try await waitForTheRun(backup)
        try await Task.sleep(for: .milliseconds(400))

        let written = try FileManager.default.contentsOfDirectory(atPath: next.path)
        XCTAssertEqual(written.filter { $0.contains(oldTag) }, [])
        XCTAssertEqual(written.count, 1)
    }

    /// "Zuletzt gesichert" must not show a success of the old folder for a new one that fails.
    func testASuccessInTheOldFolderDoesNotCountForTheNewOne() async throws {
        let backup = makeBackup(openFolder: { url in
            if url.lastPathComponent == "Backups" { Thread.sleep(forTimeInterval: 0.3) }
            return IOSCoordinatedBackupFolder(folder: url)
        })
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let next = try makeNextFolder()
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: next.path)

        let choice = Task { try await backup.choose(next) }
        await Task.yield()
        backup.backUp()
        try await choice.value
        try await waitForTheRun(backup)

        XCTAssertEqual(backup.state.folder?.name, "Next")
        XCTAssertEqual(backup.failure, .noAccess)
        XCTAssertNil(backup.lastSuccess)
    }

    private func makeNextFolder() throws -> URL {
        let next = root.appending(path: "Next")
        try FileManager.default.createDirectory(at: next, withIntermediateDirectories: true)
        return next
    }

    func testNotNowIsRememberedWithoutTurningAnythingOn() {
        makeBackup().answerHint()

        XCTAssertTrue(makeBackup().state.isHintAnswered)
        XCTAssertNil(makeBackup().state.folder)
    }

    /// The bookmark is no part of a device backup, the settings are.
    func testOnANewDeviceTheFolderHasToBePickedAgain() async throws {
        let backup = makeBackup()
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let tag = try XCTUnwrap(backup.state.folder?.deviceTag)
        var bookmark = root.appending(path: "App/\(tag).bookmark")
        bookmark.removeAllCachedResourceValues()
        XCTAssertEqual(try bookmark.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup, true)
        try FileManager.default.removeItem(at: bookmark)

        let moved = makeBackup()
        moved.catchUp()

        XCTAssertEqual(moved.failure, .noAccess)
        XCTAssertEqual(moved.state.folder?.name, "Backups")
    }

    /// `IosTrainingStore.onWorkoutFinished` up to a file that "Backup importieren" accepts.
    func testAFinishedWorkoutEndsUpInTheFolder() async throws {
        let backup = IOSFolderBackup(defaults: defaults, directory: root.appending(path: "App"), source: .trainingData)
        var isRead = false
        IOSFolderBackup.start {
            isRead = true
            return backup
        }
        defer { IOSFolderBackup.start() }
        XCTAssertFalse(isRead, "Before the first unlock the settings would seem empty")
        let store = IOSTrainingStore()
        await store.reload()
        if let active = store.data?.activeSession {
            _ = await store.command("workout.cancel", fields: ["sessionId": active.id])
        }
        try await backup.choose(folder)
        try await waitForTheRun(backup)
        let before = Set(try names())
        let started = await store.startWorkout(name: "Ordner-Sicherung")
        XCTAssertTrue(started, store.errorMessage ?? "")
        let id = try XCTUnwrap(store.data?.activeSession?.id)
        _ = await store.saveSet(ILWorkoutSet(
            sessionId: id, exerciseId: try XCTUnwrap(store.data?.exercises.first).id, setNumber: 1, reps: 8,
            weightKg: 50, setType: "NORMAL", completedAt: Int64(Date().timeIntervalSince1970 * 1_000)
        ))

        let finished = await store.finishWorkout(sessionID: id)
        XCTAssertTrue(finished, store.errorMessage ?? "")

        var new: String?
        for _ in 0..<200 where new == nil || backup.isRunning {
            new = try names().first { !before.contains($0) && $0.hasPrefix("thrym-auto-") }
            try await Task.sleep(for: .milliseconds(20))
        }
        let data = try Data(contentsOf: folder.appending(path: XCTUnwrap(new, "No backup in the folder")))
        let settings = IosSettingsFeature()
        defer { settings.close() }
        let sessions: Int32? = await withCheckedContinuation { continuation in
            settings.inspectBackup(base64Data: data.base64EncodedString()) { preview, _ in
                continuation.resume(returning: preview?.workoutSessionCount)
            }
        }
        XCTAssertEqual(sessions.map(Int.init), store.data?.workoutSessions.count)
        XCTAssertNil(backup.failure)
        let deleted = await store.command("workout.delete", fields: ["id": id])
        XCTAssertTrue(deleted, store.errorMessage ?? "")
    }

    func testARecentAutomaticBackupSatisfiesTheReminder() async throws {
        let settings = IosSettingsFeature()
        defer { settings.close() }
        let state = settings.currentState()
        if state.lastSuccessfulExportEpochMillis != nil { throw XCTSkip("This simulator has an export") }
        settings.updateBackupReminderEnabled(enabled: true)
        defer { settings.updateBackupReminderEnabled(enabled: state.backupReminderEnabled) }
        for _ in 0..<100 where !settings.currentState().backupReminderEnabled {
            try await Task.sleep(for: .milliseconds(10))
        }
        let now = Int64(Date().timeIntervalSince1970 * 1_000)
        let day: Int64 = 86_400_000

        XCTAssertTrue(settings.backupReminderDue(lastFolderBackupEpochMillis: nil))
        XCTAssertFalse(settings.backupReminderDue(lastFolderBackupEpochMillis: KotlinLong(longLong: now - 6 * day)))
        XCTAssertTrue(settings.backupReminderDue(lastFolderBackupEpochMillis: KotlinLong(longLong: now - 8 * day)))
    }
}

private final class UnreliableFolder: IOSBackupFolderFiles {
    enum Fault {
        case namesFail(Error), createFails(Error), createStopsHalfway(Error), createLosesTheEnd
        case createLeavesNothing, readFails(Error), deleteFails
    }

    var files: [String: Data]
    var fault: Fault?
    private(set) var calls: [String] = []

    init(_ files: [String: Data]) { self.files = files }

    func names() throws -> [String] {
        calls.append("names")
        if case .namesFail(let error) = fault { throw error }
        return Array(files.keys)
    }

    func create(_ name: String, content: Data) throws {
        calls.append("create \(name)")
        switch fault {
        case .createFails(let error): throw error
        case .createStopsHalfway(let error):
            files[name] = content.prefix(content.count / 2)
            throw error
        case .createLosesTheEnd: files[name] = content.dropLast()
        case .createLeavesNothing: break
        default: files[name] = content
        }
    }

    func read(_ name: String) throws -> Data {
        calls.append("read \(name)")
        if case .readFails(let error) = fault { throw error }
        guard let data = files[name] else { throw CocoaError(.fileReadNoSuchFile) }
        return data
    }

    func delete(_ name: String) throws {
        calls.append("delete \(name)")
        if case .deleteFails = fault { throw CocoaError(.fileWriteNoPermission) }
        files[name] = nil
    }

    func cancel() {}
}

/// Hangs like a provider that does not answer, also after `cancel`: in its first call, or only
/// once the new backup is written and read back.
private final class BlockedFolder: IOSBackupFolderFiles, @unchecked Sendable {
    let answer = DispatchSemaphore(value: 0)
    private let blocksOnlyTidyingUp: Bool
    private(set) var isWaiting = false
    private(set) var isCancelled = false
    private(set) var created = 0
    private var content = Data()

    init(blocksOnlyTidyingUp: Bool = false) { self.blocksOnlyTidyingUp = blocksOnlyTidyingUp }

    func names() throws -> [String] {
        if blocksOnlyTidyingUp, created == 0 { return [] }
        isWaiting = true
        answer.wait()
        if isCancelled { throw CocoaError(.userCancelled) }
        return []
    }

    func create(_ name: String, content: Data) throws {
        created += 1
        self.content = content
    }

    func read(_ name: String) throws -> Data { content }
    func delete(_ name: String) throws {}
    func cancel() { isCancelled = true }
}

private final class FakeSource: @unchecked Sendable {
    var newestEnd: Int64? = 1_000
    var content = Data("backup".utf8)
    var exportSeconds = 0.0

    var source: IOSFolderBackup.Source {
        .init(newestWorkoutEndMillis: { self.newestEnd }, backup: {
            Thread.sleep(forTimeInterval: self.exportSeconds)
            return self.newestEnd == nil ? nil : self.content
        })
    }
}

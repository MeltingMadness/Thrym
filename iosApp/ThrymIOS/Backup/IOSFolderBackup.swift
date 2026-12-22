import Foundation
import Observation
import Shared
import UIKit

/// The automatic backup into a folder the user picked once.
///
/// Every backup is a new file that is read back before old ones go (`IOSFolderBackupWriter`). It is
/// written after each finished workout, import and restored copy, right after the folder was picked, and when the
/// app opens if something is not in the folder yet. Nothing here can fail a workout or an import.
@MainActor
@Observable
final class IOSFolderBackup {
    static let shared = IOSFolderBackup(
        defaults: .standard,
        directory: URL.applicationSupportDirectory.appending(path: "FolderBackup", directoryHint: .isDirectory),
        source: .trainingData
    )

    /// State of this device like the settings, not part of a backup.
    struct State: Codable, Equatable {
        struct Folder: Codable, Equatable {
            var name: String
            /// New for every choice, so that two devices never delete each other's files.
            let deviceTag: String
        }

        var folder: Folder?
        /// When the data of the newest backup that was read back were taken from the store.
        var lastSuccessMillis: Int64?
        /// An `IOSFolderBackupFailure`, gone after the next success.
        var failure: String?
        /// Data that should be in the folder did not get there yet.
        var isPending = false
        /// The hint on the dashboard had its answer.
        var isHintAnswered = false
    }

    /// The training data. Both are called away from the main thread too.
    struct Source: Sendable {
        let newestWorkoutEndMillis: @Sendable () -> Int64?
        /// The same bytes as "Backup exportieren"; `nil` if there is no finished workout.
        let backup: @Sendable () throws -> Data?

        static let trainingData = Source(
            newestWorkoutEndMillis: { IosFolderBackupSource.shared.newestWorkoutEndMillis()?.int64Value },
            backup: { try IosFolderBackupSource.shared.backupJson().map { Data($0.utf8) } }
        )
    }

    static let stateKey = "thrym.folderBackup"

    private(set) var state: State {
        didSet {
            guard state != oldValue, let data = try? JSONEncoder().encode(state) else { return }
            defaults.set(data, forKey: Self.stateKey)
        }
    }

    var lastSuccess: Date? {
        state.lastSuccessMillis.map { Date(timeIntervalSince1970: TimeInterval($0) / 1_000) }
    }

    var failure: IOSFolderBackupFailure? {
        state.failure.map { IOSFolderBackupFailure(rawValue: $0) ?? .other }
    }

    var isRunning: Bool { run != nil }

    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let directory: URL
    @ObservationIgnored private let source: Source
    @ObservationIgnored private let timeLimit: Duration
    @ObservationIgnored private let openFolder: @Sendable (URL) -> IOSBackupFolderFiles
    @ObservationIgnored private var run: IOSFolderBackupRun?
    @ObservationIgnored private var limit: Task<Void, Never>?
    @ObservationIgnored private var backgroundTask = UIBackgroundTaskIdentifier.invalid
    @ObservationIgnored private var isDueAgain = false

    /// In the background iOS grants about 30 seconds; `timeLimit` stays below that.
    init(
        defaults: UserDefaults,
        directory: URL,
        source: Source,
        timeLimit: Duration = .seconds(20),
        openFolder: @escaping @Sendable (URL) -> IOSBackupFolderFiles = { IOSCoordinatedBackupFolder(folder: $0) }
    ) {
        self.defaults = defaults
        self.source = source
        self.timeLimit = timeLimit
        self.openFolder = openFolder
        self.directory = directory
        state = defaults.data(forKey: Self.stateKey)
            .flatMap { try? JSONDecoder().decode(State.self, from: $0) } ?? State()
    }

    /// Called in `ThrymApp.init`, which iOS may run ahead of time after a restart, before the first
    /// unlock. The settings cannot be read then and the folder would look as if it was never
    /// chosen, so `shared` is only created when it is needed.
    static func start(_ backup: @escaping @MainActor @Sendable () -> IOSFolderBackup = { shared }) {
        IosFolderBackupSource.shared.watch {
            Task { @MainActor in backup().backUp() }
        }
    }

    /// Throws if the access cannot be kept; then everything stays as it was.
    func choose(_ folder: URL) async throws {
        let deviceTag = Self.newDeviceTag()
        let bookmark = bookmark(of: deviceTag)
        let name = try await Task.detached { try bookmark.save(folder) }.value
        // Only now: a run for the old folder may have started in the meantime.
        let previous = state.folder
        abandonRun()
        state = State(folder: .init(name: name, deviceTag: deviceTag), isHintAnswered: true)
        if let previous { self.bookmark(of: previous.deviceTag).delete() }
        backUp()
    }

    /// Deletes nothing in the folder.
    func turnOff() {
        abandonRun()
        if let folder = state.folder { bookmark(of: folder.deviceTag).delete() }
        state = State(isHintAnswered: true)
    }

    func answerHint() {
        state.isHintAnswered = true
    }

    /// The data changed. Without a folder or a finished workout there is nothing to do.
    func backUp() {
        guard state.folder != nil, source.newestWorkoutEndMillis() != nil else { return }
        state.isPending = true
        if run == nil { startRun() } else { isDueAgain = true }
    }

    /// When the app opens: saves what is not in the folder yet.
    func catchUp() {
        guard let folder = state.folder, run == nil else { return }
        guard bookmark(of: folder.deviceTag).exists else {
            // The device is a new one that was set up from a backup of the old one.
            state.failure = IOSFolderBackupFailure.noAccess.rawValue
            return
        }
        let isDue = FolderBackupPolicy.shared.isCatchUpDue(
            lastSuccessMillis: (state.isPending ? nil : state.lastSuccessMillis).map { KotlinLong(longLong: $0) },
            newestWorkoutEndMillis: source.newestWorkoutEndMillis().map { KotlinLong(longLong: $0) },
            nowMillis: Int64(Date().timeIntervalSince1970 * 1_000)
        )
        if isDue { backUp() }
    }

    private func startRun() {
        guard let folder = state.folder else { return }
        let run = IOSFolderBackupRun(
            bookmark: bookmark(of: folder.deviceTag), deviceTag: folder.deviceTag, source: source, openFolder: openFolder
        )
        self.run = run
        // The user may leave the app right after the workout.
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "FolderBackup") { [weak self] in
            MainActor.assumeIsolated { self?.backgroundTimeEnded() }
        }
        limit = Task { [weak self, timeLimit] in
            try? await Task.sleep(for: timeLimit)
            if !Task.isCancelled { self?.end(run, failure: .notResponding) }
        }
        // Its own thread: a folder that never answers must not hold up anything else.
        DispatchQueue.global(qos: .utility).async { [weak self] in
            let failure: IOSFolderBackupFailure?
            do {
                try run.perform()
                failure = nil
            } catch {
                failure = IOSFolderBackupFailure(error)
            }
            Task { @MainActor in self?.end(run, failure: failure) }
        }
    }

    /// Not a failure of the folder: `isPending` stays, and the app tries again when it opens.
    func backgroundTimeEnded() {
        guard let run else { return }
        end(run, failure: nil, goesOn: false)
    }

    /// The result of a run counts once, whether it finished or was given up on.
    private func end(_ ended: IOSFolderBackupRun, failure: IOSFolderBackupFailure?, goesOn: Bool = true) {
        guard run === ended else { return }
        let isDueAgain = isDueAgain
        abandonRun()
        if let written = ended.written {
            state.lastSuccessMillis = written.millis
            state.folder?.name = written.folderName
            state.failure = nil
            state.isPending = isDueAgain
        } else if let failure {
            state.failure = failure.rawValue
        }
        if isDueAgain, goesOn { startRun() }
    }

    /// The thread of a run that still waits only removes its unfinished file afterwards.
    private func abandonRun() {
        run?.cancel()
        run = nil
        isDueAgain = false
        limit?.cancel()
        limit = nil
        if backgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(backgroundTask)
            backgroundTask = .invalid
        }
    }

    /// One file for each choice: a run that still hangs in an old folder can neither use the
    /// access to the new one nor overwrite it.
    private func bookmark(of deviceTag: String) -> IOSFolderBookmark {
        IOSFolderBookmark(file: directory.appending(path: "\(deviceTag).bookmark"))
    }

    private static func newDeviceTag() -> String {
        let characters = Array("0123456789abcdefghijklmnopqrstuvwxyz")
        return String((0..<6).map { _ in characters.randomElement()! })
    }
}

/// One attempt, on its own thread.
private final class IOSFolderBackupRun: @unchecked Sendable {
    struct Written {
        let millis: Int64
        let folderName: String
    }

    private let bookmark: IOSFolderBookmark
    private let deviceTag: String
    private let source: IOSFolderBackup.Source
    private let openFolder: @Sendable (URL) -> IOSBackupFolderFiles
    private let lock = NSLock()
    private var files: IOSBackupFolderFiles?
    private var isCancelled = false
    private var verified: Written?

    init(
        bookmark: IOSFolderBookmark, deviceTag: String, source: IOSFolderBackup.Source,
        openFolder: @escaping @Sendable (URL) -> IOSBackupFolderFiles
    ) {
        self.bookmark = bookmark
        self.deviceTag = deviceTag
        self.source = source
        self.openFolder = openFolder
    }

    /// Set as soon as the new file was read back, also if tidying up still takes its time.
    var written: Written? { lock.withLock { verified } }

    func cancel() {
        lock.withLock {
            isCancelled = true
            files?.cancel()
        }
    }

    func perform() throws {
        // Before the export: a workout that ends meanwhile is newer than this backup.
        let millis = Int64(Date().timeIntervalSince1970 * 1_000)
        guard let content = try source.backup() else { return }
        try bookmark.withFolder { folder in
            let files = openFolder(folder)
            try lock.withLock {
                if isCancelled { throw CocoaError(.userCancelled) }
                self.files = files
            }
            let writer = IOSFolderBackupWriter(files: files, deviceTag: deviceTag)
            let name = try writer.write(content, at: millis)
            lock.withLock { verified = Written(millis: millis, folderName: IOSFolderBookmark.name(of: folder)) }
            writer.deleteExpired(justWritten: name)
        }
    }
}

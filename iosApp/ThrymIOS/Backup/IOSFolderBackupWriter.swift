import FileProvider
import Foundation
import Shared

/// Why the last automatic backup failed. The raw values are stored.
enum IOSFolderBackupFailure: String, Error {
    case folderMissing
    case noAccess
    case diskFull
    case notResponding
    /// Reading back gave something else than what was written.
    case damaged
    case other

    init(_ error: Error) {
        if let failure = error as? IOSFolderBackupFailure {
            self = failure
            return
        }
        // File providers wrap the cause, so the most specific error of the chain counts.
        self = sequence(first: error as NSError) { $0.userInfo[NSUnderlyingErrorKey] as? NSError }
            .lazy.compactMap(Self.known).first ?? .other
    }

    private static func known(_ error: NSError) -> IOSFolderBackupFailure? {
        switch (error.domain, error.code) {
        case (NSCocoaErrorDomain, NSFileNoSuchFileError), (NSCocoaErrorDomain, NSFileReadNoSuchFileError),
             (NSPOSIXErrorDomain, Int(ENOENT)):
            .folderMissing
        case (NSCocoaErrorDomain, NSFileReadNoPermissionError), (NSCocoaErrorDomain, NSFileWriteNoPermissionError),
             (NSCocoaErrorDomain, NSFileWriteVolumeReadOnlyError),
             (NSPOSIXErrorDomain, Int(EACCES)), (NSPOSIXErrorDomain, Int(EPERM)), (NSPOSIXErrorDomain, Int(EROFS)),
             (NSFileProviderErrorDomain, NSFileProviderError.notAuthenticated.rawValue):
            .noAccess
        case (NSCocoaErrorDomain, NSFileWriteOutOfSpaceError),
             (NSPOSIXErrorDomain, Int(ENOSPC)), (NSPOSIXErrorDomain, Int(EDQUOT)),
             (NSFileProviderErrorDomain, NSFileProviderError.insufficientQuota.rawValue):
            .diskFull
        // Only a time limit cancels the coordination of a run that still counts.
        case (NSCocoaErrorDomain, NSUserCancelledError), (NSPOSIXErrorDomain, Int(ETIMEDOUT)),
             (NSFileProviderErrorDomain, NSFileProviderError.serverUnreachable.rawValue):
            .notResponding
        default:
            nil
        }
    }
}

/// The files in the backup folder, by name. The calls may block for as long as the app that
/// provides the folder likes, so never on the main thread.
protocol IOSBackupFolderFiles: AnyObject {
    func names() throws -> [String]
    /// Creates the file as a whole or not at all.
    func create(_ name: String, content: Data) throws
    func read(_ name: String) throws -> Data
    func delete(_ name: String) throws
    /// Ends a waiting call and refuses new ones, except for deleting. Called from any thread.
    func cancel()
}

/// Writes one backup and tidies up afterwards; names and rotation are `FolderBackupPolicy`.
struct IOSFolderBackupWriter {
    let files: IOSBackupFolderFiles
    let deviceTag: String

    /// Returns the name of the new file only after it was read back completely and unchanged.
    /// If anything fails, the folder is as before.
    func write(_ content: Data, at millis: Int64) throws -> String {
        let taken = Set(try files.names())
        var name = FolderBackupPolicy.shared.fileName(deviceTag: deviceTag, timestampMillis: millis)
        // Names have whole seconds; an existing backup is never replaced.
        var next = millis
        while taken.contains(name) {
            next += 1_000
            name = FolderBackupPolicy.shared.fileName(deviceTag: deviceTag, timestampMillis: next)
        }
        do {
            try files.create(name, content: content)
            guard try files.read(name) == content else { throw IOSFolderBackupFailure.damaged }
        } catch {
            try? files.delete(name)
            throw error
        }
        return name
    }

    /// Only after `write`. A file that cannot be deleted stays; the new backup is there anyway.
    func deleteExpired(justWritten: String) {
        guard let names = try? files.names() else { return }
        for name in FolderBackupPolicy.shared.expired(fileNames: names, deviceTag: deviceTag, justWritten: justWritten) {
            try? files.delete(name)
        }
    }
}

/// A folder outside of the app, for example in iCloud Drive or on the device.
final class IOSCoordinatedBackupFolder: IOSBackupFolderFiles, @unchecked Sendable {
    private let folder: URL
    private let lock = NSLock()
    private var isCancelled = false
    private var running: NSFileCoordinator?

    init(folder: URL) {
        self.folder = folder
    }

    func cancel() {
        lock.withLock {
            isCancelled = true
            running?.cancel()
        }
    }

    func names() throws -> [String] {
        try coordinated { coordinator, error, finish in
            coordinator.coordinate(readingItemAt: folder, options: .withoutChanges, error: error) { url in
                finish(Result { try FileManager.default.contentsOfDirectory(atPath: url.path).map(Self.itemName) })
            }
        }
    }

    func create(_ name: String, content: Data) throws {
        try coordinated { coordinator, error, finish in
            coordinator.coordinate(writingItemAt: folder.appending(path: name), error: error) { url in
                finish(Result { try content.write(to: url, options: .atomic) })
            }
        }
    }

    func read(_ name: String) throws -> Data {
        try coordinated { coordinator, error, finish in
            coordinator.coordinate(
                readingItemAt: folder.appending(path: name), options: .withoutChanges, error: error
            ) { url in
                finish(Result { try Data(contentsOf: url) })
            }
        }
    }

    func delete(_ name: String) throws {
        try coordinated(isCleanup: true) { coordinator, error, finish in
            coordinator.coordinate(
                writingItemAt: folder.appending(path: name), options: .forDeleting, error: error
            ) { url in
                finish(Result {
                    let placeholder = url.deletingLastPathComponent().appending(path: Self.placeholderName(name))
                    let isLoaded = !FileManager.default.fileExists(atPath: placeholder.path)
                    try FileManager.default.removeItem(at: isLoaded ? url : placeholder)
                })
            }
        }
    }

    private func coordinated<T>(
        isCleanup: Bool = false,
        _ access: (NSFileCoordinator, NSErrorPointer, @escaping (Result<T, Error>) -> Void) -> Void
    ) throws -> T {
        let coordinator = NSFileCoordinator()
        try lock.withLock {
            if isCancelled, !isCleanup { throw CocoaError(.userCancelled) }
            if !isCleanup { running = coordinator }
        }
        defer { lock.withLock { running = nil } }
        var error: NSError?
        var result: Result<T, Error>?
        access(coordinator, &error) { result = $0 }
        if let error { throw error }
        guard let result else { throw CocoaError(.userCancelled) }
        return try result.get()
    }

    // iCloud Drive may show a file whose content is not on the device as ".name.icloud". It exists.

    private static func placeholderName(_ name: String) -> String { ".\(name).icloud" }

    private static func itemName(_ listed: String) -> String {
        guard listed.hasPrefix("."), listed.hasSuffix(".icloud") else { return listed }
        return String(listed.dropFirst().dropLast(".icloud".count))
    }
}

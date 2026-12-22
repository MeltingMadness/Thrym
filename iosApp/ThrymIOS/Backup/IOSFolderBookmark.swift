import Foundation

/// The lasting access to the picked folder.
///
/// The bookmark is only valid on this device, so its file stays out of device backups: after a move
/// to a new device the folder is still known by name, but has to be picked again.
struct IOSFolderBookmark: Sendable {
    let file: URL

    var exists: Bool { FileManager.default.fileExists(atPath: file.path) }

    /// Keeps the access to a folder from the picker and returns the folder's name.
    func save(_ folder: URL) throws -> String {
        let isScoped = folder.startAccessingSecurityScopedResource()
        defer { if isScoped { folder.stopAccessingSecurityScopedResource() } }
        try write(folder.bookmarkData())
        return Self.name(of: folder)
    }

    /// Runs `body` with access to the folder. Follows a folder that was renamed or moved.
    func withFolder<T>(_ body: (URL) throws -> T) throws -> T {
        guard let data = try? Data(contentsOf: file) else { throw IOSFolderBackupFailure.noAccess }
        var isStale = false
        let folder: URL
        do {
            // Without the option resolving starts an access of its own that nobody would end.
            folder = try URL(
                resolvingBookmarkData: data, options: .withoutImplicitStartAccessing, bookmarkDataIsStale: &isStale
            )
        } catch {
            throw IOSFolderBackupFailure(error) == .folderMissing
                ? IOSFolderBackupFailure.folderMissing : IOSFolderBackupFailure.noAccess
        }
        // The bookmark also follows the folder into the trash of the Files app.
        guard !folder.pathComponents.contains(".Trash") else { throw IOSFolderBackupFailure.folderMissing }
        let isScoped = folder.startAccessingSecurityScopedResource()
        defer { if isScoped { folder.stopAccessingSecurityScopedResource() } }
        if isStale, let renewed = try? folder.bookmarkData() { try? write(renewed) }
        return try body(folder)
    }

    func delete() {
        try? FileManager.default.removeItem(at: file)
    }

    static func name(of folder: URL) -> String {
        (try? folder.resourceValues(forKeys: [.localizedNameKey]).localizedName) ?? folder.lastPathComponent
    }

    private func write(_ data: Data) throws {
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try data.write(to: file, options: .atomic)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var file = file
        try file.setResourceValues(values)
    }
}

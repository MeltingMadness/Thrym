import Foundation
import MetricKit
import Shared

/// Keeps the report of the newest crash on the device until the app has shown it once.
///
/// Two sources, because Swift crashes can't be caught inside the app: an uncaught Kotlin exception
/// is written by a hook while the app goes down, everything else comes from iOS (MetricKit),
/// which hands over its record soon after the next start.
@MainActor
final class IOSCrashReports: NSObject, ObservableObject {
    static let shared = IOSCrashReports(
        directory: URL.applicationSupportDirectory.appending(path: "CrashReports", directoryHint: .isDirectory)
    )

    @Published private(set) var hasReport = false

    private let kotlinFile: URL
    private let systemFile: URL
    /// iOS records the abort at the end of a Kotlin crash too, but knows less about it.
    private var kotlinCrashEndedLastRun = false

    init(directory: URL) {
        kotlinFile = directory.appending(path: "kotlin.txt")
        systemFile = directory.appending(path: "system.txt")
        super.init()
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        kotlinCrashEndedLastRun = FileManager.default.fileExists(atPath: kotlinFile.path)
        updateHasReport()
    }

    func start() {
        IosReports.shared.reportUncaughtExceptions(filePath: kotlinFile.path)
        MXMetricManager.shared.add(self)
    }

    /// The newest report. All are deleted first, so none can show up twice.
    ///
    /// `receive` replaces a Kotlin report, so if both files exist, the Kotlin crash came later.
    /// File dates would need a declared reason in the privacy manifest.
    func take() -> String? {
        let newest = [kotlinFile, systemFile]
            .compactMap { try? String(contentsOf: $0, encoding: .utf8) }
            .first { !$0.isEmpty }
        try? FileManager.default.removeItem(at: kotlinFile)
        try? FileManager.default.removeItem(at: systemFile)
        updateHasReport()
        return hasReport ? nil : newest
    }

    func receive(_ crash: MXCrashDiagnostic, timestamp: Date) {
        if kotlinCrashEndedLastRun, crash.signal?.int32Value == SIGABRT { return }
        do {
            try IOSSystemCrash.report(crash, timestamp: timestamp)
                .write(to: systemFile, atomically: true, encoding: .utf8)
            try? FileManager.default.removeItem(at: kotlinFile)
        } catch {
            // No space left: an older report stays.
        }
        updateHasReport()
    }

    private func updateHasReport() {
        hasReport = [kotlinFile, systemFile].contains { FileManager.default.fileExists(atPath: $0.path) }
    }
}

extension IOSCrashReports: MXMetricManagerSubscriber {
    nonisolated func didReceive(_ payloads: [MXDiagnosticPayload]) {
        let newest = payloads
            .filter { $0.crashDiagnostics?.isEmpty == false }
            .max { $0.timeStampEnd < $1.timeStampEnd }
        guard let newest, let crash = newest.crashDiagnostics?.last else { return }
        let timestamp = newest.timeStampEnd
        Task { @MainActor in self.receive(crash, timestamp: timestamp) }
    }
}

/// Turns a crash recorded by iOS into the text of a report. The message of an Objective-C
/// exception stays out: it may quote training data.
enum IOSSystemCrash {
    static func report(_ crash: MXCrashDiagnostic, timestamp: Date) -> String {
        let numbers = [("type", crash.exceptionType), ("code", crash.exceptionCode), ("signal", crash.signal)]
            .compactMap { name, value in value.map { "\(name) \($0)" } }
            .joined(separator: ", ")
        return IosReports.shared.systemCrash(
            version: "\(crash.applicationVersion) (\(crash.metaData.applicationBuildVersion))",
            system: crash.metaData.osVersion,
            device: crash.metaData.deviceType,
            timestampMillis: Int64(timestamp.timeIntervalSince1970 * 1_000),
            cause: [numbers, crash.terminationReason].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: "\n"),
            frames: frames(callStackTree: crash.callStackTree.jsonRepresentation())
        )
    }

    /// The frames of the crashed thread as "binary offset uuid", enough to look them up in the
    /// debug symbols of that build.
    static func frames(callStackTree json: Data) -> [String] {
        guard let tree = try? JSONDecoder().decode(CallStackTree.self, from: json) else { return [] }
        let crashed = tree.callStacks.first { $0.threadAttributed == true } ?? tree.callStacks.first
        var frames: [String] = []
        var frame = crashed?.callStackRootFrames.first
        while let current = frame {
            frames.append([
                current.binaryName ?? "?",
                "+\(current.offsetIntoBinaryTextSegment ?? 0)",
                current.binaryUUID ?? ""
            ].joined(separator: " "))
            frame = current.subFrames?.first
        }
        return frames
    }

    private struct CallStackTree: Decodable {
        let callStacks: [CallStack]
    }

    private struct CallStack: Decodable {
        let threadAttributed: Bool?
        let callStackRootFrames: [Frame]
    }

    private struct Frame: Decodable {
        let binaryName: String?
        let binaryUUID: String?
        let offsetIntoBinaryTextSegment: UInt64?
        let subFrames: [Frame]?
    }
}

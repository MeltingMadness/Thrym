import MetricKit
import XCTest
@testable import ThrymIOS

@MainActor
final class CrashReportsTests: XCTestCase {
    private var directory: URL!

    override func setUp() async throws {
        directory = FileManager.default.temporaryDirectory.appending(path: "CrashReportsTests-\(UUID().uuidString)")
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: directory)
    }

    func testSystemCrashBecomesAReportWithoutTheExceptionMessage() throws {
        let reports = IOSCrashReports(directory: directory)
        XCTAssertFalse(reports.hasReport)

        reports.receive(FakeCrash(signal: SIGSEGV), timestamp: Date(timeIntervalSince1970: 1_798_049_700))

        XCTAssertTrue(reports.hasReport)
        let text = try XCTUnwrap(reports.take())
        XCTAssertTrue(text.hasSuffix("""
         1.5.0 (12)
        iPhone OS 26.2 (23C55)
        iPhone16,2
        2026-12-23T18:15:00Z

        type 1, code 0, signal 11
        Namespace SIGNAL, Code 11 Segmentation fault: 11
        ThrymIOS +4660 70B89F27-1634-3580-A695-57CDB41D7743
        SwiftUI +42 11111111-1634-3580-A695-57CDB41D7743
        """), text)
        XCTAssertFalse(text.contains("Kniebeuge"), text)
    }

    func testReportIsShownOnceAndOnlyTheNewest() throws {
        let reports = IOSCrashReports(directory: directory)
        reports.receive(FakeCrash(signal: SIGSEGV), timestamp: .now)
        try write("kotlin", to: "kotlin.txt")

        XCTAssertEqual(reports.take(), "kotlin")
        XCTAssertFalse(reports.hasReport)
        XCTAssertNil(reports.take())
        XCTAssertNil(IOSCrashReports(directory: directory).take())
    }

    func testSystemCrashReplacesAWaitingKotlinReport() throws {
        try write("kotlin", to: "kotlin.txt")
        let reports = IOSCrashReports(directory: directory)

        reports.receive(FakeCrash(signal: SIGSEGV), timestamp: .now)

        XCTAssertTrue(try XCTUnwrap(reports.take()).contains("signal 11"))
        XCTAssertNil(reports.take())
    }

    func testAbortAfterAKotlinCrashIsNotReportedTwice() throws {
        try write("kotlin", to: "kotlin.txt")
        let reports = IOSCrashReports(directory: directory)
        XCTAssertEqual(reports.take(), "kotlin")

        reports.receive(FakeCrash(signal: SIGABRT), timestamp: .now)
        XCTAssertFalse(reports.hasReport)

        reports.receive(FakeCrash(signal: SIGSEGV), timestamp: .now)
        XCTAssertTrue(reports.hasReport)
    }

    func testAnOpenSheetIsNoticed() async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let root = UIViewController()
        window.rootViewController = root
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        // Not the whole app: on a new simulator its first launch shows the onboarding.
        XCTAssertFalse(window.isPresentingModal)

        root.present(UIViewController(), animated: false)
        XCTAssertTrue(window.isPresentingModal)
        XCTAssertTrue(UIApplication.shared.isPresentingModal)
    }

    func testMailCarriesRecipientSubjectAndTheWholeText() throws {
        let report = IOSReport(kind: .crash, text: "Thrym 1.5.0 (12)\n\nkfun:a.b#c(){} & 100 % + ä?")
        let url = try XCTUnwrap(report.mailURL)
        let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))

        XCTAssertEqual(components.scheme, "mailto")
        XCTAssertEqual(components.path, "support@m4zworks.de")
        XCTAssertEqual(components.queryItems?.first { $0.name == "subject" }?.value, report.subject)
        XCTAssertEqual(
            components.queryItems?.first { $0.name == "body" }?.value?.replacingOccurrences(of: "\r\n", with: "\n"),
            report.text
        )
    }

    private func write(_ text: String, to name: String) throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try text.write(to: directory.appending(path: name), atomically: true, encoding: .utf8)
    }
}

/// MetricKit has no way to create a crash in the simulator; its classes can be subclassed.
private final class FakeCrash: MXCrashDiagnostic {
    private let fakeSignal: Int32

    init(signal: Int32) {
        fakeSignal = signal
        super.init()
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override var signal: NSNumber? { NSNumber(value: fakeSignal) }
    override var exceptionType: NSNumber? { 1 }
    override var exceptionCode: NSNumber? { 0 }
    override var terminationReason: String? { "Namespace SIGNAL, Code 11 Segmentation fault: 11" }
    override var applicationVersion: String { "1.5.0" }
    override var metaData: MXMetaData { FakeMetaData() }
    override var callStackTree: MXCallStackTree { FakeCallStackTree() }
    override var exceptionReason: MXCrashDiagnosticObjectiveCExceptionReason? { FakeReason() }
}

private final class FakeMetaData: MXMetaData {
    override var applicationBuildVersion: String { "12" }
    override var osVersion: String { "iPhone OS 26.2 (23C55)" }
    override var deviceType: String { "iPhone16,2" }
}

private final class FakeReason: MXCrashDiagnosticObjectiveCExceptionReason {
    override var composedMessage: String { "Kniebeuge 120 kg" }
}

/// The shape of `MXCallStackTree.jsonRepresentation()`, with the crashed thread second.
private final class FakeCallStackTree: MXCallStackTree {
    override func jsonRepresentation() -> Data {
        Data("""
        {"callStackPerThread": true, "callStacks": [
          {"threadAttributed": false, "callStackRootFrames": [
            {"binaryName": "libsystem", "offsetIntoBinaryTextSegment": 1, "address": 2, "binaryUUID": "0", "sampleCount": 1}]},
          {"threadAttributed": true, "callStackRootFrames": [
            {"binaryName": "ThrymIOS", "offsetIntoBinaryTextSegment": 4660, "address": 4299166260, "sampleCount": 1,
             "binaryUUID": "70B89F27-1634-3580-A695-57CDB41D7743", "subFrames": [
              {"binaryName": "SwiftUI", "offsetIntoBinaryTextSegment": 42, "address": 7, "sampleCount": 1,
               "binaryUUID": "11111111-1634-3580-A695-57CDB41D7743"}]}]}]}
        """.utf8)
    }
}

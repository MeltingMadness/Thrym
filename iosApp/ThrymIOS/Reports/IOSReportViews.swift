import Shared
import SwiftUI
import UIKit

/// A report the user looks at before deciding to send it.
struct IOSReport: Identifiable {
    enum Kind { case crash, problem }

    let id = UUID()
    let kind: Kind
    let text: String

    var subject: String {
        let appName = Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String ?? "Thrym"
        switch kind {
        case .crash: return String(localized: "\(appName): Absturzbericht")
        case .problem: return String(localized: "\(appName): Problem")
        }
    }

    var mailURL: URL? {
        URL(string: IosReports.shared.mailtoUrl(subject: subject, text: text))
    }
}

/// Shows the whole text of a report. Sending opens the mail app with it; nothing leaves the
/// device before the user sends that mail. Without a mail app the text can be copied instead.
private struct IOSReportSheet: View {
    let report: IOSReport

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var hasNoMailApp = false
    @State private var isCopied = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(hasNoMailApp
                        ? "Keine Mail-App gefunden. Kopiere den Text und schick ihn an \(IosReports.shared.recipient)."
                        : "„Senden“ öffnet deine Mail-App mit genau diesem Text an \(IosReports.shared.recipient). Verschickt wird er erst dort.")
                        .font(.geist(.footnote))
                        .thrymSecondaryText()
                    if hasNoMailApp {
                        Button(isCopied ? "Text kopiert" : "Text kopieren") {
                            UIPasteboard.general.string = report.text
                            isCopied = true
                        }
                    }
                    Text(verbatim: report.text)
                        .font(.footnote.monospaced())
                        .textSelection(.enabled)
                        .accessibilityIdentifier("report_text")
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .thrymScreenBackground()
            .navigationTitle("Bericht")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(report.kind == .crash ? "Bericht verwerfen" : "Abbrechen") { dismiss() }
                }
                if !hasNoMailApp {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Senden", action: send)
                    }
                }
            }
        }
        // A crash report is shown only once: a swipe must not throw it away by accident.
        .interactiveDismissDisabled(report.kind == .crash)
    }

    private func send() {
        guard let url = report.mailURL else {
            hasNoMailApp = true
            return
        }
        openURL(url) { accepted in
            if accepted {
                dismiss()
            } else {
                hasNoMailApp = true
            }
        }
    }
}

/// The user's own words plus app version, system version and device model, as a mail.
struct IOSProblemReportSection: View {
    @State private var summary = ""
    @State private var details = ""
    @State private var report: IOSReport?

    var body: some View {
        Section("Problem melden") {
            TextField("Kurzbeschreibung", text: $summary, axis: .vertical)
            TextField("Details (optional)", text: $details, axis: .vertical)
                .lineLimit(3...)
            Button("Bericht ansehen") {
                report = IOSReport(kind: .problem, text: IosReports.shared.problem(summary: summary, details: details))
            }
            .disabled((summary + details).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            // The fields keep their text in case the mail is not sent after all.
            .sheet(item: $report) { IOSReportSheet(report: $0) }
        }
    }
}

extension View {
    /// Asks once after a crash whether the user wants to see the report.
    func crashReportPrompt(hasStarted: Bool, isBusy: Bool) -> some View {
        modifier(IOSCrashReportPrompt(hasStarted: hasStarted, isBusy: isBusy))
    }
}

private struct IOSCrashReportPrompt: ViewModifier {
    let hasStarted: Bool
    /// During a workout or the onboarding the report waits for a later start. So it does while a
    /// sheet or dialog is open: MetricKit may deliver at any time, and the question would close
    /// the sheet together with everything typed into it.
    let isBusy: Bool

    @ObservedObject private var reports = IOSCrashReports.shared
    @State private var waiting: IOSReport?
    @State private var isAsking = false
    @State private var shown: IOSReport?

    func body(content: Content) -> some View {
        content
            .onChange(of: hasStarted && reports.hasReport, initial: true) { _, isReady in
                guard isReady, !isBusy, !UIApplication.shared.isPresentingModal, let text = reports.take() else { return }
                waiting = IOSReport(kind: .crash, text: text)
                isAsking = true
            }
            .background {
                Color.clear
                    .alert("Thrym ist beim letzten Mal abgestürzt. Bericht ansehen?", isPresented: $isAsking, presenting: waiting) { report in
                        Button("Bericht ansehen") { shown = report }
                        Button("Bericht verwerfen", role: .cancel) {}
                    } message: { _ in
                        Text("Darin stehen App-Version, Gerät und die Stelle im Code, keine Trainingsdaten. Der Bericht bleibt auf deinem Gerät, bis du ihn selbst verschickst.")
                    }
                    .sheet(item: $shown) { IOSReportSheet(report: $0) }
            }
    }
}

extension UIApplication {
    /// Whether a sheet, full-screen cover or dialog covers a window of the app.
    var isPresentingModal: Bool {
        connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .contains(where: \.isPresentingModal)
    }
}

extension UIWindow {
    var isPresentingModal: Bool { rootViewController?.presentedViewController != nil }
}

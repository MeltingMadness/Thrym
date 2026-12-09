import Foundation
import Shared
import SwiftUI

/// Texts of the import from other apps. The shared core reports reason codes; this turns them
/// into messages in the app language. Kept apart from the views so they can be tested.
enum IOSForeignImportTexts {
    static func failureMessage(reason: String, supportedApps: [String]) -> String {
        switch reason {
        case "EMPTY_FILE":
            String(localized: "Die Datei ist leer.")
        case "FILE_TOO_LARGE":
            String(localized: "Die Datei ist zu groß (über 32 MB).")
        case "THRYM_BACKUP":
            String(localized: "Das ist ein Thrym-Backup. Dafür gibt es „Backup importieren“.")
        case "UNSUPPORTED_FORMAT":
            String(localized: "Das Dateiformat wurde nicht erkannt. Unterstützte Exporte: \(supportedApps.joined(separator: ", ")).")
        case "NO_WORKOUTS":
            String(localized: "Das Format wurde erkannt, aber kein Training war lesbar.")
        case "STORE_UNAVAILABLE":
            String(localized: "Trainingsdaten konnten nicht geladen werden.")
        default:
            String(localized: "Die Datei konnte nicht gelesen werden.")
        }
    }

    /// One line of "Nicht übernommen"; [reason] is a `ForeignImportSkipReason` name.
    static func skipped(reason: String, count: Int) -> String {
        switch reason {
        case "NOT_COMPLETED": String(localized: "\(count) Sätze nicht erledigt (0 Wdh.)")
        case "TIMED_SET": String(localized: "\(count) Sätze mit Zeit oder Strecke statt Wiederholungen")
        case "INVALID_DATE": String(localized: "\(count) Zeilen mit unlesbarem Datum")
        case "INVALID_WEIGHT": String(localized: "\(count) Zeilen mit unlesbarem Gewicht")
        case "INVALID_REPS": String(localized: "\(count) Zeilen mit unlesbaren Wiederholungen")
        case "IMPLAUSIBLE_VALUE": String(localized: "\(count) Zeilen mit unplausiblen Werten")
        case "MISSING_EXERCISE": String(localized: "\(count) Zeilen ohne Übungsnamen")
        case "EMPTY_WORKOUT": String(localized: "\(count) Trainings ohne übernehmbare Sätze")
        default: String(localized: "\(count) unlesbare Zeilen")
        }
    }

    /// Why a new exercise name cannot be used; [problem] is a `NewExerciseNameProblem` name.
    static func nameProblem(_ problem: String) -> String {
        problem == "EMPTY"
            ? String(localized: "Bitte gib einen Namen ein.")
            : String(localized: "Eine Übung mit diesem Namen gibt es schon, vielleicht archiviert oder eingebaut. Wähle einen anderen Namen oder die Übung über „Übung wählen“.")
    }

    /// The message after an import, by its summary.
    static func importDone(_ summary: IosForeignImportSummary) -> String {
        let counts = String(
            localized: "Trainings: \(Int(summary.workoutCount)), Sätze: \(Int(summary.setCount)), neue Übungen: \(Int(summary.createdExerciseCount))"
        )
        guard summary.progressionRecoveryFailed else { return counts }
        return counts + "\n\n" + String(
            localized: "Daten wurden importiert, aber Progressionen konnten noch nicht vollständig nachberechnet werden. Bitte starte die App erneut."
        )
    }

    /// Why an import failed; [error] is `DATA_CHANGED`, a store message or nil.
    static func importFailed(_ error: String?) -> String {
        switch error {
        case "DATA_CHANGED":
            String(localized: "Deine Trainingsdaten haben sich seit der Prüfung geändert. Die Prüfung zeigt jetzt den aktuellen Stand, deine Auswahl bleibt, wo es geht. Bitte sieh sie dir an und importiere noch einmal.")
        case let message?:
            ilSharedMessage(message)
        case nil:
            String(localized: "Der Import ist fehlgeschlagen. Es wurde nichts geändert.")
        }
    }

    static func dateRange(_ review: IosForeignImportReview) -> String? {
        guard review.workoutCount > 0 || review.duplicateWorkoutCount > 0,
              review.firstWorkoutStartMillis > 0, review.lastWorkoutStartMillis > 0 else { return nil }
        let first = Date(timeIntervalSince1970: TimeInterval(review.firstWorkoutStartMillis) / 1000)
        let last = Date(timeIntervalSince1970: TimeInterval(review.lastWorkoutStartMillis) / 1000)
        return "\(first.formatted(date: .abbreviated, time: .omitted)) – \(last.formatted(date: .abbreviated, time: .omitted))"
    }
}

/// Import from other apps (Liftin, Alpha Progression, Boostcamp): reads the picked file, shows
/// what it would add and where each foreign exercise goes, and merges it into the existing data
/// after saving a recovery point. Matching, duplicates and merging live in the shared core.
@MainActor
final class IOSForeignImportViewModel: ObservableObject {
    @Published var isPickingFile = false
    @Published var isShowingReview = false
    @Published private(set) var review: IosForeignImportReview?
    @Published private(set) var isBusy = false
    /// Shown above the settings, while no review sheet is open.
    @Published var alert: SettingsAlert?
    /// Shown inside the review sheet.
    @Published var reviewAlert: SettingsAlert?
    /// The result of an import, shown once the review sheet has closed: an alert set while the
    /// sheet is still being dismissed would not appear.
    private var alertAfterReview: SettingsAlert?

    /// Called after a successful import, e.g. to show the new recovery point.
    var onImported: (() -> Void)?

    private let feature = IosForeignImportFeature()

    deinit {
        feature.close()
    }

    func prepare(from result: Result<[URL], Error>) {
        switch result {
        case .success(let urls):
            guard let url = urls.first else { return }
            let hasAccess = url.startAccessingSecurityScopedResource()
            defer { if hasAccess { url.stopAccessingSecurityScopedResource() } }
            do {
                inspect(base64Data: try Data(contentsOf: url).base64EncodedString())
            } catch {
                alert = SettingsAlert(title: String(localized: "Import abgebrochen"), message: error.localizedDescription)
            }
        case .failure(let error):
            alert = SettingsAlert(title: String(localized: "Import abgebrochen"), message: error.localizedDescription)
        }
    }

    func inspect(base64Data: String) {
        isBusy = true
        review = nil
        feature.inspect(base64Data: base64Data, assistedNameSuffix: String(localized: "assistiert")) { [weak self] review, failure in
            Task { @MainActor in
                guard let self else { return }
                self.isBusy = false
                if let review {
                    self.review = review
                    self.isShowingReview = true
                } else {
                    self.alert = SettingsAlert(
                        title: String(localized: "Import abgebrochen"),
                        message: IOSForeignImportTexts.failureMessage(
                            reason: failure?.reason ?? "",
                            supportedApps: failure?.supportedApps ?? []
                        )
                    )
                }
            }
        }
    }

    func chooseExisting(key: String, exerciseId: Int64) {
        review = feature.chooseExisting(key: key, exerciseId: exerciseId)
    }

    func confirmSuggestion(key: String) {
        review = feature.confirmSuggestion(key: key)
    }

    func draft(for key: String) -> IOSExerciseDraft? {
        guard let draft = feature.draftForNewExercise(key: key) else { return nil }
        return IOSExerciseDraft(
            name: draft.name,
            primaryMuscleGroup: draft.primaryMuscleGroup,
            category: draft.category,
            secondaryMuscleGroups: draft.secondaryMuscleGroups,
            notes: draft.notes
        )
    }

    /// Returns the message to show in the editor, or nil when the new exercise was taken over.
    func apply(_ draft: IOSExerciseDraft, to key: String) -> String? {
        if let problem = feature.setNewExercise(
            key: key,
            name: draft.name,
            primaryMuscleGroup: draft.primaryMuscleGroup,
            category: draft.category,
            secondaryMuscleGroups: draft.secondaryMuscleGroups,
            notes: draft.notes
        ) {
            return IOSForeignImportTexts.nameProblem(problem)
        }
        review = feature.currentReview()
        return nil
    }

    func confirmImport() {
        guard let review, !isBusy else { return }
        isBusy = true
        let separator = Locale.current.decimalSeparator ?? "."
        feature.importReview(
            sourceNote: String(localized: "Importiert aus \(review.appName)"),
            assistanceLabel: String(localized: "Unterstützung"),
            decimalSeparator: separator
        ) { [weak self] summary, error in
            Task { @MainActor in
                guard let self else { return }
                self.isBusy = false
                if let summary {
                    self.isShowingReview = false
                    self.review = nil
                    IOSGamification.resetCelebrated()
                    self.onImported?()
                    self.alertAfterReview = SettingsAlert(
                        title: String(localized: "Import fertig"),
                        message: IOSForeignImportTexts.importDone(summary)
                    )
                } else {
                    if error == "DATA_CHANGED" {
                        // The review was built again on the current data.
                        self.review = self.feature.currentReview()
                    }
                    self.reviewAlert = SettingsAlert(
                        title: String(localized: "Import fehlgeschlagen"),
                        message: IOSForeignImportTexts.importFailed(error)
                    )
                }
            }
        }
    }

    func cancel() {
        guard !isBusy else { return }
        isShowingReview = false
    }

    /// The review sheet closed, by a button or by swiping it down.
    func reviewDismissed() {
        if review != nil, !isBusy {
            feature.cancel()
            review = nil
        }
        if let pending = alertAfterReview {
            alertAfterReview = nil
            alert = pending
        }
    }
}

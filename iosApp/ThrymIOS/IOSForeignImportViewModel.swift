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
        case "NO_PLANS":
            String(localized: "Der Planexport wurde erkannt, aber kein Plan mit Übungen war lesbar.")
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

    /// One hint of the plan review; [reason] is a `ForeignPlanImportNoteReason` name.
    static func planNote(reason: String, count: Int) -> String {
        switch reason {
        case "ZERO_SET_EXERCISES": String(localized: "\(count) Übungen mit 0 Sätzen ausgelassen")
        case "DROP_SETS_NOT_IMPORTED": String(localized: "Dropsets nicht übernommen bei \(count) Übungen")
        case "TIME_GOALS_NOT_IMPORTED": String(localized: "Zeitziel nicht übernommen bei \(count) Übungen (stattdessen 10 Wdh.)")
        case "MISSING_GOAL": String(localized: "\(count) Übungen ohne Wiederholungsziel (10 Wdh.)")
        case "EMPTY_DAYS": String(localized: "\(count) Tage ohne Übungen ausgelassen")
        case "EMPTY_PLANS": String(localized: "\(count) Pläne ohne Übungen ausgelassen")
        default: String(localized: "\(count) unlesbare Zeilen")
        }
    }

    /// The details of one plan in the selection list: start, duration, days and exercises.
    static func planDetails(_ plan: IosForeignImportPlan) -> String {
        var parts: [String] = []
        if plan.startEpochMillis != 0 {
            let start = Date(timeIntervalSince1970: TimeInterval(plan.startEpochMillis) / 1000)
            parts.append(String(localized: "Start \(start.formatted(date: .abbreviated, time: .omitted))"))
        }
        if plan.durationWeeks >= 0 {
            parts.append(String(localized: "\(Int(plan.durationWeeks)) Wochen"))
        }
        parts.append(String(localized: "\(Int(plan.dayCount)) Tage"))
        parts.append(String(localized: "\(Int(plan.exerciseCount)) Übungen"))
        return parts.joined(separator: " · ")
    }

    /// The word for a training day in names of imported plans, e.g. "Push Pull · Tag 1: A".
    static var planDayLabel: String {
        String(localized: "Tag", comment: "Word for a training day in names of imported plans, e.g. “Push Pull · Day 1: A”.")
    }

    /// What VoiceOver reads for one plan of the selection list; the selection itself is a trait.
    static func planAccessibilityLabel(_ plan: IosForeignImportPlan) -> String {
        "\(plan.name), \(planDetails(plan))"
    }

    /// What VoiceOver reads for one exercise row: source, sets, target and its marker, without
    /// the arrow the row shows. [target] is the target's display name.
    static func rowAccessibilityLabel(_ row: IosForeignImportRow, target: String) -> String {
        var parts = [row.sourceName, String(localized: "\(Int(row.setCount)) Sätze"), String(localized: "Zuordnung: \(target)")]
        if row.createsExercise {
            parts.append(String(localized: "Neu"))
        } else if row.needsCheck {
            parts.append(String(localized: "Bitte prüfen"))
        }
        if row.isAssisted {
            parts.append(String(localized: "Unterstützt: wird mit 0 kg gespeichert, die Unterstützung steht in der Trainingsnotiz."))
        }
        return parts.joined(separator: ", ")
    }

    /// The message after a plan import.
    static func plansImportDone(_ summary: IosForeignPlanImportSummary) -> String {
        String(localized: "\(Int(summary.trainingPlanCount)) Tagespläne und \(Int(summary.metaPlanCount)) Meta-Pläne angelegt")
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
///
/// Alpha Progression's plan export opens a plan review instead ([planReview],
/// [isShowingPlanReview]): [togglePlan(index:)] picks the plans, the exercise actions
/// ([chooseExisting], [confirmSuggestion], [draft(for:)], [apply(_:to:)]) work on whichever review
/// is open, and [confirmPlanImport()] creates the plans.
@MainActor
final class IOSForeignImportViewModel: ObservableObject {
    @Published var isPickingFile = false
    @Published var isShowingReview = false
    @Published private(set) var review: IosForeignImportReview?
    /// The review of a plan export; at most one of [review] and [planReview] is set.
    @Published var isShowingPlanReview = false
    @Published private(set) var planReview: IosForeignPlanImportReview?
    @Published private(set) var isBusy = false

    /// Whether either review sheet is open; setting it to false closes both, e.g. by swiping.
    var isShowingAnyReview: Bool {
        get { isShowingReview || isShowingPlanReview }
        set {
            guard !newValue else { return }
            isShowingReview = false
            isShowingPlanReview = false
        }
    }

    /// Whether "Importieren" can run: a workout review with something new, or a plan review
    /// with at least one selected plan that yields a plan.
    var canConfirm: Bool {
        if isBusy { return false }
        if let planReview { return planReview.selectedPlanCount > 0 && planReview.trainingPlanCount > 0 }
        return (review?.workoutCount ?? 0) > 0
    }

    /// Runs the import of whichever review is open.
    func confirm() {
        if planReview != nil { confirmPlanImport() } else { confirmImport() }
    }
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
        planReview = nil
        feature.inspect(base64Data: base64Data, assistedNameSuffix: String(localized: "assistiert")) { [weak self] review, planReview, failure in
            Task { @MainActor in
                guard let self else { return }
                self.isBusy = false
                if let review {
                    self.review = review
                    self.isShowingReview = true
                } else if let planReview {
                    self.planReview = planReview
                    self.isShowingPlanReview = true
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

    /// Selects or deselects the plan [index] of the plan review.
    func togglePlan(index: Int) {
        guard planReview != nil, !isBusy else { return }
        planReview = feature.togglePlan(index: Int32(index))
    }

    func chooseExisting(key: String, exerciseId: Int64) {
        if planReview != nil {
            planReview = feature.planChooseExisting(key: key, exerciseId: exerciseId)
        } else {
            review = feature.chooseExisting(key: key, exerciseId: exerciseId)
        }
    }

    func confirmSuggestion(key: String) {
        if planReview != nil {
            planReview = feature.planConfirmSuggestion(key: key)
        } else {
            review = feature.confirmSuggestion(key: key)
        }
    }

    func draft(for key: String) -> IOSExerciseDraft? {
        let proposal = planReview != nil ? feature.planDraftForNewExercise(key: key) : feature.draftForNewExercise(key: key)
        guard let draft = proposal else { return nil }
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
        if planReview != nil {
            if let problem = feature.planSetNewExercise(
                key: key,
                name: draft.name,
                primaryMuscleGroup: draft.primaryMuscleGroup,
                category: draft.category,
                secondaryMuscleGroups: draft.secondaryMuscleGroups,
                notes: draft.notes
            ) {
                return IOSForeignImportTexts.nameProblem(problem)
            }
            planReview = feature.currentPlanReview()
            return nil
        }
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

    /// Creates the selected plans of the plan review with their meta-plans, all or nothing.
    func confirmPlanImport() {
        guard let planReview, planReview.selectedPlanCount > 0, !isBusy else { return }
        isBusy = true
        feature.importPlans(dayLabel: IOSForeignImportTexts.planDayLabel) { [weak self] summary, error in
            Task { @MainActor in
                guard let self else { return }
                self.isBusy = false
                if let summary {
                    self.isShowingPlanReview = false
                    self.planReview = nil
                    self.onImported?()
                    self.alertAfterReview = SettingsAlert(
                        title: String(localized: "Import fertig"),
                        message: IOSForeignImportTexts.plansImportDone(summary)
                    )
                } else {
                    if error == "DATA_CHANGED" {
                        // The plan review was built again on the current data.
                        self.planReview = self.feature.currentPlanReview()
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
        isShowingPlanReview = false
    }

    /// The review sheet closed, by a button or by swiping it down. Also for the plan review.
    func reviewDismissed() {
        if review != nil || planReview != nil, !isBusy {
            feature.cancel()
            review = nil
            planReview = nil
        }
        if let pending = alertAfterReview {
            alertAfterReview = nil
            alert = pending
        }
    }
}

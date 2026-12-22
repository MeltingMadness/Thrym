import Shared
import SwiftUI

/// Helpers around creating a custom exercise, kept apart from the views so they can be tested.
enum IOSExerciseCreation {
    /// The name to offer for "„…“ als eigene Übung anlegen": the trimmed search text, but only
    /// when the search found nothing.
    static func offeredName(searchText: String, hasResults: Bool) -> String? {
        let term = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        return hasResults || term.isEmpty ? nil : term
    }

    /// Whether a new exercise may not be called [name], with the same rule as Android's
    /// repository: an active exercise already carries it as stored or as shown name, or it is the
    /// name of a built-in exercise in any app language. Archived exercises do not count, because
    /// the picker hides them and a search for one offers to create it.
    static func isNameTaken(
        _ name: String,
        by exercises: [ILExercise],
        reservedNames: [String] = builtInNamesInAllLanguages
    ) -> Bool {
        guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return false }
        return exercises.contains { !$0.isArchived && (isSameName($0.name, name) || isSameName($0.displayName, name)) } ||
            reservedNames.contains { isSameName($0, name) }
    }

    /// Whether saving [exercise] gives its name to two active exercises: a new one, a renamed one
    /// or an archived one that comes back. An unchanged name is no reason to refuse other
    /// changes, and it may be that of a built-in exercise which came later.
    static func isNameTaken(
        saving exercise: ILExercise,
        in exercises: [ILExercise],
        reservedNames: [String] = builtInNamesInAllLanguages
    ) -> Bool {
        guard let stored = exercises.first(where: { $0.id == exercise.id }) else {
            return isNameTaken(exercise.name, by: exercises, reservedNames: reservedNames)
        }
        let isRenamed = !isSameName(stored.name, exercise.name)
        guard isRenamed || (stored.isArchived && !exercise.isArchived) else { return false }
        return isNameTaken(
            exercise.name,
            by: exercises.filter { $0.id != exercise.id },
            reservedNames: isRenamed ? reservedNames : []
        )
    }

    private static func isSameName(_ lhs: String, _ rhs: String) -> Bool {
        lhs.trimmingCharacters(in: .whitespacesAndNewlines).compare(
            rhs.trimmingCharacters(in: .whitespacesAndNewlines), options: [.caseInsensitive, .diacriticInsensitive]
        ) == .orderedSame
    }

    /// Stored (German) names of the built-in exercises plus their translation in every language
    /// the app ships, read from the compiled `Exercises` table of each `.lproj`. So a custom
    /// "Squat" is refused in the German UI too and does not show twice after switching to English.
    static let builtInNamesInAllLanguages: [String] = Array(storedNamesByLocalizedName.keys)

    /// Every name of `builtInNamesInAllLanguages` with the stored (German) name it stands for, so
    /// the import from other apps knows "Tractions" as "Klimmzug".
    static let storedNamesByLocalizedName: [String: String] = {
        var names: [String: String] = [:]
        for language in Bundle.main.localizations where language != "Base" {
            guard let path = Bundle.main.path(forResource: language, ofType: "lproj"),
                  let url = Bundle(path: path)?.url(forResource: "Exercises", withExtension: "strings"),
                  let table = NSDictionary(contentsOf: url) as? [String: String] else { continue }
            for (stored, localized) in table {
                names[stored] = stored
                names[localized] = stored
            }
        }
        return names
    }()

    /// The exercise a save just added: the shared store hands back the whole snapshot, not the
    /// new id, so it is the one whose id was not there before.
    static func created(after exercises: [ILExercise], knownIDs: Set<Int64>) -> ILExercise? {
        exercises.filter { !knownIDs.contains($0.id) }.max { $0.id < $1.id }
    }
}

/// "Eigene Übung anlegen" as a list row: as tall as an exercise row, with a plus in an accent
/// circle, so it reads as a target and not as a side link.
struct IOSCreateCustomExerciseRow: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: "plus")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.white)
                    .frame(width: 32, height: 32)
                    .background(Color.accentColor, in: Circle())
                VStack(alignment: .leading, spacing: 5) {
                    Text("Eigene Übung anlegen").font(.geist(.headline)).thrymAccentText()
                    Text("Fehlt eine Übung? Lege sie selbst an.").font(.geist(.caption)).thrymSecondaryText()
                }
                Spacer(minLength: 0)
            }
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// "„Antirotation Pull“ als eigene Übung anlegen" for a search without hits.
struct IOSCreateFromSearchButton: View {
    let term: String
    let action: () -> Void

    var body: some View {
        // Plain text: a Label collapsed to a narrow empty capsule inside ContentUnavailableView.
        Button(action: action) {
            Text("„\(term)“ als eigene Übung anlegen")
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
        .buttonStyle(.borderedProminent)
        .thrymButtonText()
    }
}

/// The values of a new exercise that is not stored yet, e.g. one the import from another app
/// will create.
struct IOSExerciseDraft: Equatable {
    var name: String
    var primaryMuscleGroup: String
    var category: String
    var secondaryMuscleGroups: [String]
    var notes: String
}

/// Opens the exercise editor as a sheet: an existing exercise, or a new one whose name may
/// be prefilled (e.g. with a search term that found nothing).
struct IOSExerciseEditorPresentation: Identifiable {
    let id: String
    let exercise: ILExercise?
    let initialName: String

    init(exercise: ILExercise?, initialName: String = "") {
        self.exercise = exercise
        self.initialName = exercise == nil ? initialName.trimmingCharacters(in: .whitespacesAndNewlines) : ""
        id = exercise.map { "exercise-\($0.id)" } ?? "exercise-new"
    }
}

/// What the exercise editor saves. It asks before closing only when this differs from what it
/// loaded, which includes a prefilled name.
private struct IOSExerciseForm: Equatable {
    let name: String
    let primaryMuscle: String
    let secondaryMuscles: Set<String>
    let category: String
    let notes: String
    let isArchived: Bool
    let loadDistribution: Bool
}

/// Creates or edits an exercise: name, category, primary and up to three secondary muscle
/// groups, note, archive flag and the load distribution switch. Used by the exercise library
/// and the exercise picker.
struct IOSExerciseEditorScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss

    let exercise: ILExercise?
    /// Prefills the name of a new exercise.
    var initialName: String = ""
    /// Called with the stored exercise after a new one was created, before the sheet closes.
    var onCreated: ((ILExercise) -> Void)?
    /// Draft mode for a new exercise: prefills the form, and "Sichern" hands the values to
    /// [onDraft] instead of the store. [onDraft] returns an error to show, or nil to close.
    var draft: IOSExerciseDraft?
    var onDraft: ((IOSExerciseDraft) -> String?)?
    /// False where the exercise is made for sets with reps and weight.
    var allowsCardio = true
    /// A new exercise starts with this one's category and primary muscle group (`startingKind`).
    var template: ILExercise?
    @State private var name = ""
    @State private var primaryMuscle = "BRUST"
    @State private var selectedSecondaryMuscles: Set<String> = []
    @State private var category = "LANGHANTEL"
    @State private var notes = ""
    @State private var isArchived = false
    @State private var loadDistribution = false
    @State private var isSaving = false
    @State private var errorMessage: String?
    /// The form as loaded; nil until then.
    @State private var loadedForm: IOSExerciseForm?
    @State private var showDeleteConfirmation = false
    /// Groups the editor lists: the selectable ones plus any group the edited exercise already
    /// has that is no longer offered (the legacy "BEINE"), so opening and saving an exercise
    /// never changes its groups behind the user's back.
    @State private var muscleGroups = ILMuscleGroups.selectable
    private var form: IOSExerciseForm {
        IOSExerciseForm(
            name: name, primaryMuscle: primaryMuscle, secondaryMuscles: selectedSecondaryMuscles, category: category,
            notes: notes, isArchived: isArchived, loadDistribution: loadDistribution
        )
    }
    private var categories: [String] {
        ["LANGHANTEL", "KURZHANTEL", "MASCHINE", "KABEL", "EIGENGEWICHT", "ASSISTIERT"] + (allowsCardio ? ["CARDIO"] : [])
    }

    var body: some View {
        Form {
            Group {
                Section {
                    TextField("Name", text: $name)
                        .textInputAutocapitalization(.words)
                    Picker("Kategorie", selection: $category) {
                        ForEach(categories, id: \.self) { category in
                            Text(categoryDisplayName(category)).tag(category)
                        }
                    }
                    Picker("Primäre Muskelgruppe", selection: $primaryMuscle) {
                        ForEach(muscleGroups, id: \.self) { muscle in
                            Text(muscleDisplayName(muscle)).tag(muscle)
                        }
                    }
                } header: {
                    Text("Übung")
                } footer: {
                    // The error stays next to the name: at the end of the form it was off-screen.
                    if let errorMessage {
                        Label(errorMessage, systemImage: "exclamationmark.triangle")
                            .foregroundStyle(.red)
                    } else if let exercise, exercise.displayName != exercise.name, name == exercise.name {
                        // The field edits the stored canonical name; say how the app shows it.
                        Text("Mitgelieferte Übung. Die App zeigt sie als „\(exercise.displayName)“ an.")
                    } else if SetLoad.shared.isCardio(category: category) {
                        Text("Hier zählen Zeit, Strecke oder Intervalle statt Gewicht und Wiederholungen.")
                    }
                }

                Section("Sekundäre Muskelgruppen") {
                    LazyVGrid(
                        columns: [GridItem(.adaptive(minimum: 118), alignment: .leading)],
                        alignment: .leading,
                        spacing: 8
                    ) {
                        ForEach(muscleGroups.filter { $0 != primaryMuscle }, id: \.self) { muscle in
                            let isSelected = selectedSecondaryMuscles.contains(muscle)
                            Button {
                                toggleSecondaryMuscle(muscle)
                            } label: {
                                Label {
                                    if isSelected {
                                        Text(muscleDisplayName(muscle)).thrymAccentText()
                                    } else {
                                        Text(muscleDisplayName(muscle)).thrymSecondaryText()
                                    }
                                } icon: {
                                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(.tint)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .buttonStyle(.bordered)
                            .tint(isSelected ? Color.accentColor : Color.secondary)
                            .disabled(!isSelected && selectedSecondaryMuscles.count >= 3)
                        }
                    }
                    Text("Wähle bis zu 3 weitere Muskelgruppen. Die primäre Muskelgruppe ist hier ausgeschlossen.")
                        .font(.geist(.footnote))
                        .thrymSecondaryText()
                    if usesLegacyGroup {
                        Text("„Beine“ ist jetzt in Quadrizeps und Beinbizeps aufgeteilt. Diese Übung behält „Beine“, bis du eine andere Gruppe wählst.")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }
                }

                Section("Notizen") {
                    TextEditor(text: $notes)
                        .frame(minHeight: 90)
                }

                // For built-in and custom exercises alike. Not in draft mode: the import from
                // other apps creates its exercises without a distribution.
                if onDraft == nil, offersLoadDistribution {
                    Section {
                        Toggle("Lastverteilung", isOn: $loadDistribution)
                    } footer: {
                        Text("Für Geräte mit mehreren Hebelarmen: Gewicht getrennt als Ladung oben, Mitte und unten eintragen.")
                    }
                }

                // Only for an existing exercise: a new one archived right away would vanish from
                // the library list and, created from the picker, still be ticked there.
                if exercise != nil {
                    Section {
                        Toggle("Archiviert", isOn: $isArchived)
                    } footer: {
                        Text("Archivierte Übungen bleiben in der Historie erhalten und werden bei der Plan-Auswahl ausgeblendet.")
                    }
                }

            }
            .thrymListRows()
        }
        .thrymScreenBackground()
        .navigationTitle(exercise == nil ? String(localized: "Neue Übung") : String(localized: "Übung bearbeiten"))
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: primaryMuscle) { _, newPrimary in
            selectedSecondaryMuscles.remove(newPrimary)
        }
        .editorDismissal(hasChanges: loadedForm.map { $0 != form } ?? false, isBusy: isSaving) { dismiss() }
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button(isSaving ? String(localized: "Speichert …") : String(localized: "Sichern")) {
                    Task { await save() }
                }
                .disabled(isSaving || store.isBusy || name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            if let exercise, exercise.isCustom {
                ToolbarItem(placement: .bottomBar) {
                    Button("Löschen", systemImage: "trash", role: .destructive) {
                        showDeleteConfirmation = true
                    }
                }
            }
        }
        .overlay {
            if isSaving {
                ProgressView()
                    .padding(22)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .task { loadIfNeeded() }
        .confirmationDialog("Übung löschen?", isPresented: $showDeleteConfirmation, titleVisibility: .visible) {
            Button("Löschen", role: .destructive) {
                Task { await delete() }
            }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            Text("Die Übung wird nur gelöscht, wenn keine gespeicherten Daten darauf verweisen.")
        }
    }

    /// Category and primary muscle group a new exercise starts with: those of `template` where
    /// the editor offers them, else barbell and chest.
    static func startingKind(of template: ILExercise?, categories: [String], muscleGroups: [String]) -> (category: String, primaryMuscle: String) {
        let muscle = template.map { ILMuscleGroups.code($0.primaryMuscleGroup) } ?? ""
        return (
            category: template.map(\.category).flatMap { categories.contains($0) ? $0 : nil } ?? "LANGHANTEL",
            primaryMuscle: muscleGroups.contains(muscle) ? muscle : "BRUST"
        )
    }

    private func loadIfNeeded() {
        guard loadedForm == nil else { return }
        defer { loadedForm = form }
        guard let exercise else {
            name = initialName
            let start = Self.startingKind(of: template, categories: categories, muscleGroups: muscleGroups)
            category = start.category
            primaryMuscle = start.primaryMuscle
            if let draft {
                name = draft.name
                primaryMuscle = muscleGroups.contains(draft.primaryMuscleGroup) ? draft.primaryMuscleGroup : "BRUST"
                category = categories.contains(draft.category) ? draft.category : "LANGHANTEL"
                selectedSecondaryMuscles = Set(
                    draft.secondaryMuscleGroups.filter { muscleGroups.contains($0) && $0 != primaryMuscle }.prefix(3)
                )
                notes = draft.notes
            }
            return
        }
        name = exercise.name
        let primary = ILMuscleGroups.code(exercise.primaryMuscleGroup)
        let secondary = exercise.secondaryMuscleGroups
            .split(separator: ",")
            .map { ILMuscleGroups.code(String($0)) }
            .filter { !$0.isEmpty }
        // Keep every stored group, also one that is no longer offered or unknown to this build.
        muscleGroups = ILMuscleGroups.offered(keeping: (primary.isEmpty ? [] : [primary]) + secondary)
        primaryMuscle = primary.isEmpty ? "BRUST" : primary
        selectedSecondaryMuscles = Set(secondary.filter { $0 != primaryMuscle })
        category = exercise.category
        notes = exercise.notes
        isArchived = exercise.isArchived
        loadDistribution = exercise.loadDistribution
    }

    private func save() async {
        guard !isSaving else { return }
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty else {
            errorMessage = String(localized: "Bitte gib einen Namen ein.")
            return
        }
        let secondary = muscleGroups
            .filter { selectedSecondaryMuscles.contains($0) && $0 != primaryMuscle }
            .prefix(3)
            .joined(separator: ",")
        if let onDraft {
            let values = IOSExerciseDraft(
                name: trimmedName,
                primaryMuscleGroup: primaryMuscle,
                category: category,
                secondaryMuscleGroups: secondary.isEmpty ? [] : secondary.components(separatedBy: ","),
                notes: notes
            )
            if let problem = onDraft(values) {
                errorMessage = problem
            } else {
                dismiss()
            }
            return
        }
        var saved = exercise ?? ILExercise(isCustom: true)
        saved.name = trimmedName
        saved.primaryMuscleGroup = primaryMuscle
        saved.secondaryMuscleGroups = secondary
        saved.category = category
        saved.notes = notes
        saved.isArchived = isArchived
        // Turning it off keeps the distributions already stored on sets.
        saved.loadDistribution = loadDistribution && offersLoadDistribution
        // Android rejects a duplicate name in its repository; the shared iOS store does not,
        // and a name prefilled from a search makes one likely.
        if IOSExerciseCreation.isNameTaken(saving: saved, in: store.data?.exercises ?? []) {
            errorMessage = String(localized: "Eine Übung mit diesem Namen gibt es schon.")
            return
        }
        isSaving = true
        defer { isSaving = false }
        let knownIDs = Set((store.data?.exercises ?? []).map(\.id))
        if await store.saveExercise(saved) {
            if exercise == nil,
               let created = IOSExerciseCreation.created(after: store.data?.exercises ?? [], knownIDs: knownIDs) {
                onCreated?(created)
            }
            dismiss()
        } else {
            errorMessage = store.errorMessage ?? String(localized: "Die Übung konnte nicht gespeichert werden.")
        }
    }

    private func delete() async {
        guard let exercise, exercise.isCustom, !isSaving else { return }
        isSaving = true
        defer { isSaving = false }
        if await store.deleteExercise(id: exercise.id) {
            dismiss()
        } else {
            errorMessage = store.errorMessage ?? String(localized: "Die Übung konnte nicht gelöscht werden.")
        }
    }

    private func muscleDisplayName(_ raw: String) -> String {
        ILMuscleGroups.displayName(raw)
    }

    /// Support and cardio have no load to distribute.
    private var offersLoadDistribution: Bool {
        !SetLoad.shared.isAssisted(category: category) && !SetLoad.shared.isCardio(category: category)
    }

    private var usesLegacyGroup: Bool {
        !ILMuscleGroups.isSelectable(primaryMuscle) || selectedSecondaryMuscles.contains { !ILMuscleGroups.isSelectable($0) }
    }

    private func toggleSecondaryMuscle(_ muscle: String) {
        guard muscle != primaryMuscle else { return }
        if selectedSecondaryMuscles.contains(muscle) {
            selectedSecondaryMuscles.remove(muscle)
        } else if selectedSecondaryMuscles.count < 3 {
            selectedSecondaryMuscles.insert(muscle)
        }
    }

    private func categoryDisplayName(_ raw: String) -> String {
        switch raw {
        case "LANGHANTEL": String(localized: "Langhantel")
        case "KURZHANTEL": String(localized: "Kurzhantel")
        case "MASCHINE": String(localized: "Maschine")
        case "KABEL": String(localized: "Kabel")
        case "EIGENGEWICHT": String(localized: "Eigengewicht")
        case "ASSISTIERT": String(localized: "Assistiert")
        case "CARDIO": String(localized: "Cardio")
        default: raw
        }
    }
}

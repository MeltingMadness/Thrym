import SwiftUI

struct IOSWorkoutExercisePicker: View {
    @Environment(\.dismiss) private var dismiss
    let exercises: [ILExercise]
    let excludedIDs: Set<Int64>
    /// Exercises of the latest workouts, newest first; shown on top while nothing is filtered.
    var recentIDs: [Int64] = []
    /// Shows "Eigene Übung anlegen" on top and offers to create a search term that found nothing.
    var allowCreateCustom = false
    /// A tap picks one exercise and closes the picker (e.g. to assign one exercise) instead of
    /// collecting a selection for the add button.
    var singleSelection = false
    /// Exercises listed on top as "Alternativen" while nothing is filtered, e.g. the plan
    /// exercise's alternatives when replacing it.
    var pinnedIDs: [Int64] = []
    /// Whether "Eigene Übung anlegen" offers the category "Cardio".
    var allowsCardioCreation = true
    /// A new exercise starts with this one's category and primary muscle group, e.g. the planned
    /// exercise of a slot, so a cardio slot creates cardio.
    var newExerciseTemplate: ILExercise?
    let onSelect: (ILExercise) -> Void
    /// The add button hands over all chosen exercises at once, in the order they were ticked;
    /// without it each one goes to `onSelect`.
    var onSelectAll: (([ILExercise]) -> Void)?
    @State private var searchText = ""
    /// Nil shows all.
    @State private var group: IOSExerciseGroup?
    @State private var selected: [Int64] = []
    @State private var creator: IOSExerciseEditorPresentation?
    /// Exercises created from here; kept until the caller's list has them.
    @State private var created: [ILExercise] = []
    /// In single selection the exercise just created; picked once the editor sheet is closed.
    @State private var pendingCreatedPick: ILExercise?
    private var allExercises: [ILExercise] {
        let known = Set(exercises.map(\.id))
        let added = created.filter { !known.contains($0.id) }
        return added.isEmpty ? exercises : (exercises + added).sortedByDisplayName()
    }
    /// Without "Cardio" where no cardio exercise can be chosen.
    private var groups: [IOSExerciseGroup] {
        IOSExerciseGroup.allCases.filter { $0 != .cardio || allExercises.contains(where: \.isCardio) }
    }
    private var filtered: [ILExercise] {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        return allExercises.filter {
            (group?.contains($0) ?? true) &&
            (query.isEmpty || $0.nameMatches(query) || $0.categoryDisplayName.localizedCaseInsensitiveContains(query))
        }
    }
    private var isUnfiltered: Bool {
        group == nil && searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
    private var pinned: [ILExercise] {
        guard isUnfiltered else { return [] }
        return pinnedIDs.compactMap { id in allExercises.first { $0.id == id } }
    }
    private var recent: [ILExercise] {
        guard isUnfiltered else { return [] }
        return recentIDs.compactMap { id in allExercises.first { $0.id == id } }
    }

    /// What creating `exercise` does: in single selection it is the pick, otherwise it is ticked
    /// (once) and the add button adds it with the others.
    static func afterCreating(
        _ exercise: ILExercise,
        singleSelection: Bool,
        selected: [Int64]
    ) -> (selected: [Int64], pick: ILExercise?) {
        if singleSelection { return (selected, exercise) }
        return (selected.contains(exercise.id) ? selected : selected + [exercise.id], nil)
    }
    var body: some View {
        NavigationStack {
            VStack(spacing: 8) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        filter(String(localized: "Alle"), value: nil)
                        // Only the selectable groups, as on Android and in the library.
                        ForEach(groups) { filter($0.title, value: $0) }
                    }.padding(.horizontal)
                }
                if !singleSelection {
                    HStack {
                        Text("\(selected.count) ausgewählt").thrymAccentText().bold()
                        Spacer()
                        Button("Auswahl leeren") { selected = [] }
                    }.font(.geist(.subheadline)).padding(.horizontal)
                }
                List {
                    if allowCreateCustom {
                        // Always on top: a missing exercise is noticed right here.
                        Section {
                            IOSCreateCustomExerciseRow { creator = IOSExerciseEditorPresentation(exercise: nil) }
                                .thrymListRows()
                        }
                    }
                    if !pinned.isEmpty {
                        Section("Alternativen") { ForEach(pinned) { row($0) } }
                    }
                    if !recent.isEmpty {
                        Section("Zuletzt trainiert") { ForEach(recent) { row($0) } }
                    }
                    if filtered.isEmpty, !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        noResults
                    } else {
                        Section(recent.isEmpty && pinned.isEmpty ? "" : String(localized: "Alle Übungen")) { ForEach(filtered) { row($0) } }
                    }
                }.listStyle(.insetGrouped)
            }
            .searchable(text: $searchText, prompt: "Übung suchen")
            .thrymScreenBackground()
            .navigationTitle("Übungen wählen")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Abbrechen") { dismiss() }.thrymToolbarDismiss() } }
            // Only with a selection: a disabled "0 Übungen hinzufügen" did nothing and showed
            // as an unreadable dark bar above the search field.
            .safeAreaInset(edge: .bottom) {
                if !selected.isEmpty {
                    Button {
                        let picked = selected.compactMap { id in allExercises.first { $0.id == id } }
                        if let onSelectAll { onSelectAll(picked) } else { picked.forEach(onSelect) }
                        dismiss()
                    } label: { Text("\(selected.count) Übungen hinzufügen").frame(maxWidth: .infinity).padding(.vertical, 6) }
                    .buttonStyle(.borderedProminent).thrymButtonText()
                    .padding(.horizontal).padding(.vertical, 8)
                }
            }
        }
        .sheet(item: $creator, onDismiss: {
            // Handed over only after the editor sheet closed, so the caller can present again.
            guard let pick = pendingCreatedPick else { return }
            pendingCreatedPick = nil
            onSelect(pick)
            dismiss()
        }) { presentation in
            NavigationStack {
                IOSExerciseEditorScreen(
                    exercise: nil,
                    initialName: presentation.initialName,
                    onCreated: { exercise in
                        // In a multi-selection only ticked, not added: the button below still adds
                        // everything chosen in one go.
                        created.append(exercise)
                        let result = Self.afterCreating(exercise, singleSelection: singleSelection, selected: selected)
                        selected = result.selected
                        pendingCreatedPick = result.pick
                    },
                    allowsCardio: allowsCardioCreation,
                    template: newExerciseTemplate
                )
            }
        }
    }

    private var noResults: some View {
        let offered = allowCreateCustom ? IOSExerciseCreation.offeredName(searchText: searchText, hasResults: false) : nil
        return ContentUnavailableView {
            Label("Keine Treffer", systemImage: "magnifyingglass")
        } description: {
            Text("Passe Suche oder Filter an.")
        } actions: {
            if let offered {
                IOSCreateFromSearchButton(term: offered) {
                    creator = IOSExerciseEditorPresentation(exercise: nil, initialName: offered)
                }
            }
        }
        .listRowBackground(Color.clear)
    }
    private func row(_ exercise: ILExercise) -> some View {
        Button {
            if singleSelection {
                onSelect(exercise)
                dismiss()
            } else if selected.contains(exercise.id) { selected.removeAll { $0 == exercise.id } }
            else { selected.append(exercise.id) }
        } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(exercise.displayName).font(.geist(.headline)).foregroundStyle(.primary)
                    Text("\(exercise.primaryMuscleGroupDisplayName) · \(exercise.categoryDisplayName)").font(.geist(.caption)).thrymSecondaryText()
                }
                Spacer()
                if !singleSelection {
                    Image(systemName: selected.contains(exercise.id) || excludedIDs.contains(exercise.id) ? "checkmark.square.fill" : "square")
                        .font(.title2).foregroundStyle(.tint)
                }
            }.frame(minHeight: 48).contentShape(Rectangle())
        }
        // Plain, so the name keeps the text color instead of the button tint.
        .buttonStyle(.plain)
        .disabled(excludedIDs.contains(exercise.id))
        .listRowBackground(selected.contains(exercise.id) ? Color.accentColor.opacity(0.12) : Color(uiColor: .secondarySystemGroupedBackground))
        .accessibilityValue(selected.contains(exercise.id) ? String(localized: "Ausgewählt") : excludedIDs.contains(exercise.id) ? String(localized: "Bereits hinzugefügt") : String(localized: "Nicht ausgewählt"))
        .thrymListRows()
    }
    private func filter(_ name: String, value: IOSExerciseGroup?) -> some View {
        Button(name) { group = value }
            .buttonStyle(.bordered)
            .tint(group == value ? .accentColor : .secondary)
            .thrymAccentText()
            .accessibilityAddTraits(group == value ? .isSelected : [])
    }
}

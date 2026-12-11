import SwiftUI

struct IOSExerciseLibraryScreen: View {
    enum Filter: String, CaseIterable, Identifiable {
        case active
        case archived
        case all

        var id: String { rawValue }
        var title: String {
            switch self {
            case .active: String(localized: "Aktiv")
            case .archived: String(localized: "Archiv")
            case .all: String(localized: "Alle")
            }
        }
    }

    @Environment(IOSTrainingStore.self) private var store
    @State private var filter: Filter = .active
    @State private var muscleGroupFilter: String?
    @State private var searchText = ""
    @State private var editor: IOSExerciseEditorPresentation?
    @State private var pendingDelete: ILExercise?
    @State private var isWorking = false

    private var exercises: [ILExercise] {
        let all = store.data?.exercises ?? []
        let filtered: [ILExercise]
        switch filter {
        case .active: filtered = all.filter { !$0.isArchived }
        case .archived: filtered = all.filter(\.isArchived)
        case .all: filtered = all
        }
        let muscleFiltered = muscleGroupFilter.map { muscle in
            filtered.filter { $0.primaryMuscleGroup == muscle }
        } ?? filtered
        guard !searchText.isEmpty else {
            return muscleFiltered.sortedByDisplayName()
        }
        return muscleFiltered
            .filter {
                $0.nameMatches(searchText) ||
                    $0.primaryMuscleGroupDisplayName.localizedCaseInsensitiveContains(searchText) ||
                    $0.categoryDisplayName.localizedCaseInsensitiveContains(searchText)
            }
            .sortedByDisplayName()
    }

    var body: some View {
        NavigationStack {
            List {
                Group {
                    Picker("Filter", selection: $filter) {
                        ForEach(Filter.allCases) { filter in
                            Text(filter.title).tag(filter)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))

                    Menu {
                        Button("Alle Muskelgruppen") { muscleGroupFilter = nil }
                        Divider()
                        ForEach(ILMuscleGroups.selectable, id: \.self) { muscle in
                            Button {
                                muscleGroupFilter = muscle
                            } label: {
                                if muscleGroupFilter == muscle {
                                    Label(ILMuscleGroups.displayName(muscle), systemImage: "checkmark")
                                } else {
                                    Text(ILMuscleGroups.displayName(muscle))
                                }
                            }
                        }
                    } label: {
                        Label(
                            muscleGroupFilter.map(ILMuscleGroups.displayName) ?? String(localized: "Alle Muskelgruppen"),
                            systemImage: "line.3.horizontal.decrease.circle"
                        )
                    }
                    .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 8, trailing: 16))

                    Section {
                        IOSCreateCustomExerciseRow { editor = IOSExerciseEditorPresentation(exercise: nil) }
                    }

                    if exercises.isEmpty {
                        ContentUnavailableView {
                            Label(
                                searchText.isEmpty ? String(localized: "Keine Übungen") : String(localized: "Keine Treffer"),
                                systemImage: searchText.isEmpty ? "figure.strengthtraining.traditional" : "magnifyingglass"
                            )
                        } description: {
                            Text(searchText.isEmpty ? String(localized: "Erstelle eine eigene Übung oder importiere Trainingsdaten.") : String(localized: "Passe Suche oder Filter an."))
                        } actions: {
                            // A search that finds nothing is the moment an exercise is missing.
                            if let term = IOSExerciseCreation.offeredName(searchText: searchText, hasResults: false) {
                                IOSCreateFromSearchButton(term: term) {
                                    editor = IOSExerciseEditorPresentation(exercise: nil, initialName: term)
                                }
                            }
                        }
                        .listRowBackground(Color.clear)
                    } else {
                        Section("Übungen") {
                            ForEach(exercises) { exercise in
                                IOSExerciseListRow(
                                    exercise: exercise,
                                    onOpen: { editor = IOSExerciseEditorPresentation(exercise: exercise) },
                                    onArchive: { Task { await toggleArchive(exercise) } },
                                    onDelete: { pendingDelete = exercise }
                                )
                            }
                        }
                    }
                }
                .thrymListRows()
            }
            .listStyle(.insetGrouped)
            .thrymScreenBackground()
            .navigationTitle("Übungen")
            .searchable(text: $searchText, prompt: "Übungen, Muskelgruppe oder Kategorie")
            .overlay {
                if isWorking {
                    ProgressView()
                        .padding(22)
                        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
            }
        }
        .sheet(item: $editor) { destination in
            NavigationStack {
                IOSExerciseEditorScreen(exercise: destination.exercise, initialName: destination.initialName)
            }
        }
        .confirmationDialog(
            pendingDelete.map { String(localized: "\($0.displayName) löschen?") } ?? String(localized: "Übung löschen?"),
            isPresented: Binding(
                get: { pendingDelete != nil },
                set: { if !$0 { pendingDelete = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button("Löschen", role: .destructive) {
                guard let exercise = pendingDelete else { return }
                pendingDelete = nil
                Task { await delete(exercise) }
            }
            Button("Abbrechen", role: .cancel) { pendingDelete = nil }
        } message: {
            Text("Eine Übung kann nur gelöscht werden, wenn sie nicht mehr von Plänen oder Trainings referenziert wird. Archivieren ist jederzeit möglich.")
        }
    }

    private func toggleArchive(_ exercise: ILExercise) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        let updated = ILExercise(
            id: exercise.id,
            name: exercise.name,
            primaryMuscleGroup: exercise.primaryMuscleGroup,
            secondaryMuscleGroups: exercise.secondaryMuscleGroups,
            category: exercise.category,
            isCustom: exercise.isCustom,
            notes: exercise.notes,
            isArchived: !exercise.isArchived,
            loadDistribution: exercise.loadDistribution
        )
        _ = await store.saveExercise(updated)
    }

    private func delete(_ exercise: ILExercise) async {
        guard exercise.isCustom, !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        _ = await store.command("exercise.delete", fields: ["id": exercise.id])
    }
}

private struct IOSExerciseListRow: View {
    let exercise: ILExercise
    let onOpen: () -> Void
    let onArchive: () -> Void
    let onDelete: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: 12) {
                Image(systemName: exercise.isCustom ? "person.crop.circle.badge.plus" : "figure.strengthtraining.traditional")
                    .font(.title3)
                    .foregroundStyle(exercise.isArchived ? Color.secondary : Color.accentColor)
                    .frame(width: 30)
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 7) {
                        Text(exercise.displayName)
                            .font(.geist(.body, weight: .semibold))
                            .foregroundStyle(.primary)
                        if exercise.isArchived {
                            Text("Archiv")
                                .font(.geist(.caption, weight: .semibold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(.secondary.opacity(0.16), in: Capsule())
                        }
                    }
                    // Like Android, the row names the load distribution when it is on.
                    Group {
                        if exercise.loadDistribution {
                            Text("\(exercise.primaryMuscleGroupDisplayName) · \(exercise.categoryDisplayName) · \(String(localized: "Lastverteilung"))")
                        } else {
                            Text("\(exercise.primaryMuscleGroupDisplayName) · \(exercise.categoryDisplayName)")
                        }
                    }
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
                Spacer(minLength: 6)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("Bearbeiten", systemImage: "pencil", action: onOpen)
            Button(exercise.isArchived ? String(localized: "Wieder aktivieren") : String(localized: "Archivieren"), systemImage: exercise.isArchived ? "archivebox.fill" : "archivebox", action: onArchive)
            if exercise.isCustom {
                Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
            }
        }
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            Button(action: onArchive) {
                Label(exercise.isArchived ? String(localized: "Aktivieren") : String(localized: "Archivieren"), systemImage: exercise.isArchived ? "archivebox.fill" : "archivebox")
            }
            if exercise.isCustom {
                Button(role: .destructive, action: onDelete) {
                    Label("Löschen", systemImage: "trash")
                }
            }
        }
    }
}

import SwiftUI

struct IOSMetaPlanEditorScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss

    let metaPlanID: Int64?
    @State private var name = ""
    @State private var category: String?
    @State private var items: [IOSMetaPlanItemDraft] = []
    @State private var hasLoaded = false
    @State private var errorMessage: String?
    @State private var planPicker: IOSPlanPickerPresentation?
    @State private var isSaving = false
    @State private var isDeleting = false
    @State private var isStarting = false
    @State private var showDeleteConfirmation = false

    private var data: ILTrainingData? { store.data }
    private var existingPlan: ILMetaTrainingPlan? { data?.metaTrainingPlans.first(where: { $0.id == metaPlanID }) }
    /// The stored meta-plan with its rotation; unsaved changes of this form do not count.
    private var entry: IOSMetaPlanEntry? { store.planOverview.metaPlans.first(where: { $0.id == metaPlanID }) }
    private var storedItems: [ILMetaPlanItem] {
        (data?.metaPlanItems ?? [])
            .filter { $0.metaPlanId == (metaPlanID ?? 0) }
            .sorted { $0.orderIndex == $1.orderIndex ? $0.id < $1.id : $0.orderIndex < $1.orderIndex }
    }
    private var trimmedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var hasUnsavedChanges: Bool {
        hasLoaded && IOSMetaPlanForm(name: name, category: category, planIDs: items.map(\.trainingPlanID))
            != IOSMetaPlanForm(plan: existingPlan, items: storedItems)
    }
    private var availablePlans: [ILTrainingPlan] {
        (data?.trainingPlans ?? []).sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    var body: some View {
        Form {
            Group {
                Section("Meta-Plan") {
                    TextField("Name", text: $name)
                        .textInputAutocapitalization(.words)
                    IOSPlanCategoryField(
                        kind: .metaPlan, entryID: metaPlanID, entryName: name, category: $category,
                        existing: IOSPlanCategories.names((data?.metaTrainingPlans ?? []).map(\.category))
                    )
                    if let plan = existingPlan {
                        LabeledContent("Erstellt", value: plan.createdDate.formatted(date: .abbreviated, time: .omitted))
                    }
                }

                Section {
                    if items.isEmpty {
                        ContentUnavailableView("Keine Workouts", systemImage: "rectangle.stack.badge.plus", description: Text("Füge mindestens einen Trainingsplan hinzu. Die Reihenfolge bestimmt die Rotation."))
                            .listRowBackground(Color.clear)
                    } else {
                        ForEach($items) { item in
                            IOSMetaPlanItemRow(
                                item: item,
                                index: items.firstIndex(where: { $0.id == item.wrappedValue.id }) ?? 0,
                                planName: planName(for: item.wrappedValue.trainingPlanID),
                                isFirst: item.wrappedValue.id == items.first?.id,
                                isLast: item.wrappedValue.id == items.last?.id,
                                onMoveUp: { move(item.wrappedValue, by: -1) },
                                onMoveDown: { move(item.wrappedValue, by: 1) },
                                onRemove: { remove(item.wrappedValue) }
                            )
                        }
                        .onMove(perform: moveItems)
                    }

                    Button {
                        planPicker = IOSPlanPickerPresentation()
                    } label: {
                        Label("Trainingsplan hinzufügen", systemImage: "plus.circle.fill")
                    }
                    .disabled(availablePlans.isEmpty)
                } header: {
                    HStack {
                        Text("Rotation")
                        Spacer()
                        Text("\(items.count)")
                            .thrymSecondaryText()
                    }
                } footer: {
                    Text("Workouts dürfen mehrfach vorkommen. Beim Start wird das nächste Workout der Rotation gewählt.")
                }

                if let errorMessage {
                    Section {
                        Label(errorMessage, systemImage: "exclamationmark.triangle")
                            .foregroundStyle(.red)
                    }
                }
            }
            .thrymListRows()
        }
        .thrymScreenBackground()
        .navigationTitle(metaPlanID == nil ? String(localized: "Neuer Meta-Plan") : String(localized: "Meta-Plan bearbeiten"))
        .navigationBarTitleDisplayMode(.inline)
        .editorDismissal(hasChanges: hasUnsavedChanges, isBusy: isSaving || isDeleting || isStarting) { dismiss() }
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button(isSaving ? String(localized: "Speichert …") : String(localized: "Sichern")) {
                    Task { await save() }
                }
                .disabled(isSaving || isStarting || store.isBusy || trimmedName.isEmpty)
            }
            if let entry {
                ToolbarItem(placement: .bottomBar) {
                    Button("Rotation starten", systemImage: "play.fill") {
                        Task { await start() }
                    }
                    .disabled(isSaving || isStarting || store.isBusy || (hasUnsavedChanges ? items.isEmpty : entry.next == nil))
                }
                ToolbarItem(placement: .bottomBar) {
                    Button("Meta-Plan löschen", systemImage: "trash", role: .destructive) {
                        showDeleteConfirmation = true
                    }
                    .disabled(isDeleting || store.isBusy)
                }
            }
        }
        .overlay {
            if isSaving || isDeleting || isStarting {
                ProgressView()
                    .padding(22)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .task { loadIfNeeded() }
        .sheet(item: $planPicker) { _ in
            NavigationStack {
                IOSPlanPickerSheet(plans: availablePlans) { plan in
                    items.append(IOSMetaPlanItemDraft(trainingPlanID: plan.id))
                }
            }
        }
        .workoutStartSheet(host: .metaPlanEditor) { dismiss() }
        .confirmationDialog("Meta-Plan löschen?", isPresented: $showDeleteConfirmation, titleVisibility: .visible, presenting: entry) { entry in
            IOSMetaPlanDeleteActions(entry: entry) { withPlans in
                Task { await delete(withPlans: withPlans) }
            }
        } message: { entry in
            Text(entry.deleteMessage)
        }
    }

    private func loadIfNeeded() {
        guard !hasLoaded else { return }
        hasLoaded = true
        name = existingPlan?.name ?? ""
        category = existingPlan?.category
        items = storedItems.map(IOSMetaPlanItemDraft.init(record:))
    }

    private func planName(for id: Int64) -> String {
        data?.trainingPlans.first(where: { $0.id == id })?.name ?? String(localized: "Plan nicht gefunden (ID \(id))")
    }

    private func remove(_ item: IOSMetaPlanItemDraft) {
        items.removeAll { $0.id == item.id }
    }

    private func move(_ item: IOSMetaPlanItemDraft, by offset: Int) {
        guard let index = items.firstIndex(where: { $0.id == item.id }) else { return }
        let target = index + offset
        guard items.indices.contains(target) else { return }
        items.swapAt(index, target)
    }

    private func moveItems(from offsets: IndexSet, to destination: Int) {
        items.move(fromOffsets: offsets, toOffset: destination)
    }

    private func save() async {
        if await persist() { dismiss() }
    }

    /// Stores the form; on failure it says why and returns false.
    private func persist() async -> Bool {
        guard !isSaving else { return false }
        errorMessage = nil
        guard !trimmedName.isEmpty else {
            errorMessage = String(localized: "Bitte gib einen Namen ein.")
            return false
        }
        guard !items.isEmpty else {
            errorMessage = String(localized: "Füge mindestens einen Trainingsplan hinzu.")
            return false
        }
        guard items.allSatisfy({ item in availablePlans.contains(where: { plan in plan.id == item.trainingPlanID }) }) else {
            errorMessage = String(localized: "Ein Workout ist nicht mehr verfügbar. Entferne es und wähle einen gültigen Plan.")
            return false
        }

        let savedItems = items.enumerated().map { index, item in
            ILMetaPlanItem(
                id: item.persistedID,
                metaPlanId: metaPlanID ?? 0,
                trainingPlanId: item.trainingPlanID,
                orderIndex: index
            )
        }
        var plan = existingPlan ?? ILMetaTrainingPlan(id: metaPlanID ?? 0)
        plan.name = trimmedName
        plan.category = category
        isSaving = true
        defer { isSaving = false }
        guard await store.saveMetaPlan(plan, items: savedItems) else {
            errorMessage = store.errorMessage ?? String(localized: "Der Meta-Plan konnte nicht gespeichert werden.")
            return false
        }
        return true
    }

    /// Starts the next workout of the rotation as the form shows it and leaves for the training
    /// tab. Changes are stored first: the rotation comes from the stored meta-plan, and closing
    /// the form would drop them.
    private func start() async {
        guard !isStarting else { return }
        isStarting = true
        defer { isStarting = false }
        if hasUnsavedChanges {
            guard await persist() else { return }
        }
        var outcome = IOSWorkoutStartOutcome.failed
        if let entry, let next = entry.next {
            outcome = await store.requestWorkoutStart(next, of: entry.plan, host: .metaPlanEditor)
        }
        switch outcome {
        case .started: dismiss()
        case .asking: break
        case .failed: errorMessage = store.errorMessage ?? String(localized: "Plan konnte nicht gestartet werden.")
        }
    }

    private func delete(withPlans: Bool) async {
        guard let metaPlanID, !isDeleting else { return }
        isDeleting = true
        defer { isDeleting = false }
        if await store.deleteMetaPlan(id: metaPlanID, withPlans: withPlans) {
            dismiss()
        } else {
            errorMessage = store.errorMessage ?? String(localized: "Der Meta-Plan konnte nicht gelöscht werden.")
        }
    }
}

/// What the meta-plan editor saves, to compare the form with the stored meta-plan.
struct IOSMetaPlanForm: Equatable {
    let name: String
    let category: String?
    let planIDs: [Int64]

    init(name: String, category: String?, planIDs: [Int64]) {
        self.name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        self.category = category
        self.planIDs = planIDs
    }

    /// The stored meta-plan; an empty form without one.
    init(plan: ILMetaTrainingPlan?, items: [ILMetaPlanItem]) {
        self.init(name: plan?.name ?? "", category: plan?.category, planIDs: items.map(\.trainingPlanId))
    }
}

private struct IOSMetaPlanItemRow: View {
    @Binding var item: IOSMetaPlanItemDraft
    let index: Int
    let planName: String
    let isFirst: Bool
    let isLast: Bool
    let onMoveUp: () -> Void
    let onMoveDown: () -> Void
    let onRemove: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Text("\(index + 1)")
                .font(.geist(.headline).monospacedDigit())
                .thrymSecondaryText()
                .frame(width: 28)
            VStack(alignment: .leading, spacing: 3) {
                Text(planName)
                    .font(.geist(.body, weight: .semibold))
                Text("Workout")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
            }
            Spacer()
            Menu {
                Button("Nach oben", systemImage: "arrow.up", action: onMoveUp)
                    .disabled(isFirst)
                Button("Nach unten", systemImage: "arrow.down", action: onMoveDown)
                    .disabled(isLast)
                Divider()
                Button("Entfernen", systemImage: "trash", role: .destructive, action: onRemove)
            } label: {
                Image(systemName: "ellipsis.circle")
                    .font(.title3)
            }
        }
        .padding(.vertical, 4)
    }
}

private struct IOSPlanPickerPresentation: Identifiable {
    let id = UUID()
}

extension ILTrainingPlan {
    /// Spaces around the text do not count, the keyboard adds one after a suggested word.
    func searchMatches(_ searchText: String) -> Bool {
        let term = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
        return term.isEmpty || name.localizedCaseInsensitiveContains(term)
    }
}

private struct IOSPlanPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let plans: [ILTrainingPlan]
    let onSelect: (ILTrainingPlan) -> Void
    @State private var searchText = ""

    var body: some View {
        List(plans.filter { $0.searchMatches(searchText) }) { plan in
            Group {
                Button {
                    onSelect(plan)
                    dismiss()
                } label: {
                    Label(plan.name, systemImage: "list.bullet.rectangle")
                        .foregroundStyle(.primary)
                }
            }
            .thrymListRows()
        }
        .listStyle(.insetGrouped)
        .thrymScreenBackground()
        .navigationTitle("Plan wählen")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $searchText, prompt: "Pläne suchen")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("Schließen") { dismiss() }
                    .thrymToolbarDismiss()
            }
        }
    }
}

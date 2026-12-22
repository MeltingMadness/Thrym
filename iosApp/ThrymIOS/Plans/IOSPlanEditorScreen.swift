import Shared
import SwiftUI

struct IOSPlanEditorScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss

    let planID: Int64?
    let unitSystem: String

    @State private var name = ""
    @State private var category: String?
    @State private var rows: [IOSPlanExerciseDraft] = []
    @State private var hasLoaded = false
    @State private var hasEdits = false
    @State private var errorMessage: String?
    @State private var exercisePicker: IOSExercisePickerPresentation?
    @State private var progressionEditor: IOSProgressionEditorPresentation?
    @State private var isSaving = false
    @State private var isDeleting = false
    @State private var showDeleteConfirmation = false

    private var data: ILTrainingData? { store.data }
    private var existingPlan: ILTrainingPlan? { data?.trainingPlans.first(where: { $0.id == planID }) }
    private var isInMetaPlan: Bool {
        existingPlan.map { plan in data?.metaPlanItems.contains { $0.trainingPlanId == plan.id } == true } ?? false
    }
    private var availableExercises: [ILExercise] {
        (data?.exercises ?? [])
            .filter { !$0.isArchived }
            .sortedByDisplayName()
    }

    var body: some View {
        Form {
            Group {
                Section("Plan") {
                    TextField("Name", text: $name)
                        .textInputAutocapitalization(.words)
                        .onChange(of: name) { _, _ in hasEdits = true }

                    // A plan in a meta-plan is listed only there, where its category shows nowhere.
                    if !isInMetaPlan {
                        IOSPlanCategoryField(
                            kind: .plan, entryID: planID, entryName: name, category: $category,
                            existing: IOSPlanCategories.names(store.planOverview.freePlans.map(\.category))
                        )
                        .onChange(of: category) { _, _ in hasEdits = true }
                    }

                    if let plan = existingPlan {
                        LabeledContent("Erstellt", value: plan.createdDate.formatted(date: .abbreviated, time: .omitted))
                    }
                }

                Section {
                    if rows.isEmpty {
                        ContentUnavailableView("Keine Übungen", systemImage: "figure.strengthtraining.traditional", description: Text("Füge mindestens eine Übung hinzu oder speichere den Plan zunächst ohne Ziele."))
                            .listRowBackground(Color.clear)
                    } else {
                        ForEach($rows) { row in
                            IOSPlanExerciseRow(
                                row: row,
                                exerciseName: exerciseName(for: row.wrappedValue.exerciseID),
                                exercise: data?.exercises.first(where: { $0.id == row.wrappedValue.exerciseID }),
                                exercises: data?.exercises ?? [],
                                unitSystem: unitSystem,
                                index: rows.firstIndex(where: { $0.id == row.wrappedValue.id }) ?? 0,
                                isFirst: row.wrappedValue.id == rows.first?.id,
                                isLast: row.wrappedValue.id == rows.last?.id,
                                onMoveUp: { move(row.wrappedValue, by: -1) },
                                onMoveDown: { move(row.wrappedValue, by: 1) },
                                onRemove: { remove(row.wrappedValue) },
                                onGroupWithPrevious: { groupWithPrevious(row.wrappedValue) },
                                onUngroup: { ungroup(row.wrappedValue) },
                                onProgression: { openProgression(of: row.wrappedValue) }
                            )
                            .onChange(of: row.wrappedValue) { _, _ in hasEdits = true }
                        }
                        .onMove(perform: moveRows)
                    }

                    Button {
                        exercisePicker = IOSExercisePickerPresentation()
                    } label: {
                        Label("Übung hinzufügen", systemImage: "plus.circle.fill")
                    }
                    .disabled(availableExercises.isEmpty)
                } header: {
                    HStack {
                        Text("Übungen")
                        Spacer()
                        Text("\(rows.count)")
                            .thrymSecondaryText()
                    }
                } footer: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Die Reihenfolge wird im Training übernommen. Ziele werden in \(IOSWeight.label(unitSystem)) eingegeben.")
                        Text("Eine eigene Pause pro Übung startet nach jedem Arbeitssatz immer einen Countdown.")
                    }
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
        .navigationTitle(planID == nil ? String(localized: "Neuer Plan") : String(localized: "Plan bearbeiten"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("Abbrechen") { dismiss() }
                    .thrymToolbarDismiss()
            }
            ToolbarItem(placement: .confirmationAction) {
                Button(isSaving ? String(localized: "Speichert …") : String(localized: "Sichern")) {
                    Task { await save() }
                }
                .disabled(isSaving || store.isBusy || name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            if planID != nil {
                ToolbarItem(placement: .bottomBar) {
                    Button("Plan löschen", systemImage: "trash", role: .destructive) {
                        showDeleteConfirmation = true
                    }
                    .disabled(isDeleting || store.isBusy)
                }
            }
        }
        .overlay {
            if isSaving || isDeleting {
                ProgressView()
                    .padding(22)
                    .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .task { loadIfNeeded() }
        .sheet(item: $exercisePicker) { _ in
            NavigationStack {
                IOSExercisePickerSheet(exercises: availableExercises) { exercise in
                    add(exercise)
                }
            }
        }
        .sheet(item: $progressionEditor) { presentation in
            NavigationStack {
                IOSProgressionEditorSheet(
                    initialDraft: presentation.draft, rules: presentation.rules, targetReps: presentation.targetReps, unitSystem: unitSystem
                ) { draft in
                    guard let index = rows.firstIndex(where: { $0.id == presentation.rowID }) else { return }
                    rows[index].progression = draft
                    hasEdits = true
                }
            }
        }
        .confirmationDialog("Plan löschen?", isPresented: $showDeleteConfirmation, titleVisibility: .visible) {
            Button("Löschen", role: .destructive) {
                Task { await delete() }
            }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            let general = String(localized: "Der Plan und seine Ziele werden entfernt. Bereits aufgezeichnete Trainings bleiben erhalten.")
            Text([general, planID.flatMap { store.planOverview.rotationDeleteHint(planID: $0) }].compactMap { $0 }.joined(separator: " "))
        }
    }

    private func loadIfNeeded() {
        guard !hasLoaded else { return }
        hasLoaded = true
        name = existingPlan?.name ?? ""
        category = existingPlan?.category
        let records = data?.planExercises
            .filter { $0.planId == (planID ?? 0) }
            .sorted { $0.orderIndex == $1.orderIndex ? $0.id < $1.id : $0.orderIndex < $1.orderIndex } ?? []
        let categories = Dictionary((data?.exercises ?? []).map { ($0.id, $0.category) }, uniquingKeysWith: { first, _ in first })
        rows = records.map { IOSPlanExerciseDraft(record: $0, category: categories[$0.exerciseId] ?? "", unitSystem: unitSystem) }
        rows.normalizeSupersets()
        hasEdits = false
    }

    private func exerciseName(for id: Int64) -> String {
        data?.exercises.first(where: { $0.id == id })?.displayName ?? String(localized: "Übung nicht gefunden (ID \(id))")
    }

    private func add(_ exercise: ILExercise) {
        rows.append(IOSPlanExerciseDraft(exerciseID: exercise.id, category: exercise.category, unitSystem: unitSystem))
        hasEdits = true
    }

    private func openProgression(of row: IOSPlanExerciseDraft) {
        let category = data?.exercises.first { $0.id == row.exerciseID }?.category ?? ""
        progressionEditor = IOSProgressionEditorPresentation(
            rowID: row.id,
            draft: row.progression,
            rules: row.setTargets.isEmpty ? .equalSets : .percent(ofOwnTrainingMax: row.allowsTrainingMaxRules(category: category)),
            targetReps: IOSNumber.parseInt(row.targetReps)
        )
    }

    private func remove(_ row: IOSPlanExerciseDraft) {
        rows.removeAll { $0.id == row.id }
        rows.normalizeSupersets()
        hasEdits = true
    }

    private func move(_ row: IOSPlanExerciseDraft, by offset: Int) {
        guard let index = rows.firstIndex(where: { $0.id == row.id }) else { return }
        let target = index + offset
        guard rows.indices.contains(target) else { return }
        rows.swapAt(index, target)
        rows.normalizeSupersets()
        hasEdits = true
    }

    private func moveRows(from offsets: IndexSet, to destination: Int) {
        rows.move(fromOffsets: offsets, toOffset: destination)
        rows.normalizeSupersets()
        hasEdits = true
    }

    private func groupWithPrevious(_ row: IOSPlanExerciseDraft) {
        guard let index = rows.firstIndex(where: { $0.id == row.id }), index > 0 else { return }
        let previous = rows[index - 1].supersetGroupID
        let nextGroup = previous ?? ((rows.compactMap(\.supersetGroupID).max() ?? 0) + 1)
        rows[index - 1].supersetGroupID = nextGroup
        rows[index].supersetGroupID = nextGroup
        rows.normalizeSupersets()
        hasEdits = true
    }

    private func ungroup(_ row: IOSPlanExerciseDraft) {
        guard let index = rows.firstIndex(where: { $0.id == row.id }) else { return }
        rows[index].supersetGroupID = nil
        rows.normalizeSupersets()
        hasEdits = true
    }

    private func save() async {
        guard !isSaving else { return }
        errorMessage = nil
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedName.isEmpty else {
            errorMessage = String(localized: "Bitte gib einen Namen ein.")
            return
        }

        var planExercises: [ILPlanExercise] = []
        for (index, row) in rows.enumerated() {
            switch row.record(planID: planID ?? 0, orderIndex: index, exerciseName: exerciseName(for: row.exerciseID), unitSystem: unitSystem) {
            case .failure(let error):
                errorMessage = error.message
                return
            case .success(let record):
                planExercises.append(record)
            }
        }

        isSaving = true
        defer { isSaving = false }
        var plan = existingPlan ?? ILTrainingPlan(id: planID ?? 0)
        plan.name = trimmedName
        plan.category = category
        if await store.savePlan(plan, exercises: planExercises) {
            hasEdits = false
            dismiss()
        } else {
            errorMessage = store.errorMessage ?? String(localized: "Der Plan konnte nicht gespeichert werden.")
        }
    }

    private func delete() async {
        guard let planID, !isDeleting else { return }
        isDeleting = true
        defer { isDeleting = false }
        if await store.command("plan.delete", fields: ["id": planID]) {
            dismiss()
        } else {
            errorMessage = store.errorMessage ?? String(localized: "Der Plan konnte nicht gelöscht werden.")
        }
    }
}

private struct IOSPlanExerciseRow: View {
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Binding var row: IOSPlanExerciseDraft
    let exerciseName: String
    /// Decides the weight field: load, added load or support. Nil when it is not in the catalog.
    let exercise: ILExercise?
    /// The whole catalog, for the exercises a percentage can refer to.
    let exercises: [ILExercise]
    let unitSystem: String
    let index: Int
    let isFirst: Bool
    let isLast: Bool
    let onMoveUp: () -> Void
    let onMoveDown: () -> Void
    let onRemove: () -> Void
    let onGroupWithPrevious: () -> Void
    let onUngroup: () -> Void
    let onProgression: () -> Void
    @State private var showingSetTargets = false
    @State private var showingCardioTarget = false
    @State private var showingAlternativesPicker = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text("\(index + 1). \(exerciseName)")
                    .font(.geist(.headline))
                    .lineLimit(2)
                Spacer(minLength: 4)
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

            if let group = row.supersetGroupID {
                HStack(spacing: 6) {
                    Image(systemName: "link")
                    Text("Superset \(group)")
                    Spacer()
                    Button("Aufheben", action: onUngroup)
                        .font(.geist(.caption))
                }
                .font(.geist(.caption))
                .thrymAccentText()
            } else if !isFirst {
                Button {
                    onGroupWithPrevious()
                } label: {
                    Label("Mit vorheriger Übung gruppieren", systemImage: "link.badge.plus")
                        .font(.geist(.caption))
                }
            }

            if row.isCardio {
                cardioTarget
            } else {
                strengthTargets
                progressionButton
                restMenu
            }
            IOSPlanAlternativesSection(
                chips: IOSPlanAlternatives.chips(row.alternativeExerciseIDs, exercises: exercises),
                onAdd: { showingAlternativesPicker = true },
                onRemove: { row.removeAlternative($0) }
            )
        }
        .sheet(isPresented: $showingSetTargets) {
            IOSSetTargetsEditor(
                exercise: exercise,
                exerciseID: row.exerciseID,
                sets: row.startingTargets(unitSystem: unitSystem),
                exercises: exercises,
                unitSystem: unitSystem
            ) { targets in
                row.apply(targets, category: exercise?.category ?? "", unitSystem: unitSystem)
            }
        }
        .sheet(isPresented: $showingCardioTarget) {
            IOSCardioTargetEditor(exerciseName: exerciseName, row: row, format: cardioFormat) { blockCount, block in
                row.applyCardio(blockCount: blockCount, block: block)
            }
        }
        .sheet(isPresented: $showingAlternativesPicker) {
            // Multiple selection: alternatives already chosen show ticked and locked; the exercise
            // itself, archived ones and the other kind are not offered.
            IOSWorkoutExercisePicker(
                exercises: IOSPlanAlternatives.offered(for: row.exerciseID, isCardio: row.isCardio, in: exercises),
                excludedIDs: Set(row.alternativeExerciseIDs),
                allowCreateCustom: true,
                allowsCardioCreation: row.isCardio,
                newExerciseTemplate: exercise,
                onSelect: { row.addAlternatives([$0]) },
                onSelectAll: { row.addAlternatives($0) }
            )
        }
        .padding(.vertical, 4)
    }
}

private extension IOSPlanExerciseRow {
    var weightTitle: String {
        let addedLoad = exercise?.tracksAddedLoad == true
        guard addedLoad || row.weightEntry.assistance else { return IOSWeight.label(unitSystem) }
        return row.weightEntry.shortLabel(addedLoad: addedLoad, unitSystem: unitSystem)
    }

    var canChooseProgression: Bool { row.canChooseProgression(category: exercise?.category ?? "") }

    var cardioFormat: IOSCardioFormat { IOSCardioFormat(exercise: exercise, unitSystem: unitSystem) }

    /// Blocks and target of a cardio exercise. No rest time: nothing counts down after a block.
    var cardioTarget: some View {
        let target = cardioFormat.target(blockCount: row.cardioBlockCount, setTargets: row.setTargets)
        let hasTarget = !row.setTargets.isEmpty
        return Button { showingCardioTarget = true } label: {
            HStack(spacing: 8) {
                // Looks like the labels of the other rows. A Label in a list reports too small a
                // width, and ViewThatFits would squeeze a long target next to it.
                let title = HStack(spacing: 16) {
                    Image(systemName: "target").imageScale(.large).foregroundStyle(.tint).frame(minWidth: 24)
                    Text("Ziel je Block")
                }
                let value = Text(hasTarget ? target.unbroken : "\(target.text) · \(String(localized: "Ohne Ziel"))")
                    .monospacedDigit()
                    .thrymSecondaryText()
                ViewThatFits(in: .horizontal) {
                    HStack { title; Spacer(); value }.lineLimit(1)
                    VStack(alignment: .leading, spacing: 4) { title; value }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Ziel für \(exerciseName) ändern")
        .accessibilityValue(hasTarget ? target.spoken : "\(target.spoken), \(String(localized: "Ohne Ziel"))")
        .accessibilityIdentifier("plan-cardio-target")
    }

    @ViewBuilder
    var strengthTargets: some View {
        HStack {
            Button("Einfach: \(row.targetSets) × \(row.targetReps)") { row.useEqualSets(unitSystem: unitSystem) }
                .buttonStyle(.bordered)
                .tint(row.setTargets.isEmpty ? .accentColor : .secondary)
                .thrymAccentText()
            Button("Einzelne Sätze") { showingSetTargets = true }
                .buttonStyle(.bordered)
                .tint(row.setTargets.isEmpty ? .secondary : .accentColor)
                .thrymAccentText()
        }
        if row.setTargets.isEmpty {
            HStack(spacing: 8) {
                IOSCompactField(title: String(localized: "Sätze"), text: $row.targetSets, keyboard: .numberPad)
                IOSCompactField(title: String(localized: "Reps"), text: $row.targetReps, keyboard: .numberPad)
                IOSCompactField(
                    title: weightTitle,
                    text: $row.targetWeight,
                    keyboard: .decimalPad
                )
            }
        } else {
            setTargetsSummary
            Button("Satzvorgaben bearbeiten") { showingSetTargets = true }
            if !canChooseProgression {
                Text("Einzelne Satzvorgaben werden manuell gesteigert.").font(.geist(.caption)).thrymSecondaryText()
            }
        }
    }

    var progressionButton: some View {
        Button(action: onProgression) {
            HStack {
                let title = Label("Progression", systemImage: row.progression.scheme == .manual ? "minus.circle" : "chart.line.uptrend.xyaxis")
                let rule = Text(row.progression.scheme.summary).thrymSecondaryText()
                // A long rule moves below, or it would break inside a word.
                ViewThatFits(in: .horizontal) {
                    HStack { title; Spacer(); rule }
                    VStack(alignment: .leading, spacing: 4) { title; rule }
                }
                Spacer(minLength: 8)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!canChooseProgression)
    }

    /// Set by set, or one line per week where percentages, weeks or "as many as possible" come in.
    @ViewBuilder
    var setTargetsSummary: some View {
        if row.setTargets.contains(where: \.usesTrainingMaxFields) {
            VStack(alignment: .leading, spacing: 8) {
                ForEach(Array(IOSPlannedSetsText.lines(of: row.setTargets, unitSystem: unitSystem).enumerated()), id: \.offset) { _, line in
                    Text(line.unbroken).monospacedDigit().accessibilityLabel(line.spoken)
                }
                let references = row.setTargets.referencedExerciseIDs
                if !references.isEmpty {
                    Text("Prozent vom Trainingsmaximum: \(references.map(referenceName).formatted(.list(type: .and)))")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
            }
            .font(.geist(.subheadline))
            .padding(.vertical, 6)
        } else {
            ForEach(Array(row.setTargets.enumerated()), id: \.offset) { index, target in
                HStack {
                    Text("\(index + 1) · \(target.kind == "WARMUP" ? String(localized: "Aufwärmen") : target.kind == "BACKOFF" ? String(localized: "Backoff") : String(localized: "Arbeitssatz"))")
                    Spacer()
                    Text(targetText(target)).monospacedDigit()
                }.font(.geist(.subheadline)).padding(.vertical, 6)
            }
        }
    }

    func referenceName(_ id: Int64) -> String {
        exercises.first { $0.id == id }?.displayName ?? String(localized: "Übung nicht gefunden (ID \(id))")
    }

    /// "80 × 5"
    func targetText(_ target: ILPlannedSet) -> String {
        "\(targetWeightText(target.weightKg)) × \(target.reps)"
    }

    /// The bare number as in the fields; support with its unit, "−20 kg".
    func targetWeightText(_ kilograms: Double) -> String {
        let number = iosCompactLoadText(kilograms) { IOSNumber.format(IOSWeight.display(kg: $0, unit: unitSystem)) }
        return kilograms < 0 ? "\(number) \(IOSWeight.label(unitSystem))" : number
    }

    var defaultRestLabel: String {
        IOSPlanRestTime.defaultLabel(
            autoRestTimerEnabled: settings.state.autoRestTimerEnabled,
            defaultRestSeconds: settings.state.defaultRestTimeSeconds,
            format: settings.restTimeLabel
        )
    }

    var restValueLabel: String {
        row.restSeconds.map(settings.restTimeLabel) ?? defaultRestLabel
    }

    /// Always visible: "Pause … Standard (2 min)" or "Pause … 2 min 30 s".
    var restMenu: some View {
        Menu {
            Picker("Pause", selection: $row.restSeconds) {
                Text(defaultRestLabel).tag(Int?.none)
                ForEach(IOSPlanRestTime.options, id: \.self) { seconds in
                    Text(settings.restTimeLabel(seconds)).tag(Int?.some(seconds))
                }
            }
        } label: {
            HStack {
                Label("Pause", systemImage: "timer")
                Spacer()
                Text(restValueLabel)
                    .thrymSecondaryText()
                Image(systemName: "chevron.up.chevron.down")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Pause"))
        .accessibilityValue(Text(restValueLabel))
        .accessibilityIdentifier("plan-rest-menu")
    }
}

private struct IOSExercisePickerPresentation: Identifiable {
    let id = UUID()
}

private struct IOSExercisePickerSheet: View {
    let exercises: [ILExercise]
    let onSelect: (ILExercise) -> Void
    var body: some View {
        IOSWorkoutExercisePicker(exercises: exercises, excludedIDs: [], allowCreateCustom: true, onSelect: onSelect)
    }
}

private struct IOSProgressionEditorPresentation: Identifiable {
    let id: UUID
    let rowID: UUID
    let draft: IOSProgressionDraft
    let rules: IOSProgressionRules

    init(rowID: UUID, draft: IOSProgressionDraft, rules: IOSProgressionRules, targetReps: Int?) {
        id = rowID
        self.rowID = rowID
        self.draft = draft
        self.rules = rules
    let targetReps: Int?
    }
}

/// Which rules fit to the sets of an exercise.
enum IOSProgressionRules: Equatable {
    case equalSets
        self.targetReps = targetReps
    /// Sets in percent: "manual" or, if one of them uses the own training max, its two rules.
    case percent(ofOwnTrainingMax: Bool)
}

private struct IOSProgressionEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    let rules: IOSProgressionRules
    let unitSystem: String
    let onApply: (IOSProgressionDraft) -> Void
    @State private var draft: IOSProgressionDraft
    @State private var validationMessage: String?

    init(
    /// Of the exercise; nil while its field holds no number.
    let targetReps: Int?
        initialDraft: IOSProgressionDraft,
        rules: IOSProgressionRules,
        unitSystem: String,
        onApply: @escaping (IOSProgressionDraft) -> Void
    ) {
        self.rules = rules
        self.unitSystem = unitSystem
        self.onApply = onApply
        targetReps: Int?,
        _draft = State(initialValue: initialDraft)
    }

    var body: some View {
        self.targetReps = targetReps
        Form {
            Group {
                switch rules {
                case .equalSets:
                    Section("Schema") {
                        Picker("Regel", selection: Binding(get: { draft.scheme }, set: { draft.choose($0, targetReps: targetReps) })) {
                            ForEach(IOSProgressionScheme.selectable) { scheme in
                                Text(scheme.title).tag(scheme)
                            }
                        }
                        .pickerStyle(.navigationLink)

                        if draft.scheme == .manual { manualHint }
                    }
                case .percent(let ofOwnTrainingMax):
                    Section("Schema") {
                        ruleRow(.manual, title: IOSProgressionScheme.manual.title) { manualHint }
                    }
                    Section {
                        ForEach(IOSProgressionScheme.trainingMaxRules) { scheme in
                            ruleRow(scheme, title: scheme.trainingMaxMoment ?? scheme.title) {
                                Text(scheme == .trainingMaxCycle
                                    ? "Thrym schlägt am Ende aller Wochen ein neues Trainingsmaximum vor. Es steigt um einen Schritt, wenn du in jeder Woche die Mindestzahl schaffst."
                                    : "Thrym schlägt nach jedem Training ein neues Trainingsmaximum vor, je nachdem, wie viele Wiederholungen du im schwersten Satz mit Plus über das Minimum hinaus schaffst. Ohne Satz mit Plus steigt es um einen Schritt, wenn du alle Sätze schaffst.")
                                    .font(.geist(.footnote))
                                    .thrymSecondaryText()
                            }
                            .disabled(!ofOwnTrainingMax)
                        }
                    } header: {
                        Text("Trainingsmaximum")
                    } footer: {
                        if !ofOwnTrainingMax {
                            Text("Dafür braucht die Übung mindestens einen Satz in Prozent ihres eigenen Trainingsmaximums.")
                        }
                    }
                }

                if draft.scheme != .manual {
                    Section("Schritt") {
                        HStack {
                            TextField("Schritt", text: $draft.stepValue)
                                .keyboardType(.decimalPad)
                            // German still reads "Einheit"; the key keeps kg/lb apart from sessions.
                            Picker("Maßeinheit", selection: $draft.stepUnit) {
                                Text("kg").tag("KG")
                                Text("lb").tag("LB")
                            }
                            .pickerStyle(.segmented)
                            .frame(maxWidth: 150)
                        }

                        switch draft.scheme {
                        case .manual, .trainingMaxCycle, .trainingMaxAmrap:
                            EmptyView()
                        case .linear:
                            TextField("Erfolgreiche Einheiten vor der Steigerung", text: $draft.successThreshold)
                                .keyboardType(.numberPad)
                            Text("Alle Arbeitssätze müssen das Ziel erreichen. Deloads werden übersprungen; andere Lasten oder Ziele beginnen eine neue Bestätigung.")
                                .font(.geist(.footnote))
                                .thrymSecondaryText()
                        case .double:
                            TextField("Min-Reps", text: $draft.minReps)
                                .keyboardType(.numberPad)
                            TextField("Max-Reps", text: $draft.maxReps)
                                .keyboardType(.numberPad)
                        case .totalReps:
                            TextField("Ziel-Gesamtwiederholungen", text: $draft.totalReps)
                                .keyboardType(.numberPad)
                        case .rpeRir:
                            TextField("Ziel-RPE", text: $draft.targetRpe)
                                .keyboardType(.decimalPad)
                            TextField("RPE-Toleranz", text: $draft.rpeTolerance)
                                .keyboardType(.decimalPad)
                        }
                    }

                    if draft.scheme.isTrainingMax {
                        Section("Fehlerbehandlung") {
                            labelledNumber(
                                draft.scheme == .trainingMaxCycle
                                    ? String(localized: "Verfehlte Wochen bis zum Verringern")
                                    : String(localized: "Trainings ohne Steigerung bis zum Verringern"),
                                text: $draft.stallThreshold, keyboard: .numberPad
                            )
                            labelledNumber(String(localized: "Backoff in %"), text: $draft.backoffPercent, keyboard: .decimalPad)
                        }
                    } else {
                    Section("Fehlerbehandlung") {
                        TextField("Fehlerlimit", text: $draft.stallThreshold)
                            .keyboardType(.numberPad)
                        TextField("Backoff in %", text: $draft.backoffPercent)
                            .keyboardType(.decimalPad)
                        Text(IOSWeight.isImperial(unitSystem)
                            ? String(localized: "Auch 1,5-lb-Schritte sind möglich, etwa 4 → 5,5 → 7 lb.")
                            : String(localized: "Auch 1,5-kg-Schritte sind möglich, etwa 4 → 5,5 → 7 kg."))
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }
                    }
                }

                if let validationMessage {
                    Section {
                        Label(validationMessage, systemImage: "exclamationmark.triangle")
                            .foregroundStyle(.red)
                    }
                }
            }
            .thrymListRows()
        }
        .thrymScreenBackground()
        .navigationTitle("Progression")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("Abbrechen") { dismiss() }
                    .thrymToolbarDismiss()
            }
            ToolbarItem(placement: .confirmationAction) {
                Button("Übernehmen") {
                    switch draft.validatedConfig(targetReps: targetReps) {
                    case .failure(let validation): validationMessage = validation.message
                    case .success:
                        onApply(draft)
                        dismiss()
                    }
                }
            }
        }
    }
    private var manualHint: some View {
        Text("Manuelle Ziele werden ohne automatische Änderung fortgeführt.")
            .font(.geist(.footnote))
            .thrymSecondaryText()
    }

    private func ruleRow(_ scheme: IOSProgressionScheme, title: String, @ViewBuilder hint: () -> some View) -> some View {
        let isSelected = draft.scheme == scheme
        return Button { draft.choose(scheme) } label: {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .thrymAccentText()
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).foregroundStyle(.primary)
                    hint()
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    private func labelledNumber(_ label: String, text: Binding<String>, keyboard: UIKeyboardType) -> some View {
        HStack(spacing: 12) {
            Text(label).accessibilityHidden(true)
            Spacer(minLength: 0)
            TextField("–", text: text)
                .keyboardType(keyboard)
                .multilineTextAlignment(.trailing)
                .frame(width: 64)
                .accessibilityLabel(label)
        }
    }
}

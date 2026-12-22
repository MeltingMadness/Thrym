import Shared
import SwiftUI

/// The single sets of one exercise. Percentages, "as many as possible" and weeks are behind
/// "Erweitert"; what the sets already use stays visible without it. Leaving the sheet changes
/// nothing in the plan, but asks first when something was entered.
struct IOSSetTargetsEditor: View {
    @Environment(\.dismiss) private var dismiss
    let exercise: ILExercise?
    let exerciseID: Int64
    /// The whole catalog: for the names and to choose the exercise a percentage refers to.
    let exercises: [ILExercise]
    let unitSystem: String
    let onApply: ([ILPlannedSet]) -> Void

    @State private var draft: IOSSetTargetsDraft
    /// The form as opened; a state like `draft`, whose rows have ids of their own.
    @State private var initial: IOSSetTargetsDraft
    @State private var problem: IOSSetTargetsProblem?
    @State private var isAdvanced = false
    @State private var choosesReference = false

    init(
        exercise: ILExercise?,
        exerciseID: Int64,
        sets: [ILPlannedSet],
        exercises: [ILExercise],
        unitSystem: String,
        onApply: @escaping ([ILPlannedSet]) -> Void
    ) {
        self.exercise = exercise
        self.exerciseID = exerciseID
        self.exercises = exercises
        self.unitSystem = unitSystem
        self.onApply = onApply
        let draft = IOSSetTargetsDraft(sets: sets, category: exercise?.category ?? "", unitSystem: unitSystem)
        _draft = State(initialValue: draft)
        _initial = State(initialValue: draft)
    }

    private var category: String { exercise?.category ?? "" }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section { advancedToggle } header: {
                        if let exercise { Text(exercise.displayName).textCase(nil) }
                    } footer: {
                        if !isAdvanced, !draft.referenceIDs.isEmpty {
                            Text("Prozent vom Trainingsmaximum: \(referenceNames)")
                        }
                    }
                    if isAdvanced { advancedSections }
                    if draft.weekCount > 1 { weekTabs }
                    setsSection
                    if !draft.usesPercent {
                        Section { Text("Progression: Manuell · Jede Satzvorgabe bleibt einzeln editierbar.") }
                    }
                }
                .thrymListRows()
            }
            .scrollDismissesKeyboard(.interactively)
            .thrymScreenBackground()
            .navigationTitle("Satzvorgaben")
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: draft.hasChanges(since: initial)) { dismiss() }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Übernehmen", action: apply) }
            }
            // Below the list and not in it: there it would be out of sight with many sets.
            .safeAreaInset(edge: .bottom) {
                if let problem { problemBar(problem) }
            }
        }
        .onChange(of: draft.rows) { _, _ in problem = nil }
        .sheet(isPresented: $choosesReference) {
            IOSWorkoutExercisePicker(
                exercises: exercises
                    .filter { !$0.isArchived && IOSPlanExerciseDraft.hasExternalLoad(category: $0.category) }
                    .sortedByDisplayName(),
                excludedIDs: [],
                singleSelection: true
            ) { picked in
                draft.useReference(picked.id == exerciseID ? nil : picked.id)
            }
        }
    }

    private func problemBar(_ problem: IOSSetTargetsProblem) -> some View {
        Label(problem.message, systemImage: "exclamationmark.triangle.fill")
            .font(.geist(.footnote))
            .foregroundStyle(.red)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(.bar)
    }

    private func apply() {
        switch draft.targets(ownExerciseID: exerciseID, unitSystem: unitSystem) {
        case .success(let targets):
            onApply(targets)
            dismiss()
        case .failure(let found):
            if let week = found.week, draft.weekCount > 1 { draft.selectedWeek = week }
            problem = found
            AccessibilityNotification.Announcement(found.message).post()
        }
    }

    // MARK: - Erweitert

    private var advancedToggle: some View {
        Button { isAdvanced.toggle() } label: {
            HStack {
                Text("Erweitert").foregroundStyle(.primary)
                Spacer(minLength: 8)
                IOSMetaPlanChevron(isExpanded: isAdvanced)
            }
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(IOSMetaPlanChevron.spokenState(isAdvanced))
        .accessibilityIdentifier("set-targets-advanced")
    }

    @ViewBuilder
    private var advancedSections: some View {
        if draft.usesPercent || IOSPlanExerciseDraft.hasExternalLoad(category: category) {
            Section {
                option(String(localized: "Festes Gewicht"), isSelected: !draft.usesPercent) { draft.usePercent(false) }
                option(String(localized: "Prozent vom Trainingsmaximum"), isSelected: draft.usesOnlyPercent) {
                    draft.usePercent(true)
                }
            } header: {
                Text("Gewicht angeben als")
            } footer: {
                if draft.usesPercent {
                    Text("Das Trainingsmaximum ist das Gewicht, mit dem dein Programm rechnet. Es liegt etwas unter deinem Maximum für eine Wiederholung.")
                }
            }
        }
        if draft.usesPercent {
            Section {
                option(String(localized: "Diese Übung"), isSelected: draft.referenceIDs.isEmpty) { draft.useReference(nil) }
                option(
                    draft.referenceIDs.isEmpty ? String(localized: "Andere Übung") : referenceNames,
                    isSelected: !draft.referenceIDs.isEmpty,
                    opensList: true
                ) { choosesReference = true }
            } header: {
                Text("Rechnet mit")
            } footer: {
                Text("Wähle eine andere Übung, wenn sich das Gewicht nach ihr richten soll, etwa Sumo Kreuzheben nach Kreuzheben.")
            }
        }
        Section {
            Button("Woche hinzufügen", systemImage: "plus") { draft.addWeek() }
                .disabled(!draft.canAddWeek)
            if draft.weekCount > 1 {
                Button("Woche \(draft.selectedWeek) entfernen", systemImage: "trash", role: .destructive) {
                    draft.removeWeek(draft.selectedWeek)
                }
            }
        } header: {
            Text("Wochen")
        } footer: {
            VStack(alignment: .leading, spacing: 4) {
                if draft.weekCount > 1 {
                    Text("Nur ein Meta-Plan zählt die Wochen weiter. Ohne ihn fragt Thrym bei jedem Start nach der Woche.")
                }
                Text("Übernimmt die Sätze der letzten Woche.")
            }
        }
    }

    private var referenceNames: String {
        draft.referenceIDs
            .map { id in exercises.first { $0.id == id }?.displayName ?? String(localized: "Übung nicht gefunden (ID \(id))") }
            .formatted(.list(type: .and))
    }

    private func option(_ title: String, isSelected: Bool, opensList: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .thrymAccentText()
                    .accessibilityHidden(true)
                Text(title).foregroundStyle(.primary).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                if opensList {
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .thrymSecondaryText()
                        .accessibilityHidden(true)
                }
            }
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }

    // MARK: - Sätze

    private var weekTabs: some View {
        Section {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(1...draft.weekCount, id: \.self) { week in
                            ThrymFilterChip(title: String(localized: "Woche \(week)"), isSelected: draft.selectedWeek == week) {
                                draft.selectedWeek = week
                            }
                            .id(week)
                        }
                    }
                }
                .onAppear { proxy.scrollTo(draft.selectedWeek) }
                .onChange(of: draft.selectedWeek) { _, week in proxy.scrollTo(week) }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel("Wochen")
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
            .listRowSeparator(.hidden)
        }
    }

    private var setsSection: some View {
        Section {
            ForEach(draft.visibleRows) { row in
                setRow(row)
            }
            .onDelete { offsets in
                let visible = draft.visibleRows
                draft.remove(Set(offsets.map { visible[$0].id }))
            }
            Button("+ Arbeitssatz") { draft.addWorkSet(category: category) }.disabled(!draft.canAddSet)
            Button("+ Aufwärmsatz") { draft.addWarmUp(category: category) }.disabled(!draft.canAddSet)
        } header: {
            Text("Satz / Typ · Gewicht · Wiederholungen")
        } footer: {
            if isAdvanced {
                Text("Die eingetragene Zahl ist dann das Minimum. Im Training steht sie mit einem Plus, etwa 3+.")
            }
        }
    }

    private func setRow(_ row: IOSSetDraft) -> some View {
        let value = Binding(get: { draft[row.id] ?? row }, set: { draft[row.id] = $0 })
        return VStack(alignment: .leading) {
            Picker("Typ", selection: value.kind) {
                Text("Aufwärmen").tag("WARMUP")
                Text("Arbeitssatz").tag("NORMAL")
                Text("Backoff").tag("BACKOFF")
            }
            // Only worth saying next to sets that differ by week.
            if draft.weekCount > 1, row.week == nil {
                Text("Jede Woche").font(.geist(.caption)).thrymSecondaryText()
            }
            HStack(alignment: .bottom) {
                if row.usesPercent {
                    IOSCompactField(
                        title: "%", spoken: String(localized: "Prozent vom Trainingsmaximum"),
                        text: value.percent, keyboard: .decimalPad
                    )
                } else {
                    IOSCompactField(
                        title: row.weightEntry.assistance
                            ? row.weightEntry.shortLabel(addedLoad: true, unitSystem: unitSystem)
                            : IOSWeight.label(unitSystem),
                        text: value.weight,
                        keyboard: .decimalPad
                    )
                }
                IOSCompactField(
                    title: String(localized: "Wdh."),
                    spoken: row.amrap
                        ? "\(String(localized: "Wdh.")), \(String(localized: "So viele Wiederholungen wie möglich"))" : nil,
                    suffix: row.amrap ? "+" : nil,
                    text: value.reps,
                    keyboard: .numberPad
                )
            }
            if isAdvanced, row.isWorkSet {
                Toggle("So viele Wiederholungen wie möglich", isOn: value.amrap)
                    .font(.geist(.subheadline))
            }
        }
    }
}

/// A short number field with its label above it.
struct IOSCompactField: View {
    let title: String
    /// What VoiceOver says where the label is only a symbol.
    var spoken: String?
    /// Behind the number, like the plus of "3+".
    var suffix: String?
    @Binding var text: String
    let keyboard: UIKeyboardType

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.geist(.caption))
                .thrymSecondaryText()
            HStack(spacing: 4) {
                TextField(title, text: $text)
                    .keyboardType(keyboard)
                    .textFieldStyle(.roundedBorder)
                    .frame(minWidth: 62)
                    .multilineTextAlignment(.center)
                    .accessibilityLabel(spoken ?? title)
                if let suffix { Text(suffix).accessibilityHidden(true) }
            }
        }
    }
}

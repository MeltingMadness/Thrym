import SwiftUI

/// Everything a start has to ask, one question after the other: the program, the week, the
/// training maxes. Until the last tap nothing is stored; "Abbrechen" leaves everything as it was.
struct IOSWorkoutStartSheet: View {
    let request: IOSWorkoutStartRequest
    let onStarted: () -> Void

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var preparation: ILWorkoutStartPreparation
    @State private var metaPlanID: Int64?
    @State private var week: Int?
    @State private var selectedProgramID: Int64?
    @State private var selectedWeek: Int
    @State private var drafts: [IOSTrainingMaxDraft] = []
    @State private var share = IOSTrainingMaxShare.usual
    @State private var isWorking = false
    @State private var error: String?
    @State private var problem: IOSTrainingMaxFields.Problem?
    @FocusState private var focus: IOSTrainingMaxFields.Field?

    init(request: IOSWorkoutStartRequest, onStarted: @escaping () -> Void) {
        self.request = request
        self.onStarted = onStarted
        _preparation = State(initialValue: request.preparation)
        _metaPlanID = State(initialValue: request.metaPlanID)
        _selectedProgramID = State(initialValue: request.preparation.programIds.first)
        _selectedWeek = State(initialValue: request.preparation.week ?? 1)
    }

    var body: some View {
        IOSTrainingMaxSheetFrame(
            title: title,
            actionTitle: startsNext ? String(localized: "Training starten") : String(localized: "Weiter"),
            isWorking: isWorking,
            hasChanges: drafts.contains(where: \.hasTypedInput),
            error: error,
            focus: $focus,
            onCancel: { dismiss() },
            onConfirm: { Task { await confirm() } }
        ) {
            if !preparation.programIds.isEmpty {
                programChoice
            } else if preparation.chooseWeek {
                weekChoice
            } else {
                trainingMaxes
            }
        }
        .onAppear { fillDrafts() }
    }

    private var title: String {
        if !preparation.programIds.isEmpty { return String(localized: "Programm wählen") }
        return preparation.chooseWeek ? String(localized: "Woche wählen") : String(localized: "Trainingsmaximum")
    }

    /// The answer on screen is the last one.
    private var startsNext: Bool { next?.asks != true }

    /// What is left to ask after the choice on screen; nil on the training max page.
    private var next: ILWorkoutStartPreparation? {
        if !preparation.programIds.isEmpty {
            return store.startPreparation(planId: request.planID, metaPlanId: selectedProgramID)
        }
        guard preparation.chooseWeek else { return nil }
        return store.startPreparation(planId: request.planID, metaPlanId: metaPlanID, week: selectedWeek)
    }

    // MARK: - Pages

    private var programChoice: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Dieser Plan gehört zu mehreren Programmen. Für welches soll das Training zählen?")
                .font(.geist(.subheadline))
            let statuses = store.programStatuses
            ForEach(preparation.programIds, id: \.self) { id in
                let status = statuses.first { $0.metaPlanId == id }
                IOSChoiceRow(
                    title: store.data?.metaTrainingPlans.first { $0.id == id }?.name ?? "",
                    detail: status.flatMap { $0.weekCount > 1 ? String(localized: "Woche \($0.week)") : nil },
                    isSelected: selectedProgramID == id
                ) { selectedProgramID = id }
            }
        }
    }

    private var weekChoice: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Dieser Plan hat für jede Woche eigene Sätze. Vorgewählt ist die Woche nach deinem letzten Training.")
                .font(.geist(.subheadline))
            ForEach(1...max(1, preparation.weekCount), id: \.self) { number in
                IOSChoiceRow(
                    title: String(localized: "Woche \(number)"),
                    detail: nil,
                    isSelected: selectedWeek == number
                ) { selectedWeek = number }
            }
        }
    }

    private var trainingMaxes: some View {
        VStack(alignment: .leading, spacing: 16) {
            VStack(alignment: .leading, spacing: 8) {
                Text("Das Trainingsmaximum ist das Gewicht, mit dem dein Programm rechnet. Es liegt etwas unter deinem Maximum für eine Wiederholung.")
                Text("Thrym berechnet daraus die Gewichte aller Sätze. Du kannst den Wert jederzeit ändern.")
            }
            .font(.geist(.subheadline))
            IOSTrainingMaxFields(drafts: $drafts, share: $share, focus: $focus, unitSystem: store.unitSystem, problem: $problem)
        }
    }

    // MARK: - Steps

    /// One card per missing exercise, in the order of the plan.
    private func fillDrafts() {
        guard drafts.map(\.exerciseID) != preparation.missingExerciseIds, let data = store.data else { return }
        drafts = preparation.missingExerciseIds.map { id in
            IOSTrainingMaxDraft(
                exerciseID: id,
                name: data.exerciseName(id),
                dependents: data.exerciseNames(calculatingWith: id, planID: request.planID),
                suggestions: store.firstTrainingMaxes(exerciseID: id),
                share: share,
                unitSystem: store.unitSystem
            )
        }
    }

    private func confirm() async {
        guard !isWorking else { return }
        error = nil
        if !preparation.programIds.isEmpty {
            metaPlanID = selectedProgramID
        } else if preparation.chooseWeek {
            week = selectedWeek
        } else {
            await saveAndStart()
            return
        }
        if let next = store.startPreparation(planId: request.planID, metaPlanId: metaPlanID, week: week), next.asks {
            preparation = next
            selectedWeek = next.week ?? 1
            fillDrafts()
        } else {
            isWorking = true
            await start()
            isWorking = false
        }
    }

    private func saveAndStart() async {
        let values = drafts.map { ($0, $0.valueKg(share: share, unitSystem: store.unitSystem)) }
        if let missing = values.first(where: { $0.1 == nil })?.0 {
            let typed = missing.mode == .direct && !missing.valueText.trimmingCharacters(in: .whitespaces).isEmpty
            problem = .init(exerciseID: missing.exerciseID, message: typed
                ? ilSharedMessage("Das ist kein gültiges Trainingsmaximum.")
                : String(localized: "Trag für jede Übung ein Trainingsmaximum ein."))
            focus = missing.missingField
            return
        }
        isWorking = true
        defer { isWorking = false }
        guard await store.setTrainingMaxes(values.compactMap { draft, value in value.map { (draft.exerciseID, $0) } }) else {
            error = String(localized: "Das Trainingsmaximum konnte nicht gespeichert werden.")
            store.errorMessage = nil
            return
        }
        await start()
    }

    private func start() async {
        if await store.startWorkout(name: request.name, planId: request.planID, metaPlanId: metaPlanID, week: week) {
            onStarted()
        } else {
            error = store.errorMessage ?? String(localized: "Plan konnte nicht gestartet werden.")
            store.errorMessage = nil
        }
    }
}

/// One option of a short list, with a radio mark.
struct IOSChoiceRow: View {
    let title: String
    let detail: String?
    let isSelected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ThrymCard {
                HStack(spacing: 12) {
                    Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                        .font(.title3)
                        .thrymAccentText()
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title).font(.geist(.headline)).foregroundStyle(.primary)
                        if let detail { Text(detail).font(.geist(.footnote)).thrymSecondaryText() }
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
    }
}

extension View {
    /// Shows the questions of a start on this screen, see `IOSTrainingStore.requestWorkoutStart`.
    func workoutStartSheet(host: IOSWorkoutStartRequest.Host, onStarted: @escaping () -> Void = {}) -> some View {
        modifier(IOSWorkoutStartSheetModifier(host: host, onStarted: onStarted))
    }
}

private struct IOSWorkoutStartSheetModifier: ViewModifier {
    @Environment(IOSTrainingStore.self) private var store
    let host: IOSWorkoutStartRequest.Host
    let onStarted: () -> Void

    func body(content: Content) -> some View {
        content.sheet(item: Binding(
            get: { store.startRequest.flatMap { $0.host == host ? $0 : nil } },
            set: { if $0 == nil, store.startRequest?.host == host { store.startRequest = nil } }
        )) { request in
            IOSWorkoutStartSheet(request: request) {
                store.startRequest = nil
                onStarted()
            }
        }
    }
}

extension ILTrainingData {
    /// Names of the exercises in the plan whose sets calculate with the training max of `exerciseID`.
    func exerciseNames(calculatingWith exerciseID: Int64, planID: Int64) -> [String] {
        var names: [String] = []
        for exercise in planExercises.filter({ $0.planId == planID }).sorted(by: { $0.orderIndex < $1.orderIndex })
        where exercise.exerciseId != exerciseID
            && exercise.setTargets.contains(where: { $0.percentOfExerciseId == exerciseID }) {
            let name = exerciseName(exercise.exerciseId)
            if !names.contains(name) { names.append(name) }
        }
        return names
    }
}

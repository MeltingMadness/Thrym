import Shared
import SwiftUI

/// Share of the one-rep max a training max starts with.
enum IOSTrainingMaxShare: Double, CaseIterable, Identifiable {
    case careful = 85
    case usual = 90

    var id: Double { rawValue }
}

/// The training max of one exercise while it is entered: typed directly or calculated from a set.
struct IOSTrainingMaxDraft: Identifiable, Equatable {
    enum Mode: Hashable { case direct, fromSet }

    let exerciseID: Int64
    let name: String
    /// Exercises of the plan that calculate with this one ("Sumo Kreuzheben rechnet mit Kreuzheben").
    var dependents: [String] = []
    /// The value to offer, by share. In a correction it is the same for both.
    let suggestions: [IOSTrainingMaxShare: Double]
    /// Whether the offered value comes from recorded sets; a correction offers something else.
    var suggestionIsFromSets = true
    var mode: Mode = .direct
    var valueText = ""
    var weightText = ""
    var repsText = ""
    /// The offered value as it was filled in. Left untouched it is stored exactly, not as the
    /// rounded number of the field.
    private var offered: Offer?

    private struct Offer: Equatable {
        let text: String
        let kilograms: Double
    }

    var id: Int64 { exerciseID }

    init(
        exerciseID: Int64,
        name: String,
        dependents: [String] = [],
        suggestions: [IOSTrainingMaxShare: Double],
        suggestionIsFromSets: Bool = true,
        share: IOSTrainingMaxShare = .usual,
        unitSystem: String
    ) {
        self.exerciseID = exerciseID
        self.name = name
        self.dependents = dependents
        self.suggestions = suggestions
        self.suggestionIsFromSets = suggestionIsFromSets
        offer(share: share, unitSystem: unitSystem)
    }

    /// Fills in the suggestion for `share`, unless the user typed a value.
    mutating func offer(share: IOSTrainingMaxShare, unitSystem: String) {
        guard valueText.isEmpty || showsOffer, let kilograms = suggestions[share] else { return }
        let text = IOSNumber.format(IOSWeight.display(kg: kilograms, unit: unitSystem))
        valueText = text
        offered = Offer(text: text, kilograms: kilograms)
    }

    /// The direct field still shows the offered value.
    var showsOffer: Bool { offered != nil && offered?.text == valueText }

    /// Whether the share changes anything here. For a typed value it does not, and offering it
    /// would look as if it were applied to that value.
    var usesShare: Bool { mode == .fromSet || (suggestionIsFromSets && !suggestions.isEmpty) }

    /// The value to store; nil while something is missing or out of range.
    func valueKg(share: IOSTrainingMaxShare, unitSystem: String) -> Double? {
        let kilograms: Double?
        switch mode {
        case .direct:
            if let offered, offered.text == valueText {
                kilograms = offered.kilograms
            } else {
                kilograms = IOSNumber.parse(valueText).map { IOSWeight.kilograms(value: $0, unit: unitSystem) }
            }
        case .fromSet:
            guard let weight = IOSNumber.parse(weightText), weight > 0,
                  let reps = IOSNumber.parseInt(repsText), (1...1_000).contains(reps) else { return nil }
            kilograms = TrainingMaxWeights.shared.firstTrainingMaxKg(
                weightKg: IOSWeight.kilograms(value: weight, unit: unitSystem),
                reps: Int32(reps),
                sharePercent: share.rawValue,
                unit: IOSWeight.isImperial(unitSystem) ? .imperial : .metric
            )?.doubleValue
        }
        guard let kilograms,
              PlannedSets.shared.isValidTrainingMaxKg(valueKg: KotlinDouble(double: kilograms)) else { return nil }
        return kilograms
    }
}

/// The fields for one or more training maxes, used before a start and for a correction.
struct IOSTrainingMaxFields: View {
    enum Field: Hashable {
        case value(Int64)
        case weight(Int64)
        case reps(Int64)
    }

    struct Problem: Equatable {
        let exerciseID: Int64
        let message: String
    }

    @Binding var drafts: [IOSTrainingMaxDraft]
    @Binding var share: IOSTrainingMaxShare
    let focus: FocusState<Field?>.Binding
    let unitSystem: String
    /// What is wrong with the value of one exercise; shown in its card, next to the keyboard.
    @Binding var problem: Problem?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            if drafts.contains(where: \.usesShare) { shareCard }
            ForEach($drafts) { $draft in card($draft) }
        }
        .onChange(of: drafts) { _, _ in problem = nil }
        .onChange(of: problem) { _, problem in
            if let problem { AccessibilityNotification.Announcement(problem.message).post() }
        }
        .onChange(of: share) { _, share in
            for index in drafts.indices { drafts[index].offer(share: share, unitSystem: unitSystem) }
        }
    }

    private var shareCard: some View {
        ThrymCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("Anteil an deinem Maximum").font(.geist(.headline))
                Picker("Anteil an deinem Maximum", selection: $share) {
                    ForEach(IOSTrainingMaxShare.allCases) { share in
                        Text(IOSTrainingMaxText.percent(share.rawValue)).tag(share)
                    }
                }
                .pickerStyle(.segmented)
                Text("90 Prozent ist üblich. 85 Prozent ist vorsichtiger und passt für den Einstieg, etwa bei 5-3-1 für Einsteiger.")
                    .font(.geist(.footnote))
                    .thrymSecondaryText()
            }
        }
    }

    private func card(_ draft: Binding<IOSTrainingMaxDraft>) -> some View {
        let value = draft.wrappedValue
        return ThrymCard {
            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(value.name)
                        .font(.geist(.headline))
                        .accessibilityAddTraits(.isHeader)
                    ForEach(value.dependents, id: \.self) { dependent in
                        Text("\(dependent) rechnet mit \(value.name)")
                            .font(.geist(.footnote))
                            .thrymSecondaryText()
                    }
                }
                modePicker(draft)
                switch value.mode {
                case .direct: directFields(draft)
                case .fromSet: setFields(draft)
                }
                if let problem, problem.exerciseID == value.exerciseID {
                    Label(problem.message, systemImage: "exclamationmark.triangle.fill")
                        .font(.geist(.footnote))
                        .foregroundStyle(.red)
                }
            }
        }
    }

    @ViewBuilder
    private func modePicker(_ draft: Binding<IOSTrainingMaxDraft>) -> some View {
        let picker = Picker(draft.wrappedValue.name, selection: draft.mode) {
            Text("Direkt eingeben").tag(IOSTrainingMaxDraft.Mode.direct)
            Text("Gewicht × Wiederholungen").tag(IOSTrainingMaxDraft.Mode.fromSet)
        }
        // Two long names side by side only fit while the text is small.
        if dynamicTypeSize >= .xLarge {
            menu(picker)
        } else {
            ViewThatFits(in: .horizontal) {
                picker.pickerStyle(.segmented)
                menu(picker)
            }
        }
    }

    /// The button of a menu has its own inset; without it the text lines up with the card.
    private func menu(_ picker: some View) -> some View {
        picker.pickerStyle(.menu).labelsHidden().frame(minHeight: 44).padding(.leading, -12)
    }

    @ViewBuilder
    private func directFields(_ draft: Binding<IOSTrainingMaxDraft>) -> some View {
        let value = draft.wrappedValue
        let unit = IOSWeight.label(unitSystem)
        numberField(
            String(localized: "Trainingsmaximum"),
            unit: unit,
            spoken: String(localized: "Trainingsmaximum für \(value.name) in \(unit)"),
            text: draft.valueText,
            field: .value(value.exerciseID),
            keyboard: .decimalPad
        )
        if value.suggestionIsFromSets {
            if value.showsOffer {
                note("Vorschlag aus deinen bisherigen Sätzen")
            } else if value.suggestions.isEmpty, value.valueText.isEmpty {
                note("Noch keine passenden Sätze. Trag einen Wert ein oder rechne ihn aus einem Satz aus.")
            }
        }
    }

    @ViewBuilder
    private func setFields(_ draft: Binding<IOSTrainingMaxDraft>) -> some View {
        let value = draft.wrappedValue
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12))
            : AnyLayout(HStackLayout(alignment: .bottom, spacing: 12))
        let weightLabel = String(localized: "Gewicht (\(IOSWeight.label(unitSystem)))")
        let repsLabel = String(localized: "Wiederholungen")
        layout {
            numberField(
                weightLabel, spoken: "\(value.name), \(weightLabel)", text: draft.weightText,
                field: .weight(value.exerciseID), keyboard: .decimalPad
            )
            numberField(
                repsLabel, spoken: "\(value.name), \(repsLabel)", text: draft.repsText,
                field: .reps(value.exerciseID), keyboard: .numberPad
            )
        }
        if let kilograms = value.valueKg(share: share, unitSystem: unitSystem) {
            Text("Ergibt ein Trainingsmaximum von \(IOSTrainingMaxText.weight(kilograms, unitSystem: unitSystem))")
                .font(.geist(.subheadline, weight: .semibold))
        }
        note("Nimm einen schweren Satz, den du sauber geschafft hast, am besten mit 1 bis 8 Wiederholungen.")
    }

    private func note(_ text: LocalizedStringKey) -> some View {
        Text(text)
            .font(.geist(.footnote))
            .thrymSecondaryText()
            .fixedSize(horizontal: false, vertical: true)
    }

    private func numberField(
        _ label: String,
        unit: String? = nil,
        spoken: String,
        text: Binding<String>,
        field: Field,
        keyboard: UIKeyboardType
    ) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(label)
                .font(.geist(.caption))
                .thrymSecondaryText()
                .accessibilityHidden(true)
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                TextField("–", text: text)
                    .keyboardType(keyboard)
                    .textContentType(.none)
                    .textFieldStyle(.roundedBorder)
                    .font(.geist(.title3).monospacedDigit())
                    .frame(minHeight: 44)
                    .focused(focus, equals: field)
                    .accessibilityLabel(spoken)
                if let unit { Text(unit).thrymSecondaryText().accessibilityHidden(true) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension IOSTrainingMaxDraft {
    /// Whether leaving the form would lose something the user typed.
    var hasTypedInput: Bool {
        !(valueText.isEmpty || showsOffer) || !weightText.isEmpty || !repsText.isEmpty
    }

    /// The first field to fill in when the value is missing.
    var missingField: IOSTrainingMaxFields.Field {
        switch mode {
        case .direct: return .value(exerciseID)
        case .fromSet:
            return (IOSNumber.parse(weightText) ?? 0) > 0 ? .reps(exerciseID) : .weight(exerciseID)
        }
    }
}

/// The frame every sheet about the training max shares: title, explanation, one main action.
struct IOSTrainingMaxSheetFrame<Content: View>: View {
    let title: String
    let actionTitle: String
    let isWorking: Bool
    /// "Abbrechen" and swiping down then ask first.
    var hasChanges = false
    let error: String?
    let focus: FocusState<IOSTrainingMaxFields.Field?>.Binding
    let onCancel: () -> Void
    let onConfirm: () -> Void
    @ViewBuilder let content: Content

    @Environment(\.thrymAppearance) private var appearance

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        content
                        if let error {
                            Label(error, systemImage: "exclamationmark.triangle.fill")
                                .font(.geist(.footnote))
                                .foregroundStyle(.red)
                                .id("error")
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(16)
                }
                .scrollDismissesKeyboard(.interactively)
                .onChange(of: error) { _, error in
                    guard let error else { return }
                    proxy.scrollTo("error", anchor: .bottom)
                    AccessibilityNotification.Announcement(error).post()
                }
            }
            .thrymScreenBackground()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: hasChanges, isBusy: isWorking, onDismiss: onCancel)
            .toolbar {
                ToolbarItemGroup(placement: .keyboard) {
                    if focus.wrappedValue != nil {
                        Spacer()
                        Button("Fertig") { focus.wrappedValue = nil }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                // "Fertig" over the keyboard would cover the button; there is little room as well.
                if focus.wrappedValue == nil {
                    Group {
                        if appearance == .liquidGlass {
                            Button(actionTitle, action: onConfirm)
                                .buttonStyle(IOSWorkoutGlassPrimaryButtonStyle())
                        } else {
                            Button(action: onConfirm) {
                                Text(actionTitle).frame(maxWidth: .infinity).padding(.vertical, 7)
                            }
                            .buttonStyle(.borderedProminent)
                            .thrymButtonText()
                        }
                    }
                    .disabled(isWorking)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .background(.bar)
                }
            }
        }
    }
}

/// Changes the training max of one exercise: from a suggestion ("Anpassen") or from the list of a
/// program. Leaving the sheet stores nothing.
struct IOSTrainingMaxSheet: View {
    let exerciseID: Int64
    let name: String
    let unitSystem: String
    var onSaved: () -> Void = {}

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var drafts: [IOSTrainingMaxDraft]
    @State private var share = IOSTrainingMaxShare.usual
    @State private var isSaving = false
    @State private var error: String?
    @State private var problem: IOSTrainingMaxFields.Problem?
    @FocusState private var focus: IOSTrainingMaxFields.Field?

    /// `startKg` is the value the field starts with. Without one `offers` has the values from
    /// recorded sets; if that is empty as well, so is the field.
    init(
        exerciseID: Int64,
        name: String,
        dependents: [String] = [],
        startKg: Double?,
        offers: [IOSTrainingMaxShare: Double] = [:],
        unitSystem: String,
        onSaved: @escaping () -> Void = {}
    ) {
        self.exerciseID = exerciseID
        self.name = name
        self.unitSystem = unitSystem
        self.onSaved = onSaved
        let suggestions = startKg.map { value in
            Dictionary(uniqueKeysWithValues: IOSTrainingMaxShare.allCases.map { ($0, value) })
        }
        _drafts = State(initialValue: [IOSTrainingMaxDraft(
            exerciseID: exerciseID,
            name: name,
            dependents: dependents,
            suggestions: suggestions ?? offers,
            suggestionIsFromSets: startKg == nil,
            unitSystem: unitSystem
        )])
    }

    var body: some View {
        IOSTrainingMaxSheetFrame(
            title: String(localized: "Trainingsmaximum"),
            actionTitle: String(localized: "Speichern"),
            isWorking: isSaving,
            hasChanges: drafts.contains(where: \.hasTypedInput),
            error: error,
            focus: $focus,
            onCancel: { dismiss() },
            onConfirm: { Task { await save() } }
        ) {
            Text("Das Trainingsmaximum ist das Gewicht, mit dem dein Programm rechnet. Es liegt etwas unter deinem Maximum für eine Wiederholung.")
                .font(.geist(.subheadline))
                .thrymSecondaryText()
            IOSTrainingMaxFields(
                drafts: $drafts, share: $share, focus: $focus, unitSystem: unitSystem, problem: $problem
            )
        }
    }

    private func save() async {
        guard !isSaving, let draft = drafts.first else { return }
        guard let value = draft.valueKg(share: share, unitSystem: unitSystem) else {
            problem = .init(exerciseID: exerciseID, message: ilSharedMessage("Das ist kein gültiges Trainingsmaximum."))
            focus = draft.missingField
            return
        }
        error = nil
        isSaving = true
        defer { isSaving = false }
        if await store.setTrainingMaxes([(exerciseID, value)]) {
            onSaved()
            dismiss()
        } else {
            error = String(localized: "Das Trainingsmaximum konnte nicht gespeichert werden.")
            store.errorMessage = nil
        }
    }
}

import SwiftUI

struct IOSWorkoutSetEditorContext: Identifiable {
    let id: String
    let sessionID: Int64
    let row: IOSWorkoutExerciseRow
    let existingSet: ILWorkoutSet?
    let defaultSetType: IOSWorkoutSetType
    let suggestedWeightKg: Double?
    let intention: ILSetIntention

    init(
        id: String,
        sessionID: Int64,
        row: IOSWorkoutExerciseRow,
        existingSet: ILWorkoutSet?,
        defaultSetType: IOSWorkoutSetType,
        suggestedWeightKg: Double? = nil,
        intention: ILSetIntention = .unknown
    ) {
        self.id = id
        self.sessionID = sessionID
        self.row = row
        self.existingSet = existingSet
        self.defaultSetType = defaultSetType
        self.suggestedWeightKg = suggestedWeightKg
        self.intention = intention
    }
}

struct IOSWorkoutSetEditor: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var settings: IOSSettingsViewModel

    let context: IOSWorkoutSetEditorContext
    let onSave: (ILWorkoutSet, ILSetIntention) async -> Bool
    /// Deletes the edited set; offered by the short correction of the simple workout view.
    let onDelete: ((ILWorkoutSet) -> Void)?

    @State private var repsText: String
    @State private var weightText: String
    /// The three weights when `usesLoadDistribution`; filled in the user's unit on appear.
    @State private var loadInput = IOSLoadPartsInput()
    /// `loadInput` as prefilled: a field left as it was keeps the exact kg of `initialLoadParts`.
    @State private var initialLoadInput = IOSLoadPartsInput()
    private let initialLoadParts: ILLoadParts
    /// Whether `weightText` is a load or the support; fixed by the prefilled weight.
    private let weightEntry: IOSWeightEntry
    /// The exact kg behind the prefilled weight; the field shows them rounded, in the user's unit.
    private let initialWeightKg: Double
    @State private var intensityText: String
    @State private var setType: IOSWorkoutSetType
    @State private var intention: ILSetIntention
    @State private var errorMessage: String?
    @State private var isSaving = false
    @State private var didApplyEnvironmentDefaults = false
    /// The fields as prefilled; see `IOSWorkoutSimpleCorrection.value`.
    @State private var initialWeightText = ""
    @State private var initialIntensityText = ""
    /// All fields as prefilled, to ask before entries are lost; nil until then.
    @State private var initialEntry: Entry?

    private struct Entry: Equatable {
        let weight: String
        let load: IOSLoadPartsInput
        let reps: String
        let intensity: String
        let setType: IOSWorkoutSetType
        let intention: ILSetIntention
    }

    private var entry: Entry {
        Entry(weight: weightText, load: loadInput, reps: repsText, intensity: intensityText, setType: setType, intention: intention)
    }

    init(
        context: IOSWorkoutSetEditorContext,
        onSave: @escaping (ILWorkoutSet, ILSetIntention) async -> Bool,
        onDelete: ((ILWorkoutSet) -> Void)? = nil
    ) {
        self.context = context
        self.onSave = onSave
        self.onDelete = onDelete

        let existing = context.existingSet
        let initialWeight = existing?.weightKg ?? context.suggestedWeightKg ?? context.row.defaultWeightKg
        initialWeightKg = initialWeight
        weightEntry = IOSWeightEntry(category: context.row.exercise.category, prefilledKg: initialWeight)
        _repsText = State(initialValue: existing.map { String($0.reps) } ??
            (context.row.amrapMinimum == nil ? String(max(1, context.row.targetReps)) : ""))
        _weightText = State(initialValue: IOSWeightEntry.text(kilograms: initialWeight, unitSystem: "METRIC"))
        _intensityText = State(initialValue: existing.flatMap {
            iosWorkoutFormatIntensity(storedRPE: $0.rpe, intensitySystem: "RPE")
        } ?? "")
        _setType = State(initialValue: existing.map(resolvedIOSWorkoutSetType) ?? context.defaultSetType)
        // A stored set shows its own distribution, or its total in "Ladung Mitte"; a new one follows
        // the shared prefill rule. A coach weight is not spread over the positions.
        initialLoadParts = existing.map { $0.loadParts ?? ILLoadParts(topKg: 0, midKg: $0.weightKg, bottomKg: 0) }
            ?? context.row.defaultLoadParts
        _intention = State(initialValue: context.intention)
    }

    private var intensitySystem: String {
        iosWorkoutEffectiveIntensitySystem(
            configuredSystem: settings.state.intensitySystem,
            planTarget: context.row.progressionTarget
        )
    }

    private var unitSystem: String { settings.state.unitSystem.uppercased() }

    private var isEditing: Bool { context.existingSet != nil }

    /// Simple workout view: a correction shows weight, reps and "Löschen" only. A new extra set
    /// keeps the full sheet.
    private var isSimpleCorrection: Bool { isEditing && settings.state.usesSimpleWorkoutLogging }

    private var showsIntensity: Bool {
        guard isSimpleCorrection, let existing = context.existingSet else { return intensitySystem != "OFF" }
        return IOSWorkoutSimpleCorrection.showsIntensity(
            set: existing,
            target: context.row.progressionTarget,
            intensitySystem: intensitySystem
        )
    }

    /// Three weights instead of one: the exercise's switch is on, or the edited set already
    /// stores a distribution (it stays editable after the switch was turned off). Never for support.
    private var usesLoadDistribution: Bool {
        guard !weightEntry.assistance else { return false }
        return context.row.exercise.usesLoadDistribution || context.existingSet?.loadParts != nil
    }

    /// A coach weight that the prefilled distribution does not add up to; shown as a hint.
    private var unappliedSuggestionKg: Double? {
        guard usesLoadDistribution, !isEditing, let suggested = context.suggestedWeightKg,
              abs(suggested - initialLoadParts.totalKg) > 0.005 else { return nil }
        return suggested
    }

    /// Bodyweight exercises enter the added load or the support, not the body weight.
    private var weightLabel: String {
        weightEntry.label(addedLoad: context.row.exercise.tracksAddedLoad)
    }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section {
                        HStack {
                            Text(context.row.exercise.displayName)
                                .font(.geist(.headline))
                            Spacer()
                            if context.row.hasProgramTargets {
                                if let slot = context.row.nextPlannedSet, !isEditing {
                                    Text(verbatim: IOSTrainingMaxText.reps(slot.reps, amrap: slot.amrap) + " × "
                                        + iosWorkoutDisplayWeight(kilograms: slot.weightKg, unitSystem: unitSystem))
                                        .font(.geist(.caption))
                                        .thrymSecondaryText()
                                }
                            } else if let target = context.row.displayTarget {
                                Text("Ziel \(target.reps) Wdh.")
                                    .font(.geist(.caption))
                                    .thrymSecondaryText()
                            }
                        }
                    }

                    Section("Satz") {
                        if !isSimpleCorrection {
                            Picker("Typ", selection: $setType) {
                                ForEach(IOSWorkoutSetType.allCases) { value in
                                    Text(value.displayName).tag(value)
                                }
                            }
                            .disabled(isEditing)
                        }

                        if !isSimpleCorrection { repsField }

                        if usesLoadDistribution {
                            IOSLoadPartsFields(input: $loadInput, unitSystem: unitSystem)
                            if let suggested = unappliedSuggestionKg {
                                Text("Vorschlag: \(iosWorkoutDisplayWeight(kilograms: suggested, unitSystem: unitSystem))")
                                    .font(.geist(.caption))
                                    .thrymSecondaryText()
                            }
                        } else {
                            HStack {
                                simpleLabel(weightLabel)
                                TextField(weightLabel, text: $weightText)
                                    .keyboardType(.decimalPad)
                                    .textContentType(.none)
                                    .accessibilityLabel(weightLabel)
                                Text(unitSystem == "IMPERIAL" ? String(localized: "lb") : String(localized: "kg"))
                                    .thrymSecondaryText()
                            }
                            .multilineTextAlignment(isSimpleCorrection ? .trailing : .leading)
                        }

                        if isSimpleCorrection {
                            HStack {
                                simpleLabel(String(localized: "Wiederholungen"))
                                repsField
                            }
                            .multilineTextAlignment(.trailing)
                        }

                        // No plate calculator for support or a load spread over several lever arms.
                        if settings.state.plateCalculatorEnabled,
                           !isSimpleCorrection,
                           !weightEntry.assistance,
                           !usesLoadDistribution,
                           let enteredWeight = iosWorkoutParseDecimal(weightText),
                           enteredWeight.isFinite,
                           enteredWeight >= 0 {
                            IOSWorkoutPlateVisualizer(
                                targetWeightKg: iosWorkoutInputWeightToKg(enteredWeight, unitSystem: unitSystem),
                                barbellWeightKg: settings.state.barbellWeightKg,
                                availablePlates: settings.state.availablePlates,
                                unitSystem: unitSystem
                            )
                        }

                        if showsIntensity {
                            HStack {
                                simpleLabel(intensitySystem)
                                TextField(intensitySystem, text: $intensityText)
                                    .keyboardType(.decimalPad)
                                    .textContentType(.none)
                                    .accessibilityLabel(Text(intensitySystem == "RIR" ? String(localized: "Reps in Reserve") : String(localized: "Rate of Perceived Exertion")))
                                Text(intensitySystem == "RIR" ? "0–9" : "1–10")
                                    .thrymSecondaryText()
                            }
                            .multilineTextAlignment(isSimpleCorrection ? .trailing : .leading)
                            Text(iosWorkoutIntensityHint(intensitySystem))
                                .font(.geist(.caption))
                                .thrymSecondaryText()
                        }
                    }

                    if !isSimpleCorrection {
                        Section("Absicht") {
                            Picker("Absicht", selection: $intention) {
                                ForEach(ILSetIntention.allCases, id: \.self) { value in
                                    Text(ilSetIntentionText(value)).tag(value)
                                }
                            }
                            Text("Optional. Beschreibt, warum der Satz so endete, und bleibt ohne Auswahl nicht angegeben.")
                                .font(.geist(.caption))
                                .thrymSecondaryText()
                        }
                    }

                    // No question first: the workout offers "Rückgängig", as after its menu entry.
                    if isSimpleCorrection, let existing = context.existingSet, let onDelete {
                        Section {
                            Button("Löschen", systemImage: "trash", role: .destructive) {
                                dismiss()
                                onDelete(existing)
                            }
                            .disabled(isSaving)
                        }
                    }

                    if let errorMessage {
                        Section {
                            Label(errorMessage, systemImage: "exclamationmark.triangle.fill")
                                .foregroundStyle(.red)
                        }
                    }
                }
                .thrymListRows()
            }
            .thrymScreenBackground()
            .navigationTitle(isEditing ? String(localized: "Satz bearbeiten") : String(localized: "Satz hinzufügen"))
            .navigationBarTitleDisplayMode(.inline)
            .onAppear { applyEnvironmentDefaults() }
            .editorDismissal(hasChanges: initialEntry.map { $0 != entry } ?? false, isBusy: isSaving) { dismiss() }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(isSaving ? String(localized: "Speichern …") : String(localized: "Speichern")) {
                        Task { await save() }
                    }
                    .disabled(isSaving)
                }
            }
        }
    }

    private var repsField: some View {
        let minimum = isEditing ? nil : context.row.amrapMinimum
        return TextField(
            minimum.map { IOSTrainingMaxText.reps($0, amrap: true) } ?? String(localized: "Wiederholungen"),
            text: $repsText
        )
            .keyboardType(.numberPad)
            .textContentType(.none)
            .accessibilityLabel("Wiederholungen")
            .modifier(IOSAmrapFieldValue(minimum: minimum, text: repsText))
    }

    /// The short correction names its fields, which are always filled and hide their placeholder.
    @ViewBuilder
    private func simpleLabel(_ text: String) -> some View {
        if isSimpleCorrection {
            Text(text).multilineTextAlignment(.leading).accessibilityHidden(true)
        }
    }

    private func save() async {
        guard !isSaving else { return }
        guard let reps = Int(repsText.trimmingCharacters(in: .whitespacesAndNewlines)), reps > 0 else {
            errorMessage = String(localized: "Bitte gib mindestens eine Wiederholung ein.")
            return
        }
        let loadParts = usesLoadDistribution
            ? loadInput.kilograms(unitSystem: unitSystem, unchangedFrom: initialLoadInput, original: initialLoadParts)
            : nil
        let plainKg = IOSWorkoutSimpleCorrection.value(
            stored: initialWeightKg,
            text: weightText,
            initialText: initialWeightText,
            entered: { weightEntry.kilograms(entered: iosWorkoutParseDecimal(weightText), unitSystem: unitSystem) }
        )
        let weightKg = usesLoadDistribution ? loadParts?.totalKg : plainKg
        guard let weightKg, weightKg.isFinite else {
            errorMessage = String(localized: "Bitte gib ein gültiges Gewicht ein.")
            return
        }

        let existing = context.existingSet
        // An older set without distribution keeps its plain total unless a field was changed.
        let keepsPlainTotal = existing.map { $0.loadParts == nil && loadInput == initialLoadInput } ?? false
        let storedLoadParts = keepsPlainTotal ? nil : loadParts
        let parsedIntensity: Double?
        do {
            let enteredRPE = {
                try iosWorkoutStoredIntensityForSave(
                    existingRPE: existing?.rpe,
                    inputText: intensityText,
                    configuredSystem: settings.state.intensitySystem,
                    planTarget: context.row.progressionTarget
                )
            }
            parsedIntensity = isSimpleCorrection
                ? try IOSWorkoutSimpleCorrection.value(
                    stored: existing?.rpe,
                    text: intensityText,
                    initialText: initialIntensityText,
                    isShown: showsIntensity,
                    entered: enteredRPE
                )
                : try enteredRPE()
        } catch let error as IOSWorkoutIntensityInputError {
            errorMessage = error.message
            return
        } catch {
            errorMessage = String(localized: "Bitte gib eine gültige Intensität ein.")
            return
        }

        // An edited set is a copy, so that what the sheet does not show stays stored.
        var set = existing ?? ILWorkoutSet(
            setNumber: context.row.nextSetNumber,
            completedAt: Int64(Date().timeIntervalSince1970 * 1_000)
        )
        set.sessionId = context.sessionID
        set.exerciseId = context.row.exercise.id
        set.reps = reps
        set.weightKg = weightKg
        set.setType = existing?.setType ?? setType.rawValue
        set.rpe = parsedIntensity
        set.planTargetSnapshotId = existing?.planTargetSnapshotId ?? context.row.targetID
        set.isWarmup = nil
        set = set.withLoadParts(storedLoadParts)

        isSaving = true
        let success = await onSave(set, intention)
        isSaving = false
        if success {
            dismiss()
        } else {
            errorMessage = String(localized: "Der Satz konnte nicht gespeichert werden.")
        }
    }

    private func applyEnvironmentDefaults() {
        guard !didApplyEnvironmentDefaults else { return }
        didApplyEnvironmentDefaults = true

        weightText = IOSWeightEntry.text(kilograms: initialWeightKg, unitSystem: unitSystem)

        if usesLoadDistribution {
            loadInput = IOSLoadPartsInput(parts: initialLoadParts, unitSystem: unitSystem)
            initialLoadInput = loadInput
        }

        if let existingRPE = context.existingSet?.rpe,
           let displayValue = iosWorkoutFormatIntensity(
               storedRPE: existingRPE,
               intensitySystem: intensitySystem
           ) {
            intensityText = displayValue
        }
        initialWeightText = weightText
        initialIntensityText = intensityText
        initialEntry = entry
    }
}

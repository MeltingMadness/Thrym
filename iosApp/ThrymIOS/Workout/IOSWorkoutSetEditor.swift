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

    @State private var repsText: String
    @State private var weightText: String
    /// The three weights when `usesLoadDistribution`; filled in the user's unit on appear.
    @State private var loadInput = IOSLoadPartsInput()
    /// `loadInput` as prefilled: a field left as it was keeps the exact kg of `initialLoadParts`.
    @State private var initialLoadInput = IOSLoadPartsInput()
    private let initialLoadParts: ILLoadParts
    /// Whether `weightText` is a load or the support; fixed by the prefilled weight.
    private let weightEntry: IOSWeightEntry
    @State private var intensityText: String
    @State private var setType: IOSWorkoutSetType
    @State private var intention: ILSetIntention
    @State private var errorMessage: String?
    @State private var isSaving = false
    @State private var didApplyEnvironmentDefaults = false

    init(
        context: IOSWorkoutSetEditorContext,
        onSave: @escaping (ILWorkoutSet, ILSetIntention) async -> Bool
    ) {
        self.context = context
        self.onSave = onSave

        let existing = context.existingSet
        let initialWeight = existing?.weightKg ?? context.suggestedWeightKg ?? context.row.defaultWeightKg
        weightEntry = IOSWeightEntry(category: context.row.exercise.category, prefilledKg: initialWeight)
        _repsText = State(initialValue: existing.map { String($0.reps) } ?? String(max(1, context.row.targetReps)))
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
            planTarget: context.row.target
        )
    }

    private var unitSystem: String { settings.state.unitSystem.uppercased() }

    private var isEditing: Bool { context.existingSet != nil }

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
                            if let target = context.row.displayTarget {
                                Text("Ziel \(target.reps) Wdh.")
                                    .font(.geist(.caption))
                                    .thrymSecondaryText()
                            }
                        }
                    }

                    Section("Satz") {
                        Picker("Typ", selection: $setType) {
                            ForEach(IOSWorkoutSetType.allCases) { value in
                                Text(value.displayName).tag(value)
                            }
                        }
                        .disabled(isEditing)

                        TextField("Wiederholungen", text: $repsText)
                            .keyboardType(.numberPad)
                            .textContentType(.none)
                            .accessibilityLabel("Wiederholungen")

                        if usesLoadDistribution {
                            IOSLoadPartsFields(input: $loadInput, unitSystem: unitSystem)
                            if let suggested = unappliedSuggestionKg {
                                Text("Vorschlag: \(iosWorkoutDisplayWeight(kilograms: suggested, unitSystem: unitSystem))")
                                    .font(.geist(.caption))
                                    .thrymSecondaryText()
                            }
                        } else {
                            HStack {
                                TextField(weightLabel, text: $weightText)
                                    .keyboardType(.decimalPad)
                                    .textContentType(.none)
                                    .accessibilityLabel(weightLabel)
                                Text(unitSystem == "IMPERIAL" ? String(localized: "lb") : String(localized: "kg"))
                                    .thrymSecondaryText()
                            }
                        }

                        // No plate calculator for support or a load spread over several lever arms.
                        if settings.state.plateCalculatorEnabled,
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

                        if intensitySystem != "OFF" {
                            HStack {
                                TextField(intensitySystem, text: $intensityText)
                                    .keyboardType(.decimalPad)
                                    .textContentType(.none)
                                    .accessibilityLabel(Text(intensitySystem == "RIR" ? String(localized: "Reps in Reserve") : String(localized: "Rate of Perceived Exertion")))
                                Text(intensitySystem == "RIR" ? "0–9" : "1–10")
                                    .thrymSecondaryText()
                            }
                            Text(intensitySystem == "RIR"
                                 ? String(localized: "0 bedeutet bis zum Versagen; 10 bedeutet sehr leicht.")
                                 : String(localized: "RPE 10 entspricht maximaler Anstrengung."))
                                .font(.geist(.caption))
                                .thrymSecondaryText()
                        }
                    }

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
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Abbrechen") { dismiss() }
                        .thrymToolbarDismiss()
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(isSaving ? String(localized: "Speichern …") : String(localized: "Speichern")) {
                        Task { await save() }
                    }
                    .disabled(isSaving)
                }
            }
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
        let weightKg = usesLoadDistribution
            ? loadParts?.totalKg
            : weightEntry.kilograms(entered: iosWorkoutParseDecimal(weightText), unitSystem: unitSystem)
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
            parsedIntensity = try iosWorkoutStoredIntensityForSave(
                existingRPE: existing?.rpe,
                inputText: intensityText,
                configuredSystem: settings.state.intensitySystem,
                planTarget: context.row.target
            )
        } catch let error as IOSWorkoutIntensityInputError {
            errorMessage = error.message
            return
        } catch {
            errorMessage = String(localized: "Bitte gib eine gültige Intensität ein.")
            return
        }

        let set = ILWorkoutSet(
            id: existing?.id ?? 0,
            sessionId: context.sessionID,
            exerciseId: context.row.exercise.id,
            setNumber: existing?.setNumber ?? context.row.nextSetNumber,
            reps: reps,
            weightKg: weightKg,
            setType: existing?.setType ?? setType.rawValue,
            completedAt: existing?.completedAt ?? Int64(Date().timeIntervalSince1970 * 1_000),
            rpe: parsedIntensity,
            planTargetSnapshotId: existing?.planTargetSnapshotId ?? context.row.target?.id,
            isWarmup: nil
        ).withLoadParts(storedLoadParts)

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

        if let kilograms = iosWorkoutParseDecimal(weightText) {
            weightText = IOSNumber.format(
                iosWorkoutWeightInInputUnit(kilograms: kilograms, unitSystem: unitSystem)
            )
        }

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
    }
}

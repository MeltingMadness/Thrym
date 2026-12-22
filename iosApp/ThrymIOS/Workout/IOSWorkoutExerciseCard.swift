import Shared
import SwiftUI

struct IOSWorkoutExerciseCard: View {
    let row: IOSWorkoutExerciseRow
    let unitSystem: String
    let intensitySystem: String
    let onAddSet: () -> Void
    let onApplyCoachWeight: (Double) -> Void
    let onEditSet: (ILWorkoutSet) -> Void
    let onDeleteSet: (ILWorkoutSet) -> Void
    let sessionID: Int64
    let onSaveSet: (ILWorkoutSet, ILSetIntention) async -> Bool
    /// Record markers of the logged sets by set id; the header shows the strongest one.
    var setBadges: [Int64: SessionSetBadge] = [:]
    /// "Plan" / "Ad-hoc" only says something in a plan workout; a free one has nothing but
    /// added exercises.
    var showsOriginBadge = true
    /// Moving a single exercise; nil hides the arrows (superset members move with their header).
    var canMoveUp = false
    var canMoveDown = false
    var onMoveUp: (() -> Void)?
    var onMoveDown: (() -> Void)?
    /// "Übung ersetzen" in the menu; nil hides it (free exercises, finished workouts).
    var onReplace: (() -> Void)?
    var onSelectChip: ((IOSWorkoutAlternativeChip) -> Void)?

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let effectiveIntensitySystem = iosWorkoutEffectiveIntensitySystem(
            configuredSystem: intensitySystem,
            planTarget: row.progressionTarget
        )

        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 8) {
                        Text(row.exercise.displayName)
                            .font(.geist(.headline, weight: .semibold))
                            .accessibilityLabel(row.spokenTitle)
                        if !showsOriginBadge {
                            EmptyView()
                        } else if row.target != nil {
                            Text("Plan")
                                .font(.geist(.caption, weight: .bold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 3)
                                .background(palette.primary.opacity(0.12), in: Capsule())
                                .thrymAccentText()
                        } else {
                            Text("Ad-hoc")
                                .font(.geist(.caption, weight: .bold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 3)
                                .background(palette.secondary.opacity(0.12), in: Capsule())
                                .thrymAccentText()
                        }
                    }
                    if let part = row.partText {
                        Text(part).font(.geist(.caption, weight: .semibold)).thrymSecondaryText()
                    }
                    IOSWorkoutReplacementLines(row: row)
                    HStack(spacing: 6) {
                        Text("\(row.exercise.primaryMuscleGroupDisplayName) · \(row.exercise.categoryDisplayName)")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                        if let badge = headerBadge {
                            IOSWorkoutRecordMarker(badge: badge)
                        }
                    }
                }
                Spacer(minLength: 8)
                if let onMoveUp, let onMoveDown {
                    IOSWorkoutMoveControls(
                        upLabel: String(localized: "\(row.exercise.displayName) nach oben verschieben"),
                        downLabel: String(localized: "\(row.exercise.displayName) nach unten verschieben"),
                        canMoveUp: canMoveUp,
                        canMoveDown: canMoveDown,
                        onMoveUp: onMoveUp,
                        onMoveDown: onMoveDown
                    )
                }
                Menu {
                    Button("Satz hinzufügen", systemImage: "plus") { onAddSet() }
                    if let onReplace {
                        Button("Übung ersetzen", systemImage: "arrow.triangle.2.circlepath", action: onReplace)
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.title3)
                }
                .accessibilityLabel("Aktionen für \(row.exercise.displayName)")
            }

            if let onSelectChip {
                IOSWorkoutAlternativeChips(chips: row.alternativeChips, onSelect: onSelectChip)
            }

            if row.hasProgramTargets, let displayTarget = row.displayTarget {
                IOSWorkoutProgramTargetView(
                    row: row,
                    unitSystem: unitSystem,
                    progressText: "\(row.completedTargetSets)/\(displayTarget.sets)",
                    progressSpoken: String(localized: "\(row.completedTargetSets) von \(displayTarget.sets) Arbeitssätzen")
                )
            } else if row.target != nil, let displayTarget = row.displayTarget {
                HStack(spacing: 12) {
                    Label("Ziel \(displayTarget.sets) × \(displayTarget.reps)", systemImage: "target")
                    // No weight target reads as bodyweight, as on Android: the weight is left out.
                    if displayTarget.weightKg != 0 || row.hasBodyweightTarget {
                        Text("@ \(iosSetLoadText(weightKg: displayTarget.weightKg, unitSystem: unitSystem, addedLoad: row.exercise.tracksAddedLoad))")
                    }
                    Spacer()
                    Text("\(row.completedTargetSets)/\(displayTarget.sets)")
                        .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                        .foregroundStyle(row.isComplete ? palette.success : palette.textSecondary)
                }
                .font(.geist(.caption))
                .thrymSecondaryText()
                .accessibilityElement(children: .combine)
                .accessibilityLabel("Ziel und Fortschritt")
                .accessibilityValue("\(row.completedTargetSets) von \(displayTarget.sets) Arbeitssätzen")
            }

            if !row.previousSets.isEmpty {
                IOSWorkoutLastSets(
                    sets: row.previousSets,
                    date: row.previousSessionDate,
                    unitSystem: unitSystem,
                    addedLoad: row.exercise.tracksAddedLoad,
                    intensitySystem: effectiveIntensitySystem,
                    samePositionOnly: row.usesPercent
                )
            }

            if let recommendation = row.nextSetRecommendation {
                IOSWorkoutNextSetRecommendationView(
                    recommendation: recommendation,
                    unitSystem: unitSystem,
                    onApplyWeight: onApplyCoachWeight,
                    onApplyBackoff: onApplyCoachWeight,
                    canApply: !row.usesLoadDistribution
                )
            }

            if row.sets.isEmpty {
                Text("Noch kein Satz geloggt.")
                    .font(.geist(.subheadline))
                    .thrymSecondaryText()
                    .padding(.vertical, 4)
            } else {
                VStack(spacing: 0) {
                    ForEach(row.sets) { set in
                        IOSWorkoutSetRow(
                            set: set,
                            unitSystem: unitSystem,
                            addedLoad: row.exercise.tracksAddedLoad,
                            intensitySystem: effectiveIntensitySystem,
                            badge: setBadges[set.id],
                            onEdit: { onEditSet(set) },
                            onDelete: { onDeleteSet(set) }
                        )
                        if set.id != row.sets.last?.id {
                            Divider()
                        }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                .overlay {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .stroke(palette.separator, lineWidth: 1)
                }
            }

            if row.target == nil || !row.isComplete {
                // The inner id resets the entry for another exercise, for the next set and when the field changes its meaning; the
                // outer one stays, so the superset jump can scroll to it.
                VStack(spacing: 0) {
                    IOSWorkoutInlineSetEntry(row: row, sessionID: sessionID, unitSystem: unitSystem, onSave: onSaveSet)
                        .id("\(IOSWorkoutEntryDrafts.entryID(row: row, sessionID: sessionID, unitSystem: unitSystem))-\(row.programEntryKey)")
                }
                .id(IOSWorkoutCardScrollRequest.entryID(row.id))
            } else {
                Label("Alle geplanten Sätze bestätigt", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(palette.success).font(.geist(.subheadline))
            }
            Button("Zusätzlichen Satz hinzufügen", action: onAddSet).font(.geist(.subheadline))

        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(IOSWorkoutCardSurface(
            liquidGlass: appearance == .liquidGlass,
            open: row.target == nil || !row.isComplete,
            ember: palette.surface,
            edge: palette.separator
        ))
    }
}

/// Up and down for one block of the workout: a single exercise or, in its header, a whole
/// superset. At an edge the button is disabled; no foreground style is forced, so it dims.
struct IOSWorkoutMoveControls: View {
    let upLabel: String
    let downLabel: String
    let canMoveUp: Bool
    let canMoveDown: Bool
    let onMoveUp: () -> Void
    let onMoveDown: () -> Void

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance

    var body: some View {
        let controls = HStack(spacing: 0) {
            arrow("chevron.up", label: upLabel, enabled: canMoveUp, action: onMoveUp)
            arrow("chevron.down", label: downLabel, enabled: canMoveDown, action: onMoveDown)
        }
        if appearance == .liquidGlass {
            controls.liquidGlass(in: Capsule())
        } else {
            controls.overlay {
                Capsule().stroke(theme.palette(for: colorScheme).separator, lineWidth: 1)
            }
        }
    }

    private func arrow(_ systemImage: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: 15, weight: .semibold))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

/// Ember: plain surface. Liquid Glass: glass, the open exercise on the strong level.
/// The card's surface and edge. Glass draws its own edge in the card shape; Ember gets a hairline
/// in exactly the same shape as its background, so no second outline sits off the corners.
struct IOSWorkoutCardSurface: ViewModifier {
    let liquidGlass: Bool
    let open: Bool
    let ember: Color
    let edge: Color

    func body(content: Content) -> some View {
        if liquidGlass {
            content.liquidGlass(open ? .strong : .standard, in: RoundedRectangle(cornerRadius: 28, style: .continuous))
        } else {
            let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)
            content
                .background(ember, in: shape)
                .overlay { shape.strokeBorder(edge, lineWidth: 1) }
        }
    }
}

extension IOSWorkoutExerciseCard {
    /// The first mark of the exercise's sets, else "PR" when any set holds a record.
    var headerBadge: SessionSetBadge? {
        let badges = row.sets.compactMap { setBadges[$0.id] }
        return badges.first { $0.mark != nil } ?? badges.first
    }
}

private struct IOSWorkoutSetRow: View {
    let set: ILWorkoutSet
    let unitSystem: String
    /// Bodyweight exercise: the weight is the added load ("Körpergewicht + 10 kg") or support.
    let addedLoad: Bool
    let intensitySystem: String
    var badge: SessionSetBadge?
    let onEdit: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(spacing: 10) {
            Text("\(set.setNumber)")
                .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                .frame(width: 24, alignment: .leading)
                .thrymSecondaryText()

            Text(resolvedIOSWorkoutSetType(set).shortName)
                .font(.geist(.caption, weight: .semibold))
                .foregroundStyle(setTypeColor)
                .frame(width: 58, alignment: .leading)

            VStack(alignment: .leading, spacing: 2) {
                Text(iosSetValueText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))
                    .font(.geist(.body, weight: .medium))
                if let intensity = iosWorkoutFormatIntensity(storedRPE: set.rpe, intensitySystem: intensitySystem) {
                    Text("\(intensitySystem.uppercased()) \(intensity)")
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
                if let badge {
                    IOSWorkoutRecordMarker(badge: badge)
                }
            }

            Spacer(minLength: 4)

            Menu {
                Button("Bearbeiten", systemImage: "pencil") { onEdit() }
                Button("Löschen", systemImage: "trash", role: .destructive) { onDelete() }
            } label: {
                Image(systemName: "ellipsis")
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Satz \(set.setNumber) bearbeiten oder löschen")
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Satz \(set.setNumber), \(resolvedIOSWorkoutSetType(set).displayName)")
        .accessibilityValue(
            [
                String(localized: "\(set.reps) Wiederholungen, \(iosSetLoadAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))"),
                badge.map(IOSWorkoutRecordMarker.accessibilityText)
            ]
                .compactMap { $0 }
                .joined(separator: ", ")
        )
        .contextMenu {
            Button("Bearbeiten", systemImage: "pencil") { onEdit() }
            Button("Löschen", systemImage: "trash", role: .destructive) { onDelete() }
        }
    }

    private var setTypeColor: Color {
        switch resolvedIOSWorkoutSetType(set) {
        case .normal: return .primary
        case .warmup: return .orange
        case .dropSet: return .purple
        case .failure: return .red
        case .backoff: return .secondary
        }
    }
}

/// The entry of the next set and the only way to log one. `simpleNumber` picks the table line of the
/// simple view (`IOSWorkoutSimpleActiveLine`) instead of the full entry; both share this state and
/// `save()`.
struct IOSWorkoutInlineSetEntry: View {
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.thrymAppearance) private var appearance
    let row: IOSWorkoutExerciseRow
    let sessionID: Int64
    let unitSystem: String
    /// Number of the table line in the simple view, nil in the detailed one.
    let simpleNumber: Int?
    /// Simple view only: shared by all lines of the workout.
    let tapGuard: IOSWorkoutLogTapGuard?
    /// Simple view only: keeps the entered values while the exercise is closed.
    let drafts: IOSWorkoutEntryDrafts?
    let onSave: (ILWorkoutSet, ILSetIntention) async -> Bool
    @State private var weight: String
    /// Whether `weight` is a load or the support; fixed by the prefilled weight.
    private let weightEntry: IOSWeightEntry
    /// The three weights while the exercise uses the load distribution; `weight` is unused then.
    @State private var loadInput: IOSLoadPartsInput
    /// The prefill and its text: a field left as prefilled saves the exact kg, not the rounded lb.
    private let prefilledLoadParts: ILLoadParts
    private let prefilledLoadInput: IOSLoadPartsInput
    @State private var reps: String
    @State private var intensity: String
    @State private var intention: ILSetIntention = .unknown
    @State private var kind: IOSWorkoutSetType
    @State private var busy = false
    @State private var error: String?
    /// Simple view only: the focused field and a request to focus the three weights.
    @FocusState private var focusedField: IOSWorkoutSimpleEntry.Field?
    @State private var loadFocusRequest = 0
    @State private var loadIsFocused = false

    init(
        row: IOSWorkoutExerciseRow,
        sessionID: Int64,
        unitSystem: String,
        simpleNumber: Int? = nil,
        tapGuard: IOSWorkoutLogTapGuard? = nil,
        drafts: IOSWorkoutEntryDrafts? = nil,
        intensitySystem: String = "OFF",
        onSave: @escaping (ILWorkoutSet, ILSetIntention) async -> Bool
    ) {
        self.row = row; self.sessionID = sessionID; self.unitSystem = unitSystem; self.simpleNumber = simpleNumber; self.tapGuard = tapGuard; self.drafts = drafts; self.onSave = onSave
        let prefill = IOSWorkoutSimplePrefill(row: row, unitSystem: unitSystem, isDetailed: simpleNumber == nil)
        let draft = drafts?[IOSWorkoutEntryDrafts.entryID(row: row, sessionID: sessionID, unitSystem: unitSystem)]?.restored(
            prefill: prefill,
            intensityScale: iosWorkoutEffectiveIntensitySystem(configuredSystem: intensitySystem, planTarget: row.progressionTarget)
        )
        _weight = State(initialValue: draft?.weight ?? prefill.weight)
        _intensity = State(initialValue: draft?.intensity ?? "")
        weightEntry = row.weightEntry
        prefilledLoadParts = row.usesLoadDistribution ? row.defaultLoadParts : .zero
        prefilledLoadInput = row.usesLoadDistribution
            ? IOSLoadPartsInput(parts: prefilledLoadParts, unitSystem: unitSystem)
            : IOSLoadPartsInput()
        _loadInput = State(initialValue: draft?.loads ?? prefilledLoadInput)
        _reps = State(initialValue: draft?.reps ?? prefill.reps)
        _kind = State(initialValue: row.tableSetType)
    }
    private var source: String { row.entrySourceCaption }
    var body: some View {
        Group {
            if let simpleNumber {
                simpleBody(number: simpleNumber)
            } else if appearance == .liquidGlass {
                glassBody
            } else {
                emberBody
            }
        }
        // "Trag ein, wie viele …" is answered.
        .onChange(of: reps) { _, _ in error = nil }
        // A corrected earlier set or a new deload mode changes the prefill: fields still showing
        // the old one follow, typed values stay.
        .onChange(of: prefill) { old, new in
            if weight == old.weight { weight = new.weight }
            if loadInput == old.loads { loadInput = new.loads }
            if reps == old.reps { reps = new.reps }
        }
        .onChange(of: row.tableSetType) { old, new in if kind == old { kind = new } }
    }

    private var prefill: IOSWorkoutSimplePrefill {
        IOSWorkoutSimplePrefill(row: row, unitSystem: unitSystem, isDetailed: simpleNumber == nil)
    }

    private var intensityScale: String {
        iosWorkoutEffectiveIntensitySystem(configuredSystem: settings.state.intensitySystem, planTarget: row.progressionTarget)
    }

    private var weightStep: Double { unitSystem.uppercased() == "IMPERIAL" ? 5 : 2.5 }

    private func adjustWeight(_ delta: Double) {
        let current = IOSNumber.parse(weight) ?? 0
        weight = IOSNumber.format(max(0, ((current + delta) * 100).rounded() / 100))
    }

    private func adjustReps(_ delta: Int) {
        reps = IOSWorkoutSimpleEntry.adjustedReps(reps, by: delta, amrapMinimum: row.amrapMinimum)
    }

    /// Simple view: the active line of the set table, in both appearances.
    private func simpleBody(number: Int) -> some View {
        let total = loadInput.kilograms(unitSystem: unitSystem, unchangedFrom: prefilledLoadInput, original: prefilledLoadParts)?.totalKg
        return IOSWorkoutSimpleActiveLine(
            number: number,
            word: row.tableSetType.tableWord,
            weightHead: weightEntry.shortLabel(addedLoad: row.exercise.tracksAddedLoad, unitSystem: unitSystem),
            weight: row.usesLoadDistribution ? nil : $weight,
            loadTotal: total.map { iosTableWeightText(kilograms: $0, assistanceColumn: false, unitSystem: unitSystem) } ?? "–",
            reps: $reps,
            amrapMinimum: row.amrapMinimum,
            focus: $focusedField,
            isBusy: busy,
            onLog: { Task { await save() } }
        ) {
            if row.usesLoadDistribution {
                IOSLoadPartsFields(
                    input: $loadInput,
                    unitSystem: unitSystem,
                    style: appearance == .liquidGlass ? .glass : .ember,
                    showsSum: false,
                    focusRequest: loadFocusRequest,
                    onFocusChange: { loadIsFocused = $0 }
                )
            }
            if row.showsTableIntensity, intensityScale != "OFF" {
                VStack(alignment: .leading, spacing: 4) {
                    Text("ANSTRENGUNG · \(intensityScale)")
                        .font(.geist(.caption2, weight: .bold))
                        .tracking(0.8)
                        .thrymSecondaryText()
                    IOSWorkoutGlassIntensityBar(options: intensityOptions, selection: $intensity)
                        // Seven values side by side have no room to grow further.
                        .dynamicTypeSize(...DynamicTypeSize.xLarge)
                }
            }
            if let error { Text(error).font(.geist(.caption)).foregroundStyle(.red) }
        }
        // An effort chosen on one scale would be read, and saved, as a value of the other.
        .onChange(of: intensityScale) { _, _ in intensity = "" }
        .onChange(of: draft) { _, draft in drafts?[entryID] = draft }
        .modifier(IOSWorkoutKeyboardClearance(rowID: row.id, isFocused: focusedField != nil || loadIsFocused))
    }

    private var entryID: String {
        IOSWorkoutEntryDrafts.entryID(row: row, sessionID: sessionID, unitSystem: unitSystem)
    }

    private var draft: IOSWorkoutEntryDraft {
        IOSWorkoutEntryDraft(
            prefill: prefill,
            weight: weight,
            loads: loadInput,
            reps: reps,
            intensity: intensity,
            intensityScale: intensityScale
        )
    }

    /// Input strings in the locale's format ("7.5" / "7,5"); the parser takes both.
    private var intensityOptions: [String] {
        (intensityScale == "RIR" ? [0, 1, 2, 3, 4] : [7, 7.5, 8, 8.5, 9, 9.5, 10])
            .map { IOSNumber.format($0, fractionDigits: 1) }
    }

    /// Simple view: whether the check may log now. Without a weight or reps it moves the focus
    /// into that field instead.
    private func simpleEntryIsReady() -> Bool {
        if let tapGuard, !tapGuard.isOpen() { return false }
        error = nil
        switch IOSWorkoutSimpleEntry.missingField(row: row, weight: weight, loads: loadInput, reps: reps, unitSystem: unitSystem) {
        case .weight where row.usesLoadDistribution:
            focusedField = nil
            loadFocusRequest += 1
            return false
        case let field?:
            if field == .reps, row.amrapMinimum != nil, reps.isEmpty { askForReps() }
            focusedField = field
            return false
        case nil:
            return true
        }
    }

    /// The minimum of an open-ended set is a target, not a result: it is never logged for the user.
    private func askForReps() {
        let message = String(localized: "Trag ein, wie viele Wiederholungen du geschafft hast.")
        error = message
        AccessibilityNotification.Announcement(message).post()
    }

    /// Liquid Glass: large steppers, intensity as a visible bar, bright confirm pill.
    /// Same state and the same `save()` as the Ember entry.
    private var glassBody: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text("Satz \(row.nextSetNumber)").font(.geist(.headline))
                Spacer()
                Text(source).font(.geist(.caption)).thrymSecondaryText().lineLimit(1)
            }
            if row.usesLoadDistribution {
                IOSLoadPartsFields(input: $loadInput, unitSystem: unitSystem, style: .glass)
                IOSWorkoutGlassStepper(
                    label: String(localized: "Wiederholungen"),
                    text: $reps,
                    unit: nil,
                    keyboard: .numberPad,
                    decreaseLabel: String(localized: "Wiederholungen verringern"),
                    increaseLabel: String(localized: "Wiederholungen erhöhen"),
                    onDecrease: { adjustReps(-1) },
                    onIncrease: { adjustReps(1) },
                    amrapMinimum: row.amrapMinimum,
                    focus: $focusedField
                )
            } else {
                HStack(spacing: 10) {
                    let stepText = IOSNumber.format(weightStep)
                    let unit = IOSWeight.label(unitSystem)
                    IOSWorkoutGlassStepper(
                        label: weightEntry.label(addedLoad: row.exercise.tracksAddedLoad),
                        text: $weight,
                        unit: unit,
                        keyboard: .decimalPad,
                        decreaseLabel: weightEntry.assistance
                            ? String(localized: "Unterstützung um \(stepText) \(unit) verringern")
                            : String(localized: "Gewicht um \(stepText) \(unit) verringern"),
                        increaseLabel: weightEntry.assistance
                            ? String(localized: "Unterstützung um \(stepText) \(unit) erhöhen")
                            : String(localized: "Gewicht um \(stepText) \(unit) erhöhen"),
                        onDecrease: { adjustWeight(-weightStep) },
                        onIncrease: { adjustWeight(weightStep) }
                    )
                    IOSWorkoutGlassStepper(
                        label: String(localized: "Wiederholungen"),
                        text: $reps,
                        unit: nil,
                        keyboard: .numberPad,
                        decreaseLabel: String(localized: "Wiederholungen verringern"),
                        increaseLabel: String(localized: "Wiederholungen erhöhen"),
                        onDecrease: { adjustReps(-1) },
                        onIncrease: { adjustReps(1) },
                        amrapMinimum: row.amrapMinimum,
                        focus: $focusedField
                    )
                }
            }
            if intensityScale != "OFF" {
                VStack(alignment: .leading, spacing: 8) {
                    Text("ANSTRENGUNG · \(intensityScale)")
                        .font(.geist(.caption, weight: .bold))
                        .tracking(0.8)
                        .thrymSecondaryText()
                    IOSWorkoutGlassIntensityBar(options: intensityOptions, selection: $intensity)
                }
            }
            DisclosureGroup("Satztyp · Absicht") {
                VStack(alignment: .leading, spacing: 12) {
                    Picker("Satztyp", selection: $kind) {
                        ForEach(IOSWorkoutSetType.allCases) { kind in Text(kind.displayName).tag(kind) }
                    }
                    Picker("Absicht", selection: $intention) {
                        Text("Nicht angegeben").tag(ILSetIntention.unknown)
                        Text("Geplant bis zum Versagen").tag(ILSetIntention.plannedFailure)
                        Text("Ziel unerwartet verfehlt").tag(ILSetIntention.unexpectedTargetMiss)
                    }
                    // No plate calculator for support or a load spread over several lever arms.
                    if settings.state.plateCalculatorEnabled, !weightEntry.assistance, !row.usesLoadDistribution, let value = IOSNumber.parse(weight) {
                        IOSWorkoutPlateVisualizer(targetWeightKg: IOSWeight.kilograms(value: value, unit: unitSystem), barbellWeightKg: settings.state.barbellWeightKg, availablePlates: settings.state.availablePlates, unitSystem: unitSystem)
                    }
                }.padding(.top, 8)
            }.font(.geist(.subheadline))
            if let error { Text(error).font(.geist(.caption)).foregroundStyle(.red) }
            Button { Task { await save() } } label: {
                Text(busy ? String(localized: "Speichert …") : String(localized: "Satz \(row.nextSetNumber) loggen"))
            }
            .buttonStyle(IOSWorkoutGlassPrimaryButtonStyle())
            .disabled(busy)
            if row.loggingSlots.count > 0 {
                let open = max(0, (row.remainingPlannedSets ?? 0) - 1)
                if open > 0 { Text("\(open) weitere geplante Sätze offen").font(.geist(.caption)).thrymSecondaryText() }
            }
        }
    }

    private var emberBody: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Satz \(row.nextSetNumber)").font(.geist(.headline))
            Text(source).font(.geist(.caption)).thrymAccentText()
            if row.usesLoadDistribution {
                IOSLoadPartsFields(input: $loadInput, unitSystem: unitSystem, style: .ember)
                repsField
            } else {
                HStack(spacing: 12) {
                    field(weightEntry.shortLabel(addedLoad: row.exercise.tracksAddedLoad, unitSystem: unitSystem), text: $weight, keyboard: .decimalPad)
                    repsField
                }
            }
            DisclosureGroup("RPE / RIR · Satztyp · Absicht") {
                VStack(alignment: .leading, spacing: 12) {
                    Picker("Satztyp", selection: $kind) {
                        ForEach(IOSWorkoutSetType.allCases) { kind in Text(kind.displayName).tag(kind) }
                    }
                    let scale = iosWorkoutEffectiveIntensitySystem(configuredSystem: settings.state.intensitySystem, planTarget: row.progressionTarget)
                    if scale != "OFF" { field(scale, text: $intensity, keyboard: .decimalPad) }
                    Picker("Absicht", selection: $intention) {
                        Text("Nicht angegeben").tag(ILSetIntention.unknown)
                        Text("Geplant bis zum Versagen").tag(ILSetIntention.plannedFailure)
                        Text("Ziel unerwartet verfehlt").tag(ILSetIntention.unexpectedTargetMiss)
                    }
                    // No plate calculator for support or a load spread over several lever arms.
                    if settings.state.plateCalculatorEnabled, !weightEntry.assistance, !row.usesLoadDistribution, let value = IOSNumber.parse(weight) {
                        IOSWorkoutPlateVisualizer(targetWeightKg: IOSWeight.kilograms(value: value, unit: unitSystem), barbellWeightKg: settings.state.barbellWeightKg, availablePlates: settings.state.availablePlates, unitSystem: unitSystem)
                    }
                }.padding(.top, 8)
            }.font(.geist(.subheadline))
            if let error { Text(error).font(.geist(.caption)).foregroundStyle(.red) }
            Button { Task { await save() } } label: {
                Label(busy ? String(localized: "Speichert …") : String(localized: "Satz \(row.nextSetNumber) bestätigen"), systemImage: "checkmark")
                    .frame(maxWidth: .infinity).padding(.vertical, 6)
            }.buttonStyle(.borderedProminent).thrymButtonText().disabled(busy)
            if row.loggingSlots.count > 0 {
                let open = max(0, (row.remainingPlannedSets ?? 0) - 1)
                if open > 0 { Text("\(open) weitere geplante Sätze offen").font(.geist(.caption)).thrymSecondaryText() }
            }
        }.padding(14)
        .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
        .overlay { RoundedRectangle(cornerRadius: 14).stroke(Color.accentColor.opacity(0.6)) }
    }
    private var repsField: some View {
        field(
            String(localized: "Wiederholungen"), text: $reps, keyboard: .numberPad,
            placeholder: row.amrapMinimum.map { IOSTrainingMaxText.reps($0, amrap: true) }
        )
        .focused($focusedField, equals: .reps)
        .modifier(IOSAmrapFieldValue(minimum: row.amrapMinimum, text: reps))
    }
    private func field(_ title: String, text: Binding<String>, keyboard: UIKeyboardType, placeholder: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(.geist(.caption)).thrymSecondaryText()
            TextField(placeholder ?? title, text: text).keyboardType(keyboard).textFieldStyle(.roundedBorder)
                .font(.geist(.title3).monospacedDigit()).frame(minHeight: 44).accessibilityLabel(title)
        }
    }
    private func save() async {
        guard simpleNumber == nil || (!busy && simpleEntryIsReady()) else { return }
        if simpleNumber == nil, row.amrapMinimum != nil, reps.trimmingCharacters(in: .whitespaces).isEmpty {
            askForReps()
            focusedField = .reps
            return
        }
        let loadParts = row.usesLoadDistribution
            ? loadInput.kilograms(unitSystem: unitSystem, unchangedFrom: prefilledLoadInput, original: prefilledLoadParts)
            : nil
        let enteredKg = row.usesLoadDistribution
            ? loadParts?.totalKg
            : weightEntry.kilograms(entered: IOSNumber.parse(weight), unitSystem: unitSystem)
        guard !busy, let count = IOSNumber.parseInt(reps), count > 0,
              let kg = enteredKg else { error = String(localized: "Bitte Gewicht und Wiederholungen prüfen."); return }
        guard kg.isFinite else { error = String(localized: "Gewicht ist ungültig."); return }
        let rpe: Double?
        do {
            // The simple view never saves an intensity it does not show.
            let inputText = simpleNumber == nil || row.showsTableIntensity ? intensity : ""
            rpe = try iosWorkoutStoredIntensityForSave(existingRPE: nil, inputText: inputText, configuredSystem: settings.state.intensitySystem, planTarget: row.progressionTarget)
        } catch { self.error = String(localized: "Bitte Intensität unter RPE / RIR prüfen."); return }
        busy = true
        defer { busy = false }
        tapGuard?.block()
        let set = ILWorkoutSet(sessionId: sessionID, exerciseId: row.exercise.id, setNumber: row.nextSetNumber, reps: count, weightKg: kg,
            setType: (simpleNumber == nil ? kind : row.tableSetType).rawValue, completedAt: Int64(Date().timeIntervalSince1970 * 1000), rpe: rpe, planTargetSnapshotId: row.targetID)
            .withLoadParts(loadParts)
        if await onSave(set, intention) {
            drafts?[entryID] = nil
            tapGuard?.block()
        } else {
            error = String(localized: "Satz konnte nicht gespeichert werden. Deine Eingaben bleiben erhalten.")
        }
    }
}

extension IOSWorkoutExerciseRow {
    /// Where the values of the next set come from, under its entry. A replacement takes nothing
    /// from the plan, A's targets belong to A: without values of its own it reads like an added
    /// exercise.
    var entrySourceCaption: String {
        // The three weights follow the previous workout first (see `defaultLoadParts`).
        if usesLoadDistribution, !usesPercent, previousWorkSet != nil {
            return String(localized: "Gewicht aus dem letzten Training · editierbar")
        }
        if !isReplacement, target?.setTargets.isEmpty == false { return String(localized: "Satzvorgabe aus dem Plan · editierbar") }
        if sets.contains(where: { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType($0)) }) { return String(localized: "Werte aus dem letzten Satz übernommen · editierbar") }
        if target == nil, previousWorkWeightKg != nil, previousWorkReps != nil { return String(localized: "Werte aus dem letzten Training · editierbar") }
        if (displayTarget?.weightKg ?? 0) == 0, !hasBodyweightTarget, previousWorkWeightKg != nil { return String(localized: "Gewicht aus dem letzten Training · editierbar") }
        return target == nil || isReplacement ? String(localized: "Werte für diesen Satz") : String(localized: "Werte aus dem Plan · editierbar")
    }
}

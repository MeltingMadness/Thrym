import Shared
import SwiftUI

/// An open exercise in the simple workout view: name, target, the last workout and one table of
/// its sets. Logging runs through `IOSWorkoutInlineSetEntry`, extra sets through the set sheet.
struct IOSWorkoutSimpleCard: View {
    let row: IOSWorkoutExerciseRow
    let unitSystem: String
    let intensitySystem: String
    let sessionID: Int64
    let setBadges: [Int64: SessionSetBadge]
    let tapGuard: IOSWorkoutLogTapGuard
    let drafts: IOSWorkoutEntryDrafts
    let onAddSet: (IOSWorkoutSetType) -> Void
    let onEditSet: (ILWorkoutSet) -> Void
    let onDeleteSet: (ILWorkoutSet) -> Void
    let onSaveSet: (ILWorkoutSet, ILSetIntention) async -> Bool
    /// Moving a single exercise; nil hides the entries (superset members move with their header).
    var canMoveUp = false
    var canMoveDown = false
    var onMoveUp: (() -> Void)?
    var onMoveDown: (() -> Void)?
    /// "Übung ersetzen" in the menu; nil hides it.
    var onReplace: (() -> Void)?
    var onSelectChip: ((IOSWorkoutAlternativeChip) -> Void)?

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let tableRows = row.tableRows
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(row.exercise.displayName)
                        .font(.geist(.title3, weight: .bold))
                        .accessibilityAddTraits(.isHeader)
                        .accessibilityLabel(row.spokenTitle)
                    if let part = row.partText {
                        Text(part).font(.geist(.caption, weight: .semibold)).thrymSecondaryText()
                    }
                    IOSWorkoutReplacementLines(row: row)
                }
                Spacer(minLength: 8)
                menu
            }
            if let onSelectChip {
                IOSWorkoutAlternativeChips(chips: row.alternativeChips, onSelect: onSelectChip)
            }
            if row.hasProgramTargets {
                IOSWorkoutProgramTargetView(row: row, unitSystem: unitSystem)
            } else if let targetText {
                Text(targetText)
                    .font(.geist(.subheadline))
                    .thrymSecondaryText()
            }
            if !row.previousSets.isEmpty {
                IOSWorkoutLastSets(
                    sets: row.previousSets,
                    date: row.previousSessionDate,
                    unitSystem: unitSystem,
                    addedLoad: row.exercise.tracksAddedLoad,
                    intensitySystem: iosWorkoutEffectiveIntensitySystem(configuredSystem: intensitySystem, planTarget: row.progressionTarget),
                    samePositionOnly: row.usesPercent
                )
            }

            VStack(spacing: 0) {
                if !dynamicTypeSize.stacksWorkoutTable { tableHead }
                ForEach(tableRows) { item in
                    tableRow(item)
                    if item.id != tableRows.last?.id, !item.isActive, !isActive(after: item, in: tableRows) {
                        Divider()
                    }
                }
            }

            if row.target != nil, row.isComplete {
                Label("Alle geplanten Sätze bestätigt", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).success)
                    .font(.geist(.subheadline))
                    .id(IOSWorkoutCardScrollRequest.entryID(row.id))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(IOSWorkoutCardSurface(
            liquidGlass: appearance == .liquidGlass,
            open: true,
            ember: palette.surface,
            edge: palette.separator
        ))
    }

    private var menu: some View {
        Menu {
            // While the open line is a work set already, that line is the further set.
            Button("Weiterer Satz", systemImage: "plus") { onAddSet(.normal) }
                .disabled(row.tableRows.contains { $0.isActive && $0.type == .normal })
            Button("Aufwärmsatz", systemImage: "flame") { onAddSet(.warmup) }
            Button("Dropsatz", systemImage: "arrow.down.right") { onAddSet(.dropSet) }
            if let onReplace {
                Button("Übung ersetzen", systemImage: "arrow.triangle.2.circlepath", action: onReplace)
            }
            if let onMoveUp, let onMoveDown {
                Divider()
                Button("Nach oben", systemImage: "chevron.up", action: onMoveUp).disabled(!canMoveUp)
                Button("Nach unten", systemImage: "chevron.down", action: onMoveDown).disabled(!canMoveDown)
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .bold))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Aktionen für \(row.exercise.displayName)")
    }

    /// "Ziel 3 × 8 · 80 kg"; a plan without a weight names none.
    private var targetText: String? {
        guard row.target != nil, let target = row.displayTarget else { return nil }
        let goal = String(localized: "Ziel \(target.sets) × \(target.reps)")
        guard target.weightKg != 0 || row.hasBodyweightTarget else { return goal }
        return "\(goal) · \(iosSetLoadText(weightKg: target.weightKg, unitSystem: unitSystem, addedLoad: row.exercise.tracksAddedLoad))"
    }

    private var weightHead: String {
        row.weightEntry.shortLabel(addedLoad: row.exercise.tracksAddedLoad, unitSystem: unitSystem)
    }

    private var tableHead: some View {
        IOSWorkoutTableColumns {
            Text("Satz")
        } weight: {
            Text(weightHead)
        } reps: {
            Text("Wdh.")
        } mark: {
            Color.clear.frame(height: 1)
        }
        .font(.geist(.caption, weight: .semibold))
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .thrymSecondaryText()
        .padding(.bottom, 4)
        // Every line speaks its own units.
        .accessibilityHidden(true)
    }

    private func isActive(after item: IOSWorkoutTableRow, in rows: [IOSWorkoutTableRow]) -> Bool {
        guard let index = rows.firstIndex(where: { $0.id == item.id }), index + 1 < rows.count else { return false }
        return rows[index + 1].isActive
    }

    @ViewBuilder
    private func tableRow(_ item: IOSWorkoutTableRow) -> some View {
        switch item.state {
        case .logged(let set):
            loggedLine(item, set: set)
        case .active:
            // The inner id resets the entry for the next set and when the field changes its
            // meaning; the outer one stays, so the superset jump can scroll to it.
            VStack(spacing: 0) {
                IOSWorkoutInlineSetEntry(
                    row: row,
                    sessionID: sessionID,
                    unitSystem: unitSystem,
                    simpleNumber: item.number,
                    tapGuard: tapGuard,
                    drafts: drafts,
                    intensitySystem: intensitySystem,
                    onSave: onSaveSet
                )
                .id(IOSWorkoutEntryDrafts.entryID(row: row, sessionID: sessionID, unitSystem: unitSystem))
            }
            .id(IOSWorkoutCardScrollRequest.entryID(row.id))
        case .upcoming(let weightKg, let reps, let amrap):
            upcomingLine(item, weightKg: weightKg, reps: reps, amrap: amrap)
        }
    }

    private func loggedLine(_ item: IOSWorkoutTableRow, set: ILWorkoutSet) -> some View {
        let badge = setBadges[set.id]
        return Button {
            // The second tap of a double tap on the check lands here once the line is logged.
            if tapGuard.isOpen() { onEditSet(set) }
        } label: {
            IOSWorkoutTableValues(
                number: item.number,
                word: item.type.tableWord,
                weightHead: weightHead,
                weight: weightText(set.weightKg),
                reps: String(set.reps),
                badge: badge,
                isLogged: true
            )
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("Bearbeiten", systemImage: "pencil") { onEditSet(set) }
            Button("Löschen", systemImage: "trash", role: .destructive) { onDeleteSet(set) }
        }
        .accessibilityLabel("Satz \(item.number), \(item.type.tableWord ?? String(localized: "Arbeitssatz"))")
        .accessibilityValue(
            [
                iosSetValueAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: row.exercise.tracksAddedLoad),
                badge.map(IOSWorkoutRecordMarker.accessibilityText),
                String(localized: "erledigt")
            ].compactMap { $0 }.joined(separator: ", ")
        )
        .accessibilityHint("Satz bearbeiten")
        .accessibilityAction(named: Text("Löschen")) { onDeleteSet(set) }
    }

    private func upcomingLine(_ item: IOSWorkoutTableRow, weightKg: Double, reps: Int, amrap: Bool) -> some View {
        // A prefilled 0 kg an exercise with equipment does not take for granted reads as open.
        let hasWeight = weightKg != 0 || !row.needsEnteredWeight
        let load = iosSetLoadText(weightKg: weightKg, unitSystem: unitSystem, addedLoad: row.exercise.tracksAddedLoad)
        return IOSWorkoutTableValues(
            number: item.number,
            word: item.type.tableWord,
            weightHead: weightHead,
            weight: hasWeight ? weightText(weightKg) : "–",
            reps: reps > 0 ? IOSTrainingMaxText.reps(reps, amrap: amrap) : "–",
            badge: nil,
            isLogged: false
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Satz \(item.number), \(item.type.tableWord ?? String(localized: "Arbeitssatz"))")
        .accessibilityValue(
            [
                reps > 0 && hasWeight
                    ? (amrap
                        ? String(localized: "\(load), mindestens \(reps) Wiederholungen, so viele wie möglich")
                        : String(localized: "\(reps) Wiederholungen, \(load)"))
                    : nil,
                String(localized: "geplant")
            ].compactMap { $0 }.joined(separator: ", ")
        )
    }

    private func weightText(_ kilograms: Double) -> String {
        iosTableWeightText(kilograms: kilograms, assistanceColumn: row.weightEntry.assistance, unitSystem: unitSystem)
    }
}

/// Every other exercise of the simple view: one line with its progress. A superset is one line
/// too, because it opens as a whole.
struct IOSWorkoutCollapsedBlock: View {
    let rows: [IOSWorkoutExerciseRow]
    let onOpen: () -> Void

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let progress = IOSWorkoutBlockProgress(rows: rows)
        let name = rows.map(\.listTitle).joined(separator: " + ")
        let spokenName = rows.map(\.spokenTitle).joined(separator: " + ")
        Button(action: onOpen) {
            HStack(spacing: 10) {
                Text(name)
                    .font(.geist(.body, weight: .semibold))
                    .multilineTextAlignment(.leading)
                Spacer(minLength: 8)
                Text(progress.text)
                    .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                    .thrymSecondaryText()
                    .fixedSize()
                if progress.isDone {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.geist(.body, weight: .semibold))
                        .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).success)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(IOSWorkoutCardSurface(
            liquidGlass: appearance == .liquidGlass,
            open: false,
            ember: palette.surface,
            edge: palette.separator
        ))
        .accessibilityLabel(spokenName)
        .accessibilityValue("\(progress.spokenText), \(String(localized: "Geschlossen"))")
        // A scroll to a member's card or set entry finds the line until the block is open.
        .background {
            ForEach(rows) { row in
                VStack(spacing: 0) {
                    Color.clear.id(IOSWorkoutCardScrollRequest.entryID(row.id))
                }
                .id(IOSWorkoutCardScrollRequest.cardID(row.id))
            }
        }
    }
}

extension DynamicTypeSize {
    /// From here on the columns would squeeze: every line stacks its labelled values.
    var stacksWorkoutTable: Bool { self >= .xxLarge }
}

/// The four columns of the set table: set number, weight, reps, check.
private struct IOSWorkoutTableColumns<Number: View, Weight: View, Reps: View, Mark: View>: View {
    @ScaledMetric(relativeTo: .caption) private var numberWidth: CGFloat = 44
    @ScaledMetric(relativeTo: .caption) private var repsWidth: CGFloat = 76

    @ViewBuilder let number: Number
    @ViewBuilder let weight: Weight
    @ViewBuilder let reps: Reps
    @ViewBuilder let mark: Mark

    var body: some View {
        HStack(alignment: .center, spacing: 8) {
            number.frame(width: numberWidth, alignment: .leading)
            weight.frame(maxWidth: .infinity)
            reps.frame(width: repsWidth)
            mark.frame(width: 56)
        }
    }
}

/// A logged or a coming line.
private struct IOSWorkoutTableValues: View {
    let number: Int
    let word: String?
    let weightHead: String
    let weight: String
    let reps: String
    let badge: SessionSetBadge?
    let isLogged: Bool

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        Group {
            if dynamicTypeSize.stacksWorkoutTable {
                HStack(alignment: .center, spacing: 8) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Satz \(number)").font(.geist(.subheadline, weight: .semibold))
                        details
                        // Side by side while both fit, so a long table stays short.
                        ViewThatFits(in: .horizontal) {
                            HStack(alignment: .top, spacing: 24) { stackedValues }
                            VStack(alignment: .leading, spacing: 4) { stackedValues }
                        }
                    }
                    Spacer(minLength: 8)
                    mark
                }
            } else {
                IOSWorkoutTableColumns {
                    Text("\(number)")
                        .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                        .thrymSecondaryText()
                } weight: {
                    VStack(spacing: 3) {
                        Text(weight).font(valueFont)
                        details
                    }
                } reps: {
                    Text(reps).font(valueFont)
                } mark: {
                    mark
                }
            }
        }
        .foregroundStyle(isLogged ? palette.textPrimary : palette.textSecondary)
        .padding(.vertical, 6)
        .frame(minHeight: 48)
        .contentShape(Rectangle())
    }

    private var valueFont: Font { .geist(.body, weight: isLogged ? .semibold : .regular).monospacedDigit() }

    @ViewBuilder
    private var stackedValues: some View {
        labelled(weightHead, value: weight)
        labelled(String(localized: "Wdh."), value: reps)
    }

    private func labelled(_ label: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(label).font(.geist(.caption)).thrymSecondaryText()
            Text(value).font(valueFont)
        }
    }

    @ViewBuilder
    private var details: some View {
        if word != nil || badge != nil {
            HStack(spacing: 6) {
                if let word {
                    Text(word).font(.geist(.caption2, weight: .semibold)).thrymSecondaryText()
                }
                if let badge { IOSWorkoutRecordMarker(badge: badge) }
            }
        }
    }

    @ViewBuilder
    private var mark: some View {
        if isLogged {
            Image(systemName: "checkmark")
                .font(.system(size: 17, weight: .bold))
                .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).success)
        } else {
            Color.clear.frame(width: 1, height: 1)
        }
    }
}

/// The active line: large fields and the check button. State and saving stay in
/// `IOSWorkoutInlineSetEntry`; `extras` sits below (load distribution, RPE/RIR, error).
struct IOSWorkoutSimpleActiveLine<Extras: View>: View {
    let number: Int
    let word: String?
    let weightHead: String
    /// Nil while the exercise uses the load distribution: the column then shows `loadTotal`.
    let weight: Binding<String>?
    let loadTotal: String
    @Binding var reps: String
    /// Minimum of a set with as many reps as possible: shown as "3+" while the field is empty.
    var amrapMinimum: Int?
    let focus: FocusState<IOSWorkoutSimpleEntry.Field?>.Binding
    let isBusy: Bool
    let onLog: () -> Void
    @ViewBuilder let extras: Extras

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)
        VStack(alignment: .leading, spacing: 10) {
            if dynamicTypeSize.stacksWorkoutTable {
                Text("Satz \(number)").font(.geist(.headline))
                wordText
                if dynamicTypeSize.isAccessibilitySize {
                    stackedFields
                } else {
                    HStack(alignment: .bottom, spacing: 8) { stackedFields }
                }
                checkButton(wide: true)
            } else {
                IOSWorkoutTableColumns {
                    Text("\(number)")
                        .font(.geist(.title3, weight: .bold).monospacedDigit())
                        .accessibilityLabel("Satz \(number)")
                } weight: {
                    VStack(spacing: 3) {
                        weightCell
                        wordText
                    }
                } reps: {
                    repsCell
                } mark: {
                    checkButton(wide: false)
                }
            }
            extras
        }
        .padding(.vertical, 10)
        .background {
            // Reaches past the columns, so they stay in line with the rows around.
            shape.fill(palette.primary.opacity(0.10))
                .overlay { shape.strokeBorder(palette.primary.opacity(0.35)) }
                .padding(.horizontal, -8)
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .contain)
        .toolbar {
            // The number pads have no return key. Only the line that holds the focus adds the
            // buttons, as in `IOSLoadPartsFields`.
            ToolbarItemGroup(placement: .keyboard) {
                if let current = focus.wrappedValue {
                    Spacer()
                    if current == .weight {
                        Button("Nächstes Feld") { focus.wrappedValue = .reps }
                    }
                    Button("Fertig") { focus.wrappedValue = nil }
                }
            }
        }
    }

    @ViewBuilder
    private var wordText: some View {
        if let word {
            Text(word).font(.geist(.caption2, weight: .semibold)).thrymSecondaryText()
        }
    }

    @ViewBuilder
    private var stackedFields: some View {
        stackedField(weightHead) { weightCell }
        stackedField(String(localized: "Wdh.")) { repsCell }
    }

    private func stackedField(_ label: String, @ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.geist(.caption)).thrymSecondaryText().accessibilityHidden(true)
            content()
        }
    }

    @ViewBuilder
    private var weightCell: some View {
        if let weight {
            field(weightHead, text: weight, field: .weight, keyboard: .decimalPad)
        } else {
            Text(loadTotal)
                .font(.geist(.title, weight: .bold).monospacedDigit())
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(maxWidth: .infinity, minHeight: 52)
                .accessibilityLabel(weightHead)
                .accessibilityValue(loadTotal)
        }
    }

    private var repsCell: some View {
        field(
            String(localized: "Wiederholungen"), text: $reps, field: .reps, keyboard: .numberPad,
            placeholder: amrapMinimum.map { IOSTrainingMaxText.reps($0, amrap: true) } ?? "–"
        )
        .modifier(IOSAmrapFieldValue(minimum: amrapMinimum, text: reps))
    }

    private func field(
        _ label: String,
        text: Binding<String>,
        field: IOSWorkoutSimpleEntry.Field,
        keyboard: UIKeyboardType,
        placeholder: String = "–"
    ) -> some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        let focused = focus.wrappedValue == field
        let palette = theme.palette(for: colorScheme)
        return TextField(placeholder, text: text)
            .keyboardType(keyboard)
            .textContentType(.none)
            .font(.geist(.title, weight: .bold).monospacedDigit())
            .multilineTextAlignment(.center)
            .minimumScaleFactor(0.6)
            .focused(focus, equals: field)
            .accessibilityLabel(label)
            .padding(.horizontal, 4)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Color.primary.opacity(0.07), in: shape)
            .overlay { shape.strokeBorder(focused ? palette.primary : Color.primary.opacity(0.12), lineWidth: focused ? 2 : 1) }
            .contentShape(shape)
            .onTapGesture { focus.wrappedValue = field }
    }

    private func checkButton(wide: Bool) -> some View {
        let palette = theme.palette(for: colorScheme)
        return Button(action: onLog) {
            Image(systemName: "checkmark")
                .font(.system(size: 22, weight: .heavy))
                .foregroundStyle(palette.buttonText)
                .frame(width: wide ? nil : 56, height: 56)
                .frame(maxWidth: wide ? .infinity : nil)
                .background(palette.primary, in: Capsule())
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .opacity(isBusy ? 0.5 : 1)
        .disabled(isBusy)
        .accessibilityLabel("Satz \(number) loggen")
    }
}

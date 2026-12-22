import Shared
import SwiftUI

// Cardio in the running workout: one block with time, distance or intervals instead of a set with
// weight and reps. The same card in the detailed and the simple view; only the detailed one asks
// for the effort. Rules: `CardioInput` in `:shared`.

/// What an open block starts with, see `CardioPrefill`.
struct IOSCardioPrefill: Equatable {
    var draft = IOSCardioDraft()
    var distanceHint: IOSCardioDistanceHint?
}

/// What was entered for an open block without logging it yet.
struct IOSCardioEntry: Equatable {
    /// The start of the entry; an entry still showing it was not touched.
    let prefill: IOSCardioPrefill
    var draft: IOSCardioDraft
    var rpe: Double?

    init(prefill: IOSCardioPrefill) {
        self.prefill = prefill
        draft = prefill.draft
    }

    /// The entry to go on with: untouched fields follow the current prefill, typed ones stay.
    func restored(prefill current: IOSCardioPrefill) -> IOSCardioEntry {
        var entry = IOSCardioEntry(prefill: current)
        if draft != prefill.draft { entry.draft = draft }
        entry.rpe = rpe
        return entry
    }
}

extension IOSWorkoutExerciseRow {
    var isCardio: Bool { exercise.isCardio }

    func cardioFormat(unitSystem: String) -> IOSCardioFormat {
        IOSCardioFormat(exercise: exercise, unitSystem: unitSystem)
    }

    /// The blocks of the previous workout in their order.
    var previousCardioBlocks: [ILCardioBlock] {
        previousSets.sorted { ($0.setNumber, $0.id) < ($1.setNumber, $1.id) }.compactMap(\.cardio)
    }

    /// Start of the next block: from the plan, else from last time. The distance stays empty.
    var cardioPrefill: IOSCardioPrefill {
        let index = Int32(clamping: sets.count)
        // A replacement goes on with the blocks still open at its slot.
        let planned = CardioPlan.shared.blockAt(setTargets: (replacementSlots ?? target?.setTargets ?? []).shared, index: index)
        let prefill = CardioInput.shared.prefill(
            planned: planned,
            last: CardioInput.shared.lastFor(
                index: index,
                lastWorkout: previousCardioBlocks.map(\.shared),
                today: sets.compactMap { $0.cardio?.shared }
            ),
            profile: CardioProfile.companion.forExercise(storedName: exercise.name)
        )
        return IOSCardioPrefill(
            draft: IOSCardioDraft(prefill.draft),
            distanceHint: prefill.distanceHintMeters.map {
                IOSCardioDistanceHint(meters: $0.doubleValue, isTarget: planned?.distanceMeters != nil)
            }
        )
    }

    /// Where the open block keeps what was typed. Without its number: deleting an earlier block
    /// renumbers it. Another exercise in the slot, or a unit that changes what a field means, is a new entry.
    func cardioEntryID(sessionID: Int64, unitSystem: String) -> String {
        "\(sessionID)-\(id)-\(exercise.id)-cardio-\(unitSystem)"
    }

    /// The set a block is saved as.
    func cardioSet(_ block: ILCardioBlock, rpe: Double?, sessionID: Int64, completedAt: Int64) -> ILWorkoutSet {
        ILWorkoutSet(
            sessionId: sessionID, exerciseId: exercise.id, setNumber: nextSetNumber,
            setType: IOSWorkoutSetType.normal.rawValue, completedAt: completedAt, rpe: rpe,
            planTargetSnapshotId: targetID, cardio: block
        )
    }
}

/// An exercise measured in time and distance: target, last time, the logged blocks, the open one
/// and the blocks still to come.
struct IOSWorkoutCardioCard: View {
    let row: IOSWorkoutExerciseRow
    let unitSystem: String
    let sessionID: Int64
    let isSimple: Bool
    /// "Plan" / "Ad-hoc" in the detailed view of a plan workout.
    var showsOriginBadge = false
    var showsRPE = false
    let tapGuard: IOSWorkoutLogTapGuard
    let drafts: IOSWorkoutEntryDrafts
    /// A further block after the planned ones, in the sheet.
    let onAddBlock: () -> Void
    let onEditSet: (ILWorkoutSet) -> Void
    let onDeleteSet: (ILWorkoutSet) -> Void
    let onSaveSet: (ILWorkoutSet, ILSetIntention) async -> Bool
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

    private var format: IOSCardioFormat { row.cardioFormat(unitSystem: unitSystem) }
    /// A free exercise always offers the next block, a planned one until its blocks are done.
    private var isOpen: Bool { row.target == nil || !row.isComplete }

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        VStack(alignment: .leading, spacing: 12) {
            header
            if let onSelectChip {
                IOSWorkoutAlternativeChips(chips: row.alternativeChips, onSelect: onSelectChip)
            }
            if row.target != nil { targetLine }
            lastTimeLine
            if !row.sets.isEmpty { loggedBlocks }
            if isOpen {
                // The outer id stays for the next block, so the superset jump can scroll to it.
                VStack(spacing: 0) {
                    IOSWorkoutCardioBlockEntry(
                        row: row, unitSystem: unitSystem, sessionID: sessionID, showsRPE: showsRPE,
                        tapGuard: tapGuard, drafts: drafts, onSave: onSaveSet
                    )
                    // With the number, so the next block starts with its own prefill.
                    .id("\(row.cardioEntryID(sessionID: sessionID, unitSystem: unitSystem))-\(row.nextSetNumber)")
                }
                .id(IOSWorkoutCardScrollRequest.entryID(row.id))
                comingBlocks
            } else {
                Label("Alle geplanten Sätze bestätigt", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).success)
                    .font(.geist(.subheadline))
                    .id(IOSWorkoutCardScrollRequest.entryID(row.id))
                if !isSimple {
                    Button("Weiterer Block", action: onAddBlock)
                        .font(.geist(.subheadline))
                        .frame(minHeight: 44)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .modifier(IOSWorkoutCardSurface(
            liquidGlass: appearance == .liquidGlass,
            open: isSimple || isOpen,
            ember: palette.surface,
            edge: palette.separator
        ))
    }

    /// Large type gets the whole width for the name, with the buttons below.
    private var header: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
            : AnyLayout(HStackLayout(alignment: .top, spacing: 8))
        return layout {
            title.frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            HStack(alignment: .top, spacing: 8) { controls }
        }
    }

    private var title: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(row.exercise.displayName)
                .font(isSimple ? .geist(.title3, weight: .bold) : .geist(.headline, weight: .semibold))
                .accessibilityAddTraits(.isHeader)
                .accessibilityLabel(row.spokenTitle)
            IOSWorkoutReplacementLines(row: row)
            if !isSimple {
                HStack(spacing: 8) {
                    Text(row.exercise.categoryDisplayName).fixedSize()
                    if showsOriginBadge {
                        Text(row.target == nil ? String(localized: "Ad-hoc") : String(localized: "Plan"))
                            .font(.geist(.caption, weight: .bold))
                            .fixedSize()
                            .padding(.horizontal, 6)
                            .padding(.vertical, 3)
                            .background(theme.palette(for: colorScheme).primary.opacity(0.12), in: Capsule())
                            .thrymAccentText()
                    }
                }
                .font(.geist(.caption))
                .thrymSecondaryText()
            }
        }
    }

    @ViewBuilder
    private var controls: some View {
        if !isSimple, let onMoveUp, let onMoveDown {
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
            // While a block is open, that block is the further one.
            Button("Weiterer Block", systemImage: "plus", action: onAddBlock).disabled(isOpen)
            if let onReplace {
                Button("Übung ersetzen", systemImage: "arrow.triangle.2.circlepath", action: onReplace)
            }
            if isSimple, let onMoveUp, let onMoveDown {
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

    /// "Ziel 8 × 1:00 / 1:00" and "0/1". During a deload nothing changes here, which the line says.
    private var targetLine: some View {
        // A replacement shows the blocks still open at its slot.
        let target = row.isReplacement
            ? format.target(blockCount: row.loggingSlots.count, setTargets: row.replacementSlots ?? [])
            : format.target(blockCount: row.target?.target.sets ?? 1, setTargets: row.target?.setTargets ?? [])
        let planned = row.loggingSlots.count
        let done = planned - (row.remainingPlannedSets ?? 0)
        return VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Label("Ziel \(target.unbroken)", systemImage: "target")
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 8)
                Text(verbatim: "\(done)/\(planned)")
                    .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Ziel \(target.spoken)")
            .accessibilityValue("\(done) / \(planned) Sätze")
            if row.deloadMode != "NONE" {
                Text("Cardio bleibt beim Deload unverändert.").fixedSize(horizontal: false, vertical: true)
            }
        }
        .font(.geist(.subheadline))
        .thrymSecondaryText()
    }

    @ViewBuilder
    private var lastTimeLine: some View {
        let lines = row.previousCardioBlocks.map { format.result($0) }
        if !lines.isEmpty {
            Label {
                Text("Zuletzt: \(lines.map(\.unbroken).joined(separator: IOSPlannedSetsText.separator))")
                    .fixedSize(horizontal: false, vertical: true)
            } icon: {
                Image(systemName: "clock.arrow.circlepath")
            }
            .font(.geist(.caption))
            .foregroundStyle(theme.palette(for: colorScheme).information)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Zuletzt: \(lines.map(\.spoken).joined(separator: IOSPlannedSetsText.separator))")
        }
    }

    private var loggedBlocks: some View {
        VStack(spacing: 0) {
            ForEach(Array(row.sets.enumerated()), id: \.element.id) { index, set in
                if index > 0 { Divider() }
                IOSWorkoutCardioLoggedBlock(
                    number: index + 1, set: set, format: format, showsRPE: showsRPE,
                    onEdit: {
                        // The second tap of a double tap on the check lands here once it is logged.
                        if tapGuard.isOpen() { onEditSet(set) }
                    },
                    onDelete: { onDeleteSet(set) }
                )
            }
        }
    }

    /// The planned blocks after the open one.
    @ViewBuilder
    private var comingBlocks: some View {
        let slots = row.loggingSlots
        if slots.count > row.sets.count + 1 {
            VStack(spacing: 0) {
                ForEach((row.sets.count + 1)..<slots.count, id: \.self) { index in
                    let target = slots[index].cardio.map { format.target($0) }
                    if index > row.sets.count + 1 { Divider() }
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        Text("Block \(index + 1)")
                        Spacer(minLength: 8)
                        Text(target?.unbroken ?? "–").multilineTextAlignment(.trailing)
                    }
                    .font(.geist(.subheadline).monospacedDigit())
                    .thrymSecondaryText()
                    .frame(minHeight: 44)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("Block \(index + 1)")
                    .accessibilityValue([target?.spoken, String(localized: "geplant")].compactMap { $0 }.joined(separator: ", "))
                }
            }
        }
    }
}

/// A logged block. A tap corrects it.
private struct IOSWorkoutCardioLoggedBlock: View {
    let number: Int
    let set: ILWorkoutSet
    let format: IOSCardioFormat
    let showsRPE: Bool
    let onEdit: () -> Void
    let onDelete: () -> Void

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let result = set.cardio.map { format.result($0) } ?? IOSPlannedSetsLine(text: "–", spoken: "–")
        let effort = showsRPE
            ? iosWorkoutFormatIntensity(storedRPE: set.rpe, intensitySystem: "RPE").map { "RPE \($0)" }
            : nil
        Button(action: onEdit) {
            HStack(alignment: .center, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Block \(number)").font(.geist(.caption, weight: .semibold)).thrymSecondaryText()
                    Text(result.unbroken).font(.geist(.body, weight: .semibold).monospacedDigit())
                    if let effort { Text(effort).font(.geist(.caption)).thrymSecondaryText() }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 8)
                Image(systemName: "checkmark")
                    .font(.system(size: 17, weight: .bold))
                    .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).success)
            }
            .padding(.vertical, 8)
            .frame(minHeight: 48)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("Bearbeiten", systemImage: "pencil", action: onEdit)
            Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
        }
        .accessibilityLabel("Block \(number) erledigt: \([result.spoken, effort].compactMap { $0 }.joined(separator: ", "))")
        .accessibilityHint("Block bearbeiten")
        .accessibilityAction(named: Text("Block löschen"), onDelete)
    }
}

/// The open block: its fields and the one button that logs it.
private struct IOSWorkoutCardioBlockEntry: View {
    let row: IOSWorkoutExerciseRow
    let unitSystem: String
    let sessionID: Int64
    let showsRPE: Bool
    let tapGuard: IOSWorkoutLogTapGuard
    let drafts: IOSWorkoutEntryDrafts
    let onSave: (ILWorkoutSet, ILSetIntention) async -> Bool

    @State private var entry: IOSCardioEntry
    @State private var problem: IOSCardioProblem?
    @State private var error: String?
    @State private var busy = false
    @FocusState private var focus: CardioField?
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance

    init(
        row: IOSWorkoutExerciseRow, unitSystem: String, sessionID: Int64, showsRPE: Bool,
        tapGuard: IOSWorkoutLogTapGuard, drafts: IOSWorkoutEntryDrafts,
        onSave: @escaping (ILWorkoutSet, ILSetIntention) async -> Bool
    ) {
        self.row = row
        self.unitSystem = unitSystem
        self.sessionID = sessionID
        self.showsRPE = showsRPE
        self.tapGuard = tapGuard
        self.drafts = drafts
        self.onSave = onSave
        _entry = State(initialValue: drafts.cardioEntry(for: row, sessionID: sessionID, unitSystem: unitSystem))
    }

    private var format: IOSCardioFormat { row.cardioFormat(unitSystem: unitSystem) }
    private var entryID: String { row.cardioEntryID(sessionID: sessionID, unitSystem: unitSystem) }
    private var number: Int { row.sets.count + 1 }

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous)
        VStack(alignment: .leading, spacing: 12) {
            Text("Block \(number)").font(.geist(.headline)).accessibilityAddTraits(.isHeader)
            IOSCardioFields(
                draft: $entry.draft, format: format, distanceHint: entry.prefill.distanceHint,
                focus: $focus, problem: $problem
            )
            // The decimal pad has no colon.
            Text(IOSCardioFields.hint(isInterval: entry.draft.isInterval))
                .font(.geist(.caption))
                .thrymSecondaryText()
                .fixedSize(horizontal: false, vertical: true)
            if showsRPE {
                ViewThatFits(in: .horizontal) {
                    HStack {
                        Text("RPE (optional)").font(.geist(.subheadline)).lineLimit(1).accessibilityHidden(true)
                        Spacer(minLength: 8)
                        IOSCardioRPEPicker(rpe: $entry.rpe).labelsHidden().fixedSize().frame(minHeight: 44)
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        Text("RPE (optional)").font(.geist(.subheadline)).accessibilityHidden(true)
                        IOSCardioRPEPicker(rpe: $entry.rpe).labelsHidden().frame(minHeight: 44)
                    }
                }
            }
            if let error { Text(error).font(.geist(.caption)).foregroundStyle(.red) }
            logButton
        }
        .padding(12)
        .background {
            shape.fill(palette.primary.opacity(0.10))
                .overlay { shape.strokeBorder(palette.primary.opacity(0.35)) }
        }
        .accessibilityElement(children: .contain)
        .modifier(IOSCardioKeyboardBar(focus: $focus, isInterval: entry.draft.isInterval))
        .modifier(IOSWorkoutKeyboardClearance(rowID: row.id, isFocused: focus != nil))
        // A corrected earlier block may change the start of this one; typed values stay.
        .onChange(of: row.cardioPrefill) { _, prefill in entry = entry.restored(prefill: prefill) }
        .onChange(of: entry) { _, entry in drafts.cardio[entryID] = entry }
    }

    @ViewBuilder
    private var logButton: some View {
        let label = Label("Block \(number) loggen", systemImage: "checkmark")
        Group {
            if appearance == .liquidGlass {
                Button { Task { await log() } } label: { label }
                    .buttonStyle(IOSWorkoutGlassPrimaryButtonStyle())
            } else {
                Button { Task { await log() } } label: { label.frame(maxWidth: .infinity).padding(.vertical, 8) }
                    .buttonStyle(.borderedProminent)
                    .thrymButtonText()
            }
        }
        .disabled(busy)
        .accessibilityLabel(logLabel)
        .accessibilityInputLabels([Text("Block \(number) loggen")])
        .accessibilityIdentifier("cardio-log-\(row.id)")
    }

    private var logLabel: String {
        if case .success(let block) = entry.draft.read(format: format) {
            return String(localized: "Block \(number) abhaken: \(format.result(block).spoken)")
        }
        return String(localized: "Werte für Block \(number) eintragen")
    }

    private func log() async {
        guard !busy, tapGuard.isOpen() else { return }
        error = nil
        switch entry.draft.read(format: format) {
        case .failure(let found):
            problem = found
            focus = found.field
        case .success(let block):
            busy = true
            defer { busy = false }
            tapGuard.block()
            focus = nil
            let set = row.cardioSet(
                block, rpe: showsRPE ? entry.rpe : nil, sessionID: sessionID,
                completedAt: Int64(Date().timeIntervalSince1970 * 1_000)
            )
            if await drafts.logCardio(entryID: entryID, { await onSave(set, .unknown) }) {
                tapGuard.block()
            } else {
                error = String(localized: "Satz konnte nicht gespeichert werden. Deine Eingaben bleiben erhalten.")
            }
        }
    }
}

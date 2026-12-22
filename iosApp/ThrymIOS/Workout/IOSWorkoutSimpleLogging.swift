import Foundation
import Shared

// Rules of the simple workout view ("Trainingsansicht: Einfach"): the table of an exercise, what
// the check button may log and what a correction keeps. Views are in `IOSWorkoutSimpleCard`.

extension SettingsFormState {
    var usesSimpleWorkoutLogging: Bool { workoutLoggingStyle == "SIMPLE" }
}

/// One line of the table of an open exercise.
struct IOSWorkoutTableRow: Identifiable, Equatable {
    enum State: Equatable {
        case logged(ILWorkoutSet)
        /// The one line with input fields and the check button.
        case active
        /// An open plan slot after the active one, with the values it will be prefilled with.
        /// `amrap`: `reps` is the minimum, the field starts empty.
        case upcoming(weightKg: Double, reps: Int, amrap: Bool = false)
    }

    let id: String
    let number: Int
    let type: IOSWorkoutSetType
    let state: State

    var isActive: Bool { state == .active }
}

extension IOSWorkoutExerciseRow {
    /// The plan slot the next set fills: its position and its type; nil without an open slot.
    private var nextSlotIndex: Int? { matchedSlots.firstIndex { $0 == nil } }

    /// Type of the set the active line logs: always the plan slot's, else a normal work set.
    /// The setting "Warmup standardmäßig markieren" does not apply to the simple view.
    var tableSetType: IOSWorkoutSetType {
        nextPlannedSet.flatMap { IOSWorkoutSetType(rawValue: $0.kind) } ?? .normal
    }

    /// Plan exercise: one line per slot in plan order, numbered by slot, then the logged sets
    /// without a slot. Free exercise: the logged sets, then the active line, numbered by position.
    /// At most one line is active; none once every slot is filled.
    var tableRows: [IOSWorkoutTableRow] {
        guard target != nil else {
            return sets.enumerated().map { loggedRow($1, number: $0 + 1) }
                + [IOSWorkoutTableRow(id: "active", number: sets.count + 1, type: tableSetType, state: .active)]
        }
        let slots = loggingSlots
        let matches = matchedSlots
        let activeIndex = nextSlotIndex
        let upcoming = upcomingPrefills(slots: slots, matches: matches)
        var rows: [IOSWorkoutTableRow] = slots.indices.map { index in
            if let setIndex = matches[index] { return loggedRow(sets[setIndex], number: index + 1) }
            if index == activeIndex {
                return IOSWorkoutTableRow(id: "active", number: index + 1, type: tableSetType, state: .active)
            }
            let prefill = upcoming[index] ?? (0, 0)
            return IOSWorkoutTableRow(
                id: "slot-\(index)",
                number: index + 1,
                type: IOSWorkoutSetType(rawValue: slots[index].kind) ?? .normal,
                state: .upcoming(weightKg: prefill.0, reps: prefill.1, amrap: slots[index].amrap)
            )
        }
        let matched = Set(matches.compactMap { $0 })
        for (offset, index) in sets.indices.filter({ !matched.contains($0) }).enumerated() {
            rows.append(loggedRow(sets[index], number: slots.count + offset + 1))
        }
        return rows
    }

    /// Number of the active line; `nextSetNumber` would count extra sets too.
    var activeTableNumber: Int? { tableRows.first(where: \.isActive)?.number }

    /// Number the table shows for a logged set; the stored one has gaps after a deletion.
    func tableNumber(of set: ILWorkoutSet) -> Int? {
        tableRows.first { row in
            if case .logged(let logged) = row.state { return logged.id == set.id }
            return false
        }?.number
    }

    private func loggedRow(_ set: ILWorkoutSet, number: Int) -> IOSWorkoutTableRow {
        IOSWorkoutTableRow(id: "set-\(set.id)", number: number, type: resolvedIOSWorkoutSetType(set), state: .logged(set))
    }

    /// Prefills of the slots after the active one, by slot index. Individual set targets bring
    /// their own values, otherwise it is the prefill of the active line. A replacement keeps
    /// its own prefill and takes only the slot's reps (`replacementReps`), as on Android. With
    /// the load distribution the previous workout decides set by set, so the earlier open slots
    /// count as logged with their prefill.
    private func upcomingPrefills(slots: [ILPlannedSet], matches: [Int?]) -> [Int: (Double, Int)] {
        let individual = !isReplacement && target?.setTargets.isEmpty == false
        var assumed = sets
        var result: [Int: (Double, Int)] = [:]
        for index in slots.indices where matches[index] == nil {
            let slot = slots[index]
            var weight = individual
                ? SetLoad.shared.usableKg(category: exercise.category, weightKg: slot.weightKg)?.doubleValue ?? 0
                : defaultWeightKg
            let reps = isReplacement ? replacementReps(for: slot) : individual ? slot.reps : targetReps
            if usesLoadDistribution {
                let parts = IOSLoadDistribution.prefill(
                    currentSets: assumed, previousSets: previousSets, fallbackTotalKg: weight,
                    slotKind: slot.kind, usesPercent: usesPercent
                )
                weight = parts.totalKg
                assumed.append(ILWorkoutSet(
                    setNumber: (assumed.map(\.setNumber).max() ?? 0) + 1,
                    reps: reps,
                    weightKg: weight,
                    setType: slot.kind
                ).withLoadParts(parts))
            }
            result[index] = (weight, reps)
        }
        return result
    }

    /// An exercise with equipment does not take the prefilled 0 kg for granted: its weight field
    /// starts empty and the check asks for a weight. A typed 0 is logged. Bodyweight and assisted
    /// exercises and a plan that targets the own body weight do mean 0 kg.
    var needsEnteredWeight: Bool { !exercise.tracksAddedLoad && !hasBodyweightTarget }

    /// RPE/RIR is asked for only where the plan steers by it, and only for rated work sets.
    var showsTableIntensity: Bool {
        // A replacement takes no plan settings of the planned exercise.
        IOSWorkoutSimpleEntry.steersByIntensity(progressionTarget) && [.normal, .failure].contains(tableSetType)
    }
}

/// The values the open entry starts with, as field texts.
struct IOSWorkoutSimplePrefill: Equatable {
    let weight: String
    let loads: IOSLoadPartsInput
    let reps: String

    /// The detailed view shows a 0 kg prefill, the active line asks for the weight then.
    init(row: IOSWorkoutExerciseRow, unitSystem: String, isDetailed: Bool = false) {
        weight = !isDetailed && row.defaultWeightKg == 0 && row.needsEnteredWeight
            ? ""
            : row.entryWeightText(unitSystem: unitSystem)
        loads = row.usesLoadDistribution
            ? IOSLoadPartsInput(parts: row.defaultLoadParts, unitSystem: unitSystem)
            : IOSLoadPartsInput()
        reps = row.prefilledReps > 0 ? String(row.prefilledReps) : ""
    }
}

/// What the athlete entered in an active line without logging it yet.
struct IOSWorkoutEntryDraft: Equatable {
    /// The values the line started with; a field still showing them was not touched.
    let prefill: IOSWorkoutSimplePrefill
    var weight: String
    var loads: IOSLoadPartsInput
    var reps: String
    var intensity: String
    let intensityScale: String

    init(prefill: IOSWorkoutSimplePrefill, weight: String? = nil, loads: IOSLoadPartsInput? = nil, reps: String? = nil, intensity: String = "", intensityScale: String) {
        self.prefill = prefill
        self.weight = weight ?? prefill.weight
        self.loads = loads ?? prefill.loads
        self.reps = reps ?? prefill.reps
        self.intensity = intensity
        self.intensityScale = intensityScale
    }

    /// The entry to show again: touched fields keep their text, the others follow the current
    /// prefill. An effort of another scale would mean something else, so it is dropped.
    func restored(prefill current: IOSWorkoutSimplePrefill, intensityScale scale: String) -> IOSWorkoutEntryDraft {
        IOSWorkoutEntryDraft(
            prefill: current,
            weight: weight == prefill.weight ? nil : weight,
            loads: loads == prefill.loads ? nil : loads,
            reps: reps == prefill.reps ? nil : reps,
            intensity: scale == intensityScale ? intensity : "",
            intensityScale: scale
        )
    }
}

/// Keeps the entered values of a line while its exercise is closed: opening another exercise takes
/// the line off the screen. One object serves the whole workout.
@MainActor
final class IOSWorkoutEntryDrafts {
    private var drafts: [String: IOSWorkoutEntryDraft] = [:]
    /// The open blocks of cardio exercises, by `cardioEntryID`.
    var cardio: [String: IOSCardioEntry] = [:]

    nonisolated init() {}

    /// The open block of a cardio exercise as it was left, or its prefill.
    func cardioEntry(for row: IOSWorkoutExerciseRow, sessionID: Int64, unitSystem: String) -> IOSCardioEntry {
        let prefill = row.cardioPrefill
        return cardio[row.cardioEntryID(sessionID: sessionID, unitSystem: unitSystem)]?.restored(prefill: prefill)
            ?? IOSCardioEntry(prefill: prefill)
    }

    /// Logs an open block. The next one can be on screen before `save` returns, so the values go
    /// first and come back if saving failed.
    func logCardio(entryID: String, _ save: () async -> Bool) async -> Bool {
        let entry = cardio.removeValue(forKey: entryID)
        let isSaved = await save()
        if !isSaved { cardio[entryID] = entry }
        return isSaved
    }

    subscript(entryID: String) -> IOSWorkoutEntryDraft? {
        get { drafts[entryID] }
        set { drafts[entryID] = newValue }
    }

    func removeAll() {
        drafts = [:]
        cardio = [:]
    }

    /// Forgets what was typed for one card, e.g. when its slot changes the exercise.
    func remove(rowID: String, sessionID: Int64) {
        let prefix = "\(sessionID)-\(rowID)-"
        drafts = drafts.filter { !$0.key.hasPrefix(prefix) }
        cardio = cardio.filter { !$0.key.hasPrefix(prefix) }
    }

    /// Identity of an open entry: another exercise in the slot, another set, or a field that changes
    /// its meaning, is a new one.
    nonisolated static func entryID(row: IOSWorkoutExerciseRow, sessionID: Int64, unitSystem: String) -> String {
        "\(sessionID)-\(row.id)-\(row.exercise.id)-\(row.nextSetNumber)-\(unitSystem)-\(row.usesLoadDistribution)-\(row.weightEntry.assistance)"
    }
}

enum IOSWorkoutSimpleEntry {
    enum Field: Hashable {
        case weight
        case reps
    }

    /// The first field without a usable value; nil when the set can be logged.
    static func missingField(
        row: IOSWorkoutExerciseRow,
        weight: String,
        loads: IOSLoadPartsInput,
        reps: String,
        unitSystem: String
    ) -> Field? {
        if row.usesLoadDistribution {
            let blank = IOSLoadPosition.allCases.allSatisfy {
                loads[$0].trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
            if !loads.isValid || (blank && row.needsEnteredWeight) { return .weight }
        } else if row.weightEntry.kilograms(entered: IOSNumber.parse(weight), unitSystem: unitSystem) == nil {
            return .weight
        }
        return (IOSNumber.parseInt(reps) ?? 0) > 0 ? nil : .reps
    }

    /// The reps after − or +. An empty field with a minimum starts at it; 0 empties the field.
    static func adjustedReps(_ text: String, by delta: Int, amrapMinimum: Int?) -> String {
        if delta > 0, let amrapMinimum, text.trimmingCharacters(in: .whitespaces).isEmpty { return String(amrapMinimum) }
        let next = max(0, (IOSNumber.parseInt(text) ?? 0) + delta)
        return next > 0 ? String(next) : ""
    }

    static func steersByIntensity(_ target: ILWorkoutPlanTarget?) -> Bool {
        target?.progression.scheme.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() == "RPE_RIR"
    }
}

/// Lets a double tap log one set only: another active line, also one of another exercise, takes
/// the place of the one just logged. The check, the logged and the collapsed lines ignore taps for
/// a moment after an accepted tap and again after the save. One guard serves the whole workout. Times are uptime seconds.
@MainActor
final class IOSWorkoutLogTapGuard {
    nonisolated static let settleSeconds: TimeInterval = 0.5

    private var blockedUntil: TimeInterval = -.infinity

    nonisolated init() {}

    func block(now: TimeInterval = ProcessInfo.processInfo.systemUptime) {
        blockedUntil = now + Self.settleSeconds
    }

    /// Takes a tap: the second one of a double tap is refused.
    func accept(now: TimeInterval = ProcessInfo.processInfo.systemUptime) -> Bool {
        guard isOpen(now: now) else { return false }
        block(now: now)
        return true
    }

    func isOpen(now: TimeInterval = ProcessInfo.processInfo.systemUptime) -> Bool {
        now >= blockedUntil
    }
}

/// What the correction of a logged set keeps in the simple view. Type, intention and everything
/// else the sheet does not show stay as stored.
enum IOSWorkoutSimpleCorrection {
    static func showsIntensity(set: ILWorkoutSet, target: ILWorkoutPlanTarget?, intensitySystem: String) -> Bool {
        intensitySystem != "OFF" && (set.rpe != nil || IOSWorkoutSimpleEntry.steersByIntensity(target))
    }

    /// The stored value as long as the field was not changed or not shown, else `entered`. So a
    /// mere reps edit never rounds a weight shown in lb or an RPE, and never drops a hidden RPE.
    static func value(stored: Double?, text: String, initialText: String, isShown: Bool = true, entered: () throws -> Double?) rethrows -> Double? {
        !isShown || text == initialText ? stored : try entered()
    }
}

/// Progress of a collapsed block (one exercise or a whole superset).
struct IOSWorkoutBlockProgress: Equatable {
    let logged: Int
    /// Plan slots of the block; 0 for an exercise without a plan.
    let planned: Int
    let isDone: Bool

    init(rows: [IOSWorkoutExerciseRow]) {
        planned = rows.plannedSetCount
        logged = planned > 0
            ? planned - rows.reduce(0) { $0 + ($1.remainingPlannedSets ?? 0) }
            : rows.reduce(0) { $0 + $1.sessionSets.count }
        isDone = !rows.isEmpty && rows.allSatisfy { $0.target != nil && $0.isComplete }
    }

    var text: String { planned > 0 ? "\(logged)/\(planned)" : ilSetCountText(logged) }

    var spokenText: String {
        let count = planned > 0 ? String(localized: "\(logged) / \(planned) Sätze") : ilSetCountText(logged)
        return isDone ? "\(count), \(String(localized: "erledigt"))" : count
    }
}

/// Whether the block the athlete tapped open still has planned sets to log. When its last one is
/// logged, the tap has done its job and the plan decides again.
struct IOSWorkoutTappedBlock: Equatable {
    let rowID: String?
    let hasOpenSets: Bool

    func isFinished(after previous: IOSWorkoutTappedBlock) -> Bool {
        rowID != nil && rowID == previous.rowID && previous.hasOpenSets && !hasOpenSets
    }
}

extension IOSWorkoutExerciseLayout {
    func groupID(containing rowID: String?) -> String? {
        guard let rowID else { return nil }
        return groups.first { group in group.rows.contains { $0.id == rowID } }?.id
    }

    /// The one open block of the simple view: the tapped one, else the current one (the exercise
    /// just added or the plan's focus). A free workout has no focus; there it is the exercise
    /// added last. Nil once the plan is done.
    func openGroupID(tappedRowID: String?, addedFocusRowID: String?, lastAddedRowID: String?) -> String? {
        if let tapped = groupID(containing: tappedRowID) { return tapped }
        if let index = currentGroupIndex(addedFocusRowID: addedFocusRowID) { return groups[index].id }
        guard rows.allSatisfy({ $0.target == nil }) else { return nil }
        return groupID(containing: lastAddedRowID) ?? groups.last?.id
    }

    func firstRowID(groupID: String?) -> String? {
        groups.first { $0.id == groupID }?.rows.first?.id
    }

    func tappedBlock(rowID: String?) -> IOSWorkoutTappedBlock {
        IOSWorkoutTappedBlock(
            rowID: rowID,
            hasOpenSets: groupID(containing: rowID).map(hasOpenPlannedSets(groupID:)) ?? false
        )
    }
}

/// Number of a table cell in the weight column. The column head names what it means; a value that
/// means the opposite (an added load in an assisted exercise, support elsewhere) carries a sign.
func iosTableWeightText(kilograms: Double, assistanceColumn: Bool, unitSystem: String) -> String {
    let number = iosWorkoutDecimal(IOSWeight.display(kg: abs(kilograms), unit: unitSystem))
    if assistanceColumn { return kilograms > 0 ? "+\(number)" : number }
    return kilograms < 0 ? "\u{2212}\(number)" : number
}

extension IOSWorkoutSetType {
    /// Small word in the table line; a normal work set needs none.
    var tableWord: String? {
        switch self {
        case .normal: return nil
        case .warmup: return String(localized: "Aufwärmsatz")
        case .dropSet: return String(localized: "Dropsatz")
        case .failure: return String(localized: "Versagen")
        case .backoff: return String(localized: "Backoff")
        }
    }
}

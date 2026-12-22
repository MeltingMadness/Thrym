import Foundation
import Shared

/// One row of `IOSSetTargetsDraft`, with its numbers as text so that no keystroke is lost.
struct IOSSetDraft: Identifiable, Equatable {
    let id = UUID()
    var kind = "NORMAL"
    var weight = "0"
    /// Whether `weight` is a load or the support; fixed when the set is added.
    var weightEntry = IOSWeightEntry(assistance: false)
    var reps = "10"
    /// `percent` of a training max counts instead of `weight`.
    var usesPercent = false
    var percent = ""
    /// The exercise whose training max counts; nil is the own one.
    var referenceID: Int64?
    var amrap = false
    /// Program week from 1; nil is every week.
    var week: Int?

    var isWorkSet: Bool { kind != "WARMUP" }

    /// The same values in a new row.
    func copy() -> IOSSetDraft {
        IOSSetDraft(
            kind: kind, weight: weight, weightEntry: weightEntry, reps: reps, usesPercent: usesPercent,
            percent: percent, referenceID: referenceID, amrap: amrap, week: week
        )
    }
}

/// Why the form cannot be applied. `week` is the one the message names and the form should show.
enum IOSSetTargetsProblem: Error, Equatable {
    case values(week: Int?)
    case percent(week: Int)
    case weekMissing(Int)
    case weekEmpty(Int)

    var week: Int? {
        switch self {
        case .values(let week): return week
        case .percent(let week), .weekMissing(let week), .weekEmpty(let week): return week
        }
    }

    var message: String {
        switch self {
        case .values: return String(localized: "Bitte gültige Werte und mindestens einen Arbeitssatz angeben.")
        case .percent: return String(localized: "Gib 5 bis 150 Prozent in Schritten von 0,5 ein.")
        case .weekMissing(let week):
            return String(localized: "Woche \(week) fehlt. Die Wochen müssen ohne Lücke ab Woche 1 zählen.")
        case .weekEmpty(let week):
            return String(localized: "Woche \(week) braucht mindestens einen Arbeitssatz.")
        }
    }
}

/// The form of the individual set targets of one exercise. `weekCount` is 0 while every week has
/// the same sets; the form then has no weeks at all. Same behaviour as Android's `SetTargetsDraft`.
struct IOSSetTargetsDraft: Equatable {
    private static let maxSets = 100
    private static let maxReps = 1_000

    private(set) var rows: [IOSSetDraft]
    private(set) var weekCount: Int
    var selectedWeek: Int

    /// Whether other sets would be saved; the week the form shows does not count.
    func hasChanges(since initial: IOSSetTargetsDraft) -> Bool {
        rows != initial.rows || weekCount != initial.weekCount
    }

    init(sets: [ILPlannedSet], category: String, unitSystem: String) {
        rows = sets.map { set in
            IOSSetDraft(
                kind: set.kind,
                weight: IOSWeightEntry.text(kilograms: set.weightKg, unitSystem: unitSystem),
                weightEntry: IOSWeightEntry(category: category, prefilledKg: set.weightKg),
                reps: String(set.reps),
                usesPercent: set.percent != nil,
                percent: set.percent.map { IOSNumber.format($0, fractionDigits: 1) } ?? "",
                referenceID: set.percentOfExerciseId,
                amrap: set.amrap,
                week: set.week
            )
        }
        weekCount = sets.weekCount
        selectedWeek = 1
    }

    /// The sets of the selected week.
    var visibleRows: [IOSSetDraft] { rows.filter { $0.week == nil || $0.week == selectedWeek } }
    var usesPercent: Bool { rows.contains(where: \.usesPercent) }
    var usesOnlyPercent: Bool { usesPercent && rows.allSatisfy(\.usesPercent) }

    /// The other exercises whose training max counts.
    var referenceIDs: [Int64] {
        var ids: [Int64] = []
        for row in rows where row.usesPercent {
            if let id = row.referenceID, !ids.contains(id) { ids.append(id) }
        }
        return ids
    }

    var canAddSet: Bool { rows.count < Self.maxSets }

    /// A new week copies the last one, so there has to be room for its sets.
    var canAddWeek: Bool {
        guard weekCount < Int(PlannedSets.shared.MAX_WEEKS), !rows.isEmpty else { return false }
        let copied = weekCount == 0 ? rows.count : rows.filter { $0.week == weekCount }.count
        return rows.count + copied <= Self.maxSets
    }

    // MARK: - Sets

    subscript(id: IOSSetDraft.ID) -> IOSSetDraft? {
        get { rows.first { $0.id == id } }
        set {
            guard let newValue, let index = rows.firstIndex(where: { $0.id == id }) else { return }
            rows[index] = newValue
            // A warm-up is never "as many as possible".
            if !newValue.isWorkSet { rows[index].amrap = false }
        }
    }

    mutating func remove(_ ids: Set<IOSSetDraft.ID>) {
        rows.removeAll { ids.contains($0.id) }
    }

    /// Behind the last set of the selected week, with its values.
    mutating func addWorkSet(category: String) {
        guard canAddSet else { return }
        let last = visibleRows.last
        var row = (last ?? rows.last)?.copy()
            ?? IOSSetDraft(weightEntry: IOSWeightEntry(category: category, prefilledKg: 0))
        row.kind = "NORMAL"
        row.amrap = false
        let position = last.flatMap { last in rows.firstIndex { $0.id == last.id } }.map { $0 + 1 } ?? rows.count
        insert(row, at: position)
    }

    /// In front of the first set of the selected week.
    mutating func addWarmUp(category: String) {
        guard canAddSet else { return }
        let first = visibleRows.first
        insert(
            IOSSetDraft(
                kind: "WARMUP",
                weightEntry: IOSWeightEntry(assistance: SetLoad.shared.warmUpEntersAssistance(
                    category: category, firstSetAssistance: first?.weightEntry.assistance ?? false
                )),
                usesPercent: first?.usesPercent ?? false,
                referenceID: first?.referenceID
            ),
            at: first.flatMap { first in rows.firstIndex { $0.id == first.id } } ?? rows.count
        )
    }

    private mutating func insert(_ row: IOSSetDraft, at position: Int) {
        var row = row
        row.week = weekCount == 0 ? nil : selectedWeek
        rows.insert(row, at: position)
    }

    // MARK: - For all sets

    mutating func usePercent(_ usesPercent: Bool) {
        for index in rows.indices { rows[index].usesPercent = usesPercent }
    }

    mutating func useReference(_ exerciseID: Int64?) {
        for index in rows.indices { rows[index].referenceID = exerciseID }
    }

    // MARK: - Weeks

    /// The first week to add turns the sets there are into week 1.
    mutating func addWeek() {
        guard canAddWeek else { return }
        if weekCount == 0 {
            for index in rows.indices { rows[index].week = 1 }
            weekCount = 1
        }
        let added = weekCount + 1
        rows += rows.filter { $0.week == weekCount }.map { row in
            var copy = row.copy()
            copy.week = added
            return copy
        }
        weekCount = added
        selectedWeek = added
    }

    /// The weeks behind move up. A single week that is left counts for every week.
    mutating func removeWeek(_ week: Int) {
        guard weekCount > 0, (1...weekCount).contains(week) else { return }
        rows.removeAll { $0.week == week }
        weekCount -= 1
        for index in rows.indices {
            guard let own = rows[index].week else { continue }
            if weekCount <= 1 { rows[index].week = nil } else if own > week { rows[index].week = own - 1 }
        }
        if weekCount <= 1 { weekCount = 0 }
        selectedWeek = min(selectedWeek, max(1, weekCount))
    }

    // MARK: - Result

    /// The targets to store for the exercise `ownExerciseID`, or the first problem.
    func targets(ownExerciseID: Int64, unitSystem: String) -> Result<[ILPlannedSet], IOSSetTargetsProblem> {
        var sets: [ILPlannedSet] = []
        for row in rows {
            let week = row.week ?? selectedWeek
            guard let reps = IOSNumber.parseInt(row.reps), (1...Self.maxReps).contains(reps) else {
                return .failure(.values(week: week))
            }
            var set = ILPlannedSet(kind: row.kind, reps: reps, amrap: row.amrap, week: row.week)
            if row.usesPercent {
                guard let percent = IOSNumber.parse(row.percent), PlannedSets.shared.isValidPercent(percent: percent) else {
                    return .failure(.percent(week: week))
                }
                set.percent = percent
                set.percentOfExerciseId = row.referenceID == ownExerciseID ? nil : row.referenceID
            } else {
                guard let kilograms = row.weightEntry.kilograms(text: row.weight, unitSystem: unitSystem) else {
                    return .failure(.values(week: week))
                }
                set.weightKg = kilograms
            }
            sets.append(set)
        }
        for week in 1..<(weekCount + 1) {
            guard sets.ofWeek(week).contains(where: \.isWorkSet) else { return .failure(.weekEmpty(week)) }
            // Sets of every week alone do not make it a week of its own.
            guard sets.contains(where: { $0.week == week }) else { return .failure(.weekMissing(week)) }
        }
        guard !sets.isEmpty, PlannedSets.shared.valid(sets: sets.shared) else { return .failure(.values(week: nil)) }
        return .success(sets)
    }
}

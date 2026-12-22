import Foundation
import Shared

/// The display order of one workout, stored next to the rest timers in UserDefaults. It never
/// enters the training graph: `orderIndex` stays the plan-slot identity that the coach,
/// "Satzwerte übernehmen" and readiness read, and the backup does not carry it. Session id and
/// start time guard the payload, so an import that reuses the id finds no order of another
/// workout. The codec and the ordering rules live in `:shared`, so Android computes the same.
enum IOSWorkoutExerciseOrderPersistence {
    static let key = "thrym.workout.exerciseOrder"

    /// The stored row keys of `session`, or nil. A payload of another session or start time,
    /// or one that does not decode, is removed.
    static func load(for session: ILWorkoutSession, defaults: UserDefaults = .standard) -> [String]? {
        guard let raw = defaults.string(forKey: key) else { return nil }
        guard let keys = SessionExerciseOrderCodec.shared.decode(
            raw: raw,
            expectedSessionId: session.id,
            expectedSessionStartEpochMillis: session.startTime
        ) else {
            defaults.removeObject(forKey: key)
            return nil
        }
        return keys
    }

    static func save(_ keys: [String], for session: ILWorkoutSession, defaults: UserDefaults = .standard) {
        defaults.set(
            SessionExerciseOrderCodec.shared.encode(
                sessionId: session.id,
                sessionStartEpochMillis: session.startTime,
                keys: keys
            ),
            forKey: key
        )
    }

    static func clear(defaults: UserDefaults = .standard) {
        defaults.removeObject(forKey: key)
    }
}

/// The exercises added to the running workout, in the order they were added. Like the order above
/// they belong to one workout, so the start time is stored with the id.
enum IOSWorkoutAddedExercisePersistence {
    static let key = "thrym.workout.addedExercises"
    /// Before, each workout had its own key with only the ids ("1,2").
    static let legacyKeyPrefix = "thrym.workout.adhocExercises."

    private struct Payload: Codable {
        let sessionID: Int64
        let sessionStart: Int64
        var exerciseIDs: [Int64]
    }

    /// The ids of `session`. What belongs to another workout is removed.
    static func load(for session: ILWorkoutSession, defaults: UserDefaults = .standard) -> [Int64] {
        guard let payload = payload(defaults) else {
            let ids = legacyIDs(forKey: legacyKeyPrefix + "\(session.id)", defaults)
            clear(defaults: defaults)
            if !ids.isEmpty { save(ids, for: session, defaults: defaults) }
            return ids
        }
        guard payload.sessionID == session.id, payload.sessionStart == session.startTime else {
            clear(defaults: defaults)
            return []
        }
        return payload.exerciseIDs
    }

    static func save(_ exerciseIDs: [Int64], for session: ILWorkoutSession, defaults: UserDefaults = .standard) {
        store(Payload(sessionID: session.id, sessionStart: session.startTime, exerciseIDs: exerciseIDs), defaults)
    }

    static func remove(exerciseID: Int64, defaults: UserDefaults = .standard) {
        guard var payload = payload(defaults) else {
            // Not taken over yet, see `load`.
            for key in legacyKeys(defaults) {
                let ids = legacyIDs(forKey: key, defaults).filter { $0 != exerciseID }
                defaults.set(ids.map(String.init).joined(separator: ","), forKey: key)
            }
            return
        }
        payload.exerciseIDs.removeAll { $0 == exerciseID }
        store(payload, defaults)
    }

    static func clear(defaults: UserDefaults = .standard) {
        defaults.removeObject(forKey: key)
        for legacy in legacyKeys(defaults) { defaults.removeObject(forKey: legacy) }
    }

    private static func legacyKeys(_ defaults: UserDefaults) -> [String] {
        defaults.dictionaryRepresentation().keys.filter { $0.hasPrefix(legacyKeyPrefix) }
    }

    private static func legacyIDs(forKey key: String, _ defaults: UserDefaults) -> [Int64] {
        (defaults.string(forKey: key) ?? "").split(separator: ",").compactMap { Int64($0) }
    }

    private static func payload(_ defaults: UserDefaults) -> Payload? {
        defaults.data(forKey: key).flatMap { try? JSONDecoder().decode(Payload.self, from: $0) }
    }

    private static func store(_ payload: Payload, _ defaults: UserDefaults) {
        if let data = try? JSONEncoder().encode(payload) { defaults.set(data, forKey: key) }
    }
}

/// Rows and render groups of a workout in display order. The rows come in the default order
/// (targets by `(orderIndex, id)`, then ad-hoc exercises); `SessionExerciseOrder.arrange`
/// builds the units from that order, so a stored order can move blocks but never merge, split
/// or hide them. Keys are the row ids `target-<id>` and `adhoc-<exerciseId>`.
struct IOSWorkoutExerciseLayout {
    let rows: [IOSWorkoutExerciseRow]
    let groups: [IOSWorkoutExerciseRenderGroup]
    private let units: [SessionOrderUnit]

    init(rowsInDefaultOrder: [IOSWorkoutExerciseRow], storedKeys: [String]) {
        let orderRows = rowsInDefaultOrder.map { row in
            SessionOrderRow(
                key: row.id,
                supersetGroupId: row.target?.supersetGroupId.map { KotlinInt(int: Int32($0)) },
                planned: row.target != nil
            )
        }
        let rowByID = Dictionary(rowsInDefaultOrder.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        units = SessionExerciseOrder.shared.arrange(rowsInDefaultOrder: orderRows, storedKeys: storedKeys)
        groups = units.map { unit in
            IOSWorkoutExerciseRenderGroup(
                id: unit.key,
                supersetGroupID: unit.supersetGroupId?.intValue,
                rows: unit.memberKeys.compactMap { rowByID[$0] }
            )
        }
        rows = groups.flatMap(\.rows)
    }

    /// The full key list after moving the block that contains `key` (a row id or a group id),
    /// or nil at the edge.
    func move(key: String, direction: SessionOrderMove) -> [String]? {
        SessionExerciseOrder.shared.move(arranged: units, key: key, direction: direction)
    }

    func canMove(groupID: String, direction: SessionOrderMove) -> Bool {
        guard let index = groups.firstIndex(where: { $0.id == groupID }) else { return false }
        return direction == .up ? index > 0 : index < groups.count - 1
    }

    /// The superset member to log next after a set of `rowID`: the following member with open
    /// planned sets, after the last member the first one again for the next round. Nil outside
    /// a superset or when no other member has an open set.
    func nextSupersetRowID(after rowID: String) -> String? {
        guard let group = groups.first(where: { $0.supersetGroupID != nil && $0.rows.contains { $0.id == rowID } }),
              let index = group.rows.firstIndex(where: { $0.id == rowID }) else { return nil }
        let count = group.rows.count
        return (1..<max(count, 1))
            .map { group.rows[(index + $0) % count] }
            .first { ($0.remainingPlannedSets ?? 0) > 0 }?
            .id
    }

    /// The plan's focus: the first block with open planned sets, nil when there is none.
    var planFocusGroupID: String? {
        groups.first { group in group.rows.contains { $0.target != nil && !$0.isComplete } }?.id
    }

    /// The block that head and rail mark as current ("Übung x von n"): the exercise just added
    /// from the picker (`addedFocusRowID`) while it is in the workout, else the plan's focus.
    func currentGroupIndex(addedFocusRowID: String?) -> Int? {
        if let addedFocusRowID,
           let index = groups.firstIndex(where: { group in group.rows.contains { $0.id == addedFocusRowID } }) {
            return index
        }
        return planFocusGroupID.flatMap { id in groups.firstIndex { $0.id == id } }
    }

    /// True while the block `groupID` still has open planned sets. The exercise added from the
    /// picker stays current until the plan's focus block it interrupted is done.
    func hasOpenPlannedSets(groupID: String) -> Bool {
        groups.contains { group in
            group.id == groupID && group.rows.contains { $0.target != nil && !$0.isComplete }
        }
    }

    /// Adding `picked` exercises from the picker: the ids to append to the added exercises (each
    /// only once, none that is already in the workout) and the row that becomes the active
    /// exercise, the first picked one, also when it was already there.
    static func adding(_ picked: [Int64], to added: [Int64]) -> (appended: [Int64], focusRowID: String?) {
        var seen = Set(added)
        let appended = picked.filter { seen.insert($0).inserted }
        return (appended, picked.first.map { "adhoc-\($0)" })
    }

    /// Ad-hoc exercises in default order: the ones added in this workout in the order they were
    /// added, then exercises known only from their sets in the order of their first set. The
    /// exercises `replacing` a plan slot show in that slot instead.
    static func adHocExerciseIDs(added: [Int64], sets: [ILWorkoutSet], replacing: Set<Int64> = []) -> [Int64] {
        let fromSets = sets
            .filter { $0.planTargetSnapshotId == nil }
            .sorted { $0.completedAt == $1.completedAt ? $0.id < $1.id : $0.completedAt < $1.completedAt }
            .map(\.exerciseId)
        var seen = replacing
        return (added + fromSets).filter { seen.insert($0).inserted }
    }
}

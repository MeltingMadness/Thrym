import Foundation

// MARK: - Codable compatibility helpers

private extension KeyedDecodingContainer {
    /// Decode a Kotlin `@Serializable` property with a default value.
    ///
    /// `decodeIfPresent` treats an explicit JSON `null` like a missing key. Kotlin
    /// does not do that for non-nullable properties with defaults, so checking
    /// `contains` first keeps malformed payloads visible while still accepting
    /// fields that were added after an older backup was written.
    func decodeOrDefault<T: Decodable>(
        _ type: T.Type,
        forKey key: Key,
        default defaultValue: T
    ) throws -> T {
        guard contains(key) else { return defaultValue }
        return try decode(type, forKey: key)
    }
}

private func ilDate(fromEpochMillis value: Int64) -> Date {
    Date(timeIntervalSince1970: TimeInterval(value) / 1_000.0)
}

private func ilOptionalDate(fromEpochMillis value: Int64?) -> Date? {
    value.map(ilDate(fromEpochMillis:))
}

private enum ILDisplayNames {
    static func category(_ raw: String) -> String {
        switch raw.uppercased() {
        case "LANGHANTEL": return String(localized: "Langhantel")
        case "KURZHANTEL": return String(localized: "Kurzhantel")
        case "MASCHINE": return String(localized: "Maschine")
        case "KABEL": return String(localized: "Kabel")
        case "EIGENGEWICHT": return String(localized: "Eigengewicht")
        case "ASSISTIERT": return String(localized: "Assistiert")
        case "CARDIO": return String(localized: "Cardio")
        default: return raw
        }
    }

    static func scheme(_ raw: String) -> String {
        switch raw.uppercased() {
        case "MANUAL": return String(localized: "Manuell")
        case "LINEAR": return String(localized: "Gewicht steigern")
        case "DOUBLE": return String(localized: "Wiederholungen, dann Gewicht")
        case "TOTAL_REPS": return String(localized: "Gesamtwiederholungen")
        case "RPE_RIR": return String(localized: "RPE/RIR")
        case "TM_CYCLE", "TM_AMRAP": return String(localized: "Trainingsmaximum")
        default: return raw
        }
    }
}

// MARK: - Payload

/// Swift value representation of `shared/.../BackupPayloadV1.kt`.
///
/// Epoch values intentionally stay as `Int64` milliseconds. This keeps the
/// transport lossless and lets callers opt into `Date` only at the UI boundary.
struct ILTrainingData: Codable, Equatable {
    var formatVersion: Int
    var schemaVersion: Int
    var appVersion: String
    var exportedAtEpochMillis: Int64
    var exercises: [ILExercise]
    var workoutSessions: [ILWorkoutSession]
    var workoutSets: [ILWorkoutSet]
    var trainingPlans: [ILTrainingPlan]
    var planExercises: [ILPlanExercise]
    var personalRecords: [ILPersonalRecord]
    var metaTrainingPlans: [ILMetaTrainingPlan]
    var metaPlanItems: [ILMetaPlanItem]
    var metaPlanSkips: [ILMetaPlanSkip]
    var workoutPlanTargets: [ILWorkoutPlanTarget]
    var progressionSuggestions: [ILProgressionSuggestion]
    /// Additive schema-13 side channel. A schema-12 payload has no key and
    /// decodes to the empty document, so nothing is invented.
    var readinessData: ILReadinessData
    /// Schema 18: every training max that was set, oldest first.
    var trainingMaxes: [ILTrainingMax]

    init(
        formatVersion: Int = 1,
        schemaVersion: Int = 12,
        appVersion: String = "",
        exportedAtEpochMillis: Int64 = 0,
        exercises: [ILExercise] = [],
        workoutSessions: [ILWorkoutSession] = [],
        workoutSets: [ILWorkoutSet] = [],
        trainingPlans: [ILTrainingPlan] = [],
        planExercises: [ILPlanExercise] = [],
        personalRecords: [ILPersonalRecord] = [],
        metaTrainingPlans: [ILMetaTrainingPlan] = [],
        metaPlanItems: [ILMetaPlanItem] = [],
        metaPlanSkips: [ILMetaPlanSkip] = [],
        workoutPlanTargets: [ILWorkoutPlanTarget] = [],
        progressionSuggestions: [ILProgressionSuggestion] = [],
        readinessData: ILReadinessData = .empty,
        trainingMaxes: [ILTrainingMax] = []
    ) {
        self.formatVersion = formatVersion
        self.schemaVersion = schemaVersion
        self.appVersion = appVersion
        self.exportedAtEpochMillis = exportedAtEpochMillis
        self.exercises = exercises
        self.workoutSessions = workoutSessions
        self.workoutSets = workoutSets
        self.trainingPlans = trainingPlans
        self.planExercises = planExercises
        self.personalRecords = personalRecords
        self.metaTrainingPlans = metaTrainingPlans
        self.metaPlanItems = metaPlanItems
        self.metaPlanSkips = metaPlanSkips
        self.workoutPlanTargets = workoutPlanTargets
        self.progressionSuggestions = progressionSuggestions
        self.readinessData = readinessData
        self.trainingMaxes = trainingMaxes
    }

    private enum CodingKeys: String, CodingKey {
        case formatVersion
        case schemaVersion
        case appVersion
        case exportedAtEpochMillis
        case exercises
        case workoutSessions
        case workoutSets
        case trainingPlans
        case planExercises
        case personalRecords
        case metaTrainingPlans
        case metaPlanItems
        case metaPlanSkips
        case workoutPlanTargets
        case progressionSuggestions
        case readinessData
        case trainingMaxes
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        formatVersion = try c.decode(Int.self, forKey: .formatVersion)
        schemaVersion = try c.decode(Int.self, forKey: .schemaVersion)
        appVersion = try c.decode(String.self, forKey: .appVersion)
        exportedAtEpochMillis = try c.decode(Int64.self, forKey: .exportedAtEpochMillis)
        exercises = try c.decode([ILExercise].self, forKey: .exercises)
        workoutSessions = try c.decode([ILWorkoutSession].self, forKey: .workoutSessions)
        workoutSets = try c.decode([ILWorkoutSet].self, forKey: .workoutSets)
        trainingPlans = try c.decode([ILTrainingPlan].self, forKey: .trainingPlans)
        planExercises = try c.decode([ILPlanExercise].self, forKey: .planExercises)
        personalRecords = try c.decode([ILPersonalRecord].self, forKey: .personalRecords)
        metaTrainingPlans = try c.decodeOrDefault([ILMetaTrainingPlan].self, forKey: .metaTrainingPlans, default: [])
        metaPlanItems = try c.decodeOrDefault([ILMetaPlanItem].self, forKey: .metaPlanItems, default: [])
        metaPlanSkips = try c.decodeOrDefault([ILMetaPlanSkip].self, forKey: .metaPlanSkips, default: [])
        workoutPlanTargets = try c.decodeOrDefault([ILWorkoutPlanTarget].self, forKey: .workoutPlanTargets, default: [])
        progressionSuggestions = try c.decodeOrDefault([ILProgressionSuggestion].self, forKey: .progressionSuggestions, default: [])
        readinessData = try c.decodeOrDefault(ILReadinessData.self, forKey: .readinessData, default: .empty)
        trainingMaxes = try c.decodeOrDefault([ILTrainingMax].self, forKey: .trainingMaxes, default: [])
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(formatVersion, forKey: .formatVersion)
        try c.encode(schemaVersion, forKey: .schemaVersion)
        try c.encode(appVersion, forKey: .appVersion)
        try c.encode(exportedAtEpochMillis, forKey: .exportedAtEpochMillis)
        try c.encode(exercises, forKey: .exercises)
        try c.encode(workoutSessions, forKey: .workoutSessions)
        try c.encode(workoutSets, forKey: .workoutSets)
        try c.encode(trainingPlans, forKey: .trainingPlans)
        try c.encode(planExercises, forKey: .planExercises)
        try c.encode(personalRecords, forKey: .personalRecords)
        try c.encode(metaTrainingPlans, forKey: .metaTrainingPlans)
        try c.encode(metaPlanItems, forKey: .metaPlanItems)
        try c.encode(metaPlanSkips, forKey: .metaPlanSkips)
        try c.encode(workoutPlanTargets, forKey: .workoutPlanTargets)
        try c.encode(progressionSuggestions, forKey: .progressionSuggestions)
        try c.encode(readinessData, forKey: .readinessData)
        // Like Kotlin's @EncodeDefault(NEVER): schema 18 fields only appear once they are used.
        if !trainingMaxes.isEmpty { try c.encode(trainingMaxes, forKey: .trainingMaxes) }
    }

    var exportedAt: Date { ilDate(fromEpochMillis: exportedAtEpochMillis) }

    /// The payload format permits at most one active session; returning the
    /// first one keeps this helper safe even while a payload is being edited.
    var activeSession: ILWorkoutSession? {
        workoutSessions.first(where: { $0.endTime == nil })
    }

    var visibleExercises: [ILExercise] {
        exercises.filter { !$0.isArchived }
    }

    func sets(for sessionID: Int64) -> [ILWorkoutSet] {
        workoutSets.filter { $0.sessionId == sessionID }
    }

    func sets(for session: ILWorkoutSession) -> [ILWorkoutSet] {
        sets(for: session.id)
    }

    func sets(forSessionID sessionID: Int64) -> [ILWorkoutSet] {
        sets(for: sessionID)
    }

    func sets(for exercise: ILExercise) -> [ILWorkoutSet] {
        workoutSets.filter { $0.exerciseId == exercise.id }
    }

    func sets(forExerciseID exerciseID: Int64) -> [ILWorkoutSet] {
        workoutSets.filter { $0.exerciseId == exerciseID }
    }
}

// MARK: - Exercise and workout rows

struct ILExercise: Codable, Equatable, Identifiable {
    var id: Int64
    var name: String
    var primaryMuscleGroup: String
    var secondaryMuscleGroups: String
    var category: String
    var isCustom: Bool
    var notes: String
    var isArchived: Bool
    /// Schema 17 switch "Lastverteilung": the set input asks for three weights
    /// (Ladung oben, Ladung Mitte, Ladung unten). Also for built-in exercises; off by default.
    var loadDistribution: Bool

    init(
        id: Int64 = 0,
        name: String = "",
        primaryMuscleGroup: String = "BRUST",
        secondaryMuscleGroups: String = "",
        category: String = "LANGHANTEL",
        isCustom: Bool = false,
        notes: String = "",
        isArchived: Bool = false,
        loadDistribution: Bool = false
    ) {
        self.id = id
        self.name = name
        self.primaryMuscleGroup = primaryMuscleGroup
        self.secondaryMuscleGroups = secondaryMuscleGroups
        self.category = category
        self.isCustom = isCustom
        self.notes = notes
        self.isArchived = isArchived
        self.loadDistribution = loadDistribution
    }

    private enum CodingKeys: String, CodingKey {
        case id, name, primaryMuscleGroup, secondaryMuscleGroups, category, isCustom, notes, isArchived, loadDistribution
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        primaryMuscleGroup = try c.decode(String.self, forKey: .primaryMuscleGroup)
        secondaryMuscleGroups = try c.decode(String.self, forKey: .secondaryMuscleGroups)
        category = try c.decode(String.self, forKey: .category)
        isCustom = try c.decode(Bool.self, forKey: .isCustom)
        notes = try c.decodeOrDefault(String.self, forKey: .notes, default: "")
        isArchived = try c.decodeOrDefault(Bool.self, forKey: .isArchived, default: false)
        loadDistribution = try c.decodeOrDefault(Bool.self, forKey: .loadDistribution, default: false)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(name, forKey: .name)
        try c.encode(primaryMuscleGroup, forKey: .primaryMuscleGroup)
        try c.encode(secondaryMuscleGroups, forKey: .secondaryMuscleGroups)
        try c.encode(category, forKey: .category)
        try c.encode(isCustom, forKey: .isCustom)
        try c.encode(notes, forKey: .notes)
        try c.encode(isArchived, forKey: .isArchived)
        // Like Kotlin's @EncodeDefault(NEVER): the switch only appears once it is on.
        if loadDistribution { try c.encode(loadDistribution, forKey: .loadDistribution) }
    }

    var primaryMuscleGroupDisplayName: String { ILMuscleGroups.displayName(primaryMuscleGroup) }

    var secondaryMuscleGroupDisplayNames: [String] {
        secondaryMuscleGroups
            .split(separator: ",")
            .map { ILMuscleGroups.displayName($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
            .filter { !$0.isEmpty }
    }

    var secondaryMuscleGroupDisplayName: String {
        secondaryMuscleGroupDisplayNames.joined(separator: ", ")
    }

    var categoryDisplayName: String { ILDisplayNames.category(category) }

    // Short aliases keep the DTO convenient in small SwiftUI views.
    var displayPrimaryMuscleGroup: String { primaryMuscleGroupDisplayName }
    var displaySecondaryMuscleGroups: String { secondaryMuscleGroupDisplayName }
    var displayCategory: String { categoryDisplayName }
    var primaryMuscleGroupName: String { primaryMuscleGroupDisplayName }
    var categoryName: String { categoryDisplayName }
}

struct ILWorkoutSession: Codable, Equatable, Identifiable {
    var id: Int64
    var startTime: Int64
    var endTime: Int64?
    var durationSeconds: Int64
    var name: String
    var notes: String
    var planId: Int64?
    var metaPlanId: Int64?
    /// Schema-13 deload marker: `nil` for legacy sessions ("not recorded").
    var isDeload: Bool?

    init(
        id: Int64 = 0,
        startTime: Int64 = 0,
        endTime: Int64? = nil,
        durationSeconds: Int64 = 0,
        name: String = "",
        notes: String = "",
        planId: Int64? = nil,
        metaPlanId: Int64? = nil,
        isDeload: Bool? = nil
    ) {
        self.id = id
        self.startTime = startTime
        self.endTime = endTime
        self.durationSeconds = durationSeconds
        self.name = name
        self.notes = notes
        self.planId = planId
        self.metaPlanId = metaPlanId
        self.isDeload = isDeload
    }

    private enum CodingKeys: String, CodingKey {
        case id, startTime, endTime, durationSeconds, name, notes, planId, metaPlanId, isDeload
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        startTime = try c.decode(Int64.self, forKey: .startTime)
        // `endTime` is nullable but has no Kotlin default: an older payload
        // must still carry the key (with `null` for an active session).
        endTime = try c.decode(Int64?.self, forKey: .endTime)
        durationSeconds = try c.decode(Int64.self, forKey: .durationSeconds)
        name = try c.decode(String.self, forKey: .name)
        notes = try c.decode(String.self, forKey: .notes)
        planId = try c.decodeIfPresent(Int64.self, forKey: .planId)
        metaPlanId = try c.decodeIfPresent(Int64.self, forKey: .metaPlanId)
        isDeload = try c.decodeIfPresent(Bool.self, forKey: .isDeload)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(startTime, forKey: .startTime)
        try c.encode(endTime, forKey: .endTime)
        try c.encode(durationSeconds, forKey: .durationSeconds)
        try c.encode(name, forKey: .name)
        try c.encode(notes, forKey: .notes)
        try c.encode(planId, forKey: .planId)
        try c.encode(metaPlanId, forKey: .metaPlanId)
        try c.encode(isDeload, forKey: .isDeload)
    }

    var startDate: Date { ilDate(fromEpochMillis: startTime) }
    var endDate: Date? { ilOptionalDate(fromEpochMillis: endTime) }
}

/// What a cardio set measures, planned or recorded (schema 18, `CardioBlock` in `:shared`):
/// a duration, a distance or a complete interval block. Unset fields stay out of the JSON.
struct ILCardioBlock: Codable, Equatable {
    var durationSeconds: Int?
    var distanceMeters: Double?
    var rounds: Int?
    var workSeconds: Int?
    var restSeconds: Int?
}

/// One entry in the training max history of an exercise (schema 18). The entry with the highest
/// `recordedAt`, then the highest `id`, is the current one.
struct ILTrainingMax: Codable, Equatable, Identifiable {
    var id: Int64
    var exerciseId: Int64
    var valueKg: Double
    var recordedAt: Int64

    var recordedDate: Date { ilDate(fromEpochMillis: recordedAt) }
}

struct ILWorkoutSet: Codable, Equatable, Identifiable {
    var id: Int64
    var sessionId: Int64
    var exerciseId: Int64
    var setNumber: Int
    var reps: Int
    var weightKg: Double
    var setType: String?
    var completedAt: Int64
    var rpe: Double?
    var planTargetSnapshotId: Int64?
    /// Schema 11 and earlier compatibility field. New exports leave it nil.
    var isWarmup: Bool?
    /// Schema 17 load distribution in kg: all three nil (no distribution) or all set,
    /// >= 0 and adding up to `weightKg`. See `ILLoadParts` and `IOSLoadDistribution`.
    var loadTopKg: Double?
    var loadMidKg: Double?
    var loadBottomKg: Double?
    /// Schema 18: what a cardio set measured. Such a set is `NORMAL` with 0 reps and 0 kg.
    var cardio: ILCardioBlock?
    /// Schema 19: the set does not count toward its exercise's history (a replacement logged with
    /// "Nein, getrennt halten"). Only the store sets it; it stays out of the JSON while false.
    var excludedFromExerciseHistory: Bool

    init(
        id: Int64 = 0,
        sessionId: Int64 = 0,
        exerciseId: Int64 = 0,
        setNumber: Int = 0,
        reps: Int = 0,
        weightKg: Double = 0,
        setType: String? = nil,
        completedAt: Int64 = 0,
        rpe: Double? = nil,
        planTargetSnapshotId: Int64? = nil,
        isWarmup: Bool? = nil,
        loadTopKg: Double? = nil,
        loadMidKg: Double? = nil,
        loadBottomKg: Double? = nil,
        cardio: ILCardioBlock? = nil,
        excludedFromExerciseHistory: Bool = false
    ) {
        self.id = id
        self.sessionId = sessionId
        self.exerciseId = exerciseId
        self.setNumber = setNumber
        self.reps = reps
        self.weightKg = weightKg
        self.setType = setType
        self.completedAt = completedAt
        self.rpe = rpe
        self.planTargetSnapshotId = planTargetSnapshotId
        self.isWarmup = isWarmup
        self.loadTopKg = loadTopKg
        self.loadMidKg = loadMidKg
        self.loadBottomKg = loadBottomKg
        self.cardio = cardio
        self.excludedFromExerciseHistory = excludedFromExerciseHistory
    }

    private enum CodingKeys: String, CodingKey {
        case id, sessionId, exerciseId, setNumber, reps, weightKg, setType, completedAt, rpe, planTargetSnapshotId, isWarmup
        case loadTopKg, loadMidKg, loadBottomKg, cardio, excludedFromExerciseHistory
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        sessionId = try c.decode(Int64.self, forKey: .sessionId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        setNumber = try c.decode(Int.self, forKey: .setNumber)
        reps = try c.decode(Int.self, forKey: .reps)
        weightKg = try c.decode(Double.self, forKey: .weightKg)
        setType = try c.decodeIfPresent(String.self, forKey: .setType)
        completedAt = try c.decode(Int64.self, forKey: .completedAt)
        rpe = try c.decodeIfPresent(Double.self, forKey: .rpe)
        planTargetSnapshotId = try c.decodeIfPresent(Int64.self, forKey: .planTargetSnapshotId)
        isWarmup = try c.decodeIfPresent(Bool.self, forKey: .isWarmup)
        loadTopKg = try c.decodeIfPresent(Double.self, forKey: .loadTopKg)
        loadMidKg = try c.decodeIfPresent(Double.self, forKey: .loadMidKg)
        loadBottomKg = try c.decodeIfPresent(Double.self, forKey: .loadBottomKg)
        cardio = try c.decodeIfPresent(ILCardioBlock.self, forKey: .cardio)
        excludedFromExerciseHistory = try c.decodeIfPresent(Bool.self, forKey: .excludedFromExerciseHistory) ?? false
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(sessionId, forKey: .sessionId)
        try c.encode(exerciseId, forKey: .exerciseId)
        try c.encode(setNumber, forKey: .setNumber)
        try c.encode(reps, forKey: .reps)
        try c.encode(weightKg, forKey: .weightKg)
        try c.encode(setType, forKey: .setType)
        try c.encode(completedAt, forKey: .completedAt)
        try c.encode(rpe, forKey: .rpe)
        try c.encode(planTargetSnapshotId, forKey: .planTargetSnapshotId)
        // Kotlin's @EncodeDefault(NEVER) omits the nil legacy value.
        if let isWarmup { try c.encode(isWarmup, forKey: .isWarmup) }
        if let loadTopKg { try c.encode(loadTopKg, forKey: .loadTopKg) }
        if let loadMidKg { try c.encode(loadMidKg, forKey: .loadMidKg) }
        if let loadBottomKg { try c.encode(loadBottomKg, forKey: .loadBottomKg) }
        try c.encodeIfPresent(cardio, forKey: .cardio)
        // @EncodeDefault(NEVER): the default false stays out.
        if excludedFromExerciseHistory { try c.encode(true, forKey: .excludedFromExerciseHistory) }
    }

    var completedDate: Date { ilDate(fromEpochMillis: completedAt) }

    /// Resolve schema 11's warmup flag without flattening a current set type.
    var resolvedSetType: String {
        if setType == nil, isWarmup == true { return "WARMUP" }
        return setType ?? "NORMAL"
    }

    /// A legacy flag is only meaningful for NORMAL/WARMUP records.
    var hasConflictingWarmupFlag: Bool {
        switch setType {
        case nil: return false
        case "NORMAL": return isWarmup == true
        case "WARMUP": return isWarmup == false
        case "DROP_SET", "FAILURE", "BACKOFF": return isWarmup == true
        default: return isWarmup == true
        }
    }
}

// MARK: - Plans and progression transport rows

struct ILTrainingPlan: Codable, Equatable, Identifiable {
    var id: Int64
    var name: String
    var createdAt: Int64
    /// Schema 18. `plan.save` stores what it gets, so every save has to carry the category.
    var category: String?

    init(id: Int64 = 0, name: String = "", createdAt: Int64 = 0, category: String? = nil) {
        self.id = id
        self.name = name
        self.createdAt = createdAt
        self.category = category
    }

    private enum CodingKeys: String, CodingKey { case id, name, createdAt, category }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
        category = try c.decodeIfPresent(String.self, forKey: .category)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(name, forKey: .name)
        try c.encode(createdAt, forKey: .createdAt)
        try c.encodeIfPresent(category, forKey: .category)
    }

    var createdDate: Date { ilDate(fromEpochMillis: createdAt) }
}

/// Mirror of `PlannedSet` in `:shared`. Everything after `weightKg` came with schema 18 and stays
/// out of the JSON while unused. Change a stored set on a copy: a new value drops these fields.
struct ILPlannedSet: Codable, Equatable {
    var kind: String = "NORMAL"
    var reps: Int = 10
    var weightKg: Double = 0
    /// Percent of the training max; in a plan `weightKg` is 0 then, a started workout has both.
    var percent: Double?
    /// The exercise whose training max `percent` refers to; nil means the own exercise.
    var percentOfExerciseId: Int64?
    /// As many reps as possible; `reps` is the minimum.
    var amrap: Bool = false
    /// Program week from 1; nil means every week.
    var week: Int?
    /// Only in a started workout: the training max `weightKg` was calculated with.
    var trainingMaxKg: Double?
    /// Cardio target; `reps` is the placeholder 1 and `weightKg` is 0.
    var cardio: ILCardioBlock?

    /// Uses a field of schema 18; the plan editor then shows one line per week. Same rule as
    /// `PlannedSet.usesTrainingMaxFields`.
    var usesTrainingMaxFields: Bool {
        percent != nil || percentOfExerciseId != nil || amrap || week != nil || trainingMaxKg != nil || cardio != nil
    }
}

extension ILPlannedSet {
    private enum CodingKeys: String, CodingKey {
        case kind, reps, weightKg, percent, percentOfExerciseId, amrap, week, trainingMaxKg, cardio
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        kind = try c.decodeOrDefault(String.self, forKey: .kind, default: "NORMAL")
        reps = try c.decodeOrDefault(Int.self, forKey: .reps, default: 10)
        weightKg = try c.decodeOrDefault(Double.self, forKey: .weightKg, default: 0)
        percent = try c.decodeIfPresent(Double.self, forKey: .percent)
        percentOfExerciseId = try c.decodeIfPresent(Int64.self, forKey: .percentOfExerciseId)
        amrap = try c.decodeOrDefault(Bool.self, forKey: .amrap, default: false)
        week = try c.decodeIfPresent(Int.self, forKey: .week)
        trainingMaxKg = try c.decodeIfPresent(Double.self, forKey: .trainingMaxKg)
        cardio = try c.decodeIfPresent(ILCardioBlock.self, forKey: .cardio)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(kind, forKey: .kind)
        try c.encode(reps, forKey: .reps)
        try c.encode(weightKg, forKey: .weightKg)
        try c.encodeIfPresent(percent, forKey: .percent)
        try c.encodeIfPresent(percentOfExerciseId, forKey: .percentOfExerciseId)
        if amrap { try c.encode(amrap, forKey: .amrap) }
        try c.encodeIfPresent(week, forKey: .week)
        try c.encodeIfPresent(trainingMaxKg, forKey: .trainingMaxKg)
        try c.encodeIfPresent(cardio, forKey: .cardio)
    }
}

struct ILPlanExercise: Codable, Equatable, Identifiable {
    var id: Int64
    var planId: Int64
    var exerciseId: Int64
    var orderIndex: Int
    var supersetGroupId: Int?
    var targetSets: Int
    var targetReps: Int
    var targetWeightKg: Double
    var setTargets: [ILPlannedSet]
    var progression: ILProgressionConfig
    /// Rest after every work set in seconds; `nil` uses the global setting (schema 16+).
    /// `plan.save` decodes strictly, so this field must travel with every save.
    var restSeconds: Int?
    /// Schema 19: exercises the workout offers as chips instead of this one, in order. `plan.save`
    /// stores what it gets, so every save has to carry them.
    var alternativeExerciseIds: [Int64]

    init(
        id: Int64 = 0,
        planId: Int64 = 0,
        exerciseId: Int64 = 0,
        orderIndex: Int = 0,
        supersetGroupId: Int? = nil,
        targetSets: Int = 3,
        targetReps: Int = 10,
        targetWeightKg: Double = 0,
        setTargets: [ILPlannedSet] = [],
        progression: ILProgressionConfig = ILProgressionConfig(),
        restSeconds: Int? = nil,
        alternativeExerciseIds: [Int64] = []
    ) {
        self.id = id
        self.planId = planId
        self.exerciseId = exerciseId
        self.orderIndex = orderIndex
        self.supersetGroupId = supersetGroupId
        self.targetSets = targetSets
        self.targetReps = targetReps
        self.targetWeightKg = targetWeightKg
        self.setTargets = setTargets
        self.progression = progression
        self.restSeconds = restSeconds
        self.alternativeExerciseIds = alternativeExerciseIds
    }

    private enum CodingKeys: String, CodingKey {
        case setTargets, restSeconds, alternativeExerciseIds
        case id, planId, exerciseId, orderIndex, supersetGroupId, targetSets, targetReps, targetWeightKg, progression
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        setTargets = try c.decodeIfPresent([ILPlannedSet].self, forKey: .setTargets) ?? []
        id = try c.decode(Int64.self, forKey: .id)
        planId = try c.decode(Int64.self, forKey: .planId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        orderIndex = try c.decode(Int.self, forKey: .orderIndex)
        supersetGroupId = try c.decodeIfPresent(Int.self, forKey: .supersetGroupId)
        targetSets = try c.decode(Int.self, forKey: .targetSets)
        targetReps = try c.decode(Int.self, forKey: .targetReps)
        targetWeightKg = try c.decode(Double.self, forKey: .targetWeightKg)
        progression = try c.decodeOrDefault(ILProgressionConfig.self, forKey: .progression, default: ILProgressionConfig())
        restSeconds = try c.decodeIfPresent(Int.self, forKey: .restSeconds)
        alternativeExerciseIds = try c.decodeIfPresent([Int64].self, forKey: .alternativeExerciseIds) ?? []
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(setTargets, forKey: .setTargets)
        try c.encode(id, forKey: .id)
        try c.encode(planId, forKey: .planId)
        try c.encode(exerciseId, forKey: .exerciseId)
        try c.encode(orderIndex, forKey: .orderIndex)
        try c.encode(supersetGroupId, forKey: .supersetGroupId)
        try c.encode(targetSets, forKey: .targetSets)
        try c.encode(targetReps, forKey: .targetReps)
        try c.encode(targetWeightKg, forKey: .targetWeightKg)
        try c.encode(progression, forKey: .progression)
        try c.encodeIfPresent(restSeconds, forKey: .restSeconds)
        if !alternativeExerciseIds.isEmpty { try c.encode(alternativeExerciseIds, forKey: .alternativeExerciseIds) }
    }
}

struct ILProgressionConfig: Codable, Equatable {
    var scheme: String
    var incrementValue: Double?
    var incrementUnit: String?
    var incrementKg: Double?
    var minReps: Int?
    var maxReps: Int?
    var targetTotalReps: Int64?
    var targetRpe: Double?
    var rpeTolerance: Double?
    var stallThreshold: Int
    var backoffPercent: Double
    var ruleRevision: Int
    var successThreshold: Int

    init(
        scheme: String = "MANUAL",
        incrementValue: Double? = nil,
        incrementUnit: String? = nil,
        incrementKg: Double? = nil,
        minReps: Int? = nil,
        maxReps: Int? = nil,
        targetTotalReps: Int64? = nil,
        targetRpe: Double? = nil,
        rpeTolerance: Double? = nil,
        stallThreshold: Int = 2,
        backoffPercent: Double = 10.0,
        ruleRevision: Int = 1,
        successThreshold: Int = 1
    ) {
        self.scheme = scheme
        self.incrementValue = incrementValue
        self.incrementUnit = incrementUnit
        self.incrementKg = incrementKg
        self.minReps = minReps
        self.maxReps = maxReps
        self.targetTotalReps = targetTotalReps
        self.targetRpe = targetRpe
        self.rpeTolerance = rpeTolerance
        self.stallThreshold = stallThreshold
        self.backoffPercent = backoffPercent
        self.ruleRevision = ruleRevision
        self.successThreshold = successThreshold
    }

    private enum CodingKeys: String, CodingKey {
        case scheme, incrementValue, incrementUnit, incrementKg, minReps, maxReps, targetTotalReps, targetRpe, rpeTolerance, stallThreshold, backoffPercent, ruleRevision, successThreshold
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        scheme = try c.decodeOrDefault(String.self, forKey: .scheme, default: "MANUAL")
        incrementValue = try c.decodeIfPresent(Double.self, forKey: .incrementValue)
        incrementUnit = try c.decodeIfPresent(String.self, forKey: .incrementUnit)
        incrementKg = try c.decodeIfPresent(Double.self, forKey: .incrementKg)
        minReps = try c.decodeIfPresent(Int.self, forKey: .minReps)
        maxReps = try c.decodeIfPresent(Int.self, forKey: .maxReps)
        targetTotalReps = try c.decodeIfPresent(Int64.self, forKey: .targetTotalReps)
        targetRpe = try c.decodeIfPresent(Double.self, forKey: .targetRpe)
        rpeTolerance = try c.decodeIfPresent(Double.self, forKey: .rpeTolerance)
        stallThreshold = try c.decodeOrDefault(Int.self, forKey: .stallThreshold, default: 2)
        backoffPercent = try c.decodeOrDefault(Double.self, forKey: .backoffPercent, default: 10.0)
        ruleRevision = try c.decodeOrDefault(Int.self, forKey: .ruleRevision, default: 1)
        successThreshold = try c.decodeOrDefault(Int.self, forKey: .successThreshold, default: 1)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(scheme, forKey: .scheme)
        try c.encode(incrementValue, forKey: .incrementValue)
        try c.encode(incrementUnit, forKey: .incrementUnit)
        try c.encode(incrementKg, forKey: .incrementKg)
        try c.encode(minReps, forKey: .minReps)
        try c.encode(maxReps, forKey: .maxReps)
        try c.encode(targetTotalReps, forKey: .targetTotalReps)
        try c.encode(targetRpe, forKey: .targetRpe)
        try c.encode(rpeTolerance, forKey: .rpeTolerance)
        try c.encode(stallThreshold, forKey: .stallThreshold)
        try c.encode(backoffPercent, forKey: .backoffPercent)
        try c.encode(ruleRevision, forKey: .ruleRevision)
        try c.encode(successThreshold, forKey: .successThreshold)
    }

    var schemeDisplayName: String { ILDisplayNames.scheme(scheme) }
    var displayScheme: String { schemeDisplayName }
    var schemeName: String { schemeDisplayName }
    var progressionSchemeDisplayName: String { schemeDisplayName }
    var displayName: String { schemeDisplayName }
}

struct ILProgressionTarget: Codable, Equatable {
    var sets: Int
    var reps: Int
    var weightKg: Double

    init(sets: Int = 0, reps: Int = 0, weightKg: Double = 0) {
        self.sets = sets
        self.reps = reps
        self.weightKg = weightKg
    }

    private enum CodingKeys: String, CodingKey { case sets, reps, weightKg }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        sets = try c.decode(Int.self, forKey: .sets)
        reps = try c.decode(Int.self, forKey: .reps)
        weightKg = try c.decode(Double.self, forKey: .weightKg)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(sets, forKey: .sets)
        try c.encode(reps, forKey: .reps)
        try c.encode(weightKg, forKey: .weightKg)
    }
}

struct ILWorkoutPlanTarget: Codable, Equatable, Identifiable {
    var id: Int64
    var sessionId: Int64
    var planId: Int64
    var exerciseId: Int64
    var orderIndex: Int
    var supersetGroupId: Int?
    var target: ILProgressionTarget
    var setTargets: [ILPlannedSet]
    var progression: ILProgressionConfig
    /// Plan rest time frozen at workout start; `nil` uses the global setting.
    var restSeconds: Int?
    /// Schema 19: the exercise logged at this slot instead of `exerciseId`, nil while it is not
    /// replaced. Its sets are free sets (`planTargetSnapshotId == nil`) of that exercise.
    var replacementExerciseId: Int64?
    /// Schema 19: whether the replacement's sets count toward its history; set with the replacement.
    var replacementCountsForHistory: Bool?
    /// Schema 19: the plan exercise's alternatives, frozen at workout start.
    var alternativeExerciseIds: [Int64]

    init(
        id: Int64 = 0,
        sessionId: Int64 = 0,
        planId: Int64 = 0,
        exerciseId: Int64 = 0,
        orderIndex: Int = 0,
        supersetGroupId: Int? = nil,
        target: ILProgressionTarget = ILProgressionTarget(),
        setTargets: [ILPlannedSet] = [],
        progression: ILProgressionConfig = ILProgressionConfig(),
        restSeconds: Int? = nil,
        replacementExerciseId: Int64? = nil,
        replacementCountsForHistory: Bool? = nil,
        alternativeExerciseIds: [Int64] = []
    ) {
        self.id = id
        self.sessionId = sessionId
        self.planId = planId
        self.exerciseId = exerciseId
        self.orderIndex = orderIndex
        self.supersetGroupId = supersetGroupId
        self.target = target
        self.setTargets = setTargets
        self.progression = progression
        self.restSeconds = restSeconds
        self.replacementExerciseId = replacementExerciseId
        self.replacementCountsForHistory = replacementCountsForHistory
        self.alternativeExerciseIds = alternativeExerciseIds
    }

    private enum CodingKeys: String, CodingKey {
        case setTargets, restSeconds, replacementExerciseId, replacementCountsForHistory, alternativeExerciseIds
        case id, sessionId, planId, exerciseId, orderIndex, supersetGroupId, target, progression
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        setTargets = try c.decodeIfPresent([ILPlannedSet].self, forKey: .setTargets) ?? []
        id = try c.decode(Int64.self, forKey: .id)
        sessionId = try c.decode(Int64.self, forKey: .sessionId)
        planId = try c.decode(Int64.self, forKey: .planId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        orderIndex = try c.decode(Int.self, forKey: .orderIndex)
        supersetGroupId = try c.decodeIfPresent(Int.self, forKey: .supersetGroupId)
        target = try c.decode(ILProgressionTarget.self, forKey: .target)
        progression = try c.decode(ILProgressionConfig.self, forKey: .progression)
        restSeconds = try c.decodeIfPresent(Int.self, forKey: .restSeconds)
        replacementExerciseId = try c.decodeIfPresent(Int64.self, forKey: .replacementExerciseId)
        replacementCountsForHistory = try c.decodeIfPresent(Bool.self, forKey: .replacementCountsForHistory)
        alternativeExerciseIds = try c.decodeIfPresent([Int64].self, forKey: .alternativeExerciseIds) ?? []
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(setTargets, forKey: .setTargets)
        try c.encode(id, forKey: .id)
        try c.encode(sessionId, forKey: .sessionId)
        try c.encode(planId, forKey: .planId)
        try c.encode(exerciseId, forKey: .exerciseId)
        try c.encode(orderIndex, forKey: .orderIndex)
        try c.encode(supersetGroupId, forKey: .supersetGroupId)
        try c.encode(target, forKey: .target)
        try c.encode(progression, forKey: .progression)
        try c.encodeIfPresent(restSeconds, forKey: .restSeconds)
        try c.encodeIfPresent(replacementExerciseId, forKey: .replacementExerciseId)
        try c.encodeIfPresent(replacementCountsForHistory, forKey: .replacementCountsForHistory)
        if !alternativeExerciseIds.isEmpty { try c.encode(alternativeExerciseIds, forKey: .alternativeExerciseIds) }
    }
}

struct ILProgressionSuggestion: Codable, Equatable, Identifiable {
    var id: Int64
    var sourceSessionId: Int64
    var sourceTargetSnapshotId: Int64
    var planId: Int64
    var exerciseId: Int64
    var orderIndex: Int
    var supersetGroupId: Int?
    var sourceTarget: ILProgressionTarget
    var sourceProgression: ILProgressionConfig
    var outcomeType: String
    var reasonCode: String
    var reasonArguments: [String: Double]
    var countedSetIds: [Int64]
    var streakEffect: String
    var suggestedTarget: ILProgressionTarget?
    var status: String
    var wasEdited: Bool
    var finalTarget: ILProgressionTarget?
    var createdAtEpochMillis: Int64
    var decidedAtEpochMillis: Int64?

    init(
        id: Int64 = 0,
        sourceSessionId: Int64 = 0,
        sourceTargetSnapshotId: Int64 = 0,
        planId: Int64 = 0,
        exerciseId: Int64 = 0,
        orderIndex: Int = 0,
        supersetGroupId: Int? = nil,
        sourceTarget: ILProgressionTarget = ILProgressionTarget(),
        sourceProgression: ILProgressionConfig = ILProgressionConfig(),
        outcomeType: String = "",
        reasonCode: String = "",
        reasonArguments: [String: Double] = [:],
        countedSetIds: [Int64] = [],
        streakEffect: String = "",
        suggestedTarget: ILProgressionTarget? = nil,
        status: String = "",
        wasEdited: Bool = false,
        finalTarget: ILProgressionTarget? = nil,
        createdAtEpochMillis: Int64 = 0,
        decidedAtEpochMillis: Int64? = nil
    ) {
        self.id = id
        self.sourceSessionId = sourceSessionId
        self.sourceTargetSnapshotId = sourceTargetSnapshotId
        self.planId = planId
        self.exerciseId = exerciseId
        self.orderIndex = orderIndex
        self.supersetGroupId = supersetGroupId
        self.sourceTarget = sourceTarget
        self.sourceProgression = sourceProgression
        self.outcomeType = outcomeType
        self.reasonCode = reasonCode
        self.reasonArguments = reasonArguments
        self.countedSetIds = countedSetIds
        self.streakEffect = streakEffect
        self.suggestedTarget = suggestedTarget
        self.status = status
        self.wasEdited = wasEdited
        self.finalTarget = finalTarget
        self.createdAtEpochMillis = createdAtEpochMillis
        self.decidedAtEpochMillis = decidedAtEpochMillis
    }

    private enum CodingKeys: String, CodingKey {
        case id, sourceSessionId, sourceTargetSnapshotId, planId, exerciseId, orderIndex, supersetGroupId
        case sourceTarget, sourceProgression, outcomeType, reasonCode, reasonArguments, countedSetIds, streakEffect
        case suggestedTarget, status, wasEdited, finalTarget, createdAtEpochMillis, decidedAtEpochMillis
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        sourceSessionId = try c.decode(Int64.self, forKey: .sourceSessionId)
        sourceTargetSnapshotId = try c.decode(Int64.self, forKey: .sourceTargetSnapshotId)
        planId = try c.decode(Int64.self, forKey: .planId)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        orderIndex = try c.decode(Int.self, forKey: .orderIndex)
        supersetGroupId = try c.decodeIfPresent(Int.self, forKey: .supersetGroupId)
        sourceTarget = try c.decode(ILProgressionTarget.self, forKey: .sourceTarget)
        sourceProgression = try c.decode(ILProgressionConfig.self, forKey: .sourceProgression)
        outcomeType = try c.decode(String.self, forKey: .outcomeType)
        reasonCode = try c.decode(String.self, forKey: .reasonCode)
        reasonArguments = try c.decodeOrDefault([String: Double].self, forKey: .reasonArguments, default: [:])
        countedSetIds = try c.decodeOrDefault([Int64].self, forKey: .countedSetIds, default: [])
        streakEffect = try c.decode(String.self, forKey: .streakEffect)
        suggestedTarget = try c.decodeIfPresent(ILProgressionTarget.self, forKey: .suggestedTarget)
        status = try c.decode(String.self, forKey: .status)
        wasEdited = try c.decodeOrDefault(Bool.self, forKey: .wasEdited, default: false)
        finalTarget = try c.decodeIfPresent(ILProgressionTarget.self, forKey: .finalTarget)
        createdAtEpochMillis = try c.decode(Int64.self, forKey: .createdAtEpochMillis)
        decidedAtEpochMillis = try c.decodeIfPresent(Int64.self, forKey: .decidedAtEpochMillis)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(sourceSessionId, forKey: .sourceSessionId)
        try c.encode(sourceTargetSnapshotId, forKey: .sourceTargetSnapshotId)
        try c.encode(planId, forKey: .planId)
        try c.encode(exerciseId, forKey: .exerciseId)
        try c.encode(orderIndex, forKey: .orderIndex)
        try c.encode(supersetGroupId, forKey: .supersetGroupId)
        try c.encode(sourceTarget, forKey: .sourceTarget)
        try c.encode(sourceProgression, forKey: .sourceProgression)
        try c.encode(outcomeType, forKey: .outcomeType)
        try c.encode(reasonCode, forKey: .reasonCode)
        try c.encode(reasonArguments, forKey: .reasonArguments)
        try c.encode(countedSetIds, forKey: .countedSetIds)
        try c.encode(streakEffect, forKey: .streakEffect)
        try c.encode(suggestedTarget, forKey: .suggestedTarget)
        try c.encode(status, forKey: .status)
        try c.encode(wasEdited, forKey: .wasEdited)
        try c.encode(finalTarget, forKey: .finalTarget)
        try c.encode(createdAtEpochMillis, forKey: .createdAtEpochMillis)
        try c.encode(decidedAtEpochMillis, forKey: .decidedAtEpochMillis)
    }

    var createdAt: Date { ilDate(fromEpochMillis: createdAtEpochMillis) }
    var decidedAt: Date? { ilOptionalDate(fromEpochMillis: decidedAtEpochMillis) }
}

// MARK: - Records and meta plans

struct ILPersonalRecord: Codable, Equatable, Identifiable {
    var id: Int64
    var exerciseId: Int64
    var type: String
    var value: Double
    var achievedAt: Int64

    init(id: Int64 = 0, exerciseId: Int64 = 0, type: String = "", value: Double = 0, achievedAt: Int64 = 0) {
        self.id = id
        self.exerciseId = exerciseId
        self.type = type
        self.value = value
        self.achievedAt = achievedAt
    }

    private enum CodingKeys: String, CodingKey { case id, exerciseId, type, value, achievedAt }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        exerciseId = try c.decode(Int64.self, forKey: .exerciseId)
        type = try c.decode(String.self, forKey: .type)
        value = try c.decode(Double.self, forKey: .value)
        achievedAt = try c.decode(Int64.self, forKey: .achievedAt)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(exerciseId, forKey: .exerciseId)
        try c.encode(type, forKey: .type)
        try c.encode(value, forKey: .value)
        try c.encode(achievedAt, forKey: .achievedAt)
    }

    var achievedDate: Date { ilDate(fromEpochMillis: achievedAt) }
}

struct ILMetaTrainingPlan: Codable, Equatable, Identifiable {
    var id: Int64
    var name: String
    var createdAt: Int64
    /// Schema 18: position in a program with weeks. Read-only here: `metaplan.save` ignores these
    /// four values and keeps the stored ones.
    var programCycle: Int
    var programWeek: Int
    var programWeekStartedAt: Int64?
    var programCycleStartedAt: Int64?
    /// Schema 18. `metaplan.save` stores what it gets, so every save has to carry the category.
    var category: String?

    init(
        id: Int64 = 0,
        name: String = "",
        createdAt: Int64 = 0,
        programCycle: Int = 1,
        programWeek: Int = 1,
        programWeekStartedAt: Int64? = nil,
        programCycleStartedAt: Int64? = nil,
        category: String? = nil
    ) {
        self.id = id
        self.name = name
        self.createdAt = createdAt
        self.programCycle = programCycle
        self.programWeek = programWeek
        self.programWeekStartedAt = programWeekStartedAt
        self.programCycleStartedAt = programCycleStartedAt
        self.category = category
    }

    private enum CodingKeys: String, CodingKey {
        case id, name, createdAt, programCycle, programWeek, programWeekStartedAt, programCycleStartedAt, category
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        name = try c.decode(String.self, forKey: .name)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
        programCycle = try c.decodeOrDefault(Int.self, forKey: .programCycle, default: 1)
        programWeek = try c.decodeOrDefault(Int.self, forKey: .programWeek, default: 1)
        programWeekStartedAt = try c.decodeIfPresent(Int64.self, forKey: .programWeekStartedAt)
        programCycleStartedAt = try c.decodeIfPresent(Int64.self, forKey: .programCycleStartedAt)
        category = try c.decodeIfPresent(String.self, forKey: .category)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(name, forKey: .name)
        try c.encode(createdAt, forKey: .createdAt)
        if programCycle != 1 { try c.encode(programCycle, forKey: .programCycle) }
        if programWeek != 1 { try c.encode(programWeek, forKey: .programWeek) }
        try c.encodeIfPresent(programWeekStartedAt, forKey: .programWeekStartedAt)
        try c.encodeIfPresent(programCycleStartedAt, forKey: .programCycleStartedAt)
        try c.encodeIfPresent(category, forKey: .category)
    }

    var createdDate: Date { ilDate(fromEpochMillis: createdAt) }
}

struct ILMetaPlanItem: Codable, Equatable, Identifiable {
    var id: Int64
    var metaPlanId: Int64
    var trainingPlanId: Int64
    var orderIndex: Int

    init(id: Int64 = 0, metaPlanId: Int64 = 0, trainingPlanId: Int64 = 0, orderIndex: Int = 0) {
        self.id = id
        self.metaPlanId = metaPlanId
        self.trainingPlanId = trainingPlanId
        self.orderIndex = orderIndex
    }

    private enum CodingKeys: String, CodingKey { case id, metaPlanId, trainingPlanId, orderIndex }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        metaPlanId = try c.decode(Int64.self, forKey: .metaPlanId)
        trainingPlanId = try c.decode(Int64.self, forKey: .trainingPlanId)
        orderIndex = try c.decode(Int.self, forKey: .orderIndex)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(metaPlanId, forKey: .metaPlanId)
        try c.encode(trainingPlanId, forKey: .trainingPlanId)
        try c.encode(orderIndex, forKey: .orderIndex)
    }
}

struct ILMetaPlanSkip: Codable, Equatable, Identifiable {
    var id: Int64
    var metaPlanId: Int64
    var trainingPlanId: Int64
    var skippedAt: Int64

    init(id: Int64 = 0, metaPlanId: Int64 = 0, trainingPlanId: Int64 = 0, skippedAt: Int64 = 0) {
        self.id = id
        self.metaPlanId = metaPlanId
        self.trainingPlanId = trainingPlanId
        self.skippedAt = skippedAt
    }

    private enum CodingKeys: String, CodingKey { case id, metaPlanId, trainingPlanId, skippedAt }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        metaPlanId = try c.decode(Int64.self, forKey: .metaPlanId)
        trainingPlanId = try c.decode(Int64.self, forKey: .trainingPlanId)
        skippedAt = try c.decode(Int64.self, forKey: .skippedAt)
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(id, forKey: .id)
        try c.encode(metaPlanId, forKey: .metaPlanId)
        try c.encode(trainingPlanId, forKey: .trainingPlanId)
        try c.encode(skippedAt, forKey: .skippedAt)
    }

    var skippedDate: Date { ilDate(fromEpochMillis: skippedAt) }
}

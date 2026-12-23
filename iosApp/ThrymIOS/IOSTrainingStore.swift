import Foundation
import Observation
import Shared

/// The two modes of the History tab. The achievements exist only with the game elements on.
enum IOSHistoryMode: Hashable, CaseIterable {
    case trainings
    case achievements

    /// The mode History shows: with the game elements off it is always the workouts, also when
    /// the achievements were selected or requested before.
    func effective(gamificationEnabled: Bool) -> IOSHistoryMode {
        gamificationEnabled ? self : .trainings
    }
}

/// A template that was added to the plans. `title` is the stored name, numbered if the plain one
/// was taken. `metaPlanID` is `nil` for a template with one workout; `planID` is that plan, or the
/// first plan of the meta-plan.
struct IOSInstalledPlanTemplate: Equatable {
    let title: String
    let metaPlanID: Int64?
    let planID: Int64
}

/// A start that waits for answers of the user (`IOSWorkoutStartSheet`). Nothing is stored yet.
struct IOSWorkoutStartRequest: Identifiable, Equatable {
    /// The screen that shows the questions: a sheet cannot be presented over another one from below.
    enum Host { case root, metaPlanEditor }

    let id = UUID()
    let name: String
    let planID: Int64
    let metaPlanID: Int64?
    let preparation: ILWorkoutStartPreparation
    let host: Host
}

enum IOSWorkoutStartOutcome: Equatable {
    case started
    /// The questions are on screen now; the sheet starts the workout itself.
    case asking
    /// `errorMessage` says why.
    case failed
}

/// A training max "Steigerungen automatisch übernehmen" raised.
struct IOSAutomaticTrainingMax: Equatable, Identifiable {
    let exerciseID: Int64
    let previousKg: Double
    let valueKg: Double

    var id: Int64 { exerciseID }
}

/// The training data cannot be opened (`TrainingDataProblem`).
struct IOSTrainingLoadProblem {
    /// Data of a newer app must not be replaced; only an app update helps.
    let needsAppUpdate: Bool
    /// The newest copy that can be restored.
    let offeredCopy: IosSafetyCopy?
}

/// One observable projection of the durable Kotlin store for every screen.
/// A failed load stays visible; it never becomes an apparently empty training history.
@MainActor
@Observable
final class IOSTrainingStore {
    private(set) var data: ILTrainingData?
    private(set) var analytics: ILTrainingAnalytics?
    /// Neutral readiness projection (`ReadinessEngine.assess`). `nil` only while
    /// the projection cannot be read; a missing index inside it stays visible.
    private(set) var readiness: ILReadinessAssessment?
    private(set) var weeklyMuscleVolume: ILTrainingWeeklyMuscleVolume?
    private(set) var weeklyMuscleVolumeError: String?
    private(set) var rollingVolumeError: String?
    private(set) var isBusy = false
    private(set) var isLoading = false
    var errorMessage: String?
    /// Set while the training data cannot be opened; `errorMessage` then says why.
    private(set) var loadProblem: IOSTrainingLoadProblem?
    var selectedTab: Int = 0
    /// Mode of the History tab. It lives here, next to the tab, so the dashboard can set it.
    var historyMode: IOSHistoryMode = .trainings
    /// Grows each time History has to return to its root, e.g. to drop an open workout detail.
    private(set) var historyRootRequest = 0
    /// Grows each time the settings have to show the automatic backup.
    private(set) var folderBackupRequest = 0
    /// Grows with each deleted exercise; the workout screen then reads its added exercises again.
    private(set) var exerciseDeletions = 0
    /// A start that first has to ask for a program, a week or training maxes.
    var startRequest: IOSWorkoutStartRequest?
    /// What was raised automatically for a workout, by session id; the completion screen names it.
    private(set) var automaticTrainingMaxes: [Int64: [IOSAutomaticTrainingMax]] = [:]
    /// Centrally bound to the settings in `RootView`. The deload mode is authoritative for every
    /// workout start, so a started session always records a concrete deload state. Defaults to
    /// `false` until the settings are bound.
    @ObservationIgnored var deloadModeActive = false
    /// Bound like `deloadModeActive`: a start calculates percentages of a training max in this unit.
    @ObservationIgnored var unitSystem = "METRIC"
    /// Bound like `deloadModeActive`: a start first takes over open increases of a training max.
    @ObservationIgnored var autoApplyProgression = false

    @ObservationIgnored private let feature: IosTrainingFeature
    @ObservationIgnored private var observation: IosCloseable?
    @ObservationIgnored private var analyticsTimeZone = TimeZone.current.identifier
    @ObservationIgnored private var analyticsSundayStart = false

    init() {
        feature = IosTrainingFeature()
        errorMessage = feature.currentError().map(ilSharedMessage)
        if let json = feature.currentJson() { receive(json) }
        refreshLoadProblem()
        observation = feature.watchJson(onState: { [weak self] json in
            Task { @MainActor in self?.receive(json) }
        })
    }

    deinit { observation?.close(); feature.close() }

    @discardableResult
    private func receive(_ json: String) -> Bool {
        do {
            data = try JSONDecoder().decode(ILTrainingData.self, from: Data(json.utf8))
            if loadProblem != nil {
                loadProblem = nil
                errorMessage = nil
            }
            refreshAnalytics(timeZoneId: analyticsTimeZone, weekStartsSunday: analyticsSundayStart)
            return true
        } catch {
            errorMessage = String(localized: "Trainingsdaten konnten nicht gelesen werden: \(error.localizedDescription)")
            return false
        }
    }

    /// Opens History at its root in the achievements mode (the level card on the dashboard).
    func showAchievements() {
        historyMode = .achievements
        historyRootRequest &+= 1
        selectedTab = 2
    }

    /// Opens the settings at "Automatische Sicherung".
    func showFolderBackup() {
        folderBackupRequest &+= 1
        selectedTab = 4
    }

    private func refreshLoadProblem() {
        loadProblem = feature.loadProblem().map { problem in
            let needsAppUpdate = problem == TrainingDataProblem.newerApp.name
            return IOSTrainingLoadProblem(
                needsAppUpdate: needsAppUpdate,
                offeredCopy: needsAppUpdate ? nil : feature.newestGoodCopy()
            )
        }
    }

    /// Brings training data back that cannot be opened. The unreadable file is kept.
    func restore(_ copy: IosSafetyCopy) async {
        if await command("backup.restoreCopy", fields: ["id": copy.id]) {
            IOSGamification.resetCelebrated()
        } else {
            refreshLoadProblem()
        }
    }

    /// Re-read the shared projection without replacing or seeding persisted data. Training data
    /// that could not be opened before are tried again.
    func reload() async {
        guard !isLoading else { return }
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        await Task.yield()
        if feature.loadProblem() != nil {
            await withCheckedContinuation { continuation in feature.reopen { continuation.resume() } }
            refreshLoadProblem()
        }
        if let json = feature.currentJson() {
            _ = receive(json)
        } else {
            errorMessage = feature.currentError().map(ilSharedMessage) ?? String(localized: "Trainingsdaten konnten nicht geladen werden.")
        }
    }

    func refreshAnalytics(timeZoneId: String = TimeZone.current.identifier, weekStartsSunday: Bool = false) {
        analyticsTimeZone = timeZoneId
        analyticsSundayStart = weekStartsSunday
        if let json = feature.analyticsJson(
            nowEpochMillis: Int64(Date().timeIntervalSince1970 * 1_000),
            timeZoneId: timeZoneId,
            weekStartsSunday: weekStartsSunday
        ) {
            do {
                analytics = try JSONDecoder().decode(ILTrainingAnalytics.self, from: Data(json.utf8))
            } catch {
                analytics = nil
                errorMessage = String(localized: "Auswertung konnte nicht gelesen werden: \(error.localizedDescription)")
            }
        } else {
            analytics = nil
        }
        // Readiness uses the rotation suggestion for today's planned muscles, so it is
        // refreshed after analytics instead of before.
        refreshReadiness(timeZoneId: timeZoneId)
    }

    /// The plan the athlete is about to train: the running session's plan, otherwise the rotation
    /// suggestion, otherwise the first available plan — the same fallback the dashboard start card
    /// offers. `nil` only when no plan exists at all, so nothing is invented.
    private var suggestedPlanId: Int64? {
        if let activePlanId = data?.activeSession?.planId { return activePlanId }
        if let suggested = analytics?.metaRotationSuggestions.first?.nextTrainingPlanId {
            return suggested
        }
        // Same visible fallback as the dashboard start card: with no suggestion the card offers
        // the first training plan, so the readiness projection must see that plan as selected too.
        return data?.trainingPlans.first?.id
    }

    /// Loads the neutral readiness assessment from the same durable snapshot.
    private func refreshReadiness(timeZoneId: String) {
        guard let json = feature.readinessJson(
            nowEpochMillis: Int64(Date().timeIntervalSince1970 * 1_000),
            timeZoneId: timeZoneId,
            muscleWindowDays: 7,
            // `0` means "no plan selected"; the shared adapter then relies on the
            // persisted snapshot alone.
            selectedPlanId: suggestedPlanId ?? 0
        ) else {
            readiness = nil
            return
        }
        do {
            readiness = try JSONDecoder().decode(ILReadinessAssessment.self, from: Data(json.utf8))
        } catch {
            readiness = nil
            errorMessage = String(localized: "Bereitschaft konnte nicht gelesen werden: \(error.localizedDescription)")
        }
    }

    /// Load one historical muscle-volume week without replacing current analytics.
    ///
    /// The shared projection aligns the requested date to the configured week
    /// anchor and clamps future requests to the current week. Counts, readiness,
    /// records, and the eight-week trend remain owned by `analytics`.
    @discardableResult
    func weeklyMuscleVolume(
        for weekStart: String,
        timeZoneId: String = TimeZone.current.identifier,
        weekStartsSunday: Bool = false
    ) -> ILTrainingWeeklyMuscleVolume? {
        guard let json = feature.weeklyMuscleVolumeJson(
            weekStart: weekStart,
            nowEpochMillis: Int64(Date().timeIntervalSince1970 * 1_000),
            timeZoneId: timeZoneId,
            weekStartsSunday: weekStartsSunday
        ) else {
            weeklyMuscleVolume = nil
            weeklyMuscleVolumeError = String(localized: "Wochenvolumen konnte nicht geladen werden.")
            return nil
        }

        do {
            let result = try JSONDecoder().decode(
                ILTrainingWeeklyMuscleVolume.self,
                from: Data(json.utf8)
            )
            weeklyMuscleVolume = result
            weeklyMuscleVolumeError = nil
            return result
        } catch {
            weeklyMuscleVolume = nil
            weeklyMuscleVolumeError = String(localized: "Wochenvolumen konnte nicht gelesen werden: \(error.localizedDescription)")
            return nil
        }
    }

    /// Rolling volume (30/60/90/365 days and all time) for one plan filter from shared.
    ///
    /// Returns `nil` with `rollingVolumeError` set when the projection fails, so the card
    /// shows an error instead of an apparently empty 0 kg.
    @discardableResult
    func rollingVolume(
        filter: ILRollingVolumeFilter,
        timeZoneId: String = TimeZone.current.identifier
    ) -> ILTrainingRollingVolume? {
        guard let json = feature.rollingVolumeJson(
            nowEpochMillis: Int64(Date().timeIntervalSince1970 * 1_000),
            timeZoneId: timeZoneId,
            // `0` means "no filter" on the Kotlin side.
            planId: filter.planId ?? 0,
            metaPlanId: filter.metaPlanId ?? 0
        ) else {
            rollingVolumeError = String(localized: "Das rollierende Volumen konnte nicht berechnet werden.")
            return nil
        }
        do {
            let result = try JSONDecoder().decode(ILTrainingRollingVolume.self, from: Data(json.utf8))
            rollingVolumeError = nil
            return result
        } catch {
            rollingVolumeError = String(localized: "Das rollierende Volumen konnte nicht berechnet werden.")
            return nil
        }
    }

    /// The recorded cardio blocks of finished workouts, for `CardioFigures`.
    func cardioSets(timeZoneId: String = TimeZone.current.identifier) -> [CardioSetRecord] {
        // `0` means every exercise.
        feature.cardioSets(exerciseId: 0, nowEpochMillis: Int64(Date().timeIntervalSince1970 * 1_000), timeZoneId: timeZoneId)
    }

    /// Waits until no command runs, at most `timeout`; false if one still runs then.
    func waitUntilIdle(timeout: Duration = .seconds(10)) async -> Bool {
        let deadline = ContinuousClock.now + timeout
        while isBusy {
            guard ContinuousClock.now < deadline else { return false }
            try? await Task.sleep(for: .milliseconds(20))
        }
        return true
    }

    /// Return success only after Kotlin has validated and durably persisted the mutation.
    @discardableResult
    func command(_ op: String, fields: [String: Any] = [:]) async -> Bool {
        guard !isBusy else { return false }
        isBusy = true
        defer { isBusy = false }
        do {
            var body = fields
            body["op"] = op
            let bytes = try JSONSerialization.data(withJSONObject: body)
            guard let json = String(data: bytes, encoding: .utf8) else { return false }
            let result: (String?, String?) = await withCheckedContinuation { continuation in
                feature.execute(commandJson: json) { value, error in
                    continuation.resume(returning: (value, error))
                }
            }
            if let error = result.1 { errorMessage = ilSharedMessage(error); return false }
            guard let snapshot = result.0 else {
                errorMessage = String(localized: "Die Aktion hat keine bestätigten Trainingsdaten zurückgegeben.")
                return false
            }
            errorMessage = nil
            return receive(snapshot)
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    func encoded<T: Encodable>(_ value: T) throws -> Any {
        try JSONSerialization.jsonObject(with: JSONEncoder().encode(value))
    }

    @discardableResult
    func saveExercise(_ exercise: ILExercise) async -> Bool {
        do { return await command("exercise.save", fields: ["exercise": try encoded(exercise)]) }
        catch { errorMessage = error.localizedDescription; return false }
    }

    /// Deletes a custom exercise; the store refuses while anything refers to it. It does not know
    /// the exercises added to the running workout, so the id leaves them here, before the next new
    /// exercise can get it.
    @discardableResult
    func deleteExercise(id: Int64) async -> Bool {
        guard await command("exercise.delete", fields: ["id": id]) else { return false }
        IOSWorkoutAddedExercisePersistence.remove(exerciseID: id)
        exerciseDeletions &+= 1
        return true
    }

    /// Switch "Lastverteilung" of any exercise, built-in or custom, without touching its
    /// other fields. Turning it off keeps the distributions already stored on sets.
    @discardableResult
    func setLoadDistribution(exerciseID: Int64, enabled: Bool) async -> Bool {
        await command("exercise.setLoadDistribution", fields: ["id": exerciseID, "enabled": enabled])
    }

    @discardableResult
    func savePlan(_ plan: ILTrainingPlan, exercises: [ILPlanExercise]) async -> Bool {
        do { return await command("plan.save", fields: ["plan": try encoded(plan), "exercises": try encoded(exercises)]) }
        catch { errorMessage = error.localizedDescription; return false }
    }

    @discardableResult
    func saveMetaPlan(_ plan: ILMetaTrainingPlan, items: [ILMetaPlanItem]) async -> Bool {
        do { return await command("metaplan.save", fields: ["plan": try encoded(plan), "items": try encoded(items)]) }
        catch { errorMessage = error.localizedDescription; return false }
    }

    /// Adds the plans of a template (`PlanTemplateCatalog`) in one write and returns where they
    /// are. `title` and `dayNames` (day code to name) are stored as plan names, so they have to be
    /// in the app language. `nil` with `errorMessage` if nothing was added, or while another
    /// command runs, which also catches a double tap.
    func installPlanTemplate(
        id: String,
        title: String,
        dayNames: [String: String],
        unitSystem: String
    ) async -> IOSInstalledPlanTemplate? {
        guard !isBusy else { return nil }
        isBusy = true
        defer { isBusy = false }
        let result: (IosPlanTemplateInstallation?, String?) = await withCheckedContinuation { continuation in
            feature.installPlanTemplate(
                templateId: id,
                title: title,
                dayNames: dayNames,
                unitSystem: unitSystem
            ) { installation, error in
                continuation.resume(returning: (installation, error))
            }
        }
        guard let installation = result.0 else {
            errorMessage = result.1.map(ilSharedMessage)
                ?? String(localized: "Die Aktion hat keine bestätigten Trainingsdaten zurückgegeben.")
            return nil
        }
        errorMessage = nil
        guard receive(installation.snapshotJson) else { return nil }
        return IOSInstalledPlanTemplate(
            title: installation.title,
            metaPlanID: installation.metaPlanId > 0 ? installation.metaPlanId : nil,
            planID: installation.planId
        )
    }

    /// `week` is the choice for a plan with weeks outside of a program.
    @discardableResult
    func startWorkout(
        name: String = "",
        planId: Int64? = nil,
        metaPlanId: Int64? = nil,
        week: Int? = nil,
        isDeload: Bool? = nil
    ) async -> Bool {
        let fields = iosWorkoutStartFields(
            name: name,
            planId: planId,
            metaPlanId: metaPlanId,
            week: week,
            explicitDeload: isDeload,
            deloadModeActive: deloadModeActive,
            unitSystem: unitSystem,
            autoApplyProgression: autoApplyProgression
        )
        let before = data?.trainingMaxes ?? []
        let isNew = data?.activeSession == nil
        let success = await command("workout.start", fields: fields)
        if success {
            selectedTab = 1
            // A discarded workout frees its id for the next one.
            if isNew, let id = data?.activeSession?.id { automaticTrainingMaxes[id] = nil }
            if let id = data?.activeSession?.id { noteAutomaticTrainingMaxes(sessionID: id, before: before) }
        }
        return success
    }

    /// Every start of a plan goes through here: it asks first if a program, a week or a training
    /// max is missing. A plan without any of that starts at once, as it always did. During a
    /// workout nothing is asked: the store opens that one or declines, so no answer would count.
    func requestWorkoutStart(
        name: String,
        planId: Int64,
        metaPlanId: Int64? = nil,
        host: IOSWorkoutStartRequest.Host = .root
    ) async -> IOSWorkoutStartOutcome {
        // A second tap while the questions are open, or while a start is being saved.
        guard !isBusy, startRequest?.host != host else { return .asking }
        if data?.activeSession == nil,
           let preparation = startPreparation(planId: planId, metaPlanId: metaPlanId), preparation.asks {
            errorMessage = nil
            startRequest = IOSWorkoutStartRequest(
                name: name,
                planID: planId,
                metaPlanID: metaPlanId,
                preparation: preparation,
                host: host
            )
            return .asking
        }
        return await startWorkout(name: name, planId: planId, metaPlanId: metaPlanId) ? .started : .failed
    }

    /// What a start needs, or nil if no plan has weeks or percentages.
    func startPreparation(planId: Int64, metaPlanId: Int64? = nil, week: Int? = nil) -> ILWorkoutStartPreparation? {
        guard data?.hasPrograms == true else { return nil }
        return decoded(feature.workoutStartJson(planId: planId, metaPlanId: metaPlanId ?? 0, week: Int32(week ?? 0)))
    }

    /// `workout.finish` with the settings bound in `RootView`. Remembers what was raised.
    /// [decisions] say what happens to the plan rows of replaced exercises; the store applies them
    /// in the same write.
    func finishWorkout(sessionID: Int64, decisions: [ReplacementDecisionInput] = []) async -> Bool {
        let before = data?.trainingMaxes ?? []
        let success = await command("workout.finish", fields: iosWorkoutFinishFields(
            sessionID: sessionID,
            autoApplyProgression: autoApplyProgression,
            unitSystem: unitSystem,
            decisions: decisions
        ))
        if success { noteAutomaticTrainingMaxes(sessionID: sessionID, before: before) }
        return success
    }

    /// Logs the plan slot `targetID` with `exerciseID` instead of its planned exercise; nil goes
    /// back to the planned one. `countsForHistory` answers "Verlauf übernehmen?", nil means yes.
    /// A swap picked while a set is still being saved waits for that write instead of being
    /// dropped; false with `errorMessage` if the store stays busy.
    func replaceExercise(sessionID: Int64, targetID: Int64, exerciseID: Int64?, countsForHistory: Bool?) async -> Bool {
        guard await waitUntilIdle() else {
            errorMessage = String(localized: "Die Übung konnte nicht ersetzt werden.")
            return false
        }
        return await command("workout.replaceExercise", fields: iosReplaceExerciseFields(
            sessionID: sessionID, targetID: targetID, exerciseID: exerciseID, countsForHistory: countsForHistory
        ))
    }

    /// One line per exercise: raised at the start and again at the end reads as one change.
    private func noteAutomaticTrainingMaxes(sessionID: Int64, before: [ILTrainingMax]) {
        guard let data else { return }
        let known = Set(before.map(\.id))
        var raised = automaticTrainingMaxes[sessionID] ?? []
        for entry in data.trainingMaxes where !known.contains(entry.id) {
            guard let previous = before.filter({ $0.exerciseId == entry.exerciseId })
                .max(by: { ($0.recordedAt, $0.id) < ($1.recordedAt, $1.id) }) else { continue }
            let index = raised.firstIndex { $0.exerciseID == entry.exerciseId }
            // A value the user entered in between starts a new change.
            let continued = index.map { raised[$0] }.flatMap { $0.valueKg == previous.valueKg ? $0 : nil }
            let change = IOSAutomaticTrainingMax(
                exerciseID: entry.exerciseId,
                previousKg: continued?.previousKg ?? previous.valueKg,
                valueKg: entry.valueKg
            )
            if let index { raised[index] = change } else { raised.append(change) }
        }
        automaticTrainingMaxes[sessionID] = raised.isEmpty ? nil : raised
    }

    // MARK: - Training max and programs

    /// Stores a first value, a correction or a decision. Each one closes the open suggestions of
    /// its exercise, also an unchanged value.
    @discardableResult
    func setTrainingMaxes(_ valuesKg: [(exerciseID: Int64, valueKg: Double)]) async -> Bool {
        await command("trainingmax.set", fields: [
            "values": valuesKg.map { ["exerciseId": $0.exerciseID, "valueKg": $0.valueKg] }
        ])
    }

    /// The first training max to offer from the recorded sets; nil without a usable one.
    func firstTrainingMaxKg(exerciseID: Int64, sharePercent: Double) -> Double? {
        let value = feature.firstTrainingMaxKg(exerciseId: exerciseID, sharePercent: sharePercent, unitSystem: unitSystem)
        return value > 0 ? value : nil
    }

    /// The first training maxes to offer, by share of the maximum.
    func firstTrainingMaxes(exerciseID: Int64) -> [IOSTrainingMaxShare: Double] {
        Dictionary(uniqueKeysWithValues: IOSTrainingMaxShare.allCases.compactMap { share in
            firstTrainingMaxKg(exerciseID: exerciseID, sharePercent: share.rawValue).map { (share, $0) }
        })
    }

    /// Every suggestion nobody has decided yet.
    var trainingMaxSuggestions: [ILOpenTrainingMaxSuggestion] {
        guard data?.trainingMaxes.isEmpty == false else { return [] }
        return decoded(feature.trainingMaxSuggestionsJson(unitSystem: unitSystem)) ?? []
    }

    /// Cycle and week of every program.
    var programStatuses: [ILProgramStatus] {
        guard data?.hasPrograms == true else { return [] }
        return decoded(feature.programsJson()) ?? []
    }

    private func decoded<T: Decodable>(_ json: String?) -> T? {
        json.flatMap { try? JSONDecoder().decode(T.self, from: Data($0.utf8)) }
    }

    /// Conservatively records that an already-running session happened under a
    /// deload. Only escalates to `true` and is a no-op without an active session.
    @discardableResult
    func markActiveSessionDeload() async -> Bool {
        guard let sessionId = data?.activeSession?.id else { return false }
        return await command("workout.markDeload", fields: ["sessionId": sessionId])
    }

    // MARK: - Readiness side channel

    var readinessData: ILReadinessData { data?.readinessData ?? .empty }

    func intention(forSetId setId: Int64) -> ILSetIntention {
        readinessData.intention(forSetId: setId)
    }

    /// Upserts the check-in for exactly `localDate`. Unanswered dimensions stay
    /// `nil` and an unreported muscle group keeps no key in the payload.
    @discardableResult
    func upsertCheckIn(
        localDate: String,
        sleepQuality: Int?,
        energy: Int?,
        stress: Int?,
        muscleSoreness: [String: Int],
        recordedAtEpochMillis: Int64?
    ) async -> Bool {
        var checkIn: [String: Any] = ["localDate": localDate]
        if let sleepQuality { checkIn["sleepQuality"] = sleepQuality }
        if let energy { checkIn["energy"] = energy }
        if let stress { checkIn["stress"] = stress }
        if !muscleSoreness.isEmpty { checkIn["muscleSoreness"] = muscleSoreness }
        if let recordedAtEpochMillis { checkIn["recordedAtEpochMillis"] = recordedAtEpochMillis }
        return await command("readiness.checkin.upsert", fields: ["checkIn": checkIn])
    }

    @discardableResult
    func deleteCheckIn(localDate: String) async -> Bool {
        await command("readiness.checkin.delete", fields: ["localDate": localDate])
    }

    /// `UNKNOWN` removes the record instead of storing it (shared contract).
    @discardableResult
    func updateSetIntention(
        setId: Int64,
        intention: ILSetIntention,
        note: String = ""
    ) async -> Bool {
        await command(
            "readiness.setIntention.update",
            fields: ["setId": setId, "intention": intention.rawValue, "note": note]
        )
    }

    /// Saves a set and, when supplied, its intention in the same atomic command.
    ///
    /// `nil` leaves an existing intention untouched; passing `.unknown` explicitly
    /// removes it (shared contract).
    ///
    /// [restoredExcludedFromExerciseHistory] is the history flag of a set brought back by undo; the
    /// store sets the flag of every other new set itself.
    @discardableResult
    func saveSet(
        _ set: ILWorkoutSet,
        intention: ILSetIntention? = nil,
        restoredExcludedFromExerciseHistory: Bool? = nil
    ) async -> Bool {
        do {
            var fields: [String: Any] = ["set": try encoded(set)]
            if let intention { fields["intention"] = intention.rawValue }
            if set.id == 0, let restoredExcludedFromExerciseHistory {
                fields["restoredExcludedFromExerciseHistory"] = restoredExcludedFromExerciseHistory
            }
            return await command(set.id == 0 ? "set.add" : "set.update", fields: fields)
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    /// Brings a deleted set of the running workout back as it was ("Rückgängig"). The flag marks it
    /// as restored for every set: the store ignores it for a set of a plan slot, but then lets
    /// imported repetitions and RPE stay that nobody could enter.
    func restoreSet(_ deleted: ILWorkoutSet, intention: ILSetIntention?) async -> Bool {
        var set = deleted
        set.id = 0
        return await saveSet(set, intention: intention, restoredExcludedFromExerciseHistory: set.excludedFromExerciseHistory)
    }
}

/// Fields for `workout.finish`; `replacementDecisions` only when there are any.
func iosWorkoutFinishFields(
    sessionID: Int64,
    autoApplyProgression: Bool,
    unitSystem: String,
    decisions: [ReplacementDecisionInput]
) -> [String: Any] {
    var fields: [String: Any] = [
        "sessionId": sessionID,
        "autoApplyProgression": autoApplyProgression,
        "unitSystem": unitSystem
    ]
    if !decisions.isEmpty {
        fields["replacementDecisions"] = decisions.map { ["targetId": $0.targetId, "decision": $0.decision.name] as [String: Any] }
    }
    return fields
}

/// Fields for `workout.replaceExercise`; nil values stay out.
func iosReplaceExerciseFields(sessionID: Int64, targetID: Int64, exerciseID: Int64?, countsForHistory: Bool?) -> [String: Any] {
    var fields: [String: Any] = ["sessionId": sessionID, "targetId": targetID]
    if let exerciseID { fields["exerciseId"] = exerciseID }
    if let countsForHistory { fields["countsForHistory"] = countsForHistory }
    return fields
}

/// Effective deload flag for a `workout.start`.
///
/// The user's deload mode is authoritative, so every start records a concrete state even when the
/// caller passes nothing. An explicit caller value can only additionally escalate to `true`, which
/// mirrors the durable store: it never downgrades an active session from deload back to normal.
func iosWorkoutDeloadFlag(explicit: Bool?, modeActive: Bool) -> Bool {
    modeActive || explicit == true
}

/// Fields for the `workout.start` command. Kept separate from the store so the central deload
/// decision is directly testable; `isDeload` is always present, `false` included.
func iosWorkoutStartFields(
    name: String,
    planId: Int64?,
    metaPlanId: Int64?,
    week: Int? = nil,
    explicitDeload: Bool?,
    deloadModeActive: Bool,
    unitSystem: String = "METRIC",
    autoApplyProgression: Bool = false
) -> [String: Any] {
    var fields: [String: Any] = ["name": name]
    if let planId { fields["planId"] = planId }
    if let metaPlanId { fields["metaPlanId"] = metaPlanId }
    if let week { fields["week"] = week }
    fields["unitSystem"] = unitSystem
    fields["autoApplyProgression"] = autoApplyProgression
    fields["isDeload"] = iosWorkoutDeloadFlag(explicit: explicitDeload, modeActive: deloadModeActive)
    return fields
}

import Foundation
import Shared
import SwiftUI
import UIKit

struct IOSWorkoutExerciseRow: Identifiable, Equatable {
    let id: String
    let exercise: ILExercise
    let target: ILWorkoutPlanTarget?
    /// The target shown to the athlete after the persisted deload mode is applied. The raw
    /// snapshot in `target` remains the identity used when sets are saved.
    let displayTarget: ILProgressionTarget?
    let sets: [ILWorkoutSet]
    let previousWorkWeightKg: Double?
    let nextSetRecommendation: IOSWorkoutNextSetRecommendation?

    var deloadMode: String = "NONE"
    /// Reps of the work set `previousWorkWeightKg` comes from; prefills an exercise without a
    /// plan target the same way the weight does.
    var previousWorkReps: Int? = nil
    /// Sets of the exercise in the previous matching workout: the model for the three weights
    /// of the load distribution.
    var previousSets: [ILWorkoutSet] = []
    /// Start of the workout `previousSets` come from; heads the list of the last sets.
    var previousSessionDate: Date?
    /// Sets of a card with percentages during a deload (`TrainingMaxTargets.forDeload`); they
    /// replace the planned ones on screen, the stored target stays.
    var deloadSlots: [ILPlannedSet]?
    /// Set while the plan has several cards of this exercise.
    var part: IOSWorkoutCardPart?
    /// The exercise whose training max the card calculates with, if it is another one.
    var referenceExerciseName: String?
    /// The planned exercise of a slot logged with `exercise` instead ("Übung ersetzen"). The row
    /// keeps the slot's `target` for place, rest and superset; its sets are free sets of
    /// `exercise`, and no percentage, program or progression rule of the plan applies to them.
    var replacedExercise: ILExercise? = nil
    /// Sets of the planned exercise logged at the slot before the swap.
    var priorSets: [ILWorkoutSet] = []
    /// The answer to "Verlauf übernehmen?"; false keeps the sets out of the exercise's history.
    var countsForHistory = true
    /// The slots still open when the exercise was replaced, without weights
    /// (`IOSWorkoutReplacement.openSlots`).
    var replacementSlots: [ILPlannedSet]? = nil
    /// Plan slots A filled before the swap; they count toward the slot's planned sets.
    var priorSlotCount = 0
    /// The plan exercise's alternatives, and the planned exercise while it is replaced.
    var alternativeChips: [IOSWorkoutAlternativeChip] = []

    var isReplacement: Bool { replacedExercise != nil }

    /// Planned sets of the slot, including those A filled before the swap (Android's
    /// `plannedSlotCount()`).
    var plannedSlotCount: Int { loggingSlots.count + priorSlotCount }

    /// Every set of this row in the workout: A's sets before the swap, then the row's own.
    var sessionSets: [ILWorkoutSet] { priorSets + sets }

    /// The snapshot a new set links to; a replacement's sets are free sets.
    var targetID: Int64? { isReplacement ? nil : target?.id }

    /// The plan target that sets weights, intensity and progression; nil for a replacement.
    var progressionTarget: ILWorkoutPlanTarget? { isReplacement ? nil : target }

    /// What VoiceOver reads for the card: "B, ersetzt A" while the slot is replaced.
    var spokenTitle: String {
        guard let replacedExercise else { return listTitle }
        return String(localized: "\(exercise.displayName), ersetzt \(replacedExercise.displayName)")
    }

    /// What the weight field of the next set holds: a load or the support.
    var weightEntry: IOSWeightEntry { IOSWeightEntry(category: exercise.category, prefilledKg: defaultWeightKg) }

    /// Switch "Lastverteilung" of the exercise: the set entry asks for three weights.
    var usesLoadDistribution: Bool { exercise.usesLoadDistribution && !weightEntry.assistance }

    /// The set `previousWorkWeightKg` comes from.
    var previousWorkSet: ILWorkoutSet? { IOSWorkoutScreen.lastWorkSet(of: previousSets) }

    /// Prefill of the three weights by the shared rule: the same work set of the previous
    /// workout, else its last one, else the last one of this workout. A plan target or
    /// coach weight (`defaultWeightKg`) only fills "Ladung Mitte" when there is no model set; it is
    /// never spread over the three positions.
    var defaultLoadParts: ILLoadParts { ILLoadParts(loadPrefill.parts) }

    /// The three weights come from the previous workout, not from the plan or this workout.
    var takesLoadFromLastWorkout: Bool {
        [LoadPrefillSource.previousSameSet, .previousLastSet].contains(loadPrefill.source)
    }

    private var loadPrefill: LoadPrefill {
        IOSLoadDistribution.prefillWithSource(
            currentSets: sets,
            previousSets: previousSets,
            fallbackTotalKg: defaultWeightKg,
            slotKind: nextPlannedSet?.kind ?? "NORMAL",
            usesPercent: usesPercent
        )
    }

    var loggingSlots: [ILPlannedSet] {
        if let replacementSlots { return replacementSlots }
        guard let target else { return [] }
        // A deload leaves cardio as planned.
        if isCardio {
            return target.setTargets.isEmpty
                ? Array(repeating: ILPlannedSet(reps: 1), count: min(100, max(0, target.target.sets)))
                : target.setTargets
        }
        if let deloadSlots { return deloadSlots }
        if !target.setTargets.isEmpty {
            var remainingWork = displayTarget?.sets ?? target.target.sets
            return target.setTargets.compactMap { slot in
                if deloadMode == "HALVE_SET_VOLUME", slot.kind != "WARMUP" {
                    guard remainingWork > 0 else { return nil }
                    remainingWork -= 1
                }
                let adjusted = DeloadTargetAdjustment.shared.adjustByName(sets: 1, reps: Int32(slot.reps), weightKg: slot.weightKg, modeName: deloadMode)
                var adjustedSlot = slot
                adjustedSlot.weightKg = adjusted.weightKg
                return adjustedSlot
            }
        }
        return Array(repeating: ILPlannedSet(reps: displayTarget?.reps ?? target.target.reps, weightKg: displayTarget?.weightKg ?? target.target.weightKg), count: min(100, max(0, displayTarget?.sets ?? target.target.sets)))
    }
    var matchedSlots: [Int?] {
        var used = Set<Int>()
        return loggingSlots.map { slot in
            guard let index = sets.indices.first(where: { index in
                guard !used.contains(index) else { return false }
                let kind = resolvedIOSWorkoutSetType(sets[index])
                switch slot.kind {
                case "NORMAL": return kind == .normal || kind == .failure
                case "BACKOFF": return kind == .backoff || kind == .normal // Legacy backoff records.
                default: return kind.rawValue == slot.kind
                }
            }) else { return nil }
            used.insert(index)
            return index
        }
    }
    var nextPlannedSet: ILPlannedSet? {
        guard let index = matchedSlots.firstIndex(where: { $0 == nil }) else { return nil }
        return loggingSlots[index]
    }
    var targetReps: Int {
        if isReplacement { return replacementReps(for: nextPlannedSet) }
        if target?.setTargets.isEmpty == false { return nextPlannedSet?.reps ?? displayTarget?.reps ?? 0 }
        return sets.last(where: { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType($0)) })?.reps ?? displayTarget?.reps ?? (target == nil ? previousWorkReps ?? 0 : 0)
    }

    /// Reps a set of the replacement starts with in `slot`, like Android's `replacementSlotDraft`:
    /// empty while the workout is kept apart and B has no set yet; with individual set targets the
    /// slot's reps, otherwise B's last work set, else the slot's.
    func replacementReps(for slot: ILPlannedSet?) -> Int {
        if !countsForHistory && sets.isEmpty { return 0 }
        if target?.setTargets.isEmpty == false { return slot?.reps ?? 0 }
        return lastWorkSet?.reps ?? slot?.reps ?? 0
    }

    /// "Zählt nicht zum Verlauf von B": on a slot replaced by B when the workout is kept apart,
    /// and on an added exercise whose sets are kept out, which is what B's sets become after
    /// "Zurück zu A" or a swap on to C. Same rule as Android's `showsHistoryExclusionNote()`.
    var showsHistoryExclusionNote: Bool {
        isReplacement ? !countsForHistory : sets.contains(where: \.excludedFromExerciseHistory)
    }

    /// A's sets before the swap for "Vorher: A · N Sätze": everything but warm-ups.
    var priorWorkSetCount: Int { priorSets.filter { resolvedIOSWorkoutSetType($0) != .warmup }.count }

    /// The plan target is the own body weight, not a target without weight
    /// (`SetLoad.isBodyweightTarget`).
    var hasBodyweightTarget: Bool {
        guard !isReplacement, let target, let displayTarget else { return false }
        return SetLoad.shared.isBodyweightTarget(
            targetKg: displayTarget.weightKg,
            previousKg: previousWorkWeightKg.map { KotlinDouble(double: $0) },
            incrementKg: target.progression.incrementKg.map { KotlinDouble(double: $0) }
        )
    }

    /// Prefill of the next set, signed like a stored weight. In an assisted exercise an added load
    /// of the last workout does not carry over (`SetLoad.prefillKg`), and support left over from an
    /// earlier category does not in an exercise with equipment (`SetLoad.usableKg`).
    var defaultWeightKg: Double {
        SetLoad.shared.usableKg(category: exercise.category, weightKg: storedDefaultWeightKg)?.doubleValue ?? 0
    }

    /// A replacement knows no weight yet: no work set of its own in this workout and none last
    /// time (kept apart, last time does not count). Its weight stays open like on Android, where
    /// `replacementSlotDraft` has no prefill then.
    var knowsNoReplacementWeight: Bool {
        isReplacement && lastWorkSet == nil && previousWorkWeightKg == nil
    }

    /// What the weight field of the detailed entry starts with: empty while a replacement knows
    /// no weight, the field's label stands in it then.
    func entryWeightText(unitSystem: String) -> String {
        knowsNoReplacementWeight ? "" : IOSWeightEntry.text(kilograms: defaultWeightKg, unitSystem: unitSystem)
    }

    /// Whether a line still to come shows `weightKg` or leaves the weight open ("–"). A prefilled
    /// 0 kg an exercise with equipment does not take for granted reads as open, and so does a
    /// replacement that knows no weight, as on Android.
    func upcomingShowsWeight(_ weightKg: Double) -> Bool {
        !knowsNoReplacementWeight && (weightKg != 0 || !needsEnteredWeight)
    }

    private var storedDefaultWeightKg: Double {
        let previous = SetLoad.shared.prefillKg(category: exercise.category, weightKg: previousWorkWeightKg ?? 0)
        // The slots of a replacement carry no weight: this workout's last set, else last time's.
        if isReplacement { return lastWorkSet?.weightKg ?? previous }
        if target?.setTargets.isEmpty == false, let nextPlannedSet { return nextPlannedSet.weightKg }
        if let last = sets.last(where: { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType($0)) }) { return last.weightKg }
        guard let target else { return previous }
        let displayWeight = displayTarget?.weightKg ?? target.target.weightKg
        return displayWeight != 0 || hasBodyweightTarget ? displayWeight : previous
    }

    var nextSetNumber: Int {
        (sets.map(\.setNumber).max() ?? 0) + 1
    }

    private var lastWorkSet: ILWorkoutSet? {
        sets.last(where: { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType($0)) })
    }

    /// Progress of the detailed card toward `displayTarget.sets`, which counts every planned slot but
    /// the warm-ups: the work sets, plus the sets that fill another such slot, e.g. a back-off set.
    var completedTargetSets: Int {
        let slots = zip(loggingSlots, matchedSlots).filter { $0.0.kind != "WARMUP" }.compactMap(\.1)
        let workSets = sets.indices.filter { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType(sets[$0])) }
        return Set(slots).union(workSets).count
    }

    var remainingPlannedSets: Int? {
        guard displayTarget != nil else { return nil }
        return matchedSlots.filter { $0 == nil }.count
    }

    var isComplete: Bool {
        guard let remainingPlannedSets else { return false }
        return remainingPlannedSets == 0
    }
}

extension Array where Element == IOSWorkoutExerciseRow {
    /// Planned sets of the workout, after the deload mode is applied.
    var plannedSetCount: Int { reduce(0) { $0 + $1.plannedSlotCount } }

    /// The rows of the summary: a replaced slot shows A with its sets before the swap as a row of
    /// its own, followed by B. Without such sets only B is left. Same rule as Android's
    /// `forSummary()`.
    var forSummary: [IOSWorkoutExerciseRow] {
        flatMap { row -> [IOSWorkoutExerciseRow] in
            guard let original = row.replacedExercise, !row.priorSets.isEmpty else { return [row] }
            let originalRow = IOSWorkoutExerciseRow(
                id: "\(row.id)-original", exercise: original, target: nil, displayTarget: nil,
                sets: row.priorSets, previousWorkWeightKg: nil, nextSetRecommendation: nil
            )
            return [originalRow, row]
        }
    }

    /// Exercises with a logged set, as the history counts them: one with two cards counts once.
    var trainedExerciseCount: Int { Set(filter { $0.sets.contains(where: \.isLogged) }.map(\.exercise.id)).count }

    /// True once a workout with planned sets has none open; same rule as Android's
    /// `allPlannedSetsDone()`. A free workout never is. Ad-hoc rows, extra, drop and
    /// unplanned warm-up sets change nothing, a planned warm-up slot must be filled, and a
    /// target without slots does not count as done on its own.
    var allPlannedSetsDone: Bool {
        plannedSetCount > 0 && reduce(0) { $0 + ($1.remainingPlannedSets ?? 0) } == 0
    }
}

/// A render-only block of the workout list, built by `IOSWorkoutExerciseLayout`: a
/// superset is rendered only when at least two target snapshots that are adjacent in
/// the default order carry the same group id. Rows that carry an isolated or
/// interrupted group id stay ordinary cards. A block moves as a whole.
struct IOSWorkoutExerciseRenderGroup: Identifiable {
    let id: String
    let supersetGroupID: Int?
    let rows: [IOSWorkoutExerciseRow]
}

struct IOSWorkoutScreen: View {
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymAppearance) private var appearance
    @Environment(IOSTrainingStore.self) private var store
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The workout (`instanceKey`) whose completion screen is open; empty without one.
    @SceneStorage("thrym.workout.completedSession") private var completedSession = ""
    @State private var isFinishing = false
    @State private var showingExercisePicker = false
    @State private var showingNotes = false
    @State private var showingFinishConfirmation = false
    @State private var showingCancelConfirmation = false
    @State private var editingContext: IOSWorkoutSetEditorContext?
    @State private var adHocExerciseIDs: [Int64] = []
    /// Row keys in display order, nil while the workout keeps its default order. Lives
    /// outside the training graph (`IOSWorkoutExerciseOrderPersistence`).
    @State private var exerciseOrder: [String]?
    /// Rest timers are keyed by the immutable exercise row identity, matching
    /// Android's `Map<WorkoutExerciseKey, RestTimerUi>` so supersets can count
    /// down independently.
    @State private var restTimers: [String: IOSWorkoutRestTimer] = [:]
    /// The workout (`instanceKey`) whose stored rest timers are loaded. Until then no timer says
    /// nothing about its rests, so the lock screen waits.
    @State private var restoredTimersSession: String?
    /// Liquid Glass pause screen: the row whose rest it shows, nil while closed.
    /// Only a timer start (`startRestTimer`) or a tap on a dock row sets it, so
    /// restoring timers after the view is rebuilt never reopens the pause.
    @State private var pauseRowKey: String?
    /// Height of the workout area, which caps the rest dock stack.
    @State private var viewportHeight: CGFloat = 0
    /// The head with the workout time has scrolled out of view; the time bubble shows instead.
    @State private var headTimeHidden = false
    private static let headID = "workout-head"
    @State private var localErrorMessage: String?
    @State private var deletedSet: ILWorkoutSet?
    /// Number of the deleted set on its card, where cardio blocks are counted by position.
    @State private var deletedBlockNumber: Int?
    /// The number the row showed.
    @State private var deletedSetNumber: Int?
    @State private var deletedIntention: ILSetIntention = .unknown
    @State private var undoToken: UUID?
    @State private var isRestoringSet = false
    /// Counts the saves that completed the plan; each change scrolls to the finish card once.
    @State private var finishScrollRequest = 0
    /// The superset member to scroll to after a log; the token repeats a jump to the same card.
    @State private var supersetScrollRequest = IOSWorkoutCardScrollRequest(rowID: "", token: 0)
    /// The exercise added last from the picker: the list scrolls to its set entry once, and head
    /// and rail mark it as current until the plan's focus block moves on.
    @State private var addedFocusRowID: String?
    @State private var addFocusScrollRequest = IOSWorkoutCardScrollRequest(rowID: "", token: 0)
    /// Simple view: the exercise tapped open. It wins over the plan's focus until the plan moves
    /// on or the tapped block is done (`IOSWorkoutTappedBlock`).
    @State private var tappedRowID: String?
    @State private var logTapGuard = IOSWorkoutLogTapGuard()
    @State private var entryDrafts = IOSWorkoutEntryDrafts()
    /// Record markers of the logged sets by set id (`IOSWorkoutRecords.setBadges`).
    @State private var setBadges: [Int64: SessionSetBadge] = [:]
    /// "Übung ersetzen": the list for one slot, then possibly "Verlauf übernehmen?".
    @State private var replacementPicker: IOSWorkoutReplacementPickerRequest?
    @State private var pendingReplacement: IOSWorkoutPendingReplacement?
    @State private var historyQuestion: IOSWorkoutPendingReplacement?

    private var data: ILTrainingData? { store.data }

    private var activeSession: ILWorkoutSession? { data?.activeSession }

    /// "Trainingsansicht: Einfach": one open exercise with a table, see `IOSWorkoutSimpleCard`.
    private var usesSimpleLogging: Bool { settings.state.usesSimpleWorkoutLogging }

    var body: some View {
        screenContent
            .safeAreaInset(edge: .top) {
                VStack(spacing: 0) {
                    if let deletedSet, deletedSet.sessionId == activeSession?.id {
                        HStack {
                            if let deletedBlockNumber {
                                Text("Block \(deletedBlockNumber) gelöscht")
                            } else {
                                Text("Satz \(deletedSetNumber ?? deletedSet.setNumber) gelöscht")
                            }
                            Spacer()
                            Button("Rückgängig", action: undoDeleteSet)
                                .frame(minHeight: 44)
                                .disabled(store.isBusy || isRestoringSet)
                        }
                        .font(.geist(.callout))
                        .padding(.horizontal)
                        .background(.regularMaterial)
                        .accessibilityElement(children: .contain)
                    }
                }
            }
            .task(id: undoToken) {
                guard let token = undoToken else { return }
                do { try await Task.sleep(for: .seconds(8)) } catch { return }
                guard undoToken == token, !isRestoringSet else { return }
                deletedSet = nil
                undoToken = nil
            }
            .thrymScreenBackground(
                ember: theme.palette(for: colorScheme).background,
                emberNavigationBar: theme.palette(for: colorScheme).background
            )
            .navigationTitle(screenTitle)
            .navigationBarTitleDisplayMode(.inline)
            // A running Liquid Glass workout shows its own head instead of the bar.
            .toolbar(appearance == .liquidGlass && (activeSession != nil || !completedSession.isEmpty) ? .hidden : .automatic, for: .navigationBar)
            .sheet(isPresented: $showingExercisePicker) {
                exercisePickerSheet
            }
            .sheet(item: $editingContext) { context in
                setEditorSheet(context: context)
            }
            .sheet(isPresented: $showingNotes) {
                notesSheet
            }
            .sheet(item: $replacementPicker, onDismiss: askPendingReplacement) { request in
                replacementPickerSheet(request)
            }
            .alert(
                Text("Verlauf von \(historyQuestion?.exercise.displayName ?? "") übernehmen?"),
                isPresented: Binding(get: { historyQuestion != nil }, set: { if !$0 { historyQuestion = nil } }),
                presenting: historyQuestion
            ) { pending in
                Button("Ja, Werte übernehmen") {
                    replace(targetID: pending.targetID, exerciseID: pending.exercise.id, countsForHistory: true)
                }
                Button("Nein, getrennt halten") {
                    replace(targetID: pending.targetID, exerciseID: pending.exercise.id, countsForHistory: false)
                }
                Button("Abbrechen", role: .cancel) {}
            } message: { pending in
                Text("Du hast \(pending.exercise.displayName) schon trainiert. Soll dieses Training zum Verlauf dieser Übung zählen?")
            }
            .alert(item: errorAlertBinding) { alert in
                Alert(
                    title: Text("Training"),
                    message: Text(alert.message),
                    dismissButton: .default(Text("OK"))
                )
            }
            .sheet(isPresented: $showingFinishConfirmation) {
                if let session = activeSession, let data {
                    IOSWorkoutFinishSheet(rows: exerciseLayout(session: session, data: data).rows,
                        replacements: IOSWorkoutReplacement.finishChoices(session: session, data: data),
                        busy: isFinishing || store.isBusy, error: localErrorMessage,
                        onContinue: { showingFinishConfirmation = false }, onFinish: finishWorkout)
                        .interactiveDismissDisabled(isFinishing)
                }
            }
            .task(id: activeSession?.instanceKey) {
                await restorePresentationState()
            }
            .onChange(of: settings.state.deloadMode) { _, _ in reconcileRestTimerAfterTargetChange() }
            // Its rest watchers give the end-of-rest feedback only while this screen is there;
            // on other tabs the end notification shows instead.
            .onAppear { RestTimerNotificationDelegate.shared.setWorkoutScreenVisible(true, part: .screen) }
            .onDisappear { RestTimerNotificationDelegate.shared.setWorkoutScreenVisible(false, part: .screen) }
            .onChange(of: activeSession?.instanceKey) { _, _ in
                deletedSet = nil
                undoToken = nil
                addedFocusRowID = nil
                tappedRowID = nil
                entryDrafts.removeAll()
            }
            .onChange(of: usesSimpleLogging) { _, _ in entryDrafts.removeAll() }
            .onChange(of: store.exerciseDeletions) { _, _ in forgetDeletedExercises() }
    }

    /// Keeping the data branch separate from the sheet/lifecycle modifiers makes each
    /// expression small enough for Swift's result-builder type checker. This also keeps the
    /// active workout's identity stable when a sheet is presented.
    @ViewBuilder
    private var screenContent: some View {
        if let data {
            if data.activeSession == nil, let session = data.workoutSessions.first(where: { $0.instanceKey == completedSession && $0.endTime != nil }) {
                IOSWorkoutCompletionScreen(session: session, rows: exerciseLayout(session: session, data: data).rows, unitSystem: settings.state.unitSystem,
                    tapGuard: logTapGuard, onClose: closeCompletion)
            } else if let session = data.activeSession {
                activeWorkout(session: session, data: data)
            } else {
                let overview = store.planOverview
                IOSWorkoutStartView(
                    plans: overview.freePlans,
                    metaPlans: overview.metaPlans.filter { !$0.workouts.isEmpty },
                    onStartFree: startFreeWorkout,
                    onStartPlan: { plan in start { await store.requestWorkoutStart(name: plan.name, planId: plan.id) } },
                    onStartWorkout: { workout, metaPlan in start { await store.requestWorkoutStart(workout, of: metaPlan) } },
                    onCreatePlan: { store.selectedTab = 3 }
                )
            }
        } else {
            unavailableView
        }
    }

    /// Exercises of the five latest finished workouts, newest first, for the picker's top section.
    private var recentExerciseIDs: [Int64] {
        guard let data else { return [] }
        var ids: [Int64] = []
        let sessions = data.workoutSessions
            .filter { $0.endTime != nil }
            .sorted { $0.startTime == $1.startTime ? $0.id > $1.id : $0.startTime > $1.startTime }
            .prefix(5)
        for session in sessions {
            for set in data.sets(for: session) where !ids.contains(set.exerciseId) { ids.append(set.exerciseId) }
        }
        return Array(ids.prefix(8))
    }

    private var exercisePickerSheet: some View {
        IOSWorkoutExercisePicker(
            exercises: data?.visibleExercises.sortedByDisplayName() ?? [],
            // A current replacement is logged at its slot, not a second time as an added exercise.
            excludedIDs: Set(adHocExerciseIDs).union(activeSession.flatMap { session in data?.replacementIDs(of: session.id) } ?? []),
            recentIDs: recentExerciseIDs,
            allowCreateCustom: true,
            onSelect: { addAdHocExercises([$0]) },
            onSelectAll: addAdHocExercises
        )
    }

    /// The exercises that can replace the slot: same kind, not the planned one and none that
    /// replaces a slot of this workout already. The plan's alternatives come first.
    @ViewBuilder
    private func replacementPickerSheet(_ request: IOSWorkoutReplacementPickerRequest) -> some View {
        if let session = activeSession, let data,
           let target = data.workoutPlanTargets.first(where: { $0.id == request.targetID }),
           let original = data.exercises.first(where: { $0.id == target.exerciseId }) {
            let blocked = data.replacementIDs(of: session.id)
            let byID = Dictionary(uniqueKeysWithValues: data.exercises.map { ($0.id, $0) })
            IOSWorkoutExercisePicker(
                exercises: data.visibleExercises
                    .filter { $0.isCardio == original.isCardio && $0.id != original.id && !blocked.contains($0.id) }
                    .sortedByDisplayName(),
                excludedIDs: [],
                recentIDs: recentExerciseIDs,
                allowCreateCustom: true,
                singleSelection: true,
                pinnedIDs: IOSWorkoutReplacement.alternativeChips(
                    target: target, original: original, exercisesByID: byID,
                    blocked: blocked, sessionActive: true
                ).filter { !$0.isOriginal }.map(\.exercise.id),
                allowsCardioCreation: original.isCardio,
                newExerciseTemplate: original,
                onSelect: { pickReplacement($0, targetID: request.targetID) }
            )
        }
    }

    @ViewBuilder
    private func setEditorSheet(context: IOSWorkoutSetEditorContext) -> some View {
        if context.row.isCardio {
            cardioEditorSheet(context: context)
        } else {
            IOSWorkoutSetEditor(context: context, onSave: saveSet, onDelete: deleteSet)
        }
    }

    private func cardioEditorSheet(context: IOSWorkoutSetEditorContext) -> some View {
        let row = context.row
        let stored = context.existingSet
        let prefill = row.cardioPrefill
        return IOSCardioSetEditor(
            context: IOSCardioSetEditorContext(
                exercise: row.exercise,
                stored: stored,
                prefill: prefill.draft,
                distanceHint: stored == nil ? prefill.distanceHint : nil,
                unitSystem: settings.state.unitSystem,
                showsRPE: stored?.rpe != nil || asksForCardioRPE
            ),
            onSave: { block, rpe in
                var set = stored ?? row.cardioSet(
                    block, rpe: rpe, sessionID: context.sessionID,
                    completedAt: Int64(Date().timeIntervalSince1970 * 1_000)
                )
                set.cardio = block
                set.rpe = rpe
                return await saveSet(set, intention: context.intention)
            },
            onDelete: stored.map { set in { deleteSet(set) } }
        )
    }

    /// The simple view never asks for the effort.
    private var asksForCardioRPE: Bool { !usesSimpleLogging && settings.state.intensitySystem.uppercased() != "OFF" }

    @ViewBuilder
    private var notesSheet: some View {
        if let session = activeSession {
            IOSWorkoutNotesSheet(initialNotes: session.notes, onSave: saveNotes)
        }
    }

    private var errorAlertBinding: Binding<IOSWorkoutAlert?> {
        Binding(
            get: { localErrorMessage.map(IOSWorkoutAlert.init(message:)) },
            set: { _ in localErrorMessage = nil }
        )
    }

    private func restorePresentationState() async {
        guard let activeSession else {
            adHocExerciseIDs = []
            // Unreadable data says nothing about the workout: its added exercises stay stored.
            if data != nil { IOSWorkoutAddedExercisePersistence.clear() }
            restTimers = [:]
            restoredTimersSession = nil
            IOSWorkoutRestTimerPersistence.clear()
            // The completion screen keeps the order of the workout it shows.
            if !completedSession.isEmpty,
               let completed = data?.workoutSessions.first(where: { $0.instanceKey == completedSession && $0.endTime != nil }) {
                exerciseOrder = IOSWorkoutExerciseOrderPersistence.load(for: completed)
            } else {
                exerciseOrder = nil
                IOSWorkoutExerciseOrderPersistence.clear()
            }
            return
        }

        // A new workout ends the completion screen of the previous one. Loading the new
        // workout's order removes the stored order of that screen, so it must not come back,
        // for example after the new workout is discarded.
        if !completedSession.isEmpty, completedSession != activeSession.instanceKey {
            completedSession = ""
        }
        adHocExerciseIDs = IOSWorkoutAddedExercisePersistence.load(for: activeSession)
        exerciseOrder = IOSWorkoutExerciseOrderPersistence.load(for: activeSession)
        if let data {
            restoreRestTimers(for: activeSession, data: data)
        } else {
            restTimers = [:]
            IOSWorkoutRestTimerPersistence.clear()
        }
        restoredTimersSession = activeSession.instanceKey
    }

    private var unavailableView: some View {
        ContentUnavailableView {
            Label("Trainingsdaten nicht verfügbar", systemImage: "externaldrive.badge.questionmark")
        } description: {
            Text(store.errorMessage ?? String(localized: "Die lokale Trainingsdatei konnte nicht geladen werden."))
        }
        .padding()
    }

    /// The discard confirmation, attached to the control that asks for it: the system anchors
    /// the dialog to this view, so on the whole screen it pointed at the middle of the list.
    private func discardConfirmation(_ anchor: some View) -> some View {
        anchor.confirmationDialog(
            "Training verwerfen?",
            isPresented: $showingCancelConfirmation,
            titleVisibility: .visible
        ) {
            Button("Training verwerfen", role: .destructive) { cancelWorkout() }
            Button("Weiter trainieren", role: .cancel) { }
        } message: {
            Text("Die laufende Session und ihre Sätze werden verworfen.")
        }
    }

    private var screenTitle: String {
        guard let activeSession else { return String(localized: "Training") }
        return activeSession.name.isEmpty ? String(localized: "Training") : activeSession.name
    }

    @ViewBuilder
    private func activeWorkout(session: ILWorkoutSession, data: ILTrainingData) -> some View {
        let layout = exerciseLayout(session: session, data: data)
        let rows = layout.rows
        // Read here, in the body, so a new set of markers redraws the list.
        let badges = setBadges
        let liquidGlass = appearance == .liquidGlass
        let allPlannedSetsDone = rows.allPlannedSetsDone
        let openGroupID = usesSimpleLogging ? simpleOpenGroupID(layout: layout, session: session, data: data) : nil
        ScrollViewReader { proxy in
        ScrollView {
            // Not lazy: with a ticking rest timer at the top, a LazyVStack re-estimated its
            // height forever after scrolling to a tall set entry (iPhone SE, 100 % CPU, frozen
            // UI). A workout has few cards, so laying them all out costs little.
            VStack(alignment: .leading, spacing: 16) {
                Group {
                    if liquidGlass {
                        discardConfirmation(glassWorkoutHeader(session: session, layout: layout, proxy: proxy))
                    } else if usesSimpleLogging {
                        discardConfirmation(simpleWorkoutHeader(session: session, rows: rows))
                    } else {
                        workoutHeader(session: session)
                    }
                }
                .id(Self.headID)
                .modifier(IOSWorkoutHeadTimeVisibilityFallback(isHidden: $headTimeHidden))

                // Liquid Glass shows the timers in the dock and pause screen instead.
                if !liquidGlass {
                    restTimersView(layout: layout)
                }

                if let message = store.errorMessage ?? localErrorMessage {
                    Label(message, systemImage: "exclamationmark.triangle.fill")
                        .font(.geist(.footnote))
                        .foregroundStyle(.red)
                        .padding(.horizontal)
                }

                if rows.isEmpty {
                    ContentUnavailableView {
                        Label("Noch keine Übung", systemImage: "figure.strengthtraining.traditional")
                    } description: {
                        Text("Füge eine Übung hinzu, um den ersten Satz zu loggen.")
                    } actions: {
                        Button("Übung hinzufügen") { showingExercisePicker = true }
                            .buttonStyle(.borderedProminent).thrymButtonText()
                    }
                    .padding(.vertical, 30)
                } else {
                    ForEach(layout.groups) { group in
                        Group {
                            if usesSimpleLogging, group.id != openGroupID {
                                IOSWorkoutCollapsedBlock(rows: group.rows) { openBlock(group) }
                                    .padding(.horizontal)
                            } else {
                                exerciseRenderGroup(group, layout: layout, sessionID: session.id, setBadges: badges)
                            }
                        }
                        .id(group.id)
                    }
                }

                // The empty state already offers the one way to add the first exercise.
                if !rows.isEmpty {
                    Button {
                        showingExercisePicker = true
                    } label: {
                        Label("Übung hinzufügen", systemImage: "plus.circle.fill")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .padding(.horizontal)
                    .padding(.bottom, allPlannedSetsDone ? 8 : 24)
                    .accessibilityHint("Öffnet die Suche nach einer weiteren Übung")
                }

                if allPlannedSetsDone {
                    IOSWorkoutFinishCard(plannedSetCount: rows.plannedSetCount) {
                        showingFinishConfirmation = true
                    }
                    .padding(.horizontal)
                    .padding(.bottom, 24)
                    .id("workout-finish")
                }
            }
            .padding(.top, 8)
        }
        .environment(\.workoutScrollProxy, proxy)
        .scrollDismissesKeyboard(.interactively)
        .modifier(IOSWorkoutHeadTimeVisibility(isHidden: $headTimeHidden))
        .overlay(alignment: .top) {
            if headTimeHidden {
                IOSWorkoutElapsedBubble(startDate: session.startDate) {
                    withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy) {
                        proxy.scrollTo(Self.headID, anchor: .top)
                    }
                }
                .padding(.top, 6)
                .transition(
                    reduceMotion || theme.reducedMotion
                        ? .identity
                        : .opacity.combined(with: .scale(scale: 0.9, anchor: .top))
                )
            }
        }
        .animation(reduceMotion || theme.reducedMotion ? nil : .snappy, value: headTimeHidden)
        .safeAreaInset(edge: .bottom) {
            // Liquid Glass moves "Beenden" and "Verwerfen" into the head and shows
            // every running rest as a dock row instead.
            if liquidGlass {
                glassRestDock(rows: rows)
            } else {
            HStack(spacing: 12) {
                // The simple view has "Verwerfen" in the head's menu.
                if !usesSimpleLogging {
                    discardConfirmation(Button {
                        showingCancelConfirmation = true
                    } label: {
                        Label("Verwerfen", systemImage: "trash")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .tint(.red))
                }

                let finishButton = Button {
                    showingFinishConfirmation = true
                } label: {
                    Label("Beenden", systemImage: "checkmark.circle.fill")
                        .frame(maxWidth: .infinity)
                }
                // While the finish card shows, it is the one prominent finish action.
                if allPlannedSetsDone {
                    finishButton.buttonStyle(.bordered)
                } else {
                    finishButton.buttonStyle(.borderedProminent).thrymButtonText()
                }
            }
            .padding(.horizontal)
            .padding(.vertical, 10)
            .background(.thinMaterial)
            }
        }
        .onChange(of: supersetScrollRequest) { _, request in
            // The next member's set entry comes up from below, its bottom edge just above the
            // dock or bar, so the card's head stays visible above it where it fits. The logged
            // card first lays out its new set row for one turn.
            Task { @MainActor in
                await Task.yield()
                withAnimation(reduceMotion || theme.reducedMotion ? nil : IOSWorkoutCardScrollRequest.supersetAnimation) {
                    proxy.scrollTo(IOSWorkoutCardScrollRequest.entryID(request.rowID), anchor: .bottom)
                }
            }
        }
        .onChange(of: addFocusScrollRequest) { _, request in
            // The added card first lays out for one turn; then its set entry comes up from
            // below like the superset jump, with the card's head above it where it fits.
            Task { @MainActor in
                await Task.yield()
                withAnimation(reduceMotion || theme.reducedMotion ? nil : IOSWorkoutCardScrollRequest.supersetAnimation) {
                    proxy.scrollTo(IOSWorkoutCardScrollRequest.entryID(request.rowID), anchor: .bottom)
                }
            }
        }
        .onChange(of: layout.planFocusGroupID) { previous, _ in
            // The plan moved on: the exercise added earlier is no longer the current one. A move
            // that puts another open block first leaves it, as on Android.
            guard let previous, !layout.hasOpenPlannedSets(groupID: previous) else { return }
            addedFocusRowID = nil
            tappedRowID = nil
        }
        .modifier(IOSWorkoutOpenBlockTracking(
            tappedBlock: layout.tappedBlock(rowID: tappedRowID),
            openGroupID: openGroupID,
            // An added exercise has its own jump to its set entry.
            scrolls: addedFocusRowID == nil || layout.groupID(containing: addedFocusRowID) != openGroupID,
            onTappedBlockFinished: { tappedRowID = nil },
            onScroll: { groupID in
                withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy) { proxy.scrollTo(groupID) }
            }
        ))
        .onChange(of: finishScrollRequest) { _, _ in
            // The card is the last item of the lazy stack: let it appear for one turn, then
            // scroll it above the dock or bar.
            Task { @MainActor in
                await Task.yield()
                withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy) {
                    proxy.scrollTo("workout-finish", anchor: .bottom)
                }
            }
        }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { viewportHeight = $0 }
        // The record markers follow the logged sets, not every tick of a rest timer.
        .task(id: setBadgeKey(session: session, rows: rows)) {
            updateSetBadges(sessionID: session.id, rows: rows)
        }
        .fullScreenCover(item: pausePresentation) { presented in
            // While the cover slides away after its timer ended, it keeps the last value.
            let timer = restTimers[presented.id] ?? presented.timer
            let row = rows.first { $0.id == timer.rowKey }
            let planned = rows.plannedSetCount
            let open = rows.reduce(0) { $0 + ($1.remainingPlannedSets ?? 0) }
            let logged = rows.reduce(0) { $0 + $1.sessionSets.count }
            IOSWorkoutGlassPauseScreen(
                timer: timer,
                exerciseName: row?.listTitle ?? String(localized: "Übung"),
                nextSetNumber: (usesSimpleLogging ? row?.activeTableNumber : nil) ?? row?.nextSetNumber ?? 1,
                progressText: planned > 0 ? String(localized: "\(planned - open) / \(planned) Sätze") : ilSetCountText(logged),
                onMinus: { adjustRestTimer(rowKey: timer.rowKey, by: -15) },
                onPlus: { adjustRestTimer(rowKey: timer.rowKey, by: 30) },
                onSkip: {
                    pauseRowKey = nil
                    dismissRestTimer(rowKey: timer.rowKey)
                },
                onClose: { pauseRowKey = nil }
            ) {
                EmptyView()
            }
            .background { restCompletionWatchers }
            // The cover hides the screen beneath, which reports itself gone: the cover counts
            // as the workout screen, so its end of rest gives no banner on top of the haptics.
            .onAppear { RestTimerNotificationDelegate.shared.setWorkoutScreenVisible(true, part: .pauseCover) }
            .onDisappear { RestTimerNotificationDelegate.shared.setWorkoutScreenVisible(false, part: .pauseCover) }
        }
        .onChange(of: Set(restTimers.keys)) { _, keys in
            // The shown rest ended: close instead of moving on to another exercise.
            if let pauseRowKey, !keys.contains(pauseRowKey) {
                self.pauseRowKey = nil
            }
        }
        // The rest on the lock screen and in the Dynamic Island follows every timer change.
        .onChange(of: lockScreenSignature(rows: rows), initial: true) { _, _ in
            syncLockScreen(session: session, rows: rows)
        }
    }

    /// The rest dock: a row per countdown and one for the newest count-up timer
    /// (`IOSWorkoutRestDock.dockTimers`). The completion watchers sit here because
    /// the inset, unlike the lazy list, stays alive while the athlete scrolls.
    @ViewBuilder
    private func glassRestDock(rows: [IOSWorkoutExerciseRow]) -> some View {
        if !restTimers.isEmpty {
            IOSWorkoutGlassRestDockStack(
                entries: IOSWorkoutRestDock.dockTimers(restTimers.values).map { timer in
                    IOSWorkoutGlassRestDockStack.Entry(
                        timer: timer,
                        exerciseName: rows.first { $0.id == timer.rowKey }?.listTitle ?? String(localized: "Pause")
                    )
                },
                maxHeight: IOSWorkoutGlassRestDockStack.maxHeight(viewportHeight: viewportHeight),
                onOpen: { pauseRowKey = $0.rowKey },
                onSkip: { dismissRestTimer(rowKey: $0.rowKey) }
            )
            .background { restCompletionWatchers }
        }
    }

    /// End-of-rest watchers for every timer. The pause screen repeats them so a rest
    /// also ends on time while the cover hides the dock; `completeRestTimer` keeps
    /// the second report from counting.
    private var restCompletionWatchers: some View {
        ForEach(orderedRestTimers) { timer in
            IOSWorkoutRestCompletionWatcher(timer: timer) { completeRestTimer(timer) }
        }
    }

    private var pausePresentation: Binding<IOSWorkoutPausePresentation?> {
        Binding(
            get: { pauseRowKey.flatMap { restTimers[$0] }.map(IOSWorkoutPausePresentation.init(timer:)) },
            set: { pauseRowKey = $0?.id }
        )
    }

    /// Liquid Glass head: position, time, progress and the exercise rail. A tap on
    /// the rail scrolls to that exercise.
    private func glassWorkoutHeader(
        session: ILWorkoutSession,
        layout: IOSWorkoutExerciseLayout,
        proxy: ScrollViewProxy
    ) -> some View {
        let rows = layout.rows
        let groups = layout.groups
        let currentIndex = layout.currentGroupIndex(addedFocusRowID: addedFocusRowID)
        let name = session.name.isEmpty ? String(localized: "Freies Training") : session.name
        let planned = rows.plannedSetCount
        let open = rows.reduce(0) { $0 + ($1.remainingPlannedSets ?? 0) }
        let logged = rows.reduce(0) { $0 + $1.sessionSets.count }
        // A's sets before a swap count toward the workout like every other set.
        let volume = rows.flatMap(\.sessionSets).workVolumeKg
        let summaryRows = rows.forSummary
        let cardio = IOSCardioSummary(
            sets: summaryRows.flatMap(\.sets), exercises: summaryRows.map(\.exercise), unitSystem: settings.state.unitSystem
        )
        // Cardio moves no weight: "0 kg" would say nothing.
        let isOnlyCardio = cardio?.isOnlyCardio ?? (!summaryRows.isEmpty && summaryRows.allSatisfy(\.isCardio))
        let load = isOnlyCardio
            ? cardio?.namedLine.text
            : ilVolumeText(volume.rounded(), unitSystem: settings.state.unitSystem)
        let progress = planned > 0 ? String(localized: "\(planned - open) / \(planned) Sätze") : ilSetCountText(logged)
        // The simple view shows no volume and no rail.
        let simple = usesSimpleLogging
        let label = simple ? nil : currentIndex.map { String(localized: "\(name) · Übung \($0 + 1) von \(groups.count)") }
        return VStack(alignment: .leading, spacing: 12) {
            IOSWorkoutGlassHeader(
                label: label ?? name,
                startDate: session.startDate,
                progressText: simple ? progress : [progress, load].compactMap { $0 }.joined(separator: " · "),
                hasNotes: !session.notes.isEmpty,
                onNotes: { showingNotes = true },
                onDiscard: { showingCancelConfirmation = true },
                onFinish: { showingFinishConfirmation = true }
            )
            if !simple, !groups.isEmpty {
                IOSWorkoutGlassRail(
                    items: groups.enumerated().map { index, group in
                        let done = group.rows.allSatisfy { $0.target != nil && $0.isComplete }
                        return IOSWorkoutRailItem(
                            id: group.id,
                            name: group.rows.map(\.listTitle).joined(separator: " + "),
                            status: index == currentIndex ? .current : (done ? .done : .upcoming)
                        )
                    },
                    onSelect: { item in
                        withAnimation { proxy.scrollTo(item.id, anchor: .top) }
                    }
                )
            }
        }
        .padding(.top, 4)
    }

    @ViewBuilder
    private func restTimersView(layout: IOSWorkoutExerciseLayout) -> some View {
        if !restTimers.isEmpty {
            VStack(spacing: 8) {
                ForEach(orderedRestTimers) { timer in
                    restTimerView(timer, rows: layout.rows, groups: layout.groups)
                }
            }
            .padding(.horizontal)
        }
    }

    @ViewBuilder
    private func exerciseRenderGroup(
        _ group: IOSWorkoutExerciseRenderGroup,
        layout: IOSWorkoutExerciseLayout,
        sessionID: Int64,
        setBadges: [Int64: SessionSetBadge]
    ) -> some View {
        // Moving needs a neighbour; a workout with a single block shows no arrows.
        let movable = layout.groups.count > 1
        let canMoveUp = layout.canMove(groupID: group.id, direction: .up)
        let canMoveDown = layout.canMove(groupID: group.id, direction: .down)
        // Any member moves the whole block.
        let blockRowID = group.rows.first?.id ?? group.id
        VStack(alignment: .leading, spacing: 8) {
            if let groupID = group.supersetGroupID {
                IOSWorkoutSupersetHeader(
                    groupID: groupID,
                    exerciseCount: group.rows.count,
                    exerciseNames: group.rows.map { $0.exercise.displayName }.joined(separator: " • "),
                    canMoveUp: canMoveUp,
                    canMoveDown: canMoveDown,
                    onMoveUp: movable ? { moveExercise(rowID: blockRowID, direction: .up) } : nil,
                    onMoveDown: movable ? { moveExercise(rowID: blockRowID, direction: .down) } : nil
                )
                .padding(.horizontal)
            }

            ForEach(Array(group.rows.enumerated()), id: \.element.id) { index, row in
                // Superset members move with their header, so only single cards get arrows.
                let single = movable && group.supersetGroupID == nil
                Group {
                    if row.isCardio {
                        IOSWorkoutCardioCard(
                            row: row,
                            unitSystem: settings.state.unitSystem,
                            sessionID: sessionID,
                            isSimple: usesSimpleLogging,
                            showsOriginBadge: activeSession?.planId != nil,
                            showsRPE: asksForCardioRPE,
                            tapGuard: logTapGuard,
                            drafts: entryDrafts,
                            onAddBlock: { presentNewSet(for: row, sessionID: sessionID, defaultSetType: .normal) },
                            onEditSet: { presentEditSet($0, row: row, sessionID: sessionID) },
                            onDeleteSet: deleteSet,
                            onSaveSet: saveSet,
                            canMoveUp: canMoveUp,
                            canMoveDown: canMoveDown,
                            onMoveUp: single ? { moveExercise(rowID: row.id, direction: .up) } : nil,
                            onMoveDown: single ? { moveExercise(rowID: row.id, direction: .down) } : nil,
                            onReplace: replaceAction(for: row),
                            onSelectChip: chipAction(for: row)
                        )
                    } else if usesSimpleLogging {
                        IOSWorkoutSimpleCard(
                            row: row,
                            unitSystem: settings.state.unitSystem,
                            intensitySystem: settings.state.intensitySystem,
                            sessionID: sessionID,
                            setBadges: setBadges,
                            tapGuard: logTapGuard,
                            drafts: entryDrafts,
                            onAddSet: { presentNewSet(for: row, sessionID: sessionID, defaultSetType: $0) },
                            onEditSet: { presentEditSet($0, row: row, sessionID: sessionID) },
                            onDeleteSet: deleteSet,
                            onSaveSet: saveSet,
                            canMoveUp: canMoveUp,
                            canMoveDown: canMoveDown,
                            onMoveUp: single ? { moveExercise(rowID: row.id, direction: .up) } : nil,
                            onMoveDown: single ? { moveExercise(rowID: row.id, direction: .down) } : nil,
                            onReplace: replaceAction(for: row),
                            onSelectChip: chipAction(for: row)
                        )
                    } else {
                        IOSWorkoutExerciseCard(
                            row: row,
                            unitSystem: settings.state.unitSystem,
                            intensitySystem: settings.state.intensitySystem,
                            onAddSet: { presentNewSet(for: row, sessionID: sessionID) },
                            onApplyCoachWeight: { weightKg in
                                presentNewSet(
                                    for: row,
                                    sessionID: sessionID,
                                    suggestedWeightKg: weightKg,
                                    defaultSetType: .normal
                                )
                            },
                            onEditSet: { set in presentEditSet(set, row: row, sessionID: sessionID) },
                            onDeleteSet: deleteSet,
                            sessionID: sessionID,
                            onSaveSet: saveSet,
                            setBadges: setBadges,
                            showsOriginBadge: activeSession?.planId != nil,
                            canMoveUp: canMoveUp,
                            canMoveDown: canMoveDown,
                            onMoveUp: single ? { moveExercise(rowID: row.id, direction: .up) } : nil,
                            onMoveDown: single ? { moveExercise(rowID: row.id, direction: .down) } : nil,
                            onReplace: replaceAction(for: row),
                            onSelectChip: chipAction(for: row)
                        )
                    }
                }
                .padding(.horizontal)
                .modifier(IOSWorkoutSupersetStripe(
                    tint: IOSWorkoutSupersetTint.color(for: group.supersetGroupID, index: index)
                ))
                .id(IOSWorkoutCardScrollRequest.cardID(row.id))
            }
        }
    }

    /// "Übung ersetzen" for a plan slot of the running plan workout; nil for everything else.
    private func replaceAction(for row: IOSWorkoutExerciseRow) -> (() -> Void)? {
        guard let targetID = row.target?.id, let session = activeSession, session.planId != nil, session.endTime == nil else { return nil }
        // Opens also while a set is being saved: the swap itself waits for that write.
        return { replacementPicker = IOSWorkoutReplacementPickerRequest(targetID: targetID) }
    }

    /// A chip swaps at once and never asks: back to the planned exercise, or to the alternative
    /// with its history.
    private func chipAction(for row: IOSWorkoutExerciseRow) -> ((IOSWorkoutAlternativeChip) -> Void)? {
        guard let targetID = row.target?.id, !row.alternativeChips.isEmpty else { return nil }
        return { chip in
            guard logTapGuard.accept() else { return }
            replace(targetID: targetID, exerciseID: chip.isOriginal ? nil : chip.exercise.id, countsForHistory: chip.isOriginal ? nil : true)
        }
    }

    /// Picked from the list: asks "Verlauf übernehmen?" once the list closed, if needed.
    private func pickReplacement(_ exercise: ILExercise, targetID: Int64) {
        guard let session = activeSession, let data,
              let target = data.workoutPlanTargets.first(where: { $0.id == targetID }),
              let original = data.exercises.first(where: { $0.id == target.exerciseId }) else { return }
        // A new exercise from "Eigene Übung anlegen" may be of the other kind.
        guard exercise.isCardio == original.isCardio, exercise.id != original.id else {
            localErrorMessage = String(localized: "Die Übung konnte nicht ersetzt werden.")
            return
        }
        if IOSWorkoutReplacement.asksHistoryQuestion(exercise: exercise, session: session, data: data) {
            pendingReplacement = IOSWorkoutPendingReplacement(targetID: targetID, exercise: exercise)
        } else {
            replace(targetID: targetID, exerciseID: exercise.id, countsForHistory: true)
        }
    }

    private func askPendingReplacement() {
        historyQuestion = pendingReplacement
        pendingReplacement = nil
    }

    /// Swaps the exercise of slot `targetID`; nil goes back to the planned one. An added card of
    /// the new exercise moves into the slot. The slot's rest timer stays. A write still running
    /// is waited for (`IOSTrainingStore.replaceExercise`), never dropped.
    private func replace(targetID: Int64, exerciseID: Int64?, countsForHistory: Bool?) {
        guard let session = activeSession else { return }
        Task {
            let success = await store.replaceExercise(
                sessionID: session.id, targetID: targetID, exerciseID: exerciseID, countsForHistory: countsForHistory
            )
            guard success else {
                localErrorMessage = store.errorMessage ?? String(localized: "Die Übung konnte nicht ersetzt werden.")
                return
            }
            store.errorMessage = nil
            // The chips have just changed places under the finger.
            logTapGuard.block()
            if let exerciseID {
                if adHocExerciseIDs.contains(exerciseID) {
                    adHocExerciseIDs.removeAll { $0 == exerciseID }
                    IOSWorkoutAddedExercisePersistence.save(adHocExerciseIDs, for: session)
                }
                forgetAddedCard(exerciseID: exerciseID, session: session)
            }
            let rowID = "target-\(targetID)"
            entryDrafts.remove(rowID: rowID, sessionID: session.id)
            if usesSimpleLogging { markOpen(rowID: rowID) }
            if let data = store.data,
               let row = exerciseRows(session: session, data: data).first(where: { $0.id == rowID }) {
                announce([row.spokenTitle])
            }
        }
    }

    /// Drops the place in the order, the rest and the typed values of an added exercise that has no card of its own any more.
    private func forgetAddedCard(exerciseID: Int64, session: ILWorkoutSession) {
        let addedKey = "adhoc-\(exerciseID)"
        if var order = exerciseOrder, order.contains(addedKey) {
            order.removeAll { $0 == addedKey }
            exerciseOrder = order
            IOSWorkoutExerciseOrderPersistence.save(order, for: session)
        }
        dismissRestTimer(rowKey: addedKey)
        // The id of a deleted exercise is given out again.
        entryDrafts.remove(rowID: addedKey, sessionID: session.id)
    }

    /// `IOSTrainingStore.deleteExercise` took the exercise out of the stored list already.
    private func forgetDeletedExercises() {
        guard let session = activeSession else { return }
        let before = adHocExerciseIDs
        adHocExerciseIDs = IOSWorkoutAddedExercisePersistence.load(for: session)
        for exerciseID in before where !adHocExerciseIDs.contains(exerciseID) {
            forgetAddedCard(exerciseID: exerciseID, session: session)
        }
    }

    private func setBadgeKey(session: ILWorkoutSession, rows: [IOSWorkoutExerciseRow]) -> String {
        let sets = rows.flatMap(\.sets).map { "\($0.id):\($0.weightKg):\($0.reps):\(resolvedIOSWorkoutSetType($0).rawValue)" }
        return "\(session.id)|\(settings.state.unitSystem)|\(sets.joined(separator: ","))"
    }

    private func updateSetBadges(sessionID: Int64, rows: [IOSWorkoutExerciseRow]) {
        guard let data = store.data else {
            setBadges = [:]
            return
        }
        setBadges = IOSWorkoutRecords.setBadges(
            sessionID: sessionID,
            exercises: rows.filter { !$0.sets.isEmpty }.map(\.exercise),
            data: data,
            unitSystem: settings.state.unitSystem
        )
    }

    /// Simple view: the open block, see `IOSWorkoutExerciseLayout.openGroupID`.
    private func simpleOpenGroupID(layout: IOSWorkoutExerciseLayout, session: ILWorkoutSession, data: ILTrainingData) -> String? {
        let added = IOSWorkoutExerciseLayout.adHocExerciseIDs(
            added: adHocExerciseIDs, sets: data.sets(for: session), replacing: data.replacementIDs(of: session.id)
        )
        return layout.openGroupID(
            tappedRowID: tappedRowID,
            addedFocusRowID: addedFocusRowID,
            lastAddedRowID: added.last.map { "adhoc-\($0)" }
        )
    }

    private func openBlock(_ group: IOSWorkoutExerciseRenderGroup) {
        // The second tap of a double tap on the check may land on a line that moved up.
        guard logTapGuard.isOpen() else { return }
        withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy) {
            markOpen(rowID: group.rows.first?.id)
        }
    }

    /// The marked block replaces an exercise added earlier: once it is done, the plan decides.
    private func markOpen(rowID: String?) {
        tappedRowID = rowID
        addedFocusRowID = nil
    }

    /// Ember head of the simple view: name, set progress, time and the menu Liquid Glass has too.
    private func simpleWorkoutHeader(session: ILWorkoutSession, rows: [IOSWorkoutExerciseRow]) -> some View {
        let planned = rows.plannedSetCount
        let open = rows.reduce(0) { $0 + ($1.remainingPlannedSets ?? 0) }
        let logged = rows.reduce(0) { $0 + $1.sessionSets.count }
        return HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text(session.name.isEmpty ? String(localized: "Freies Training") : session.name)
                    .font(.geist(.title2, weight: .bold))
                Text(planned > 0 ? String(localized: "\(planned - open) / \(planned) Sätze") : ilSetCountText(logged))
                    .font(.geist(.subheadline).monospacedDigit())
                    .thrymSecondaryText()
            }
            Spacer(minLength: 8)
            IOSWorkoutElapsedView(startDate: session.startDate)
            Menu {
                Button(session.notes.isEmpty ? String(localized: "Notiz") : String(localized: "Notiz bearbeiten"), systemImage: "note.text") {
                    showingNotes = true
                }
                Button("Training verwerfen", systemImage: "trash", role: .destructive) { showingCancelConfirmation = true }
            } label: {
                Image(systemName: "ellipsis.circle")
                    .font(.title3)
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Weitere Aktionen")
        }
        .padding(.horizontal)
    }

    private func workoutHeader(session: ILWorkoutSession) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(session.name.isEmpty ? String(localized: "Freies Training") : session.name)
                        .font(.geist(.title2, weight: .bold))
                    Text(session.planId == nil ? String(localized: "Freie Session") : String(localized: "Plan-Session"))
                        .font(.geist(.subheadline))
                        .thrymSecondaryText()
                }
                Spacer()
                IOSWorkoutElapsedView(startDate: session.startDate)
            }

            HStack(spacing: 10) {
                Label("Seit \(session.startDate.formatted(date: .omitted, time: .shortened))", systemImage: "clock")
                    .font(.geist(.caption))
                    .thrymSecondaryText()

                Spacer()

                Button {
                    showingNotes = true
                } label: {
                    Label(session.notes.isEmpty ? String(localized: "Notiz") : String(localized: "Notiz bearbeiten"), systemImage: "note.text")
                }
                .buttonStyle(.bordered)
                .controlSize(.small)
            }
            .accessibilityElement(children: .contain)
        }
        .padding(.horizontal)
    }

    private func exerciseRows(session: ILWorkoutSession, data: ILTrainingData) -> [IOSWorkoutExerciseRow] {
        Self.exerciseRows(
            session: session,
            data: data,
            addedAdHocIDs: adHocExerciseIDs,
            deloadMode: settings.state.deloadMode,
            sharesHistory: settings.state.shareWeightHistoryAcrossContexts,
            unitSystem: settings.state.unitSystem,
            intensitySystem: settings.state.intensitySystem
        )
    }

    /// The cards of `session`: its plan slots in plan order, then the added exercises. A replaced
    /// slot shows its replacement with the slots still open (`IOSWorkoutReplacement`).
    static func exerciseRows(
        session: ILWorkoutSession,
        data: ILTrainingData,
        addedAdHocIDs: [Int64],
        deloadMode configuredDeloadMode: String,
        sharesHistory: Bool,
        unitSystem: String,
        intensitySystem: String
    ) -> [IOSWorkoutExerciseRow] {
        // A plan snapshot remains renderable even if its catalog exercise was archived after
        // the session started. The picker still uses `visibleExercises` above, but active rows
        // resolve against the complete catalog to preserve historical identity.
        let exerciseByID = Dictionary(uniqueKeysWithValues: data.exercises.map { ($0.id, $0) })
        let sessionSets = data.sets(for: session)
        let targets = data.workoutPlanTargets
            .filter { $0.sessionId == session.id }
            .sorted { lhs, rhs in
                lhs.orderIndex == rhs.orderIndex ? lhs.id < rhs.id : lhs.orderIndex < rhs.orderIndex
            }
        let replacements = targets.compactMap(\.replacementExerciseId)
        let isActive = session.endTime == nil
        // A replaced slot is not a part of its planned exercise any more.
        let parts = IOSWorkoutCardPart.parts(of: targets.filter { $0.replacementExerciseId == nil })
        let deloadMode = isActive ? configuredDeloadMode : "NONE"
        func bySetNumber(_ lhs: ILWorkoutSet, _ rhs: ILWorkoutSet) -> Bool {
            lhs.setNumber == rhs.setNumber ? lhs.id < rhs.id : lhs.setNumber < rhs.setNumber
        }
        var rows: [IOSWorkoutExerciseRow] = []
        for target in targets {
            guard let exercise = exerciseByID[target.exerciseId] else { continue }
            let previousSets = previousExerciseSets(
                exerciseID: exercise.id,
                currentSession: session,
                data: data,
                sharesHistory: sharesHistory,
                // With percentages the same exercise has other weights at another place of the plan.
                position: target.setTargets.contains { $0.percent != nil } ? target.orderIndex : nil
            )
            let deloadSlots = IOSWorkoutProgramDeload.slots(
                of: target, deloadMode: deloadMode, unitSystem: unitSystem
            )
            let references = Set(target.setTargets.compactMap(\.percentOfExerciseId)).subtracting([exercise.id])
            let sets = sessionSets
                .filter { $0.planTargetSnapshotId == target.id }
                .sorted(by: bySetNumber)
            let chips = IOSWorkoutReplacement.alternativeChips(
                target: target,
                original: exercise,
                exercisesByID: exerciseByID,
                blocked: Set(targets.filter { $0.id != target.id }.compactMap(\.replacementExerciseId)),
                sessionActive: isActive
            )
            var row = IOSWorkoutExerciseRow(
                id: "target-\(target.id)",
                exercise: exercise,
                target: target,
                displayTarget: deloadSlots.map(IOSWorkoutProgramDeload.summary)
                    ?? (isActive && !exercise.isCardio ? deloadAdjustedTarget(target.target, mode: deloadMode) : target.target),
                sets: sets,
                previousWorkWeightKg: lastWorkSet(of: previousSets)?.weightKg,
                nextSetRecommendation: exercise.isCardio ? nil : IOSWorkoutNextSetCoach.evaluate(
                    sets: sets,
                    target: target,
                    intensitySystem: intensitySystem
                ),
                deloadMode: deloadMode,
                previousSets: previousSets,
                previousSessionDate: data.startDate(ofSessionWith: previousSets),
                deloadSlots: deloadSlots,
                part: parts[target.id],
                referenceExerciseName: references.count == 1 ? references.first.flatMap { exerciseByID[$0]?.displayName } : nil
            )
            row.alternativeChips = chips
            if let replacementID = target.replacementExerciseId, let replacement = exerciseByID[replacementID] {
                row = replacementRow(
                    original: row, replacement: replacement, session: session, data: data,
                    sessionSets: sessionSets, sharesHistory: sharesHistory, intensitySystem: intensitySystem
                )
            }
            rows.append(row)
        }

        let adHoc = IOSWorkoutExerciseLayout.adHocExerciseIDs(added: addedAdHocIDs, sets: sessionSets, replacing: Set(replacements))
        for exerciseID in adHoc {
            guard let exercise = exerciseByID[exerciseID] else { continue }
            let sets = sessionSets
                .filter { $0.planTargetSnapshotId == nil && $0.exerciseId == exerciseID }
                .sorted(by: bySetNumber)
            let previousSets = previousExerciseSets(
                exerciseID: exercise.id,
                currentSession: session,
                data: data,
                sharesHistory: sharesHistory
            )
            let previous = lastWorkSet(of: previousSets)
            rows.append(IOSWorkoutExerciseRow(
                id: "adhoc-\(exerciseID)",
                exercise: exercise,
                target: nil,
                displayTarget: nil,
                sets: sets,
                previousWorkWeightKg: previous?.weightKg,
                nextSetRecommendation: exercise.isCardio ? nil : IOSWorkoutNextSetCoach.evaluate(
                    sets: sets,
                    target: nil,
                    intensitySystem: intensitySystem
                ),
                deloadMode: deloadMode,
                previousWorkReps: previous?.reps,
                previousSets: previousSets,
                previousSessionDate: data.startDate(ofSessionWith: previousSets)
            ))
        }
        return rows
    }

    /// The slot of `original` logged with `replacement`: the sets logged before the swap stay with
    /// the planned exercise, the open slots go on without weights, and no deload, percentage or
    /// progression rule of the plan applies.
    private static func replacementRow(
        original: IOSWorkoutExerciseRow,
        replacement: ILExercise,
        session: ILWorkoutSession,
        data: ILTrainingData,
        sessionSets: [ILWorkoutSet],
        sharesHistory: Bool,
        intensitySystem: String
    ) -> IOSWorkoutExerciseRow {
        guard let target = original.target else { return original }
        // Like an added exercise B knows no deload: it takes the slots as planned, as on Android.
        let planned = IOSWorkoutExerciseRow(
            id: original.id, exercise: original.exercise, target: target, displayTarget: target.target,
            sets: original.sets, previousWorkWeightKg: nil, nextSetRecommendation: nil
        )
        let slots = IOSWorkoutReplacement.openSlots(of: planned)
        let counts = target.replacementCountsForHistory ?? true
        let sets = sessionSets
            .filter { $0.planTargetSnapshotId == nil && $0.exerciseId == replacement.id }
            .sorted { $0.setNumber == $1.setNumber ? $0.id < $1.id : $0.setNumber < $1.setNumber }
        // Kept separate, last time's numbers of the exercise do not prefill this workout.
        let previousSets = counts
            ? previousExerciseSets(
                exerciseID: replacement.id, currentSession: session, data: data,
                sharesHistory: sharesHistory, fallbackToGlobal: true
            )
            : []
        var row = IOSWorkoutExerciseRow(
            id: original.id,
            exercise: replacement,
            target: target,
            displayTarget: ILProgressionTarget(
                sets: slots.filter { $0.kind != "WARMUP" }.count,
                reps: target.target.reps,
                weightKg: 0
            ),
            sets: sets,
            previousWorkWeightKg: lastWorkSet(of: previousSets)?.weightKg,
            nextSetRecommendation: replacement.isCardio ? nil : IOSWorkoutNextSetCoach.evaluate(
                sets: sets,
                target: nil,
                intensitySystem: intensitySystem
            ),
            deloadMode: original.deloadMode,
            previousWorkReps: lastWorkSet(of: previousSets)?.reps,
            previousSets: previousSets,
            previousSessionDate: data.startDate(ofSessionWith: previousSets)
        )
        row.replacedExercise = original.exercise
        row.priorSets = original.sets
        row.countsForHistory = counts
        row.replacementSlots = slots
        row.priorSlotCount = max(0, planned.loggingSlots.count - slots.count)
        row.alternativeChips = original.alternativeChips
        return row
    }

    /// Rows and blocks in display order: the default order from `exerciseRows`, arranged
    /// by the stored order of this workout.
    private func exerciseLayout(session: ILWorkoutSession, data: ILTrainingData) -> IOSWorkoutExerciseLayout {
        IOSWorkoutExerciseLayout(
            rowsInDefaultOrder: exerciseRows(session: session, data: data),
            storedKeys: exerciseOrder ?? []
        )
    }

    /// Applies the shared display-only deload helper. The returned DTO is deliberately a fresh
    /// local value: `target` remains the immutable persisted snapshot used for set identity and
    /// all backend writes.
    private static func deloadAdjustedTarget(_ target: ILProgressionTarget, mode: String) -> ILProgressionTarget {
        let adjusted = DeloadTargetAdjustment.shared.adjustByName(
            sets: Int32(target.sets),
            reps: Int32(target.reps),
            weightKg: target.weightKg,
            modeName: mode
        )
        return ILProgressionTarget(
            sets: Int(adjusted.sets),
            reps: Int(adjusted.reps),
            weightKg: adjusted.weightKg
        )
    }

    /// The latest work set of `sets`; with the sets of the previous matching session its weight
    /// and reps prefill the next set.
    static func lastWorkSet(of sets: [ILWorkoutSet]) -> ILWorkoutSet? {
        sets
            .filter { [IOSWorkoutSetType.normal, .failure].contains(resolvedIOSWorkoutSetType($0)) }
            .sorted {
                $0.completedAt == $1.completedAt ? $0.id > $1.id : $0.completedAt > $1.completedAt
            }
            .first
    }

    /// All sets of the exercise in the most recent matching session that contains it. `position`
    /// limits them to the card at the same place of the plan. Sets kept out of the exercise's
    /// history never count. `fallbackToGlobal` looks at every finished workout when the matching
    /// ones have none: a replacement in a plan workout was mostly trained elsewhere.
    static func previousExerciseSets(
        exerciseID: Int64,
        currentSession: ILWorkoutSession,
        data: ILTrainingData,
        sharesHistory: Bool,
        position: Int? = nil,
        fallbackToGlobal: Bool = false
    ) -> [ILWorkoutSet] {
        let candidates = data.workoutSessions
            .filter { session in
                guard session.id != currentSession.id, session.endTime != nil else { return false }
                if sharesHistory {
                    // Android's SharedPlan scope keeps history within the selected plan;
                    // genuinely free sessions use the global scope.
                    return currentSession.planId == nil || session.planId == currentSession.planId
                }
                if let planID = currentSession.planId {
                    if let metaPlanID = currentSession.metaPlanId {
                        return session.planId == planID && session.metaPlanId == metaPlanID
                    }
                    return session.planId == planID && session.metaPlanId == nil
                }
                // Free sessions have no context and therefore use global history.
                return true
            }
            .sorted {
                $0.startTime == $1.startTime ? $0.id > $1.id : $0.startTime > $1.startTime
            }

        for session in candidates {
            let exerciseSets = data.sets(for: session)
                .filter { $0.exerciseId == exerciseID && !$0.excludedFromExerciseHistory }
                .filter { set in position == nil || data.planPosition(of: set) == position }
            // Android selects the most recent completed session that contains the
            // exercise. A warmup-only session therefore intentionally suppresses
            // an older work-set hint instead of leaking across sessions.
            guard !exerciseSets.isEmpty else { continue }
            return exerciseSets
        }
        guard fallbackToGlobal else { return [] }
        let everywhere = data.workoutSessions
            .filter { $0.id != currentSession.id && $0.endTime != nil }
            .sorted { $0.startTime == $1.startTime ? $0.id > $1.id : $0.startTime > $1.startTime }
        for session in everywhere {
            let exerciseSets = data.sets(for: session).filter { $0.exerciseId == exerciseID && !$0.excludedFromExerciseHistory }
            if !exerciseSets.isEmpty { return exerciseSets }
        }
        return []
    }

    private func startFreeWorkout(name: String) {
        Task {
            let success = await store.startWorkout(name: name.isEmpty ? String(localized: "Freies Training") : name)
            if !success {
                localErrorMessage = store.errorMessage ?? String(localized: "Training konnte nicht gestartet werden.")
            } else {
                store.errorMessage = nil
            }
        }
    }

    private func start(_ startWorkout: @escaping () async -> IOSWorkoutStartOutcome) {
        Task {
            if await startWorkout() == .failed {
                localErrorMessage = store.errorMessage ?? String(localized: "Plan konnte nicht gestartet werden.")
            } else {
                store.errorMessage = nil
            }
        }
    }

    /// Adds the exercises chosen in the picker; the first of them becomes the active exercise:
    /// the list scrolls to its set entry, head and rail mark it as current and VoiceOver hears
    /// it. An exercise already in the workout is not added twice, but focused all the same.
    private func addAdHocExercises(_ exercises: [ILExercise]) {
        guard let session = activeSession, let first = exercises.first else { return }
        let alreadyThere = exerciseLayoutRowIDs(session: session).contains("adhoc-\(first.id)")
        let change = IOSWorkoutExerciseLayout.adding(exercises.map(\.id), to: adHocExerciseIDs)
        if !change.appended.isEmpty {
            adHocExerciseIDs.append(contentsOf: change.appended)
            IOSWorkoutAddedExercisePersistence.save(adHocExerciseIDs, for: session)
            // Without a stored order the default order already lists ad-hoc exercises as added.
            if var order = exerciseOrder {
                order.append(contentsOf: change.appended.map { "adhoc-\($0)" }.filter { !order.contains($0) })
                exerciseOrder = order
                IOSWorkoutExerciseOrderPersistence.save(order, for: session)
            }
        }
        guard let rowID = change.focusRowID else { return }
        addedFocusRowID = rowID
        tappedRowID = nil
        addFocusScrollRequest = IOSWorkoutCardScrollRequest(rowID: rowID, token: addFocusScrollRequest.token + 1)
        announce([alreadyThere ? first.displayName : String(localized: "\(first.displayName) hinzugefügt")])
    }

    private func exerciseLayoutRowIDs(session: ILWorkoutSession) -> Set<String> {
        guard let data else { return [] }
        return Set(exerciseLayout(session: session, data: data).rows.map(\.id))
    }

    /// Moves the block that contains `rowID` (a single exercise or a whole superset) one
    /// place up or down. Only the display order changes: no store command, no
    /// `orderIndex` or superset id, so coach, plan write-back and readiness are untouched.
    private func moveExercise(rowID: String, direction: SessionOrderMove) {
        guard let session = activeSession, session.endTime == nil, let data else { return }
        let layout = exerciseLayout(session: session, data: data)
        guard let next = layout.move(key: rowID, direction: direction) else { return }
        withAnimation(reduceMotion || theme.reducedMotion ? nil : .default) {
            // Simple view: the open block stays the open one, also if another becomes the focus.
            if usesSimpleLogging,
               let openRowID = layout.firstRowID(groupID: simpleOpenGroupID(layout: layout, session: session, data: data)) {
                markOpen(rowID: openRowID)
            }
            exerciseOrder = next
        }
        IOSWorkoutExerciseOrderPersistence.save(next, for: session)
    }

    private func presentNewSet(
        for row: IOSWorkoutExerciseRow,
        sessionID: Int64,
        suggestedWeightKg: Double? = nil,
        defaultSetType: IOSWorkoutSetType? = nil
    ) {
        editingContext = IOSWorkoutSetEditorContext(
            id: "new-\(sessionID)-\(row.id)-\(UUID().uuidString)",
            sessionID: sessionID,
            row: row,
            existingSet: nil,
            defaultSetType: defaultSetType ?? (settings.state.defaultWarmupFlag ? .warmup : .normal),
            suggestedWeightKg: suggestedWeightKg
        )
    }

    private func presentEditSet(_ set: ILWorkoutSet, row: IOSWorkoutExerciseRow, sessionID: Int64) {
        editingContext = IOSWorkoutSetEditorContext(
            id: "edit-\(set.id)",
            sessionID: sessionID,
            row: row,
            existingSet: set,
            defaultSetType: resolvedIOSWorkoutSetType(set),
            intention: store.intention(forSetId: set.id)
        )
    }

    private func saveSet(_ set: ILWorkoutSet, intention: ILSetIntention) async -> Bool {
        // Only the athlete's own log or edit that completes the plan scrolls to the finish
        // card. Reopening a complete workout, an undo or a deload switch never does.
        let session = activeSession
        let wasDone = session.flatMap { session in
            data.map { exerciseRows(session: session, data: $0).allPlannedSetsDone }
        } ?? true
        // Records compare the exercise's sets before and after the save; warm-ups and cardio never
        // count.
        let recordsBefore = resolvedIOSWorkoutSetType(set) == .warmup || set.cardio != nil
            ? nil
            : data.map { IOSWorkoutRecords.recordInputs(exerciseID: set.exerciseId, data: $0) }
        let success = await store.saveSet(set, intention: intention)
        guard success else {
            localErrorMessage = store.errorMessage ?? String(localized: "Der Satz konnte nicht gespeichert werden.")
            return false
        }
        store.errorMessage = nil
        // In a superset a new work set moves on to the next member with open sets.
        var nextSupersetRowID: String?
        if let session, let data = store.data {
            if set.id == 0, resolvedIOSWorkoutSetType(set) != .warmup {
                nextSupersetRowID = exerciseLayout(session: session, data: data)
                    .nextSupersetRowID(after: iosWorkoutRestTimerRowKey(for: set))
            }
            var announcements: [String] = []
            if let recordsBefore,
               let notice = showRecordNotice(exerciseID: set.exerciseId, sessionID: session.id, before: recordsBefore, data: data) {
                announcements.append("\(notice.title). \(notice.detail)")
            }
            let rows = exerciseRows(session: session, data: data)
            if !wasDone, rows.allPlannedSetsDone {
                finishScrollRequest &+= 1
                // The finish card appears because of this save: say so once.
                announcements.append(String(localized: "Alle \(rows.plannedSetCount) geplanten Sätze geschafft"))
            }
            announce(announcements)
        }

        // Android keeps one timer per exercise key. A warmup or the final planned
        // work set removes only that row's timer; another superset member keeps
        // counting independently. A cardio block starts no rest.
        if set.id == 0, set.cardio == nil, let session = activeSession {
            let rowKey = iosWorkoutRestTimerRowKey(for: set)
            if resolvedIOSWorkoutSetType(set) == .warmup {
                dismissRestTimer(rowKey: rowKey)
            } else if let data = store.data,
                      let row = exerciseRows(session: session, data: data).first(where: { $0.id == rowKey }),
                      row.target != nil {
                // A replaced slot keeps its plan rest and ends it once its open sets are done.
                if row.isComplete {
                    dismissRestTimer(rowKey: rowKey)
                } else {
                    // The next superset exercise comes first, so its pause stays in the dock.
                    // Each superset member counts its own plan rest time.
                    startRestTimer(
                        sessionID: session.id,
                        rowKey: rowKey,
                        planRestSeconds: row.target?.restSeconds,
                        mayOpenPause: nextSupersetRowID == nil
                    )
                }
            } else if resolvedIOSWorkoutSetType(set) != .warmup {
                // Ad-hoc exercises have no immutable target to complete, so their
                // timer remains elapsed/countdown until the athlete dismisses it.
                // Android starts a timer for every non-warmup submission too.
                startRestTimer(sessionID: session.id, rowKey: rowKey, planRestSeconds: nil)
            }
        }
        if let nextSupersetRowID {
            supersetScrollRequest = IOSWorkoutCardScrollRequest(
                rowID: nextSupersetRowID,
                token: supersetScrollRequest.token &+ 1
            )
        }
        return true
    }

    /// A log or an edit that beat an earlier best of another workout: one success haptic, and
    /// the caller announces the returned notice to VoiceOver. The set row shows the record as a
    /// marker (`SessionSetBadges`); there is no banner. The first workout of an exercise, ties
    /// and lowered edits stay quiet and return nil.
    private func showRecordNotice(
        exerciseID: Int64,
        sessionID: Int64,
        before: [RecordSetInput],
        data: ILTrainingData
    ) -> IOSWorkoutRecordNotice? {
        let exercise = data.exercises.first { $0.id == exerciseID }
        let after = IOSWorkoutRecords.recordInputs(exerciseID: exerciseID, data: data)
        let lines = IOSWorkoutRecords.liveImprovements(
            sessionID: sessionID,
            before: before,
            after: after,
            addedLoad: exercise?.tracksAddedLoad == true,
            data: data
        )
        // A mark always comes with a weight or reps record of the same set; it only names the title.
        let mark = lines.isEmpty ? nil : exercise.flatMap { exercise in
            IOSRecognition.liveMark(
                sessionID: sessionID,
                before: before,
                after: after,
                category: exercise.category,
                unitSystem: settings.state.unitSystem
            )
        }
        guard let notice = IOSWorkoutRecords.notice(
            sessionID: sessionID,
            exerciseName: exercise?.displayName ?? String(localized: "Übung"),
            lines: lines,
            unitSystem: settings.state.unitSystem,
            mark: mark
        ) else { return nil }
        let feedback = UINotificationFeedbackGenerator()
        feedback.prepare()
        feedback.notificationOccurred(.success)
        return notice
    }

    /// One VoiceOver announcement for everything a save brought. High priority: the save is
    /// often followed by a focus change (the set editor closes, the pause opens), which would
    /// cut a default announcement off.
    private func announce(_ parts: [String]) {
        guard !parts.isEmpty else { return }
        var announcement = AttributedString(parts.joined(separator: ". "))
        announcement.accessibilitySpeechAnnouncementPriority = .high
        AccessibilityNotification.Announcement(announcement).post()
    }

    private func deleteSet(_ set: ILWorkoutSet) {
        guard !store.isBusy, !isRestoringSet else { return }
        let intention = store.intention(forSetId: set.id)
        let blockNumber = set.cardio == nil ? nil : blockNumber(of: set)
        let setNumber = usesSimpleLogging ? simpleRowNumber(of: set) : set.setNumber
        Task {
            let success = await store.command("set.delete", fields: ["id": set.id])
            if !success {
                localErrorMessage = store.errorMessage ?? String(localized: "Der Satz konnte nicht gelöscht werden.")
            } else if activeSession?.id == set.sessionId {
                store.errorMessage = nil
                deletedSet = set
                deletedBlockNumber = blockNumber
                deletedSetNumber = setNumber
                deletedIntention = intention
                undoToken = UUID()
            }
        }
    }

    /// The number the card shows for a cardio block.
    private func blockNumber(of set: ILWorkoutSet) -> Int? {
        guard let session = activeSession, let data else { return nil }
        let row = exerciseRows(session: session, data: data).first { $0.id == iosWorkoutRestTimerRowKey(for: set) }
        return row?.sets.firstIndex { $0.id == set.id }.map { $0 + 1 } ?? set.setNumber
    }

    /// The number the table of the simple view shows for a set.
    private func simpleRowNumber(of set: ILWorkoutSet) -> Int? {
        guard let session = activeSession, let data else { return nil }
        return exerciseRows(session: session, data: data).lazy.compactMap { $0.tableNumber(of: set) }.first
    }

    private func undoDeleteSet() {
        guard var restored = deletedSet, restored.sessionId == activeSession?.id,
              !store.isBusy, !isRestoringSet else { return }
        let token = undoToken
        let intention = deletedIntention
        restored.id = 0
        isRestoringSet = true
        Task {
            defer { isRestoringSet = false }
            // A free set brings its history flag back; the store sets every other one itself.
            let success = await store.saveSet(
                restored,
                intention: intention,
                restoredExcludedFromExerciseHistory: restored.planTargetSnapshotId == nil ? restored.excludedFromExerciseHistory : nil
            )
            guard undoToken == token else { return }
            if success {
                deletedSet = nil
                undoToken = nil
            } else {
                localErrorMessage = store.errorMessage ?? String(localized: "Der Satz konnte nicht wiederhergestellt werden.")
                undoToken = UUID()
            }
        }
    }

    private func finishWorkout(decisions: [ReplacementDecisionInput]) {
        guard let session = activeSession, !isFinishing, !store.isBusy else { return }
        isFinishing = true
        // The order on screen, also without a move: the completion screen no longer knows the
        // order in which ad-hoc exercises were added.
        let order = data.map { exerciseLayout(session: session, data: $0).rows.map(\.id) } ?? exerciseOrder
        Task {
            defer { isFinishing = false }
            let success = await store.finishWorkout(sessionID: session.id, decisions: decisions)
            if success {
                if store.data?.workoutSessions.contains(where: { $0.id == session.id }) == true {
                    completedSession = session.instanceKey
                    // The completion screen lists the exercises in this order. The store
                    // observer can publish the finished session first, and the restore that
                    // follows would then drop the order before `completedSession` is set.
                    exerciseOrder = order
                    if let order {
                        IOSWorkoutExerciseOrderPersistence.save(order, for: session)
                    }
                } else {
                    // Without a single set the store discards the workout: there is no summary.
                    exerciseOrder = nil
                    IOSWorkoutExerciseOrderPersistence.clear()
                }
                showingFinishConfirmation = false
                store.errorMessage = nil
                restTimers = [:]
                IOSWorkoutRestTimerPersistence.clear(sessionID: session.id)
                IOSRestTimerLockScreen.shared.reconcile(activeSessionID: nil)
                adHocExerciseIDs = []
                IOSWorkoutAddedExercisePersistence.clear()
                // The completion screen has a button where "Beenden" was.
                logTapGuard.block()
            } else {
                localErrorMessage = store.errorMessage ?? String(localized: "Training konnte nicht beendet werden.")
            }
        }
    }

    private func cancelWorkout() {
        guard let session = activeSession else { return }
        Task {
            let success = await store.command("workout.cancel", fields: ["sessionId": session.id])
            if success {
                store.errorMessage = nil
                restTimers = [:]
                IOSWorkoutRestTimerPersistence.clear(sessionID: session.id)
                IOSRestTimerLockScreen.shared.reconcile(activeSessionID: nil)
                exerciseOrder = nil
                IOSWorkoutExerciseOrderPersistence.clear()
                adHocExerciseIDs = []
                IOSWorkoutAddedExercisePersistence.clear()
            } else {
                localErrorMessage = store.errorMessage ?? String(localized: "Training konnte nicht verworfen werden.")
            }
        }
    }

    private func closeCompletion() {
        guard logTapGuard.isOpen() else { return }
        completedSession = ""
        exerciseOrder = nil
        IOSWorkoutExerciseOrderPersistence.clear()
    }

    private func saveNotes(_ notes: String) {
        guard let session = activeSession else { return }
        var updated = session
        updated.notes = notes
        Task {
            do {
                let success = await store.command("workout.update", fields: ["session": try store.encoded(updated)])
                if !success {
                    localErrorMessage = store.errorMessage ?? String(localized: "Notiz konnte nicht gespeichert werden.")
                } else {
                    store.errorMessage = nil
                }
            } catch {
                localErrorMessage = error.localizedDescription
            }
        }
    }

    private var orderedRestTimers: [IOSWorkoutRestTimer] {
        restTimers.values.sorted {
            $0.startedAtEpochMillis == $1.startedAtEpochMillis
                ? $0.rowKey < $1.rowKey
                : $0.startedAtEpochMillis < $1.startedAtEpochMillis
        }
    }

    @ViewBuilder
    private func restTimerView(
        _ timer: IOSWorkoutRestTimer,
        rows: [IOSWorkoutExerciseRow],
        groups: [IOSWorkoutExerciseRenderGroup]
    ) -> some View {
        let row = rows.first { $0.id == timer.rowKey }
        IOSWorkoutRestTimerView(
            timer: timer,
            title: row?.listTitle,
            accentColor: restTimerTint(for: timer.rowKey, groups: groups),
            onDismiss: { dismissRestTimer(rowKey: timer.rowKey) },
            onComplete: { dismissRestTimer(rowKey: timer.rowKey) }
        )
    }

    private func restTimerTint(
        for rowKey: String,
        groups: [IOSWorkoutExerciseRenderGroup]
    ) -> Color? {
        guard let group = groups.first(where: { $0.rows.contains { $0.id == rowKey } }),
              let groupID = group.supersetGroupID,
              let index = group.rows.firstIndex(where: { $0.id == rowKey })
        else { return nil }
        return IOSWorkoutSupersetTint.color(for: groupID, index: index)
    }

    private func iosWorkoutRestTimerRowKey(for set: ILWorkoutSet) -> String {
        IOSWorkoutReplacement.restTimerRowKey(for: set, targets: data?.workoutPlanTargets ?? [])
    }

    /// A rest time stored in the plan always counts down, also with the global switch off;
    /// without one the global setting decides (countdown or counting up), as on Android.
    private func startRestTimer(sessionID: Int64, rowKey: String, planRestSeconds: Int?, mayOpenPause: Bool = true) {
        let timer = IOSWorkoutRestTimer.make(
            sessionID: sessionID,
            rowKey: rowKey,
            durationSeconds: IOSWorkoutRestTimer.durationSeconds(
                planRestSeconds: planRestSeconds,
                autoRestTimerEnabled: settings.state.autoRestTimerEnabled,
                defaultRestSeconds: settings.state.defaultRestTimeSeconds
            )
        )
        // The simple view stays on the table; a tap on the dock row opens the pause.
        let opensPause = mayOpenPause && !usesSimpleLogging && appearance == .liquidGlass &&
            IOSWorkoutRestDock.opensPause(starting: timer, running: restTimers)
        restTimers[rowKey] = timer
        IOSWorkoutRestTimerPersistence.upsert(timer)
        if opensPause {
            pauseRowKey = rowKey
        }
    }

    /// End of a countdown: one success haptic as in Ember, then the timer goes.
    /// Ignores a report for a timer that was already ended, moved or restarted.
    private func completeRestTimer(_ timer: IOSWorkoutRestTimer) {
        guard restTimers[timer.rowKey] == timer else { return }
        let feedback = UINotificationFeedbackGenerator()
        feedback.prepare()
        feedback.notificationOccurred(.success)
        dismissRestTimer(rowKey: timer.rowKey)
    }

    /// Lengthens or shortens a running countdown (Liquid Glass pause: "−15 s" / "+30 s").
    /// Changes whenever the lock-screen rest could change: timers, their exercise and next set,
    /// and the setting.
    private func lockScreenSignature(rows: [IOSWorkoutExerciseRow]) -> String {
        let timers = restTimers.values.sorted { $0.rowKey < $1.rowKey }.map { timer in
            let row = rows.first { $0.id == timer.rowKey }
            return "\(timer.rowKey)|\(timer.startedAtEpochMillis)|\(timer.durationSeconds)|\(row?.exercise.displayName ?? "")|\(row?.nextSetNumber ?? 0)"
        }
        return "\(restoredTimersSession ?? "");\(settings.state.lockScreenRestTimerEnabled);" + timers.joined(separator: ";")
    }

    private func syncLockScreen(session: ILWorkoutSession, rows: [IOSWorkoutExerciseRow]) {
        guard restoredTimersSession == session.instanceKey else { return }
        let candidates = IOSRestTimerLockScreen.candidates(
            timers: Array(restTimers.values),
            exerciseName: { key in rows.first { $0.id == key }?.exercise.displayName },
            nextSetNumber: { key in rows.first { $0.id == key }?.nextSetNumber ?? 1 }
        )
        IOSRestTimerLockScreen.shared.sync(
            sessionID: session.id,
            candidates: candidates,
            enabled: settings.state.lockScreenRestTimerEnabled
        )
    }

    private func adjustRestTimer(rowKey: String, by deltaSeconds: Int) {
        guard let timer = restTimers[rowKey] else { return }
        let adjusted = timer.adjusted(by: deltaSeconds)
        restTimers[rowKey] = adjusted
        IOSWorkoutRestTimerPersistence.upsert(adjusted)
    }

    private func dismissRestTimer(rowKey: String) {
        let sessionID = restTimers[rowKey]?.sessionID ?? activeSession?.id
        restTimers.removeValue(forKey: rowKey)
        if pauseRowKey == rowKey {
            pauseRowKey = nil
        }
        if let sessionID {
            IOSWorkoutRestTimerPersistence.remove(sessionID: sessionID, rowKey: rowKey)
        }
    }

    private func restoreRestTimers(for session: ILWorkoutSession, data: ILTrainingData) {
        let rows = exerciseRows(session: session, data: data)
        let persisted = IOSWorkoutRestTimerPersistence.load(sessionID: session.id)
        let validTimers = IOSWorkoutRestTimerPersistence.restorable(persisted, for: session, rows: rows)
        restTimers = validTimers
        IOSWorkoutRestTimerPersistence.saveAll(Array(validTimers.values))
    }

    private func reconcileRestTimerAfterTargetChange() {
        guard let session = activeSession, let data else {
            restTimers = [:]
            IOSWorkoutRestTimerPersistence.clear()
            return
        }
        restoreRestTimers(for: session, data: data)
    }
}

/// A scroll to one exercise card; a new token repeats a jump to the same card.
struct IOSWorkoutCardScrollRequest: Equatable {
    let rowID: String
    let token: Int

    static func cardID(_ rowID: String) -> String { "card-\(rowID)" }
    /// The set entry of a card, the target of the superset jump.
    static func entryID(_ rowID: String) -> String { "entry-\(rowID)" }
    /// The set entry with the room the bar above the keyboard needs, see `IOSWorkoutKeyboardClearance`.
    static func keyboardEntryID(_ rowID: String) -> String { "keyboard-entry-\(rowID)" }

    /// The superset jump: one calm glide (Android uses the same 550 ms ease in and out).
    static let supersetAnimation = Animation.easeInOut(duration: 0.55)
}

extension EnvironmentValues {
    /// Scrolls the running workout; nil outside of it.
    @Entry var workoutScrollProxy: ScrollViewProxy?
}

/// Lifts the whole entry above the keyboard once a field in it has the focus. The system only
/// lifts the field, and from iOS 26 the bar with "Fertig" floats over the content: it covered the
/// button that logs. The scroll is minimal, so an entry in full view does not move.
struct IOSWorkoutKeyboardClearance: ViewModifier {
    let rowID: String
    let isFocused: Bool

    /// Height of the floating bar and a little air.
    nonisolated static let barHeight: CGFloat = 60
    /// Status bar and Dynamic Island.
    nonisolated static let topInset: CGFloat = 62

    @Environment(\.workoutScrollProxy) private var proxy
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.thrymTheme) private var theme
    @State private var height: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            .background {
                Color.clear
                    .id(IOSWorkoutCardScrollRequest.keyboardEntryID(rowID))
                    .padding(.bottom, -Self.barHeight)
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { note in
                guard isFocused, let proxy,
                      let keyboard = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect,
                      Self.fits(height: height, keyboardTop: keyboard.minY) else { return }
                withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy) {
                    proxy.scrollTo(IOSWorkoutCardScrollRequest.keyboardEntryID(rowID))
                }
            }
    }

    /// An entry too tall for the room above the keyboard stays where the system put its field.
    nonisolated static func fits(height: CGFloat, keyboardTop: CGFloat) -> Bool {
        height + barHeight <= keyboardTop - topInset
    }
}

/// Simple view: ends a tap that has done its job and keeps the block that opens in sight. The
/// scroll is minimal, so a block already visible does not move.
private struct IOSWorkoutOpenBlockTracking: ViewModifier {
    let tappedBlock: IOSWorkoutTappedBlock
    let openGroupID: String?
    let scrolls: Bool
    let onTappedBlockFinished: () -> Void
    let onScroll: (String) -> Void

    func body(content: Content) -> some View {
        content
            .onChange(of: tappedBlock) { previous, current in
                if current.isFinished(after: previous) { onTappedBlockFinished() }
            }
            .onChange(of: openGroupID) { _, groupID in
                guard scrolls, let groupID else { return }
                // The block first lays out open for one turn.
                Task { @MainActor in
                    await Task.yield()
                    onScroll(groupID)
                }
            }
    }
}

private struct IOSWorkoutAlert: Identifiable {
    let id = UUID()
    let message: String
}

/// The rest shown on the full-screen pause. Its identity is the exercise row, so
/// "−15 s" / "+30 s" update the open cover instead of presenting a new one.
private struct IOSWorkoutPausePresentation: Identifiable {
    let timer: IOSWorkoutRestTimer
    var id: String { timer.rowKey }
}

private struct IOSWorkoutElapsedView: View {
    let startDate: Date

    var body: some View {
        TimelineView(.periodic(from: Date(), by: 1)) { context in
            VStack(alignment: .trailing, spacing: 2) {
                Text(iosWorkoutFormatDuration(max(0, Int(context.date.timeIntervalSince(startDate)))))
                    .font(.geist(.title3, weight: .semibold).monospacedDigit())
                Text("Training-Zeit")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
            }
            .accessibilityElement(children: .combine)
            .accessibilityLabel("Training-Zeit")
        }
    }
}

/// How far the list scrolls before the head's time line (label and large clock,
/// below 8 pt list padding) has left the visible area.
private let iosWorkoutHeadTimeDepth: CGFloat = 56

/// Reports whether the head's time line has scrolled out of view, from the list's
/// scroll offset. Only the flip is reported, not every scroll frame.
private struct IOSWorkoutHeadTimeVisibility: ViewModifier {
    @Binding var isHidden: Bool

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.contentOffset.y + geometry.contentInsets.top > iosWorkoutHeadTimeDepth
            } action: { _, hidden in
                isHidden = hidden
            }
        } else {
            content
        }
    }
}

/// iOS 17 has no scroll geometry; there the head reports its own position in the
/// scroll view. The bubble may then appear a few points late.
private struct IOSWorkoutHeadTimeVisibilityFallback: ViewModifier {
    @Binding var isHidden: Bool

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content
        } else {
            content.onGeometryChange(for: Bool.self) { proxy in
                proxy.frame(in: .scrollView).minY + iosWorkoutHeadTimeDepth < 8
            } action: { hidden in
                isHidden = hidden
            }
        }
    }
}

/// Floating workout time while the head is scrolled away: a small glass capsule at
/// the top with the running clock. A tap scrolls back to the head.
private struct IOSWorkoutElapsedBubble: View {
    let startDate: Date
    let onTap: () -> Void

    @Environment(\.thrymAppearance) private var appearance
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        TimelineView(.periodic(from: startDate, by: 1)) { context in
            let clock = iosWorkoutElapsedClock(Int(context.date.timeIntervalSince(startDate)))
            Button(action: onTap) {
                HStack(spacing: 6) {
                    Image(systemName: "stopwatch")
                        .font(.system(size: 13, weight: .bold))
                        .thrymAccentText()
                    Text(clock)
                        .font(.geist(size: 16, weight: .bold))
                        .monospacedDigit()
                }
                .padding(.horizontal, 14)
                .frame(minHeight: 36)
                .background { surface }
                .shadow(color: .black.opacity(0.25), radius: 10, y: 4)
                // 44 pt hit area around the slimmer capsule.
                .padding(.vertical, 4)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Training-Zeit")
            .accessibilityValue(clock)
            .accessibilityHint("Zeigt den Trainingskopf")
        }
    }

    @ViewBuilder
    private var surface: some View {
        if appearance == .liquidGlass {
            Color.clear.liquidGlass(.strong, in: Capsule())
        } else {
            let palette = theme.palette(for: colorScheme)
            Capsule()
                .fill(palette.surfaceElevated)
                .overlay { Capsule().strokeBorder(palette.primary.opacity(0.35)) }
        }
    }
}

private struct IOSWorkoutNotesSheet: View {
    @Environment(\.dismiss) private var dismiss
    let initialNotes: String
    let onSave: (String) -> Void

    @State private var notes: String

    init(initialNotes: String, onSave: @escaping (String) -> Void) {
        self.initialNotes = initialNotes
        self.onSave = onSave
        _notes = State(initialValue: initialNotes)
    }

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 12) {
                Text("Notizen zum laufenden Training")
                    .font(.geist(.headline))
                TextEditor(text: $notes)
                    .frame(minHeight: 180)
                    .padding(8)
                    .overlay {
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(.quaternary)
                    }
                    .accessibilityLabel("Training-Notizen")
                Spacer()
            }
            .padding()
            .navigationTitle("Notizen")
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: notes != initialNotes) { dismiss() }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Speichern") {
                        onSave(notes.trimmingCharacters(in: .whitespacesAndNewlines))
                        dismiss()
                    }
                }
            }
        }
    }
}

private extension ILTrainingData {
    /// Start of the workout that `sets`, all of one workout, belong to.
    /// Place of the card a set was logged for in its plan.
    func planPosition(of set: ILWorkoutSet) -> Int? {
        guard let targetID = set.planTargetSnapshotId else { return nil }
        return workoutPlanTargets.first { $0.id == targetID }?.orderIndex
    }

    func startDate(ofSessionWith sets: [ILWorkoutSet]) -> Date? {
        guard let sessionID = sets.first?.sessionId else { return nil }
        return workoutSessions.first { $0.id == sessionID }?.startDate
    }
}

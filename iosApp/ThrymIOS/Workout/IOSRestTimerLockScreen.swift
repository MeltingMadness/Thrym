import ActivityKit
import Foundation
import os
import Shared
import UserNotifications

/// A Live Activity as the lock-screen rest sees it.
struct RestTimerRunningActivity: Equatable {
    let id: String
    let sessionID: Int64
    let state: RestTimerActivityAttributes.ContentState
}

/// ActivityKit behind a protocol, so the lifecycle can be tested without the system.
@MainActor
protocol RestTimerActivityControlling: AnyObject {
    /// `ActivityAuthorizationInfo().areActivitiesEnabled`: the user can switch Live Activities off.
    var activitiesEnabled: Bool { get }
    /// Live Activities of this type that are still running, also from before an app restart.
    func runningActivities() -> [RestTimerRunningActivity]
    /// Whether the activity still shows: `false` once the user swiped it away or the system ended it.
    func isActive(id: String) -> Bool
    func start(sessionID: Int64, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) throws -> String
    func update(id: String, state: RestTimerActivityAttributes.ContentState, staleDate: Date?)
    /// Ends the activity: with `finalState` and `dismissAt` it stays until then, otherwise it goes now.
    func end(id: String, finalState: RestTimerActivityAttributes.ContentState?, dismissAt: Date?)
}

/// The end of one running countdown, as a local notification.
struct RestTimerEndSignal: Equatable {
    let sessionID: Int64
    let key: String
    let date: Date
    let title: String
    let body: String
}

/// The local notifications that sound at the end of a rest while the workout screen is not visible.
@MainActor
protocol RestTimerEndNotifying: AnyObject {
    /// Asks for permission once, at the first rest timer, not at app start.
    func requestAuthorizationIfNeeded()
    /// Afterwards exactly these end signals are pending, one per running countdown. Every other
    /// end signal of the app is removed, also one scheduled before an app restart.
    func replacePending(with signals: [RestTimerEndSignal])
    /// Removes every end signal of the app except those of `sessionID` (`nil`: all of them).
    func removePending(keepingSession sessionID: Int64?)
}

/// Keeps the rest timer on the lock screen and in the Dynamic Island in step with the workout.
/// Which rest shows and when it starts, changes and ends comes from `LockScreenRestTimerRules` in
/// `:shared`, the same rules the Android notification follows. Updates are local only, no push.
@MainActor
final class IOSRestTimerLockScreen {
    static let shared = IOSRestTimerLockScreen(
        activities: SystemRestTimerActivities(),
        notifications: SystemRestTimerEndNotifications()
    )

    /// Identifiers of the end notifications: this prefix, the workout's ID and the timer's key,
    /// separated by dots.
    nonisolated static let endNotificationPrefix = "thrym.restTimer.end"

    nonisolated static func endNotificationIdentifier(sessionID: Int64, key: String) -> String {
        "\(endNotificationPrefix).\(sessionID).\(key)"
    }

    nonisolated static func isEndNotification(_ identifier: String, ofSession sessionID: Int64) -> Bool {
        identifier.hasPrefix("\(endNotificationPrefix).\(sessionID).")
    }

    /// Also matches the single identifier of earlier builds, so their notification is removed too.
    nonisolated static func isEndNotification(_ identifier: String) -> Bool {
        identifier == endNotificationPrefix || identifier.hasPrefix(endNotificationPrefix + ".")
    }

    /// One rest of one workout.
    private struct Rest: Codable {
        let sessionID: Int64
        let key: String
        let startEpochMillis: Int64
    }

    /// The rest whose Live Activity shows or was swiped away, for the next app process.
    private static let restKey = "thrym.workout.lockScreenRest"

    private let activities: RestTimerActivityControlling
    private let notifications: RestTimerEndNotifying
    private let defaults: UserDefaults
    private let now: () -> Date

    private var adopted = false
    private var activityID: String?
    private var sessionID: Int64?
    private var shown: LockScreenRestTimerState?
    /// The end signals asked for last; `nil` until the first request in this process, so the
    /// first one always clears what an earlier process left behind.
    private var pendingSignals: [RestTimerEndSignal]?
    /// The rest whose Live Activity the user swiped away: it does not come back, the next one does.
    private var dismissedRest: Rest?
    private var askedForNotifications = false
    /// The last input, so the shown rest can end on time without another change in the app.
    private var lastInput: (sessionID: Int64, candidates: [LockScreenRestTimerCandidate], enabled: Bool)?
    private var recheck: Task<Void, Never>?

    init(
        activities: RestTimerActivityControlling,
        notifications: RestTimerEndNotifying,
        defaults: UserDefaults = .standard,
        now: @escaping () -> Date = Date.init
    ) {
        self.activities = activities
        self.notifications = notifications
        self.defaults = defaults
        self.now = now
    }

    /// The rest timers of the running workout changed (started, ±15/30 s, skipped, ended).
    func sync(sessionID: Int64, candidates: [LockScreenRestTimerCandidate], enabled: Bool) {
        adoptRunningActivity()
        if let current = self.sessionID, current != sessionID {
            endActivity(finished: false)
        }
        self.sessionID = sessionID
        let date = now()
        let nowMillis = Self.millis(date)

        if enabled, !candidates.isEmpty, !askedForNotifications {
            askedForNotifications = true
            notifications.requestAuthorizationIfNeeded()
        }

        forgetDismissedActivity()
        let shownCandidates = candidates.filter { candidate in
            guard let dismissedRest else { return true }
            return candidate.key != dismissedRest.key || candidate.startEpochMillis != dismissedRest.startEpochMillis
        }
        if shownCandidates.count == candidates.count { dismissedRest = nil }

        let action = LockScreenRestTimerRules.shared.next(
            shown: shown,
            candidates: shownCandidates,
            nowMillis: nowMillis,
            enabled: enabled && activities.activitiesEnabled
        )
        if let start = action as? LockScreenRestTimerAction.Start {
            startOrUpdate(start.state, sessionID: sessionID)
        } else if let update = action as? LockScreenRestTimerAction.Update {
            startOrUpdate(update.state, sessionID: sessionID)
        } else if let end = action as? LockScreenRestTimerAction.End {
            endActivity(finished: end.finished)
        }

        // The end signals follow the setting, also when Live Activities are switched off.
        scheduleEndNotifications(for: enabled ? candidates : [], sessionID: sessionID, now: date)

        rememberRest(sessionID: sessionID)
        lastInput = (sessionID, candidates, enabled)
        scheduleRecheck(now: date)
    }

    /// While the app runs, the shown rest turns into "Pause vorbei" right at its end.
    private func scheduleRecheck(now date: Date) {
        recheck?.cancel()
        recheck = nil
        guard let shown, let end = Self.endDate(of: shown), end > date else { return }
        let delay = end.timeIntervalSince(date) + TimeInterval(LockScreenRestTimerRules.shared.END_TOLERANCE_MILLIS) / 1_000
        recheck = Task { [weak self] in
            // As in `IOSWorkoutRestCompletionWatcher`: a clock that goes on while the phone sleeps.
            try? await Task.sleep(for: .seconds(delay))
            guard !Task.isCancelled, let self, let input = self.lastInput else { return }
            self.sync(sessionID: input.sessionID, candidates: input.candidates, enabled: input.enabled)
        }
    }

    /// Ends everything that does not belong to the running workout (`nil`: none runs), for example
    /// after the app was closed and the workout finished elsewhere.
    ///
    /// The end signals of the running workout stay while the setting is on. After a cold start
    /// without a Live Activity to adopt (switched off, swiped away, failed to start) nothing here
    /// knows its rests yet, and the workout tab may not sync for a long time: the rest must still
    /// sound at its end. The first sync replaces them with what the workout really has.
    func reconcile(activeSessionID: Int64?, enabled: Bool = true) {
        adoptRunningActivity()
        if let sessionID, sessionID == activeSessionID {
            if !enabled { sync(sessionID: sessionID, candidates: [], enabled: false) }
            return
        }
        endActivity(finished: false)
        self.sessionID = nil
        lastInput = nil
        recheck?.cancel()
        recheck = nil
        if dismissedRest?.sessionID != activeSessionID { dismissedRest = nil }
        rememberRest(sessionID: nil)
        notifications.removePending(keepingSession: enabled ? activeSessionID : nil)
        pendingSignals = nil
    }

    // MARK: - Activity

    /// A Live Activity the user swiped away or the system ended no longer counts as shown, so a
    /// later rest starts a new one instead of updating one that is gone.
    private func forgetDismissedActivity() {
        guard let activityID, !activities.isActive(id: activityID) else { return }
        if let shown, let sessionID {
            dismissedRest = Rest(sessionID: sessionID, key: shown.key, startEpochMillis: shown.startEpochMillis)
        }
        self.activityID = nil
        shown = nil
    }

    /// Keeps what the next process cannot see: an activity that is gone by then was not ended by the
    /// app, so its rest must not start another one.
    private func rememberRest(sessionID: Int64?) {
        var rest = dismissedRest
        if let shown, let sessionID {
            rest = Rest(sessionID: sessionID, key: shown.key, startEpochMillis: shown.startEpochMillis)
        }
        if let rest, let data = try? JSONEncoder().encode(rest) {
            defaults.set(data, forKey: Self.restKey)
        } else {
            defaults.removeObject(forKey: Self.restKey)
        }
    }

    private func startOrUpdate(_ state: LockScreenRestTimerState, sessionID: Int64) {
        let content = Self.content(for: state, finished: false)
        let staleDate = Self.endDate(of: state)
        if let activityID {
            activities.update(id: activityID, state: content, staleDate: staleDate)
            shown = state
            return
        }
        do {
            activityID = try activities.start(sessionID: sessionID, state: content, staleDate: staleDate)
            shown = state
        } catch {
            // Not allowed right now (too many activities, app in the background): the next
            // change tries again, because nothing counts as shown.
            shown = nil
        }
    }

    private func endActivity(finished: Bool) {
        defer {
            activityID = nil
            shown = nil
        }
        guard let activityID else { return }
        guard finished, let shown, let end = Self.endDate(of: shown) else {
            activities.end(id: activityID, finalState: nil, dismissAt: nil)
            return
        }
        // "Pause vorbei" stays briefly, counted from the end of the rest.
        let dismissAt = end.addingTimeInterval(TimeInterval(LockScreenRestTimerRules.shared.FINISHED_VISIBLE_SECONDS))
        if dismissAt <= now() {
            activities.end(id: activityID, finalState: nil, dismissAt: nil)
        } else {
            activities.end(id: activityID, finalState: Self.content(for: shown, finished: true), dismissAt: dismissAt)
        }
    }

    /// Picks up a Live Activity that outlived the app process, so it is updated instead of
    /// doubled. Further ones (should not happen) end right away. Without any, the rest shown last
    /// was swiped away while the app did not run.
    private func adoptRunningActivity() {
        guard !adopted else { return }
        adopted = true
        let running = activities.runningActivities()
        guard let first = running.first else {
            dismissedRest = defaults.data(forKey: Self.restKey).flatMap { try? JSONDecoder().decode(Rest.self, from: $0) }
            return
        }
        for extra in running.dropFirst() {
            activities.end(id: extra.id, finalState: nil, dismissAt: nil)
        }
        if first.state.isFinished {
            activities.end(id: first.id, finalState: nil, dismissAt: nil)
            return
        }
        activityID = first.id
        sessionID = first.sessionID
        shown = LockScreenRestTimerState(
            key: first.state.key,
            exerciseName: first.state.exerciseName,
            nextSetNumber: Int32(clamping: first.state.nextSetNumber),
            startEpochMillis: Self.millis(first.state.startDate),
            endEpochMillis: first.state.endDate.map { KotlinLong(value: Self.millis($0)) }
        )
    }

    // MARK: - End notification

    /// One end signal per countdown that still runs: in a superset every rest sounds at its end,
    /// not only the one that ends first.
    private func scheduleEndNotifications(for candidates: [LockScreenRestTimerCandidate], sessionID: Int64, now date: Date) {
        let signals = candidates.compactMap { candidate -> RestTimerEndSignal? in
            guard let endMillis = candidate.endEpochMillis?.int64Value else { return nil }
            let end = Self.date(endMillis)
            guard end > date else { return nil }
            return RestTimerEndSignal(
                sessionID: sessionID,
                key: candidate.key,
                date: end,
                title: String(localized: "Pause vorbei"),
                body: Self.nextSetText(exerciseName: candidate.exerciseName, nextSetNumber: Int(candidate.nextSetNumber))
            )
        }
        guard signals != pendingSignals else { return }
        notifications.replacePending(with: signals)
        pendingSignals = signals
    }

    // MARK: - Content

    static func content(for state: LockScreenRestTimerState, finished: Bool) -> RestTimerActivityAttributes.ContentState {
        RestTimerActivityAttributes.ContentState(
            key: state.key,
            exerciseName: state.exerciseName,
            nextSetNumber: Int(state.nextSetNumber),
            startDate: date(state.startEpochMillis),
            endDate: endDate(of: state),
            isFinished: finished,
            title: state.isCountdown ? String(localized: "Pause") : String(localized: "Pause läuft"),
            finishedTitle: String(localized: "Pause vorbei"),
            nextSetText: nextSetText(state)
        )
    }

    private static func nextSetText(_ state: LockScreenRestTimerState) -> String {
        nextSetText(exerciseName: state.exerciseName, nextSetNumber: Int(state.nextSetNumber))
    }

    private static func nextSetText(exerciseName: String, nextSetNumber: Int) -> String {
        String(localized: "Als Nächstes: \(exerciseName) · Satz \(nextSetNumber)")
    }

    private static func endDate(of state: LockScreenRestTimerState) -> Date? {
        state.endEpochMillis.map { date($0.int64Value) }
    }

    static func millis(_ date: Date) -> Int64 { Int64((date.timeIntervalSince1970 * 1_000).rounded()) }

    private static func date(_ millis: Int64) -> Date { Date(timeIntervalSince1970: TimeInterval(millis) / 1_000) }
}

extension IOSRestTimerLockScreen {
    /// The candidates of the workout screen's timers: exercise name and next set from its rows.
    static func candidates(
        timers: [IOSWorkoutRestTimer],
        exerciseName: (String) -> String?,
        nextSetNumber: (String) -> Int
    ) -> [LockScreenRestTimerCandidate] {
        timers
            .sorted { $0.rowKey < $1.rowKey }
            .map { timer in
                LockScreenRestTimerCandidate(
                    key: timer.rowKey,
                    exerciseName: exerciseName(timer.rowKey) ?? String(localized: "Pause"),
                    nextSetNumber: Int32(clamping: nextSetNumber(timer.rowKey)),
                    startEpochMillis: timer.startedAtEpochMillis,
                    durationSeconds: Int32(clamping: timer.isCountdown ? max(1, timer.durationSeconds) : 0)
                )
            }
    }
}

// MARK: - System implementations

/// ActivityKit. Updates and ends run one after another, in the order they were asked for.
@MainActor
final class SystemRestTimerActivities: RestTimerActivityControlling {
    private var pending: Task<Void, Never>?

    var activitiesEnabled: Bool { ActivityAuthorizationInfo().areActivitiesEnabled }

    func runningActivities() -> [RestTimerRunningActivity] {
        Activity<RestTimerActivityAttributes>.activities
            .filter { Self.shows($0.activityState) }
            .map { RestTimerRunningActivity(id: $0.id, sessionID: $0.attributes.sessionID, state: $0.content.state) }
    }

    func isActive(id: String) -> Bool {
        guard let activity = Self.activity(id) else { return false }
        return Self.shows(activity.activityState)
    }

    nonisolated private static func shows(_ state: ActivityState) -> Bool {
        state == .active || state == .stale
    }

    func start(sessionID: Int64, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) throws -> String {
        let activity = try Activity.request(
            attributes: RestTimerActivityAttributes(sessionID: sessionID),
            content: ActivityContent(state: state, staleDate: staleDate),
            pushType: nil
        )
        return activity.id
    }

    func update(id: String, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) {
        enqueue {
            await Self.activity(id)?.update(ActivityContent(state: state, staleDate: staleDate))
        }
    }

    func end(id: String, finalState: RestTimerActivityAttributes.ContentState?, dismissAt: Date?) {
        enqueue {
            guard let activity = Self.activity(id) else { return }
            if let finalState, let dismissAt {
                await activity.end(ActivityContent(state: finalState, staleDate: nil), dismissalPolicy: .after(dismissAt))
            } else {
                await activity.end(nil, dismissalPolicy: .immediate)
            }
        }
    }

    private func enqueue(_ work: @escaping @Sendable () async -> Void) {
        let previous = pending
        pending = Task {
            await previous?.value
            await work()
        }
    }

    nonisolated private static func activity(_ id: String) -> Activity<RestTimerActivityAttributes>? {
        Activity<RestTimerActivityAttributes>.activities.first { $0.id == id }
    }
}

/// `UNUserNotificationCenter`: one pending end notification per running countdown. Requests run
/// one after another, in the order they were asked for.
@MainActor
final class SystemRestTimerEndNotifications: RestTimerEndNotifying {
    private let center = UNUserNotificationCenter.current()
    /// The signals asked for last. The first rest schedules them before the user has answered the
    /// permission question, which iOS drops; they are added again once permission is granted.
    private var wanted: [RestTimerEndSignal] = []
    private var queue: Task<Void, Never>?

    func requestAuthorizationIfNeeded() {
        Task {
            guard await center.notificationSettings().authorizationStatus == .notDetermined else { return }
            let granted = (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
            if granted { replacePending(with: wanted) }
        }
    }

    func replacePending(with signals: [RestTimerEndSignal]) {
        wanted = signals
        enqueue { center in
            await Self.removeEndNotifications(center) { _ in true }
            for signal in signals where signal.date > Date() {
                try? await center.add(Self.request(for: signal))
            }
        }
    }

    func removePending(keepingSession sessionID: Int64?) {
        wanted = wanted.filter { $0.sessionID == sessionID }
        enqueue { center in
            await Self.removeEndNotifications(center) { identifier in
                sessionID.map { !IOSRestTimerLockScreen.isEndNotification(identifier, ofSession: $0) } ?? true
            }
        }
    }

    private func enqueue(_ work: @escaping @MainActor (UNUserNotificationCenter) async -> Void) {
        let previous = queue
        let center = center
        queue = Task {
            await previous?.value
            await work(center)
        }
    }

    /// Compared with what is really pending, not with what this process remembers: after a
    /// restart a signal of a skipped rest or an ended workout would sound otherwise.
    private static func removeEndNotifications(_ center: UNUserNotificationCenter, where remove: (String) -> Bool) async {
        let stale = await center.pendingNotificationRequests()
            .map(\.identifier)
            .filter { IOSRestTimerLockScreen.isEndNotification($0) && remove($0) }
        center.removePendingNotificationRequests(withIdentifiers: stale)
    }

    private static func request(for signal: RestTimerEndSignal) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        content.title = signal.title
        content.body = signal.body
        content.sound = .default
        return UNNotificationRequest(
            identifier: IOSRestTimerLockScreen.endNotificationIdentifier(sessionID: signal.sessionID, key: signal.key),
            content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: max(1, signal.date.timeIntervalSinceNow), repeats: false)
        )
    }
}

/// The workout screen gives its own end-of-rest feedback, so an end notification stays silent
/// while it is visible. Elsewhere in the app (other tab, settings) it shows like in the background.
final class RestTimerNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = RestTimerNotificationDelegate()

    /// The parts of the workout screen that report themselves. The full-screen pause is its own
    /// part: presenting it makes the screen beneath report `onDisappear`, yet the athlete is
    /// still looking at the workout.
    enum WorkoutScreenPart: Hashable, Sendable {
        case screen
        case pauseCover
    }

    private let visibleParts = OSAllocatedUnfairLock(initialState: Set<WorkoutScreenPart>())

    /// Set by each part when it appears and disappears.
    func setWorkoutScreenVisible(_ visible: Bool, part: WorkoutScreenPart) {
        visibleParts.withLock { parts in
            if visible { parts.insert(part) } else { parts.remove(part) }
        }
    }

    var isWorkoutScreenVisible: Bool {
        visibleParts.withLock { !$0.isEmpty }
    }

    static func presentationOptions(identifier: String, workoutScreenVisible: Bool) -> UNNotificationPresentationOptions {
        if IOSRestTimerLockScreen.isEndNotification(identifier), workoutScreenVisible {
            return []
        }
        return [.banner, .list, .sound]
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler(
            Self.presentationOptions(
                identifier: notification.request.identifier,
                workoutScreenVisible: isWorkoutScreenVisible
            )
        )
    }
}

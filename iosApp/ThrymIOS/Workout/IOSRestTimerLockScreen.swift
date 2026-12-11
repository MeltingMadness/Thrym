import ActivityKit
import Foundation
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
    func start(sessionID: Int64, state: RestTimerActivityAttributes.ContentState, staleDate: Date?) throws -> String
    func update(id: String, state: RestTimerActivityAttributes.ContentState, staleDate: Date?)
    /// Ends the activity: with `finalState` and `dismissAt` it stays until then, otherwise it goes now.
    func end(id: String, finalState: RestTimerActivityAttributes.ContentState?, dismissAt: Date?)
}

/// The local notification that sounds at the end of a rest while the app is in the background.
@MainActor
protocol RestTimerEndNotifying: AnyObject {
    /// Asks for permission once, at the first rest timer, not at app start.
    func requestAuthorizationIfNeeded()
    func schedule(at date: Date, title: String, body: String)
    func cancel()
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

    nonisolated static let endNotificationIdentifier = "thrym.restTimer.end"

    private let activities: RestTimerActivityControlling
    private let notifications: RestTimerEndNotifying
    private let now: () -> Date

    private var adopted = false
    private var activityID: String?
    private var sessionID: Int64?
    private var shown: LockScreenRestTimerState?
    /// Key and end of the scheduled end notification.
    private var scheduledEnd: (key: String, end: Date)?
    private var askedForNotifications = false
    /// The last input, so the shown rest can end on time without another change in the app.
    private var lastInput: (sessionID: Int64, candidates: [LockScreenRestTimerCandidate], enabled: Bool)?
    private var recheck: Task<Void, Never>?

    init(
        activities: RestTimerActivityControlling,
        notifications: RestTimerEndNotifying,
        now: @escaping () -> Date = Date.init
    ) {
        self.activities = activities
        self.notifications = notifications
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

        let action = LockScreenRestTimerRules.shared.next(
            shown: shown,
            candidates: candidates,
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

        // The end signal follows the setting, also when Live Activities are switched off.
        let target = enabled ? LockScreenRestTimerRules.shared.select(candidates: candidates, nowMillis: nowMillis) : nil
        scheduleEndNotification(for: target, now: date)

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
            try? await Task.sleep(nanoseconds: UInt64(delay * 1_000_000_000))
            guard !Task.isCancelled, let self, let input = self.lastInput else { return }
            self.sync(sessionID: input.sessionID, candidates: input.candidates, enabled: input.enabled)
        }
    }

    /// Ends everything that does not belong to the running workout (`nil`: none runs), for example
    /// after the app was closed and the workout finished elsewhere.
    func reconcile(activeSessionID: Int64?) {
        adoptRunningActivity()
        guard let sessionID, sessionID == activeSessionID else {
            endActivity(finished: false)
            self.sessionID = nil
            lastInput = nil
            recheck?.cancel()
            recheck = nil
            scheduleEndNotification(for: nil, now: now())
            return
        }
    }

    // MARK: - Activity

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
    /// doubled. Further ones (should not happen) end right away.
    private func adoptRunningActivity() {
        guard !adopted else { return }
        adopted = true
        let running = activities.runningActivities()
        guard let first = running.first else { return }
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

    private func scheduleEndNotification(for state: LockScreenRestTimerState?, now date: Date) {
        guard let state, let end = Self.endDate(of: state), end > date else {
            if scheduledEnd != nil {
                notifications.cancel()
                scheduledEnd = nil
            }
            return
        }
        if let scheduledEnd, scheduledEnd.key == state.key, scheduledEnd.end == end { return }
        notifications.schedule(
            at: end,
            title: String(localized: "Pause vorbei"),
            body: Self.nextSetText(state)
        )
        scheduledEnd = (state.key, end)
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
        String(localized: "Als Nächstes: \(state.exerciseName) · Satz \(Int(state.nextSetNumber))")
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
            .filter { $0.activityState == .active || $0.activityState == .stale }
            .map { RestTimerRunningActivity(id: $0.id, sessionID: $0.attributes.sessionID, state: $0.content.state) }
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

/// `UNUserNotificationCenter`: one pending end notification at a time.
@MainActor
final class SystemRestTimerEndNotifications: RestTimerEndNotifying {
    private let center = UNUserNotificationCenter.current()
    /// The signal asked for last. The first rest schedules it before the user has answered the
    /// permission question, which iOS drops; it is added again once permission is granted.
    private var pending: (date: Date, title: String, body: String)?

    func requestAuthorizationIfNeeded() {
        Task {
            guard await center.notificationSettings().authorizationStatus == .notDetermined else { return }
            let granted = (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
            if granted, let pending, pending.date > Date() {
                add(at: pending.date, title: pending.title, body: pending.body)
            }
        }
    }

    func schedule(at date: Date, title: String, body: String) {
        pending = (date, title, body)
        add(at: date, title: title, body: body)
    }

    private func add(at date: Date, title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let interval = max(1, date.timeIntervalSinceNow)
        let request = UNNotificationRequest(
            identifier: IOSRestTimerLockScreen.endNotificationIdentifier,
            content: content,
            trigger: UNTimeIntervalNotificationTrigger(timeInterval: interval, repeats: false)
        )
        center.add(request)
    }

    func cancel() {
        pending = nil
        center.removePendingNotificationRequests(withIdentifiers: [IOSRestTimerLockScreen.endNotificationIdentifier])
    }
}

/// In the app the workout screen gives its own end-of-rest feedback, so the end notification
/// shows only while the app is in the background.
final class RestTimerNotificationDelegate: NSObject, UNUserNotificationCenterDelegate {
    static let shared = RestTimerNotificationDelegate()

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        if notification.request.identifier == IOSRestTimerLockScreen.endNotificationIdentifier {
            completionHandler([])
        } else {
            completionHandler([.banner, .sound])
        }
    }
}

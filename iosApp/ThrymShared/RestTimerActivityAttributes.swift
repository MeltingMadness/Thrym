import ActivityKit
import Foundation

/// The rest timer on the lock screen and in the Dynamic Island. This file is compiled into the
/// app (which starts, updates and ends the activity) and into the `ThrymWidgets` extension
/// (which draws it), so both agree on the data.
///
/// The app hands over finished, localized texts: the widget has no string catalog of its own and
/// shows the rest in the app's language.
struct RestTimerActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// Row key of the exercise whose rest this is (`IOSWorkoutRestTimer.rowKey`).
        var key: String
        var exerciseName: String
        var nextSetNumber: Int
        /// Start of the rest.
        var startDate: Date
        /// End of a countdown; `nil` while the rest counts up.
        var endDate: Date?
        /// The countdown ran out ("Pause vorbei"); set only on the final content.
        var isFinished: Bool
        /// "Pause" or "Pause läuft".
        var title: String
        /// "Pause vorbei", shown once the end has passed, also while the app sleeps.
        var finishedTitle: String
        /// "Als Nächstes: Bankdrücken · Satz 3".
        var nextSetText: String
    }

    /// The workout the rest belongs to.
    var sessionID: Int64
}

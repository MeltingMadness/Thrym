import ActivityKit
import SwiftUI
import WidgetKit

/// The running rest on the lock screen and in the Dynamic Island. The countdown runs in the
/// system (`Text(timerInterval:)`, `ProgressView(timerInterval:)`), so it keeps going while the
/// app is suspended; once the end has passed the activity is stale and shows "Pause vorbei".
struct RestTimerLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: RestTimerActivityAttributes.self) { context in
            RestTimerLockScreenView(state: context.state, isStale: context.isStale)
                .activityBackgroundTint(Color.black.opacity(0.72))
                .activitySystemActionForegroundColor(.white)
        } dynamicIsland: { context in
            let state = context.state
            let finished = state.isFinished || context.isStale
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Label {
                        Text(finished ? state.finishedTitle : state.title)
                            .font(.headline)
                    } icon: {
                        Image(systemName: finished ? "checkmark.circle.fill" : "timer")
                            .foregroundStyle(RestTimerStyle.accent)
                    }
                    .padding(.leading, 4)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    RestTimerClock(state: state, finished: finished)
                        .font(.title2.weight(.bold).monospacedDigit())
                        .foregroundStyle(RestTimerStyle.accent)
                        .padding(.trailing, 4)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 8) {
                        RestTimerProgress(state: state, finished: finished)
                        Text(state.nextSetText)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 4)
                }
            } compactLeading: {
                Image(systemName: finished ? "checkmark.circle.fill" : "timer")
                    .foregroundStyle(RestTimerStyle.accent)
            } compactTrailing: {
                RestTimerClock(state: state, finished: finished)
                    .monospacedDigit()
                    .foregroundStyle(RestTimerStyle.accent)
                    .frame(maxWidth: 52)
            } minimal: {
                if let endDate = state.endDate, !finished {
                    ProgressView(timerInterval: state.startDate...endDate, countsDown: true) {
                        EmptyView()
                    } currentValueLabel: {
                        Image(systemName: "timer")
                    }
                    .progressViewStyle(.circular)
                    .tint(RestTimerStyle.accent)
                } else {
                    Image(systemName: finished ? "checkmark.circle.fill" : "stopwatch")
                        .foregroundStyle(RestTimerStyle.accent)
                }
            }
            .keylineTint(RestTimerStyle.accent)
        }
    }
}

private enum RestTimerStyle {
    /// Thrym's amber.
    static let accent = Color(red: 1.0, green: 0.62, blue: 0.16)
}

/// Remaining time of a countdown, elapsed time of a count-up, nothing once the rest is over.
private struct RestTimerClock: View {
    let state: RestTimerActivityAttributes.ContentState
    let finished: Bool

    var body: some View {
        if finished {
            Image(systemName: "checkmark")
        } else if let endDate = state.endDate {
            Text(timerInterval: state.startDate...endDate, countsDown: true)
                .multilineTextAlignment(.trailing)
        } else {
            Text(state.startDate, style: .timer)
                .multilineTextAlignment(.trailing)
        }
    }
}

private struct RestTimerProgress: View {
    let state: RestTimerActivityAttributes.ContentState
    let finished: Bool

    var body: some View {
        if let endDate = state.endDate, !finished {
            ProgressView(timerInterval: state.startDate...endDate, countsDown: true) {
                EmptyView()
            } currentValueLabel: {
                EmptyView()
            }
            .tint(RestTimerStyle.accent)
        }
    }
}

private struct RestTimerLockScreenView: View {
    let state: RestTimerActivityAttributes.ContentState
    let isStale: Bool

    private var finished: Bool { state.isFinished || isStale }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Label {
                    Text(finished ? state.finishedTitle : state.title)
                        .font(.headline)
                } icon: {
                    Image(systemName: finished ? "checkmark.circle.fill" : "timer")
                        .foregroundStyle(RestTimerStyle.accent)
                }
                Spacer(minLength: 8)
                RestTimerClock(state: state, finished: finished)
                    .font(.system(size: 34, weight: .bold).monospacedDigit())
                    .foregroundStyle(RestTimerStyle.accent)
                    .frame(maxWidth: 140, alignment: .trailing)
            }
            RestTimerProgress(state: state, finished: finished)
            Text(state.nextSetText)
                .font(.subheadline)
                .foregroundStyle(.white.opacity(0.8))
                .lineLimit(1)
        }
        .foregroundStyle(.white)
        .padding(16)
        .accessibilityElement(children: .combine)
    }
}

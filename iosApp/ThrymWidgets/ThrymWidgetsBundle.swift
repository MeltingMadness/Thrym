import SwiftUI
import WidgetKit

/// Widget extension of Thrym. It holds only the rest timer Live Activity; the app starts it.
@main
struct ThrymWidgetsBundle: WidgetBundle {
    var body: some Widget {
        RestTimerLiveActivity()
    }
}

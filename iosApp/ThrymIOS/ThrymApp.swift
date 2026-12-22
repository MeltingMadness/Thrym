import SwiftUI
import UIKit
import UserNotifications

@main
struct ThrymApp: App {
    init() {
        IOSCrashReports.shared.start()
        IOSFolderBackup.shared.start()
        if let largeTitleFont = UIFont(name: "Geist-Bold", size: 34),
           let titleFont = UIFont(name: "Geist-SemiBold", size: 17) {
            UINavigationBar.appearance().largeTitleTextAttributes = [.font: largeTitleFont]
            UINavigationBar.appearance().titleTextAttributes = [.font: titleFont]
        }
        IOSMisfiledDays.repairWeeklyGoalHistory()
        // The end-of-rest notification sounds only while the app is in the background.
        UNUserNotificationCenter.current().delegate = RestTimerNotificationDelegate.shared
    }

    var body: some Scene {
        WindowGroup {
            RootView()
        }
    }
}

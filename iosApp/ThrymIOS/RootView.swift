import SwiftUI

struct RootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @State private var training = IOSTrainingStore()
    @StateObject private var settings = IOSSettingsViewModel()
    @AppStorage(IOSOnboarding.completedKey) private var onboardingCompleted = false
    @State private var isShowingOnboarding = false
    @State private var hasStarted = false

    var body: some View {
        TabView(selection: $training.selectedTab) {
            trainingContent { IOSDashboardScreen() }
                .tabItem { Label("Start", systemImage: "house") }.tag(0)
            trainingContent { NavigationStack { IOSWorkoutScreen() } }
                .tabItem { Label("Training", systemImage: "dumbbell") }.tag(1)
            trainingContent { IOSHistoryScreen() }
                .tabItem { Label("Verlauf", systemImage: "clock.arrow.circlepath") }.tag(2)
            trainingContent { IOSPlansScreen(unitSystem: settings.state.unitSystem) }
                .tabItem { Label("Pläne", systemImage: "list.bullet.rectangle") }.tag(3)
            SettingsScreen()
                .tabItem { Label("Einstellungen", systemImage: "gearshape") }.tag(4)
        }
        .font(.geist(.body))
        .fullScreenCover(isPresented: $isShowingOnboarding) {
            IOSOnboardingView(
                unitSystem: settings.state.unitSystem,
                onSelectUnitSystem: { settings.updateUnitSystem($0) },
                onFinish: finishOnboarding
            )
            .environment(\.thrymAppearance, appearance)
            .thrymTheme(theme)
            .preferredColorScheme(preferredColorScheme)
        }
        .workoutStartSheet(host: .root)
        .environment(training)
        .environmentObject(settings)
        .task {
            if training.data == nil { await training.reload() }
            if let data = training.data {
                if IOSOnboarding.shouldShow(completed: onboardingCompleted, data: data) {
                    isShowingOnboarding = true
                } else if !onboardingCompleted {
                    onboardingCompleted = true
                }
            }
            // Central deload wiring for every workout start: the settings mode is authoritative,
            // and the store sends an explicit `false` while no mode is active.
            training.deloadModeActive = settings.state.deloadMode != "NONE"
            training.unitSystem = settings.state.unitSystem
            training.autoApplyProgression = settings.state.autoApplyProgression
            if training.deloadModeActive {
                _ = await training.markActiveSessionDeload()
            }
            if training.data != nil {
                await training.repairMisfiledCheckIns()
                await training.command("progression.generate")
            }
            IOSFolderBackup.shared.catchUp()
            hasStarted = true
        }
        .crashReportPrompt(hasStarted: hasStarted, isBusy: workoutRunning || isShowingOnboarding)
        // As on Android, a running workout keeps the screen on in the whole app, also during
        // the full-screen pause and on other tabs.
        .onAppear { updateIdleTimer() }
        .onChange(of: settings.state.keepScreenOnDuringWorkout) { _, _ in updateIdleTimer() }
        .onChange(of: workoutRunning) { _, _ in updateIdleTimer() }
        // No rest stays on the lock screen without its workout, also after an app restart.
        .onChange(of: training.data.map { $0.activeSession?.id ?? 0 }, initial: true) { _, id in
            guard let id else { return }
            IOSRestTimerLockScreen.shared.reconcile(
                activeSessionID: id == 0 ? nil : id,
                enabled: settings.state.lockScreenRestTimerEnabled
            )
        }
        .onChange(of: settings.state.lockScreenRestTimerEnabled) { _, enabled in
            if !enabled, let id = training.data?.activeSession?.id {
                IOSRestTimerLockScreen.shared.sync(sessionID: id, candidates: [], enabled: false)
            }
        }
        .onChange(of: settings.state.unitSystem) { _, newValue in training.unitSystem = newValue }
        .onChange(of: settings.state.autoApplyProgression) { _, newValue in training.autoApplyProgression = newValue }
        .onChange(of: settings.state.deloadMode) { _, newValue in
            let active = newValue != "NONE"
            training.deloadModeActive = active
            // Switching the mode on must mark a session that is already running. Switching it off
            // must not rewrite history: the durable store only ever escalates to `true`.
            if active {
                Task { _ = await training.markActiveSessionDeload() }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            updateIdleTimer()
            if phase == .active {
                training.refreshAnalytics(
                    timeZoneId: TimeZone.current.identifier,
                    weekStartsSunday: settings.state.weekStart == "SUNDAY"
                )
                // iOS rarely ends the app, so coming back counts as opening it.
                if hasStarted { IOSFolderBackup.shared.catchUp() }
            }
        }
        .environment(\.thrymAppearance, appearance)
        .thrymTheme(theme)
        .preferredColorScheme(preferredColorScheme)
        .safeAreaInset(edge: .top) {
            if let error = training.errorMessage, training.data != nil {
                HStack(alignment: .top, spacing: 12) {
                    Label(error, systemImage: "exclamationmark.triangle")
                        .font(.geist(.callout))
                    Spacer(minLength: 0)
                    Button { training.errorMessage = nil } label: {
                        Image(systemName: "xmark.circle.fill")
                    }
                    .accessibilityLabel("Fehlermeldung schließen")
                }
                .padding()
                .background(.regularMaterial)
            }
        }
    }

    private var appearance: ThrymAppearance {
        ThrymAppearance(rawPreference: settings.state.appearanceStyle)
    }

    private var theme: ThrymTheme {
        ThrymTheme(
            schemeName: settings.state.themeScheme,
            reducedMotion: settings.state.reducedMotion
        )
    }

    private var preferredColorScheme: ColorScheme? {
        settings.state.themeMode == "DARK" ? .dark : settings.state.themeMode == "LIGHT" ? .light : nil
    }

    private var workoutRunning: Bool {
        training.data?.activeSession != nil
    }

    private func updateIdleTimer() {
        UIApplication.shared.isIdleTimerDisabled = scenePhase == .active &&
            workoutRunning &&
            settings.state.keepScreenOnDuringWorkout
    }

    private func finishOnboarding() {
        onboardingCompleted = true
        isShowingOnboarding = false
    }

    @ViewBuilder
    private func trainingContent<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        if training.data != nil {
            content()
        } else if training.isLoading || training.errorMessage == nil {
            ProgressView("Trainingsdaten werden geladen …")
        } else {
            // With large text the way out must stay reachable.
            ViewThatFits(in: .vertical) {
                unavailableContent
                ScrollView { unavailableContent }
            }
        }
    }

    private var unavailableContent: some View {
        ContentUnavailableView {
            Label("Trainingsdaten nicht verfügbar", systemImage: "externaldrive.badge.exclamationmark")
        } description: {
            Text(training.errorMessage ?? String(localized: "Die Trainingsdaten werden geladen."))
            if let copy = training.loadProblem?.offeredCopy {
                Text("Neuester Wiederherstellungspunkt: \(copy.date.formatted(date: .abbreviated, time: .shortened)), \(ilWorkoutCountText(Int(copy.workoutCount)))")
            }
        } actions: {
            if let copy = training.loadProblem?.offeredCopy {
                Button("Diesen Stand wiederherstellen") { Task { await training.restore(copy) } }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("restoreOfferedCopy")
            }
            Button("Erneut versuchen") { Task { await training.reload() } }
            if training.loadProblem?.needsAppUpdate != true {
                Button("Andere Wiederherstellungspunkte und Backup") { training.selectedTab = 4 }
            }
        }
        .disabled(training.isBusy)
    }
}

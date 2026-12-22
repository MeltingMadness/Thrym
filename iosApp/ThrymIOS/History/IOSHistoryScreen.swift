import Shared
import SwiftUI
import UIKit

/// Completed workout history. Active sessions are intentionally excluded so a
/// half-finished workout cannot appear as a completed result or be deleted from
/// this surface.
struct IOSHistoryScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.thrymAppearance) private var appearance

    @State private var searchText = ""
    /// Opened workout details; empty at the root, so the dashboard can return here.
    @State private var path: [Int64] = []
    @State private var dateFilter: IOSHistoryDateFilter = .all
    /// As chosen in the menu; `activePlanID` is what counts.
    @State private var selectedPlanID: Int64?
    @State private var sessionToDelete: ILWorkoutSession?
    @State private var alert: IOSHistoryAlert?
    /// The content has scrolled under the mode switcher, which then gets a bar material.
    @State private var contentScrolled = false
    /// The switcher's own selection, so only its pill animates (see `body`). Nil until the
    /// switcher or the mode changes it; until then the switcher shows the mode, so History opened
    /// in the achievements does not slide the pill over from the workouts.
    @State private var switcherMode: IOSHistoryMode?

    private var hasSearchFilter: Bool {
        !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var activePlanID: Int64? {
        IOSHistoryPlanFilter.active(selectedPlanID, plans: store.data?.trainingPlans ?? [])
    }

    private var hasFilter: Bool { hasSearchFilter || dateFilter != .all || activePlanID != nil }

    private var completedSessions: [ILWorkoutSession] {
        guard let data = store.data else { return [] }
        let now = Date()
        let activePlanID = activePlanID
        return data.workoutSessions
            .filter { session in
                guard session.endTime != nil, dateFilter.includes(session.startDate, now: now) else {
                    return false
                }
                guard let activePlanID else { return true }
                return session.planId == activePlanID
            }
            .filter { session in
                guard !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
                    return true
                }
                return session.iosSearchText(in: data)
                    .localizedCaseInsensitiveContains(searchText.trimmingCharacters(in: .whitespacesAndNewlines))
            }
            .sorted { $0.startTime > $1.startTime }
    }

    private var summary: IOSHistorySummary {
        guard let data = store.data else { return .empty }
        return IOSHistorySummary(sessions: completedSessions, data: data)
    }

    private var availablePlans: [ILTrainingPlan] {
        (store.data?.trainingPlans ?? []).sorted {
            $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending
        }
    }

    private var selectedPlanName: String? {
        guard let activePlanID else { return nil }
        return availablePlans.first(where: { $0.id == activePlanID })?.name
    }

    /// The switcher shows only with the game elements on; without them History is the workouts.
    private var showsModeSwitcher: Bool { settings.state.gamificationEnabled }

    private var mode: IOSHistoryMode {
        store.historyMode.effective(gamificationEnabled: settings.state.gamificationEnabled)
    }

    var body: some View {
        let mode = mode
        NavigationStack(path: $path) {
            content(mode: mode)
            // Search and filters belong to the workouts; the achievements have neither.
            .modifier(IOSHistorySearch(isEnabled: mode == .trainings, text: $searchText))
            .thrymScreenBackground()
            // Outside the list, so it stays reachable when no workout is there or a filter
            // empties the list.
            .safeAreaInset(edge: .top, spacing: 0) {
                if showsModeSwitcher {
                    ThrymModeSwitcher(
                        selection: Binding(get: { switcherMode ?? mode }, set: { switcherMode = $0 }),
                        segments: IOSHistoryMode.segments,
                        accessibilityLabel: String(localized: "Verlaufsbereich")
                    )
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    .padding(.bottom, 8)
                    .background { IOSHistoryModeBarBackground(contentScrolled: contentScrolled) }
                }
            }
            .navigationTitle("Verlauf")
            .toolbar {
                if mode == .trainings {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            Picker("Zeitraum", selection: $dateFilter) {
                                ForEach(IOSHistoryDateFilter.allCases) { filter in
                                    Text(filter.title).tag(filter)
                                }
                            }
                        } label: {
                            Label("Zeitraum", systemImage: "calendar")
                        }
                        .accessibilityLabel("Zeitraum filtern")
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            Button {
                                selectedPlanID = nil
                            } label: {
                                Label("Alle Pläne", systemImage: activePlanID == nil ? "checkmark" : "rectangle.stack")
                            }
                            if !availablePlans.isEmpty {
                                Divider()
                                ForEach(availablePlans) { plan in
                                    Button {
                                        selectedPlanID = plan.id
                                    } label: {
                                        Label(
                                            plan.name,
                                            systemImage: activePlanID == plan.id ? "checkmark" : "rectangle.stack"
                                        )
                                    }
                                }
                            }
                        } label: {
                            Label(selectedPlanName ?? String(localized: "Plan: Alle"), systemImage: "rectangle.stack")
                        }
                        .accessibilityLabel("Plan filtern")
                        .accessibilityValue(selectedPlanName ?? String(localized: "Alle Pläne"))
                    }
                }
            }
            .navigationDestination(for: Int64.self) { sessionID in
                IOSHistoryDetailScreen(sessionID: sessionID)
            }
            .alert(item: $alert) { item in
                Alert(
                    title: Text(item.title),
                    message: Text(item.message),
                    dismissButton: .default(Text("OK"))
                )
            }
            .confirmationDialog(
                "Training löschen?",
                isPresented: Binding(
                    get: { sessionToDelete != nil },
                    set: { if !$0 { sessionToDelete = nil } }
                ),
                titleVisibility: .visible
            ) {
                Button("Training löschen", role: .destructive) {
                    guard let session = sessionToDelete else { return }
                    sessionToDelete = nil
                    delete(session)
                }
                Button("Abbrechen", role: .cancel) { sessionToDelete = nil }
            } message: {
                Text("Alle Sätze, Notizen und Fortschrittsdaten dieses Trainings werden entfernt.")
            }
        }
        // A new plan can get the id of a deleted one and must not inherit its filter.
        .onChange(of: activePlanID) { _, id in
            if id == nil { selectedPlanID = nil }
        }
        // The level card on the dashboard opens History at its root.
        .onChange(of: store.historyRootRequest) { _, _ in
            path.removeAll()
        }
        // The switcher slides its pill with an animation. The mode itself changes without one:
        // inside an animation the navigation bar loses its large title or search field when
        // the search comes back with the workouts.
        .onChange(of: switcherMode) { _, newMode in
            guard let newMode, newMode != mode else { return }
            withoutAnimation { store.historyMode = newMode }
        }
        // The level card or the setting changed the mode; the other mode starts at its top. The
        // pill moves there without sliding, like a mode that was set and not tapped.
        .onChange(of: mode) { _, newMode in
            withoutAnimation { switcherMode = newMode }
            contentScrolled = false
        }
    }

    private func withoutAnimation(_ change: () -> Void) {
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction, change)
    }

    /// The achievements, or the workouts with their loading, error and empty states.
    @ViewBuilder
    private func content(mode: IOSHistoryMode) -> some View {
        if mode == .achievements {
            IOSHistoryAchievements(contentScrolled: $contentScrolled)
        } else if let error = store.errorMessage, store.data == nil {
            ContentUnavailableView(
                "Verlauf nicht verfügbar",
                systemImage: "exclamationmark.triangle",
                description: Text(error)
            )
            .onAppear { contentScrolled = false }
        } else if store.data == nil {
            ProgressView("Verlauf wird geladen …")
                .onAppear { contentScrolled = false }
        } else if completedSessions.isEmpty {
            // Also after a search or filter emptied a scrolled list: nothing is under the switcher.
            ContentUnavailableView(
                !hasFilter ? String(localized: "Noch keine abgeschlossenen Trainings") : String(localized: "Keine passenden Trainings"),
                systemImage: "clock.arrow.circlepath",
                description: Text(
                    !hasFilter
                        ? String(localized: "Abgeschlossene Sessions erscheinen hier. Eine aktive Session bleibt im Training-Bereich.")
                        : String(localized: "Passe Suche oder Filter an.")
                )
            )
            .onAppear { contentScrolled = false }
        } else if appearance == .liquidGlass {
            glassHistoryList
        } else {
            historyList
        }
    }

    private var historyList: some View {
        List {
            Group {
                Section {
                    IOSHistorySummaryCard(summary: summary, unitSystem: settings.state.unitSystem)
                        .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
                        .listRowBackground(Color.clear)
                }

                Section("Abgeschlossen") {
                    ForEach(completedSessions) { session in
                        NavigationLink(value: session.id) {
                            IOSHistorySessionRow(
                                session: session,
                                data: store.data,
                                unitSystem: settings.state.unitSystem
                            )
                        }
                        .accessibilityHint("Öffnet die Details dieses Trainings")
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            ThrymSwipeDeleteButton { sessionToDelete = session }
                        }
                    }
                }
            }
            .thrymListRows()
        }
        .listStyle(.insetGrouped)
        .modifier(IOSScrolledFromTop(isScrolled: $contentScrolled))
    }

    /// Liquid Glass: one glass header per week with mini bars, the trainings of that week
    /// below as glass rows. Search, filters and swipe to delete stay the same.
    private var glassHistoryList: some View {
        List {
            Group {
                ForEach(IOSHistoryWeek.group(visible: completedSessions, all: store.data?.workoutSessions ?? [])) { week in
                    IOSHistoryGlassWeekHeader(week: week)
                        .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 4, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                    ForEach(week.sessions) { session in
                        Button {
                            path.append(session.id)
                        } label: {
                            IOSHistoryGlassRow(session: session, data: store.data, unitSystem: settings.state.unitSystem)
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("Öffnet die Details dieses Trainings")
                        .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 4, trailing: 16))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            ThrymSwipeDeleteButton { sessionToDelete = session }
                        }
                    }
                }
            }
            .thrymListRows()
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .modifier(IOSScrolledFromTop(isScrolled: $contentScrolled))
    }

    private func delete(_ session: ILWorkoutSession) {
        Task { @MainActor in
            let success = await store.command("workout.delete", fields: ["id": session.id])
            guard !success else { return }
            alert = IOSHistoryAlert(
                title: String(localized: "Löschen fehlgeschlagen"),
                message: store.errorMessage ?? String(localized: "Das Training konnte nicht gelöscht werden.")
            )
        }
    }
}

/// Alias kept for callers that use the Android feature's terminology.
struct IOSWorkoutHistoryScreen: View {
    var body: some View { IOSHistoryScreen() }
}

extension IOSHistoryMode {
    /// "Trainings | Erfolge" without counts, the same on Android.
    static var segments: [ThrymModeSegment<IOSHistoryMode>] {
        [
            ThrymModeSegment(mode: .trainings, title: String(localized: "Trainings"), systemImage: "clock.arrow.circlepath"),
            ThrymModeSegment(mode: .achievements, title: String(localized: "Erfolge"), systemImage: "trophy")
        ]
    }
}

/// Behind the mode switcher: clear at the top of the content like the navigation bar, a bar
/// material once rows scroll under it. Before iOS 18 the scroll position is unknown, so the
/// material stays.
private struct IOSHistoryModeBarBackground: View {
    let contentScrolled: Bool

    @Environment(\.thrymAppearance) private var appearance

    private var isVisible: Bool {
        if #available(iOS 18.0, *) { return contentScrolled }
        return true
    }

    var body: some View {
        Group {
            if isVisible {
                switch appearance {
                case .liquidGlass: Rectangle().fill(.ultraThinMaterial)
                case .ember: Rectangle().fill(.bar)
                }
            }
        }
        .animation(.easeOut(duration: 0.15), value: isVisible)
    }
}

/// Reports whether a list or scroll view has left its top, for the bar behind the mode switcher.
struct IOSScrolledFromTop: ViewModifier {
    @Binding var isScrolled: Bool

    func body(content: Content) -> some View {
        if #available(iOS 18.0, *) {
            content.onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.contentOffset.y + geometry.contentInsets.top > 1
            } action: { _, scrolled in
                isScrolled = scrolled
            }
        } else {
            content
        }
    }
}

/// `.searchable` cannot be switched off, so the achievements leave it out entirely. The search
/// text stays in the screen and is back with the workouts.
private struct IOSHistorySearch: ViewModifier {
    let isEnabled: Bool
    @Binding var text: String

    func body(content: Content) -> some View {
        if isEnabled {
            content.searchable(text: $text, prompt: "Training, Notiz oder Übung")
        } else {
            content
        }
    }
}

private struct IOSHistorySummary {
    let sessionCount: Int
    let setCount: Int
    let volumeKg: Double
    let durationSeconds: Int64
    let cardioSets: [ILWorkoutSet]
    let exercises: [ILExercise]

    static let empty = IOSHistorySummary(sessions: [], data: ILTrainingData())

    init(sessions: [ILWorkoutSession], data: ILTrainingData) {
        sessionCount = sessions.count
        durationSeconds = sessions.reduce(into: Int64(0)) { result, session in
            result += session.iosDurationSeconds
        }
        let visibleSets = sessions.flatMap { data.sets(for: $0) }.filter(\.iosVisibleInHistory)
        setCount = visibleSets.count
        volumeKg = visibleSets
            .filter(\.iosCountsAsWorkSet)
            .reduce(0) { $0 + $1.volumeKg }
        cardioSets = visibleSets.filter { $0.cardio != nil }
        exercises = data.exercises
    }

    func cardio(unitSystem: String) -> IOSCardioSummary? {
        IOSCardioSummary(sets: cardioSets, exercises: exercises, unitSystem: unitSystem)
    }
}

private struct IOSHistorySummaryCard: View {
    let summary: IOSHistorySummary
    let unitSystem: String

    private var cardio: IOSCardioSummary? { summary.cardio(unitSystem: unitSystem) }

    var body: some View {
        ThrymCard(title: String(localized: "Zusammenfassung"), subtitle: String(localized: "Gefilterte abgeschlossene Trainings")) {
            // Two columns always fit; four in a row broke the values apart letter by letter.
            LazyVGrid(columns: [GridItem(.flexible(), alignment: .leading), GridItem(.flexible(), alignment: .leading)], alignment: .leading, spacing: 12) {
                metrics
            }
            .accessibilityElement(children: .combine)
            .accessibilityLabel(
                "\(ilWorkoutCountText(summary.sessionCount)), \(ilSetCountText(summary.setCount)), " +
                    "\(IOSWeightFormatter.format(summary.volumeKg, unitSystem: unitSystem)), " +
                    "\(IOSHistoryFormatting.duration(seconds: summary.durationSeconds))" +
                    (cardio.map { ", \($0.namedLine.spoken)" } ?? "")
            )
        }
    }

    @ViewBuilder private var metrics: some View {
        IOSHistoryMetric(title: String(localized: "Trainings"), value: "\(summary.sessionCount)", systemImage: "figure.strengthtraining.traditional")
        IOSHistoryMetric(title: String(localized: "Sätze"), value: "\(summary.setCount)", systemImage: "list.number")
        IOSHistoryMetric(title: String(localized: "Volumen"), value: IOSWeightFormatter.format(summary.volumeKg, unitSystem: unitSystem), systemImage: "scalemass")
        IOSHistoryMetric(title: String(localized: "Zeit"), value: IOSHistoryFormatting.duration(seconds: summary.durationSeconds), systemImage: "timer")
        ForEach(cardio?.figures ?? [], id: \.title) { figure in
            IOSHistoryMetric(title: figure.title, value: figure.value.text, systemImage: "figure.run")
        }
    }
}

private struct IOSHistoryMetric: View {
    let title: String
    let value: String
    let systemImage: String

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(value).font(.geist(.headline).monospacedDigit()).lineLimit(1).minimumScaleFactor(0.7)
                Text(title).font(.geist(.caption)).thrymSecondaryText().lineLimit(1)
            }
        } icon: {
            Image(systemName: systemImage).foregroundStyle(.tint)
        }
    }
}

private struct IOSHistorySessionRow: View {
    let session: ILWorkoutSession
    let data: ILTrainingData?
    let unitSystem: String

    private var planName: String? {
        guard let planID = session.planId else { return nil }
        return data?.trainingPlans.first(where: { $0.id == planID })?.name
    }

    private var visibleSets: [ILWorkoutSet] {
        guard let data else { return [] }
        return data.sets(for: session).filter(\.iosVisibleInHistory)
    }

    private var volumeKg: Double {
        visibleSets.filter(\.iosCountsAsWorkSet).reduce(0) { $0 + $1.volumeKg }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .firstTextBaseline) {
                Text(session.displayName(planName: planName))
                    .font(.geist(.headline))
                    .lineLimit(2)
                Spacer(minLength: 8)
                Text(IOSHistoryFormatting.date(session.startDate))
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .multilineTextAlignment(.trailing)
            }
            HStack(spacing: 14) {
                Label(IOSHistoryFormatting.duration(seconds: session.iosDurationSeconds), systemImage: "timer")
                Label(ilSetCountText(visibleSets.count), systemImage: "list.number")
                if volumeKg > 0 {
                    Label(IOSWeightFormatter.format(volumeKg, unitSystem: unitSystem), systemImage: "scalemass")
                }
            }
            .font(.geist(.caption))
            .thrymSecondaryText()
            if let cardio = IOSCardioSummary(sets: visibleSets, exercises: data?.exercises ?? [], unitSystem: unitSystem) {
                Label(cardio.line.text, systemImage: "figure.run")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(cardio.namedLine.spoken)
            }
            if !session.notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(session.notes)
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .lineLimit(2)
            }
        }
        .padding(.vertical, 4)
    }
}

/// Details for one completed workout, including notes, records and editable
/// set rows. Every mutation is sent to the shared store and the editor only
/// dismisses after the bridge reports durable success.
struct IOSHistoryDetailScreen: View {
    let sessionID: Int64

    @Environment(IOSTrainingStore.self) private var store
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.dismiss) private var dismiss

    @State private var editingSet: ILWorkoutSet?
    @State private var pendingSetDelete: ILWorkoutSet?
    @State private var showNotesEditor = false
    @State private var showNotesDelete = false
    @State private var showSessionDelete = false
    @State private var alert: IOSHistoryAlert?

    private var data: ILTrainingData? { store.data }
    private var session: ILWorkoutSession? {
        data?.workoutSessions.first(where: { $0.id == sessionID && $0.endTime != nil })
    }

    var body: some View {
        Group {
            if let session, let data {
                detail(session: session, data: data)
            } else if store.data == nil {
                ProgressView("Training wird geladen …")
            } else {
                ContentUnavailableView("Training nicht gefunden", systemImage: "questionmark.folder")
            }
        }
        .navigationTitle(session?.displayName(planName: planName) ?? String(localized: "Training"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                sessionActionsMenu
            }
        }
        .sheet(item: $editingSet) { set in
            if set.cardio != nil, let exercise = data?.exercises.first(where: { $0.id == set.exerciseId }) {
                cardioEditor(set: set, exercise: exercise)
            } else {
                IOSHistorySetEditor(
                    set: set,
                    exercise: data?.exercises.first(where: { $0.id == set.exerciseId }),
                    unitSystem: settings.state.unitSystem,
                    isWorking: store.isBusy,
                    intention: store.intention(forSetId: set.id),
                    onSave: { updated, intention in saveSet(updated, intention: intention) },
                    onCancel: { editingSet = nil }
                )
            }
        }
        .sheet(isPresented: $showNotesEditor) {
            if let session {
                IOSSessionNotesEditor(
                    initialNotes: session.notes,
                    isWorking: store.isBusy,
                    onSave: { notes in saveNotes(notes, for: session) },
                    onCancel: { showNotesEditor = false }
                )
            }
        }
        .alert(item: $alert) { item in
            Alert(title: Text(item.title), message: Text(item.message), dismissButton: .default(Text("OK")))
        }
        .confirmationDialog(
            pendingSetDelete?.cardio == nil ? String(localized: "Satz löschen?") : String(localized: "Block löschen"),
            isPresented: Binding(
                get: { pendingSetDelete != nil },
                set: { if !$0 { pendingSetDelete = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button(
                pendingSetDelete?.cardio == nil ? String(localized: "Satz löschen") : String(localized: "Block löschen"),
                role: .destructive
            ) {
                guard let set = pendingSetDelete else { return }
                pendingSetDelete = nil
                deleteSet(set)
            }
            Button("Abbrechen", role: .cancel) { pendingSetDelete = nil }
        } message: {
            if pendingSetDelete?.cardio == nil {
                Text("Der Satz wird dauerhaft aus diesem Training entfernt.")
            } else {
                Text("Der Block wird dauerhaft aus diesem Training entfernt.")
            }
        }
        .confirmationDialog(
            "Training löschen?",
            isPresented: $showSessionDelete,
            titleVisibility: .visible
        ) {
            Button("Training löschen", role: .destructive) {
                deleteSession()
            }
            Button("Abbrechen", role: .cancel) { showSessionDelete = false }
        } message: {
            Text("Alle Sätze, Notizen und Fortschrittsdaten dieses Trainings werden entfernt.")
        }
        .confirmationDialog(
            "Notiz löschen?",
            isPresented: $showNotesDelete,
            titleVisibility: .visible
        ) {
            Button("Notiz löschen", role: .destructive) {
                guard let session else { return }
                showNotesDelete = false
                saveNotes("", for: session)
            }
            Button("Abbrechen", role: .cancel) { showNotesDelete = false }
        } message: {
            Text("Die Notiz wird dauerhaft aus diesem Training entfernt.")
        }
    }

    private var planName: String? {
        guard let planID = session?.planId else { return nil }
        return data?.trainingPlans.first(where: { $0.id == planID })?.name
    }

    private var canDeleteSession: Bool { session?.endTime != nil }

    private var sessionActionsMenu: some View {
        Menu {
            Button(role: .destructive) {
                showSessionDelete = true
            } label: {
                Label("Training löschen", systemImage: "trash")
            }
        } label: {
            Image(systemName: "ellipsis.circle")
        }
        .disabled(!canDeleteSession)
    }

    @ViewBuilder
    private func detail(session: ILWorkoutSession, data: ILTrainingData) -> some View {
        let sessionSets = data.sets(for: session)
            .filter(\.iosVisibleInHistory)
        let groups = IOSHistoryExerciseGroup.groups(of: sessionSets)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                IOSHistoryDetailHeader(
                    session: session,
                    planName: planName,
                    sets: sessionSets,
                    exercises: data.exercises,
                    unitSystem: settings.state.unitSystem,
                    onEditNotes: { showNotesEditor = true },
                    onDeleteNotes: { showNotesDelete = true }
                )

                if groups.isEmpty {
                    ContentUnavailableView("Keine Sätze", systemImage: "list.number", description: Text("Dieses Training enthält keine sichtbaren Sätze."))
                } else {
                    ForEach(groups) { group in
                        IOSHistoryExerciseSection(
                            exercise: data.exercises.first(where: { $0.id == group.exerciseID }),
                            sets: group.sets,
                            records: data.personalRecords.filter { $0.exerciseId == group.exerciseID },
                            unitSystem: settings.state.unitSystem,
                            onEdit: { editingSet = $0 },
                            onDelete: { pendingSetDelete = $0 }
                        )
                    }
                }
            }
            .padding(16)
        }
        .thrymScreenBackground(ember: Color(uiColor: .systemGroupedBackground))
    }

    private func saveSet(_ set: ILWorkoutSet, intention: ILSetIntention) {
        Task { @MainActor in
            let success = await store.saveSet(set, intention: intention)
            if success {
                editingSet = nil
            } else {
                alert = IOSHistoryAlert(title: String(localized: "Satz konnte nicht gespeichert werden"), message: store.errorMessage ?? String(localized: "Bitte prüfe die Werte."))
            }
        }
    }

    private func cardioEditor(set: ILWorkoutSet, exercise: ILExercise) -> some View {
        IOSCardioSetEditor(
            context: IOSCardioSetEditorContext(exercise: exercise, stored: set, unitSystem: settings.state.unitSystem),
            onSave: { block, rpe in
                var updated = set
                updated.cardio = block
                updated.rpe = rpe
                return await store.saveSet(updated)
            }
        )
    }

    private func deleteSet(_ set: ILWorkoutSet) {
        Task { @MainActor in
            let success = await store.command("set.delete", fields: ["id": set.id])
            if !success {
                alert = IOSHistoryAlert(title: String(localized: "Satz konnte nicht gelöscht werden"), message: store.errorMessage ?? String(localized: "Bitte versuche es erneut."))
            }
        }
    }

    private func saveNotes(_ notes: String, for session: ILWorkoutSession) {
        var updated = session
        updated.notes = notes
        Task { @MainActor in
            do {
                let success = await store.command("workout.update", fields: ["session": try store.encoded(updated)])
                if success {
                    showNotesEditor = false
                } else {
                    alert = IOSHistoryAlert(title: String(localized: "Notiz konnte nicht gespeichert werden"), message: store.errorMessage ?? String(localized: "Bitte versuche es erneut."))
                }
            } catch {
                alert = IOSHistoryAlert(title: String(localized: "Notiz konnte nicht gespeichert werden"), message: error.localizedDescription)
            }
        }
    }

    private func deleteSession() {
        showSessionDelete = false
        Task { @MainActor in
            guard let session, session.endTime != nil else { return }
            let success = await store.command("workout.delete", fields: ["id": session.id])
            if success {
                dismiss()
            } else {
                alert = IOSHistoryAlert(title: String(localized: "Training konnte nicht gelöscht werden"), message: store.errorMessage ?? String(localized: "Bitte versuche es erneut."))
            }
        }
    }
}

/// Compatibility name for route wiring that mirrors Android's detail route.
struct IOSWorkoutDetailScreen: View {
    let sessionID: Int64

    var body: some View { IOSHistoryDetailScreen(sessionID: sessionID) }
}

private struct IOSHistoryDetailHeader: View {
    let session: ILWorkoutSession
    let planName: String?
    let sets: [ILWorkoutSet]
    let exercises: [ILExercise]
    let unitSystem: String
    let onEditNotes: () -> Void
    let onDeleteNotes: () -> Void

    private var workSets: [ILWorkoutSet] { sets.filter(\.iosCountsAsWorkSet) }
    private var volumeKg: Double { workSets.reduce(0) { $0 + $1.volumeKg } }

    var body: some View {
        ThrymCard(title: session.displayName(planName: planName), subtitle: IOSHistoryFormatting.date(session.startDate)) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 18) { metrics }
                VStack(alignment: .leading, spacing: 8) { metrics }
            }
            if !session.notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Text(session.notes).font(.geist(.body))
            }
            Button(action: onEditNotes) {
                Label("Notiz bearbeiten", systemImage: "square.and.pencil")
            }
            .buttonStyle(.bordered)
            .accessibilityHint("Öffnet die Notizbearbeitung")
            if !session.notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                Button(role: .destructive, action: onDeleteNotes) {
                    Label("Notiz löschen", systemImage: "trash")
                }
                .buttonStyle(.borderless)
            }
        }
    }

    @ViewBuilder private var metrics: some View {
        let cardio = IOSCardioSummary(sets: sets, exercises: exercises, unitSystem: unitSystem)
        Label(ilSetCountText(sets.count), systemImage: "list.number")
        // Cardio moves no weight: "0 kg" would say nothing.
        if cardio?.isOnlyCardio != true {
            Label(IOSWeightFormatter.format(volumeKg, unitSystem: unitSystem), systemImage: "scalemass")
        }
        if let cardio {
            Label(cardio.line.text, systemImage: "figure.run")
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(cardio.namedLine.spoken)
        }
        Label(IOSHistoryFormatting.duration(seconds: session.iosDurationSeconds), systemImage: "timer")
    }
}

private struct IOSHistoryExerciseSection: View {
    let exercise: ILExercise?
    let sets: [ILWorkoutSet]
    let records: [ILPersonalRecord]
    let unitSystem: String
    let onEdit: (ILWorkoutSet) -> Void
    let onDelete: (ILWorkoutSet) -> Void

    var body: some View {
        ThrymCard(title: exercise?.displayName ?? String(localized: "Übung \(sets.first?.exerciseId ?? 0)"), subtitle: exercise?.categoryDisplayName) {
            if let hint = sets.historyExclusionHint(exerciseName: exercise?.displayName ?? String(localized: "Übung \(sets.first?.exerciseId ?? 0)")) {
                Text(hint).font(.geist(.caption)).thrymSecondaryText()
            }
            if !records.isEmpty {
                VStack(alignment: .leading, spacing: 3) {
                    Label("Persönliche Bestleistungen", systemImage: "rosette")
                        .font(.geist(.subheadline, weight: .semibold))
                    ForEach(records) { record in
                        Text("\(ilRecordTypeText(record.type)): \(ilRecordValueText(type: record.type, value: record.value, unitSystem: unitSystem))")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                }
            }

            ForEach(Array(sets.enumerated()), id: \.element.id) { index, set in
                if let block = set.cardio {
                    IOSHistoryCardioRow(
                        number: index + 1, rpe: set.rpe,
                        line: IOSCardioFormat(exercise: exercise, unitSystem: unitSystem).result(block),
                        onEdit: { onEdit(set) }, onDelete: { onDelete(set) }
                    )
                } else {
                    IOSHistorySetRow(set: set, unitSystem: unitSystem, addedLoad: exercise?.tracksAddedLoad == true, onEdit: { onEdit(set) }, onDelete: { onDelete(set) })
                }
                if set.id != sets.last?.id { Divider() }
            }
        }
    }
}

private struct IOSHistorySetRow: View {
    let set: ILWorkoutSet
    let unitSystem: String
    let addedLoad: Bool
    let onEdit: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text("Satz \(set.setNumber)")
                    .font(.geist(.subheadline, weight: .semibold))
                    .frame(width: 58, alignment: .leading)
            VStack(alignment: .leading, spacing: 2) {
                Text(iosSetValueText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))
                    .font(.geist(.body).monospacedDigit())
                    // The compact "(20 · 20 · 10)" is read with the positions written out.
                    .accessibilityLabel(set.loadParts == nil
                        ? iosSetValueText(set: set, unitSystem: unitSystem, addedLoad: addedLoad)
                        : iosSetValueAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))
                HStack(spacing: 8) {
                    Text(set.iosSetTypeDisplayName)
                    if let rpe = set.rpe, rpe.isFinite {
                        Text("RPE \(IOSHistoryFormatting.number(rpe))")
                    }
                }
                .font(.geist(.caption))
                .thrymSecondaryText()
            }
            Spacer(minLength: 4)
            Menu {
                Button("Bearbeiten", systemImage: "pencil", action: onEdit)
                Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
            } label: {
                Image(systemName: "ellipsis.circle")
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Aktionen für Satz \(set.setNumber)")
        }
        .padding(.vertical, 5)
    }
}

private struct IOSHistoryCardioRow: View {
    let number: Int
    let rpe: Double?
    let line: IOSPlannedSetsLine
    let onEdit: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Block \(number)").font(.geist(.caption, weight: .semibold)).thrymSecondaryText()
                Text(line.unbroken).font(.geist(.body).monospacedDigit()).accessibilityLabel(line.spoken)
                if let rpe, rpe.isFinite {
                    Text("RPE \(IOSHistoryFormatting.number(rpe))").font(.geist(.caption)).thrymSecondaryText()
                }
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 4)
            Menu {
                Button("Block bearbeiten", systemImage: "pencil", action: onEdit)
                Button("Block löschen", systemImage: "trash", role: .destructive, action: onDelete)
            } label: {
                Image(systemName: "ellipsis.circle")
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Aktionen für \(String(localized: "Block \(number)"))")
        }
        .padding(.vertical, 5)
    }
}

private struct IOSHistorySetEditor: View {
    let set: ILWorkoutSet
    /// Bodyweight exercise: the weight field holds the added load or the support.
    let addedLoad: Bool
    /// Whether `weightText` is a load or the support; fixed by the stored weight.
    let weightEntry: IOSWeightEntry
    /// Three weights instead of one: the exercise's switch is on, or the set already stores a
    /// distribution (it stays editable after the switch was turned off). Never for support.
    let usesLoadDistribution: Bool
    let unitSystem: String
    let isWorking: Bool
    let onSave: (ILWorkoutSet, ILSetIntention) -> Void
    let onCancel: () -> Void

    @State private var weightText: String
    @State private var loadInput: IOSLoadPartsInput
    /// `loadInput` as prefilled: a field left as it was keeps the exact kg of `initialLoadParts`.
    private let initialLoadInput: IOSLoadPartsInput
    private let initialLoadParts: ILLoadParts
    @State private var repsText: String
    @State private var rpeText: String
    @State private var intention: ILSetIntention
    /// Weight, reps and RPE as prefilled.
    private let initialTexts: [String]
    private let initialIntention: ILSetIntention
    @State private var errorMessage: String?

    init(set: ILWorkoutSet, exercise: ILExercise?, unitSystem: String, isWorking: Bool, intention: ILSetIntention, onSave: @escaping (ILWorkoutSet, ILSetIntention) -> Void, onCancel: @escaping () -> Void) {
        self.set = set
        addedLoad = exercise?.tracksAddedLoad == true
        weightEntry = IOSWeightEntry(category: exercise?.category ?? "", prefilledKg: set.weightKg)
        usesLoadDistribution = !weightEntry.assistance && (exercise?.usesLoadDistribution == true || set.loadParts != nil)
        // A set without distribution shows its total in "Ladung Mitte".
        initialLoadParts = set.loadParts ?? ILLoadParts(topKg: 0, midKg: set.weightKg, bottomKg: 0)
        initialLoadInput = IOSLoadPartsInput(parts: initialLoadParts, unitSystem: unitSystem)
        _loadInput = State(initialValue: initialLoadInput)
        self.unitSystem = unitSystem
        self.isWorking = isWorking
        self.onSave = onSave
        self.onCancel = onCancel
        _intention = State(initialValue: intention)
        initialIntention = intention
        initialTexts = [
            IOSWeightEntry.text(kilograms: set.weightKg, unitSystem: unitSystem), "\(set.reps)",
            set.rpe.map { IOSNumber.format($0, fractionDigits: 1) } ?? ""
        ]
        _weightText = State(initialValue: initialTexts[0])
        _repsText = State(initialValue: initialTexts[1])
        _rpeText = State(initialValue: initialTexts[2])
    }

    private var hasChanges: Bool {
        [weightText, repsText, rpeText] != initialTexts || loadInput != initialLoadInput || intention != initialIntention
    }

    var body: some View {
        NavigationStack {
            Form {
                Group {
                    Section("Satz \(set.setNumber)") {
                        if usesLoadDistribution {
                            IOSLoadPartsFields(input: $loadInput, unitSystem: unitSystem)
                        } else {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(weightEntry.shortLabel(addedLoad: addedLoad, unitSystem: unitSystem))
                                    .font(.geist(.caption)).thrymSecondaryText()
                                TextField(weightEntry.label(addedLoad: addedLoad), text: $weightText)
                                    .keyboardType(.decimalPad)
                                    .accessibilityLabel(spokenWeightLabel)
                            }
                        }
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Wiederholungen").font(.geist(.caption)).thrymSecondaryText()
                            TextField("Wiederholungen", text: $repsText)
                                .keyboardType(.numberPad)
                                .accessibilityLabel("Wiederholungen")
                        }
                        VStack(alignment: .leading, spacing: 6) {
                            Text("RPE (optional)").font(.geist(.caption)).thrymSecondaryText()
                            TextField("RPE", text: $rpeText)
                                .keyboardType(.decimalPad)
                                .accessibilityLabel("RPE, optional")
                        }
                        Picker("Absicht (optional)", selection: $intention) {
                            ForEach(ILSetIntention.allCases, id: \.self) { value in
                                Text(ilSetIntentionText(value)).tag(value)
                            }
                        }
                        if let errorMessage {
                            Text(errorMessage).foregroundStyle(.red).font(.geist(.footnote))
                        }
                    }
                }
                .thrymListRows()
            }
            .navigationTitle("Satz bearbeiten")
            .navigationBarTitleDisplayMode(.inline)
            .editorDismissal(hasChanges: hasChanges, isBusy: isWorking, onDismiss: onCancel)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Speichern") { save() }
                        .disabled(isWorking)
                }
            }
        }
    }

    private var spokenWeightLabel: String {
        let unit = IOSWeightFormatter.unitLabel(for: unitSystem)
        if weightEntry.assistance { return String(localized: "Unterstützung in \(unit)") }
        return addedLoad ? String(localized: "Zusatzgewicht in \(unit)") : String(localized: "Gewicht in \(unit)")
    }

    private func save() {
        let loadParts = usesLoadDistribution
            ? loadInput.kilograms(unitSystem: unitSystem, unchangedFrom: initialLoadInput, original: initialLoadParts)
            : nil
        let weightKg = usesLoadDistribution
            ? loadParts?.totalKg
            : weightEntry.kilograms(text: weightText, unitSystem: unitSystem)
        guard let weightKg else {
            errorMessage = String(localized: "Bitte gib ein gültiges Gewicht ein.")
            return
        }
        guard let reps = set.iosCorrectedReps(repsText) else {
            errorMessage = String(localized: "Bitte gib eine gültige Wiederholungszahl ein.")
            return
        }
        let rpe: Double?
        if rpeText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            rpe = nil
        } else if let parsed = IOSNumber.parse(rpeText),
                  SetContent.shared.isValidRpe(rpe: KotlinDouble(double: parsed)) || parsed == set.rpe {
            // An imported value outside of the range may stay as it is.
            rpe = parsed
        } else {
            errorMessage = String(localized: "RPE muss zwischen 1 und 10 liegen.")
            return
        }
        var updated = set
        if let loadParts {
            // A set without distribution keeps its plain total unless a field was changed.
            let keepsPlainTotal = set.loadParts == nil && loadInput == initialLoadInput
            updated.weightKg = weightKg
            updated = updated.withLoadParts(keepsPlainTotal ? nil : loadParts)
        } else {
            updated.weightKg = weightKg
        }
        updated.reps = reps
        updated.rpe = rpe
        onSave(updated, intention)
    }
}

private struct IOSSessionNotesEditor: View {
    let initialNotes: String
    let isWorking: Bool
    let onSave: (String) -> Void
    let onCancel: () -> Void

    @State private var notes: String

    init(initialNotes: String, isWorking: Bool, onSave: @escaping (String) -> Void, onCancel: @escaping () -> Void) {
        self.initialNotes = initialNotes
        self.isWorking = isWorking
        self.onSave = onSave
        self.onCancel = onCancel
        _notes = State(initialValue: initialNotes)
    }

    var body: some View {
        NavigationStack {
            TextEditor(text: $notes)
                .padding(12)
                .navigationTitle("Notiz bearbeiten")
                .navigationBarTitleDisplayMode(.inline)
                .editorDismissal(hasChanges: notes != initialNotes, isBusy: isWorking, onDismiss: onCancel)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Speichern") { onSave(notes) }
                            .disabled(isWorking)
                    }
                }
        }
    }
}

private struct IOSHistoryAlert: Identifiable {
    let id = UUID()
    let title: String
    let message: String
}

extension ILWorkoutSession {
    var iosDurationSeconds: Int64 {
        if durationSeconds > 0 { return durationSeconds }
        guard let endTime else { return 0 }
        return max(0, (endTime - startTime) / 1_000)
    }

    func displayName(planName: String?) -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        if let planName, !planName.isEmpty { return planName }
        return String(localized: "Training vom \(IOSHistoryFormatting.date(startDate))")
    }

    func iosSearchText(in data: ILTrainingData) -> String {
        let exerciseText: [String] = data.sets(for: self).compactMap { set -> String? in
            guard let exercise = data.exercises.first(where: { $0.id == set.exerciseId }) else { return nil }
            // Displayed and stored name, so both languages find a built-in exercise.
            return [exercise.displayName, exercise.name, exercise.notes].joined(separator: " ")
        }
        let planName = planId.flatMap { id in data.trainingPlans.first(where: { $0.id == id })?.name }
        return [name, notes, planName ?? "", exerciseText.joined(separator: " ")].joined(separator: " ")
    }
}

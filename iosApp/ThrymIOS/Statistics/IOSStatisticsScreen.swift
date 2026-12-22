import Shared
import SwiftUI

/// Full statistics overview. The exercise rows and trend bins are emitted by
/// shared analytics; this screen only filters and formats them.
struct IOSStatisticsScreen: View {
    @Environment(IOSTrainingStore.self) private var store
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var searchText = ""
    @State private var muscleFilter = "ALL"
    @State private var selectedMuscleVolumeWeek: ILTrainingWeeklyMuscleVolume?
    @State private var isMuscleVolumeLoading = false
    @State private var muscleVolumeError: String?
    @State private var rollingVolume: ILTrainingRollingVolume?
    @State private var rollingVolumeError: String?
    /// Plan filter of the rolling volume; deliberately not remembered across launches.
    @State private var rollingVolumeFilter: ILRollingVolumeFilter = .all
    /// Period and main figure of the rolling volume: a local setting, not part of the backup.
    @AppStorage("thrym.statistics.rollingVolume.range") private var rollingVolumeRangeRaw = ILRollingVolumeRange.days30.rawValue
    @AppStorage("thrym.statistics.rollingVolume.mode") private var rollingVolumeModeRaw = ILRollingVolumeMode.perWeek.rawValue

    private var weekStartsSunday: Bool {
        settings.state.weekStart.uppercased() == "SUNDAY"
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                if let analytics = store.analytics {
                    statisticsContent(analytics)
                } else {
                    ContentUnavailableView {
                        Label("Statistiken nicht verfügbar", systemImage: "chart.xyaxis.line")
                    } description: {
                        Text(store.errorMessage ?? String(localized: "Die Trainingsdaten werden noch ausgewertet."))
                    }
                    .frame(maxWidth: .infinity, minHeight: 420)
                    .padding(20)
                }
            }
            .thrymScreenBackground(ember: Color(uiColor: .systemGroupedBackground))
            .navigationTitle("Statistiken")
            .navigationBarTitleDisplayMode(.large)
            .searchable(text: $searchText, prompt: "Übungen suchen")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Schließen") { dismiss() }
                        .thrymToolbarDismiss()
                }
                ToolbarItem(placement: .topBarTrailing) {
                    filterMenu
                }
            }
            .refreshable {
                store.refreshAnalytics(
                    timeZoneId: TimeZone.current.identifier,
                    weekStartsSunday: weekStartsSunday
                )
                loadMuscleVolumeWeek(
                    selectedMuscleVolumeWeek?.weekStart ?? store.analytics?.currentWeekStart
                )
                loadRollingVolume()
            }
            .navigationDestination(for: Int64.self) { exerciseId in
                IOSExerciseStatisticsScreen(exerciseId: exerciseId)
            }
        }
        .task(id: settings.state.weekStart) {
            store.refreshAnalytics(
                timeZoneId: TimeZone.current.identifier,
                weekStartsSunday: weekStartsSunday
            )
            selectedMuscleVolumeWeek = nil
            muscleVolumeError = nil
            loadMuscleVolumeWeek(store.analytics?.currentWeekStart)
            loadRollingVolume()
        }
        .onChange(of: rollingVolumeFilter) { _, _ in
            loadRollingVolume()
        }
        .onChange(of: store.analytics?.currentWeekStart) { _, currentWeekStart in
            guard selectedMuscleVolumeWeek == nil else { return }
            loadMuscleVolumeWeek(currentWeekStart)
        }
        .onChange(of: store.data) { _, _ in
            // Keep the selected historical week in sync after a finished
            // workout, set edit, or imported snapshot even when the week start
            // itself did not change.
            loadMuscleVolumeWeek(
                selectedMuscleVolumeWeek?.weekStart ?? store.analytics?.currentWeekStart
            )
            loadRollingVolume()
        }
    }

    @ViewBuilder
    private func statisticsContent(_ analytics: ILTrainingAnalytics) -> some View {
        let unitSystem = settings.state.unitSystem
        let weekly = selectedMuscleVolumeWeek
        let cardioSets = store.cardioSets()

        // Only the exercises are built lazily: with the cards above, whose heights differ a lot and
        // change once their data is loaded, SwiftUI could end up correcting the scroll position
        // forever.
        VStack(alignment: .leading, spacing: 16) {
            IOSStatisticsSummary(
                analytics: analytics,
                trend: store.readiness?.trainingTrend
            )

            IOSStatisticsTrainingTrendCard(trend: store.readiness?.trainingTrend)

            IOSWeeklyVolumeTrendCard(
                bins: analytics.weeklyVolume,
                unitSystem: unitSystem
            )

            if !cardioSets.isEmpty {
                IOSCardioWeeksCard(weeks: CardioFigures.shared.weeks(
                    sets: cardioSets,
                    todayEpochDay: IOSRecognition.epochDay(Date()),
                    weekStart: IOSRecognition.weekStart(settings.state.weekStart),
                    weekCount: CardioFigures.shared.DEFAULT_WEEKS
                ))
            }

            IOSRollingVolumeCard(
                result: rollingVolume,
                errorMessage: rollingVolumeError,
                filter: $rollingVolumeFilter,
                range: rollingVolumeRange,
                mode: rollingVolumeMode,
                unitSystem: unitSystem,
                onRetry: loadRollingVolume
            )

            ThrymWeeklyMuscleVolumeCard(
                title: String(localized: "Muskelvolumen"),
                subtitle: weekly.map { $0.weekStart == $0.currentWeekStart
                    ? String(localized: "Vollständige aktuelle Woche · MEV · MAV · MRV")
                    : String(localized: "Vollständige ausgewählte Woche · MEV · MAV · MRV")
                } ?? String(localized: "Vollständige aktuelle Woche · MEV · MAV · MRV"),
                rows: (weekly?.volumes ?? analytics.muscleVolumes).map { volume in
                    ThrymWeeklyMuscleVolume(
                        id: volume.id,
                        title: ILMuscleGroups.displayName(volume.muscleGroup),
                        weeklySets: volume.weeklySets,
                        minimumSets: volume.mev,
                        targetSets: volume.mav,
                        maximumSets: volume.mrv
                    )
                },
                initiallyExpanded: true,
                emptyMessage: String(localized: "Noch keine Muskelvolumenwerte verfügbar"),
                weekStart: weekly?.weekStart ?? analytics.currentWeekStart,
                currentWeekStart: weekly?.currentWeekStart ?? analytics.currentWeekStart,
                completedWorkoutCount: weekly?.completedWorkoutCount ?? analytics.workoutsThisWeek,
                isLoading: isMuscleVolumeLoading,
                errorMessage: muscleVolumeError,
                onRetry: {
                    loadMuscleVolumeWeek(weekly?.weekStart ?? analytics.currentWeekStart)
                },
                onPreviousWeek: {
                    guard let previous = ilAnalyticsShiftedWeekStart(
                        weekly?.weekStart ?? analytics.currentWeekStart,
                        weeks: -1
                    ) else { return }
                    loadMuscleVolumeWeek(previous)
                },
                onNextWeek: {
                    guard let next = ilAnalyticsShiftedWeekStart(
                        weekly?.weekStart ?? analytics.currentWeekStart,
                        weeks: 1
                    ) else { return }
                    loadMuscleVolumeWeek(next)
                }
            )

            IOSStatisticsVolumeExplanation()

            IOSStatisticsRecentRecords(records: analytics.recentRecords, unitSystem: unitSystem)

            Text("Übungen")
                .font(.geist(.title2, weight: .bold))
                .padding(.top, 4)

            let exercises = filteredExercises(analytics)
            let cardioExercises = filteredCardioExercises(cardioSets)
            if exercises.isEmpty, cardioExercises.isEmpty {
                Text("Keine Übung mit dieser Auswahl gefunden.")
                    .font(.geist(.body))
                    .thrymSecondaryText()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, 16)
            } else {
                LazyVStack(alignment: .leading, spacing: 16) {
                    ForEach(exercises) { exercise in
                        NavigationLink(value: exercise.exerciseId) {
                            IOSExerciseStatisticsRow(
                                exercise: exercise,
                                exerciseName: exerciseName(for: exercise),
                                muscleName: muscleName(for: exercise.exerciseId),
                                addedLoad: store.data?.exercises.first(where: { $0.id == exercise.exerciseId })?.tracksAddedLoad == true,
                                unitSystem: unitSystem
                            )
                        }
                        .buttonStyle(.plain)
                    }
                    ForEach(cardioExercises) { exercise in
                        NavigationLink(value: exercise.id) {
                            IOSCardioStatisticsRow(
                                exercise: exercise,
                                stats: CardioFigures.shared.exercise(
                                    sets: cardioSets.filter { $0.exerciseId == exercise.id },
                                    profile: CardioProfile.companion.forExercise(storedName: exercise.name)
                                ),
                                unitSystem: unitSystem
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private func loadMuscleVolumeWeek(_ requestedWeekStart: String?) {
        guard let requestedWeekStart else { return }
        isMuscleVolumeLoading = true
        muscleVolumeError = nil

        let result = store.weeklyMuscleVolume(
            for: requestedWeekStart,
            timeZoneId: TimeZone.current.identifier,
            weekStartsSunday: weekStartsSunday
        )
        selectedMuscleVolumeWeek = result
        if result == nil {
            muscleVolumeError = store.weeklyMuscleVolumeError ?? String(localized: "Wochenvolumen konnte nicht geladen werden.")
        }
        isMuscleVolumeLoading = false
    }

    private var rollingVolumeRange: Binding<ILRollingVolumeRange> {
        Binding(
            get: { ILRollingVolumeRange(rawValue: rollingVolumeRangeRaw) ?? .days30 },
            set: { rollingVolumeRangeRaw = $0.rawValue }
        )
    }

    private var rollingVolumeMode: Binding<ILRollingVolumeMode> {
        Binding(
            get: { ILRollingVolumeMode(rawValue: rollingVolumeModeRaw) ?? .perWeek },
            set: { rollingVolumeModeRaw = $0.rawValue }
        )
    }

    /// Asks shared for every window of the current plan filter. A plan that is no longer
    /// offered (deleted, no finished workout) falls back to all plans instead of an empty card.
    private func loadRollingVolume() {
        var result = store.rollingVolume(filter: rollingVolumeFilter)
        if let current = result, rollingVolumeFilter != .all,
           !current.planOptions.contains(where: { $0.filter == rollingVolumeFilter }) {
            result = store.rollingVolume(filter: .all)
            rollingVolumeFilter = .all
        }
        rollingVolume = result
        rollingVolumeError = result == nil
            ? store.rollingVolumeError ?? String(localized: "Das rollierende Volumen konnte nicht berechnet werden.")
            : nil
    }

    private func filteredExercises(_ analytics: ILTrainingAnalytics) -> [ILExerciseAnalytics] {
        let normalizedQuery = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return analytics.exerciseStatistics.filter { exercise in
            // Match the displayed name and the stored one, like the exercise library.
            let names = [exerciseName(for: exercise), exercise.exerciseName ?? ""]
            let matchesSearch = normalizedQuery.isEmpty || names.contains { $0.lowercased().contains(normalizedQuery) }
            let matchesMuscle = muscleFilter == "ALL" || muscleName(for: exercise.exerciseId) == muscleFilter
            return matchesSearch && matchesMuscle
        }
    }

    /// Cardio belongs to no muscle, so a muscle filter leaves it out.
    private func filteredCardioExercises(_ sets: [CardioSetRecord]) -> [ILExercise] {
        guard muscleFilter == "ALL" else { return [] }
        let recorded = Self.countedCardioExerciseIDs(sets)
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return (store.data?.exercises ?? [])
            .filter { recorded.contains($0.id) }
            .filter { exercise in
                query.isEmpty || [exercise.displayName, exercise.name].contains { $0.lowercased().contains(query) }
            }
            .sortedByDisplayName()
    }

    /// The exercises with a block that counts toward their history; one only logged as a
    /// replacement kept separate has no figures to show.
    static func countedCardioExerciseIDs(_ sets: [CardioSetRecord]) -> Set<Int64> {
        Set(sets.filter(\.countsForExerciseHistory).map(\.exerciseId))
    }

    private func muscleName(for exerciseId: Int64) -> String {
        store.data?.exercises.first(where: { $0.id == exerciseId })?.primaryMuscleGroupDisplayName ?? ""
    }

    private func exerciseName(for exercise: ILExerciseAnalytics) -> String {
        ilExerciseDisplayName(id: exercise.exerciseId, storedName: exercise.exerciseName, in: store.data)
            ?? String(localized: "Übung \(exercise.exerciseId)")
    }

    private var filterMenu: some View {
        Menu {
            Button {
                muscleFilter = "ALL"
            } label: {
                Label("Alle Muskeln", systemImage: muscleFilter == "ALL" ? "checkmark" : "")
            }

            ForEach(availableMuscles, id: \.self) { muscle in
                Button {
                    muscleFilter = muscle
                } label: {
                    Label(muscle, systemImage: muscleFilter == muscle ? "checkmark" : "")
                }
            }
        } label: {
            Label("Filter", systemImage: "line.3.horizontal.decrease.circle")
        }
        .accessibilityLabel("Übungsfilter")
    }

    private var availableMuscles: [String] {
        let muscles = store.data?.exercises
            .filter { !$0.isArchived }
            .map(\.primaryMuscleGroupDisplayName) ?? []
        return Array(Set(muscles)).sorted()
    }
}

private struct IOSStatisticsSummary: View {
    let analytics: ILTrainingAnalytics
    let trend: ILTrainingTrendAssessment?

    var body: some View {
        ThrymCard(
            title: String(localized: "Überblick"),
            subtitle: String(localized: "Trainingstrend: \(ilTrendStatusText(trend?.status ?? .insufficientData))")
        ) {
            HStack(alignment: .center, spacing: 16) {
                ThrymMetricRing(
                    title: String(localized: "Trainingstrend"),
                    value: ringValue,
                    progress: ringScore.map { Double($0) / 100.0 },
                    unit: ringScore == nil ? nil : "/100",
                    accent: readinessAccent,
                    unknownLabel: String(localized: "Nicht genug Daten")
                )

                VStack(alignment: .leading, spacing: 10) {
                    summaryMetric(String(localized: "Woche"), ilWorkoutCountText(analytics.workoutsThisWeek))
                    summaryMetric(String(localized: "Monat"), ilWorkoutCountText(analytics.workoutsThisMonth))
                    if let last = ilAnalyticsDateText(analytics.lastSessionDate) {
                        summaryMetric(String(localized: "Letztes Training"), last)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }

    private var ringScore: Int? { trend?.trainingIndex }

    private var ringValue: String? { ringScore.map { String($0) } }

    private var readinessAccent: ThrymTheme.Accent {
        switch trend?.status ?? .insufficientData {
        case .singleExerciseDecline, .multipleExerciseDecline: return .warning
        case .noNotableStrain: return .success
        case .insufficientData, .unknown: return .secondary
        }
    }

    private func summaryMetric(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.geist(.caption))
                .thrymSecondaryText()
            Text(value)
                .font(.geist(.body, weight: .semibold))
        }
    }
}

private struct IOSExerciseStatisticsRow: View {
    let exercise: ILExerciseAnalytics
    let exerciseName: String
    let muscleName: String
    /// Only the added load is known: reps instead of a 1RM.
    let addedLoad: Bool
    let unitSystem: String

    private var latest: ILExerciseAnalyticsSession? { exercise.sessions.last }

    var body: some View {
        ThrymCard(tone: .standard) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(exerciseName)
                        .font(.geist(.headline))
                        .foregroundStyle(.primary)
                    Text([muscleName, ilSessionCountText(exercise.sessions.count)].filter { !$0.isEmpty }.joined(separator: " · "))
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }
                Spacer(minLength: 8)
                if let latest {
                    VStack(alignment: .trailing, spacing: 4) {
                        Text(addedLoad ? String(localized: "\(latest.maxReps) Wdh.") : ilWeightText(latest.maxE1rmKg, unitSystem: unitSystem))
                            .font(.geist(.body, weight: .semibold))
                        Text(addedLoad ? "Zuletzt erfasst" : "e1RM zuletzt")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                }
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
        }
    }
}

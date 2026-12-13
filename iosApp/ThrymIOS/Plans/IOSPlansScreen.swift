import SwiftUI

/// Native plan and meta-plan entry point. All rows are rendered directly from
/// the shared Codable DTO graph and all mutations go through the shared store.
struct IOSPlansScreen: View {
    enum SectionMode: String, CaseIterable, Identifiable {
        case plans
        case metaPlans

        var id: String { rawValue }
        var title: String { self == .plans ? String(localized: "Pläne") : String(localized: "Meta-Pläne") }
        var systemImage: String { self == .plans ? "list.bullet.rectangle.portrait" : "rectangle.stack" }
    }

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.thrymTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var mode: SectionMode = .plans
    @State private var editor: IOSPlansEditorPresentation?
    @State private var exerciseLibrary: IOSExerciseLibraryPresentation?
    @State private var pendingDelete: IOSPlansDeleteRequest?
    /// Lives here, so it outlasts a change of the tab or of the mode.
    @State private var expansion = IOSMetaPlanExpansion()
    @State private var isStarting = false
    private let unitSystem: String

    init(unitSystem: String = "METRIC") {
        self.unitSystem = unitSystem
    }

    private var data: ILTrainingData? { store.data }

    var body: some View {
        NavigationStack {
            Group {
                if let error = store.errorMessage, data == nil {
                    ContentUnavailableView(
                        "Trainingsdaten nicht verfügbar",
                        systemImage: "externaldrive.badge.exclamationmark",
                        description: Text(error)
                    )
                } else {
                    planList
                }
            }
            .thrymScreenBackground()
            .navigationTitle("Pläne")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        editor = mode == .plans ? .plan(nil) : .metaPlan(nil)
                    } label: {
                        Label("Neu", systemImage: "plus")
                    }
                    .accessibilityHint(mode == .plans ? String(localized: "Neuen Trainingsplan anlegen") : String(localized: "Neuen Meta-Plan anlegen"))
                }
            }
            .overlay(alignment: .bottom) {
                if isStarting {
                    ProgressView("Training wird gestartet …")
                        .padding(.horizontal, 18)
                        .padding(.vertical, 12)
                        .background(.regularMaterial, in: Capsule())
                        .padding(.bottom, 12)
                }
            }
        }
        .sheet(item: $editor) { destination in
            NavigationStack {
                switch destination {
                case .plan(let id):
                    IOSPlanEditorScreen(planID: id, unitSystem: unitSystem)
                case .metaPlan(let id):
                    IOSMetaPlanEditorScreen(metaPlanID: id)
                }
            }
        }
        // The library brings its own NavigationStack.
        .sheet(item: $exerciseLibrary) { _ in
            IOSExerciseLibraryScreen()
        }
        .confirmationDialog(
            pendingDelete.map { String(localized: "\($0.title) löschen?") } ?? String(localized: "Löschen?"),
            isPresented: Binding(
                get: { pendingDelete != nil },
                set: { if !$0 { pendingDelete = nil } }
            ),
            titleVisibility: .visible,
            presenting: pendingDelete
        ) { request in
            switch request {
            case .plan(let plan):
                Button("Löschen", role: .destructive) {
                    Task { await store.command("plan.delete", fields: ["id": plan.id]) }
                }
                Button("Abbrechen", role: .cancel) {}
            case .metaPlan(let entry):
                IOSMetaPlanDeleteActions(entry: entry) { withPlans in
                    Task { await store.deleteMetaPlan(id: entry.id, withPlans: withPlans) }
                }
            }
        } message: { request in
            switch request {
            case .plan(let plan):
                let general = String(localized: "Dieser Vorgang kann nicht rückgängig gemacht werden. Zugehörige Trainingsdaten bleiben erhalten.")
                Text([store.planOverview.rotationDeleteHint(planID: plan.id), general].compactMap { $0 }.joined(separator: " "))
            case .metaPlan(let entry):
                Text(entry.deleteMessage)
            }
        }
    }

    @ViewBuilder
    private var planList: some View {
        let overview = store.planOverview
        List {
            Group {
            Section {
                ThrymModeSwitcher(
                    selection: $mode,
                    segments: SectionMode.allCases.map { section in
                        ThrymModeSegment(
                            mode: section,
                            title: section.title,
                            systemImage: section.systemImage,
                            count: section == .plans ? overview.freePlans.count : overview.metaPlans.count
                        )
                    },
                    accessibilityLabel: String(localized: "Planbereich")
                )
                .listRowInsets(EdgeInsets())
                .listRowBackground(Color.clear)
                .listRowSeparator(.hidden)
            }

            // Labelled, not a bare icon next to "Neu": the library is where exercises are
            // created and edited.
            Section {
                Button {
                    exerciseLibrary = IOSExerciseLibraryPresentation()
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "figure.strengthtraining.traditional")
                            .font(.title3)
                            .foregroundStyle(Color.accentColor)
                            .frame(width: 32)
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Übungsbibliothek").font(.geist(.headline)).foregroundStyle(.primary)
                            Text("Übungen suchen, anlegen und bearbeiten").font(.geist(.caption)).thrymSecondaryText()
                        }
                        Spacer(minLength: 6)
                        Image(systemName: "chevron.right")
                            .font(.caption.weight(.semibold))
                            .thrymSecondaryText()
                    }
                    .frame(minHeight: 48)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isButton)
            }

            if let error = store.errorMessage {
                Section {
                    Label(error, systemImage: "exclamationmark.triangle")
                        .foregroundStyle(.orange)
                        .font(.geist(.footnote))
                }
            }

            if mode == .plans {
                let plans = overview.freePlans
                if plans.isEmpty, overview.memberPlanCount == 0 {
                    ContentUnavailableView("Noch keine Pläne", systemImage: "list.bullet.rectangle", description: Text("Lege einen Trainingsplan an, um Übungen und Ziele zu speichern."))
                        .listRowBackground(Color.clear)
                }
                if !plans.isEmpty {
                    Section {
                        ForEach(plans) { plan in
                            IOSPlanListRow(
                                plan: plan,
                                exerciseCount: exerciseCount(of: plan),
                                onOpen: { editor = .plan(plan.id) },
                                onStart: { Task { await start { await store.startWorkout(name: plan.name, planId: plan.id) } } },
                                onDelete: { pendingDelete = .plan(plan) }
                            )
                        }
                    }
                }
                if overview.memberPlanCount > 0 {
                    Section { memberPlansLink(count: overview.memberPlanCount) }
                }
            } else if overview.metaPlans.isEmpty {
                ContentUnavailableView("Noch keine Meta-Pläne", systemImage: "rectangle.stack", description: Text("Bündele mehrere Trainingspläne zu einer wiederholbaren Rotation."))
                    .listRowBackground(Color.clear)
            } else {
                ForEach(overview.metaPlans) { entry in
                    IOSMetaPlanCard(
                        entry: entry,
                        isExpanded: expansion.isExpanded(entry, of: overview.metaPlans),
                        isBusy: isStarting || store.isBusy,
                        exerciseCount: exerciseCount,
                        onToggle: { expansion.toggle(entry, of: overview.metaPlans) },
                        onEdit: { editor = .metaPlan(entry.id) },
                        onDelete: { pendingDelete = .metaPlan(entry) },
                        onStartWorkout: { workout in
                            Task { await start { await store.startWorkout(workout, of: entry.plan) } }
                        },
                        onEditWorkout: { editor = .plan($0.id) },
                        onDeleteWorkout: { pendingDelete = .plan($0) }
                    )
                }
            }
            }
            .thrymListRows()
        }
        .listStyle(.insetGrouped)
        .refreshable { await Task.yield() }
    }

    /// Says where the plans are that this list leaves out, and leads there.
    private func memberPlansLink(count: Int) -> some View {
        Button {
            withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy(duration: 0.28)) { mode = .metaPlans }
        } label: {
            HStack(spacing: 12) {
                Text("\(count) Pläne in Meta-Plänen")
                    .font(.geist(.subheadline))
                Spacer(minLength: 6)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .accessibilityHidden(true)
            }
            .thrymSecondaryText()
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityHint("Wechselt zu den Meta-Plänen")
    }

    private func exerciseCount(of plan: ILTrainingPlan) -> Int {
        data?.planExercises.filter { $0.planId == plan.id }.count ?? 0
    }

    private func start(_ startWorkout: () async -> Bool) async {
        guard !isStarting else { return }
        isStarting = true
        defer { isStarting = false }
        _ = await startWorkout()
    }
}

private enum IOSPlansEditorPresentation: Identifiable {
    case plan(Int64?)
    case metaPlan(Int64?)

    var id: String {
        switch self {
        case .plan(let id): "plan-\(id.map(String.init) ?? "new")"
        case .metaPlan(let id): "meta-\(id.map(String.init) ?? "new")"
        }
    }
}

private struct IOSExerciseLibraryPresentation: Identifiable {
    let id = UUID()
}

private enum IOSPlansDeleteRequest {
    case plan(ILTrainingPlan)
    case metaPlan(IOSMetaPlanEntry)

    var title: String {
        switch self {
        case .plan(let plan): plan.name
        case .metaPlan(let entry): entry.plan.name
        }
    }
}

private struct IOSPlanListRow: View {
    let plan: ILTrainingPlan
    let exerciseCount: Int
    let onOpen: () -> Void
    let onStart: () -> Void
    let onDelete: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: 12) {
                Image(systemName: "list.bullet.rectangle.portrait")
                    .font(.title3)
                    .foregroundStyle(.tint)
                    .frame(width: 28)

                VStack(alignment: .leading, spacing: 4) {
                    Text(plan.name)
                        .font(.geist(.body, weight: .semibold))
                        .foregroundStyle(.primary)
                    Text(ilExerciseCountText(exerciseCount))
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                }

                Spacer(minLength: 8)
                Menu {
                    Button("Training starten", systemImage: "play.fill", action: onStart)
                    Button("Bearbeiten", systemImage: "pencil", action: onOpen)
                    Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
                } label: {
                    Image(systemName: "ellipsis.circle")
                        .font(.title3)
                        .thrymSecondaryText()
                }
                .accessibilityLabel("Aktionen für \(plan.name)")
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            ThrymSwipeDeleteButton(action: onDelete)
        }
    }
}

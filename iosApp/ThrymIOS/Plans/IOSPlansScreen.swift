import Shared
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
    @State private var programSheet: IOSProgramSheet?
    @State private var categoryRequest: IOSPlanCategoryRequest?
    @State private var categoryRename: IOSPlanCategoryRenameRequest?
    /// Lives here, so it outlasts a change of the tab or of the mode.
    @State private var expansion = IOSMetaPlanExpansion()
    @State private var isStarting = false
    @State private var path: [IOSPlansRoute] = []
    /// The list scrolls to this row once it is on screen again.
    @State private var revealed: IOSPlansRowID?
    private let unitSystem: String

    init(unitSystem: String = "METRIC") {
        self.unitSystem = unitSystem
    }

    private var data: ILTrainingData? { store.data }

    var body: some View {
        NavigationStack(path: $path) {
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
                    Menu {
                        Button("Aus Vorlage", systemImage: "square.grid.2x2") { path = [.templates] }
                        if mode == .plans {
                            Button("Leerer Plan", systemImage: "list.bullet.rectangle.portrait") { editor = .plan(nil) }
                        } else {
                            Button("Selbst zusammenstellen", systemImage: "rectangle.stack") { editor = .metaPlan(nil) }
                        }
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
            .navigationDestination(for: IOSPlansRoute.self) { route in
                switch route {
                case .templates:
                    IOSPlanTemplatesScreen()
                case .template(let id):
                    if let template = PlanTemplateCatalog.shared.find(id: id) {
                        IOSPlanTemplatePreviewScreen(template: template, unitSystem: unitSystem, onAdded: show)
                    }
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
        .sheet(item: $programSheet) { IOSProgramSheetContent(sheet: $0, unitSystem: unitSystem) }
        .sheet(item: $categoryRequest) { request in
            IOSPlanCategorySheet(request: request) { category in
                guard await store.setCategory(category, of: request.kind, id: request.entryID) else { return false }
                // The entry may have moved out of sight.
                if !IOSPlanCategories.isSame(category, request.current) {
                    revealed = request.kind == .plan ? .plan(request.entryID) : .metaPlan(request.entryID)
                }
                return true
            }
        }
        .sheet(item: $categoryRename) { IOSPlanCategoryRenameSheet(request: $0) }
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

    private var planList: some View {
        ScrollViewReader { proxy in
            planRows
                .task(id: revealed) {
                    guard let revealed else { return }
                    // The new row is laid out only after the templates have left the screen.
                    try? await Task.sleep(for: .milliseconds(350))
                    withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy(duration: 0.28)) {
                        proxy.scrollTo(revealed, anchor: .top)
                    }
                    self.revealed = nil
                }
        }
    }

    @ViewBuilder
    private var planRows: some View {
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
            // created and edited, the templates are the quickest way to a first plan.
            Section {
                IOSPlansEntryRow(
                    systemImage: "figure.strengthtraining.traditional",
                    title: String(localized: "Übungsbibliothek"),
                    subtitle: String(localized: "Übungen suchen, anlegen und bearbeiten")
                ) { exerciseLibrary = IOSExerciseLibraryPresentation() }
                IOSPlansEntryRow(
                    systemImage: "square.grid.2x2",
                    title: String(localized: "Vorlagen entdecken"),
                    subtitle: String(localized: "Fertige Programme ansehen und hinzufügen")
                ) { path = [.templates] }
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
                let groups = IOSPlanCategories.groups(plans, category: \.category)
                ForEach(groups, id: \.name) { group in
                    if IOSPlanCategories.showsHeadings(groups) {
                        Section { planRows(group.entries, of: plans) } header: {
                            IOSPlanCategoryHeading(name: group.name) { rename($0, of: .plan, in: plans.map(\.category)) }
                        }
                    } else {
                        Section { planRows(group.entries, of: plans) }
                    }
                }
                if overview.memberPlanCount > 0 {
                    Section { memberPlansLink(count: overview.memberPlanCount) }
                }
            } else if overview.metaPlans.isEmpty {
                ContentUnavailableView {
                    Label("Noch keine Meta-Pläne", systemImage: "rectangle.stack")
                } description: {
                    Text("Bündele mehrere Trainingspläne zu einer wiederholbaren Rotation.")
                } actions: {
                    Button { path = [.templates] } label: { Text("Vorlagen entdecken").frame(minHeight: 32) }
                        .buttonStyle(.borderedProminent).thrymButtonText()
                    Button { editor = .metaPlan(nil) } label: { Text("Selbst zusammenstellen").frame(minHeight: 32) }
                        .buttonStyle(.bordered).thrymAccentText()
                }
                .listRowBackground(Color.clear)
            } else {
                let programs = store.programs(of: overview.metaPlans)
                let groups = IOSPlanCategories.groups(overview.metaPlans, category: \.plan.category)
                ForEach(groups, id: \.name) { group in
                    ForEach(group.entries) { entry in
                        metaPlanCard(
                            entry,
                            of: overview.metaPlans,
                            program: programs[entry.id],
                            heading: IOSPlanCategories.showsHeadings(groups) && entry.id == group.entries.first?.id
                                ? IOSPlanCategoryHeading(name: group.name) {
                                    rename($0, of: .metaPlan, in: overview.metaPlans.map(\.plan.category))
                                }
                                : nil
                        )
                    }
                }
            }
            }
            .thrymListRows()
        }
        .listStyle(.insetGrouped)
        .refreshable { await Task.yield() }
    }

    private func planRows(_ group: [ILTrainingPlan], of plans: [ILTrainingPlan]) -> some View {
        ForEach(group) { plan in
            IOSPlanListRow(
                plan: plan,
                exerciseCount: exerciseCount(of: plan),
                onOpen: { editor = .plan(plan.id) },
                onStart: { Task { await start { await store.requestWorkoutStart(name: plan.name, planId: plan.id) } } },
                onCategory: {
                    categoryRequest = IOSPlanCategoryRequest(
                        kind: .plan, entryID: plan.id, entryName: plan.name, current: plan.category,
                        existing: IOSPlanCategories.names(plans.map(\.category))
                    )
                },
                onDelete: { pendingDelete = .plan(plan) }
            )
            .id(IOSPlansRowID.plan(plan.id))
        }
    }

    private func metaPlanCard(
        _ entry: IOSMetaPlanEntry,
        of metaPlans: [IOSMetaPlanEntry],
        program: IOSMetaPlanProgram?,
        heading: IOSPlanCategoryHeading?
    ) -> some View {
        IOSMetaPlanCard(
            entry: entry,
            heading: heading,
            program: program,
            isExpanded: expansion.isExpanded(entry, of: metaPlans),
            isBusy: isStarting || store.isBusy,
            exerciseCount: exerciseCount,
            onToggle: { expansion.toggle(entry, of: metaPlans) },
            onEdit: { editor = .metaPlan(entry.id) },
            onCategory: {
                categoryRequest = IOSPlanCategoryRequest(
                    kind: .metaPlan, entryID: entry.id, entryName: entry.plan.name, current: entry.plan.category,
                    existing: IOSPlanCategories.names(metaPlans.map(\.plan.category))
                )
            },
            onDelete: { pendingDelete = .metaPlan(entry) },
            onStartWorkout: { workout in
                Task { await start { await store.requestWorkoutStart(workout, of: entry.plan) } }
            },
            onEditWorkout: { editor = .plan($0.id) },
            onDeleteWorkout: { pendingDelete = .plan($0) },
            onProgram: { programSheet = IOSProgramSheet(kind: $0, metaPlanID: entry.id) }
        )
    }

    private func rename(_ name: String, of kind: IOSPlanCategoryKind, in categories: [String?]) {
        categoryRename = IOSPlanCategoryRenameRequest(kind: kind, name: name, existing: IOSPlanCategories.names(categories))
    }

    /// Back to the plans with the added template in view. No workout starts.
    private func show(_ added: IOSInstalledPlanTemplate) {
        if let id = added.metaPlanID {
            mode = .metaPlans
            if let entry = store.planOverview.metaPlans.first(where: { $0.id == id }) { expansion.expand(entry) }
            revealed = .metaPlan(id)
        } else {
            mode = .plans
            revealed = .plan(added.planID)
        }
        path = []
        var announcement = AttributedString(String(localized: "„\(added.title)“ hinzugefügt"))
        // High priority: the focus moves with the screen and would cut it off.
        announcement.accessibilitySpeechAnnouncementPriority = .high
        AccessibilityNotification.Announcement(announcement).post()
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

    private func start(_ startWorkout: () async -> IOSWorkoutStartOutcome) async {
        guard !isStarting else { return }
        isStarting = true
        defer { isStarting = false }
        _ = await startWorkout()
    }
}

/// Scroll targets of the list.
enum IOSPlansRowID: Hashable {
    case plan(Int64)
    case metaPlan(Int64)
}

/// A labelled way to another screen, above the plans.
private struct IOSPlansEntryRow: View {
    let systemImage: String
    let title: String
    let subtitle: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            IOSSymbolRow {
                Image(systemName: systemImage)
                    .font(.title3)
                    .foregroundStyle(Color.accentColor)
                    .frame(minWidth: 32)
            } content: {
                VStack(alignment: .leading, spacing: 4) {
                    IOSWholeWords(title).font(.geist(.headline)).foregroundStyle(.primary)
                    IOSWholeWords(subtitle).font(.geist(.caption)).thrymSecondaryText()
                }
            } arrow: {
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
    let onCategory: () -> Void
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
                    Button("Kategorie", systemImage: "folder", action: onCategory)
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

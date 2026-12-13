import Shared
import SwiftUI

/// Screens pushed from the plans tab. The templates are pushed and not shown as a sheet, so going
/// back leads from the preview to the list and on to the plans.
enum IOSPlansRoute: Hashable {
    case templates
    case template(id: String)
}

/// The ready-made programs, filtered by training days per week.
struct IOSPlanTemplatesScreen: View {
    static let dayFilters = [2, 3, 4, 5, 6]

    /// nil shows all. A range like 3–6 days counts for every number in it.
    @State private var days: Int?

    private var templates: [PlanTemplate] {
        PlanTemplateCatalog.shared.templates.filter { template in
            days.map { template.suitsDaysPerWeek(days: Int32($0)) } ?? true
        }
    }

    var body: some View {
        // Above the list and not a row of it: a row would cut the chips off at the list's column,
        // and the filter stays in reach while the list scrolls.
        VStack(spacing: 0) {
            filterChips
            templateList
        }
        .thrymScreenBackground(ember: Color(uiColor: .systemGroupedBackground))
        .navigationTitle("Vorlagen")
        .navigationBarTitleDisplayMode(.inline)
    }

    private var templateList: some View {
        List {
            ForEach(templates, id: \.id) { template in
                Section {
                    NavigationLink(value: IOSPlansRoute.template(id: template.id)) {
                        IOSPlanTemplateCard(template: template)
                    }
                    .accessibilityHint("Öffnet die Vorschau")
                }
                .listSectionSpacing(12)
                .thrymListRows()
            }
            Section {
                Text("Programmnamen und Marken gehören ihren jeweiligen Inhabern und dienen nur dazu, die Trainingsmethode zu benennen. Thrym ist unabhängig und steht in keiner Verbindung zu ihnen.")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
        }
        .listStyle(.insetGrouped)
        .contentMargins(.top, 8, for: .scrollContent)
        // Another choice starts at the top again.
        .id(days)
    }

    private var filterChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ThrymFilterChip(title: String(localized: "Alle"), isSelected: days == nil) { days = nil }
                ForEach(Self.dayFilters, id: \.self) { count in
                    ThrymFilterChip(title: String(localized: "\(count) Tage"), isSelected: days == count) { days = count }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 4)
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Nach Tagen pro Woche filtern")
    }
}

private struct IOSPlanTemplateCard: View {
    let template: PlanTemplate

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(template.title)
                .font(.geist(.headline))
                .foregroundStyle(.primary)
            Text(template.summary)
                .font(.geist(.subheadline))
                .thrymSecondaryText()
            Text(template.cardFacts)
                .font(.geist(.caption, weight: .semibold))
                .thrymAccentText()
                .padding(.top, 2)
        }
        .multilineTextAlignment(.leading)
        .padding(.vertical, 4)
        // One element that says "3 to 6 days a week" instead of "3–6 days".
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(template.cardSpokenText)
    }
}

/// Everything about one template, and the button that adds it to the plans.
struct IOSPlanTemplatePreviewScreen: View {
    let template: PlanTemplate
    let unitSystem: String
    let onAdded: (IOSInstalledPlanTemplate) -> Void

    @Environment(IOSTrainingStore.self) private var store
    @EnvironmentObject private var settings: IOSSettingsViewModel
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @State private var isAdding = false
    @State private var asksAboutDuplicate = false

    var body: some View {
        List {
            Group {
                Section { overview }
                ForEach(template.workouts, id: \.dayCode) { workout in
                    Section {
                        ForEach(Array(workout.exercises.enumerated()), id: \.offset) { _, exercise in
                            exerciseRow(exercise)
                        }
                    } header: {
                        header(workout.dayName)
                    }
                }
                Section {
                    Text(template.progress)
                        .font(.geist(.subheadline))
                        .foregroundStyle(.primary)
                } header: {
                    header(String(localized: "So steigerst du dich"))
                }
            }
            .thrymListRows()
            Section {
                VStack(alignment: .leading, spacing: 12) {
                    if template.usesTrainingMax {
                        Text("Beim ersten Start fragt Thrym nach deinen Trainingsmaxima und rechnet alle Gewichte aus.")
                        Text("Wird als eigene Kopie angelegt. Du kannst alles ändern.")
                    } else {
                        Text("Wird als eigene Kopie angelegt. Du kannst alles ändern. Gewichte trägst du im ersten Training ein.")
                    }
                    if let credit = template.credit {
                        Text(credit)
                    }
                }
                .font(.geist(.footnote))
                .thrymSecondaryText()
                .listRowBackground(Color.clear)
            }
        }
        .listStyle(.insetGrouped)
        .thrymScreenBackground()
        .navigationTitle("Vorschau")
        .navigationBarTitleDisplayMode(.inline)
        // Leaving now would not stop the task; it would then pull the user out of another screen.
        .navigationBarBackButtonHidden(isAdding)
        .safeAreaInset(edge: .bottom) { addButton }
        .alert("Schon vorhanden", isPresented: $asksAboutDuplicate) {
            Button("Noch einmal hinzufügen") { add() }
            Button("Abbrechen", role: .cancel) {}
        } message: {
            Text("„\(template.title)“ steht schon in deinen Plänen. Noch einmal hinzufügen? Die neue Kopie bekommt eine Nummer im Namen.")
        }
    }

    /// In the full text color: the muted one of list headers is hard to read on the glass backdrop.
    private func header(_ title: String) -> some View {
        Text(title)
            .font(.geist(.headline))
            .foregroundStyle(theme.palette(for: colorScheme).textPrimary)
            .textCase(nil)
            .accessibilityAddTraits(.isHeader)
    }

    private var overview: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(template.title)
                .font(.geist(.title2, weight: .bold))
                .foregroundStyle(.primary)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 4) {
                Text([template.daysPerWeekText, String(localized: "\(template.workouts.count) Workouts")].joined(separator: " · "))
                Text([template.levelText, template.goalText, template.equipmentText].joined(separator: " · "))
            }
            .font(.geist(.footnote, weight: .semibold))
            .thrymAccentText()
            Text(template.about)
                .font(.geist(.subheadline))
                .foregroundStyle(.primary)
            // Before the workouts: their lines only say "8 × 65 %, 8+ × 65 %".
            Group {
                if template.usesTrainingMax {
                    Text("Das Trainingsmaximum ist das Gewicht, mit dem dein Programm rechnet. Es liegt etwas unter deinem Maximum für eine Wiederholung.")
                }
                if template.usesOpenEndedSets {
                    Text("Ein Plus wie bei 5+ heißt: mindestens so viele, und dann so viele saubere Wiederholungen wie möglich.")
                }
            }
            .font(.geist(.footnote))
            .thrymSecondaryText()
        }
        .padding(.vertical, 4)
    }

    private func exerciseRow(_ exercise: PlanTemplateExercise) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(exercise.displayName)
                .font(.geist(.body, weight: .medium))
                .foregroundStyle(.primary)
            let rest = String(localized: "Pause: \(settings.restTimeLabel(Int(exercise.restSeconds)))")
            let lines = exercise.percentLines
            Group {
                if lines.isEmpty {
                    Text([exercise.setsText, rest].joined(separator: " · "))
                } else {
                    ForEach(Array(lines.enumerated()), id: \.offset) { _, line in Text(line.unbroken) }
                    if let reference = exercise.trainingMaxReferenceText { Text(reference) }
                    Text(rest)
                }
            }
            .font(.geist(.subheadline))
            .monospacedDigit()
            .thrymSecondaryText()
            if let target = exercise.totalRepsText {
                Text(target)
                    .font(.geist(.caption))
                    .thrymSecondaryText()
            }
            if let superset = exercise.supersetText {
                // No Label: a list gives its icon a column of its own and indents the separator.
                HStack(spacing: 4) {
                    Image(systemName: "link")
                    Text(superset)
                }
                .font(.geist(.caption, weight: .semibold))
                .thrymAccentText()
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(exercise.spokenText)
    }

    private var addButton: some View {
        Button {
            if isTitleTaken { asksAboutDuplicate = true } else { add() }
        } label: {
            Text(isAdding ? String(localized: "Wird hinzugefügt …") : String(localized: "Hinzufügen"))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 6)
        }
        .buttonStyle(.borderedProminent).thrymButtonText()
        .disabled(isAdding || store.isBusy)
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(.ultraThinMaterial)
    }

    /// True exactly when the new copy would get a number in its name.
    private var isTitleTaken: Bool {
        let plans = store.data?.trainingPlans.map(\.name) ?? []
        let metaPlans = store.data?.metaTrainingPlans.map(\.name) ?? []
        return PlanTemplateInstaller.shared.isTitleTaken(
            template: template, names: template.names, existingNames: plans + metaPlans
        )
    }

    private func add() {
        // Set before the task starts, so a second tap in between does nothing.
        guard !isAdding else { return }
        isAdding = true
        Task {
            defer { isAdding = false }
            let names = template.names
            let added = await store.installPlanTemplate(
                id: template.id, title: names.title, dayNames: names.days, unitSystem: unitSystem
            )
            if let added {
                onAdded(added)
            } else if store.errorMessage != nil {
                // The cause is a technical message; the banner of the app says what it means here.
                store.errorMessage = String(localized: "Vorlage konnte nicht hinzugefügt werden.")
            }
        }
    }
}

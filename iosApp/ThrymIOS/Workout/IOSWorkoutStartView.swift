import SwiftUI

/// The idle training tab: meta-plans and plans first, a free workout as the second way in.
struct IOSWorkoutStartView: View {
    /// Plans that are in no meta-plan.
    let plans: [ILTrainingPlan]
    /// Meta-plans with at least one workout.
    let metaPlans: [IOSMetaPlanEntry]
    let onStartFree: (String) -> Void
    let onStartPlan: (ILTrainingPlan) -> Void
    let onStartWorkout: (ILTrainingPlan, ILMetaTrainingPlan) -> Void
    let onCreatePlan: () -> Void

    @Environment(\.thrymTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var expansion = IOSMetaPlanExpansion()
    @State private var freeWorkoutName = ""

    private var hasNothingPlanned: Bool { plans.isEmpty && metaPlans.isEmpty }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if !metaPlans.isEmpty {
                    ThrymCard(title: String(localized: "Meta-Pläne")) {
                        ForEach(metaPlans) { entry in
                            if entry.id != metaPlans.first?.id { Divider() }
                            metaPlanRows(entry)
                        }
                    }
                }

                if hasNothingPlanned {
                    ThrymCard(title: String(localized: "Trainingspläne"), subtitle: String(localized: "Noch kein Plan angelegt.")) {
                        Button(action: onCreatePlan) {
                            Label("Plan anlegen", systemImage: "plus")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.bordered)
                        .accessibilityHint("Wechselt zu den Plänen")
                    }
                } else if !plans.isEmpty {
                    ThrymCard(title: String(localized: "Trainingspläne")) {
                        ForEach(plans) { plan in
                            startRow(title: plan.name) { onStartPlan(plan) }
                                .accessibilityLabel(Text("Plan \(plan.name) starten"))
                        }
                    }
                }

                ThrymCard(title: String(localized: "Freies Training"), subtitle: String(localized: "Übungen fügst du während des Trainings hinzu.")) {
                    TextField("Name (optional)", text: $freeWorkoutName)
                        .textInputAutocapitalization(.sentences)
                        .accessibilityLabel("Name des freien Trainings")

                    let start = Button {
                        onStartFree(freeWorkoutName.trimmingCharacters(in: .whitespacesAndNewlines))
                        freeWorkoutName = ""
                    } label: {
                        Label("Freies Training starten", systemImage: "play.fill")
                            .frame(maxWidth: .infinity)
                    }
                    // Without any plan the free workout is the only way to start, so it leads.
                    if hasNothingPlanned {
                        start.buttonStyle(.borderedProminent).thrymButtonText()
                    } else {
                        start.buttonStyle(.bordered)
                    }
                }
            }
            .padding()
        }
    }

    /// The next workout to start at once, the other workouts behind the arrow.
    @ViewBuilder
    private func metaPlanRows(_ entry: IOSMetaPlanEntry) -> some View {
        let isExpanded = expansion.isExpanded(entry, of: metaPlans)
        let others = entry.workouts.filter { $0.id != entry.next?.id }
        HStack(spacing: 0) {
            if let next = entry.next {
                workoutRow(next, of: entry, caption: entry.plan.name)
            }
            if !others.isEmpty {
                Button {
                    withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy(duration: 0.25)) {
                        expansion.toggle(entry, of: metaPlans)
                    }
                } label: {
                    IOSMetaPlanChevron(isExpanded: isExpanded)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Weitere Workouts von \(entry.plan.name)")
                .accessibilityValue(IOSMetaPlanChevron.spokenState(isExpanded))
            }
        }
        if isExpanded {
            ForEach(others) { workout in
                workoutRow(workout, of: entry)
            }
        }
    }

    private func workoutRow(_ workout: ILTrainingPlan, of entry: IOSMetaPlanEntry, caption: String? = nil) -> some View {
        let title = entry.title(of: workout)
        return startRow(title: title, caption: caption) { onStartWorkout(workout, entry.plan) }
            .accessibilityLabel(Text("\(title) starten"))
            .accessibilityValue(entry.plan.name)
    }

    private func startRow(title: String, caption: String? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: "play.fill")
                    .foregroundStyle(.tint)
                VStack(alignment: .leading, spacing: 2) {
                    if let caption {
                        Text(caption)
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                    Text(title)
                        .font(.geist(.body, weight: .semibold))
                        .foregroundStyle(.primary)
                }
                .multilineTextAlignment(.leading)
                Spacer()
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

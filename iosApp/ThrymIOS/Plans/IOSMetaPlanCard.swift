import SwiftUI

/// A meta-plan in the plans tab: one list section whose head unfolds the workouts. The head's
/// swipe deletes the meta-plan, a row's swipe only its own workout; both ask first.
struct IOSMetaPlanCard: View {
    let entry: IOSMetaPlanEntry
    let isExpanded: Bool
    let isBusy: Bool
    let exerciseCount: (ILTrainingPlan) -> Int
    let onToggle: () -> Void
    let onEdit: () -> Void
    let onDelete: () -> Void
    let onStartWorkout: (ILTrainingPlan) -> Void
    let onEditWorkout: (ILTrainingPlan) -> Void
    let onDeleteWorkout: (ILTrainingPlan) -> Void

    @Environment(\.thrymTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Section {
            head
            if isExpanded {
                if entry.workouts.isEmpty {
                    emptyHint
                } else {
                    ForEach(entry.workouts) { workout in
                        workoutRow(workout)
                    }
                    if let next = entry.next {
                        startButton(next)
                    }
                }
            }
        }
        .listSectionSpacing(16)
    }

    private var head: some View {
        HStack(spacing: 0) {
            Button {
                withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy(duration: 0.25)) { onToggle() }
            } label: {
                HStack(spacing: 12) {
                    Image(systemName: "rectangle.stack")
                        .font(.title3)
                        .foregroundStyle(.tint)
                        .frame(width: 28)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(entry.plan.name)
                            .font(.geist(.body, weight: .semibold))
                            .foregroundStyle(.primary)
                        Text(entry.summary)
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 8)
                    IOSMetaPlanChevron(isExpanded: isExpanded)
                }
                .padding(.leading, 16)
                .padding(.vertical, 12)
                .frame(minHeight: 60)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(IOSMetaPlanChevron.spokenState(isExpanded))

            actionsMenu(name: entry.plan.name) {
                Button("Bearbeiten", systemImage: "pencil", action: onEdit)
                Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
            }
        }
        .listRowInsets(EdgeInsets())
        .id(IOSPlansRowID.metaPlan(entry.id))
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            ThrymSwipeDeleteButton(action: onDelete)
        }
    }

    private func workoutRow(_ workout: ILTrainingPlan) -> some View {
        let title = entry.title(of: workout)
        return HStack(spacing: 0) {
            Button { onEditWorkout(workout) } label: {
                HStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(title)
                            .font(.geist(.body, weight: .medium))
                            .foregroundStyle(.primary)
                        // The mark moves below the count when large text leaves no room beside it.
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: 8) { workoutDetails(workout) }
                            VStack(alignment: .leading, spacing: 4) { workoutDetails(workout) }
                        }
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 8)
                }
                // Lines the workouts up with the name in the head.
                .padding(.leading, 56)
                .padding(.vertical, 8)
                .frame(minHeight: 52)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Öffnet den Plan")

            actionsMenu(name: title) {
                Button("Training starten", systemImage: "play.fill") { onStartWorkout(workout) }
                    .disabled(isBusy)
                Button("Bearbeiten", systemImage: "pencil") { onEditWorkout(workout) }
                Button("Löschen", systemImage: "trash", role: .destructive) { onDeleteWorkout(workout) }
            }
        }
        .listRowInsets(EdgeInsets())
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            ThrymSwipeDeleteButton { onDeleteWorkout(workout) }
        }
    }

    @ViewBuilder
    private func workoutDetails(_ workout: ILTrainingPlan) -> some View {
        Text(ilExerciseCountText(exerciseCount(workout)))
            .font(.geist(.caption))
            .thrymSecondaryText()
        if workout.id == entry.next?.id {
            IOSMetaPlanNextBadge()
        }
    }

    private func startButton(_ workout: ILTrainingPlan) -> some View {
        Button { onStartWorkout(workout) } label: {
            Label("\(entry.title(of: workout)) starten", systemImage: "play.fill")
                .frame(maxWidth: .infinity, minHeight: 32)
        }
        .buttonStyle(.borderedProminent).thrymButtonText()
        .disabled(isBusy)
        .padding(.vertical, 4)
    }

    private var emptyHint: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Dieser Meta-Plan hat noch keine Workouts.")
                .font(.geist(.subheadline))
                .thrymSecondaryText()
            Button("Bearbeiten", systemImage: "pencil", action: onEdit)
                .buttonStyle(.bordered)
        }
        .padding(.vertical, 4)
    }

    private func actionsMenu(name: String, @ViewBuilder content: () -> some View) -> some View {
        Menu(content: content) {
            Image(systemName: "ellipsis.circle")
                .font(.title3)
                .thrymSecondaryText()
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Aktionen für \(name)")
        .padding(.trailing, 6)
    }
}

/// The arrow that shows whether a meta-plan is unfolded.
struct IOSMetaPlanChevron: View {
    let isExpanded: Bool

    var body: some View {
        Image(systemName: "chevron.down")
            .font(.caption.weight(.semibold))
            .thrymSecondaryText()
            .rotationEffect(.degrees(isExpanded ? 180 : 0))
            .accessibilityHidden(true)
    }

    /// VoiceOver value of the button the arrow belongs to.
    static func spokenState(_ isExpanded: Bool) -> String {
        isExpanded ? String(localized: "Aufgeklappt") : String(localized: "Zugeklappt")
    }
}

/// Marks the workout the rotation suggests.
private struct IOSMetaPlanNextBadge: View {
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        Text("Als Nächstes")
            .font(.geist(.caption, weight: .semibold))
            .thrymAccentText()
            .padding(.horizontal, 8)
            .padding(.vertical, 2)
            .background(theme.palette(for: colorScheme).primary.opacity(0.14), in: Capsule())
    }
}

/// Buttons of the dialog that deletes a meta-plan, alone or with the plans only it uses.
struct IOSMetaPlanDeleteActions: View {
    let entry: IOSMetaPlanEntry
    let onDelete: (_ withPlans: Bool) -> Void

    var body: some View {
        if entry.exclusiveCount > 0 {
            Button("Nur Meta-Plan", role: .destructive) { onDelete(false) }
            Button("Meta-Plan und \(entry.exclusiveCount) Pläne", role: .destructive) { onDelete(true) }
        } else {
            Button("Löschen", role: .destructive) { onDelete(false) }
        }
        Button("Abbrechen", role: .cancel) {}
    }
}

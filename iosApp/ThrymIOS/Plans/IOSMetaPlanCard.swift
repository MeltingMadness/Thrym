import SwiftUI

/// A meta-plan in the plans tab: one list section whose head unfolds the workouts. The head's
/// swipe deletes the meta-plan, a row's swipe only its own workout; both ask first.
struct IOSMetaPlanCard: View {
    let entry: IOSMetaPlanEntry
    /// Above the first meta-plan of a category.
    var heading: IOSPlanCategoryHeading?
    /// Nil for a meta-plan without weeks and percentages.
    let program: IOSMetaPlanProgram?
    let isExpanded: Bool
    let isBusy: Bool
    let exerciseCount: (ILTrainingPlan) -> Int
    let onToggle: () -> Void
    let onEdit: () -> Void
    let onCategory: () -> Void
    let onDelete: () -> Void
    let onStartWorkout: (ILTrainingPlan) -> Void
    let onEditWorkout: (ILTrainingPlan) -> Void
    let onDeleteWorkout: (ILTrainingPlan) -> Void
    let onProgram: (IOSProgramSheet.Kind) -> Void

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Group {
            if let heading {
                Section { rows } header: { heading }
            } else {
                Section { rows }
            }
        }
        .listSectionSpacing(16)
    }

    @ViewBuilder
    private var rows: some View {
        head
        if let program, program.suggestionCount > 0 {
            suggestionRow(count: program.suggestionCount)
        }
        if isExpanded {
            if let week = program?.week, !entry.workouts.isEmpty {
                Text(week.progress)
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .padding(.leading, dynamicTypeSize.isAccessibilitySize ? 0 : 40)
            }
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

    private var head: some View {
        HStack(spacing: 0) {
            Button {
                withAnimation(reduceMotion || theme.reducedMotion ? nil : .snappy(duration: 0.25)) { onToggle() }
            } label: {
                IOSSymbolRow {
                    Image(systemName: "rectangle.stack")
                        .font(.title3)
                        .foregroundStyle(.tint)
                        .frame(minWidth: 28)
                        .accessibilityHidden(true)
                } content: {
                    VStack(alignment: .leading, spacing: 4) {
                        IOSWholeWords(entry.plan.name)
                            .font(.geist(.body, weight: .semibold))
                            .foregroundStyle(.primary)
                        if let week = program?.week {
                            IOSWholeWords(week.title)
                                .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                                .thrymAccentText()
                        }
                        IOSWholeWords(entry.summary)
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                } arrow: {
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
                if program?.trainingMaxes.isEmpty == false {
                    Button("Trainingsmaxima", systemImage: "scalemass") { onProgram(.trainingMaxes) }
                }
                if program?.week != nil {
                    Button("Woche ändern", systemImage: "calendar") { onProgram(.changeWeek) }
                }
                Button("Bearbeiten", systemImage: "pencil", action: onEdit)
                Button("Kategorie", systemImage: "folder", action: onCategory)
                Button("Löschen", systemImage: "trash", role: .destructive, action: onDelete)
            }
        }
        .listRowInsets(EdgeInsets())
        .id(IOSPlansRowID.metaPlan(entry.id))
        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
            ThrymSwipeDeleteButton(action: onDelete)
        }
    }

    /// The way to the suggestions that were left for later after a workout.
    private func suggestionRow(count: Int) -> some View {
        Button { onProgram(.suggestions) } label: {
            IOSSymbolRow {
                Image(systemName: "chart.line.uptrend.xyaxis")
                    .foregroundStyle(.tint)
                    .frame(minWidth: 28)
                    .accessibilityHidden(true)
            } content: {
                IOSWholeWords(String(localized: "\(count) Vorschläge fürs Trainingsmaximum"))
                    .font(.geist(.subheadline, weight: .semibold))
                    .foregroundStyle(.primary)
            } arrow: {
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
                    .accessibilityHidden(true)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    /// Told apart by its shape as well, not only by the color.
    private func stateIcon(_ state: IOSMetaPlanProgram.WorkoutState) -> some View {
        Image(systemName: state.systemImage)
            .font(.body)
            .foregroundStyle(state == .done
                ? theme.palette(for: colorScheme).success
                : theme.palette(for: colorScheme).textSecondary)
            .accessibilityHidden(true)
    }

    private func workoutRow(_ workout: ILTrainingPlan) -> some View {
        let title = entry.title(of: workout)
        let state = program?.week?.states[workout.id]
        return HStack(spacing: 0) {
            Button { onEditWorkout(workout) } label: {
                HStack(spacing: 0) {
                    // Lines the workouts up with the name in the head.
                    if let state, !dynamicTypeSize.isAccessibilitySize {
                        stateIcon(state).frame(width: 28).padding(.trailing, 12)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        if let state, dynamicTypeSize.isAccessibilitySize { stateIcon(state) }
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
                .padding(.leading, state != nil || dynamicTypeSize.isAccessibilitySize ? 16 : 56)
                .padding(.vertical, 8)
                .frame(minHeight: 52)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(state?.spoken ?? "")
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

/// A row of symbol, text and arrow. With very large text the symbols stand above the text, which
/// then has the whole width.
struct IOSSymbolRow<Symbol: View, Content: View, Arrow: View>: View {
    @ViewBuilder let symbol: Symbol
    @ViewBuilder let content: Content
    @ViewBuilder let arrow: Arrow
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 12) { symbol; Spacer(minLength: 8); arrow }
                content
            }
            .multilineTextAlignment(.leading)
        } else {
            HStack(spacing: 12) { symbol; content; Spacer(minLength: 8); arrow }
                .multilineTextAlignment(.leading)
        }
    }
}

/// Text that never breaks inside a word. Very large text shrinks until its longest word fits.
struct IOSWholeWords: View {
    private let text: String
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    init(_ text: String) {
        self.text = text
    }

    var body: some View {
        if dynamicTypeSize.isAccessibilitySize {
            let sizes = DynamicTypeSize.allCases.reversed().filter { $0 <= dynamicTypeSize && $0 >= .large }
            let words = text.split(separator: " ").map(String.init)
            ViewThatFits(in: .horizontal) {
                ForEach(sizes, id: \.self) { size in
                    Text(text)
                        .frame(idealWidth: 0, maxWidth: .infinity, alignment: .leading)
                        .modifier(IOSLongestWordWidth(words: words))
                        .dynamicTypeSize(size)
                }
            }
        } else {
            Text(text)
        }
    }
}

/// Makes the longest of `words` the ideal width, without drawing it.
private struct IOSLongestWordWidth: ViewModifier {
    let words: [String]

    func body(content: Content) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            content
            ZStack {
                ForEach(Array(words.enumerated()), id: \.offset) { _, word in Text(word).lineLimit(1).fixedSize() }
            }
            .frame(height: 0)
            .hidden()
            .accessibilityHidden(true)
        }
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

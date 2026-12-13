import SwiftUI

/// Suggestions for a new training max with everything needed to decide about them. The completion
/// screen shows those of its workout, the page of a program all that are still open.
///
/// The screen owns the `IOSTrainingMaxReview`, fills it with `.trainingMaxReview(…)` and shows the
/// card unless `isEmpty`: an empty card could neither load anything nor leave no gap.
struct IOSTrainingMaxReviewCard: View {
    enum Scope: Hashable {
        /// Suggestions this workout caused: its own ones, or those of the cycle it completed.
        case session(Int64)
        case program(Int64)
    }

    @Binding var model: IOSTrainingMaxReview
    let scope: Scope
    let unitSystem: String

    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @State private var isSaving = false
    @State private var error: String?
    @State private var adjusted: IOSTrainingMaxReview.Entry?

    var body: some View {
        card
        .onChange(of: adjusted != nil) { _, deciding in model.isDeciding = deciding }
        .sheet(item: $adjusted) { entry in
            IOSTrainingMaxSheet(
                exerciseID: entry.exerciseID,
                name: entry.name,
                startKg: entry.open.suggestion.suggestedKg,
                unitSystem: unitSystem
            ) {
                noteDecision([entry])
            }
        }
    }

    private var card: some View {
        ThrymCard {
            VStack(alignment: .leading, spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.geist(.headline, weight: .heavy)).accessibilityAddTraits(.isHeader)
                    if model.completedCycle != nil {
                        Text("Neues Trainingsmaximum").font(.geist(.subheadline, weight: .semibold))
                    }
                    if !model.shownEntries.isEmpty || !model.automatic.isEmpty {
                        Text("Gilt ab dem nächsten Training.").font(.geist(.footnote)).thrymSecondaryText()
                    }
                }
                if !model.automatic.isEmpty { automaticSection }
                ForEach(model.shownEntries) { entry in
                    Divider()
                    row(entry)
                }
                if let error {
                    Label(error, systemImage: "exclamationmark.triangle.fill")
                        .font(.geist(.footnote))
                        .foregroundStyle(.red)
                }
                if hasFooter { footer }
                if let laterHint {
                    Text(laterHint)
                        .font(.geist(.footnote))
                        .thrymSecondaryText()
                }
            }
            .disabled(isSaving)
        }
    }

    private var title: String {
        model.completedCycle.map { String(localized: "Zyklus \($0) abgeschlossen") }
            ?? String(localized: "Neues Trainingsmaximum")
    }

    private var automaticSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Automatisch übernommen").font(.geist(.subheadline, weight: .semibold))
            ForEach(model.automatic) { raised in
                savedLine(
                    name: store.data?.exerciseName(raised.exerciseID) ?? "",
                    currentKg: raised.previousKg,
                    valueKg: raised.valueKg
                )
            }
        }
    }

    // MARK: - One exercise

    @ViewBuilder
    private func row(_ entry: IOSTrainingMaxReview.Entry) -> some View {
        let suggestion = entry.open.suggestion
        if let decidedKg = entry.decidedKg {
            savedLine(name: entry.name, currentKg: suggestion.currentKg, valueKg: decidedKg)
        } else {
            VStack(alignment: .leading, spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(entry.name).font(.geist(.subheadline, weight: .semibold))
                    Group {
                        if suggestion.suggestedKg == suggestion.currentKg {
                            Text(IOSTrainingMaxText.weight(suggestion.currentKg, unitSystem: unitSystem))
                        } else {
                            Text(IOSTrainingMaxText.change(
                                from: suggestion.currentKg, to: suggestion.suggestedKg, unitSystem: unitSystem
                            ))
                        }
                    }
                    .font(.geist(.title3, weight: .bold).monospacedDigit())
                    Text(entry.reason).font(.geist(.footnote)).thrymSecondaryText()
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel((suggestion.needsChoice
                    ? spoken(name: entry.name, undecidedKg: suggestion.currentKg)
                    : spoken(name: entry.name, currentKg: suggestion.currentKg, valueKg: suggestion.suggestedKg)
                ) + ". " + entry.reason)
                buttons(entry)
            }
        }
    }

    @ViewBuilder
    private func buttons(_ entry: IOSTrainingMaxReview.Entry) -> some View {
        let suggestion = entry.open.suggestion
        let keep = Button("Unverändert") { decide(entry, .keep) }
            .accessibilityLabel(String(localized: "Trainingsmaximum für \(entry.name) unverändert lassen"))
        let adjust = Button("Anpassen") { adjusted = entry }
            .buttonStyle(.bordered)
            .thrymAccentText()
            .accessibilityLabel(String(localized: "Trainingsmaximum für \(entry.name) anpassen"))
        if suggestion.needsChoice {
            // No button stands out: the app cannot tell what is right here.
            IOSButtonRow {
                changeButton(entry, .increase)
                keep.buttonStyle(.bordered).thrymAccentText()
                changeButton(entry, .reduce)
                adjust
            }
        } else if suggestion.suggested == .keep {
            IOSButtonRow {
                keep.buttonStyle(.borderedProminent).thrymButtonText()
                adjust
            }
        } else {
            let value = IOSTrainingMaxText.weight(suggestion.suggestedKg, unitSystem: unitSystem)
            IOSButtonRow {
                Button("Übernehmen") { decide(entry, suggestion.suggested) }
                    .buttonStyle(.borderedProminent)
                    .thrymButtonText()
                    .accessibilityLabel(String(localized: "\(entry.name): \(value) übernehmen"))
                adjust
                keep.buttonStyle(.bordered).thrymAccentText()
            }
        }
    }

    private func changeButton(_ entry: IOSTrainingMaxReview.Entry, _ change: ILTrainingMaxSuggestion.Change) -> some View {
        let value = IOSTrainingMaxText.weight(entry.open.suggestion.valueKg(change), unitSystem: unitSystem)
        let title = change == .increase
            ? String(localized: "Erhöhen auf \(value)")
            : String(localized: "Verringern auf \(value)")
        return Button(title) { decide(entry, change) }
            .buttonStyle(.bordered)
            .thrymAccentText()
            .accessibilityLabel(String(localized: "\(entry.name): \(title)"))
    }

    private func savedLine(name: String, currentKg: Double, valueKg: Double) -> some View {
        Label {
            Text(currentKg == valueKg
                ? String(localized: "\(name) bleibt bei \(IOSTrainingMaxText.weight(valueKg, unitSystem: unitSystem))")
                : "\(name) · \(IOSTrainingMaxText.change(from: currentKg, to: valueKg, unitSystem: unitSystem))")
                .font(.geist(.subheadline).monospacedDigit())
        } icon: {
            Image(systemName: "checkmark.circle.fill")
                .foregroundStyle(theme.palette(for: colorScheme).success)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(name: name, currentKg: currentKg, valueKg: valueKg))
    }

    /// Says what the numbers are, so they are not taken for the weight of a set.
    private func spoken(name: String, currentKg: Double, valueKg: Double) -> String {
        let value = IOSTrainingMaxText.weight(valueKg, unitSystem: unitSystem)
        guard currentKg != valueKg else {
            return String(localized: "Trainingsmaximum") + ". " + String(localized: "\(name) bleibt bei \(value)")
        }
        let current = IOSTrainingMaxText.weight(currentKg, unitSystem: unitSystem)
        return String(localized: "Neues Trainingsmaximum") + ". " + String(localized: "\(name): von \(current) auf \(value)")
    }

    /// Nothing is suggested, so it does not say that the value stays.
    private func spoken(name: String, undecidedKg: Double) -> String {
        let value = IOSTrainingMaxText.weight(undecidedKg, unitSystem: unitSystem)
        return String(localized: "\(name): \(String(localized: "Trainingsmaximum \(value)"))")
    }

    private var hasFooter: Bool {
        if case .session = scope { return !model.isPostponed && !model.undecided.isEmpty }
        return model.acceptable.count > 1
    }

    /// Where the open suggestions are after "Später". It stays then, so they do not seem to be lost.
    private var laterHint: String? {
        guard !model.undecided.isEmpty else { return nil }
        if model.isAlsoAtMetaPlan { return String(localized: "Du findest die Vorschläge auch beim Meta-Plan.") }
        return model.isPostponed
            ? String(localized: "Nach dem nächsten Training mit diesen Übungen prüft Thrym die Werte neu.")
            : nil
    }

    private var footer: some View {
        VStack(alignment: .leading, spacing: 8) {
            Divider()
            IOSButtonRow {
                if model.acceptable.count > 1 {
                    Button("Alle übernehmen") {
                        save(model.acceptable.map { ($0, $0.open.suggestion.suggestedKg) })
                    }
                    .buttonStyle(.borderedProminent)
                    .thrymButtonText()
                }
                if case .session = scope {
                    Button("Später") { postpone() }.buttonStyle(.bordered).thrymAccentText()
                }
            }
        }
    }

    // MARK: - Decisions

    private func postpone() {
        error = nil
        model.isPostponed = true
        if let laterHint { AccessibilityNotification.Announcement(laterHint).post() }
    }

    private func decide(_ entry: IOSTrainingMaxReview.Entry, _ change: ILTrainingMaxSuggestion.Change) {
        save([(entry, entry.open.suggestion.valueKg(change))])
    }

    private func save(_ decisions: [(entry: IOSTrainingMaxReview.Entry, valueKg: Double)]) {
        guard !isSaving else { return }
        error = nil
        let current = store.trainingMaxSuggestions
        guard decisions.allSatisfy({ current.contains($0.entry.open) }) else {
            error = String(localized: "Der Vorschlag gilt nicht mehr. Dein Trainingsmaximum hat sich inzwischen geändert.")
            model.update(scope: scope, store: store)
            return
        }
        isSaving = true
        model.isDeciding = true
        Task {
            if await store.setTrainingMaxes(decisions.map { ($0.entry.exerciseID, $0.valueKg) }) {
                noteDecision(decisions.map(\.entry))
            } else {
                error = String(localized: "Das Trainingsmaximum konnte nicht gespeichert werden.")
                store.errorMessage = nil
            }
            isSaving = false
            model.isDeciding = false
        }
    }

    private func noteDecision(_ entries: [IOSTrainingMaxReview.Entry]) {
        error = nil
        model.decide(entries, data: store.data)
        model.update(scope: scope, store: store)
        AccessibilityNotification.Announcement(String(localized: "Trainingsmaximum gespeichert")).post()
    }
}

/// What the card shows. Decided suggestions are gone from the store at once; the card keeps them
/// as a line, so the user sees what was saved.
struct IOSTrainingMaxReview {
    struct Entry: Identifiable, Equatable {
        let open: ILOpenTrainingMaxSuggestion
        let name: String
        let reason: String
        var decidedKg: Double?

        var id: String { open.id }
        var exerciseID: Int64 { open.suggestion.exerciseId }
    }

    private(set) var entries: [Entry] = []
    private(set) var automatic: [IOSAutomaticTrainingMax] = []
    private(set) var completedCycle: Int?
    /// Whether the open suggestions of a workout also wait at its meta-plan.
    private(set) var isAlsoAtMetaPlan = false
    /// "Später": the suggestions stay open, this card only keeps what is decided and where the
    /// others are.
    var isPostponed = false
    /// A decision is being saved. The card keeps its line and updates itself afterwards.
    var isDeciding = false

    var isEmpty: Bool { entries.isEmpty && automatic.isEmpty }
    var shownEntries: [Entry] { isPostponed ? entries.filter { $0.decidedKg != nil } : entries }
    var undecided: [Entry] { entries.filter { $0.decidedKg == nil } }
    /// What "Alle übernehmen" takes over: not the ones the user has to choose for.
    var acceptable: [Entry] { undecided.filter { !$0.open.suggestion.needsChoice } }

    @MainActor
    mutating func update(scope: IOSTrainingMaxReviewCard.Scope, store: IOSTrainingStore) {
        guard let data = store.data else { return }
        let all = store.trainingMaxSuggestions
        let open = Self.suggestions(all, scope: scope, data: data)
        let decided = entries.filter { entry in entry.decidedKg != nil && !open.contains { $0.id == entry.id } }
        let fresh = open
            .map { Entry(open: $0, name: data.exerciseName($0.suggestion.exerciseId), reason: Self.reason($0.suggestion, data: data)) }
        // The order stays as it was while one after the other is decided.
        let order = entries.map(\.id)
        entries = (decided + fresh).enumerated().sorted {
            (order.firstIndex(of: $0.element.id) ?? .max, $0.offset) < (order.firstIndex(of: $1.element.id) ?? .max, $1.offset)
        }.map(\.element)
        if case .session(let id) = scope {
            automatic = store.automaticTrainingMaxes[id] ?? []
            let atMetaPlan = data.workoutSessions.first { $0.id == id }?.metaPlanId.map {
                Set(Self.suggestions(all, scope: .program($0), data: data).map(\.suggestion.exerciseId))
            } ?? []
            isAlsoAtMetaPlan = !open.isEmpty && open.allSatisfy { atMetaPlan.contains($0.suggestion.exerciseId) }
        }
        let program = entries.lazy.compactMap(\.open.metaPlanId).first
            ?? Self.completedProgram(scope: scope, automatic: automatic, data: data)
        completedCycle = program.flatMap { id in
            store.programStatuses.first { $0.metaPlanId == id }.flatMap { $0.cycle > 1 ? $0.cycle - 1 : nil }
        }
    }

    mutating func decide(_ decided: [Entry], data: ILTrainingData?) {
        for entry in decided {
            guard let index = entries.firstIndex(where: { $0.id == entry.id }) else { continue }
            entries[index].decidedKg = data?.currentTrainingMax(exerciseID: entry.exerciseID)?.valueKg
                ?? entry.open.suggestion.currentKg
        }
    }

    /// The open suggestions the card is about, one per exercise: a decision closes all of it.
    static func suggestions(
        _ all: [ILOpenTrainingMaxSuggestion],
        scope: IOSTrainingMaxReviewCard.Scope,
        data: ILTrainingData
    ) -> [ILOpenTrainingMaxSuggestion] {
        var exercises = Set<Int64>()
        return all.filter { open in
            let belongs: Bool
            switch scope {
            case .session(let id):
                if let metaPlanID = open.metaPlanId {
                    belongs = data.session(id, completedCycleOf: metaPlanID, newCycleStartedAt: open.suggestion.decisionNotBefore)
                } else {
                    belongs = open.suggestion.sourceSessionId == id
                }
            case .program(let id):
                belongs = open.metaPlanId == id
                    || (open.metaPlanId == nil && data.topSetExerciseIDs(metaPlanID: id).contains(open.suggestion.exerciseId))
            }
            return belongs && exercises.insert(open.suggestion.exerciseId).inserted
        }
    }

    /// With everything taken over automatically no suggestion is left to name the program.
    private static func completedProgram(
        scope: IOSTrainingMaxReviewCard.Scope,
        automatic: [IOSAutomaticTrainingMax],
        data: ILTrainingData
    ) -> Int64? {
        guard !automatic.isEmpty, case .session(let id) = scope,
              let session = data.workoutSessions.first(where: { $0.id == id }),
              let metaPlanID = session.metaPlanId else { return nil }
        let raised = Set(automatic.map(\.exerciseID))
        let planIDs = data.metaPlanPlanIDs(metaPlanID)
        let byCycle = data.planExercises.contains {
            planIDs.contains($0.planId) && raised.contains($0.exerciseId) && $0.progression.scheme == "TM_CYCLE"
        }
        return byCycle ? metaPlanID : nil
    }

    private static func reason(_ suggestion: ILTrainingMaxSuggestion, data: ILTrainingData) -> String {
        let cards = data.workoutPlanTargets.filter {
            $0.sessionId == suggestion.sourceSessionId && $0.exerciseId == suggestion.exerciseId
                && $0.progression.scheme == suggestion.scheme
        }
        return IOSTrainingMaxText.reason(
            suggestion,
            topSetMinimum: cards.lazy.compactMap(\.controllingMinimum).first,
            stallThreshold: cards.first?.progression.stallThreshold
        )
    }
}

extension View {
    /// Keeps `review` up to date on the screen that shows the card.
    func trainingMaxReview(
        _ review: Binding<IOSTrainingMaxReview>,
        scope: IOSTrainingMaxReviewCard.Scope,
        unitSystem: String
    ) -> some View {
        modifier(IOSTrainingMaxReviewModifier(review: review, scope: scope, unitSystem: unitSystem))
    }
}

private struct IOSTrainingMaxReviewModifier: ViewModifier {
    @Environment(IOSTrainingStore.self) private var store
    @Binding var review: IOSTrainingMaxReview
    let scope: IOSTrainingMaxReviewCard.Scope
    let unitSystem: String

    func body(content: Content) -> some View {
        // The values also change elsewhere: in the list of a program or on another card.
        content.task(id: "\(scope)-\(store.data?.trainingMaxes.count ?? 0)-\(unitSystem)") {
            guard !review.isDeciding else { return }
            review.update(scope: scope, store: store)
        }
    }
}

extension ILTrainingData {
    func metaPlanPlanIDs(_ metaPlanID: Int64) -> Set<Int64> {
        Set(metaPlanItems.filter { $0.metaPlanId == metaPlanID }.map(\.trainingPlanId))
    }

    /// Exercises whose training max goes by the top set in this program. Their suggestions belong
    /// to no meta-plan in the data.
    func topSetExerciseIDs(metaPlanID: Int64) -> Set<Int64> {
        let planIDs = metaPlanPlanIDs(metaPlanID)
        return Set(planExercises
            .filter { planIDs.contains($0.planId) && $0.progression.scheme == "TM_AMRAP" }
            .map(\.exerciseId))
    }

    /// Whether the workout was the last thing that happened in the program before the cycle that
    /// began at `newCycleStartedAt`. Later workouts do not show the suggestions again.
    func session(_ id: Int64, completedCycleOf metaPlanID: Int64, newCycleStartedAt: Int64) -> Bool {
        guard let session = workoutSessions.first(where: { $0.id == id }),
              session.metaPlanId == metaPlanID, session.startTime < newCycleStartedAt else { return false }
        let range = (session.startTime + 1)...max(newCycleStartedAt, session.startTime + 1)
        return !workoutSessions.contains {
            $0.metaPlanId == metaPlanID && $0.endTime != nil && $0.isDeload != true
                && $0.startTime != newCycleStartedAt && range.contains($0.startTime)
        } && !metaPlanSkips.contains { $0.metaPlanId == metaPlanID && range.contains($0.skippedAt) }
    }
}

/// Buttons side by side, wrapped to the next line where they do not fit.
struct IOSButtonRow: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let frames = frames(width: proposal.width ?? .infinity, subviews: subviews)
        return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (subview, frame) in zip(subviews, frames(width: bounds.width, subviews: subviews)) {
            subview.place(
                at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                proposal: ProposedViewSize(frame.size)
            )
        }
    }

    private func frames(width: CGFloat, subviews: Subviews) -> [CGRect] {
        var origin = CGPoint.zero
        var lineHeight: CGFloat = 0
        return subviews.map { subview in
            var size = subview.sizeThatFits(.unspecified)
            // Large text: a single button may need the whole line and wrap inside it.
            if size.width > width { size = subview.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            if origin.x > 0, origin.x + size.width > width {
                origin = CGPoint(x: 0, y: origin.y + lineHeight + spacing)
                lineHeight = 0
            }
            defer {
                origin.x += size.width + spacing
                lineHeight = max(lineHeight, size.height)
            }
            return CGRect(origin: origin, size: size)
        }
    }
}

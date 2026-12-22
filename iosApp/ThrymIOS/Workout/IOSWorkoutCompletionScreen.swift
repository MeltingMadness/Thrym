import Shared
import SwiftUI

struct IOSWorkoutFinishSheet: View {
    let rows: [IOSWorkoutExerciseRow]
    /// Replaced slots: what happens to their plan rows ("Ersetzte Übungen").
    var replacements: [IOSWorkoutReplacementChoice] = []
    let busy: Bool
    let error: String?
    let onContinue: () -> Void
    let onFinish: ([ReplacementDecisionInput]) -> Void
    @State private var choices: [Int64: ReplacementDecision] = [:]
    private var remaining: Int { rows.compactMap(\.remainingPlannedSets).reduce(0, +) }
    private var planned: Int { rows.plannedSetCount }
    private var decisions: [ReplacementDecisionInput] {
        replacements.compactMap { choice in
            (choices[choice.targetID] ?? choice.options.first).map { ReplacementDecisionInput(targetId: choice.targetID, decision: $0) }
        }
    }
    /// With replaced slots the sheet opens tall, so every option and both buttons are reachable
    /// without dragging; the content scrolls if it is taller still.
    private var detents: Set<PresentationDetent> {
        if !replacements.isEmpty { return [.large] }
        return remaining > 0 ? [.medium, .large] : [.height(300), .medium]
    }

    var body: some View {
        if replacements.isEmpty {
            content
        } else {
            ScrollView { content }
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 18) {
            // With open planned sets the sheet warns and keeps training in front. With
            // everything logged, finishing is the natural next step and leads.
            Text(remaining > 0 ? String(localized: "Training beenden?") : planned > 0 ? String(localized: "Alles geschafft") : String(localized: "Training abschließen"))
                .font(.geist(.title2, weight: .bold))
            Text(remaining > 0 ? String(localized: "Noch \(remaining) geplante Sätze offen. \(planned - remaining) von \(planned) absolviert.") : planned > 0 ? String(localized: "Alle \(planned) geplanten Sätze sind geloggt.") : String(localized: "Deine bestätigten Sätze werden gespeichert."))
            if remaining > 0 {
                ScrollView {
                    VStack(spacing: 12) {
                        ForEach(rows.filter { ($0.remainingPlannedSets ?? 0) > 0 }) { row in
                            HStack { Text(row.listTitle); Spacer(); Text("\(row.remainingPlannedSets ?? 0) offen").thrymSecondaryText() }
                        }
                    }
                }.frame(maxHeight: 170)
            }
            if !replacements.isEmpty { replacementSection }
            if let error { Text(error).font(.geist(.footnote)).foregroundStyle(.red) }
            let continueButton = Button(action: onContinue) { Text("Weitertrainieren").frame(maxWidth: .infinity).padding(.vertical, 7) }
            let finishButton = Button { onFinish(decisions) } label: { Text(busy ? String(localized: "Speichert …") : remaining > 0 ? String(localized: "Trotzdem beenden") : String(localized: "Training beenden")).frame(maxWidth: .infinity).padding(.vertical, 7) }
            if remaining > 0 {
                continueButton.buttonStyle(.borderedProminent).thrymButtonText().disabled(busy)
                finishButton.buttonStyle(.bordered).disabled(busy)
            } else {
                finishButton.buttonStyle(.borderedProminent).thrymButtonText().disabled(busy)
                continueButton.buttonStyle(.bordered).disabled(busy)
            }
            Text("Nur absolvierte Sätze zählen zum Ergebnis.").font(.geist(.caption)).thrymSecondaryText()
        }.padding(24).presentationDetents(detents).presentationDragIndicator(.visible)
    }

    /// One choice per replaced slot, in the style of the plan changes after the workout.
    private var replacementSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Ersetzte Übungen").font(.geist(.headline)).accessibilityAddTraits(.isHeader)
            ForEach(replacements) { replacement in
                // One group per slot: the row heads its options, and each option names its row,
                // so with two replaced slots "Als Alternative merken" says which one it is for.
                VStack(alignment: .leading, spacing: 8) {
                    Text(replacement.title).font(.geist(.subheadline, weight: .semibold))
                        .accessibilityAddTraits(.isHeader)
                    ForEach(replacement.options, id: \.name) { option in
                        let isChosen = (choices[replacement.targetID] ?? replacement.options.first) == option
                        Button { choices[replacement.targetID] = option } label: {
                            HStack(spacing: 12) {
                                Image(systemName: isChosen ? "largecircle.fill.circle" : "circle").font(.title3)
                                Text(replacement.text(of: option)).font(.geist(.subheadline)).foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                            .background(isChosen ? Color.accentColor.opacity(0.12) : Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
                            .overlay { RoundedRectangle(cornerRadius: 12).stroke(isChosen ? Color.accentColor : .secondary.opacity(0.3)) }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(busy)
                        .accessibilityLabel(Text("\(replacement.title): \(replacement.text(of: option))"))
                        .accessibilityValue(isChosen ? String(localized: "Ausgewählt") : String(localized: "Nicht ausgewählt"))
                    }
                }
                .accessibilityElement(children: .contain)
            }
        }
    }
}

struct IOSWorkoutCompletionScreen: View {
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.thrymAppearance) private var appearance
    @EnvironmentObject private var settings: IOSSettingsViewModel
    let session: ILWorkoutSession
    let rows: [IOSWorkoutExerciseRow]
    let unitSystem: String
    /// The workout's guard: a double tap on "Beenden" must not reach the buttons here.
    let tapGuard: IOSWorkoutLogTapGuard
    let onClose: () -> Void
    @State private var showPlanChanges = false
    @State private var editPlan = false
    @State private var planApplied = false
    @State private var trainingMaxReview = IOSTrainingMaxReview()
    private static let trainingMaxCardID = "trainingMaxCard"
    /// Records of this workout (`IOSWorkoutRecords.summary`), computed outside `body`.
    @State private var recordSummary: IOSWorkoutRecordSummary?
    /// Round marks of this workout per exercise and its facts (number, weekly goal, jubilee, comeback).
    @State private var marks: [Int64: [StrengthMark]] = [:]
    @State private var facts: CompletionFacts?
    /// The workout (`instanceKey`) whose records already played the success haptic, so a rebuilt or
    /// restored screen does not celebrate twice.
    @SceneStorage("thrym.workout.recordsCelebratedSession") private var recordsCelebratedSession = ""
    /// The workout (`instanceKey`) whose celebration already played, so it shows once.
    @SceneStorage("thrym.workout.celebratedSession") private var celebratedSession = ""
    /// Whether the records, marks and facts are computed; until then the celebration waits.
    @State private var loaded = false
    @State private var highlights = CompletionHighlightSelection(shown: [], more: 0)
    /// XP and level-up of this workout; nil without XP or when the game elements are switched off.
    @State private var xpCelebration: SessionCelebration?
    private var sets: [ILWorkoutSet] { store.data?.workoutSets.filter { $0.sessionId == session.id && $0.isLogged } ?? [] }
    private var remaining: Int { rows.compactMap(\.remainingPlannedSets).reduce(0, +) }
    private var cardio: IOSCardioSummary? {
        IOSCardioSummary(sets: sets, exercises: summaryRows.map(\.exercise), unitSystem: unitSystem)
    }
    /// A replaced slot shows A with its sets before the swap, then B (`forSummary`).
    private var summaryRows: [IOSWorkoutExerciseRow] { rows.forSummary }
    private var showsCelebration: Bool { settings.state.gamificationEnabled && (xpCelebration != nil || !highlights.isEmpty) }
    private var celebrating: Bool { celebratedSession != session.instanceKey && (!loaded || showsCelebration) }

    var body: some View {
        ScrollViewReader { proxy in
            Group {
                if celebrating {
                    celebration
                } else if appearance == .liquidGlass {
                    glassBody
                } else {
                    emberBody
                }
            }
            // The card shrinks to one line above the visible part.
            .onChange(of: trainingMaxReview.isPostponed) { _, isPostponed in
                if isPostponed { proxy.scrollTo(Self.trainingMaxCardID, anchor: .center) }
            }
        }
        // The order joins the key: a restored screen gets the stored order after its first frame.
        .task(id: "\(session.id)-\(session.endTime ?? 0)-\(sets.count)-\(rows.map(\.id).joined(separator: ","))") {
            updateRecords()
        }
        .trainingMaxReview($trainingMaxReview, scope: .session(session.id), unitSystem: unitSystem)
    }

    @ViewBuilder
    private var celebration: some View {
        if loaded, let recordSummary {
            IOSWorkoutCelebration(
                session: session,
                sets: sets,
                cardio: cardio,
                facts: facts,
                celebration: xpCelebration,
                highlights: highlights.shown.compactMap {
                    IOSWorkoutRecords.highlightText($0, summary: recordSummary, facts: facts, unitSystem: unitSystem)
                },
                more: Int(highlights.more),
                unitSystem: unitSystem,
                tapGuard: tapGuard
            ) {
                // The summary has "Fertig" where the celebration's button was.
                tapGuard.block()
                recordsCelebratedSession = session.instanceKey
                celebratedSession = session.instanceKey
            }
        } else {
            // A blank page until the data is there, so the summary does not flash first.
            theme.palette(for: colorScheme).background
                .ignoresSafeArea()
                .toolbar(.hidden, for: .navigationBar)
        }
    }

    private func updateRecords() {
        defer { loaded = true }
        guard let data = store.data else {
            recordSummary = nil
            return
        }
        let summary = IOSWorkoutRecords.summary(session: session, rows: rows, data: data)
        recordSummary = summary
        marks = IOSRecognition.sessionMarks(
            sessionID: session.id,
            exercises: Self.markExercises(of: rows),
            data: data,
            unitSystem: unitSystem
        )
        facts = IOSRecognition.completionFacts(sessionID: session.id, sessions: data.workoutSessions, settings: settings.state)
        highlights = IOSWorkoutRecords.highlights(summary: summary, marks: marks, facts: facts)
        if settings.state.gamificationEnabled, xpCelebration == nil, celebratedSession != session.instanceKey {
            xpCelebration = IOSGamification.celebrate(sessionID: session.id, data: data, settings: settings.state)
        }
        // The celebration plays its own haptic.
        if summary.recordCount > 0, recordsCelebratedSession != session.instanceKey,
           celebratedSession == session.instanceKey || !showsCelebration {
            recordsCelebratedSession = session.instanceKey
            let feedback = UINotificationFeedbackGenerator()
            feedback.prepare()
            feedback.notificationOccurred(.success)
        }
    }

    /// The exercises whose marks the workout shows: those of the summary, so A with its sets
    /// before a swap counts too, like on Android. Each once, in summary order.
    static func markExercises(of rows: [IOSWorkoutExerciseRow]) -> [ILExercise] {
        var seen = Set<Int64>()
        return rows.forSummary.map(\.exercise).filter { seen.insert($0.id).inserted }
    }

    @ViewBuilder
    private var recordsCard: some View {
        if let recordSummary, !recordSummary.exercises.isEmpty {
            IOSWorkoutRecordsCard(summary: recordSummary, unitSystem: unitSystem, marks: marks)
        }
    }

    @ViewBuilder
    private var trainingMaxCard: some View {
        if !trainingMaxReview.isEmpty {
            IOSTrainingMaxReviewCard(model: $trainingMaxReview, scope: .session(session.id), unitSystem: unitSystem)
                .id(Self.trainingMaxCardID)
        }
    }

    @ViewBuilder
    private var factsBlock: some View {
        if let facts {
            IOSCompletionFactsBlock(facts: facts)
        }
    }

    /// Liquid Glass: "Geschafft.", three lenses, the record board on tinted glass,
    /// the logged sets and "Fertig" as the bright main action.
    private var glassBody: some View {
        let volume = sets.workVolumeKg
        let volumeText = ilVolumeText(volume.rounded(), unitSystem: unitSystem)
        let trained = summaryRows.filter { row in row.sets.contains(where: \.isLogged) }
        let trainedCount = summaryRows.trainedExerciseCount
        return ScrollView {
            VStack(spacing: 20) {
                VStack(spacing: 6) {
                    Text([
                        session.startDate.formatted(.dateTime.weekday(.wide).day().month(.twoDigits)),
                        session.name.isEmpty ? nil : session.name,
                        facts.map { String(localized: "Training \(Int($0.trainingNumber))") }
                    ]
                        .compactMap { $0 }.joined(separator: " · ").uppercased())
                        .font(.geist(.caption, weight: .bold))
                        .tracking(0.8)
                        .thrymSecondaryText()
                        .multilineTextAlignment(.center)
                    Text(remaining > 0 ? String(localized: "Teiltraining gespeichert") : String(localized: "Geschafft."))
                        .font(.geist(size: remaining > 0 ? 34 : 54, weight: .bold))
                        .tracking(-1.5)
                        .multilineTextAlignment(.center)
                        .accessibilityAddTraits(.isHeader)
                    if remaining > 0 {
                        Text("Vorzeitig beendet · \(sets.count) bestätigte Sätze")
                            .thrymSecondaryText()
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 20)

                HStack(spacing: 8) {
                    lens(session.durationSeconds < 60 ? "< 1" : "\(session.durationSeconds / 60)", unit: String(localized: "min"), label: String(localized: "Dauer"))
                    if let cardio, cardio.isOnlyCardio {
                        ForEach(cardio.figures, id: \.title) { figure in
                            let parts = figure.value.valueAndUnit
                            lens(parts.value, unit: parts.unit, label: figure.title, spoken: figure.value.spoken)
                        }
                    } else {
                        lens(String(volumeText.split(separator: " ").dropLast().joined(separator: " ")),
                             unit: String(volumeText.split(separator: " ").last ?? ""), label: String(localized: "Volumen"))
                    }
                    // Time and distance fill the row already.
                    if cardio?.isOnlyCardio != true || cardio?.figures.count == 1 {
                        lens("\(trainedCount)", unit: trainedCount == 1 ? String(localized: "Übung (Anzahl)", comment: "Unit under the exercise count, like min and kg") : String(localized: "Übungen (Anzahl)", comment: "Unit under the exercise count, like min and kg"), label: String(localized: "Übungen"))
                    }
                }
                if let cardio, !cardio.isOnlyCardio {
                    Label(cardio.namedLine.text, systemImage: "figure.run")
                        .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(cardio.namedLine.spoken)
                }

                factsBlock
                recordsCard
                trainingMaxCard

                ForEach(trained) { row in
                    VStack(alignment: .leading, spacing: 6) {
                        Text(row.listTitle).font(.geist(.headline, weight: .heavy))
                        ForEach(Array(row.sets.filter(\.isLogged).enumerated()), id: \.element.id) { index, set in
                            setLine(set, number: index + 1, exercise: row.exercise)
                                .font(.geist(.subheadline))
                                .monospacedDigit()
                                .thrymSecondaryText()
                        }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .liquidGlass(in: RoundedRectangle(cornerRadius: 26, style: .continuous))
                }

                if session.planId != nil, rows.contains(where: \.takesPerformedValues) {
                    Button(planApplied ? String(localized: "Satzwerte übernommen") : String(localized: "Planänderungen prüfen")) { showPlanChanges = true }
                        .buttonStyle(.bordered).disabled(planApplied)
                }
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 20)
        }
        .toolbar(.hidden, for: .navigationBar)
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 10) {
                NavigationLink { IOSWorkoutDetailScreen(sessionID: session.id) } label: {
                    Text("Trainingsdetails öffnen")
                        .font(.geist(.body, weight: .heavy))
                        .frame(maxWidth: .infinity, minHeight: 54)
                        .liquidGlass(in: Capsule())
                }
                .buttonStyle(.plain)
                Button("Fertig", action: onClose)
                    .buttonStyle(IOSWorkoutGlassPrimaryButtonStyle())
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 12)
        }
        .sheet(isPresented: $showPlanChanges) {
            IOSWorkoutPlanChangesSheet(sessionID: session.id, rows: rows, unitSystem: unitSystem,
                onEditor: { showPlanChanges = false; editPlan = true }, onApplied: { planApplied = true })
        }
        .navigationDestination(isPresented: $editPlan) {
            IOSPlanEditorScreen(planID: session.planId, unitSystem: unitSystem)
        }
    }

    private func lens(_ value: String, unit: String, label: String, spoken: String? = nil) -> some View {
        VStack(spacing: 8) {
            // A clear square sets the lens size to the full column width.
            Color.clear
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    VStack(spacing: 0) {
                        Text(value)
                            .font(.geist(size: value.count > 5 ? 22 : 28, weight: .bold))
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                        Text(unit)
                            .font(.geist(.caption, weight: .bold))
                            .thrymSecondaryText()
                            .lineLimit(1)
                    }
                    .padding(8)
                }
                .liquidGlass(in: Circle())
            Text(label.uppercased())
                .font(.geist(.caption, weight: .bold))
                .tracking(0.8)
                .thrymSecondaryText()
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(label): \(spoken ?? "\(value) \(unit)")")
    }

    private var emberBody: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Label(remaining > 0 ? String(localized: "Vorzeitig beendet · \(sets.count) bestätigte Sätze") : String(localized: "Training gespeichert"), systemImage: "checkmark.circle.fill")
                    .foregroundStyle(.green).padding().frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.green.opacity(0.1), in: RoundedRectangle(cornerRadius: 14))
                Text(remaining > 0 ? String(localized: "Teiltraining gespeichert") : String(localized: "Training geschafft")).font(.geist(.title, weight: .bold))
                Text([session.name.isEmpty ? nil : session.name, facts.map { String(localized: "Training \(Int($0.trainingNumber))") }]
                    .compactMap { $0 }.joined(separator: " · "))
                    .thrymSecondaryText()
                HStack(spacing: 12) {
                    metric(String(localized: "Dauer"), String(localized: "\(session.durationSeconds / 60) min"))
                    metric(String(localized: "Sätze"), "\(sets.count)")
                }
                if cardio?.isOnlyCardio != true {
                    metric(String(localized: "Volumen"), iosWorkoutDisplayWeight(kilograms: sets.workVolumeKg, unitSystem: unitSystem))
                }
                if let cardio {
                    HStack(spacing: 12) {
                        ForEach(cardio.figures, id: \.title) { metric($0.title, $0.value.text, spoken: $0.value.spoken) }
                    }
                }
                factsBlock
                recordsCard
                trainingMaxCard
                ForEach(summaryRows.filter { !$0.sets.isEmpty }) { row in
                    VStack(alignment: .leading, spacing: 10) {
                        Text(row.listTitle).font(.geist(.headline))
                        ForEach(Array(row.sets.filter(\.isLogged).enumerated()), id: \.element.id) { index, set in
                            setLine(set, number: index + 1, exercise: row.exercise).font(.geist(.subheadline)).monospacedDigit()
                        }
                    }.padding().frame(maxWidth: .infinity, alignment: .leading)
                        .background(theme.palette(for: colorScheme).surface, in: RoundedRectangle(cornerRadius: 14))
                }
                if session.planId != nil, rows.contains(where: \.takesPerformedValues) {
                    Button(planApplied ? String(localized: "Satzwerte übernommen") : String(localized: "Planänderungen prüfen")) { showPlanChanges = true }
                        .buttonStyle(.bordered).disabled(planApplied)
                }
            }.padding(20)
        }
        .navigationTitle("Training gespeichert")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Fertig", action: onClose) } }
        .safeAreaInset(edge: .bottom) {
            NavigationLink { IOSWorkoutDetailScreen(sessionID: session.id) } label: {
                Text("Trainingsdetails öffnen").frame(maxWidth: .infinity).padding(.vertical, 7)
            }.buttonStyle(.borderedProminent).thrymButtonText().padding().background(.bar)
        }
        .sheet(isPresented: $showPlanChanges) {
            IOSWorkoutPlanChangesSheet(sessionID: session.id, rows: rows, unitSystem: unitSystem,
                onEditor: { showPlanChanges = false; editPlan = true }, onApplied: { planApplied = true })
        }
        .navigationDestination(isPresented: $editPlan) {
            IOSPlanEditorScreen(planID: session.planId, unitSystem: unitSystem)
        }
    }
    /// "Satz 1 · 50 kg (20 · 20 · 10) × 10 Wdh"; VoiceOver hears a load distribution with the
    /// three positions written out instead of the compact brackets.
    /// A cardio block reads "Block 1 · 30:00 · 5 km · 6:00 min/km".
    private func setLine(_ set: ILWorkoutSet, number: Int, exercise: ILExercise) -> some View {
        if let block = set.cardio {
            let line = IOSCardioFormat(exercise: exercise, unitSystem: unitSystem).result(block)
            let name = String(localized: "Block \(number)")
            return Text(verbatim: "\(name) · \(line.unbroken)")
                .accessibilityLabel(Text(verbatim: "\(name), \(line.spoken)"))
        }
        let line = Self.setLineText(set, number: number, addedLoad: exercise.tracksAddedLoad, unitSystem: unitSystem)
        return Text(verbatim: line.visible).accessibilityLabel(Text(verbatim: line.spoken))
    }

    /// `number` is the place among the logged sets; the stored number has gaps after a deletion.
    static func setLineText(_ set: ILWorkoutSet, number: Int, addedLoad: Bool, unitSystem: String) -> (visible: String, spoken: String) {
        let visible = String(localized: "Satz \(number) · \(iosSetValueText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))")
        let spoken = set.loadParts == nil
            ? visible
            : String(localized: "Satz \(number) · \(iosSetValueAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))")
        return (visible, spoken)
    }

    private func metric(_ title: String, _ value: String, spoken: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.geist(.caption)).thrymSecondaryText()
            Text(value).font(.geist(.title2, weight: .bold).monospacedDigit()).accessibilityLabel(spoken ?? value)
        }.padding().frame(maxWidth: .infinity, alignment: .leading)
            .background(theme.palette(for: colorScheme).surface, in: RoundedRectangle(cornerRadius: 14))
    }
}

extension IOSWorkoutExerciseRow {
    /// Whether the plan may take over what was done (`PlannedSets.takesPerformedValues`): not
    /// percentages, sets of a week or cardio targets.
    var takesPerformedValues: Bool {
        // A cardio target without values has no set targets to tell it by. A replacement was not
        // what the plan asked for; the finish sheet decides about it.
        guard !isCardio, !isReplacement else { return false }
        return target.map { target in target.setTargets.allSatisfy { !$0.usesWeekOrPercent && $0.cardio == nil } } ?? false
    }
}

/// One planned set whose performed values differ from the plan.
private struct IOSWorkoutPlanChange: Identifiable {
    let id: String
    let exerciseName: String
    let setNumber: Int
    let plan: String
    let today: String
}

private struct IOSWorkoutPlanChangeCard: View {
    let change: IOSWorkoutPlanChange
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("\(change.exerciseName) · Satz \(change.setNumber)").font(.geist(.headline))
            // A grid keeps the values aligned whatever the label lengths.
            Grid(alignment: .leading, horizontalSpacing: 12, verticalSpacing: 6) {
                GridRow {
                    Text("Plan")
                    Text(verbatim: change.plan)
                }
                GridRow {
                    Text("Heute").thrymAccentText()
                    Text(verbatim: change.today).thrymAccentText()
                }
            }
            .monospacedDigit()
        }
        .padding()
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
    }
}

private struct IOSWorkoutPlanChangesSheet: View {
    @Environment(IOSTrainingStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    let sessionID: Int64
    let rows: [IOSWorkoutExerciseRow]
    let unitSystem: String
    let onEditor: () -> Void
    let onApplied: () -> Void
    @State private var choice = 0
    @State private var busy = false
    @State private var error: String?
    private func weightText(_ kilograms: Double) -> String {
        iosPlainLoadText(kilograms) { iosWorkoutDisplayWeight(kilograms: $0, unitSystem: unitSystem) }
    }
    private var changes: [IOSWorkoutPlanChange] {
        // The coach has already adjusted these to the workout; the store leaves them alone.
        let coachAdjusted = Set((store.data?.progressionSuggestions ?? [])
            .filter { $0.status == "ACCEPTED" }
            .map(\.sourceTargetSnapshotId))
        return rows.filter { row in
            row.takesPerformedValues && !(row.target.map { coachAdjusted.contains($0.id) } ?? false)
        }.flatMap(changes(in:))
    }
    private func changes(in row: IOSWorkoutExerciseRow) -> [IOSWorkoutPlanChange] {
        guard let target = row.target else { return [] }
        var slots = target.setTargets
        if slots.isEmpty {
            let planned = ILPlannedSet(reps: target.target.reps, weightKg: target.target.weightKg)
            slots = Array(repeating: planned, count: min(100, max(0, target.target.sets)))
        }
        var result: [IOSWorkoutPlanChange] = []
        for (index, match) in row.matchedSlots.enumerated() {
            guard let match, slots.indices.contains(index), row.sets.indices.contains(match) else { continue }
            let slot = slots[index]
            let set = row.sets[match]
            // The reps of an open-ended set are its minimum and stay in the plan.
            let repsChanged = !slot.amrap && set.reps != slot.reps
            guard repsChanged || PlannedSets.shared.loadDiffers(plannedKg: slot.weightKg, performedKg: set.weightKg) else { continue }
            let planReps = IOSTrainingMaxText.reps(slot.reps, amrap: slot.amrap)
            result.append(IOSWorkoutPlanChange(
                id: "\(row.id)-\(index)",
                exerciseName: row.exercise.displayName,
                setNumber: index + 1,
                plan: "\(weightText(slot.weightKg)) × \(planReps)",
                today: "\(weightText(set.weightKg)) × \(set.reps)"
            ))
        }
        return result
    }
    private let titles = [String(localized: "Nur dieses Training"), String(localized: "Satzwerte übernehmen"), String(localized: "Plan im Editor anpassen")]
    private let subtitles = [String(localized: "Plan unverändert lassen"), String(localized: "Nur ausgeführte Sätze aktualisieren · individuelle Vorgaben, manuelle Progression"), String(localized: "Übungen und Vorgaben selbst bearbeiten")]
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Wähle bewusst").font(.geist(.title, weight: .bold))
                    Text("Das Training ist gespeichert. Was soll für das nächste Training gelten?").thrymSecondaryText()
                    ForEach(changes) { IOSWorkoutPlanChangeCard(change: $0) }
                    ForEach(0..<3, id: \.self) { index in
                        Button { choice = index } label: {
                            HStack(alignment: .top, spacing: 12) {
                                Image(systemName: choice == index ? "largecircle.fill.circle" : "circle").font(.title2)
                                VStack(alignment: .leading, spacing: 6) {
                                    Text(titles[index]).font(.geist(.headline)).foregroundStyle(.primary)
                                    Text(subtitles[index]).font(.geist(.caption)).thrymSecondaryText()
                                }
                                Spacer(minLength: 0)
                            }.padding().frame(maxWidth: .infinity, alignment: .leading)
                                .background(choice == index ? Color.accentColor.opacity(0.12) : Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
                                .overlay { RoundedRectangle(cornerRadius: 14).stroke(choice == index ? Color.accentColor : .secondary.opacity(0.3)) }
                        }.buttonStyle(.plain).disabled(busy).accessibilityValue(choice == index ? String(localized: "Ausgewählt") : String(localized: "Nicht ausgewählt"))
                    }
                    Text("Offene Übungen und Sätze bleiben im Plan.").font(.geist(.caption))
                    if let error { Text(error).foregroundStyle(.red) }
                }.padding(20)
            }
            .navigationTitle("Planänderungen").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Später") { dismiss() }.disabled(busy).thrymToolbarDismiss() } }
            .safeAreaInset(edge: .bottom) {
                Button {
                    switch choice {
                    case 0: dismiss()
                    case 2: dismiss(); onEditor()
                    default: Task {
                        busy = true
                        let success = await store.command("plan.applyPerformedSets", fields: ["sessionId": sessionID])
                        busy = false
                        if success { onApplied(); dismiss() } else { error = store.errorMessage ?? String(localized: "Plan konnte nicht geändert werden.") }
                    }
                    }
                } label: {
                    Text(busy ? String(localized: "Speichert …") : [String(localized: "Plan unverändert lassen"), String(localized: "Satzwerte übernehmen"), String(localized: "Planeditor öffnen")][choice]).frame(maxWidth: .infinity).padding(.vertical, 7)
                }.buttonStyle(.borderedProminent).thrymButtonText().disabled(busy).padding().background(.bar)
            }
            .interactiveDismissDisabled(busy)
        }
    }
}

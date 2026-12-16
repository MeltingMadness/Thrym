import Shared
import SwiftUI

// Cards whose targets come from a program: percentages of a training max, program weeks and sets
// with as many reps as possible. Rules: `docs/features/trainingsmaximum.md`.

extension IOSWorkoutExerciseRow {
    /// A card with percentages. Its weights were calculated at the start of the workout.
    /// A replacement keeps none of the plan's program rules.
    var usesPercent: Bool { !isReplacement && target?.setTargets.contains { $0.percent != nil } == true }

    /// The target differs from set to set in a way "3 × 8" cannot say.
    var hasProgramTargets: Bool {
        !isReplacement && target?.setTargets.contains { $0.usesWeekOrPercent || $0.amrap } == true
    }

    /// Minimum of the next set when it goes for as many reps as possible. The entry starts empty
    /// then: the minimum as a prefill would be logged by mistake.
    var amrapMinimum: Int? { nextPlannedSet.flatMap { $0.amrap ? $0.reps : nil } }

    /// Reps the next entry starts with; 0 leaves the field empty.
    var prefilledReps: Int { amrapMinimum == nil ? targetReps : 0 }

    var programWeek: Int? { isReplacement ? nil : target?.setTargets.lazy.compactMap(\.week).first }

    /// The training max of the card; nil when its sets use different ones.
    var trainingMaxKg: Double? {
        guard !isReplacement else { return nil }
        let values = Set(target?.setTargets.compactMap(\.trainingMaxKg) ?? [])
        return values.count == 1 ? values.first : nil
    }

    var showsProgramDeload: Bool { usesPercent && deloadMode != "NONE" }

    /// Resets the entry when a deload replaces the set it was prefilled for.
    var programEntryKey: String {
        guard usesPercent, let slot = nextPlannedSet else { return "" }
        return "\(slot.weightKg)-\(slot.reps)-\(slot.amrap)"
    }

    /// "Kniebeuge", or "Kniebeuge · Teil 1 von 2" while the plan has the exercise twice.
    var listTitle: String {
        [exercise.displayName, partText].compactMap { $0 }.joined(separator: " · ")
    }

    var partText: String? {
        part.map { String(localized: "Teil \($0.number) von \($0.count)") }
    }
}

/// Which card of the same exercise this is, in plan order.
struct IOSWorkoutCardPart: Equatable {
    let number: Int
    let count: Int

    /// The parts by target id. Only cards with program targets count: two ordinary cards of an
    /// exercise look as they always did.
    static func parts(of targets: [ILWorkoutPlanTarget]) -> [Int64: IOSWorkoutCardPart] {
        var result: [Int64: IOSWorkoutCardPart] = [:]
        for (_, cards) in Dictionary(grouping: targets, by: \.exerciseId)
        where cards.count > 1 && cards.contains(where: { $0.setTargets.contains(where: \.usesWeekOrPercent) }) {
            for (index, card) in cards.enumerated() {
                result[card.id] = IOSWorkoutCardPart(number: index + 1, count: cards.count)
            }
        }
        return result
    }
}

enum IOSWorkoutProgramDeload {
    /// What a card with percentages shows during a deload; nil for every other card, which
    /// `DeloadTargetAdjustment` handles.
    static func slots(of target: ILWorkoutPlanTarget, deloadMode: String, unitSystem: String) -> [ILPlannedSet]? {
        guard deloadMode != "NONE", target.setTargets.contains(where: { $0.percent != nil }) else { return nil }
        let lighter = TrainingMaxTargets.shared.forDeload(
            setTargets: target.setTargets.shared,
            unit: IOSWeight.isImperial(unitSystem) ? .imperial : .metric
        )
        return try? JSONDecoder().decode([ILPlannedSet].self, from: Data(PlannedSets.shared.encode(sets: lighter).utf8))
    }

    /// Sets, reps and weight of the card as one line; counts work sets only.
    static func summary(of slots: [ILPlannedSet]) -> ILProgressionTarget {
        let work = slots.filter(\.isWorkSet)
        return ILProgressionTarget(sets: work.count, reps: work.first?.reps ?? 0, weightKg: work.first?.weightKg ?? 0)
    }
}

/// Week, training max and the target of the next set. Same in the detailed and the simple view.
struct IOSWorkoutProgramTargetView: View {
    let row: IOSWorkoutExerciseRow
    let unitSystem: String
    /// "2/8" at the end of the first line; the simple view shows its table instead.
    var progressText: String?
    var progressSpoken: String?

    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        VStack(alignment: .leading, spacing: 6) {
            if headline != nil || progressText != nil {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    if let headline {
                        Text(headline)
                            .font(.geist(.subheadline, weight: .semibold))
                            .accessibilityLabel(spokenHeadline ?? headline)
                    }
                    Spacer(minLength: 0)
                    if let progressText {
                        Text(progressText)
                            .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                            .foregroundStyle(row.isComplete ? palette.success : palette.textSecondary)
                            .accessibilityLabel(progressSpoken ?? progressText)
                    }
                }
            }
            if let reference = row.referenceExerciseName {
                Text("\(row.exercise.displayName) rechnet mit \(reference)")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
            }
            if let slot = row.nextPlannedSet {
                VStack(alignment: .leading, spacing: 2) {
                    targetLine(slot)
                    if slot.amrap {
                        Text("So viele saubere Wiederholungen wie möglich, mindestens \(slot.reps)")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                            .fixedSize(horizontal: false, vertical: true)
                            // The line above already says it.
                            .accessibilityHidden(true)
                    }
                }
            }
            if row.showsProgramDeload {
                Label {
                    Text("Deload: weniger Sätze und leichter, kein Satz bis ans Limit").thrymSecondaryText()
                } icon: {
                    Image(systemName: "leaf").foregroundStyle(palette.information)
                }
                    .font(.geist(.caption))
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var weightText: String? { row.trainingMaxKg.map { IOSTrainingMaxText.weight($0, unitSystem: unitSystem) } }

    private var headline: String? {
        switch (row.programWeek, weightText) {
        case let (week?, weight?): return String(localized: "Woche \(week) · TM \(weight)")
        case let (week?, nil): return String(localized: "Woche \(week)")
        case let (nil, weight?): return String(localized: "TM \(weight)")
        case (nil, nil): return nil
        }
    }

    /// "TM" is an abbreviation; VoiceOver says the word.
    private var spokenHeadline: String? {
        guard let weightText else { return nil }
        return row.programWeek.map { String(localized: "Woche \($0), Trainingsmaximum \(weightText)") }
            ?? String(localized: "Trainingsmaximum \(weightText)")
    }

    /// "80 kg × 3+ · 90 % von 90 kg"
    private func targetLine(_ slot: ILPlannedSet) -> some View {
        let load = iosSetLoadText(weightKg: slot.weightKg, unitSystem: unitSystem, addedLoad: row.exercise.tracksAddedLoad)
        let goal = "\(load) × \(IOSTrainingMaxText.reps(slot.reps, amrap: slot.amrap))"
        var spoken = [slot.amrap
            ? String(localized: "\(load), mindestens \(slot.reps) Wiederholungen, so viele wie möglich")
            : String(localized: "\(slot.reps) Wiederholungen, \(load)")]
        var origin: String?
        if let percent = slot.percent, let trainingMaxKg = slot.trainingMaxKg {
            let share = IOSTrainingMaxText.percent(percent)
            let weight = IOSTrainingMaxText.weight(trainingMaxKg, unitSystem: unitSystem)
            origin = String(localized: "\(share) von \(weight)")
            spoken.append(String(localized: "\(share) vom Trainingsmaximum \(weight)"))
        }
        let line = Text(goal).font(.geist(.headline).monospacedDigit())
            + Text(origin.map { " · \($0)" } ?? "").font(.geist(.subheadline)).foregroundColor(
                theme.palette(for: colorScheme).textSecondary
            )
        return Label { line } icon: { Image(systemName: "target").accessibilityHidden(true) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(spoken.joined(separator: ", "))
    }
}

/// A reps field that asks for as many reps as possible: VoiceOver hears the minimum while the field
/// is empty, the placeholder alone would read "3 plus".
struct IOSAmrapFieldValue: ViewModifier {
    let minimum: Int?
    let text: String

    func body(content: Content) -> some View {
        if let minimum {
            content.accessibilityValue(text.isEmpty
                ? String(localized: "Noch leer. So viele wie möglich, mindestens \(minimum)")
                : text)
        } else {
            content
        }
    }
}

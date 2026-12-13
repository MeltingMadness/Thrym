import SwiftUI

/// What was logged for an exercise in the previous matching workout: one line with its last work
/// set ("Letztes Training: 60 kg × 8 Wdh") that opens to the list of all its sets. Same on Android
/// (`PreviousSessionDisclosure`).
struct IOSWorkoutLastSets: View {
    let sets: [ILWorkoutSet]
    let date: Date?
    let unitSystem: String
    let addedLoad: Bool
    let intensitySystem: String
    /// The sets come from the same place of the plan only, see `IOSWorkoutExerciseRow.usesPercent`.
    var samePositionOnly = false

    @State private var isExpanded = false
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        VStack(alignment: .leading, spacing: 8) {
            Button {
                withAnimation(reduceMotion ? nil : .snappy(duration: 0.25)) { isExpanded.toggle() }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "clock.arrow.circlepath")
                    Text(Self.summary(of: sets, unitSystem: unitSystem, addedLoad: addedLoad))
                        .multilineTextAlignment(.leading)
                    Spacer(minLength: 4)
                    Image(systemName: "chevron.down")
                        .fontWeight(.semibold)
                        .rotationEffect(.degrees(isExpanded ? 180 : 0))
                }
                .font(.geist(.caption))
                .foregroundStyle(palette.information)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Self.summary(of: sets, unitSystem: unitSystem, addedLoad: addedLoad, spoken: true))
            .accessibilityValue(isExpanded ? String(localized: "Geöffnet") : String(localized: "Geschlossen"))

            if isExpanded {
                VStack(alignment: .leading, spacing: 8) {
                    if samePositionOnly {
                        Text("Letzte Sätze an dieser Stelle im Plan")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                    }
                    if let date {
                        Text(date, format: .dateTime.weekday(.wide).day().month(.wide))
                            .font(.geist(.caption, weight: .semibold))
                            .thrymSecondaryText()
                    }
                    ForEach(sets.sorted { ($0.setNumber, $0.id) < ($1.setNumber, $1.id) }) { set in line(set) }
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(palette.information.opacity(0.1), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .transition(.opacity)
            }
        }
        // The 44 pt of the button carry the distance to the lines around it.
        .padding(.top, -8)
        .padding(.bottom, isExpanded ? 0 : -8)
    }

    private func line(_ set: ILWorkoutSet) -> some View {
        let type = resolvedIOSWorkoutSetType(set)
        let intensity = iosWorkoutFormatIntensity(storedRPE: set.rpe, intensitySystem: intensitySystem)
            .map { "\(intensitySystem.uppercased()) \($0)" }
        return HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text("\(set.setNumber)")
                .monospacedDigit()
                .frame(minWidth: 18, alignment: .leading)
                .thrymSecondaryText()
            Text(iosSetValueText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))
            Spacer(minLength: 4)
            // A normal work set needs no label.
            Text([type == .normal ? nil : type.shortName, intensity].compactMap { $0 }.joined(separator: " · "))
                .font(.geist(.caption))
                .thrymSecondaryText()
        }
        .font(.geist(.subheadline))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Satz \(set.setNumber), \(type.displayName)")
        .accessibilityValue(
            [
                String(localized: "\(set.reps) Wiederholungen, \(iosSetLoadAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))"),
                intensity
            ].compactMap { $0 }.joined(separator: ", ")
        )
    }

    /// "Letztes Training: 60 kg × 8 Wdh" with the last work set; only "Letztes Training" when the
    /// exercise had nothing but warm-up, drop or back-off sets.
    static func summary(of sets: [ILWorkoutSet], unitSystem: String, addedLoad: Bool, spoken: Bool = false) -> String {
        guard let last = IOSWorkoutScreen.lastWorkSet(of: sets) else { return String(localized: "Letztes Training") }
        let value = spoken
            ? String(localized: "\(last.reps) Wiederholungen, \(iosSetLoadAccessibilityText(set: last, unitSystem: unitSystem, addedLoad: addedLoad))")
            : iosSetValueText(set: last, unitSystem: unitSystem, addedLoad: addedLoad)
        return String(localized: "Letztes Training: \(value)")
    }
}

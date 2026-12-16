import Shared
import SwiftUI

/// A stored alternative of a plan exercise as the editor shows it.
struct IOSPlanAlternativeChip: Identifiable, Equatable {
    let id: Int64
    let name: String
    let isArchived: Bool
}

/// Alternatives of a plan exercise: exercises of the same kind the workout offers as chips
/// instead of it. The shared store removes the own exercise and duplicates as well and rejects
/// unknown ones and the other kind; these rules keep the editor from offering them at all.
enum IOSPlanAlternatives {
    /// What the picker offers: the same kind, without the exercise itself and archived ones.
    static func offered(for exerciseID: Int64, isCardio: Bool, in exercises: [ILExercise]) -> [ILExercise] {
        exercises
            .filter { $0.id != exerciseID && !$0.isArchived && $0.isCardio == isCardio }
            .sortedByDisplayName()
    }

    /// `current` with the picked exercises appended in the order they were picked. Skips the
    /// exercise itself, ones already listed, the other kind and archived ones, so an exercise of
    /// the other kind created in the picker does not end up here.
    static func adding(_ picked: [ILExercise], to current: [Int64], exerciseID: Int64, isCardio: Bool) -> [Int64] {
        picked.reduce(into: current) { ids, exercise in
            guard exercise.id != exerciseID, !ids.contains(exercise.id),
                  exercise.isCardio == isCardio, !exercise.isArchived else { return }
            ids.append(exercise.id)
        }
    }

    /// The list to save: order kept, without the exercise itself and later duplicates. Archived
    /// alternatives stay, they are still part of the plan.
    static func sanitized(_ ids: [Int64], exerciseID: Int64) -> [Int64] {
        ids.reduce(into: []) { result, id in
            if id != exerciseID, !result.contains(id) { result.append(id) }
        }
    }

    /// The chips in stored order; an exercise missing from the catalog shows its ID.
    static func chips(_ ids: [Int64], exercises: [ILExercise]) -> [IOSPlanAlternativeChip] {
        ids.map { id in
            let exercise = exercises.first { $0.id == id }
            return IOSPlanAlternativeChip(
                id: id,
                name: exercise?.displayName ?? String(localized: "Übung nicht gefunden (ID \(id))"),
                isArchived: exercise?.isArchived ?? false
            )
        }
    }
}

/// "Alternativen" of a plan exercise row: a chip with ✕ per alternative and a button to add more.
/// Long lists wrap to the next line.
struct IOSPlanAlternativesSection: View {
    let chips: [IOSPlanAlternativeChip]
    let onAdd: () -> Void
    let onRemove: (Int64) -> Void

    @Environment(\.thrymAppearance) private var appearance
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Alternativen")
                .font(.geist(.subheadline))
            IOSButtonRow(spacing: 8) {
                ForEach(chips) { chip($0) }
                Button(action: onAdd) {
                    // Not a Label: in a form row it reports a size the wrapping layout cannot use.
                    HStack(spacing: 4) {
                        Image(systemName: "plus")
                        Text("Alternative hinzufügen")
                    }
                    .font(.geist(.caption))
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                // Borderless, so a tap in the form row does not also trigger the other buttons.
                .buttonStyle(.borderless)
                .accessibilityIdentifier("plan-add-alternative")
            }
        }
    }

    /// Looks like an unselected `ThrymFilterChip`: a slim capsule, the tap areas full height.
    private func chip(_ chip: IOSPlanAlternativeChip) -> some View {
        let palette = theme.palette(for: colorScheme)
        return HStack(spacing: 0) {
            HStack(spacing: 6) {
                Text(chip.name)
                    .font(.geist(.subheadline, weight: .semibold))
                    .lineLimit(1)
                    .accessibilityValue(chip.isArchived ? Text("Archiviert") : Text(""))
                if chip.isArchived {
                    Text("Archiviert")
                        .font(.geist(.caption2))
                        .accessibilityHidden(true)
                }
            }
            // An archived alternative stays in the plan but is greyed out.
            .foregroundStyle(chip.isArchived ? palette.textSecondary : palette.textPrimary)
            .opacity(chip.isArchived ? 0.6 : 1)
            .padding(.leading, 14)

            Button { onRemove(chip.id) } label: {
                Image(systemName: "xmark.circle.fill")
                    .thrymSecondaryText()
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(String(localized: "Alternative \(chip.name) entfernen"))
            .accessibilityIdentifier("plan-alternative-remove-\(chip.id)")
        }
        .background {
            Group {
                if appearance == .liquidGlass {
                    Capsule().fill(.clear).liquidGlass(.standard, in: Capsule())
                } else {
                    Capsule().fill(palette.surfaceMuted).overlay { Capsule().strokeBorder(palette.separator) }
                }
            }
            // The capsule is as slim as a filter chip, the buttons keep 44 pt.
            .padding(.vertical, 4)
        }
    }
}

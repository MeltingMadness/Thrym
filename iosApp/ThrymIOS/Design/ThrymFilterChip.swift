import SwiftUI

/// One choice of a filter row. The selected chip has the colors of the selected segment in
/// `ThrymModeSwitcher`, so the choice does not depend on the accent color alone.
struct ThrymFilterChip: View {
    let title: String
    let isSelected: Bool
    let action: () -> Void

    @Environment(\.thrymAppearance) private var appearance
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let colors = ThrymSelectionColors(appearance: appearance, colorScheme: colorScheme, palette: palette)
        Button(action: action) {
            Text(title)
                .font(.geist(.subheadline, weight: .semibold))
                .lineLimit(1)
                .foregroundStyle(isSelected ? colors.ink : palette.textPrimary)
                .padding(.horizontal, 14)
                .frame(minHeight: 36)
                .background {
                    if isSelected {
                        Capsule().fill(colors.fill)
                    } else if appearance == .liquidGlass {
                        Capsule().fill(.clear).liquidGlass(.standard, in: Capsule())
                    } else {
                        Capsule().fill(palette.surfaceMuted).overlay { Capsule().strokeBorder(palette.separator) }
                    }
                }
                // The capsule stays slim, the tap area has the full height.
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .sensoryFeedback(.selection, trigger: isSelected) { _, selected in selected }
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

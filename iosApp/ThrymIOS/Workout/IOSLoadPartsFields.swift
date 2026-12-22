import SwiftUI

/// The three weights of the load distribution side by side, in the order
/// Ladung oben · Ladung Mitte · Ladung unten, with their sum below. Replaces the single weight
/// field in the set entry of the workout, the set sheet and the history editor when an exercise
/// uses the load distribution. An empty field counts as 0.
struct IOSLoadPartsFields: View {
    enum Style {
        /// A row inside a `Form`.
        case form
        /// The Ember set entry in the workout card.
        case ember
        /// The Liquid Glass set entry in the workout card.
        case glass
    }

    @Binding var input: IOSLoadPartsInput
    let unitSystem: String
    var style: Style = .form
    /// Off where the sum already shows elsewhere; an invalid field is still named.
    var showsSum = true
    /// Each change focuses the first invalid field, else "Ladung oben".
    var focusRequest = 0
    /// Whether one of the three fields holds the focus.
    var onFocusChange: (Bool) -> Void = { _ in }

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @FocusState private var focused: IOSLoadPosition?

    var body: some View {
        VStack(alignment: style == .glass ? .center : .leading, spacing: 8) {
            // With accessibility text sizes a third of an iPhone SE no longer fits "132,28 lb":
            // the positions are stacked then, each with its label next to a wide field.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(IOSLoadPosition.allCases) { position in
                        field(position)
                    }
                }
            } else {
                HStack(alignment: .top, spacing: style == .glass ? 8 : 10) {
                    ForEach(IOSLoadPosition.allCases) { position in
                        field(position)
                    }
                }
            }
            sumLine
        }
        .onChange(of: focusRequest) { _, _ in
            focused = IOSLoadPosition.allCases.first(where: input.isInvalid) ?? .top
        }
        .onChange(of: focused != nil) { _, isFocused in onFocusChange(isFocused) }
        .toolbar {
            // The decimal pad has no return key: "Nächstes Feld" walks Ladung oben →
            // Ladung Mitte → Ladung unten, "Fertig" closes the keyboard. Only the fields that hold the focus
            // add the buttons, so several exercises on one screen do not stack them.
            ToolbarItemGroup(placement: .keyboard) {
                if let current = focused {
                    Spacer()
                    if let next = nextPosition(after: current) {
                        Button("Nächstes Feld") { focused = next }
                    }
                    Button("Fertig") { focused = nil }
                }
            }
        }
    }

    private func nextPosition(after position: IOSLoadPosition) -> IOSLoadPosition? {
        let all = IOSLoadPosition.allCases
        guard let index = all.firstIndex(of: position), all.index(after: index) < all.endIndex else { return nil }
        return all[all.index(after: index)]
    }

    private var unitLabel: String { IOSWeight.label(unitSystem) }

    private var ink: Color {
        colorScheme == .dark ? .white : Color(red: 11 / 255, green: 13 / 255, blue: 18 / 255)
    }

    @ViewBuilder
    private func field(_ position: IOSLoadPosition) -> some View {
        let stacked = dynamicTypeSize.isAccessibilitySize
        let label = Text(style == .glass ? position.label.uppercased() : position.label)
            .font(.geist(.caption, weight: style == .glass ? .bold : .regular))
            .tracking(style == .glass ? 0.6 : 0)
            .thrymSecondaryText()
            .lineLimit(stacked ? 2 : 1)
            .minimumScaleFactor(0.75)
            .accessibilityHidden(true)
        if stacked {
            HStack(spacing: 10) {
                label.frame(maxWidth: .infinity, alignment: .leading)
                entry(position).frame(maxWidth: .infinity)
            }
        } else {
            VStack(alignment: style == .glass ? .center : .leading, spacing: 5) {
                label
                entry(position)
            }
            .frame(maxWidth: .infinity)
        }
    }

    /// The number with its unit ("kg"/"lb") in one framed field, like the unit inside each field
    /// on Android, so nobody wonders in which unit they type.
    @ViewBuilder
    private func entry(_ position: IOSLoadPosition) -> some View {
        let invalid = input.isInvalid(position)
        let text = Binding(get: { input[position] }, set: { input[position] = $0 })
        switch style {
        case .glass:
            // The large number keeps the full width; the unit sits small below it, so "102,5"
            // still fits a third of the card.
            VStack(spacing: 0) {
                TextField("0", text: text)
                    .keyboardType(.decimalPad)
                    .textContentType(.none)
                    .font(.geist(size: 28, weight: .bold))
                    .monospacedDigit()
                    .multilineTextAlignment(.center)
                    .focused($focused, equals: position)
                    .accessibilityLabel(Text(verbatim: "\(position.label), \(unitLabel)"))
                Text(verbatim: unitLabel)
                    .font(.geist(.caption2, weight: .semibold))
                    .thrymSecondaryText()
                    .accessibilityHidden(true)
            }
            .padding(.vertical, 6)
            .padding(.horizontal, 6)
            .contentShape(Rectangle())
            .onTapGesture { focused = position }
            .background(ink.opacity(0.07), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: 18, style: .continuous)
                    .strokeBorder(invalid ? Color.red : ink.opacity(0.10), lineWidth: invalid ? 2 : 1)
            }
        case .ember, .form:
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                TextField("0", text: text)
                    .keyboardType(.decimalPad)
                    .textContentType(.none)
                    .font(style == .ember ? .geist(.title3).monospacedDigit() : .geist(.body).monospacedDigit())
                    .multilineTextAlignment(.trailing)
                    .focused($focused, equals: position)
                    .accessibilityLabel(Text(verbatim: "\(position.label), \(unitLabel)"))
                Text(verbatim: unitLabel)
                    .font(.geist(.caption2))
                    .thrymSecondaryText()
                    .fixedSize()
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, 8)
            .frame(minHeight: 44)
            .background(Color(uiColor: .systemBackground), in: RoundedRectangle(cornerRadius: 6))
            .overlay {
                RoundedRectangle(cornerRadius: 6)
                    .strokeBorder(invalid ? Color.red : Color(uiColor: .separator), lineWidth: invalid ? 2 : 0.5)
            }
            .contentShape(Rectangle())
            .onTapGesture { focused = position }
        }
    }

    @ViewBuilder
    private var sumLine: some View {
        if let parts = input.kilograms(unitSystem: unitSystem) {
            if showsSum {
                Text(IOSLoadDistribution.totalText(parts.totalKg, unitSystem: unitSystem))
                    .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                    .thrymSecondaryText()
            }
        } else {
            Text("Bitte gib ein gültiges Gewicht ein.")
                .font(.geist(.caption))
                .foregroundStyle(.red)
        }
    }
}

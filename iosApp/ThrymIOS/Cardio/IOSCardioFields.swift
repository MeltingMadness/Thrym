import Shared
import SwiftUI

/// The texts of a cardio entry, see `CardioDraft` in `:shared`.
struct IOSCardioDraft: Equatable {
    var isInterval = false
    var time = ""
    var distance = ""
    var rounds = ""
    var work = ""
    var rest = ""

    init() {}

    init(_ draft: CardioDraft) {
        isInterval = draft.isInterval
        time = draft.time
        distance = draft.distance
        rounds = draft.rounds
        work = draft.work
        rest = draft.rest
    }

    /// The texts of a recorded block or of a plan target, for editing it.
    init(block: ILCardioBlock, format: IOSCardioFormat) {
        self.init(CardioInput.shared.draftOf(
            block: block.shared,
            profile: format.profile,
            unitSystem: format.unitSystem,
            decimalSeparator: Locale.current.decimalSeparator ?? "."
        ))
    }

    var shared: CardioDraft {
        CardioDraft(isInterval: isInterval, time: time, distance: distance, rounds: rounds, work: work, rest: rest)
    }

    /// Nothing typed in the chosen mode; the distance belongs to both.
    var isModeEmpty: Bool { isInterval ? (rounds + work + rest).isEmpty : time.isEmpty }

    /// The block to save. `stored` is the block being edited: what was not touched keeps its exact
    /// value.
    func read(format: IOSCardioFormat, stored: ILCardioBlock? = nil) -> Result<ILCardioBlock, IOSCardioProblem> {
        let reading = CardioInput.shared.read(
            draft: shared, profile: format.profile, unitSystem: format.unitSystem, stored: stored?.shared
        )
        if let block = reading.block { return .success(ILCardioBlock(block)) }
        let field = reading.field ?? .time
        return .failure(IOSCardioProblem(
            field: field,
            message: IOSCardioProblem.message(field: field, isMissing: reading.problem == .missing, format: format)
        ))
    }
}

/// What is wrong with an entry, and in which field.
struct IOSCardioProblem: Error, Equatable {
    let field: CardioField
    let message: String

    static func message(field: CardioField, isMissing: Bool, format: IOSCardioFormat) -> String {
        switch field {
        case .distance:
            let most = format.distance(CardioBlock.companion.MAX_DISTANCE_METERS).text
            return String(localized: "Gib eine Strecke über 0 ein, höchstens \(most).")
        case .rounds:
            return isMissing
                ? String(localized: "Gib die Anzahl der Runden ein.")
                : String(localized: "Gib 1 bis \(Int(CardioBlock.companion.MAX_ROUNDS)) Runden ein.")
        case .work where isMissing:
            return String(localized: "Gib ein, wie lange die Belastung dauert.")
        case .rest where isMissing:
            return String(localized: "Gib die Pause ein. 0 heißt ohne Pause.")
        case .work, .rest:
            return String(localized: "Diese Zeit passt nicht. Schreib zum Beispiel 30 für 30 Sekunden oder 1:30.")
        default:
            return isMissing
                ? String(localized: "Gib eine Zeit oder eine Strecke ein.")
                : String(localized: "Diese Zeit passt nicht. Schreib zum Beispiel 30 oder 12:30, höchstens 24 Stunden.")
        }
    }
}

/// The grey distance in an empty field. It is only shown, never logged.
struct IOSCardioDistanceHint: Equatable {
    let meters: Double
    /// From the plan target instead of last time.
    var isTarget = false
}

/// Time and distance, or rounds, work and rest. Below each time stands how the app reads it, so
/// "30" cannot be mistaken.
struct IOSCardioFields: View {
    @Binding var draft: IOSCardioDraft
    let format: IOSCardioFormat
    var distanceHint: IOSCardioDistanceHint?
    let focus: FocusState<CardioField?>.Binding
    @Binding var problem: IOSCardioProblem?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            modePicker
            if draft.isInterval { intervalFields } else { steadyFields }
            if let problem {
                Label(problem.message, systemImage: "exclamationmark.triangle.fill")
                    .font(.geist(.footnote))
                    .foregroundStyle(.red)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: UITextField.textDidBeginEditingNotification)) { note in
            if let field = note.object as? UITextField { selectText(of: field) }
        }
        .onChange(of: draft) { _, _ in problem = nil }
        .onChange(of: problem) { _, problem in
            if let problem { AccessibilityNotification.Announcement(problem.message).post() }
        }
    }

    /// The first digit replaces a value that is already there. The tap places the cursor after the
    /// field reports its start, hence the detour. Fields of other cards keep their cursor.
    private func selectText(of field: UITextField) {
        DispatchQueue.main.async {
            guard focus.wrappedValue != nil, field.isFirstResponder else { return }
            field.selectedTextRange = field.textRange(from: field.beginningOfDocument, to: field.endOfDocument)
        }
    }

    /// What the numbers mean; for the place below the fields.
    static func hint(isInterval: Bool) -> String {
        [
            isInterval
                ? String(localized: "30 heißt 30 Sekunden, 1:30 heißt 1 Minute und 30 Sekunden.")
                : String(localized: "30 heißt 30 Minuten, 12:30 heißt 12 Minuten und 30 Sekunden."),
            String(localized: "Statt des Doppelpunkts geht auch Komma oder Punkt."),
        ].joined(separator: IOSPlannedSetsText.usesCJKPunctuation ? "" : " ")
    }

    @ViewBuilder
    private var modePicker: some View {
        let picker = Picker("Art der Eingabe", selection: $draft.isInterval) {
            Text("Durchgehend").tag(false)
            Text("Intervalle").tag(true)
        }
        if dynamicTypeSize.isAccessibilitySize {
            picker.pickerStyle(.menu).labelsHidden().frame(minHeight: 44).padding(.leading, -12)
        } else {
            picker.pickerStyle(.segmented)
        }
    }

    private var steadyFields: some View {
        sideBySide {
            field(
                .time, label: String(localized: "Zeit"), spokenLabel: String(localized: "Zeit in Minuten"), text: $draft.time, keyboard: .decimalPad,
                note: spokenTime(draft.time, plainNumber: .minutes)
            )
            distanceField(String(localized: "Strecke (\(format.distanceUnitLabel)), optional"))
        }
    }

    @ViewBuilder
    private var intervalFields: some View {
        sideBySide {
            field(.rounds, label: String(localized: "Runden"), text: $draft.rounds, keyboard: .numberPad)
            field(
                .work, label: String(localized: "Belastung"), spokenLabel: String(localized: "Belastung in Sekunden"),
                text: $draft.work, keyboard: .decimalPad,
                note: spokenTime(draft.work, plainNumber: .seconds)
            )
            field(
                .rest, label: String(localized: "Pause"), spokenLabel: String(localized: "Pause in Sekunden"),
                text: $draft.rest, keyboard: .decimalPad,
                note: spokenTime(draft.rest, plainNumber: .seconds)
            )
        }
        distanceField(String(localized: "Gesamtstrecke (\(format.distanceUnitLabel)), optional"))
        if case .success(let block) = draft.read(format: format),
           let seconds = CardioFigures.shared.seconds(block: block.shared)?.intValue {
            Text("Gesamtzeit \(IOSCardioFormat.clock(seconds))")
                .font(.geist(.subheadline, weight: .semibold).monospacedDigit())
                .accessibilityLabel("Gesamtzeit \(IOSCardioFormat.spokenTime(seconds))")
        }
    }

    private func distanceField(_ label: String) -> some View {
        field(
            .distance, label: label, text: $draft.distance,
            keyboard: format.distanceUnit == .meters ? .numberPad : .decimalPad,
            prompt: distanceHint.map {
                CardioDistance.shared.inputText(
                    meters: $0.meters, unit: format.distanceUnit, decimalSeparator: Locale.current.decimalSeparator ?? "."
                )
            },
            accessibilityHint: distanceHint.map { $0.spoken(format: format) }
        )
    }

    private func sideBySide(@ViewBuilder _ content: () -> some View) -> some View {
        let layout = dynamicTypeSize >= .xxxLarge
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12))
            : AnyLayout(HStackLayout(alignment: .cardioField, spacing: 12))
        return layout { content() }
    }

    private func spokenTime(_ text: String, plainNumber: CardioPlainNumber) -> String? {
        guard !text.isEmpty, let seconds = CardioTime.shared.parse(text: text, plainNumber: plainNumber) else { return nil }
        return IOSCardioFormat.spokenTime(seconds.intValue)
    }

    private func field(
        _ field: CardioField,
        label: String,
        spokenLabel: String? = nil,
        text: Binding<String>,
        keyboard: UIKeyboardType,
        prompt: String? = nil,
        note: String? = nil,
        accessibilityHint: String? = nil
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.geist(.caption))
                .thrymSecondaryText()
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityHidden(true)
            // The system grey of a prompt is too faint for a value that is meant to be read.
            TextField(label, text: text, prompt: Text(verbatim: prompt ?? "–")
                .foregroundStyle(theme.palette(for: colorScheme).textSecondary))
                .keyboardType(keyboard)
                .textContentType(.none)
                .textFieldStyle(.roundedBorder)
                .font(.geist(.title3).monospacedDigit())
                .frame(minHeight: 44)
                .focused(focus, equals: field)
                .alignmentGuide(.cardioField) { $0[VerticalAlignment.center] }
                .accessibilityLabel(spokenLabel ?? label)
                .accessibilityValue(note ?? text.wrappedValue)
                .accessibilityHint(accessibilityHint ?? "")
                .accessibilityIdentifier("cardio-\(field.name.lowercased())")
            if let note {
                Text(note)
                    .font(.geist(.caption))
                    .thrymSecondaryText()
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityHidden(true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension IOSCardioDistanceHint {
    func spoken(format: IOSCardioFormat) -> String {
        let distance = format.distance(meters).spoken
        return isTarget ? String(localized: "Ziel \(distance)") : String(localized: "Letztes Mal \(distance)")
    }
}

/// Lines up the fields of a row although their labels need a different number of lines.
private extension VerticalAlignment {
    enum CardioField: AlignmentID {
        static func defaultValue(in context: ViewDimensions) -> CGFloat { context[VerticalAlignment.center] }
    }

    static let cardioField = VerticalAlignment(CardioField.self)
}

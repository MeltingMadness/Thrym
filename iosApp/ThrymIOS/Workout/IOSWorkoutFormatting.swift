import Foundation
import Shared

enum IOSWorkoutSetType: String, CaseIterable, Identifiable {
    case normal = "NORMAL"
    case warmup = "WARMUP"
    case dropSet = "DROP_SET"
    case failure = "FAILURE"
    case backoff = "BACKOFF"

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .normal: return String(localized: "Arbeitsset")
        case .warmup: return String(localized: "Warmup")
        case .dropSet: return String(localized: "Drop-Set")
        case .failure: return String(localized: "Versagen")
        case .backoff: return String(localized: "Backoff-Satz")
        }
    }

    var shortName: String {
        switch self {
        case .normal: return String(localized: "Arbeit")
        case .warmup: return String(localized: "Warmup")
        case .dropSet: return String(localized: "Drop")
        case .failure: return String(localized: "Versagen")
        case .backoff: return String(localized: "Backoff")
        }
    }
}

func resolvedIOSWorkoutSetType(_ set: ILWorkoutSet) -> IOSWorkoutSetType {
    if let raw = set.setType, let value = IOSWorkoutSetType(rawValue: raw) {
        return value
    }
    return set.isWarmup == true ? .warmup : .normal
}

/// Number for display in the current locale, grouped ("1,250.5" / "1.250,5").
/// Text fields use `IOSNumber.format` instead, which never groups, so the parser
/// reads the value back unchanged.
func iosWorkoutDecimal(_ value: Double, fractionDigits: Int = 2) -> String {
    let formatter = NumberFormatter()
    formatter.locale = .current
    formatter.numberStyle = .decimal
    formatter.minimumFractionDigits = 0
    formatter.maximumFractionDigits = fractionDigits
    return formatter.string(from: NSNumber(value: value)) ?? "0"
}

func iosWorkoutParseDecimal(_ text: String) -> Double? {
    let normalized = text
        .trimmingCharacters(in: .whitespacesAndNewlines)
        .replacingOccurrences(of: ",", with: ".")
    guard !normalized.isEmpty else { return nil }
    return Double(normalized)
}

func iosWorkoutFormatDuration(_ seconds: Int) -> String {
    let safeSeconds = max(0, seconds)
    return String(format: "%02d:%02d", safeSeconds / 60, safeSeconds % 60)
}

/// Workout clock: "mm:ss", from one hour on "h:mm:ss". The Liquid Glass head and
/// the floating time bubble show the same value.
func iosWorkoutElapsedClock(_ seconds: Int) -> String {
    let elapsed = max(0, seconds)
    let hours = elapsed / 3600
    let minutes = (elapsed % 3600) / 60
    let rest = elapsed % 60
    return hours > 0
        ? String(format: "%d:%02d:%02d", hours, minutes, rest)
        : String(format: "%02d:%02d", minutes, rest)
}

func iosWorkoutDisplayWeight(
    kilograms: Double,
    unitSystem: String
) -> String {
    let value = unitSystem.uppercased() == "IMPERIAL" ? kilograms * 2.2046226218 : kilograms
    let unit = unitSystem.uppercased() == "IMPERIAL" ? String(localized: "lb") : String(localized: "kg")
    return "\(iosWorkoutDecimal(value)) \(unit)"
}

extension ILExercise {
    /// Bodyweight and assisted exercises store the difference to the body as the set weight:
    /// 0 kg is a plain bodyweight set, 10 kg is bodyweight plus 10 kg, -20 kg is 20 kg of
    /// support. Same rule as Android's `tracksAddedLoad`, see the shared `SetLoad`.
    var tracksAddedLoad: Bool { SetLoad.shared.isRelativeToBody(category: category) }

    /// Done with the support of a band or a machine (category `ASSISTIERT`).
    var isAssisted: Bool { SetLoad.shared.isAssisted(category: category) }

    /// Switch "Lastverteilung"; support has no distribution.
    var usesLoadDistribution: Bool { loadDistribution && !isAssisted }
}

extension ILWorkoutSet {
    /// Weight × reps; a set with support adds 0 kg (`SetLoad.volumeKg`).
    var volumeKg: Double { SetLoad.shared.volumeKg(weightKg: weightKg, reps: Int32(clamping: max(0, reps))) }
}

extension Sequence where Element == ILWorkoutSet {
    /// The volume of a workout: warm-ups stay out, as in the history and the statistics.
    var workVolumeKg: Double { filter(\.iosCountsAsWorkSet).reduce(0) { $0 + $1.volumeKg } }
}

extension ILWorkoutSession {
    /// Tells this workout apart from every other one in what is remembered about it on screen. The
    /// store gives a free id again after a deletion, a reset or an import, so the id alone is not enough.
    var instanceKey: String { "\(id)-\(startTime)" }
}

/// A weight field that holds either a load or, in an assisted exercise, the support. The user
/// never types a sign: the field shows `SetLoad.enteredKg`, and `assistance` is decided once from
/// the category and the prefilled weight, so it does not change while typing.
struct IOSWeightEntry: Equatable {
    let assistance: Bool
    /// The stored weight the field was prefilled with.
    private let prefilledKg: Double?

    init(assistance: Bool) {
        self.assistance = assistance
        prefilledKg = nil
    }

    init(category: String, prefilledKg: Double) {
        assistance = SetLoad.shared.entersAssistance(category: category, weightKg: prefilledKg)
        self.prefilledKg = prefilledKg
    }

    /// Text of the field for a stored weight, in the user's unit and without a sign.
    static func text(kilograms: Double, unitSystem: String) -> String {
        IOSNumber.format(IOSWeight.display(kg: SetLoad.shared.enteredKg(weightKg: kilograms), unit: unitSystem))
    }

    /// The weight to store for the text of the field; nil for invalid input. A field that still
    /// shows the prefilled weight keeps it exactly: rounded for display, 100 kg shown as 220.46 lb
    /// would come back as 99.999 kg.
    func kilograms(text: String, unitSystem: String) -> Double? {
        if let prefilledKg, text == Self.text(kilograms: prefilledKg, unitSystem: unitSystem),
           SetLoad.shared.isValidWeightKg(weightKg: prefilledKg) {
            return prefilledKg
        }
        return kilograms(entered: IOSNumber.parse(text), unitSystem: unitSystem)
    }

    /// The weight to store for the number in the field; nil when it is negative or out of range.
    func kilograms(entered: Double?, unitSystem: String) -> Double? {
        guard let entered, entered.isFinite, entered >= 0 else { return nil }
        // "-0" would pass as 0 and keep its sign.
        let load = entered == 0 ? 0 : IOSWeight.kilograms(value: entered, unit: unitSystem)
        let signed = SetLoad.shared.signedWeightKg(enteredKg: load, assistance: assistance)
        return SetLoad.shared.isValidWeightKg(weightKg: signed) ? signed : nil
    }

    /// Long label: "Unterstützung", "Zusatzgewicht" or "Gewicht".
    func label(addedLoad: Bool) -> String {
        if assistance { return String(localized: "Unterstützung") }
        return addedLoad ? String(localized: "Zusatzgewicht") : String(localized: "Gewicht")
    }

    /// Short label with the unit: "Unterstützung (kg)", "Zusatz (kg)" or "Gewicht (kg)".
    func shortLabel(addedLoad: Bool, unitSystem: String) -> String {
        let unit = IOSWeight.label(unitSystem)
        if assistance { return String(localized: "Unterstützung (\(unit))") }
        return addedLoad ? String(localized: "Zusatz (\(unit))") : String(localized: "Gewicht (\(unit))")
    }
}

/// A weight where the plain number is enough, e.g. a target or a statistics value, written by
/// `format`; support reads "Körpergewicht − 20 kg".
func iosPlainLoadText(_ kilograms: Double, format: (Double) -> String) -> String {
    kilograms < 0 ? String(localized: "Körpergewicht − \(format(-kilograms))") : format(kilograms)
}

/// Like `iosPlainLoadText` for tight places: "−20 kg" with a real minus sign (U+2212).
func iosCompactLoadText(_ kilograms: Double, format: (Double) -> String) -> String {
    kilograms < 0 ? "\u{2212}\(format(-kilograms))" : format(kilograms)
}

/// Load of a set or target: "82,5 kg"; 0 kg reads as bodyweight and support as
/// "Körpergewicht − 20 kg". With `addedLoad` (a bodyweight exercise) any other weight reads
/// "Körpergewicht + 10 kg", like on Android.
func iosSetLoadText(weightKg: Double, unitSystem: String, addedLoad: Bool = false) -> String {
    if weightKg == 0 { return String(localized: "Körpergewicht") }
    if weightKg < 0 {
        return iosPlainLoadText(weightKg) { iosWorkoutDisplayWeight(kilograms: $0, unitSystem: unitSystem) }
    }
    let weight = iosWorkoutDisplayWeight(kilograms: weightKg, unitSystem: unitSystem)
    return addedLoad ? String(localized: "Körpergewicht + \(weight)") : weight
}

/// Logged set as "82,5 kg × 8 Wdh"; 0 kg reads as bodyweight, like on Android.
func iosSetValueText(weightKg: Double, reps: Int, unitSystem: String, addedLoad: Bool = false) -> String {
    let weight = iosSetLoadText(weightKg: weightKg, unitSystem: unitSystem, addedLoad: addedLoad)
    return String(localized: "\(weight) × \(reps) Wdh")
}

func iosWorkoutInputWeightToKg(
    _ value: Double,
    unitSystem: String
) -> Double {
    unitSystem.uppercased() == "IMPERIAL" ? value / 2.2046226218 : value
}

func iosWorkoutFormatIntensity(
    storedRPE: Double?,
    intensitySystem: String
) -> String? {
    guard let storedRPE, intensitySystem.uppercased() != "OFF" else { return nil }
    let value = intensitySystem.uppercased() == "RIR" ? 10 - storedRPE : storedRPE
    // Also the prefill of the intensity field, so it uses the input format.
    return IOSNumber.format(value, fractionDigits: 1)
}

func iosWorkoutStoredRPE(
    inputValue: Double,
    intensitySystem: String
) -> Double {
    intensitySystem.uppercased() == "RIR" ? 10 - inputValue : inputValue
}

/// Returns the intensity scale that is actually editable for one workout row.
///
/// The global preference can disable intensity input for free/manual rows. An RPE/RIR plan is
/// different: its progression contract needs an RPE value even when the global preference is
/// OFF, so the row falls back to the canonical RPE scale just like Android.
func iosWorkoutEffectiveIntensitySystem(
    configuredSystem: String,
    planTarget: ILWorkoutPlanTarget?
) -> String {
    let configured = configuredSystem.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    guard configured == "OFF",
          planTarget?.progression.scheme.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() == "RPE_RIR"
    else {
        return configured
    }
    return "RPE"
}

enum IOSWorkoutIntensityInputError: Error, Equatable {
    case invalidRPE
    case invalidRIR

    var message: String {
        switch self {
        case .invalidRPE: return String(localized: "RPE muss zwischen 1 und 10 liegen.")
        case .invalidRIR: return String(localized: "RIR muss zwischen 0 und 9 liegen.")
        }
    }
}

/// Converts the visible editor value to canonical RPE while preserving a value from a hidden
/// OFF field. A blank visible value remains an intentional clear and therefore returns `nil`.
/// What the ends of the intensity scale mean; the numbers are the ones the field accepts.
func iosWorkoutIntensityHint(_ intensitySystem: String) -> String {
    intensitySystem == "RIR"
        ? String(localized: "0 bedeutet bis zum Versagen; 9 bedeutet sehr leicht.")
        : String(localized: "RPE 10 entspricht maximaler Anstrengung.")
}

func iosWorkoutStoredIntensityForSave(
    existingRPE: Double?,
    inputText: String,
    configuredSystem: String,
    planTarget: ILWorkoutPlanTarget?
) throws -> Double? {
    let effectiveSystem = iosWorkoutEffectiveIntensitySystem(
        configuredSystem: configuredSystem,
        planTarget: planTarget
    )
    if effectiveSystem == "OFF" {
        return existingRPE
    }

    let trimmed = inputText.trimmingCharacters(in: .whitespacesAndNewlines)
    if trimmed.isEmpty {
        return nil
    }
    guard let value = iosWorkoutParseDecimal(trimmed), value.isFinite else {
        throw effectiveSystem == "RIR"
            ? IOSWorkoutIntensityInputError.invalidRIR
            : IOSWorkoutIntensityInputError.invalidRPE
    }

    let lowerBound = effectiveSystem == "RIR" ? 0.0 : 1.0
    let upperBound = effectiveSystem == "RIR" ? 9.0 : 10.0
    guard value >= lowerBound, value <= upperBound else {
        throw effectiveSystem == "RIR"
            ? IOSWorkoutIntensityInputError.invalidRIR
            : IOSWorkoutIntensityInputError.invalidRPE
    }
    return iosWorkoutStoredRPE(inputValue: value, intensitySystem: effectiveSystem)
}

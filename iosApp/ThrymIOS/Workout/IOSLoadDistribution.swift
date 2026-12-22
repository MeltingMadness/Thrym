import Foundation
import Shared

// iOS side of the load distribution ("Lastverteilung"). The rules (sum, prefill, history edit)
// live in the shared `LoadDistribution`; this file formats and parses for SwiftUI.
// Order everywhere: Ladung oben · Ladung Mitte · Ladung unten (top · mid · bottom).

/// The three weights of a set in kg.
struct ILLoadParts: Equatable {
    var topKg: Double
    var midKg: Double
    var bottomKg: Double

    static let zero = ILLoadParts(topKg: 0, midKg: 0, bottomKg: 0)

    /// Sum, rounded like the shared `LoadDistribution.sum` so 0.1 + 0.2 does not leave noise.
    var totalKg: Double {
        ((topKg + midKg + bottomKg) * 1_000_000).rounded() / 1_000_000
    }

    var isValid: Bool {
        [topKg, midKg, bottomKg].allSatisfy { $0.isFinite && $0 >= 0 }
    }

    subscript(position: IOSLoadPosition) -> Double {
        get {
            switch position {
            case .top: return topKg
            case .mid: return midKg
            case .bottom: return bottomKg
            }
        }
        set {
            switch position {
            case .top: topKg = newValue
            case .mid: midKg = newValue
            case .bottom: bottomKg = newValue
            }
        }
    }

    init(topKg: Double, midKg: Double, bottomKg: Double) {
        self.topKg = topKg
        self.midKg = midKg
        self.bottomKg = bottomKg
    }

    init(_ shared: LoadParts) {
        self.init(topKg: shared.topKg, midKg: shared.midKg, bottomKg: shared.bottomKg)
    }

    var shared: LoadParts {
        LoadParts(topKg: topKg, midKg: midKg, bottomKg: bottomKg)
    }
}

enum IOSLoadPosition: CaseIterable, Identifiable {
    case top, mid, bottom

    var id: Self { self }

    /// Label of the input field and of the spoken position.
    var label: String {
        switch self {
        case .top: return String(localized: "Ladung oben")
        case .mid: return String(localized: "Ladung Mitte")
        case .bottom: return String(localized: "Ladung unten")
        }
    }
}

extension ILWorkoutSet {
    /// The stored distribution, or nil when the set has a total only. A missing part counts
    /// as 0, like the shared `LoadDistribution.partsOrNull`.
    var loadParts: ILLoadParts? {
        guard loadTopKg != nil || loadMidKg != nil || loadBottomKg != nil else { return nil }
        return ILLoadParts(
            topKg: loadTopKg ?? 0,
            midKg: loadMidKg ?? 0,
            bottomKg: loadBottomKg ?? 0
        )
    }

    /// This set with `parts` and their sum as `weightKg`; nil clears the distribution and
    /// keeps `weightKg`. The store rejects parts that do not add up to `weightKg`.
    func withLoadParts(_ parts: ILLoadParts?) -> ILWorkoutSet {
        var copy = self
        copy.loadTopKg = parts?.topKg
        copy.loadMidKg = parts?.midKg
        copy.loadBottomKg = parts?.bottomKg
        if let parts { copy.weightKg = parts.totalKg }
        return copy
    }
}

enum IOSLoadDistribution {
    static let separator = " · "

    /// Visible text: "50 kg (20 · 20 · 10)", in the user's unit and locale.
    static func display(_ parts: ILLoadParts, unitSystem: String) -> String {
        let total = iosWorkoutDisplayWeight(kilograms: parts.totalKg, unitSystem: unitSystem)
        return "\(total) (\(compactParts(parts, unitSystem: unitSystem)))"
    }

    /// The three parts without unit: "20 · 20 · 10".
    static func compactParts(_ parts: ILLoadParts, unitSystem: String) -> String {
        IOSLoadPosition.allCases
            .map { iosWorkoutDecimal(IOSWeight.display(kg: parts[$0], unit: unitSystem)) }
            .joined(separator: separator)
    }

    /// Spoken text: "50 kg: top load 20 kg, middle load 20 kg, bottom load 10 kg". `totalText`
    /// replaces the spoken total, e.g. "Körpergewicht + 50 kg" on a bodyweight exercise.
    static func accessibilityText(_ parts: ILLoadParts, unitSystem: String, totalText: String? = nil) -> String {
        let total = totalText ?? iosWorkoutDisplayWeight(kilograms: parts.totalKg, unitSystem: unitSystem)
        let top = iosWorkoutDisplayWeight(kilograms: parts.topKg, unitSystem: unitSystem)
        let mid = iosWorkoutDisplayWeight(kilograms: parts.midKg, unitSystem: unitSystem)
        let bottom = iosWorkoutDisplayWeight(kilograms: parts.bottomKg, unitSystem: unitSystem)
        return String(localized: "\(total): Ladung oben \(top), Ladung Mitte \(mid), Ladung unten \(bottom)")
    }

    /// "Total 50 kg" under the three inputs.
    static func totalText(_ totalKg: Double, unitSystem: String) -> String {
        String(localized: "Summe \(iosWorkoutDisplayWeight(kilograms: totalKg, unitSystem: unitSystem))")
    }

    /// Visible load of a logged set: the distribution when stored (also after the exercise's
    /// switch was turned off), otherwise nil so the caller shows its usual weight text.
    static func display(of set: ILWorkoutSet, unitSystem: String) -> String? {
        set.loadParts.map { display($0, unitSystem: unitSystem) }
    }

    /// Prefill of the three inputs by the shared rule: the same work set of the previous
    /// workout, else its last work set, else the last work set of this workout; a model set
    /// without distribution puts its total into "Ladung Mitte". `fallbackTotalKg` (what the single
    /// weight field would show, e.g. the plan target) goes into "Ladung Mitte" without a model set.
    /// A warm-up or backoff slot (`slotKind`) starts from its own kind or its own weight, and with
    /// percentages in the plan (`usesPercent`) every set starts from `fallbackTotalKg`.
    static func prefill(
        currentSets: [ILWorkoutSet],
        previousSets: [ILWorkoutSet],
        fallbackTotalKg: Double,
        slotKind: String = "NORMAL",
        usesPercent: Bool = false
    ) -> ILLoadParts {
        ILLoadParts(prefillWithSource(
            currentSets: currentSets, previousSets: previousSets, fallbackTotalKg: fallbackTotalKg,
            slotKind: slotKind, usesPercent: usesPercent
        ).parts)
    }

    /// `prefill` with where the weights come from.
    static func prefillWithSource(
        currentSets: [ILWorkoutSet],
        previousSets: [ILWorkoutSet],
        fallbackTotalKg: Double,
        slotKind: String,
        usesPercent: Bool
    ) -> LoadPrefill {
        LoadDistribution.shared.prefill(
            currentSets: samples(currentSets),
            previousSets: samples(previousSets),
            fallbackTotalKg: fallbackTotalKg,
            slotKind: slotKind,
            usesPercent: usesPercent
        )
    }

    /// Sets with support (a negative weight) have nothing to spread over the positions.
    private static func samples(_ sets: [ILWorkoutSet]) -> [LoadSample] {
        sets
            .filter { $0.weightKg >= 0 }
            .sorted { ($0.setNumber, $0.completedAt, $0.id) < ($1.setNumber, $1.completedAt, $1.id) }
            .map { set in
                LoadSample(setType: set.resolvedSetType, weightKg: set.weightKg, parts: set.loadParts?.shared)
            }
    }
}

/// The three text fields while the load distribution is on, as typed, in the user's unit.
/// An empty field counts as 0; a field that is not a number >= 0 makes the input invalid.
struct IOSLoadPartsInput: Equatable {
    var top = ""
    var mid = ""
    var bottom = ""

    subscript(position: IOSLoadPosition) -> String {
        get {
            switch position {
            case .top: return top
            case .mid: return mid
            case .bottom: return bottom
            }
        }
        set {
            switch position {
            case .top: top = newValue
            case .mid: mid = newValue
            case .bottom: bottom = newValue
            }
        }
    }

    init(top: String = "", mid: String = "", bottom: String = "") {
        self.top = top
        self.mid = mid
        self.bottom = bottom
    }

    /// Prefilled fields for `parts` (kg) in the user's unit. A position without load stays
    /// empty (the field shows a "0" placeholder), so nobody has to delete a 0 before typing.
    init(parts: ILLoadParts, unitSystem: String) {
        func text(_ kg: Double) -> String { kg == 0 ? "" : IOSNumber.format(IOSWeight.display(kg: kg, unit: unitSystem)) }
        self.init(top: text(parts.topKg), mid: text(parts.midKg), bottom: text(parts.bottomKg))
    }

    /// Every field is empty or a number >= 0.
    var isValid: Bool { IOSLoadPosition.allCases.allSatisfy { !isInvalid($0) } }

    func isInvalid(_ position: IOSLoadPosition) -> Bool {
        Self.parse(self[position]) == nil
    }

    /// The parts in kg (each value converted from the user's unit); nil while a field is invalid.
    func kilograms(unitSystem: String) -> ILLoadParts? {
        var parts = ILLoadParts.zero
        for position in IOSLoadPosition.allCases {
            guard let value = Self.parse(self[position]) else { return nil }
            parts[position] = IOSWeight.kilograms(value: value, unit: unitSystem)
        }
        return parts
    }

    /// Like `kilograms(unitSystem:)`, but a field still showing its prefilled text keeps the
    /// exact stored value: 20 kg shown as "44,09" lb must not come back as 19,9989 kg when
    /// only the reps of a set were corrected.
    func kilograms(unitSystem: String, unchangedFrom initial: IOSLoadPartsInput, original: ILLoadParts) -> ILLoadParts? {
        guard var parts = kilograms(unitSystem: unitSystem) else { return nil }
        for position in IOSLoadPosition.allCases where self[position] == initial[position] {
            parts[position] = original[position]
        }
        return parts
    }

    private static func parse(_ text: String) -> Double? {
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return 0 }
        guard let value = IOSNumber.parse(text), value >= 0 else { return nil }
        return value
    }
}

/// Load of a logged set: "50 kg (20 · 20 · 10)" when it stores a distribution (also after the
/// exercise's switch was turned off), else the usual `iosSetLoadText`. A distribution of 0 kg
/// in total says nothing and is left out.
func iosSetLoadText(set: ILWorkoutSet, unitSystem: String, addedLoad: Bool = false) -> String {
    let load = iosSetLoadText(weightKg: set.weightKg, unitSystem: unitSystem, addedLoad: addedLoad)
    guard let parts = set.loadParts, parts.totalKg > 0 else { return load }
    return "\(load) (\(IOSLoadDistribution.compactParts(parts, unitSystem: unitSystem)))"
}

/// Logged set as "50 kg (20 · 20 · 10) × 10 Wdh", see `iosSetLoadText(set:)`.
func iosSetValueText(set: ILWorkoutSet, unitSystem: String, addedLoad: Bool = false) -> String {
    let weight = iosSetLoadText(set: set, unitSystem: unitSystem, addedLoad: addedLoad)
    return String(localized: "\(weight) × \(set.reps) Wdh")
}

/// Spoken load of a logged set: the three positions written out
/// ("50 kg: Ladung oben 20 kg, Ladung Mitte 20 kg, Ladung unten 10 kg"), else the usual load
/// text.
func iosSetLoadAccessibilityText(set: ILWorkoutSet, unitSystem: String, addedLoad: Bool = false) -> String {
    guard let parts = set.loadParts, parts.totalKg > 0 else {
        return iosSetLoadText(weightKg: set.weightKg, unitSystem: unitSystem, addedLoad: addedLoad)
    }
    return IOSLoadDistribution.accessibilityText(
        parts,
        unitSystem: unitSystem,
        totalText: iosSetLoadText(weightKg: set.weightKg, unitSystem: unitSystem, addedLoad: addedLoad)
    )
}

/// Spoken value of a logged set: "10 Wiederholungen, 50 kg: Ladung oben 20 kg, Ladung Mitte
/// 20 kg, Ladung unten 10 kg"; for VoiceOver in place of the compact "(20 · 20 · 10)".
func iosSetValueAccessibilityText(set: ILWorkoutSet, unitSystem: String, addedLoad: Bool = false) -> String {
    String(localized: "\(set.reps) Wiederholungen, \(iosSetLoadAccessibilityText(set: set, unitSystem: unitSystem, addedLoad: addedLoad))")
}

import Foundation
import Shared

/// The one place the iOS app learns which muscle groups exist, which it offers and how it names
/// them. Order and selection come from `:shared` (`MuscleGroupOrder`), as on Android; only the
/// display names live here, because they come from the string catalog.
enum ILMuscleGroups {
    /// Every stored group in display order, including the legacy "BEINE".
    static let displayOrder: [String] = MuscleGroupOrder.shared.DISPLAY_CODES

    /// Groups offered for a new choice: editor, filters, check-in. "BEINE" is not among them
    /// since the legs are split into "QUADRIZEPS" and "BEINBIZEPS".
    static let selectable: [String] = MuscleGroupOrder.shared.SELECTABLE_CODES

    static func isSelectable(_ raw: String) -> Bool {
        MuscleGroupOrder.shared.isSelectableCode(code: raw)
    }

    /// Normalized stored code: trimmed and upper-cased, as the shared core compares them.
    static func code(_ raw: String) -> String {
        raw.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    /// The selectable groups plus [kept] (e.g. a legacy "BEINE" the edited exercise or a stored
    /// check-in still carries), in display order. Unknown codes in [kept] follow at the end, so
    /// nothing stored disappears from a form.
    static func offered(keeping kept: [String] = []) -> [String] {
        let keptCodes = kept.map(code)
        let known = displayOrder.filter { isSelectable($0) || keptCodes.contains($0) }
        let unknown = keptCodes.filter { !displayOrder.contains($0) }
        var seen = Set<String>()
        return (known + unknown).filter { seen.insert($0).inserted }
    }

    /// Muscle groups of the soreness check-in: [planned] groups first, then [offered(keeping:)]
    /// with the groups the stored check-in already reports. A planned legacy group (BEINE of a
    /// custom exercise) is offered only if the check-in already has a value for it, as on Android.
    static func checkInOrder(planned: [String], answered: [String]) -> [String] {
        let answeredCodes = answered.map(code)
        let first = planned.map(code).filter { isSelectable($0) || answeredCodes.contains($0) }
        var seen = Set<String>()
        return (first + offered(keeping: answered)).filter { seen.insert($0).inserted }
    }

    /// Display name of a stored muscle group; an unknown code is shown as stored.
    static func displayName(_ raw: String) -> String {
        switch code(raw) {
        case "BRUST": String(localized: "Brust")
        case "RUECKEN": String(localized: "Rücken")
        case "BEINE": String(localized: "Beine")
        case "QUADRIZEPS": String(localized: "Quadrizeps")
        case "BEINBIZEPS": String(localized: "Beinbizeps")
        case "SCHULTERN": String(localized: "Schultern")
        case "BIZEPS": String(localized: "Bizeps")
        case "TRIZEPS": String(localized: "Trizeps")
        case "GESAESS": String(localized: "Gesäß")
        case "CORE": String(localized: "Core")
        case "UNTERARME": String(localized: "Unterarme")
        case "WADEN": String(localized: "Waden")
        default: raw
        }
    }
}

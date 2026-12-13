import Foundation
import Shared

/// The sets of one week as a line, with the words VoiceOver reads instead.
struct IOSPlannedSetsLine: Equatable {
    let text: String
    let spoken: String

    /// For the screen: a line only breaks between sets, never inside "4 × 70 %".
    var unbroken: String { text.replacingOccurrences(of: " × ", with: "\u{00A0}×\u{00A0}") }
}

/// Sets in percent of a training max as short lines, one per week: "Woche 1: 5 × 65 %, 5 × 75 %,
/// 5+ × 85 %". Used for templates, for the plan editor and on the dashboard.
enum IOSPlannedSetsText {
    /// Equal sets in a row. The order differs: "5 × 65 %", but "80 kg × 5".
    private struct Group {
        var count: Int
        let reps: Int
        let amrap: Bool
        let load: String
        let isPercent: Bool
        /// Names a set that is no plain work set.
        let kind: String?
    }

    static func lines(of exercise: PlanTemplateExercise) -> [IOSPlannedSetsLine] {
        exercise.weeks.map { week in
            line(week: week.number.map { $0.intValue }, groups: week.groups.map { group in
                Group(
                    count: Int(group.count), reps: Int(group.set.reps), amrap: group.set.amrap,
                    load: IOSTrainingMaxText.percent(group.set.percent), isPercent: true, kind: nil
                )
            })
        }
    }

    /// One line per week, or a single one for sets without weeks.
    static func lines(of sets: [ILPlannedSet], unitSystem: String) -> [IOSPlannedSetsLine] {
        let weekCount = sets.weekCount
        let weeks: [Int?] = weekCount == 0 ? [nil] : (1...weekCount).map { $0 }
        return weeks.map { week in
            line(week: week, groups: groups(of: week.map(sets.ofWeek) ?? sets, unitSystem: unitSystem))
        }
    }

    /// Number of work sets and the heaviest one: "8 Sätze · 5+ × 85 %". Nil without a work set.
    static func summary(of sets: [ILPlannedSet], week: Int, unitSystem: String) -> IOSPlannedSetsLine? {
        // An exercise with fewer weeks than its program starts again earlier.
        let weekCount = sets.weekCount
        let own = weekCount == 0 ? week : (week - 1) % weekCount + 1
        let work = sets.ofWeek(own).filter(\.isWorkSet)
        guard let top = work.max(by: { ($0.percent ?? 0, $0.weightKg) < ($1.percent ?? 0, $1.weightKg) }),
              let group = groups(of: [top], unitSystem: unitSystem).first else { return nil }
        let count = String(localized: "\(work.count) Sätze")
        return IOSPlannedSetsLine(text: "\(count) · \(text(of: group))", spoken: "\(count), \(spoken(group))")
    }

    private static func groups(of sets: [ILPlannedSet], unitSystem: String) -> [Group] {
        var result: [(group: Group, set: ILPlannedSet)] = []
        for set in sets {
            var comparable = set
            comparable.week = nil
            if let last = result.last, last.set == comparable {
                result[result.count - 1].group.count += 1
                continue
            }
            let kind: String? = switch set.kind {
            case "WARMUP": String(localized: "Aufwärmen")
            case "BACKOFF": String(localized: "Backoff")
            default: nil
            }
            let load = set.percent.map(IOSTrainingMaxText.percent) ?? iosPlainLoadText(set.weightKg) {
                IOSTrainingMaxText.weight($0, unitSystem: unitSystem)
            }
            result.append((
                Group(count: 1, reps: set.reps, amrap: set.amrap, load: load, isPercent: set.percent != nil, kind: kind),
                comparable
            ))
        }
        return result.map(\.group)
    }

    private static func line(week: Int?, groups: [Group]) -> IOSPlannedSetsLine {
        func inWeek(_ sets: String) -> String {
            week.map { String(localized: "Woche \($0): \(sets)") } ?? sets
        }
        return IOSPlannedSetsLine(
            text: inWeek(groups.map(text(of:)).joined(separator: separator)),
            spoken: inWeek(groups.map(spoken).joined(separator: separator))
        )
    }

    private static func text(of group: Group) -> String {
        let reps = IOSTrainingMaxText.reps(group.reps, amrap: group.amrap)
        return counted(group, group.isPercent ? "\(reps) × \(group.load)" : "\(group.load) × \(reps)")
    }

    private static func spoken(_ group: Group) -> String {
        counted(group, group.amrap
            ? String(localized: "mindestens \(group.reps) Wiederholungen mit \(group.load), so viele wie möglich")
            : String(localized: "\(group.reps) Wiederholungen mit \(group.load)"))
    }

    private static func counted(_ group: Group, _ set: String) -> String {
        let sets = group.count == 1 ? set : String(localized: "\(group.count) Sätze mit \(set)")
        return [group.kind, sets].compactMap { $0 }.joined(separator: " ")
    }

    static var usesCJKPunctuation: Bool {
        let language = Bundle.main.preferredLocalizations.first ?? ""
        return language.hasPrefix("zh") || language.hasPrefix("ja")
    }

    static var separator: String { usesCJKPunctuation ? "、" : ", " }
}

extension [ILPlannedSet] {
    /// The highest week; 0 while every week has the same sets.
    var weekCount: Int { compactMap(\.week).max() ?? 0 }

    /// Same rule as `PlannedSets.forWeek` in `:shared`.
    func ofWeek(_ week: Int) -> [ILPlannedSet] { filter { $0.week == nil || $0.week == week } }

    /// The same sets for the rules in `:shared`.
    var shared: [PlannedSet] {
        guard let json = try? JSONEncoder().encode(self) else { return [] }
        return PlannedSets.shared.decode(value: String(decoding: json, as: UTF8.self))
    }

    /// The other exercises whose training max these sets use, in order.
    var referencedExerciseIDs: [Int64] {
        var ids: [Int64] = []
        for id in compactMap(\.percentOfExerciseId) where !ids.contains(id) { ids.append(id) }
        return ids
    }
}

import Foundation
import Shared

/// Cardio values of one exercise as text: how it is measured (`CardioProfile`) in the unit setting
/// of the user. The numbers come from `:shared`, only the words and the number format live here.
struct IOSCardioFormat {
    let profile: CardioProfile
    let unitSystem: UnitSystem

    init(profile: CardioProfile, unitSystem: String) {
        self.profile = profile
        self.unitSystem = IOSWeight.isImperial(unitSystem) ? .imperial : .metric
    }

    /// The profile hangs on the stored name, not on the translated one.
    init(exercise: ILExercise?, unitSystem: String) {
        self.init(profile: CardioProfile.companion.forExercise(storedName: exercise?.name ?? ""), unitSystem: unitSystem)
    }

    var distanceUnit: CardioDistanceUnit { profile.distanceUnit(unitSystem: unitSystem) }

    /// "km", "mi" or "m"
    var distanceUnitLabel: String {
        switch distanceUnit {
        case .meters: String(localized: "m")
        case .miles: String(localized: "mi")
        default: String(localized: "km")
        }
    }

    // MARK: - Lines

    /// The target of one block: "30 min", "5 km", "30 min · 5 km" or "8 × 1:00 / 1:00".
    func target(_ block: ILCardioBlock) -> IOSPlannedSetsLine {
        let time = block.durationSeconds.flatMap { block.hasIntervals ? nil : $0 }
        return joined([
            intervals(block),
            time.map { IOSPlannedSetsLine(text: Self.shortTime($0), spoken: Self.spokenTime($0)) },
            block.distanceMeters.map { distance($0) },
        ])
    }

    /// All blocks of an exercise in a plan: "2 × 20 min", or "2 Blöcke" without a target. Blocks
    /// that differ stand one after the other.
    func target(blockCount: Int, setTargets: [ILPlannedSet]) -> IOSPlannedSetsLine {
        let blocks = setTargets.compactMap(\.cardio)
        guard !blocks.isEmpty else {
            let count = String(localized: "\(max(1, blockCount)) Blöcke")
            return IOSPlannedSetsLine(text: count, spoken: count)
        }
        var groups: [(block: ILCardioBlock, count: Int)] = []
        for block in blocks {
            if groups.last?.block == block { groups[groups.count - 1].count += 1 } else { groups.append((block, 1)) }
        }
        let lines = groups.map { group in
            let line = target(group.block)
            guard group.count > 1 else { return line }
            // "2 × 8 × 1:00 / 1:00" would be a riddle.
            let isSimple = !group.block.hasIntervals && !line.text.contains(" · ")
            return IOSPlannedSetsLine(
                text: "\(group.count) × \(isSimple ? line.text : "(\(line.text))")",
                spoken: [String(localized: "\(group.count) Blöcke"), line.spoken].joined(separator: IOSPlannedSetsText.separator)
            )
        }
        return IOSPlannedSetsLine(
            text: lines.map(\.text).joined(separator: IOSPlannedSetsText.separator),
            spoken: lines.map(\.spoken).joined(separator: IOSPlannedSetsText.separator)
        )
    }

    /// A recorded block: "30:00 · 5 km · 6:00 min/km" or "8 × 1:00 / 1:00 · 2 km".
    func result(_ block: ILCardioBlock) -> IOSPlannedSetsLine {
        let time = block.durationSeconds.flatMap { block.hasIntervals ? nil : $0 }
        return joined([
            intervals(block),
            time.map { IOSPlannedSetsLine(text: Self.clock($0), spoken: Self.spokenTime($0)) },
            block.distanceMeters.map { distance($0) },
            CardioFigures.shared.rate(block: block.shared, profile: profile, unitSystem: unitSystem).map { rate($0) },
        ])
    }

    /// "5,25 km"
    func distance(_ meters: Double) -> IOSPlannedSetsLine {
        let unit = distanceUnit
        let number = iosWorkoutDecimal(
            CardioDistance.shared.value(meters: meters, unit: unit),
            fractionDigits: Int(CardioDistance.shared.maxFractionDigits(unit: unit))
        )
        switch unit {
        case .meters:
            return IOSPlannedSetsLine(text: String(localized: "\(number) m"), spoken: String(localized: "Strecke in Metern: \(number)"))
        case .miles:
            return IOSPlannedSetsLine(text: String(localized: "\(number) mi"), spoken: String(localized: "Strecke in Meilen: \(number)"))
        default:
            return IOSPlannedSetsLine(text: String(localized: "\(number) km"), spoken: String(localized: "Strecke in Kilometern: \(number)"))
        }
    }

    /// "6:00 min/km" or "24,5 km/h"
    func rate(_ rate: CardioRate) -> IOSPlannedSetsLine {
        let pace = Self.clock(Int(rate.secondsPerUnit))
        let spokenPace = Self.spokenTime(Int(rate.secondsPerUnit))
        let speed = rate.speed.formatted(.number.precision(.fractionLength(1)))
        switch rate.unit {
        case .minutesPerMile:
            return IOSPlannedSetsLine(text: String(localized: "\(pace) min/mi"), spoken: String(localized: "\(spokenPace) pro Meile"))
        case .minutesPer500Meters:
            return IOSPlannedSetsLine(text: String(localized: "\(pace) /500 m"), spoken: String(localized: "\(spokenPace) pro 500 Meter"))
        case .minutesPer100Meters:
            return IOSPlannedSetsLine(text: String(localized: "\(pace) /100 m"), spoken: String(localized: "\(spokenPace) pro 100 Meter"))
        case .kilometersPerHour:
            return IOSPlannedSetsLine(text: String(localized: "\(speed) km/h"), spoken: String(localized: "\(speed) Kilometer pro Stunde"))
        case .milesPerHour:
            return IOSPlannedSetsLine(text: String(localized: "\(speed) mph"), spoken: String(localized: "\(speed) Meilen pro Stunde"))
        default:
            return IOSPlannedSetsLine(text: String(localized: "\(pace) min/km"), spoken: String(localized: "\(spokenPace) pro Kilometer"))
        }
    }

    // MARK: - Times

    /// "30:00", "1:05:00"; the fields read it back.
    static func clock(_ seconds: Int) -> String {
        CardioTime.shared.format(seconds: Int32(clamping: seconds))
    }

    /// "30 min", "12:30 min", "1:30 h"
    static func shortTime(_ seconds: Int) -> String {
        let short = CardioTime.shared.short(seconds: Int32(clamping: seconds))
        return short.inHours ? String(localized: "\(short.value) h") : String(localized: "\(short.value) min")
    }

    /// "30 Minuten", "1 Stunde 5 Minuten"
    static func spokenTime(_ seconds: Int) -> String {
        let parts = CardioTime.shared.parts(seconds: Int32(clamping: seconds))
        let (hours, minutes, rest) = (Int(parts.hours), Int(parts.minutes), Int(parts.seconds))
        var words: [String] = []
        if hours > 0 { words.append(String(localized: "\(hours) Stunden")) }
        if minutes > 0 { words.append(String(localized: "\(minutes) Minuten")) }
        if rest > 0 || words.isEmpty { words.append(String(localized: "\(rest) Sekunden")) }
        return words.joined(separator: IOSPlannedSetsText.usesCJKPunctuation ? "" : " ")
    }

    private func intervals(_ block: ILCardioBlock) -> IOSPlannedSetsLine? {
        guard let rounds = block.rounds, let work = block.workSeconds, let rest = block.restSeconds else { return nil }
        let spokenWork = Self.spokenTime(work)
        return IOSPlannedSetsLine(
            text: "\(rounds) × \(Self.clock(work)) / \(Self.clock(rest))",
            spoken: rest > 0
                ? String(localized: "\(rounds) Runden mit \(spokenWork) Belastung und \(Self.spokenTime(rest)) Pause")
                : String(localized: "\(rounds) Runden mit \(spokenWork) Belastung, ohne Pause")
        )
    }

    private func joined(_ lines: [IOSPlannedSetsLine?]) -> IOSPlannedSetsLine {
        let lines = lines.compactMap { $0 }
        return IOSPlannedSetsLine(
            text: lines.map(\.text).joined(separator: " · "),
            spoken: lines.map(\.spoken).joined(separator: IOSPlannedSetsText.separator)
        )
    }
}

extension ILCardioBlock {
    var hasIntervals: Bool { rounds != nil && workSeconds != nil && restSeconds != nil }

    /// The same block for the rules in `:shared`.
    var shared: CardioBlock {
        let int = { (value: Int?) in value.map { KotlinInt(int: Int32(clamping: $0)) } }
        return CardioBlock(
            durationSeconds: int(durationSeconds),
            distanceMeters: distanceMeters.map { KotlinDouble(double: $0) },
            rounds: int(rounds),
            workSeconds: int(workSeconds),
            restSeconds: int(restSeconds)
        )
    }

    init(_ block: CardioBlock) {
        self.init(
            durationSeconds: block.durationSeconds?.intValue,
            distanceMeters: block.distanceMeters?.doubleValue,
            rounds: block.rounds?.intValue,
            workSeconds: block.workSeconds?.intValue,
            restSeconds: block.restSeconds?.intValue
        )
    }
}

extension ILExercise {
    /// Measured in time and distance instead of weight and reps.
    var isCardio: Bool { SetLoad.shared.isCardio(category: category) }
}

import Foundation
import Shared

extension ILWorkoutSet {
    /// Something was done: repetitions or cardio. Cardio sets have 0 reps.
    var isLogged: Bool { SetContent.shared.isLogged(reps: Int32(clamping: reps), cardio: cardio?.shared) }
}

/// Time and distance of the cardio blocks of a workout, for its head, summary and history. Nil
/// without cardio.
struct IOSCardioSummary {
    /// Nothing but cardio was logged: its figures take the place of the volume.
    let isOnlyCardio: Bool
    /// Nil if only distances were recorded.
    let time: IOSPlannedSetsLine?
    /// Nil if no block has a distance.
    let distance: IOSPlannedSetsLine?

    init?(sets: [ILWorkoutSet], exercises: [ILExercise], unitSystem: String) {
        let cardioSets = sets.filter { $0.cardio != nil }
        guard !cardioSets.isEmpty else { return nil }
        isOnlyCardio = !sets.contains { $0.cardio == nil && $0.isLogged }
        let total = CardioFigures.shared.total(blocks: cardioSets.compactMap { $0.cardio?.shared })
        let seconds = Int(total.seconds)
        time = seconds > 0
            ? IOSPlannedSetsLine(text: IOSCardioFormat.shortTime(seconds), spoken: IOSCardioFormat.spokenTime(seconds))
            : nil
        // Meters only while every distance is one in meters, such as on a rowing machine.
        let names = Set(cardioSets.filter { $0.cardio?.distanceMeters != nil }.map(\.exerciseId))
        let formats = exercises.filter { names.contains($0.id) }
            .map { IOSCardioFormat(exercise: $0, unitSystem: unitSystem) }
        let format = formats.first { $0.distanceUnit != .meters }
            ?? formats.first ?? IOSCardioFormat(profile: .pace, unitSystem: unitSystem)
        distance = total.meters.map { format.distance($0.doubleValue) }
    }

    /// Cardio of the finished workouts since `start`, the first day of the running week. A block
    /// counts for the day it was completed, as in the statistics.
    init?(since start: Date, now: Date = Date(), data: ILTrainingData, unitSystem: String) {
        let sessions = Set(data.workoutSessions.filter { $0.endTime != nil }.map(\.id))
        let sets = data.workoutSets.filter {
            sessions.contains($0.sessionId) && $0.completedDate >= start && $0.completedDate <= now
        }
        self.init(sets: sets, exercises: data.exercises, unitSystem: unitSystem)
    }

    /// "45 min · 7 km"
    var line: IOSPlannedSetsLine {
        let parts = [time, distance].compactMap { $0 }
        return IOSPlannedSetsLine(
            text: parts.map(\.text).joined(separator: " · "),
            spoken: parts.map(\.spoken).joined(separator: IOSPlannedSetsText.separator)
        )
    }

    /// "Cardio: 45 min · 7 km", for a place that names other times too.
    var namedLine: IOSPlannedSetsLine {
        IOSPlannedSetsLine(text: String(localized: "Cardio: \(line.text)"), spoken: String(localized: "Cardio: \(line.spoken)"))
    }

    /// Time and distance with their names, in place of the volume.
    var figures: [(title: String, value: IOSPlannedSetsLine)] {
        [
            time.map { (String(localized: "Cardio-Zeit"), $0) },
            // The title says "Strecke" already.
            distance.map { (String(localized: "Strecke"), IOSPlannedSetsLine(text: $0.text, spoken: $0.text)) },
        ].compactMap { $0 }
    }
}

extension IOSPlannedSetsLine {
    /// "45 min" as "45" and "min" for figures that set the unit smaller. A language that writes
    /// them without a space stays in one piece.
    var valueAndUnit: (value: String, unit: String) {
        let parts = text.split(whereSeparator: { $0 == " " || $0 == "\u{00A0}" })
        guard parts.count > 1, let unit = parts.last else { return (text, "") }
        return (parts.dropLast().joined(separator: " "), String(unit))
    }
}

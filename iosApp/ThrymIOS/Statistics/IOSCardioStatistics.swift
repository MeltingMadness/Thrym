import Charts
import Shared
import SwiftUI

// Cardio in the statistics: the page of one exercise and the minutes per week. All figures come
// from `CardioFigures` in `:shared`; cardio is never part of volume, e1RM, records or muscle groups.

/// Bests and last workouts of a cardio exercise.
struct IOSCardioExerciseStatistics: View {
    let exercise: ILExercise
    let stats: CardioExerciseStats
    let unitSystem: String

    /// Workouts shown under "Letzte Einheiten".
    private static let sessionLimit = 10

    private var format: IOSCardioFormat { IOSCardioFormat(exercise: exercise, unitSystem: unitSystem) }

    var body: some View {
        if stats.sessions.isEmpty {
            ContentUnavailableView {
                Label("Keine Übungsstatistik", systemImage: "figure.run")
            } description: {
                Text("Noch kein abgeschlossenes Training mit dieser Übung.")
            }
            .frame(maxWidth: .infinity, minHeight: 420)
            .padding(20)
        } else {
            VStack(alignment: .leading, spacing: 16) {
                bests
                sessions
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
    }

    private var bests: some View {
        ThrymCard(title: String(localized: "Persönliche Bestleistungen"), subtitle: exercise.categoryDisplayName) {
            VStack(alignment: .leading, spacing: 14) {
                if let best = stats.longestTime, let seconds = CardioFigures.shared.seconds(block: best.block)?.intValue {
                    figure(String(localized: "Längste Zeit"), best, IOSPlannedSetsLine(
                        text: IOSCardioFormat.clock(seconds), spoken: IOSCardioFormat.spokenTime(seconds)
                    ))
                }
                if let best = stats.longestDistance, let meters = best.block.distanceMeters?.doubleValue {
                    figure(String(localized: "Längste Strecke"), best, format.distance(meters))
                }
                if let best = stats.bestPace,
                   let rate = CardioFigures.shared.rate(block: best.block, profile: format.profile, unitSystem: format.unitSystem) {
                    let least = format.distance(format.profile.minimumPaceDistanceMeters)
                    figure(
                        rate.unit.isSpeed
                            ? String(localized: "Höchste Durchschnittsgeschwindigkeit")
                            : String(localized: "Bestes Durchschnittstempo"),
                        best, format.rate(rate),
                        note: String(localized: "Zählt ab \(least.text) am Stück, ohne Intervalle.")
                    )
                }
            }
        }
    }

    private func figure(_ title: String, _ best: CardioBest, _ value: IOSPlannedSetsLine, note: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.geist(.caption)).thrymSecondaryText()
            ViewThatFits(in: .horizontal) {
                HStack(alignment: .firstTextBaseline) {
                    Text(value.text).font(.geist(.title3, weight: .bold).monospacedDigit()).accessibilityLabel(value.spoken)
                    Spacer(minLength: 8)
                    date(best)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(value.text).font(.geist(.title3, weight: .bold).monospacedDigit()).accessibilityLabel(value.spoken)
                    date(best)
                }
            }
            if let note {
                Text(note).font(.geist(.caption)).thrymSecondaryText().fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func date(_ best: CardioBest) -> some View {
        Text(Date(timeIntervalSince1970: Double(best.completedAt) / 1_000), format: .dateTime.day().month().year())
            .font(.geist(.caption))
            .thrymSecondaryText()
    }

    private var sessions: some View {
        ThrymCard(title: String(localized: "Letzte Einheiten"), subtitle: ilSessionCountText(stats.sessions.count)) {
            let shown = stats.sessions.prefix(Self.sessionLimit)
            VStack(alignment: .leading, spacing: 10) {
                ForEach(Array(shown.enumerated()), id: \.element.sessionId) { index, session in
                    if index > 0 { Divider() }
                    VStack(alignment: .leading, spacing: 3) {
                        Text(IOSRecognition.date(epochDay: session.epochDay), format: .dateTime.weekday(.abbreviated).day().month().year())
                            .font(.geist(.caption, weight: .semibold))
                            .thrymSecondaryText()
                        ForEach(Array(session.blocks.enumerated()), id: \.offset) { _, block in
                            let line = format.result(ILCardioBlock(block))
                            Text(line.unbroken)
                                .font(.geist(.body).monospacedDigit())
                                .fixedSize(horizontal: false, vertical: true)
                                .accessibilityLabel(line.spoken)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }
}

/// A cardio exercise in the list of the statistics.
struct IOSCardioStatisticsRow: View {
    let exercise: ILExercise
    let stats: CardioExerciseStats
    let unitSystem: String

    var body: some View {
        let last = stats.sessions.first.map { session in
            IOSCardioFormat(exercise: exercise, unitSystem: unitSystem).target(blockCount: session.blocks.count, setTargets: session.blocks.map {
                ILPlannedSet(reps: 1, cardio: ILCardioBlock($0))
            })
        }
        ThrymCard(tone: .standard) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(exercise.displayName).font(.geist(.headline)).foregroundStyle(.primary)
                    Text([exercise.categoryDisplayName, ilSessionCountText(stats.sessions.count)].joined(separator: " · "))
                        .font(.geist(.caption))
                        .thrymSecondaryText()
                    if let last {
                        Text("Zuletzt: \(last.unbroken)")
                            .font(.geist(.caption))
                            .thrymSecondaryText()
                            .accessibilityLabel("Zuletzt: \(last.spoken)")
                    }
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 8)
                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .thrymSecondaryText()
            }
        }
    }
}

/// Cardio minutes of the last eight weeks. The caller shows the card only if there is any cardio.
struct IOSCardioWeeksCard: View {
    /// Oldest first, the running week last.
    let weeks: [CardioWeek]

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme

    private var bars: [(date: Date, minutes: Int)] {
        weeks.map { (IOSRecognition.date(epochDay: $0.weekStartEpochDay), Int($0.minutes)) }
    }

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let bars = bars
        let current = bars.last?.minutes ?? 0
        ThrymCard(
            title: String(localized: "Cardio-Minuten pro Woche"),
            subtitle: String(localized: "Laufende Woche, bisher \(String(localized: "\("\(current)") min"))")
        ) {
            if let axis = ILVolumeChartAxis.forValues(bars.map { Double($0.minutes) }) {
                Chart {
                    ForEach(bars.indices, id: \.self) { index in
                        BarMark(
                            x: .value("Woche", Self.label(bars[index].date)),
                            y: .value("min", bars[index].minutes),
                            width: .ratio(0.6)
                        )
                        .cornerRadius(4)
                        // The running week is not over yet.
                        .foregroundStyle(palette.secondary.opacity(index == bars.count - 1 ? 0.55 : 1))
                    }
                }
                .chartYScale(domain: 0...axis.max)
                .chartXAxis {
                    AxisMarks(values: bars.indices.filter { $0 % 2 == bars.count % 2 ? false : true }.map { Self.label(bars[$0].date) }) { _ in
                        AxisValueLabel().foregroundStyle(palette.textSecondary)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: axis.ticks) { value in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5)).foregroundStyle(palette.separator)
                        AxisValueLabel {
                            if let number = value.as(Double.self) {
                                Text(number.formatted(.number.precision(.fractionLength(0)))).foregroundStyle(palette.textSecondary)
                            }
                        }
                    }
                }
                .frame(minHeight: 170)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Cardio-Minuten pro Woche")
                .accessibilityValue(bars.map {
                    String(localized: "Woche ab \($0.date.formatted(date: .abbreviated, time: .omitted)): \(IOSCardioFormat.spokenTime($0.minutes * 60))")
                }.joined(separator: ", "))
            } else {
                Text("Kein Cardio in den letzten 8 Wochen.").font(.geist(.body)).foregroundStyle(palette.textSecondary)
            }
            Text("Zählt abgeschlossene Trainings. Bei Intervallen zählen die Pausen dazwischen mit.")
                .font(.geist(.caption))
                .foregroundStyle(palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private static func label(_ date: Date) -> String {
        date.formatted(.dateTime.day().month(.defaultDigits))
    }
}

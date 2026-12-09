import Charts
import SwiftUI

/// Y axis of a volume chart: from 0 to `max` in steps of `step`. Both are whole numbers (step 1,
/// 2 or 5 times a power of ten, at least 1), so labels without decimals never repeat, even for
/// tiny volumes. Same rule as `VolumeChartAxis` on Android.
struct ILVolumeChartAxis: Equatable {
    let max: Double
    let step: Double

    /// About this many steps from 0 to the top.
    private static let targetSteps = 4.0

    /// The axis for `values`, or nil when none is above zero and the chart would be empty.
    static func forValues(_ values: [Double]) -> ILVolumeChartAxis? {
        guard let top = values.filter(\.isFinite).max(), top > 0 else { return nil }
        let step = niceStep(top / targetSteps)
        return ILVolumeChartAxis(max: (top / step).rounded(.up) * step, step: step)
    }

    /// The tick values from 0 to `max`.
    var ticks: [Double] {
        Array(stride(from: 0, through: max, by: step))
    }

    private static func niceStep(_ raw: Double) -> Double {
        guard raw > 1 else { return 1 }
        let magnitude = pow(10, (log10(raw)).rounded(.down))
        let fraction = raw / magnitude
        let nice: Double = fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 5 ? 5 : 10
        return nice * magnitude
    }
}

/// Eight fixed calendar-week bins from shared analytics.
///
/// The y-axis converts the source kilograms to the selected display unit while
/// preserving the zero bins and calendar dates, so a quiet week is still
/// visible instead of being dropped from the series. The y axis runs from 0 in whole, round
/// steps (`ILVolumeChartAxis`); without any volume in the eight weeks the card shows a short
/// text instead of a flat line.
struct IOSWeeklyVolumeTrendCard: View {
    let bins: [ILTrainingVolumeBin]
    let unitSystem: String

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme

    private var points: [(bin: ILTrainingVolumeBin, date: Date)] {
        bins.compactMap { bin in
            guard let date = ilAnalyticsDate(bin.weekStart) else { return nil }
            return (bin, date)
        }
    }

    var body: some View {
        let palette = theme.palette(for: colorScheme)
        let axis = ILVolumeChartAxis.forValues(points.map { ilWeightValue($0.bin.volumeKg, unitSystem: unitSystem) })

        ThrymCard(
            title: String(localized: "Volumen über acht Wochen"),
            subtitle: String(localized: "Arbeitsvolumen pro Kalenderwoche · \(ilWeightUnit(unitSystem))")
        ) {
            if points.isEmpty {
                Text("Noch keine Wochenwerte verfügbar")
                    .font(.geist(.body))
                    .foregroundStyle(palette.textSecondary)
            } else if let axis {
                Chart {
                    ForEach(points.indices, id: \.self) { index in
                        let point = points[index]
                        AreaMark(
                            x: .value("Woche", point.date),
                            y: .value("Volumen", ilWeightValue(point.bin.volumeKg, unitSystem: unitSystem))
                        )
                        .foregroundStyle(palette.secondary.opacity(0.16))

                        LineMark(
                            x: .value("Woche", point.date),
                            y: .value("Volumen", ilWeightValue(point.bin.volumeKg, unitSystem: unitSystem))
                        )
                        .foregroundStyle(palette.secondary)
                        .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))

                        PointMark(
                            x: .value("Woche", point.date),
                            y: .value("Volumen", ilWeightValue(point.bin.volumeKg, unitSystem: unitSystem))
                        )
                        .foregroundStyle(palette.secondary)
                        .symbolSize(30)
                    }
                }
                .chartYScale(domain: 0...axis.max)
                .chartXAxis {
                    AxisMarks(values: .automatic(desiredCount: 4)) { _ in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5))
                            .foregroundStyle(palette.separator)
                        AxisTick(stroke: StrokeStyle(lineWidth: 0.5))
                            .foregroundStyle(palette.separator)
                        AxisValueLabel(format: .dateTime.month(.abbreviated).day())
                            .foregroundStyle(palette.textSecondary)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: axis.ticks) { value in
                        AxisGridLine(stroke: StrokeStyle(lineWidth: 0.5))
                            .foregroundStyle(palette.separator)
                        AxisValueLabel {
                            if let number = value.as(Double.self) {
                                Text(number.formatted(.number.precision(.fractionLength(0...0))))
                                    .foregroundStyle(palette.textSecondary)
                            }
                        }
                    }
                }
                .frame(minHeight: 190)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("Volumen über acht Wochen")
                .accessibilityValue(
                    Text(points.map { "\(ilAnalyticsDateText($0.bin.weekStart, dateStyle: .short) ?? $0.bin.weekStart): \(ilVolumeText($0.bin.volumeKg, unitSystem: unitSystem))" }.joined(separator: ", "))
                )

                HStack(spacing: theme.metrics.compactSpacing) {
                    Image(systemName: "chart.line.uptrend.xyaxis")
                        .foregroundStyle(palette.secondary)
                    Text("Die Linie zeigt das gesamte Gewicht × Wiederholungen der gültigen Arbeitssätze.")
                        .font(.geist(.caption))
                        .foregroundStyle(palette.textSecondary)
                }
            } else {
                Text("Kein Trainingsvolumen in den letzten 8 Wochen.")
                    .font(.geist(.body))
                    .foregroundStyle(palette.textSecondary)
            }
        }
    }
}

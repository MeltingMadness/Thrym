import SwiftUI

/// Rolling volume in statistics: one card with a plan filter, the period (30, 60, 90, 365 days,
/// all time) and the main figure (Ø per week, total, change) as segmented pickers.
///
/// Every mode also shows the comparison with the period right before (arrow and percent) and
/// the number of work sets. Shared computes all windows at once; switching period or mode
/// only picks another window, only the plan filter asks shared again.
struct IOSRollingVolumeCard: View {
    let result: ILTrainingRollingVolume?
    let errorMessage: String?
    @Binding var filter: ILRollingVolumeFilter
    @Binding var range: ILRollingVolumeRange
    @Binding var mode: ILRollingVolumeMode
    let unitSystem: String
    let onRetry: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.thrymTheme) private var theme

    var body: some View {
        let palette = theme.palette(for: colorScheme)

        ThrymCard(title: String(localized: "Rollierendes Volumen")) {
            if let options = result?.planOptions, !options.isEmpty || filter != .all {
                planMenu(options)
            }

            if let errorMessage {
                Text(errorMessage)
                    .font(.geist(.body))
                    .foregroundStyle(palette.textSecondary)
                Button("Erneut versuchen", action: onRetry)
                    .font(.geist(.subheadline, weight: .semibold))
            } else if let result {
                Picker("Zeitraum", selection: $range) {
                    ForEach(ILRollingVolumeRange.allCases) { range in
                        Text(rangeLabel(range))
                            .accessibilityLabel(rangeAccessibilityLabel(range))
                            .tag(range)
                    }
                }
                .pickerStyle(.segmented)

                Picker("Anzeige", selection: $mode) {
                    ForEach(ILRollingVolumeMode.allCases) { mode in
                        Text(modeLabel(mode)).tag(mode)
                    }
                }
                .pickerStyle(.segmented)

                if result.firstTrainingDate == nil {
                    Text("Noch keine Trainings in dieser Auswahl.")
                        .font(.geist(.body))
                        .foregroundStyle(palette.textSecondary)
                } else if let window = result.window(range) {
                    windowContent(window, palette: palette)
                }
            } else {
                ProgressView()
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            Text("Gewicht × Wiederholungen der Arbeitssätze, ohne Aufwärmsätze; Deloads zählen mit. Körpergewichtsübungen zählen nur mit Zusatzlast, deshalb stehen die Arbeitssätze dabei. Ø pro Woche teilt durch die Wochen des Zeitraums, höchstens ab deinem ersten Training. Bis ±3 % gilt als stabil.")
                .font(.geist(.caption))
                .foregroundStyle(palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: - Window

    @ViewBuilder
    private func windowContent(_ window: ILRollingVolumeWindow, palette: ThrymTheme.Palette) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(mainValue(window))
                .font(.geist(.title, weight: .heavy))
                .monospacedDigit()
            Text(verbatim: "\(caption(window)) · \(periodText(window))")
                .font(.geist(.caption))
                .foregroundStyle(palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)

        comparisonRow(window, palette: palette)

        Text(verbatim: "\(ilWorkSetCountText(window.workSets)) · \(ilWorkoutCountText(window.sessions))")
            .font(.geist(.subheadline))

        if let deload = deloadText(window) {
            Label(deload, systemImage: "info.circle")
                .font(.geist(.caption))
                .foregroundStyle(ThrymSemanticInk.forDark(colorScheme == .dark).warning)
        }
    }

    /// Arrow and percent against the previous period, or why there is none. Never "0 %".
    @ViewBuilder
    private func comparisonRow(_ window: ILRollingVolumeWindow, palette: ThrymTheme.Palette) -> some View {
        if window.comparison == .available, let trend = window.trend, let change = window.changePercent,
           let days = window.range.days {
            let ink = ThrymSemanticInk.forDark(colorScheme == .dark)
            let (symbol, color, label): (String, Color, String) = {
                switch trend {
                case .up: return ("arrow.up.right", ink.success, String(localized: "Steigend"))
                case .stable: return ("arrow.right", palette.textSecondary, String(localized: "Stabil"))
                case .down: return ("arrow.down.right", ink.warning, String(localized: "Fallend"))
                }
            }()
            let text = mode == .change
                ? String(localized: "Vorher: \(volumeText(window.previousVolumeKg ?? 0))")
                : String(localized: "\(ilPercentChangeText(change, fractionDigits: 0...1)) zu den \(days) Tagen davor")
            Label(text, systemImage: symbol)
                .font(.geist(.subheadline, weight: .semibold))
                .foregroundStyle(color)
                .accessibilityLabel(Text(verbatim: "\(label), \(text)"))
        } else {
            Text(verbatim: "— " + comparisonReason(window.comparison))
                .font(.geist(.caption))
                .foregroundStyle(palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func mainValue(_ window: ILRollingVolumeWindow) -> String {
        switch mode {
        case .perWeek: return volumeText(window.perWeekKg)
        case .total: return volumeText(window.volumeKg)
        case .change: return window.changePercent.map { ilPercentChangeText($0, fractionDigits: 0...1) } ?? "—"
        }
    }

    private func caption(_ window: ILRollingVolumeWindow) -> String {
        switch mode {
        case .perWeek: return String(localized: "Durchschnitt pro Woche")
        case .total: return String(localized: "Summe im Zeitraum")
        case .change:
            guard let days = window.range.days else { return String(localized: "Veränderung") }
            return String(localized: "Veränderung zu den \(days) Tagen davor")
        }
    }

    private func periodText(_ window: ILRollingVolumeWindow) -> String {
        let start = ilAnalyticsDateText(window.startDate) ?? ""
        if window.range == .allTime {
            return String(localized: "seit \(start)")
        }
        let end = ilAnalyticsDateText(window.endDate) ?? window.endDate
        return String(localized: "\(start) – \(end)")
    }

    private func comparisonReason(_ comparison: ILRollingVolumeComparison) -> String {
        switch comparison {
        case .noPreviousPeriod: return String(localized: "Kein Vergleich: Gesamt hat keine Vorperiode.")
        case .emptyPreviousPeriod: return String(localized: "Kein Vergleich: In der Vorperiode gab es kein Volumen.")
        case .incompleteHistory, .available:
            return String(localized: "Noch kein Vergleich: Deine Trainings reichen nicht bis in die Vorperiode.")
        }
    }

    private func deloadText(_ window: ILRollingVolumeWindow) -> String? {
        switch (window.containsDeload, window.previousContainsDeload) {
        case (true, true): return String(localized: "Beide Zeiträume enthalten Deload-Trainings.")
        case (true, false): return String(localized: "Enthält Deload-Trainings.")
        case (false, true): return String(localized: "Die Vorperiode enthält Deload-Trainings.")
        case (false, false): return nil
        }
    }

    /// Volume without decimals in the display unit: "12.305 kg" (de), "12,305 kg" (en).
    private func volumeText(_ kilograms: Double) -> String {
        ilWeightValue(kilograms, unitSystem: unitSystem).formatted(.number.precision(.fractionLength(0)))
            + " " + ilWeightUnit(unitSystem)
    }

    // MARK: - Pickers

    private func planMenu(_ options: [ILRollingVolumePlanOption]) -> some View {
        let selected = options.first { $0.filter == filter }
        let title = selected?.displayName ?? String(localized: "Alle Pläne")
        return Menu {
            Button {
                filter = .all
            } label: {
                if filter == .all {
                    Label("Alle Pläne", systemImage: "checkmark")
                } else {
                    Text("Alle Pläne")
                }
            }
            ForEach(options) { option in
                Button {
                    filter = option.filter
                } label: {
                    if option.filter == filter {
                        Label(option.displayName, systemImage: "checkmark")
                    } else {
                        Text(option.displayName)
                    }
                }
            }
        } label: {
            Label(title, systemImage: "line.3.horizontal.decrease.circle")
                .font(.geist(.subheadline, weight: .semibold))
                .lineLimit(1)
        }
        .accessibilityLabel(String(localized: "Planfilter"))
        .accessibilityValue(title)
    }

    private func rangeLabel(_ range: ILRollingVolumeRange) -> String {
        guard let days = range.days else { return String(localized: "Gesamt") }
        return String(localized: "\(days) T")
    }

    private func rangeAccessibilityLabel(_ range: ILRollingVolumeRange) -> String {
        guard let days = range.days else { return String(localized: "Gesamt") }
        return String(localized: "\(days) Tage")
    }

    private func modeLabel(_ mode: ILRollingVolumeMode) -> String {
        switch mode {
        case .perWeek: return String(localized: "Ø pro Woche")
        case .total: return String(localized: "Summe")
        case .change: return String(localized: "Veränderung")
        }
    }
}

func ilWorkSetCountText(_ value: Int) -> String { String(localized: "\(value) Arbeitssätze") }

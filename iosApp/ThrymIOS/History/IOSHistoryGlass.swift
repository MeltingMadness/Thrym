import SwiftUI

/// One calendar week (Monday to Sunday) of the history in Liquid Glass.
struct IOSHistoryWeek: Identifiable, Equatable {
    let weekStart: Date
    /// Sessions shown in the list, newest first.
    let sessions: [ILWorkoutSession]
    /// Training minutes per day, Monday first; counts every completed training of the
    /// week, also when a filter hides some of them in the list.
    let minutesPerDay: [Int]
    let workoutCount: Int

    var id: Date { weekStart }
    var totalMinutes: Int { minutesPerDay.reduce(0, +) }

    static var calendar: Calendar {
        var calendar = Calendar(identifier: .iso8601)
        calendar.timeZone = .current
        return calendar
    }

    static func weekStart(of date: Date) -> Date {
        calendar.dateInterval(of: .weekOfYear, for: date)?.start ?? calendar.startOfDay(for: date)
    }

    /// Groups the visible sessions by week, newest week first. Every training counts at
    /// least one minute, so a short training still shows up as a bar.
    static func group(visible: [ILWorkoutSession], all: [ILWorkoutSession]) -> [IOSHistoryWeek] {
        let completed = all.filter { $0.endTime != nil }
        let allByWeek = Dictionary(grouping: completed) { weekStart(of: $0.startDate) }
        let visibleByWeek = Dictionary(grouping: visible) { weekStart(of: $0.startDate) }
        return visibleByWeek.keys.sorted(by: >).map { start in
            var minutes = Array(repeating: 0, count: 7)
            let weekSessions = allByWeek[start] ?? []
            for session in weekSessions {
                let day = calendar.dateComponents([.day], from: start, to: calendar.startOfDay(for: session.startDate)).day ?? 0
                guard (0..<7).contains(day) else { continue }
                minutes[day] += max(1, Int(session.iosDurationSeconds / 60))
            }
            return IOSHistoryWeek(
                weekStart: start,
                sessions: (visibleByWeek[start] ?? []).sorted { $0.startTime > $1.startTime },
                minutesPerDay: minutes,
                workoutCount: weekSessions.count
            )
        }
    }
}

private func historyGlassMinutes(_ minutes: Int) -> String {
    minutes >= 60 ? String(localized: "\(minutes / 60) h \(minutes % 60) min") : String(localized: "\(minutes) min")
}

/// Week header: name of the week, number of trainings, date range, total time and mini bars
/// Monday to Sunday.
struct IOSHistoryGlassWeekHeader: View {
    let week: IOSHistoryWeek
    var now: Date = Date()

    private var weekName: String {
        let current = IOSHistoryWeek.weekStart(of: now)
        if week.weekStart == current { return String(localized: "Diese Woche") }
        if let last = IOSHistoryWeek.calendar.date(byAdding: .weekOfYear, value: -1, to: current), week.weekStart == last {
            return String(localized: "Letzte Woche")
        }
        return String(localized: "KW \(IOSHistoryWeek.calendar.component(.weekOfYear, from: week.weekStart))")
    }

    private var range: String { Self.rangeText(weekStart: week.weekStart) }

    /// First to last day of the week in the app locale ("12.–18. Okt." / "Oct 12 – 18").
    /// The style keeps the locale's own calendar: with the ISO 8601 calendar of
    /// `IOSHistoryWeek` the interval patterns fall back to the root locale
    /// ("Okt. 12–18").
    static func rangeText(weekStart: Date, locale: Locale = .autoupdatingCurrent) -> String {
        let end = IOSHistoryWeek.calendar.date(byAdding: .day, value: 6, to: weekStart) ?? weekStart
        var style = Date.IntervalFormatStyle().day().month(.abbreviated)
        style.locale = locale
        return (weekStart..<end).formatted(style)
    }

    var body: some View {
        HStack(alignment: .center, spacing: 16) {
            VStack(alignment: .leading, spacing: 2) {
                Text(weekName.uppercased())
                    .font(.geist(.caption, weight: .bold))
                    .tracking(0.8)
                    .thrymSecondaryText()
                Text(ilWorkoutCountText(week.workoutCount))
                    .font(.geist(.title2, weight: .heavy))
                Text("\(range) · \(historyGlassMinutes(week.totalMinutes))")
                    .font(.geist(.caption))
                    .thrymSecondaryText()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            IOSHistoryGlassMiniBars(minutesPerDay: week.minutesPerDay, weekStart: week.weekStart, now: now)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 16)
        .liquidGlass(in: RoundedRectangle(cornerRadius: 28, style: .continuous))
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}

struct IOSHistoryGlassMiniBars: View {
    @Environment(\.thrymTheme) private var theme
    @Environment(\.colorScheme) private var colorScheme

    let minutesPerDay: [Int]
    let weekStart: Date
    let now: Date

    /// Narrow weekday symbol of `day` in the app language ("M", "T", "W", … in
    /// English; "M", "D", "M", … in German). It is read from the bar's own date,
    /// so the letters follow whatever week start the history calendar uses.
    static func dayLetter(for day: Date) -> String {
        var calendar = IOSHistoryWeek.calendar
        calendar.locale = .current
        let symbols = calendar.veryShortStandaloneWeekdaySymbols
        let index = calendar.component(.weekday, from: day) - 1
        return symbols.indices.contains(index) ? symbols[index] : ""
    }

    var body: some View {
        let maxMinutes = max(1, minutesPerDay.max() ?? 0)
        HStack(alignment: .bottom, spacing: 6) {
            ForEach(0..<7, id: \.self) { index in
                let value = index < minutesPerDay.count ? minutesPerDay[index] : 0
                let day = IOSHistoryWeek.calendar.date(byAdding: .day, value: index, to: weekStart) ?? weekStart
                let isToday = IOSHistoryWeek.calendar.isDate(day, inSameDayAs: now)
                VStack(spacing: 4) {
                    ZStack(alignment: .bottom) {
                        RoundedRectangle(cornerRadius: 4).fill(Color.primary.opacity(0.12))
                        if value > 0 {
                            RoundedRectangle(cornerRadius: 4)
                                .fill(Color.accentColor)
                                .frame(height: max(6, 40 * CGFloat(value) / CGFloat(maxMinutes)))
                        }
                    }
                    .frame(width: 8, height: 40)
                    Text(verbatim: Self.dayLetter(for: day))
                        .font(.geist(size: 12, weight: isToday ? .heavy : .semibold))
                        .foregroundStyle(isToday ? theme.palette(for: colorScheme).textPrimary : theme.palette(for: colorScheme).textSecondary)
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// One training as a glass row: date lens, name and key figures.
struct IOSHistoryGlassRow: View {
    let session: ILWorkoutSession
    let data: ILTrainingData?
    let unitSystem: String

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var planName: String? {
        guard let planID = session.planId else { return nil }
        return data?.trainingPlans.first(where: { $0.id == planID })?.name
    }

    private var sets: [ILWorkoutSet] { data.map { $0.sets(for: session).filter(\.iosVisibleInHistory) } ?? [] }

    /// Large text wraps instead of cutting off the name and the figures.
    private var lineLimit: Int? { dynamicTypeSize.isAccessibilitySize ? nil : 1 }

    private func figures(of sets: [ILWorkoutSet]) -> String {
        let exerciseCount = Set(sets.map(\.exerciseId)).count
        let volume = sets.filter(\.iosCountsAsWorkSet).reduce(0) { $0 + $1.volumeKg }
        var parts = [
            session.iosDurationSeconds < 60 ? String(localized: "< 1 min") : historyGlassMinutes(Int(session.iosDurationSeconds / 60)),
            ilExerciseCountText(exerciseCount)
        ]
        if volume > 0 { parts.append(IOSWeightFormatter.format(volume, unitSystem: unitSystem)) }
        return parts.joined(separator: " · ")
    }

    var body: some View {
        let sets = sets
        HStack(spacing: 14) {
            VStack(spacing: 0) {
                Text("\(IOSHistoryWeek.calendar.component(.day, from: session.startDate))")
                    .font(.geist(size: 18, weight: .heavy).monospacedDigit())
                Text(session.startDate.formatted(.dateTime.weekday(.abbreviated)).replacingOccurrences(of: ".", with: "").uppercased())
                    .font(.geist(size: 12, weight: .bold))
                    .thrymSecondaryText()
            }
            // The lens does not grow, so its text stops growing before it is cut off.
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
            .frame(width: 50, height: 50)
            .liquidGlass(in: Circle())
            VStack(alignment: .leading, spacing: 2) {
                Text(session.displayName(planName: planName))
                    .font(.geist(size: 16, weight: .heavy))
                    .lineLimit(lineLimit)
                Text(figures(of: sets))
                    .font(.geist(.subheadline))
                    .thrymSecondaryText()
                    .lineLimit(lineLimit)
                if let cardio = IOSCardioSummary(sets: sets, exercises: data?.exercises ?? [], unitSystem: unitSystem) {
                    Text(cardio.namedLine.unbroken)
                        .font(.geist(.subheadline))
                        .thrymSecondaryText()
                        .accessibilityLabel(cardio.namedLine.spoken)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "chevron.right")
                .font(.footnote.weight(.semibold))
                .thrymSecondaryText()
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .liquidGlass(in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .contentShape(Rectangle())
    }
}

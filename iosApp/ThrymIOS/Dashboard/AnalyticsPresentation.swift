import Foundation

/// Presentation-only helpers shared by the dashboard and statistics screens.
/// Aggregation, thresholds, and exercise metrics stay in the shared analytics
/// projection; these helpers only format already-computed values.

/// The shared core sends calendar days as `yyyy-MM-dd` in the device's time zone.
/// The result is the start of that day in `timeZone`, so date formatters and chart
/// axes, which work in the current zone, show the same day west and east of UTC.
func ilAnalyticsDate(_ value: String, timeZone: TimeZone = .current) -> Date? {
    guard let day = ilAnalyticsDayKeyFormatter().date(from: value) else { return nil }
    var local = Calendar(identifier: .gregorian)
    local.timeZone = timeZone
    return local.date(from: ilAnalyticsUTCCalendar.dateComponents([.year, .month, .day], from: day))
}

func ilAnalyticsShiftedWeekStart(_ value: String, weeks: Int) -> String? {
    // Pure calendar-day arithmetic in UTC: no time zone or DST shift can move the day.
    let formatter = ilAnalyticsDayKeyFormatter()
    guard let date = formatter.date(from: value),
          let shifted = ilAnalyticsUTCCalendar.date(byAdding: .day, value: weeks * 7, to: date) else {
        return nil
    }
    return formatter.string(from: shifted)
}

func ilAnalyticsDateText(
    _ value: String?,
    dateStyle: DateFormatter.Style = .medium,
    timeZone: TimeZone = .current,
    locale: Locale = .current
) -> String? {
    guard let value, let date = ilAnalyticsDate(value, timeZone: timeZone) else { return nil }
    let formatter = DateFormatter()
    formatter.locale = locale
    formatter.calendar = .current
    formatter.timeZone = timeZone
    formatter.dateStyle = dateStyle
    formatter.timeStyle = .none
    return formatter.string(from: date)
}

private let ilAnalyticsUTCCalendar: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(secondsFromGMT: 0) ?? .gmt
    return calendar
}()

/// Reads and writes `yyyy-MM-dd` day keys as UTC midnight, only for parsing and arithmetic.
private func ilAnalyticsDayKeyFormatter() -> DateFormatter {
    let formatter = DateFormatter()
    formatter.calendar = ilAnalyticsUTCCalendar
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = ilAnalyticsUTCCalendar.timeZone
    formatter.dateFormat = "yyyy-MM-dd"
    return formatter
}

func ilAnalyticsDateTimeText(epochMillis: Int64) -> String {
    let date = Date(timeIntervalSince1970: TimeInterval(epochMillis) / 1_000.0)
    return date.formatted(date: .abbreviated, time: .shortened)
}

func ilWeightValue(_ kilograms: Double, unitSystem: String) -> Double {
    unitSystem.uppercased() == "IMPERIAL" ? kilograms * 2.2046226218 : kilograms
}

func ilWeightUnit(_ unitSystem: String) -> String {
    unitSystem.uppercased() == "IMPERIAL" ? String(localized: "lb") : String(localized: "kg")
}

func ilWeightText(_ kilograms: Double?, unitSystem: String, signed: Bool = false) -> String {
    guard let kilograms, kilograms.isFinite else { return "—" }
    let value = ilWeightValue(kilograms, unitSystem: unitSystem)
    let sign = signed && value > 0 ? "+" : ""
    return sign + value.formatted(.number.precision(.fractionLength(0...1))) + " " + ilWeightUnit(unitSystem)
}

/// Weight of an exercise in the statistics: "82,5 kg", support "Körpergewicht − 20 kg", or
/// "−20 kg" with `compact`, e.g. for an axis.
func ilLoadText(_ kilograms: Double, unitSystem: String, compact: Bool = false) -> String {
    let format: (Double) -> String = { ilWeightText($0, unitSystem: unitSystem) }
    return compact ? iosCompactLoadText(kilograms, format: format) : iosPlainLoadText(kilograms, format: format)
}

/// Signed change in percent points (5 = 5 %). The locale decides spacing and signs:
/// "+5.0%" in English, "+5,0 %" in German.
func ilPercentChangeText(_ percent: Double, fractionDigits: ClosedRange<Int> = 1...1, locale: Locale = .current) -> String {
    (percent / 100).formatted(
        .percent
            .precision(.fractionLength(fractionDigits))
            .sign(strategy: .always(includingZero: false))
            .locale(locale)
    )
}

func ilVolumeText(_ kilograms: Double?, unitSystem: String, signed: Bool = false) -> String {
    ilWeightText(kilograms, unitSystem: unitSystem, signed: signed)
}

// Counted nouns, e.g. "1 workout" / "3 workouts". Each key carries the count and
// the catalog holds the noun as a plural variation, so every language applies its
// own plural rules. Kotlin `Int` values arrive as `Int32` and are converted by the
// caller, which keeps the keys on `%lld`.
func ilWorkoutCountText(_ value: Int) -> String { String(localized: "\(value) Trainings") }
func ilSetCountText(_ value: Int) -> String { String(localized: "\(value) Sätze") }
func ilExerciseCountText(_ value: Int) -> String { String(localized: "\(value) Übungen") }
/// Completed training sessions ("Einheiten"), not measurement units.
func ilSessionCountText(_ value: Int) -> String { String(localized: "\(value) Einheiten") }
func ilPlanCountText(_ value: Int) -> String { String(localized: "\(value) Pläne") }
func ilMetaPlanCountText(_ value: Int) -> String { String(localized: "\(value) Meta-Pläne") }
func ilProgressionSuggestionCountText(_ value: Int) -> String { String(localized: "\(value) Progressionsvorschläge") }
func ilRepCountText(_ value: Int) -> String { String(localized: "\(value) Wiederholungen") }

func ilCountText(_ value: Int?) -> String {
    guard let value else { return "—" }
    return value.formatted(.number)
}

func ilRecordTypeText(_ raw: String) -> String {
    switch raw.uppercased() {
    case "MAX_WEIGHT": return String(localized: "Max. Gewicht")
    case "MAX_REPS": return String(localized: "Max. Wiederholungen")
    case "MAX_VOLUME": return String(localized: "Max. Volumen")
    case "MAX_E1RM": return String(localized: "Bestes e1RM")
    default: return raw
    }
}

func ilRecordValueText(type: String, value: Double, unitSystem: String) -> String {
    switch type.uppercased() {
    case "MAX_WEIGHT" where value == 0:
        // Only with support in the history: the first set without it.
        return String(localized: "Körpergewicht")
    case "MAX_WEIGHT", "MAX_E1RM":
        return ilLoadText(value, unitSystem: unitSystem)
    case "MAX_VOLUME":
        return ilVolumeText(value, unitSystem: unitSystem)
    case "MAX_REPS":
        guard let reps = Int(exactly: value.rounded()) else { return value.formatted(.number.precision(.fractionLength(0))) }
        return String(localized: "\(reps) Wdh.")
    default:
        return value.formatted(.number.precision(.fractionLength(0...1)))
    }
}

func ilReadinessStatusText(_ status: ILTrainingReadinessStatus) -> String {
    switch status {
    case .insufficientData: return String(localized: "Noch nicht genug Daten")
    case .noNotableStrain: return String(localized: "Keine auffällige Belastung")
    case .signalsPresent: return String(localized: "Belastungssignale erkannt")
    case .unknown: return String(localized: "Unbekannter Status")
    }
}

func ilReadinessSignalText(_ signal: ILTrainingReadinessSignal) -> String {
    switch signal {
    case .e1rmStagnation: return String(localized: "e1RM stagniert")
    case .e1rmDrop: return String(localized: "e1RM fällt")
    case .rpeCreep: return String(localized: "RPE steigt")
    case .failureFrequency: return String(localized: "Viele Fehlersätze")
    }
}

func ilVolumeStatusText(_ status: ILTrainingVolumeStatus) -> String {
    switch status {
    case .low: return String(localized: "Unter MEV")
    case .optimal: return String(localized: "Im Zielbereich")
    case .high: return String(localized: "Über MRV")
    case .unknown: return String(localized: "Nicht klassifiziert")
    }
}

// MARK: - Trainingstrend und Tagesform

/// Distinct, human-readable German reasons for one assessment.
///
/// The shared core emits stable codes instead of prose. Rendering them here keeps
/// internal identifiers out of the interface and collapses repeated codes, so a card
/// never lists the same sentence twice.
func ilReasonTexts(_ reasons: [ILReadinessReason]) -> [String] {
    var seen = Set<String>()
    var texts: [String] = []
    for reason in reasons {
        let text = ilReadinessReasonText(reason)
        guard seen.insert(text).inserted else { continue }
        texts.append(text)
    }
    return texts
}

/// The first `limit` distinct reasons plus the number omitted, so long evidence
/// lists stay scannable without hiding that more exist.
func ilCappedReasonTexts(
    _ reasons: [ILReadinessReason],
    limit: Int
) -> (texts: [String], remaining: Int) {
    let all = ilReasonTexts(reasons)
    guard all.count > limit, limit > 0 else { return (all, 0) }
    return (Array(all.prefix(limit)), all.count - limit)
}

/// Calendar date of an epoch-millisecond instant in the device's time zone.
func ilEpochDateText(_ epochMillis: Int64?) -> String? {
    guard let epochMillis else { return nil }
    let formatter = DateFormatter()
    formatter.locale = .current
    formatter.calendar = .current
    formatter.timeZone = .current
    formatter.dateStyle = .medium
    formatter.timeStyle = .none
    return formatter.string(from: Date(timeIntervalSince1970: TimeInterval(epochMillis) / 1_000.0))
}

/// "Zuletzt heute/gestern/vor N Tagen" for a past load. `nil` stays explicit: the
/// store holds no load, so nothing is interpreted.
func ilPastDayText(_ epochMillis: Int64?, reference: Date = Date()) -> String {
    guard let epochMillis else { return String(localized: "Keine Belastung erfasst") }
    let calendar = Calendar.current
    let then = calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(epochMillis) / 1_000.0))
    let today = calendar.startOfDay(for: reference)
    let days = calendar.dateComponents([.day], from: then, to: today).day ?? 0
    if days <= 0 { return String(localized: "Zuletzt heute") }
    if days == 1 { return String(localized: "Zuletzt gestern") }
    return String(localized: "Zuletzt vor \(days) Tagen")
}

/// Work sets as a factual count. The shared projection reports fractional values
/// because a secondary muscle group counts with half a set.
func ilSetCountText(_ sets: Double) -> String {
    if let whole = Int(exactly: sets) { return ilSetCountText(whole) }
    // A fractional count always takes the plural ("1.5 sets", "1,5 Sätze").
    return String(localized: "\(sets.formatted(.number.precision(.fractionLength(0...1)))) Sätze")
}

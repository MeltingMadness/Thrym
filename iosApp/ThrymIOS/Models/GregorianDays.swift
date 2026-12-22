import Foundation

extension Calendar {
    /// The Gregorian calendar in this calendar's time zone. Day keys (`yyyy-MM-dd`) and epoch days
    /// of the shared core and of backups are Gregorian; a device may show Buddhist, Japanese,
    /// Persian or Islamic years.
    var ilGregorian: Calendar {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = timeZone
        return gregorian
    }
}

/// Finds days that an older version stored with the year of the device's calendar, such as
/// 2569-12-21 for 2026-12-21. The years of the calendars are far apart, so only one kind of them
/// leads to a day the app can have stored; any other day stays as it is. The variants of the Islamic
/// calendar differ by a day or two: the calendar the device uses now is tried first.
enum IOSMisfiledDays {
    private static let calendars: [Calendar.Identifier] = [.buddhist, .japanese, .persian, .islamicUmmAlQura]
    private static let secondsPerDay: TimeInterval = 86_400
    /// 2020-01-01. No version of the app is older.
    private static let firstEpochDay: Int64 = 18_262

    private static let utc: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0) ?? .current
        return calendar
    }()

    /// The day meant by a stored `yyyy-MM-dd` key; nil if nothing is to be corrected.
    static func corrected(
        localDate: String, now: Date = Date(), device: Calendar.Identifier = Calendar.current.identifier
    ) -> String? {
        let parts = localDate.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3,
              let day = corrected(DateComponents(year: parts[0], month: parts[1], day: parts[2]), now: now, device: device)
        else { return nil }
        return ilCurrentLocalDate(day, calendar: utc)
    }

    /// The history of weekly goals ("0:3,20380:4") with its days corrected.
    static func corrected(
        goalHistory: String, now: Date = Date(), device: Calendar.Identifier = Calendar.current.identifier
    ) -> String {
        goalHistory.split(separator: ",").map { entry in
            let parts = entry.split(separator: ":")
            // Day 0 stands for the time before the first change.
            guard parts.count == 2, let epochDay = Int64(parts[0]), epochDay != 0 else { return String(entry) }
            let stored = Date(timeIntervalSince1970: TimeInterval(epochDay) * secondsPerDay)
            guard let day = corrected(utc.dateComponents([.year, .month, .day], from: stored), now: now, device: device) else {
                return String(entry)
            }
            return "\(epochDayOf(day)):\(parts[1])"
        }.joined(separator: ",")
    }

    private static func corrected(_ stored: DateComponents, now: Date, device: Calendar.Identifier) -> Date? {
        guard let asGregorian = utc.date(from: stored), !isPlausible(asGregorian, now: now) else { return nil }
        for identifier in [device] + calendars {
            var calendar = Calendar(identifier: identifier)
            calendar.timeZone = utc.timeZone
            if let day = calendar.date(from: stored), isPlausible(day, now: now) { return day }
        }
        return nil
    }

    private static func isPlausible(_ day: Date, now: Date) -> Bool {
        // A few days of slack for time zones and the start of the week.
        (firstEpochDay...(epochDayOf(now) + 7)).contains(epochDayOf(day))
    }

    private static func epochDayOf(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 / secondsPerDay).rounded(.down))
    }

    // MARK: - Stored data

    /// Corrects the weekly goals in the settings; runs before the settings are read.
    static func repairWeeklyGoalHistory(in defaults: UserDefaults = .standard) {
        let key = "settings.weeklyGoalHistory"
        guard let stored = defaults.string(forKey: key) else { return }
        let repaired = corrected(goalHistory: stored)
        if repaired != stored { defaults.set(repaired, forKey: key) }
    }
}

extension IOSTrainingStore {
    /// Files the check-ins of an older version under their real day. A day that already has a
    /// check-in keeps it, and the old entry stays as well.
    func repairMisfiledCheckIns(now: Date = Date()) async {
        for checkIn in readinessData.checkIns where checkIn.hasAnyAnswer {
            guard let day = IOSMisfiledDays.corrected(localDate: checkIn.localDate, now: now),
                  !readinessData.checkIns.contains(where: { $0.localDate == day }),
                  await upsertCheckIn(
                      localDate: day,
                      sleepQuality: checkIn.sleepQuality,
                      energy: checkIn.energy,
                      stress: checkIn.stress,
                      muscleSoreness: checkIn.muscleSoreness,
                      recordedAtEpochMillis: checkIn.recordedAtEpochMillis
                  )
            else { continue }
            await deleteCheckIn(localDate: checkIn.localDate)
        }
    }
}

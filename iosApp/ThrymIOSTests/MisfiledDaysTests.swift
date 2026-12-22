import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Days an older version stored with the year of the device's calendar.
@MainActor
final class MisfiledDaysTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_797_876_000) // 2026-12-21T18:00:00Z

    func testCheckInDaysOfAnotherCalendarAreCorrected() {
        for stored in ["2569-12-21", "0008-12-21", "1405-09-30", "1448-07-12"] {
            XCTAssertEqual(IOSMisfiledDays.corrected(localDate: stored, now: now), "2026-12-21", stored)
        }
        // Persian months have 31 days where February has 28.
        XCTAssertEqual(IOSMisfiledDays.corrected(localDate: "1405-02-31", now: now), "2026-05-21")
    }

    /// The Islamic calendars differ by a day or two; the one of the device wrote the day.
    func testTheCalendarOfTheDeviceComesFirst() {
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = .gmt
        let identifiers: [Calendar.Identifier] = [.islamicCivil, .islamicTabular, .islamic, .islamicUmmAlQura, .republicOfChina, .buddhist]
        for identifier in identifiers {
            var device = Calendar(identifier: identifier)
            device.timeZone = .gmt
            for offset in 0..<60 {
                let day = now.addingTimeInterval(TimeInterval(-86_400 * offset))
                let parts = device.dateComponents([.year, .month, .day], from: day)
                let stored = String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
                XCTAssertEqual(
                    IOSMisfiledDays.corrected(localDate: stored, now: now, device: identifier),
                    ilCurrentLocalDate(day, calendar: utc), "\(identifier) \(stored)"
                )
            }
        }
        // A device that is back on the Gregorian calendar.
        XCTAssertEqual(IOSMisfiledDays.corrected(localDate: "1448-07-12", now: now, device: .gregorian), "2026-12-21")
        XCTAssertNil(IOSMisfiledDays.corrected(localDate: "2026-12-21", now: now, device: .islamicCivil))
    }

    func testOtherDaysStayAsTheyAre() {
        for stored in ["2026-12-21", "2026-12-24", "2020-01-01", "2018-05-04", "2031-01-01", "1300-01-01", "x"] {
            XCTAssertNil(IOSMisfiledDays.corrected(localDate: stored, now: now), stored)
        }
    }

    func testWeeklyGoalsOfAnotherCalendarAreCorrected() {
        // 2026-12-21 is day 20808; Buddhist 2569-12-21 and Reiwa 0008-12-21 read as Gregorian.
        XCTAssertEqual(IOSMisfiledDays.corrected(goalHistory: "0:3,219135:4", now: now), "0:3,20808:4")
        XCTAssertEqual(IOSMisfiledDays.corrected(goalHistory: "-716253:5,0:3", now: now), "20808:5,0:3")
        XCTAssertEqual(IOSMisfiledDays.corrected(goalHistory: "0:3,20380:4", now: now), "0:3,20380:4")
        XCTAssertEqual(IOSMisfiledDays.corrected(goalHistory: "", now: now), "")
    }

    func testMisfiledCheckInsMoveToTheirRealDay() async throws {
        let store = try await emptyStore()
        for (day, energy) in [("2569-12-20", 2), ("2569-12-21", 3), ("2026-12-21", 5)] {
            let saved = await store.upsertCheckIn(
                localDate: day, sleepQuality: nil, energy: energy, stress: nil, muscleSoreness: [:], recordedAtEpochMillis: 1_000
            )
            XCTAssertTrue(saved, store.errorMessage ?? day)
        }

        await store.repairMisfiledCheckIns(now: now)

        let checkIns = Dictionary(uniqueKeysWithValues: store.readinessData.checkIns.map { ($0.localDate, $0.energy) })
        XCTAssertEqual(checkIns, ["2026-12-20": 2, "2026-12-21": 5, "2569-12-21": 3], "a taken day keeps its check-in")
        XCTAssertEqual(store.readinessData.checkIns.first { $0.localDate == "2026-12-20" }?.recordedAtEpochMillis, 1_000)
    }

    /// The shared store without workouts and plans; the previous content comes back at the end.
    private func emptyStore() async throws -> IOSTrainingStore {
        let store = IOSTrainingStore()
        let previous = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let feature = IosTrainingFeature()
        defer { feature.close() }
        let previousJSON = try XCTUnwrap(feature.currentJson())
        addTeardownBlock { @MainActor in
            let restored = await store.command("backup.import", fields: ["json": previousJSON])
            XCTAssertTrue(restored, store.errorMessage ?? "restore failed")
        }
        let content = ILTrainingData(schemaVersion: previous.schemaVersion, exercises: previous.exercises)
        let json = String(decoding: try JSONEncoder().encode(content), as: UTF8.self)
        let imported = await store.command("backup.import", fields: ["json": json])
        XCTAssertTrue(imported, store.errorMessage ?? "backup.import failed")
        return store
    }
}

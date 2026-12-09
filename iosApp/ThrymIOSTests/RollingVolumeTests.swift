import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// The rolling volume comes from shared through `IosTrainingFeature.rollingVolumeJson`; these
/// tests pin the wire contract and the "no comparison is not 0 %" rule on the Swift side.
final class RollingVolumeTests: XCTestCase {

    /// The live bridge answers with every window in order, decodable by the Swift model, and
    /// "all time" never carries a previous period or a percentage.
    @MainActor
    func testBridgeReturnsEveryWindowForTheCurrentStore() throws {
        let store = IOSTrainingStore()
        let result = try XCTUnwrap(store.rollingVolume(filter: .all), store.rollingVolumeError ?? "kein Ergebnis")

        XCTAssertEqual(result.windows.map(\.range), ILRollingVolumeRange.allCases)
        XCTAssertEqual(result.filter, .all)
        let allTime = try XCTUnwrap(result.window(.allTime))
        XCTAssertEqual(allTime.comparison, .noPreviousPeriod)
        XCTAssertNil(allTime.previousVolumeKg)
        XCTAssertNil(allTime.changePercent)
        XCTAssertNil(allTime.trend)
    }

    @MainActor
    func testBridgeEchoesAMetaPlanFilter() throws {
        let store = IOSTrainingStore()
        let filter = ILRollingVolumeFilter(planId: nil, metaPlanId: 987_654)
        let result = try XCTUnwrap(store.rollingVolume(filter: filter))

        XCTAssertEqual(result.filter, filter)
        // An unknown meta plan has no workouts, so nothing is invented.
        XCTAssertNil(result.firstTrainingDate)
        XCTAssertEqual(result.window(.days30)?.volumeKg, 0)
    }

    func testDecodesAComparedWindowAndAMissingComparison() throws {
        let json = """
        {"generatedAtEpochMillis":1,"timeZoneId":"UTC","today":"2026-09-30",
         "filter":{"planId":3,"metaPlanId":null},"firstTrainingDate":"2026-01-01",
         "windows":[
          {"range":"DAYS_30","startDate":"2026-09-01","endDate":"2026-09-30","coveredDays":30,"weeks":4.2857,
           "volumeKg":10300.0,"perWeekKg":2403.3,"workSets":40,"sessions":8,"containsDeload":false,
           "previousStartDate":"2026-08-02","previousEndDate":"2026-08-31","previousVolumeKg":10000.0,
           "previousPerWeekKg":2333.3,"previousWorkSets":38,"previousContainsDeload":true,
           "comparison":"AVAILABLE","changePercent":3.0,"trend":"STABLE"},
          {"range":"DAYS_60","startDate":"2026-08-02","endDate":"2026-09-30","coveredDays":60,"weeks":8.57,
           "volumeKg":0.0,"perWeekKg":0.0,"workSets":0,"sessions":0,"containsDeload":false,
           "previousStartDate":"2026-06-03","previousEndDate":"2026-08-01","previousVolumeKg":0.0,
           "previousPerWeekKg":0.0,"previousWorkSets":0,"previousContainsDeload":false,
           "comparison":"EMPTY_PREVIOUS_PERIOD","changePercent":null,"trend":null}
         ],
         "planOptions":[{"kind":"META_PLAN","id":5,"name":"Rotation"},{"kind":"PLAN","id":3,"name":"Push"}]}
        """
        let result = try JSONDecoder().decode(ILTrainingRollingVolume.self, from: Data(json.utf8))

        XCTAssertEqual(result.filter, ILRollingVolumeFilter(planId: 3, metaPlanId: nil))
        let compared = try XCTUnwrap(result.window(.days30))
        XCTAssertEqual(compared.trend, .stable)
        XCTAssertEqual(compared.changePercent, 3.0)
        XCTAssertTrue(compared.previousContainsDeload)
        let empty = try XCTUnwrap(result.window(.days60))
        XCTAssertEqual(empty.comparison, .emptyPreviousPeriod)
        XCTAssertNil(empty.changePercent)
        XCTAssertNil(result.window(.allTime))

        XCTAssertEqual(result.planOptions.map(\.filter), [
            ILRollingVolumeFilter(planId: nil, metaPlanId: 5),
            ILRollingVolumeFilter(planId: 3, metaPlanId: nil),
        ])
    }

    /// The stored settings use the Kotlin enum names, so they must never change.
    func testStoredNamesMatchTheSharedEnums() {
        XCTAssertEqual(ILRollingVolumeRange.allCases.map(\.rawValue), ["DAYS_30", "DAYS_60", "DAYS_90", "DAYS_365", "ALL_TIME"])
        XCTAssertEqual(ILRollingVolumeMode.allCases.map(\.rawValue), ["PER_WEEK", "TOTAL", "CHANGE"])
        XCTAssertEqual(ILRollingVolumeRange.allCases.map(\.days), [30, 60, 90, 365, nil])
    }
}

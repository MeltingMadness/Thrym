import Foundation
import XCTest
@testable import ThrymIOS

/// Muscle groups on iOS: one list from `:shared`, one name per group, and the legacy "BEINE"
/// kept wherever stored data still carries it.
final class MuscleGroupsTests: XCTestCase {
    func testSelectableGroupsReplaceLegsWithQuadsAndHamstrings() {
        XCTAssertFalse(ILMuscleGroups.selectable.contains("BEINE"))
        XCTAssertTrue(ILMuscleGroups.selectable.contains("QUADRIZEPS"))
        XCTAssertTrue(ILMuscleGroups.selectable.contains("BEINBIZEPS"))
        XCTAssertEqual(ILMuscleGroups.selectable, ILMuscleGroups.displayOrder.filter { $0 != "BEINE" })
        XCTAssertFalse(ILMuscleGroups.isSelectable("beine"))
        XCTAssertTrue(ILMuscleGroups.isSelectable(" quadrizeps "))
    }

    func testEveryStoredGroupHasADisplayName() {
        for code in ILMuscleGroups.displayOrder {
            XCTAssertNotEqual(ILMuscleGroups.displayName(code), code, code)
        }
        XCTAssertEqual(ILMuscleGroups.displayName("unbekannt"), "unbekannt")
    }

    func testOfferedKeepsALegacyGroupNextToTheLegGroups() throws {
        let offered = ILMuscleGroups.offered(keeping: ["beine"])

        XCTAssertEqual(offered.count, ILMuscleGroups.selectable.count + 1)
        let legs = try XCTUnwrap(offered.firstIndex(of: "BEINE"))
        XCTAssertEqual(offered[legs + 1], "QUADRIZEPS")
        XCTAssertEqual(ILMuscleGroups.offered(keeping: ["BRUST"]), ILMuscleGroups.selectable)
        // A code this build does not know stays at the end instead of being dropped.
        XCTAssertEqual(ILMuscleGroups.offered(keeping: ["ADDUKTOREN"]).last, "ADDUKTOREN")
    }

    func testCheckInPutsPlannedGroupsFirstButOffersNoNewLegacyGroup() {
        let order = ILMuscleGroups.checkInOrder(planned: ["BEINE", "BRUST"], answered: [])

        XCTAssertEqual(order.first, "BRUST")
        XCTAssertFalse(order.contains("BEINE"))
        XCTAssertEqual(Set(order), Set(ILMuscleGroups.selectable))
        XCTAssertEqual(order.count, ILMuscleGroups.selectable.count)
    }

    func testCheckInKeepsALegacyGroupTheStoredCheckInReports() {
        let order = ILMuscleGroups.checkInOrder(planned: ["BEINE", "BRUST"], answered: ["BEINE"])

        XCTAssertEqual(Array(order.prefix(2)), ["BEINE", "BRUST"])
        XCTAssertEqual(order.filter { $0 == "BEINE" }.count, 1)
        XCTAssertEqual(order.count, ILMuscleGroups.selectable.count + 1)
    }

    func testSplitGroupsAreTranslated() throws {
        func text(_ key: String.LocalizationValue, _ language: String) throws -> String {
            let path = try XCTUnwrap(Bundle.main.path(forResource: language, ofType: "lproj"))
            return String(localized: key, bundle: try XCTUnwrap(Bundle(path: path)), locale: Locale(identifier: language))
        }
        XCTAssertEqual(try text("Quadrizeps", "en"), "Quads")
        XCTAssertEqual(try text("Beinbizeps", "en"), "Hamstrings")
        XCTAssertEqual(try text("Quadrizeps", "de"), "Quadrizeps")
        XCTAssertEqual(try text("Beinbizeps", "de"), "Beinbizeps")
    }
}

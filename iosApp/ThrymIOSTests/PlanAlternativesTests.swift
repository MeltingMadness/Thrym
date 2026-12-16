import Foundation
import Shared
import XCTest
@testable import ThrymIOS

/// Alternatives of a plan exercise in the plan editor: the pure rules, the draft and the strict
/// `plan.save` bridge.
final class PlanAlternativesTests: XCTestCase {
    private let bench = ILExercise(id: 1, name: "Bankdrücken", category: "LANGHANTEL")
    private let dumbbellBench = ILExercise(id: 2, name: "Kurzhantel-Bankdrücken", category: "KURZHANTEL")
    private let incline = ILExercise(id: 3, name: "Schrägbank", category: "LANGHANTEL", isArchived: true)
    private let running = ILExercise(id: 4, name: "Laufen", category: "CARDIO")
    private var all: [ILExercise] { [bench, dumbbellBench, incline, running] }

    // MARK: - Rules

    func testOfferedKeepsSameKindWithoutOwnAndArchived() {
        XCTAssertTrue(running.isCardio)
        XCTAssertEqual(IOSPlanAlternatives.offered(for: 1, isCardio: false, in: all).map(\.id), [2])
        XCTAssertEqual(IOSPlanAlternatives.offered(for: 4, isCardio: true, in: all).map(\.id), [])
    }

    func testAddingAppendsInPickOrderWithoutDuplicatesOwnOrOtherKind() {
        XCTAssertEqual(
            IOSPlanAlternatives.adding([dumbbellBench, bench, running, dumbbellBench], to: [5], exerciseID: 1, isCardio: false),
            [5, 2]
        )
        XCTAssertEqual(IOSPlanAlternatives.adding([dumbbellBench], to: [2], exerciseID: 1, isCardio: false), [2])
        XCTAssertEqual(IOSPlanAlternatives.adding([incline], to: [], exerciseID: 1, isCardio: false), [])
    }

    func testSanitizedKeepsOrderAndArchivedDropsOwnAndDuplicates() {
        XCTAssertEqual(IOSPlanAlternatives.sanitized([3, 2, 1, 3], exerciseID: 1), [3, 2])
    }

    func testChipsFollowStoredOrderAndMarkArchived() {
        XCTAssertEqual(
            IOSPlanAlternatives.chips([3, 2], exercises: all),
            [
                IOSPlanAlternativeChip(id: 3, name: incline.displayName, isArchived: true),
                IOSPlanAlternativeChip(id: 2, name: dumbbellBench.displayName, isArchived: false),
            ]
        )
        XCTAssertEqual(
            IOSPlanAlternatives.chips([99], exercises: all),
            [IOSPlanAlternativeChip(id: 99, name: String(localized: "Übung nicht gefunden (ID \(Int64(99)))"), isArchived: false)]
        )
    }
}

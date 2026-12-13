import Shared
import XCTest
@testable import ThrymIOS

/// Adding a template through the bridge. What a template becomes is tested in `:shared`.
@MainActor
final class PlanTemplateBridgeTests: XCTestCase {
    private func makeStore() throws -> IOSTrainingStore {
        let store = IOSTrainingStore()
        let before = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let planIDs = Set(before.trainingPlans.map(\.id))
        let metaPlanIDs = Set(before.metaTrainingPlans.map(\.id))
        addTeardownBlock { @MainActor in
            for metaPlan in store.data?.metaTrainingPlans ?? [] where !metaPlanIDs.contains(metaPlan.id) {
                _ = await store.deleteMetaPlan(id: metaPlan.id, withPlans: true)
            }
            for plan in store.data?.trainingPlans ?? [] where !planIDs.contains(plan.id) {
                _ = await store.command("plan.delete", fields: ["id": plan.id])
            }
        }
        return store
    }

    func testTemplateBecomesAMetaPlanAndReportsItsStoredTitle() async throws {
        let store = try makeStore()
        let template = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: "fuenf_mal_fuenf"))
        let title = "XCTest \(UUID().uuidString)"
        let days = ["workout_a": "Workout A", "workout_b": "Workout B"]
        XCTAssertEqual(Set(template.workouts.map(\.dayCode)), Set(days.keys))

        let added = await store.installPlanTemplate(id: template.id, title: title, dayNames: days, unitSystem: "METRIC")
        let first = try XCTUnwrap(added, store.errorMessage ?? "not installed")
        XCTAssertEqual(first.title, title)
        let data = try XCTUnwrap(store.data)
        let items = data.metaPlanItems.filter { $0.metaPlanId == first.metaPlanID }.sorted { $0.orderIndex < $1.orderIndex }
        XCTAssertEqual(
            items.map { item in data.trainingPlans.first { $0.id == item.trainingPlanId }?.name },
            ["\(title) · Workout A", "\(title) · Workout B"]
        )
        XCTAssertEqual(items.first?.trainingPlanId, first.planID)

        let names = PlanTemplateNames(title: title, days: days)
        let existing = data.metaTrainingPlans.map(\.name) + data.trainingPlans.map(\.name)
        XCTAssertTrue(PlanTemplateInstaller.shared.isTitleTaken(template: template, names: names, existingNames: existing))
        let again = await store.installPlanTemplate(id: template.id, title: title, dayNames: days, unitSystem: "METRIC")
        XCTAssertEqual(again?.title, "\(title) (2)")
    }

    func testTemplateWithOneWorkoutBecomesAPlan() async throws {
        let store = try makeStore()

        let added = await store.installPlanTemplate(
            id: "bodyweight", title: "XCTest \(UUID().uuidString)", dayNames: [:], unitSystem: "IMPERIAL"
        )

        let plan = try XCTUnwrap(added, store.errorMessage ?? "not installed")
        XCTAssertNil(plan.metaPlanID)
        XCTAssertEqual(store.data?.trainingPlans.first { $0.id == plan.planID }?.name, plan.title)
        XCTAssertEqual(store.data?.planExercises.filter { $0.planId == plan.planID }.count, 9)
    }

    func testAnUnknownTemplateChangesNothing() async throws {
        let store = try makeStore()
        let before = store.data?.trainingPlans.count

        let added = await store.installPlanTemplate(id: "unknown", title: "X", dayNames: [:], unitSystem: "METRIC")

        XCTAssertNil(added)
        XCTAssertNotNil(store.errorMessage)
        XCTAssertEqual(store.data?.trainingPlans.count, before)
    }
}

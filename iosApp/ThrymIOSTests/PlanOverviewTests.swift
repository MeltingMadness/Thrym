import XCTest
@testable import ThrymIOS

/// Where a plan appears (among the plans or in its meta-plans), which workout a meta-plan starts
/// next, and what can be deleted along with a meta-plan.
final class PlanOverviewTests: XCTestCase {
    private func plan(_ id: Int64, _ name: String) -> ILTrainingPlan { ILTrainingPlan(id: id, name: name) }

    private func item(_ id: Int64, meta: Int64, plan: Int64, order: Int) -> ILMetaPlanItem {
        ILMetaPlanItem(id: id, metaPlanId: meta, trainingPlanId: plan, orderIndex: order)
    }

    /// "PPL" holds Beine, Push, Pull, Push again and a plan that no longer exists. Push is also in
    /// "Alternativ"; "Leer" has no workouts.
    private var data: ILTrainingData {
        ILTrainingData(
            trainingPlans: [plan(1, "PPL · Push"), plan(2, "PPL · Pull"), plan(3, "PPL · Beine"), plan(4, "Zirkel"), plan(5, "Arme")],
            metaTrainingPlans: [
                ILMetaTrainingPlan(id: 10, name: "PPL"),
                ILMetaTrainingPlan(id: 11, name: "Alternativ"),
                ILMetaTrainingPlan(id: 12, name: "Leer")
            ],
            metaPlanItems: [
                item(1, meta: 10, plan: 1, order: 1),
                item(2, meta: 10, plan: 2, order: 2),
                item(3, meta: 10, plan: 3, order: 0),
                item(4, meta: 10, plan: 1, order: 3),
                item(5, meta: 10, plan: 99, order: 4),
                item(6, meta: 11, plan: 1, order: 0)
            ]
        )
    }

    private func suggestion(meta: Int64, next: Int64) -> ILMetaRotationSuggestion {
        ILMetaRotationSuggestion(
            metaPlanId: meta, metaPlanName: "", nextTrainingPlanId: next, nextTrainingPlanName: "",
            orderedTrainingPlanIds: [next], canSkip: true
        )
    }

    private func entry(_ id: Int64, in overview: IOSPlanOverview) throws -> IOSMetaPlanEntry {
        try XCTUnwrap(overview.metaPlans.first { $0.id == id })
    }

    func testPlansInMetaPlansAreOnlyCountedInThePlanList() {
        let overview = IOSPlanOverview(data: data, suggestions: [])

        XCTAssertEqual(overview.freePlans.map(\.name), ["Arme", "Zirkel"])
        XCTAssertEqual(overview.memberPlanCount, 3)
        XCTAssertEqual(overview.metaPlans.map(\.plan.name), ["Alternativ", "Leer", "PPL"])
        XCTAssertEqual(IOSPlanOverview(data: nil, suggestions: []).memberPlanCount, 0)
    }

    func testMetaPlanKeepsItsOrderAndStartsTheSuggestedWorkout() throws {
        let overview = IOSPlanOverview(data: data, suggestions: [suggestion(meta: 11, next: 1), suggestion(meta: 10, next: 2)])
        let ppl = try entry(10, in: overview)

        XCTAssertEqual(ppl.workouts.map(\.id), [3, 1, 2])
        XCTAssertEqual(ppl.next?.id, 2)
        XCTAssertEqual(ppl.title(of: ppl.workouts[0]), "Beine")
        XCTAssertNil(try entry(12, in: overview).next)
    }

    func testOnlyWorkoutsOfNoOtherMetaPlanCanBeDeletedAlong() throws {
        let overview = IOSPlanOverview(data: data, suggestions: [])

        XCTAssertEqual(try entry(10, in: overview).exclusiveCount, 2)
        XCTAssertEqual(try entry(11, in: overview).exclusiveCount, 0)
        XCTAssertEqual(try entry(12, in: overview).exclusiveCount, 0)
    }

    func testDeletingAWorkoutNamesEveryRotationItIsIn() throws {
        let overview = IOSPlanOverview(data: data, suggestions: [])
        let hint = try XCTUnwrap(overview.rotationDeleteHint(planID: 1))

        XCTAssertTrue(hint.contains("PPL"), hint)
        XCTAssertTrue(hint.contains("Alternativ"), hint)
        XCTAssertNil(overview.rotationDeleteHint(planID: 4))
    }

    /// Push is also in "Alternativ", so only Pull and Beine return to the plans.
    func testDeleteTextCountsOnlyTheWorkoutsThatReturnToThePlans() throws {
        let overview = IOSPlanOverview(data: data, suggestions: [])
        let returning = String(localized: "Löschst du nur den Meta-Plan, stehen \(2) Workouts danach unter „Pläne“.")
        let returningPrefix = try XCTUnwrap(returning.components(separatedBy: "2").first)

        XCTAssertTrue(try entry(10, in: overview).deleteMessage.hasPrefix(returning))
        XCTAssertFalse(try entry(11, in: overview).deleteMessage.hasPrefix(returningPrefix))
    }

    func testOnlyASingleMetaPlanStartsUnfoldedAndTheUserDecides() {
        let all = IOSPlanOverview(data: data, suggestions: []).metaPlans
        let single = Array(all.prefix(1))
        var expansion = IOSMetaPlanExpansion()

        XCTAssertTrue(expansion.isExpanded(single[0], of: single))
        XCTAssertFalse(all.contains { expansion.isExpanded($0, of: all) })

        expansion.toggle(single[0], of: single)
        XCTAssertFalse(expansion.isExpanded(single[0], of: single))

        expansion.toggle(all[1], of: all)
        XCTAssertEqual(all.filter { expansion.isExpanded($0, of: all) }.map(\.id), [all[1].id])

        // An added template is unfolded, whatever the fold of the others is.
        expansion.expand(all[2])
        expansion.expand(all[2])
        XCTAssertEqual(all.filter { expansion.isExpanded($0, of: all) }.map(\.id), [all[1].id, all[2].id])
    }

    func testNewMetaPlanWithAReusedIDDoesNotInheritTheFold() {
        func only(createdAt: Int64) -> [IOSMetaPlanEntry] {
            IOSPlanOverview(
                data: ILTrainingData(metaTrainingPlans: [ILMetaTrainingPlan(id: 1, name: "PPL", createdAt: createdAt)]),
                suggestions: []
            ).metaPlans
        }
        let deleted = only(createdAt: 1_000)
        let new = only(createdAt: 2_000)
        var expansion = IOSMetaPlanExpansion()

        expansion.toggle(deleted[0], of: deleted)
        XCTAssertFalse(expansion.isExpanded(deleted[0], of: deleted))
        XCTAssertTrue(expansion.isExpanded(new[0], of: new))
    }

    /// "Rotation starten" in the editor stores a changed order and then starts the next workout, so
    /// the overview has to follow the new order as soon as the save returns.
    @MainActor
    func testSavedOrderDecidesTheNextWorkoutAtOnce() async throws {
        let store = IOSTrainingStore()
        let before = try XCTUnwrap(store.data, "The shared store must be bootstrapped in the host app")
        let planIDs = Set(before.trainingPlans.map(\.id))
        let metaPlanIDs = Set(before.metaTrainingPlans.map(\.id))
        addTeardownBlock { @MainActor in
            for metaPlan in store.data?.metaTrainingPlans ?? [] where !metaPlanIDs.contains(metaPlan.id) {
                _ = await store.deleteMetaPlan(id: metaPlan.id, withPlans: false)
            }
            for plan in store.data?.trainingPlans ?? [] where !planIDs.contains(plan.id) {
                _ = await store.command("plan.delete", fields: ["id": plan.id])
            }
        }

        for name in ["Test Push", "Test Beine"] {
            let saved = await store.savePlan(ILTrainingPlan(name: name), exercises: [])
            XCTAssertTrue(saved, store.errorMessage ?? "plan.save failed")
        }
        let plans = try XCTUnwrap(store.data).trainingPlans.filter { !planIDs.contains($0.id) }.sorted { $0.id < $1.id }
        XCTAssertEqual(plans.count, 2)
        func items(_ order: [ILTrainingPlan]) -> [ILMetaPlanItem] {
            order.enumerated().map { ILMetaPlanItem(trainingPlanId: $1.id, orderIndex: $0) }
        }

        let created = await store.saveMetaPlan(ILMetaTrainingPlan(name: "Test PPL"), items: items(plans))
        XCTAssertTrue(created, store.errorMessage ?? "metaplan.save failed")
        let metaPlan = try XCTUnwrap(store.data?.metaTrainingPlans.first { !metaPlanIDs.contains($0.id) })
        XCTAssertEqual(try entry(metaPlan.id, in: store.planOverview).next?.id, plans[0].id)

        let reordered = await store.saveMetaPlan(metaPlan, items: items(plans.reversed()))
        XCTAssertTrue(reordered, store.errorMessage ?? "metaplan.save failed")
        XCTAssertEqual(try entry(metaPlan.id, in: store.planOverview).next?.id, plans[1].id)
    }
}

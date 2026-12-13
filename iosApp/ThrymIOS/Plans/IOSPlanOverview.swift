import Foundation
import Shared

/// One meta-plan with its workouts, as the plans tab and the training start show it.
struct IOSMetaPlanEntry: Identifiable, Equatable {
    let plan: ILMetaTrainingPlan
    /// Existing workouts in the order of the meta-plan; a repeated workout appears once.
    let workouts: [ILTrainingPlan]
    /// The workout the rotation suggests; nil only without workouts.
    let next: ILTrainingPlan?
    /// Workouts no other meta-plan uses. Only these can be deleted along with the meta-plan.
    let exclusiveCount: Int

    var id: Int64 { plan.id }

    /// "PPL · Push" is "Push" inside the meta-plan "PPL".
    func title(of workout: ILTrainingPlan) -> String {
        MetaPlanNames.shared.subPlanTitle(planName: workout.name, metaPlanName: plan.name)
    }

    /// "3 Workouts · Als Nächstes: Pull"
    var summary: String {
        let count = String(localized: "\(workouts.count) Workouts")
        guard let next else { return count }
        return [count, String(localized: "Als Nächstes: \(title(of: next))")].joined(separator: " · ")
    }

    /// What deleting the meta-plan does to its workouts and to the history.
    var deleteMessage: String {
        var sentences: [String] = []
        if exclusiveCount > 0 {
            sentences.append(String(localized: "Löschst du nur den Meta-Plan, stehen \(exclusiveCount) Workouts danach unter „Pläne“."))
        }
        let sharedCount = workouts.count - exclusiveCount
        if sharedCount > 0 {
            sentences.append(String(localized: "\(sharedCount) Pläne bleiben auf jeden Fall, weil sie auch in anderen Meta-Plänen stecken."))
        }
        sentences.append(String(localized: "Dein Trainingsverlauf bleibt erhalten."))
        return sentences.joined(separator: " ")
    }
}

/// Plans and meta-plans split the way the lists show them: a plan that is in a meta-plan appears
/// there and not among the plans. Derived from the meta-plan items, nothing of it is stored.
struct IOSPlanOverview: Equatable {
    /// Plans that are in no meta-plan, by name.
    let freePlans: [ILTrainingPlan]
    /// Plans left out of `freePlans` because they are in a meta-plan.
    let memberPlanCount: Int
    /// Every meta-plan by name, also one without workouts.
    let metaPlans: [IOSMetaPlanEntry]

    init(data: ILTrainingData?, suggestions: [ILMetaRotationSuggestion]) {
        let plans = data?.trainingPlans ?? []
        let plansByID = Dictionary(plans.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let nextPlanIDs = Dictionary(
            suggestions.map { ($0.metaPlanId, $0.nextTrainingPlanId) },
            uniquingKeysWith: { first, _ in first }
        )
        let members = (data?.metaPlanItems ?? [])
            .filter { plansByID[$0.trainingPlanId] != nil }
            .sorted { ($0.orderIndex, $0.id) < ($1.orderIndex, $1.id) }
            .map { MetaPlanMember(metaPlanId: $0.metaPlanId, trainingPlanId: $0.trainingPlanId) }
        let membership = MetaPlanMembership.shared
        let memberIDs = Set(membership.memberPlanIds(members: members).map(\.int64Value))

        freePlans = plans
            .filter { !memberIDs.contains($0.id) }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        memberPlanCount = memberIDs.count
        metaPlans = (data?.metaTrainingPlans ?? [])
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
            .map { metaPlan in
                let workouts = membership.planIdsOf(metaPlanId: metaPlan.id, members: members)
                    .compactMap { plansByID[$0.int64Value] }
                return IOSMetaPlanEntry(
                    plan: metaPlan,
                    workouts: workouts,
                    next: workouts.first { $0.id == nextPlanIDs[metaPlan.id] } ?? workouts.first,
                    exclusiveCount: membership.exclusivePlanIds(metaPlanId: metaPlan.id, members: members).count
                )
            }
    }

    /// Says from which rotations a plan disappears when it is deleted; nil if it is in none.
    func rotationDeleteHint(planID: Int64) -> String? {
        let names = metaPlans
            .filter { entry in entry.workouts.contains { $0.id == planID } }
            .map(\.plan.name)
        guard !names.isEmpty else { return nil }
        return String(localized: "Das Workout verschwindet auch aus der Rotation von \(names.formatted(.list(type: .and))).")
    }
}

/// Which meta-plans are unfolded. All start folded, except a single one, which is open until the
/// user folds it.
struct IOSMetaPlanExpansion: Equatable {
    /// The store gives the id of a deleted meta-plan to the next new one; the creation time tells
    /// them apart, so a new meta-plan does not inherit the choice.
    private struct Key: Hashable {
        let id: Int64
        let createdAt: Int64

        init(_ entry: IOSMetaPlanEntry) {
            id = entry.plan.id
            createdAt = entry.plan.createdAt
        }
    }

    private var chosen: [Key: Bool] = [:]

    func isExpanded(_ entry: IOSMetaPlanEntry, of metaPlans: [IOSMetaPlanEntry]) -> Bool {
        chosen[Key(entry)] ?? (metaPlans.count == 1)
    }

    mutating func toggle(_ entry: IOSMetaPlanEntry, of metaPlans: [IOSMetaPlanEntry]) {
        chosen[Key(entry)] = !isExpanded(entry, of: metaPlans)
    }

    mutating func expand(_ entry: IOSMetaPlanEntry) {
        chosen[Key(entry)] = true
    }
}

extension IOSTrainingStore {
    var planOverview: IOSPlanOverview {
        IOSPlanOverview(data: data, suggestions: analytics?.metaRotationSuggestions ?? [])
    }

    /// Starts a workout of a meta-plan. The rotation only advances and the session only gets
    /// targets when both ids are passed, so every start from a meta-plan goes through here.
    func requestWorkoutStart(
        _ workout: ILTrainingPlan,
        of metaPlan: ILMetaTrainingPlan,
        host: IOSWorkoutStartRequest.Host = .root
    ) async -> IOSWorkoutStartOutcome {
        await requestWorkoutStart(name: workout.name, planId: workout.id, metaPlanId: metaPlan.id, host: host)
    }

    /// Deletes a meta-plan, with `withPlans` also the plans no other meta-plan uses.
    @discardableResult
    func deleteMetaPlan(id: Int64, withPlans: Bool) async -> Bool {
        await command("metaplan.delete", fields: ["id": id, "deletePlans": withPlans])
    }
}

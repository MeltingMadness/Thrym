import Foundation

/// Swift transport representation of `shared.analytics.TrainingRollingVolume`.
///
/// Shared computes every window, the comparison and the trend. Missing comparisons stay
/// `nil` here, so a period without a predecessor can never turn into a fabricated 0 %.
struct ILTrainingRollingVolume: Codable, Equatable, Sendable {
    var generatedAtEpochMillis: Int64
    var timeZoneId: String
    var today: String
    var filter: ILRollingVolumeFilter
    var firstTrainingDate: String?
    var windows: [ILRollingVolumeWindow]
    var planOptions: [ILRollingVolumePlanOption]

    func window(_ range: ILRollingVolumeRange) -> ILRollingVolumeWindow? {
        windows.first { $0.range == range }
    }
}

struct ILRollingVolumeWindow: Codable, Equatable, Sendable {
    var range: ILRollingVolumeRange
    var startDate: String?
    var endDate: String
    var coveredDays: Int
    var weeks: Double
    var volumeKg: Double
    var perWeekKg: Double
    var workSets: Int
    var sessions: Int
    var containsDeload: Bool
    var previousStartDate: String?
    var previousEndDate: String?
    var previousVolumeKg: Double?
    var previousPerWeekKg: Double?
    var previousWorkSets: Int?
    var previousContainsDeload: Bool
    var comparison: ILRollingVolumeComparison
    var changePercent: Double?
    var trend: ILRollingVolumeTrend?
}

/// The stored names are the Kotlin enum constants; never rename them.
enum ILRollingVolumeRange: String, Codable, CaseIterable, Identifiable, Sendable {
    case days30 = "DAYS_30"
    case days60 = "DAYS_60"
    case days90 = "DAYS_90"
    case days365 = "DAYS_365"
    case allTime = "ALL_TIME"

    var id: String { rawValue }

    /// Length in days; `nil` for all time.
    var days: Int? {
        switch self {
        case .days30: return 30
        case .days60: return 60
        case .days90: return 90
        case .days365: return 365
        case .allTime: return nil
        }
    }
}

/// The card's main figure. A local display choice in `UserDefaults`, not part of the backup.
enum ILRollingVolumeMode: String, CaseIterable, Identifiable, Sendable {
    case perWeek = "PER_WEEK"
    case total = "TOTAL"
    case change = "CHANGE"

    var id: String { rawValue }
}

enum ILRollingVolumeTrend: String, Codable, Sendable {
    case up = "UP"
    case stable = "STABLE"
    case down = "DOWN"
}

enum ILRollingVolumeComparison: String, Codable, Sendable {
    case available = "AVAILABLE"
    case noPreviousPeriod = "NO_PREVIOUS_PERIOD"
    case incompleteHistory = "INCOMPLETE_HISTORY"
    case emptyPreviousPeriod = "EMPTY_PREVIOUS_PERIOD"
}

enum ILRollingVolumePlanKind: String, Codable, Sendable {
    case plan = "PLAN"
    case metaPlan = "META_PLAN"
}

/// All workouts, one plan (`session.planId`) or one meta plan (`session.metaPlanId`).
struct ILRollingVolumeFilter: Codable, Hashable, Sendable {
    var planId: Int64?
    var metaPlanId: Int64?

    static let all = ILRollingVolumeFilter(planId: nil, metaPlanId: nil)
}

struct ILRollingVolumePlanOption: Codable, Hashable, Identifiable, Sendable {
    var kind: ILRollingVolumePlanKind
    var id: Int64
    var name: String

    var filter: ILRollingVolumeFilter {
        switch kind {
        case .plan: return ILRollingVolumeFilter(planId: id, metaPlanId: nil)
        case .metaPlan: return ILRollingVolumeFilter(planId: nil, metaPlanId: id)
        }
    }

    /// Meta plans carry a suffix so a plan and a meta plan with the same name stay apart.
    var displayName: String {
        switch kind {
        case .plan: return name
        case .metaPlan: return String(localized: "\(name) (Meta-Plan)")
        }
    }
}

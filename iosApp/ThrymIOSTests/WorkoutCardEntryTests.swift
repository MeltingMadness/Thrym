import SwiftUI
import UIKit
import XCTest
@testable import ThrymIOS

/// The open entry of the real workout cards: hosts a card in a window, changes its row the way the
/// store does and reads the text fields.
@MainActor
final class WorkoutCardEntryTests: XCTestCase {
    private enum Style: CaseIterable { case detailedGlass, detailedEmber, simple }

    private let barbell = ILExercise(id: 1, name: "Bankdrücken (Langhantel)", category: "LANGHANTEL")
    private let dumbbell = ILExercise(id: 2, name: "Bankdrücken (Kurzhantel)", category: "KURZHANTEL")
    private let treadmill = ILExercise(id: 3, name: "Laufband", category: "CARDIO")
    private let rower = ILExercise(id: 4, name: "Rudergerät", category: "CARDIO")
    private var window: UIWindow?

    override func tearDown() async throws {
        window?.isHidden = true
        window = nil
        try await super.tearDown()
    }

    // MARK: Exercise replaced

    func testAReplacedExerciseStartsWithItsOwnValues() async throws {
        for style in Style.allCases {
            let model = CardModel(row())
            try await show(model, style: style)
            XCTAssertEqual(texts, ["80", "8"], "\(style)")

            model.row = row(replacement: dumbbell)
            try await settle()
            XCTAssertEqual(texts, ["30", "8"], "\(style)")

            model.row = row()
            try await settle()
            XCTAssertEqual(texts, ["80", "8"], "\(style), back to the planned exercise")

            model.row = row(replacement: dumbbell, countsForHistory: false)
            try await settle()
            XCTAssertEqual(texts, ["", ""], "\(style), kept apart")
        }
    }

    func testTypedValuesDoNotMoveOnToTheReplacement() async throws {
        for style in Style.allCases {
            let model = CardModel(row())
            try await show(model, style: style)
            try await type("85", into: 0)
            XCTAssertEqual(texts, ["85", "8"], "\(style)")

            model.replace(with: row(replacement: dumbbell))
            try await settle()
            XCTAssertEqual(texts, ["30", "8"], "\(style)")
        }
    }

    func testATypedCardioBlockDoesNotMoveOnToTheReplacement() async throws {
        let model = CardModel(row(planned: treadmill))
        try await show(model, style: .detailedGlass)
        let untouched = texts
        try await type("30", into: 0)
        XCTAssertNotEqual(texts, untouched)

        model.replace(with: row(planned: treadmill, replacement: rower))
        try await settle()
        XCTAssertEqual(texts, untouched)
    }

    // MARK: Prefill changed

    func testTheNextSetFollowsACorrectedEarlierSet() async throws {
        for style in Style.allCases {
            let model = CardModel(row(sets: [loggedSet(weightKg: 800)]))
            try await show(model, style: style)
            XCTAssertEqual(texts, ["800", "8"], "\(style)")

            model.row = row(sets: [loggedSet(weightKg: 80, reps: 6)])
            try await settle()
            XCTAssertEqual(texts, ["80", "6"], "\(style)")

            // What was typed stays, the untouched field follows.
            try await type("5", into: 1)
            model.row = row(sets: [loggedSet(weightKg: 82.5, reps: 6)])
            try await settle()
            XCTAssertEqual(texts, [IOSNumber.format(82.5), "5"], "\(style)")
        }
    }

    func testTheOpenSetFollowsTheDeloadMode() async throws {
        for style in Style.allCases {
            let model = CardModel(row())
            try await show(model, style: style)
            XCTAssertEqual(texts.first, "80", "\(style)")

            let deload = row(deloadMode: "REDUCE_INTENSITY_BY_15_PERCENT")
            XCTAssertLessThan(deload.defaultWeightKg, 80)
            model.row = deload
            try await settle()
            XCTAssertEqual(texts.first, IOSNumber.format(deload.defaultWeightKg), "\(style)")
        }
    }

    // MARK: Set sheet

    /// 185 lb are stored as 83.9145… kg. The sheet rounded those to 83.91 kg first and showed 184.99.
    func testTheSetSheetShowsThePoundsThatWereEntered() async throws {
        let settings = IOSSettingsViewModel()
        // The stored settings arrive once more after the start.
        try await settle()
        settings.state.unitSystem = "IMPERIAL"
        for style in ["DETAILED", "SIMPLE"] {
            settings.state.workoutLoggingStyle = style
            for pounds in [185, 45, 102.5] {
                let stored = try XCTUnwrap(IOSWeightEntry(assistance: false).kilograms(entered: pounds, unitSystem: "IMPERIAL"))
                let set = loggedSet(weightKg: stored)
                let context = IOSWorkoutSetEditorContext(
                    id: "set-1", sessionID: 1, row: row(sets: [set]), existingSet: set, defaultSetType: .normal
                )
                try await show(IOSWorkoutSetEditor(context: context, onSave: { _, _ in true }).environmentObject(settings))
                XCTAssertTrue(texts.contains(IOSNumber.format(pounds)), "\(style): \(texts)")
            }
        }
    }

    /// 80 kg are shown as 176.37 lb. Logged untouched they stay 80 kg, a typed value is converted.
    func testAnUntouchedPrefillInPoundsKeepsItsKilograms() throws {
        let row = row()
        let shown = row.entryWeightText(unitSystem: "IMPERIAL")
        XCTAssertEqual(row.weightEntry.kilograms(text: shown, unitSystem: "IMPERIAL"), 80)
        let typed = try XCTUnwrap(row.weightEntry.kilograms(text: "180", unitSystem: "IMPERIAL"))
        XCTAssertEqual(typed, 180 / 2.2046226218, accuracy: 0.001)
    }

    // MARK: Helpers

    private func loggedSet(weightKg: Double, reps: Int = 8) -> ILWorkoutSet {
        ILWorkoutSet(
            id: 1, sessionId: 1, exerciseId: barbell.id, setNumber: 1, reps: reps, weightKg: weightKg,
            setType: "NORMAL", completedAt: 5_100, planTargetSnapshotId: 7
        )
    }

    /// Slot 7 of a plan workout: 3 × 8 with 80 kg. The dumbbell exercise was last done with 30 kg.
    private func row(
        planned: ILExercise? = nil,
        replacement: ILExercise? = nil,
        countsForHistory: Bool = true,
        sets: [ILWorkoutSet] = [],
        setTargets: [ILPlannedSet] = [],
        deloadMode: String = "NONE"
    ) -> IOSWorkoutExerciseRow {
        let planned = planned ?? barbell
        let session = ILWorkoutSession(id: 1, startTime: 5_000, planId: 9)
        let earlier = ILWorkoutSession(id: 50, startTime: 1_000, endTime: 1_500, planId: 9)
        let slot = ILWorkoutPlanTarget(
            id: 7, sessionId: 1, planId: 9, exerciseId: planned.id,
            target: ILProgressionTarget(sets: 3, reps: 8, weightKg: planned.isCardio ? 0 : 80),
            setTargets: setTargets,
            replacementExerciseId: replacement?.id, replacementCountsForHistory: replacement.map { _ in countsForHistory }
        )
        let last = ILWorkoutSet(id: 500, sessionId: 50, exerciseId: dumbbell.id, setNumber: 1, reps: 12, weightKg: 30, completedAt: 1_100)
        return IOSWorkoutScreen.exerciseRows(
            session: session,
            data: ILTrainingData(
                exercises: [barbell, dumbbell, treadmill, rower], workoutSessions: [earlier, session],
                workoutSets: [last] + sets, workoutPlanTargets: [slot]
            ),
            addedAdHocIDs: [], deloadMode: deloadMode, sharesHistory: true, unitSystem: "METRIC", intensitySystem: "OFF"
        )[0]
    }

    private func show(_ model: CardModel, style: Style) async throws {
        try await show(
            CardHost(model: model, isSimple: style == .simple)
                .environmentObject(IOSSettingsViewModel())
                .environment(\.thrymAppearance, style == .detailedEmber ? .ember : .liquidGlass)
        )
    }

    private func show(_ view: some View) async throws {
        window?.isHidden = true
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.rootViewController = UIHostingController(rootView: view)
        window.makeKeyAndVisible()
        self.window = window
        try await settle()
    }

    private func settle() async throws { try await Task.sleep(for: .milliseconds(500)) }

    private var fields: [UITextField] {
        func all(in view: UIView) -> [UITextField] {
            (view as? UITextField).map { [$0] } ?? view.subviews.flatMap(all(in:))
        }
        return window.map(all(in:)) ?? []
    }

    private var texts: [String] { fields.map { $0.text ?? "" } }

    private func type(_ text: String, into index: Int) async throws {
        let field = try XCTUnwrap(fields.indices.contains(index) ? fields[index] : nil)
        field.becomeFirstResponder()
        try await settle()
        field.selectAll(nil)
        field.insertText(text)
        try await settle()
        field.resignFirstResponder()
        try await settle()
    }
}

@MainActor
private final class CardModel: ObservableObject {
    @Published var row: IOSWorkoutExerciseRow
    let drafts = IOSWorkoutEntryDrafts()

    init(_ row: IOSWorkoutExerciseRow) { self.row = row }

    /// What the workout screen does after "Übung ersetzen".
    func replace(with row: IOSWorkoutExerciseRow) {
        self.row = row
        drafts.remove(rowID: row.id, sessionID: 1)
    }
}

private struct CardHost: View {
    @ObservedObject var model: CardModel
    let isSimple: Bool
    @State private var tapGuard = IOSWorkoutLogTapGuard()

    var body: some View {
        ScrollView {
            // As in the workout: the card's identity is its row.
            ForEach([model.row]) { row in
                if row.isCardio {
                    IOSWorkoutCardioCard(
                        row: row, unitSystem: "METRIC", sessionID: 1, isSimple: isSimple,
                        tapGuard: tapGuard, drafts: model.drafts,
                        onAddBlock: {}, onEditSet: { _ in }, onDeleteSet: { _ in }, onSaveSet: { _, _ in true }
                    )
                } else if isSimple {
                    IOSWorkoutSimpleCard(
                        row: row, unitSystem: "METRIC", intensitySystem: "OFF", sessionID: 1, setBadges: [:],
                        tapGuard: tapGuard, drafts: model.drafts,
                        onAddSet: { _ in }, onEditSet: { _ in }, onDeleteSet: { _ in }, onSaveSet: { _, _ in true }
                    )
                } else {
                    IOSWorkoutExerciseCard(
                        row: row, unitSystem: "METRIC", intensitySystem: "OFF",
                        onAddSet: {}, onApplyCoachWeight: { _ in }, onEditSet: { _ in }, onDeleteSet: { _ in },
                        sessionID: 1, onSaveSet: { _, _ in true }
                    )
                }
            }
        }
    }
}

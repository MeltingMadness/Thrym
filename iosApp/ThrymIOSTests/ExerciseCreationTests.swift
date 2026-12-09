import XCTest
@testable import ThrymIOS

/// Creating a custom exercise from the exercise picker and the library.
final class ExerciseCreationTests: XCTestCase {
    private func exercise(_ id: Int64, _ name: String, isCustom: Bool = true, isArchived: Bool = false) -> ILExercise {
        ILExercise(
            id: id,
            name: name,
            primaryMuscleGroup: "CORE",
            secondaryMuscleGroups: "",
            category: "KABEL",
            isCustom: isCustom,
            notes: "",
            isArchived: isArchived
        )
    }

    func testOfferedNameOnlyForASearchWithoutHits() {
        XCTAssertEqual(IOSExerciseCreation.offeredName(searchText: "  Antirotation Pull ", hasResults: false), "Antirotation Pull")
        XCTAssertNil(IOSExerciseCreation.offeredName(searchText: "Antirotation", hasResults: true))
        XCTAssertNil(IOSExerciseCreation.offeredName(searchText: "   ", hasResults: false))
    }

    func testExistingMatchesStoredNameIgnoringCaseAndArchive() {
        let archived = exercise(3, "Pallof Press", isArchived: true)
        let exercises = [exercise(1, "Cable Fly"), archived]

        XCTAssertEqual(IOSExerciseCreation.existing(named: " pallof press ", in: exercises)?.id, archived.id)
        XCTAssertNil(IOSExerciseCreation.existing(named: "Pallof", in: exercises))
        XCTAssertNil(IOSExerciseCreation.existing(named: "", in: exercises))
    }

    func testExistingMatchesTheCanonicalNameOfABuiltIn() {
        let squat = exercise(7, "Kniebeuge", isCustom: false)

        XCTAssertEqual(IOSExerciseCreation.existing(named: "kniebeuge", in: [squat])?.id, 7)
    }

    func testCreatedIsTheExerciseWithAnUnknownID() {
        let before: Set<Int64> = [1, 2, 5]
        let after = [exercise(1, "A"), exercise(2, "B"), exercise(5, "C"), exercise(6, "Neu")]

        XCTAssertEqual(IOSExerciseCreation.created(after: after, knownIDs: before)?.name, "Neu")
        XCTAssertNil(IOSExerciseCreation.created(after: Array(after.prefix(3)), knownIDs: before))
    }

    func testPresentationPrefillsOnlyANewExercise() {
        XCTAssertEqual(IOSExerciseEditorPresentation(exercise: nil, initialName: " Pallof Press ").initialName, "Pallof Press")
        XCTAssertEqual(IOSExerciseEditorPresentation(exercise: exercise(4, "Dips"), initialName: "Pallof").initialName, "")
    }
}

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

    func testNameTakenByAnActiveExerciseIgnoringCase() {
        let exercises = [exercise(1, "Cable Fly"), exercise(2, "Pallof Press")]

        XCTAssertTrue(IOSExerciseCreation.isNameTaken(" pallof press ", by: exercises, reservedNames: []))
        XCTAssertFalse(IOSExerciseCreation.isNameTaken("Pallof", by: exercises, reservedNames: []))
        XCTAssertFalse(IOSExerciseCreation.isNameTaken("", by: exercises, reservedNames: []))
    }

    /// Like Android: the picker hides archived exercises and offers to create a search term that
    /// found nothing, so that name must not be refused.
    func testArchivedExerciseDoesNotTakeItsName() {
        let archived = exercise(3, "Pallof Press", isArchived: true)

        XCTAssertFalse(IOSExerciseCreation.isNameTaken("Pallof Press", by: [archived], reservedNames: []))
    }

    func testNameTakenByTheCanonicalNameOfABuiltIn() {
        let squat = exercise(7, "Kniebeuge", isCustom: false)

        XCTAssertTrue(IOSExerciseCreation.isNameTaken("kniebeuge", by: [squat], reservedNames: []))
    }

    /// A built-in name in another app language is refused too, so it does not show twice after
    /// switching the language.
    func testBuiltInNamesOfEveryLanguageAreReserved() {
        let reserved = IOSExerciseCreation.builtInNamesInAllLanguages

        XCTAssertTrue(reserved.contains("Kreuzheben"))
        XCTAssertTrue(reserved.contains("Deadlift"))
        XCTAssertTrue(IOSExerciseCreation.isNameTaken("deadlift", by: []))
        XCTAssertTrue(IOSExerciseCreation.isNameTaken("Squat (Barbell)", by: []))
        XCTAssertFalse(IOSExerciseCreation.isNameTaken("Antirotation Pull", by: []))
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

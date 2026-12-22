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

    // MARK: - Changing an exercise

    private func isTaken(_ changed: ILExercise, in exercises: [ILExercise], reservedNames: [String] = ["Deadlift"]) -> Bool {
        IOSExerciseCreation.isNameTaken(saving: changed, in: exercises, reservedNames: reservedNames)
    }

    func testRenamingOntoAnActiveOrBuiltInExerciseIsRefused() {
        let exercises = [exercise(1, "Foo"), exercise(2, "Pallof Press"), exercise(3, "Alt", isArchived: true)]

        XCTAssertTrue(isTaken(exercise(1, "pallof press"), in: exercises))
        XCTAssertTrue(isTaken(exercise(1, "Deadlift"), in: exercises))
        XCTAssertFalse(isTaken(exercise(1, "Bar"), in: exercises))
        XCTAssertFalse(isTaken(exercise(1, "FOO"), in: exercises), "only the case of its own name")
        XCTAssertFalse(isTaken(exercise(1, "Alt"), in: exercises), "an archived exercise takes no name")
    }

    func testReactivatingANamesakeIsRefused() {
        let exercises = [exercise(1, "Foo", isArchived: true), exercise(2, "Foo"), exercise(3, "Bar", isArchived: true)]

        XCTAssertTrue(isTaken(exercise(1, "Foo"), in: exercises))
        XCTAssertFalse(isTaken(exercise(3, "Bar"), in: exercises))
        // Archiving is always possible, also for one of two namesakes.
        XCTAssertFalse(isTaken(exercise(2, "Foo", isArchived: true), in: exercises))
    }

    /// Namesakes from an older version or a backup stay editable, and so does an exercise whose
    /// name became a built-in one later.
    func testAnUnchangedNameNeverBlocksSaving() {
        let exercises = [exercise(1, "Foo"), exercise(2, "Foo"), exercise(3, "Deadlift"), exercise(4, "Deadlift", isArchived: true)]

        XCTAssertFalse(isTaken(exercise(1, "Foo"), in: exercises))
        XCTAssertFalse(isTaken(exercise(3, "Deadlift"), in: exercises))
        XCTAssertFalse(isTaken(exercise(4, "Deadlift"), in: [exercises[3]]), "reactivated, no namesake is active")
    }

    /// The keyboard adds a space after a suggested word.
    func testTheLibrarySearchIgnoresSpacesAroundTheText() {
        let press = exercise(1, "Pallof Press")

        XCTAssertTrue(press.librarySearchMatches("Press "))
        XCTAssertTrue(exercise(2, "Plank").librarySearchMatches(" "))
        XCTAssertTrue(press.librarySearchMatches(press.categoryDisplayName + " "))
        XCTAssertFalse(press.librarySearchMatches("Plank "))

        // The plan picker of a meta-plan searches the same way.
        let plan = ILTrainingPlan(id: 1, name: "Push")
        XCTAssertTrue(plan.searchMatches("push "))
        XCTAssertTrue(plan.searchMatches(" "))
        XCTAssertFalse(plan.searchMatches("Pull "))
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

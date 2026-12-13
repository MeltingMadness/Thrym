import Shared
import XCTest
@testable import ThrymIOS

/// The shared template catalog has ids and codes only. Every one of them needs a text in the app,
/// and every text an entry in each language.
final class PlanTemplateTextsTests: XCTestCase {
    private static let languages = ["de", "en", "fr", "es", "pt", "ru", "zh-Hans", "ja"]
    private var templates: [PlanTemplate] { PlanTemplateCatalog.shared.templates }

    private func languageBundle(_ language: String) throws -> Bundle {
        let path = try XCTUnwrap(Bundle.main.path(forResource: language, ofType: "lproj"), language)
        return try XCTUnwrap(Bundle(path: path))
    }

    private func text(_ value: String.LocalizationValue, _ language: String) throws -> String {
        String(localized: value, bundle: try languageBundle(language), locale: Locale(identifier: language))
    }

    func testEveryTemplateAndDayCodeHasTextsAndNoneIsLeftOver() {
        XCTAssertEqual(templates.count, 19)
        XCTAssertEqual(Set(templates.map(\.id)), Set(IOSPlanTemplateTexts.programs.keys))
        let codes = templates.flatMap { $0.workouts.map(\.dayCode) }
        XCTAssertEqual(Set(codes), Set(IOSPlanTemplateTexts.days.keys))
    }

    func testEveryTextIsInTheCatalogInEachLanguage() throws {
        let programs = IOSPlanTemplateTexts.programs.values
        let keys = programs.flatMap { [$0.title, $0.summary, $0.about, $0.progress, $0.credit].compactMap { $0 } }
            + IOSPlanTemplateTexts.days.values
        for language in Self.languages {
            let bundle = try languageBundle(language)
            for key in keys {
                let value = bundle.localizedString(forKey: key, value: "<missing>", table: nil)
                XCTAssertNotEqual(value, "<missing>", "\(language): \(key)")
                if language == "de" { XCTAssertEqual(value, key, "The German text is the key") }
            }
            // Plans are stored under these names, so two templates or two days must not share one.
            let titles = programs.map { bundle.localizedString(forKey: $0.title, value: nil, table: nil) }
            XCTAssertEqual(Set(titles).count, programs.count, "Two templates share a title in \(language)")
            for template in templates {
                let days = template.workouts.compactMap { IOSPlanTemplateTexts.days[$0.dayCode] }
                    .map { bundle.localizedString(forKey: $0, value: nil, table: nil) }
                XCTAssertEqual(Set(days).count, template.workouts.count, "\(template.id) in \(language)")
            }
        }
    }

    func testExercisesOfTheTemplatesAreShownTranslated() throws {
        let english = try languageBundle("en")
        for name in Set(templates.flatMap { $0.workouts.flatMap { $0.exercises.map(\.exerciseName) } }) {
            XCTAssertNotEqual(
                english.localizedString(forKey: name, value: "<missing>", table: "Exercises"), "<missing>", name
            )
        }
    }

    func testEveryDayFilterFindsTemplates() {
        for days in IOSPlanTemplatesScreen.dayFilters {
            XCTAssertTrue(templates.contains { $0.suitsDaysPerWeek(days: Int32(days)) }, "\(days)")
        }
        let reachable = templates.filter { template in
            IOSPlanTemplatesScreen.dayFilters.contains { template.suitsDaysPerWeek(days: Int32($0)) }
        }
        XCTAssertEqual(reachable.count, templates.count)
    }

    func testDayRangeFollowsThePluralOfItsSecondNumber() throws {
        XCTAssertEqual(try text("\(3)–\(6) Tage", "de"), "3–6 Tage")
        XCTAssertEqual(try text("\(3)–\(6) Tage", "en"), "3–6 days")
        XCTAssertEqual(try text("\(2)–\(4) Tage", "ru"), "2–4 дня")
        XCTAssertEqual(try text("\(3)–\(6) Tage", "ru"), "3–6 дней")
        XCTAssertEqual(try text("\(3) bis \(6) Tage pro Woche", "ja"), "週 3～6 日")
    }

    /// VoiceOver hears the range in words, not the "3–6" of the visible line.
    func testTheCardIsSpokenWithDaysPerWeek() throws {
        let template = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: "ppl_3"))
        XCTAssertTrue(template.cardFacts.contains(template.daysText))
        XCTAssertTrue(template.cardSpokenText.hasPrefix("\(template.title), \(template.summary), \(template.daysPerWeekText)"))
        XCTAssertFalse(template.cardSpokenText.contains("–"))
    }

    func testAnExerciseReadsAsSetsAndReps() throws {
        let gzclp = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: "gzclp")?.workouts.first)
        XCTAssertEqual(gzclp.exercises.map(\.setsText), ["5 × 3", "3 × 10", "3 × 15"])
        XCTAssertEqual(gzclp.exercises.map { $0.totalRepsText == nil }, [true, true, false])
        let bodyweight = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: "bodyweight")?.workouts.first?.exercises)
        XCTAssertEqual(bodyweight.first?.setsText, "3 × 5–8")
        XCTAssertEqual(bodyweight.map { $0.supersetText != nil }, Array(repeating: true, count: 6) + [false, false, false])
    }

    func testSetsInPercentReadAsOneLinePerWeek() throws {
        func percent(_ value: Double) -> String { IOSTrainingMaxText.percent(value) }
        func exercise(_ id: String, _ workout: Int, _ index: Int) throws -> PlanTemplateExercise {
            try XCTUnwrap(PlanTemplateCatalog.shared.find(id: id)).workouts[workout].exercises[index]
        }
        let separator = ["zh", "ja"].contains(Locale(identifier: Bundle.main.preferredLocalizations[0]).language.languageCode?.identifier) ? "、" : ", "

        let beginner = try exercise("fuenf_drei_eins_einsteiger", 0, 0)
        let five = String(localized: "\(5) Sätze mit \("5 × \(percent(65))")")
        let wave = ["5 × \(percent(65))", "5 × \(percent(75))", "5+ × \(percent(85))", five].joined(separator: separator)
        XCTAssertEqual(beginner.percentLines.count, 3)
        XCTAssertEqual(beginner.percentLines.first?.text, String(localized: "Woche \(1): \(wave)"))
        XCTAssertNil(beginner.trainingMaxReferenceText)
        // VoiceOver hears no "×" and no "+".
        XCTAssertFalse(beginner.spokenText.contains("×"), beginner.spokenText)
        XCTAssertFalse(beginner.spokenText.contains("+"), beginner.spokenText)

        // The same every week: one line without a number.
        let nsuns = try XCTUnwrap(PlanTemplateCatalog.shared.find(id: "nsuns_4"))
        let week = String(localized: "Woche \(1)")
        for exercise in nsuns.workouts.flatMap(\.exercises) where !exercise.setTargets.isEmpty {
            XCTAssertEqual(exercise.percentLines.count, 1)
            XCTAssertFalse(exercise.percentLines[0].text.hasPrefix(week))
        }
        XCTAssertTrue(nsuns.workouts.flatMap(\.exercises).contains { $0.trainingMaxReferenceText != nil })

        for template in templates {
            XCTAssertEqual(template.usesOpenEndedSets, template.usesTrainingMax, template.id)
        }
        XCTAssertTrue(try exercise("gzclp", 0, 0).percentLines.isEmpty)
    }
}

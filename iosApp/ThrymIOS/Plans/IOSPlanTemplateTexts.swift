import Foundation
import Shared

/// Texts of the program templates. `PlanTemplateCatalog` (`:shared`) only has ids and day codes;
/// titles, descriptions and day names are data of the platforms, so a name can change in one
/// place. Each value is the German text and the key in `Localizable.xcstrings` (entries with
/// `extractionState` `manual`). Android has the same texts in
/// `plan_template_program_strings.xml` (`feature/plans`).
enum IOSPlanTemplateTexts {
    struct Program {
        /// Also the name of the plan or meta-plan the template becomes.
        let title: String
        let summary: String
        let about: String
        let progress: String
        /// Whose idea the program is; nil for general ones.
        let credit: String?
    }

    static let programs: [String: Program] = [
        "ganzkoerper_2": Program(
            title: "Ganzkörper, 2 Tage",
            summary: "Der ganze Körper an zwei Tagen, gut für den Einstieg",
            about: "Zwei Workouts mit je vier Grundübungen trainieren den ganzen Körper. Das passt für den Einstieg und für Wochen mit wenig Zeit. Du machst jedes Workout einmal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: nil
        ),
        "ganzkoerper_3": Program(
            title: "Ganzkörper, 3 Tage",
            summary: "Drei verschiedene Ganzkörper-Workouts für Muskelaufbau",
            about: "Drei unterschiedliche Workouts, jedes für den ganzen Körper. Das passt, wenn du die Grundübungen kennst oder gerade lernst. Du machst jedes Workout einmal pro Woche, am besten mit einem Tag Pause dazwischen.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Kreuzheben bleibt bei 5 Wiederholungen und steigt, sobald alle Sätze sitzen.",
            credit: nil
        ),
        "fuenf_mal_fuenf": Program(
            title: "5×5 Ganzkörper",
            summary: "Fünf Grundübungen mit der Langhantel für mehr Kraft",
            about: "Zwei Workouts mit je drei Langhantelübungen. Das passt für den Einstieg ins Krafttraining. Du trainierst dreimal pro Woche und wechselst A und B ab.",
            progress: "Schaffst du alle Sätze mit 5 Wiederholungen, schlägt Thrym mehr Gewicht vor, nach drei Fehlversuchen in Folge 10 Prozent weniger. Die Kniebeuge kommt in A und B vor, und Thrym steigert beide getrennt: Starte in B etwas schwerer als in A.",
            credit: nil
        ),
        "wkm": Program(
            title: "WKM-Plan",
            summary: "Zwei knappe Ganzkörper-Workouts mit je drei Übungen",
            about: "Zwei Ganzkörper-Workouts mit je drei Übungen, bekannt aus deutschen Fitnessforen. WKM ist dort der Name des Autors Wolfgang Klein. Das passt für den Einstieg mit der Langhantel. Du trainierst dreimal pro Woche im Wechsel, mit mindestens einem Tag Pause dazwischen.",
            progress: "Schaffst du in jedem Satz 12 Wiederholungen, schlägt Thrym mehr Gewicht vor. Das Original kennt diese feste Schwelle nicht und steigert, sobald alle Sätze sauber sind. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: "Programmidee: Wolfgang Klein. Beschreibung und Umsetzung: Thrym."
        ),
        "gzclp": Program(
            title: "GZCLP",
            summary: "Schwer, mittel, leicht: drei Übungen pro Tag für Kraft",
            about: "Jedes Workout hat eine schwere, eine mittlere und eine leichte Übung. Das passt für Einsteiger, die die Grundübungen schon sicher ausführen. Die vier Workouts laufen der Reihe nach durch, bei drei oder vier Trainings pro Woche.",
            progress: "Mach im letzten Satz der ersten und der dritten Übung so viele saubere Wiederholungen wie möglich; bei der dritten schlägt Thrym ab insgesamt 55 mehr Gewicht vor. Verfehlst du das Ziel, wechselt das Original die Stufe: erste Übung 5 × 3, dann 6 × 2, dann 10 × 1, zweite Übung 3 × 10, dann 3 × 8, dann 3 × 6. In Thrym stellst du das im Plan von Hand um. Nach mehreren Einheiten unter dem Ziel schlägt Thrym weniger Gewicht vor. Verwirf den Vorschlag, wenn du stattdessen die Stufe wechselst oder bei der dritten Übung 3 × 15 noch sauber schaffst.",
            credit: "Programmidee: Cody LeFever. Beschreibung und Umsetzung: Thrym."
        ),
        "ppl_3": Program(
            title: "Push/Pull/Beine, 3 Tage",
            summary: "Drücken, Ziehen, Beine: der klassische Dreiersplit",
            about: "Ein Workout für drückende Übungen, eines für ziehende und eines für die Beine. Das passt, wenn du schon einige Monate trainierst. Bei drei Tagen machst du jedes Workout einmal pro Woche, bei sechs Tagen zweimal.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: nil
        ),
        "ppl_kurzhantel": Program(
            title: "Push/Pull/Beine mit Kurzhanteln",
            summary: "Für zu Hause, mit Kurzhanteln und Klimmzugstange",
            about: "Drei Workouts für zu Hause: Drücken, Ziehen und Beine. Du brauchst Kurzhanteln, eine Bank und eine Klimmzugstange. Bei drei Tagen machst du jedes Workout einmal pro Woche, bei sechs Tagen zweimal.",
            progress: "Schaffst du in allen drei Sätzen 12 Wiederholungen, schlägt Thrym mehr Gewicht vor: Nimm dann die nächstschwereren Kurzhanteln. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: "Programmidee: u/gregariousHermit (r/Fitness). Beschreibung und Umsetzung: Thrym."
        ),
        "bodyweight": Program(
            title: "Bodyweight-Ganzkörper",
            summary: "Ein Workout mit dem eigenen Gewicht, für zu Hause",
            about: "Ein Workout für den ganzen Körper, die ersten sechs Übungen als Supersätze. Du brauchst eine Klimmzugstange, eine tiefe Stange oder Ringe zum Rudern, Dip-Griffe, einen Ab-Roller, eine Kurzhantel und eine Hyperextension-Bank; fehlt dir etwas, tauschst du die Übung im Plan. Du machst es dreimal pro Woche, mit mindestens einem Tag Pause dazwischen.",
            progress: "Steigere zuerst die Wiederholungen, bis du in allen Sätzen die obere Zahl schaffst. Das Original wechselt dann zu einer schwereren Variante; in Thrym tauschst du die Übung im Plan von Hand oder nimmst Zusatzgewicht.",
            credit: "Programmidee: Recommended Routine von r/bodyweightfitness. Beschreibung und Umsetzung: Thrym."
        ),
        "ok_uk_4": Program(
            title: "Oberkörper/Unterkörper, 4 Tage",
            summary: "Zwei Workouts im Wechsel, je zweimal pro Woche",
            about: "Ein Workout für den Unterkörper und eines für den Oberkörper, im Wechsel. Das passt, wenn du schon etwa ein Jahr regelmäßig trainierst. Bei vier Tagen machst du jedes Workout zweimal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Thrym plant meist die kleinere Satzzahl des Originals; weitere Sätze ergänzt du im Plan.",
            credit: "Programmidee: Lyle McDonald. Beschreibung und Umsetzung: Thrym."
        ),
        "phul": Program(
            title: "PHUL",
            summary: "Zwei Krafttage und zwei Aufbautage pro Woche",
            about: "PHUL steht für Power Hypertrophy Upper Lower. Oberkörper und Unterkörper bekommen je einen Krafttag und einen Aufbautag. Das passt, wenn du die Grundübungen sicher beherrschst und beides willst, Kraft und Muskeln. Du machst jedes der vier Workouts einmal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Wo es Fassungen mit 3 bis 4 Sätzen gibt, plant Thrym 3.",
            credit: "Programmidee: Brandon Campbell. Beschreibung und Umsetzung: Thrym."
        ),
        "po_beine_4": Program(
            title: "Po und Beine, 4 Tage",
            summary: "Schwerpunkt Po und Beine, der Oberkörper trainiert mit",
            about: "Zwei Workouts für den Unterkörper und zwei für den Oberkörper, mit Schwerpunkt auf Po und Beinen. Das passt für den Einstieg und mit etwas Erfahrung. Du machst jedes der vier Workouts einmal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: nil
        ),
        "ppl_ok_uk_5": Program(
            title: "Push/Pull/Beine + Oberkörper/Unterkörper",
            summary: "Fünf verschiedene Workouts für Muskelaufbau",
            about: "Ein Tag für Drücken, einer für Ziehen und einer für die Beine, dazu je ein Tag für Ober- und Unterkörper. Das passt, wenn du regelmäßig trainierst und fünf Tage Zeit hast. Du machst jedes Workout einmal pro Woche und trainierst die großen Muskelgruppen so zweimal.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: nil
        ),
        "phat": Program(
            title: "PHAT",
            summary: "Zwei Krafttage, drei Aufbautage, viel Volumen",
            about: "PHAT steht für Power Hypertrophy Adaptive Training. Zwei Krafttage und drei Aufbautage mit vielen Übungen und Sätzen. Das passt, wenn du seit Jahren trainierst und lange Einheiten gut verträgst. Du machst jedes der fünf Workouts einmal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Die ersten 6 × 3 an den drei Aufbautagen sind Speed-Sätze: Nimm 65 bis 70 Prozent deines Krafttag-Gewichts und beweg es zügig. Für diese Sätze macht Thrym keine Vorschläge: Trag das Gewicht selbst ein und erhöhe es erst, wenn dein Krafttag-Gewicht steigt.",
            credit: "Programmidee: Layne Norton. Beschreibung und Umsetzung: Thrym."
        ),
        "split_5": Program(
            title: "5er-Split",
            summary: "Eine Muskelgruppe pro Tag, an fünf Tagen",
            about: "Brust, Rücken, Schultern, Beine und Arme bekommen je einen eigenen Tag. Das passt, wenn du regelmäßig trainierst und dich pro Einheit auf eine Muskelgruppe konzentrieren willst. Du machst jedes der fünf Workouts einmal pro Woche.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor.",
            credit: nil
        ),
        "ppl_6": Program(
            title: "Push/Pull/Beine, 6 Tage",
            summary: "Schwere Grundübung plus Volumen an sechs Tagen",
            about: "Ziehen, Drücken und Beine, jeweils zweimal pro Woche. Das passt, wenn du sechs Tage Zeit hast und mit dem Training schon vertraut bist. Ziehen und Drücken gibt es in zwei Fassungen, die beiden Beintage sind gleich.",
            progress: "Mach im letzten Satz der ersten Übung so viele saubere Wiederholungen wie möglich; mit mindestens 5 in jedem Satz schlägt Thrym mehr Gewicht vor. Bei den übrigen Übungen steigerst du erst die Wiederholungen, dann das Gewicht. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Beide Beintage steigern sich getrennt.",
            credit: "Programmidee: Metallicadpa (r/Fitness). Beschreibung und Umsetzung: Thrym."
        ),
        "arnold_6": Program(
            title: "Arnold-Split",
            summary: "Brust mit Rücken, Schultern mit Armen, dazu Beine",
            about: "Drei Workouts: Brust mit Rücken, Schultern mit Armen und die Beine. Das passt, wenn du schon länger trainierst und häufig ins Training gehst. Bei sechs Tagen machst du jedes Workout zweimal pro Woche, bei drei Tagen einmal.",
            progress: "Schaffst du in allen Sätzen die obere Wiederholungszahl, schlägt Thrym mehr Gewicht vor. Verfehlst du dreimal in Folge dein aktuelles Wiederholungsziel, schlägt Thrym 10 Prozent weniger vor. Diese Fassung ist moderat und hat weniger Sätze als viele ältere Versionen.",
            credit: nil
        ),
        "fuenf_drei_eins_einsteiger": Program(
            title: "5-3-1 für Einsteiger",
            summary: "Drei Wochen Steigerung, dann etwas mehr Gewicht",
            about: "Kniebeuge, Bankdrücken, Kreuzheben und Schulterdrücken an drei Tagen pro Woche, je Tag zwei davon. Auf drei schwerer werdende Sätze folgen fünf leichtere mit 5 Wiederholungen. Trizepsdrücken, Latzug und Bulgarische Kniebeuge sind nur Vorschläge für den Schluss; du kannst sie tauschen.",
            progress: "Das Programm läuft in Zyklen von drei Wochen. Mach im dritten Satz so viele saubere Wiederholungen wie möglich. Schaffst du in allen drei Wochen mindestens die vorgegebene Zahl, schlägt Thrym danach ein höheres Trainingsmaximum vor: einen kleinen Schritt für Bank- und Schulterdrücken, einen größeren für Kniebeuge und Kreuzheben. Verfehlst du sie in einer Woche, bleibt es gleich, ab zwei Wochen sind es 10 Prozent weniger.",
            credit: "Orientiert sich an der von Jim Wendler beschriebenen 5/3/1-Methode. Keine Verbindung zu ihm und nicht von ihm geprüft. Ausführlich in seinen Büchern."
        ),
        "fuenf_drei_eins_volumen": Program(
            title: "5-3-1 mit 5×10",
            summary: "Eine große Übung pro Tag, erst schwer, dann viel Volumen",
            about: "Vier Tage, jeder mit einer großen Übung: Schulterdrücken, Kreuzheben, Bankdrücken oder Kniebeuge. Nach drei schweren Sätzen machst du dieselbe Übung noch fünfmal mit 10 Wiederholungen und halbem Trainingsmaximum. Diese Fassung ist als „Boring But Big“ bekannt. Dazu kommt eine Übung für Rücken oder Bauch, die du tauschen kannst.",
            progress: "Das Programm läuft in Zyklen von drei Wochen. Mach im dritten schweren Satz so viele saubere Wiederholungen wie möglich. Schaffst du in allen drei Wochen mindestens die vorgegebene Zahl, schlägt Thrym danach ein höheres Trainingsmaximum vor, und die Sätze mit 10 Wiederholungen steigen mit. Verfehlst du sie in einer Woche, bleibt es gleich, ab zwei Wochen sind es 10 Prozent weniger.",
            credit: "Orientiert sich an der von Jim Wendler beschriebenen 5/3/1-Methode. Keine Verbindung zu ihm und nicht von ihm geprüft. Ausführlich in seinen Büchern."
        ),
        "nsuns_4": Program(
            title: "nSuns, 4 Tage",
            summary: "Viele schwere Sätze und jede Woche mehr Gewicht",
            about: "Vier lange Tage mit je zwei großen Übungen: erst neun Sätze der Hauptübung, dann acht leichtere einer zweiten. Das passt, wenn du die Übungen sicher beherrschst und gut 75 Minuten Zeit hast. Weitere Übungen sind frei; ergänze nach Wunsch etwas für Rücken und Bauch.",
            progress: "Mach in den Sätzen mit Plus so viele saubere Wiederholungen wie möglich. Es zählt der schwerste, 1+: Ab 2 Wiederholungen schlägt Thrym ein höheres Trainingsmaximum vor, ab 6 gleich zwei Schritte. Beim Bankdrücken entscheidet nur der dritte Tag. Schulterdrücken steigt, wenn du alle Sätze schaffst. Nach drei Trainings ohne Steigerung schlägt Thrym 10 Prozent weniger vor.",
            credit: "Programmidee: u/nSuns. Beschreibung und Umsetzung: Thrym."
        )
    ]

    /// Day code to name. Also part of the stored plan names ("PHUL · Oberkörper Kraft").
    static let days: [String: String] = [
        "workout_a": "Workout A",
        "workout_b": "Workout B",
        "workout_c": "Workout C",
        "te_1": "TE 1",
        "te_2": "TE 2",
        "day_1": "Tag 1",
        "day_2": "Tag 2",
        "day_3": "Tag 3",
        "day_4": "Tag 4",
        "full_body": "Ganzkörper",
        "push": "Push",
        "pull": "Pull",
        "legs": "Beine",
        "upper": "Oberkörper",
        "lower": "Unterkörper",
        "push_a": "Push A",
        "push_b": "Push B",
        "pull_a": "Pull A",
        "pull_b": "Pull B",
        "legs_a": "Beine A",
        "legs_b": "Beine B",
        "upper_a": "Oberkörper A",
        "upper_b": "Oberkörper B",
        "lower_a": "Unterkörper A",
        "lower_b": "Unterkörper B",
        "upper_power": "Oberkörper Kraft",
        "lower_power": "Unterkörper Kraft",
        "upper_hypertrophy": "Oberkörper Aufbau",
        "lower_hypertrophy": "Unterkörper Aufbau",
        "legs_hypertrophy": "Beine Aufbau",
        "back_shoulders": "Rücken und Schultern",
        "chest_arms": "Brust und Arme",
        "chest_back": "Brust und Rücken",
        "shoulders_arms": "Schultern und Arme",
        "chest": "Brust",
        "back": "Rücken",
        "shoulders": "Schultern",
        "arms": "Arme",
        "press": "Schulterdrücken",
        "deadlift": "Kreuzheben",
        "bench": "Bankdrücken",
        "squat": "Kniebeuge"
    ]

    static func localized(_ key: String) -> String {
        Bundle.main.localizedString(forKey: key, value: nil, table: nil)
    }
}

extension PlanTemplate {
    private var texts: IOSPlanTemplateTexts.Program? { IOSPlanTemplateTexts.programs[id] }

    var title: String { texts.map { IOSPlanTemplateTexts.localized($0.title) } ?? id }
    var summary: String { texts.map { IOSPlanTemplateTexts.localized($0.summary) } ?? "" }
    var about: String { texts.map { IOSPlanTemplateTexts.localized($0.about) } ?? "" }
    var progress: String { texts.map { IOSPlanTemplateTexts.localized($0.progress) } ?? "" }
    var credit: String? { texts?.credit.map(IOSPlanTemplateTexts.localized) }

    /// Whether a set is "as many reps as possible".
    var usesOpenEndedSets: Bool {
        workouts.contains { $0.exercises.contains { $0.setTargets.contains(where: \.amrap) } }
    }

    /// Title and day names as they are stored, in the language of the app.
    var names: PlanTemplateNames {
        PlanTemplateNames(
            title: title,
            days: Dictionary(workouts.map { ($0.dayCode, $0.dayName) }, uniquingKeysWith: { first, _ in first })
        )
    }

    /// "3 Tage" or "3–6 Tage"
    var daysText: String {
        minDaysPerWeek == maxDaysPerWeek
            ? String(localized: "\(Int(minDaysPerWeek)) Tage")
            : String(localized: "\(Int(minDaysPerWeek))–\(Int(maxDaysPerWeek)) Tage")
    }

    /// "3 Tage pro Woche" or "3 bis 6 Tage pro Woche"
    var daysPerWeekText: String {
        minDaysPerWeek == maxDaysPerWeek
            ? String(localized: "\(Int(minDaysPerWeek)) Tage pro Woche")
            : String(localized: "\(Int(minDaysPerWeek)) bis \(Int(maxDaysPerWeek)) Tage pro Woche")
    }

    var levelText: String {
        if minLevel == .beginner, maxLevel == .intermediate {
            return String(localized: "Einsteiger bis Fortgeschrittene")
        }
        return switch minLevel {
        case .beginner: String(localized: "Einsteiger")
        case .intermediate: String(localized: "Fortgeschritten")
        default: String(localized: "Erfahren")
        }
    }

    var goalText: String {
        switch (goals.contains(.strength), goals.contains(.hypertrophy)) {
        case (true, true): String(localized: "Kraft und Aufbau")
        case (true, false): String(localized: "Kraft")
        default: String(localized: "Aufbau")
        }
    }

    var equipmentText: String {
        equipment == .home ? String(localized: "Zu Hause") : String(localized: "Studio")
    }

    /// "3 Tage · Einsteiger · Kraft"
    var cardFacts: String { [daysText, levelText, goalText].joined(separator: " · ") }

    /// VoiceOver: the whole card in words, with "3 bis 6 Tage pro Woche" instead of "3–6 Tage".
    var cardSpokenText: String {
        [title, summary, daysPerWeekText, levelText, goalText].joined(separator: ", ")
    }
}

extension PlanTemplateWorkout {
    var dayName: String { IOSPlanTemplateTexts.days[dayCode].map(IOSPlanTemplateTexts.localized) ?? dayCode }
}

extension PlanTemplateExercise {
    /// The template names built-in exercises by their stored name.
    var displayName: String { ilExerciseDisplayName(name: exerciseName, isCustom: false) }

    /// "3 × 8–12"
    var setsText: String {
        minReps == maxReps ? "\(sets) × \(minReps)" : "\(sets) × \(minReps)–\(maxReps)"
    }

    /// The sets in percent of a training max, one line per week; empty without them.
    var percentLines: [IOSPlannedSetsLine] { IOSPlannedSetsText.lines(of: self) }

    /// "Prozent vom Trainingsmaximum: Kreuzheben", only if it is that of another exercise.
    var trainingMaxReferenceText: String? {
        trainingMaxOf.map {
            String(localized: "Prozent vom Trainingsmaximum: \(ilExerciseDisplayName(name: $0, isCustom: false))")
        }
    }

    var totalRepsText: String? {
        totalRepsTarget.map { String(localized: "Ziel: insgesamt \($0.intValue) Wiederholungen") }
    }

    var supersetText: String? {
        supersetGroup.map { String(localized: "Superset \($0.intValue)") }
    }

    /// VoiceOver: the whole row in words, without "×" and "–".
    var spokenText: String {
        let reps = minReps == maxReps
            ? String(localized: "\(Int(minReps)) Wiederholungen")
            : String(localized: "\(Int(minReps)) bis \(Int(maxReps)) Wiederholungen")
        let seconds = Int(restSeconds)
        let rest = seconds % 60 == 0
            ? String(localized: "\(seconds / 60) Minuten Pause")
            : String(localized: "\(seconds) Sekunden Pause")
        let lines = percentLines.map(\.spoken)
        let sets = lines.isEmpty ? [String(localized: "\(Int(self.sets)) Sätze"), reps] : lines + [trainingMaxReferenceText]
        return ([displayName, supersetText] + sets + [totalRepsText, rest])
            .compactMap { $0 }
            .joined(separator: ", ")
    }
}

# Programmvorlagen

Fertige Programme, die mit einem Tipp als eigene Pläne angelegt werden. Alles liegt in der App, es wird nichts geladen. Eine Vorlage mit mehreren Workouts wird ein [Meta-Plan](meta-plaene.md) mit je einem Plan pro Workout, eine mit nur einem Workout ein normaler Plan.

## Wege zu den Vorlagen

Alle liegen im Pläne-Tab:

- die Zeile „Vorlagen entdecken“ über der Liste, in „Pläne“ und in „Meta-Pläne“
- „+“ › „Aus Vorlage“; daneben steht „Leerer Plan“ bzw. „Selbst zusammenstellen“
- der Hauptknopf „Vorlagen entdecken“, solange es keinen Meta-Plan gibt

## Liste und Vorschau

**Liste:** Filter „Alle“ und 2 bis 6 Tage. Eine Spanne wie „3–6 Tage“ zählt für jede Zahl darin. Jede Karte nennt Tage, Erfahrung und Ziel; für TalkBack und VoiceOver ist sie ein Element. Am Ende steht der Hinweis, dass Programmnamen und Marken ihren Inhabern gehören und Thrym unabhängig ist.

**Vorschau:** Eckdaten, Beschreibung, alle Workouts mit Sätzen, Wiederholungen, Pause und Supersätzen, bei Prozentprogrammen die Prozentsätze nach Wochen und die Bezugsübung, „So steigerst du dich“, bei übernommenen Ideen die Nennung („Programmidee: …“) und der Hinweis auf die eigene Kopie. Prozentprogramme sagen dort auch, was ein Trainingsmaximum ist, was das Plus bedeutet und dass Thrym beim ersten Start danach fragt. „Hinzufügen“ bleibt unten stehen. Zurück führt von der Vorschau zur Liste und von dort zu den Plänen.

## Hinzufügen

- Es entstehen unabhängige Pläne, die sich beliebig ändern lassen. Eine spätere Änderung am Katalog ändert sie nicht.
- Titel und Workout-Namen werden in der gerade gewählten App-Sprache gespeichert und folgen danach der Sprache nicht mehr.
- Die Gewichte sind leer (0.0, „noch nicht gesetzt“). Die Steigerungsschritte richten sich nach der Einheit: 2,5 oder 5 kg, 5 oder 10 lb. Nach drei Fehlversuchen in Folge schlägt der Coach 10 Prozent weniger vor; Ausnahmen stehen unter „Katalog“.
- Gibt es schon einen Plan oder Meta-Plan mit dem Namen, fragt die App nach. Eine weitere Kopie bekommt eine Nummer („GZCLP (2)“).
- Fehlt eine eingebaute Übung, wird sie ergänzt; eine archivierte wird wieder aktiv. Grenze: Eine auf iOS umbenannte eingebaute Übung wird nicht erkannt und kommt noch einmal hinzu.
- Alles läuft in einer Transaktion, und ein Doppeltipp legt nur eine Kopie an.

Danach zeigt der Pläne-Tab den richtigen Bereich mit dem neuen Eintrag im Bild, ein Meta-Plan ist aufgeklappt. Android meldet „… hinzugefügt“ in einer Snackbar, iOS als VoiceOver-Ansage. Ein Training startet dabei nicht.

## Katalog

Die Reihenfolge ist die der Liste. Beschreibungen und Texte sind eigene; übernommen ist nur der Aufbau eines Programms, teils vereinfacht. Was das Original anders steigert, steht in der App unter „So steigerst du dich“.

| id | Titel | Tage | Workouts | Herkunft |
|---|---|---|---|---|
| `ganzkoerper_2` | Ganzkörper, 2 Tage | 2 | 2 | allgemeiner A/B-Plan |
| `ganzkoerper_3` | Ganzkörper, 3 Tage | 3 | 3 | allgemeiner A/B/C-Plan |
| `fuenf_mal_fuenf` | 5×5 Ganzkörper | 3 | 2 | allgemeines 5×5-Schema |
| `wkm` | WKM-Plan | 3 | 2 | Wolfgang Klein |
| `gzclp` | GZCLP | 3–4 | 4 | Cody LeFever |
| `fuenf_drei_eins_einsteiger` | 5-3-1 für Einsteiger | 3 | 3 | 5/3/1-Methode von Jim Wendler |
| `ppl_3` | Push/Pull/Beine, 3 Tage | 3–6 | 3 | allgemeiner Split |
| `ppl_kurzhantel` | Push/Pull/Beine mit Kurzhanteln | 3–6 | 3 | u/gregariousHermit (r/Fitness) |
| `bodyweight` | Bodyweight-Ganzkörper | 3 | 1 | Recommended Routine, r/bodyweightfitness |
| `ok_uk_4` | Oberkörper/Unterkörper, 4 Tage | 2–4 | 2 | Lyle McDonald |
| `phul` | PHUL | 4 | 4 | Brandon Campbell |
| `po_beine_4` | Po und Beine, 4 Tage | 4 | 4 | allgemeiner Plan |
| `fuenf_drei_eins_volumen` | 5-3-1 mit 5×10 | 4 | 4 | 5/3/1-Methode von Jim Wendler, Fassung „Boring But Big“ |
| `nsuns_4` | nSuns, 4 Tage | 4 | 4 | u/nSuns |
| `ppl_ok_uk_5` | Push/Pull/Beine + Oberkörper/Unterkörper | 5 | 5 | eigene Zusammenstellung des bekannten Splits |
| `phat` | PHAT | 5 | 5 | Layne Norton |
| `split_5` | 5er-Split | 5 | 5 | allgemeiner Split |
| `ppl_6` | Push/Pull/Beine, 6 Tage | 6 | 6 | Metallicadpa (r/Fitness) |
| `arnold_6` | Arnold-Split | 3–6 | 3 | moderate Fassung, Name aus dem Sprachgebrauch |

**GZCLP:** Die dritte Übung jedes Tages steht als `TOTAL_REPS` mit dem Ziel 55 im Plan. Die Regel zählt jede Einheit darunter als Fehlversuch, auch die vorgeschriebenen 3 × 15. Deshalb gilt für sie die höchste erlaubte Schwelle (`stallThreshold` 6 statt 3). Nach sechs Einheiten unter 55 kommt der Vorschlag für weniger Gewicht trotzdem; der Text in der App sagt, wann man ihn verwirft. Den Stufenwechsel der ersten und zweiten Übung nach einem Fehlversuch kennt Thrym nicht, er bleibt Handarbeit im Plan.

**PHAT:** Die drei Speed-Übungen (6 × 3) stehen ohne Steigerung im Plan (`MANUAL`). Ihr Gewicht richtet sich nach dem Krafttag; mit `LINEAR` käme nach jeder geschafften Einheit ein Vorschlag für mehr.

**5-3-1 und nSuns** rechnen mit Prozent vom [Trainingsmaximum](trainingsmaximum.md). Im Katalog stehen die Sätze je Übung in `setTargets` (Wiederholungen, Prozent, Plus, Woche), `trainingMaxOf` nennt die Bezugsübung mit ihrem kanonischen Namen. Beim Hinzufügen wird daraus ihre ID. `PlanTemplateExercise.weeks` fasst die Sätze für die Vorschau nach Wochen und gleichen Nachbarn zusammen. Nach den Trainingsmaxima fragt erst der erste Start.

- Die Titel nennen nur „5-3-1“, Jim Wendler steht allein in der Nennung. Sie sagt auch, dass es keine Verbindung zu ihm gibt.
- 5-3-1: Die Welle steigert mit `TM_CYCLE` nach drei Wochen (`stallThreshold` 2). Bei den Einsteigern steht das 5×5 in derselben Karte; seine drei Hilfsübungen haben `TOTAL_REPS` mit dem Ziel 50. Bei der Fassung mit 5×10 ist das Volumen eine eigene Karte ohne Regel (`MANUAL`).
- nSuns: Je Trainingsmaximum entscheidet genau eine Karte (`TM_AMRAP`, `stallThreshold` 3), beim Bankdrücken die von Tag 3. Die übrigen Karten sind `MANUAL` und rechnen mit. Alle Schritte sind klein (2,5 kg / 5 lb), auch bei Kniebeuge und Kreuzheben, weil jede Woche gesteigert wird.

### Quellen

Stand der Recherche: Dezember 2026. Wo das Original nicht zugänglich war, dienten Nacherzählungen als Quelle.

- `ganzkoerper_2`: [StrengthLog](https://www.strengthlog.com/strengthlogs-full-body-workout-2x-week/)
- `ganzkoerper_3`: [JEFIT](https://www.jefit.com/blog/full-body-workout-plan)
- `fuenf_mal_fuenf`: verbreitetes Schema ohne einzelnen Urheber; keine Marke nennen
- `wkm`: [Lifters Lounge](https://lifters-lounge.com/wkm/), [edubily](https://edubily.de/blogs/ratgeber/wkm-plan-der-original-trainingsplan)
- `gzclp`: [Blog von Cody LeFever](https://swoleateveryheight.blogspot.com/2016/02/gzcl-applications-adaptations.html), [The Fitness Wiki](https://thefitness.wiki/routines/gzclp/), [Liftosaur](https://www.liftosaur.com/programs/gzclp)
- `fuenf_drei_eins_einsteiger`: [Jim Wendler](https://www.jimwendler.com/blogs/jimwendler-com/101065094-5-3-1-for-a-beginner), [The Fitness Wiki](https://thefitness.wiki/routines/5-3-1-for-beginners/)
- `ppl_3`: [Hevy](https://www.hevyapp.com/3-day-split-workout-complete-guide), [JEFIT](https://www.jefit.com/blog/push-pull-legs-split)
- `ppl_kurzhantel`: [Boostcamp](https://www.boostcamp.app/coaches/r-fitness/dumbbell-p-p-l), [Lift Vault](https://liftvault.com/programs/bodybuilding/dumbbell-ppl-program-push-pull-legs-from-r-fitness/)
- `bodyweight`: [Wiki von r/bodyweightfitness](https://redditbwf.github.io/wiki/recommended_routine.html)
- `ok_uk_4`: [JCD Fitness](https://jcdfitness.com/2009/01/lyle-mcdonalds-bulking-routine/), [Liftosaur](https://www.liftosaur.com/programs/lylegenericbulking)
- `phul`: [Boostcamp](https://www.boostcamp.app/coaches/brandon-campbell/phul-4-day-split), [Liftosaur](https://www.liftosaur.com/programs/phul), [StrengthLog](https://www.strengthlog.com/phul-workout-routine/)
- `po_beine_4`: [JEFIT](https://www.jefit.com/blog/glute-workout-plan-for-women)
- `fuenf_drei_eins_volumen`: [Jim Wendler](https://www.jimwendler.com/blogs/jimwendler-com/101077382-boring-but-big), [Liftosaur](https://www.liftosaur.com/programs/the531bbb)
- `nsuns_4`: [The Fitness Wiki](https://thefitness.wiki/routines/nsuns-lp/), [Liftosaur](https://www.liftosaur.com/programs/nsuns)
- `ppl_ok_uk_5`: zum Aufbau des Splits [Boostcamp](https://www.boostcamp.app/coaches/bill-wong/push-pull-legs-upper-lower-pplul), [Set For Set](https://www.setforset.com/blogs/news/5-day-workout-split)
- `phat`: [Artikel von Layne Norton](https://biolayne.com/articles/training/phat-power-hypertrophy-adaptive-training/)
- `split_5`: [Liftosaur](https://www.liftosaur.com/programs/bro-split), [Hevy](https://www.hevyapp.com/bro-split-workout-program-guide/)
- `ppl_6`: [The Fitness Wiki](https://thefitness.wiki/reddit-archive/a-linear-progression-based-ppl-program-for-beginners/), [Liftosaur](https://www.liftosaur.com/programs/metallicadpappl)
- `arnold_6`: [Liftosaur](https://www.liftosaur.com/programs/arnold-split), [StrengthLog](https://www.strengthlog.com/arnold-split)

## Eine Vorlage ergänzen

1. Eintrag mit neuer `id` in `PlanTemplateCatalog`. Übungen stehen mit ihrem deutschen kanonischen Namen und müssen eingebaut sein; fehlt eine, kommt sie zuerst in den Übungskatalog (siehe [`AGENTS.md`](../../AGENTS.md)). `id` und Tages-Codes danach nie ändern.
2. Eigene Texte schreiben, nichts aus der Quelle kopieren: Titel, Kurzbeschreibung, Beschreibung, „So steigerst du dich“ und bei einer fremden Programmidee die Nennung. Marken nur nennen, wo sie die Methode bezeichnen. Dazu Namen für neue Tages-Codes. Alles in acht Sprachen:
   - **Android:** `plan_template_program_strings.xml` (`plan_template_<id>_title`, `_summary`, `_about`, `_progress`, `_credit`) und `plan_template_strings.xml` (Oberfläche und Tagesnamen `plan_template_day_<code>`) in `feature/plans/src/main/res/values*/`, Zuordnung in `PlanTemplateTexts.kt`
   - **iOS:** deutsche Schlüssel in `iosApp/ThrymIOS/Plans/IOSPlanTemplateTexts.swift`, Übersetzungen als `manual`-Einträge in `Localizable.xcstrings`
3. Katalogtabelle und Quellen oben ergänzen.

Fehlt ein Text oder Tagesname, schlagen `PlanTemplatePreviewViewModelTest` (Android) und `PlanTemplateTextsTests` (iOS) fehl.

## Code

- Gemeinsam (`shared/src/commonMain/.../plans/templates/`): `PlanTemplate`, `PlanTemplateCatalog`, `PlanTemplateInstaller`; er nutzt `PlanGraphBuilder` wie der Planimport
- Android: `PlanTemplateRepository` (`core/model`, `data`), `feature/plans/.../PlanTemplateListScreen.kt`, `PlanTemplatePreviewScreen.kt`, `PlanTemplatePreviewViewModel.kt`, `PlanTemplateEntryPoints.kt`
- iOS: `IosTrainingFeature.installPlanTemplate`, `iosApp/ThrymIOS/Plans/IOSPlanTemplatesScreen.swift`
- Tests: `PlanTemplateCatalogTest`, `PlanTemplateInstallerTest`, `PlanTemplateTrainingMaxTest` (`:shared`), `PlanTemplateRepositoryImplTest` (`data`), `PlanTemplateInstallTest` und `PlanTemplateFlowTest` (Emulator), `PlanTemplateBridgeTests` (iOS)

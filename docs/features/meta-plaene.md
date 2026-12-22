# Meta-Pläne und Trainingsstart

Ein **Meta-Plan** ist eine Rotation über mehrere Trainingspläne, z. B. Push → Pull → Beine. Ein Plan in einem Meta-Plan heißt in der App **Workout**, im Code `SubPlan`. Die App schlägt jeweils das nächste Workout vor.

Ob ein Plan zu einem Meta-Plan gehört, wird aus dessen Einträgen abgeleitet und nicht gespeichert. Ein Plan kann in mehreren Meta-Plänen stecken. Steht er in einem Meta-Plan mehrfach, zeigen die Listen ihn einmal. Innerhalb eines Meta-Plans lassen sie dessen Namen am Anfang des Plannamens weg („PPL · Push“ im Meta-Plan „PPL“ heißt dort „Push“).

## Pläne-Tab

Ein breiter Umschalter unter dem Titel wechselt zwischen „Pläne“ und „Meta-Pläne“, je mit Anzahl. „+“ bietet je nach Auswahl „Aus Vorlage“ und „Leerer Plan“ oder „Aus Vorlage“ und „Selbst zusammenstellen“ an. Über der Liste führt die Zeile „Vorlagen entdecken“ zu den fertigen Programmen, siehe [Programmvorlagen](programmvorlagen.md). Der Umschalter bleibt auch sichtbar, wenn eine Art noch leer ist; dann zeigt die Liste einen Hinweis, bei den Meta-Plänen mit den Knöpfen „Vorlagen entdecken“ und „Selbst zusammenstellen“.

**„Pläne“** zeigt nur Pläne, die in keinem Meta-Plan stecken; die Anzahl am Umschalter zählt dieselben. Stecken Pläne in Meta-Plänen, steht am Ende eine Zeile wie „3 Pläne in Meta-Plänen“, die zu „Meta-Pläne“ wechselt. Sind alle Pläne in Meta-Plänen, steht dort nur diese Zeile. Der Meta-Plan-Editor bietet weiterhin alle Pläne an.

**„Meta-Pläne“** zeigt je Meta-Plan eine aufklappbare Karte:

- Der Kopf nennt den Namen, die Anzahl der Workouts und das nächste. Ein Tipp klappt die Karte auf oder zu, TalkBack und VoiceOver sagen den Zustand an. Im Menü „…“ liegen „Bearbeiten“ und „Löschen“. Rechnen die Pläne mit Wochen oder Prozentsätzen, zeigt die Karte auch Woche, Zyklus und offene Vorschläge, und im Menü stehen „Trainingsmaxima“ und „Woche ändern“, siehe [Trainingsmaximum](trainingsmaximum.md#bedienung).
- Aufgeklappt steht je Workout eine Zeile in der Reihenfolge des Meta-Plans, das nächste trägt die Marke „Als Nächstes“. Auf Android nennt die Zeile auch das letzte Training des Plans, egal ob es im Meta-Plan oder außerhalb lief; der Startdialog und die Startseite zeigen denselben Wert. Ein Tipp öffnet den Plan-Editor, im Menü liegen „Training starten“, „Bearbeiten“ und „Löschen“.
- Darunter startet ein Knopf („Pull starten“) das nächste Workout. Ein Meta-Plan ohne Workouts zeigt stattdessen einen Hinweis und „Bearbeiten“.
- Anfangs sind alle Karten zugeklappt; ein einzelner Meta-Plan ist offen, bis man ihn zuklappt. Ein aus einer Vorlage angelegter Meta-Plan ist gleich offen. Der Zustand übersteht Tabwechsel und Drehen.

Auf iOS lässt sich zusätzlich wischen: am Kopf für den ganzen Meta-Plan, an einer Zeile nur für dieses Workout, jeweils mit Rückfrage.

## Training starten

Jeder Start aus einem Meta-Plan übergibt Plan **und** Meta-Plan; das Training heißt wie der Plan. Nur so zählt es für die Rotation und bekommt die Ziele des Plans. Läuft schon genau dieses Training, wird es fortgesetzt, bei jedem anderen erscheint eine Meldung.

- **Android:** Im Dialog „Training starten“ (Home) stehen Meta-Pläne oben. Ein Tipp auf die Karte startet das nächste Workout, daneben gibt es **„Überspringen“**. „2 weitere Workouts“ klappt die übrigen auf; ein Tipp startet genau dieses Workout. Darunter stehen nur Pläne außerhalb von Meta-Plänen und das freie Training.
- **iOS:** Der Tab „Training“ zeigt im Leerlauf eine Karte „Meta-Pläne“ mit dem nächsten Workout je Meta-Plan; der Pfeil klappt die übrigen auf. „Trainingspläne“ zeigt nur Pläne außerhalb von Meta-Plänen.
- **Startseite (beide):** Vorgeschlagen wird das nächste Workout des Meta-Plans mit dem jüngsten Ereignis der Rotation (abgeschlossenes Training oder Überspringen, nicht in der Zukunft), ohne Ereignis das des zuletzt angelegten. Meta-Pläne ohne Workouts zählen nicht.

Ein Meta-Plan hat keine eigenen Übungsziele. Ein Training daraus übernimmt beim Start die Ziele, Satzvorgaben und die Pause pro Übung des Plans in denselben Snapshot (`workout_plan_targets`) wie ein Training aus dem Plan selbst.

## Löschen

Beim Löschen eines Meta-Plans stehen zwei Wege zur Wahl:

- **„Nur Meta-Plan“:** Die Workouts bleiben und stehen danach unter „Pläne“, sofern kein anderer Meta-Plan sie nutzt.
- **„Meta-Plan und 3 Pläne“:** Löscht auch die Pläne, die in keinem anderen Meta-Plan stecken, in einer Transaktion. Bleiben Pläne, weil ein anderer Meta-Plan sie nutzt, sagt der Dialog das. Gibt es nichts mitzulöschen, entfällt dieser Weg.

Der Trainingsverlauf bleibt immer erhalten; die Trainings verlieren nur den Bezug zu Plan und Meta-Plan. Beim Löschen eines einzelnen Workouts nennt der Dialog die Meta-Pläne, aus deren Rotation es verschwindet.

Solange ein laufendes Training einen Plan nutzt, lässt er sich nicht löschen, auch nicht zusammen mit seinem Meta-Plan: Mit dem Plan verschwänden die Übungsziele des Trainings und damit alle Übungen ohne Satz. Die App nennt den Grund, gelöscht wird nichts (Android `PlanInUseException`, iOS `PLAN_IN_USE_MESSAGE`). „Nur Meta-Plan“ geht weiterhin.

## Rotation

- Pro Workout zählt das **jüngste Ereignis**: der Start des letzten abgeschlossenen Trainings oder das letzte Überspringen.
- Vorgeschlagen wird das Workout mit dem **ältesten** Ereignis. Ein Workout ohne Ereignis kommt vor allen bereits genutzten.
- Bei Gleichstand entscheidet die Reihenfolge im Meta-Plan.

## Überspringen

- Speichert ein Rotationsereignis (`meta_plan_skips`) und wechselt sofort zum nächsten Workout.
- Erzeugt **kein** Training. Statistik und Verlauf bleiben unverändert.
- Bei nur einem Workout ist die Aktion sichtbar, aber deaktiviert.
- Die Aktion ist gegen Doppeltippen geschützt. Eine Transaktion prüft, ob der Vorschlag noch aktuell ist. Ist er veraltet, wird nichts gespeichert und die Liste neu geladen.

## Gewichtshistorie nach Kontext

Einstellung **„Gewichte zwischen Einzel- und Meta-Plänen teilen“**, Standard: **aus**.

| Einstellung | Training gestartet … | Frühere Trainings, die als Historie dienen |
|---|---|---|
| Aus | als normaler Plan | gleicher Plan, ohne Meta-Plan |
| Aus | innerhalb eines Meta-Plans | gleicher Plan im **selben** Meta-Plan |
| An | beliebig | gleicher Plan, egal in welchem Kontext |

Dieselbe Historie liefert die Gewichtshinweise im aktiven Workout und den Erfolgsindikator.

## Erfolgsindikator im Workout

Eine geplante Übung bekommt einen positiven Hinweis, wenn im letzten relevanten Training der **letzte Nicht-Aufwärmsatz** das **aktuelle** Zielgewicht und die aktuellen Ziel-Wiederholungen erreicht oder überschritten hat. Freie Workouts und Übungen ohne vollständiges Ziel zeigen keinen Indikator.

## Backup

Überspringen-Ereignisse sind Teil des Backups. Ältere Backups ohne dieses Feld importieren mit einer leeren Liste.

## Code

- Gemeinsame Regeln (`shared/src/commonMain/.../plans/`): `MetaPlanMembership` (Zugehörigkeit, exklusive Pläne), `MetaPlanSuggestion` (Vorschlag der Startseite), `MetaPlanNames` (kurze Workout-Namen)
- Rotation, Überspringen und Löschen: `MetaTrainingPlanRepository` / `MetaTrainingPlanDao` (`deleteMetaPlanWithExclusivePlans`); iOS über `SharedStateStore`
- Startdialog: `feature/dashboard/.../PlanSelectionSheet.kt`; iOS `iosApp/ThrymIOS/Workout/IOSWorkoutStartView.swift`
- Pläne-Tab: `feature/plans/.../TrainingPlanListScreen.kt`, `MetaPlanListCard.kt`, `PlanDeleteDialogs.kt`, `PlansGlass.kt` (`PlansModeSwitcher`), Aufklappzustand `MetaPlanExpansion` (`core/designsystem`); iOS `iosApp/ThrymIOS/Plans/IOSPlansScreen.swift`, `IOSMetaPlanCard.swift`, `IOSPlanOverview.swift`
- Editor: `feature/plans/.../MetaPlanEditor*`, iOS `IOSMetaPlanEditorScreen.swift`
- Tests (Emulator): `app/src/androidTest/.../MetaPlanSkipDaoTest.kt`, `MetaPlanCardsFlowTest.kt`, `WorkoutSetDaoContextScopeTest.kt`

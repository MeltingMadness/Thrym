# Übung ersetzen und Alternativen

Im laufenden Plan-Training lässt sich eine Übung A an ihrem Platz durch eine Übung B ersetzen, etwa wenn das Gerät besetzt ist. Im Plan-Editor legst du zu jeder Planübung Alternativen fest, die im Training als Chips unter dem Platz stehen. Was beim Beenden „als Alternative gemerkt“ wird, ist genau so eine Alternative. Android und iOS verhalten sich gleich; die Regeln liegen in `:shared`.

Der Plan ändert sich nur, wenn du beim Beenden ausdrücklich zustimmst. Verlauf, Rekorde und Progression von A und B bleiben ehrlich: Ein Training, das nicht zum Verlauf von B zählen soll, taucht in nichts auf, was eine Aussage über B macht.

## Ersetzen im Training

- **Wo:** Jeder Plan-Platz hat im Menü der Karte „Übung ersetzen“, in der ausführlichen und der [einfachen Ansicht](einfache-trainingsansicht.md), bei [Cardio](cardio.md)-Plätzen und in Supersätzen. Zusatzübungen und freie Trainings haben den Eintrag nicht.
- **Auswahl:** die Übungsauswahl im Einzelmodus. Oben stehen unter „Alternativen“ die Alternativen dieses Platzes. Angeboten wird nur die gleiche Art (Kraft für Kraft, Cardio für Cardio). Ausgeschlossen sind A, der aktuelle Ersatz, archivierte Übungen und Übungen, die gerade an einem anderen Platz Ersatz sind. Steht B an einer anderen Stelle im Plan oder läuft B schon als Zusatzübung, ist das erlaubt. Über die Suche lässt sich eine neue Übung anlegen; sie beginnt mit Kategorie und Muskelgruppe von A (ein Cardio-Platz legt also Cardio an) und wird sofort als B übernommen. Wird gerade noch ein Satz gespeichert, wartet der Tausch darauf, statt verloren zu gehen.
- **„Verlauf von B übernehmen?“:** Die Frage kommt nur, wenn B schon Sätze hat, die zu seinem Verlauf zählen, egal in welchem Plan. „Du hast B schon trainiert. Soll dieses Training zum Verlauf dieser Übung zählen?“ mit „Ja, Werte übernehmen“ und „Nein, getrennt halten“. Ohne solche Sätze gibt es keine Frage, und das Training zählt.
  - **Ja:** Vorbelegung und „Letztes Training“ kommen aus B's eigenem Verlauf. Gesucht wird erst so, wie „Gewichtsverlauf über Pläne teilen“ es vorgibt; findet sich dort nichts, greift der gesamte Verlauf von B. Die Sätze zählen ganz normal für B.
  - **Nein:** Gewicht und Wiederholungen sind leer. Die Sätze stehen im Training, im Verlauf und in den Trainingssummen, zählen aber nicht zum Verlauf von B (siehe unten). Die Karte sagt „Zählt nicht zum Verlauf von B“.
- **Chip:** Die Alternativen stehen unter Ziel und Schema des Platzes, bei geöffneter und bei zugeklappter Karte. Ein Tipp auf eine tauscht ohne Frage, und das Training zählt für B. Wer dieselbe Übung über die Auswahl nimmt, bekommt die Frage wie bei jeder anderen.
- **Was B übernimmt:** Platz, Reihenfolge, Supersatz, Pause sowie Satzzahl und Wiederholungen bzw. Cardio-Ziel der noch offenen Sätze, aber keine Gewichte, Prozentwerte, Trainingsmaxima oder RPE/RIR-Vorgaben. Die Zeile über der Eingabe nennt nie den Plan als Quelle: Sie sagt „Werte aus dem letzten Satz“ bzw. „Gewicht aus dem letzten Training“, und ohne eigene Werte steht dort, was eine Zusatzübung zeigt (Android keine Zeile, iOS „Werte für diesen Satz“). Kennt B noch kein Gewicht, bleibt das Gewichtsfeld leer. Coach und Deload-Anpassung behandeln B wie eine Zusatzübung: Ein Deload kürzt B's offene Sätze nicht. Die kommenden Zeilen zeigen in beiden Ansichten B's eigene Vorbelegung und nur die Wiederholungen des Platzes; ohne bekanntes Gewicht bleibt das Gewicht offen, „Körpergewicht“ steht dort nur bei einer Eigengewichtsübung, die schon mit 0 kg trainiert wurde. Bei „Nein“ füllen sich die Wiederholungen nach B's erstem Satz wie bei „Ja“: bei individuellen Satzvorgaben die des nächsten Platzes, sonst die des letzten Arbeitssatzes.
- **Sätze, die A schon hatte,** bleiben bei A und zählen normal für A. Auf der Karte stehen sie oben als „Vorher: A · 1 Satz“; gezählt werden alle Sätze außer Aufwärmsätzen, und hatte A nur Aufwärmsätze, fehlt die Zeile. Für den Platz zählen A's Arbeitssätze mit: Waren 3 Sätze geplant und A hatte 1, zeigt B noch 2 offene, und der Fortschritt bleibt bei 1/3. Bei individuellen Satzvorgaben nimmt B die noch offenen Einträge, von ihnen nur Wiederholungen bzw. Cardio-Ziel. B's Sätze sind ab 1 nummeriert. Kopfzeile, Abschluss und Zusammenfassung zählen A's Sätze mit; die Zusammenfassung zeigt A mit diesen Sätzen als eigene Zeile vor B. Rekordtafel und Kraftmarken des Abschlusses sehen A ebenso.
- **Zurück oder weiter:** Auf einem ersetzten Platz ist der erste Chip „Zurück zu A“, dahinter die übrigen Alternativen. „Zurück zu A“ hebt den Ersatz auf, ein Tausch zu C (A→B→C) macht C zum Ersatz. B's geloggte Sätze bleiben in beiden Fällen als Zusatzübung B im Training und behalten ihr „zählt / zählt nicht“; zählen sie nicht, sagt auch die Karte der Zusatzübung „Zählt nicht zum Verlauf von B“.
- **Wieder zurück zu B** (A→B→A→B) ist erlaubt. B's freie Sätze hängen sich wieder an den Platz, die frühere Antwort gilt ohne neue Frage. Eine Zusatzübung B, die nie Ersatz war, kann einen Platz übernehmen; ihre Sätze wandern mit, die Frage entfällt.
- **Anzeige:** Der Kartenkopf zeigt B und darunter „statt A“. TalkBack und VoiceOver lesen „B, ersetzt A“.

**Regel:** Alle Sätze einer Übung ohne Planplatz haben innerhalb eines Trainings dasselbe „zählt / zählt nicht“. Die Antwort steht fest, sobald B den ersten freien Satz hat.

## Beim Beenden

- Gibt es einen ersetzten Platz, zeigt das Beenden-Blatt den Abschnitt „Ersetzte Übungen“ mit einer Zeile „B statt A“ je Platz und drei Optionen. Bis der Plan gelesen ist, steht dort auf Android ein Ladekreis, und Beenden ist gesperrt. Auf iOS öffnet das Blatt dann in voller Höhe, sodass alle Optionen und beide Knöpfe ohne Ziehen erreichbar sind. TalkBack und VoiceOver lesen jede Zeile als Überschrift ihrer Optionen und nennen bei jeder Option die Zeile („B statt A: Als Alternative merken“).
  - **Als Alternative merken** (vorgewählt): B kommt ans Ende der Alternativen dieser Planübung.
  - **A durch B ersetzen:** Die Planübung bekommt B. Satzzahl, Wiederholungen, Satzvorgaben ohne Gewichte, Pause, Supersatz und Progressionsregel bleiben, die Zielgewichte werden geleert. A wird erste Alternative von B, die übrigen Alternativen bleiben ohne B. Bei Plätzen mit Trainingsmaximum oder Prozentvorgaben fehlt die Option, weil B kein Trainingsmaximum hat.
  - **Nicht ändern.**
- Ist B im Plan schon Alternative von A, fehlt „Als Alternative merken“, und „Nicht ändern“ ist vorgewählt. Maßgeblich ist der Plan beim Beenden, nicht der Snapshot vom Start.
- Gefragt wird nur nach dem letzten Ersatz eines Platzes. Ein Platz, der wieder A hat, hat nichts zu entscheiden.
- Die Entscheidungen werden mit dem Abschluss in einem Schritt gespeichert: auf Android in der Transaktion von `finishWorkout`, auf iOS im Befehl `workout.finish`. **Das Beenden scheitert nie an einer Entscheidung.** Enthält `(planId, orderIndex)` nicht mehr A, weil der Plan geändert oder gelöscht wurde, oder ist B schon eingetragen, wird die Entscheidung für diesen Platz still übersprungen. Doppelte Einträge entstehen nicht.

## Alternativen im Plan-Editor

- Jede Planübung hat unten den Bereich „Alternativen“ mit Chips und „+“. „+“ öffnet die Übungsauswahl in Mehrfachauswahl, mit denselben Ausschlüssen (gleiche Art, nicht die Übung selbst, keine Doppelten). Nur das ✕ eines Chips entfernt ihn, ein Tipp auf den Chip selbst tut nichts. Eine neue Übung, die aus dieser Auswahl angelegt wird, beginnt mit Kategorie und Muskelgruppe der Planübung. Die Reihenfolge ist die des Hinzufügens, eine Obergrenze gibt es nicht; lange Listen brechen um.
- Die Hauptübung lässt sich wie bisher nicht wechseln, nur entfernen und neu hinzufügen. Die Alternativen gehören zur Zeile. Steht eine Übung zweimal im Plan, hat jedes Vorkommen eigene Alternativen.
- Archivierte Alternativen stehen ausgegraut mit „Archiviert“ im Editor und erscheinen im Training nicht als Chip.
- Installierte [Programmvorlagen](programmvorlagen.md) starten ohne Alternativen.
- Ist eine eigene Übung irgendwo Alternative oder Ersatz, gilt sie als benutzt: Android archiviert sie beim Löschen, iOS lehnt das Löschen mit dem bekannten Hinweis ab, und der Wechsel zwischen Kraft und Cardio ist gesperrt.

## Was zum Verlauf einer Übung zählt

Sätze mit „zählt nicht“ (`excludedFromExerciseHistory`) fehlen bei allem, was eine Aussage über die Übung macht: Übungsseite (Statistik, Kurven, e1RM, letzte Einheiten, Cardio-Bestwerte), `personal_records` und Live-Rekorde, Satzmarken, Rekordtafel und Highlights beim Abschluss, Kraftmarken, Vorbelegung und „Letztes Training“, „schon trainiert?“ für die Frage oben, „N-mal trainiert / zuletzt“ in der Übungsliste, erster Wert und Vorschläge für das [Trainingsmaximum](trainingsmaximum.md), e1RM-Trend im Deload, Kraft-Trend der Trainingsbereitschaft, XP für Rekorde und Marken ([Level und XP](level-und-xp.md)).

Sie zählen bei allem, was über das Training als Ganzes spricht: Verlaufsliste, Suche und Trainingsdetail (mit „Zählt nicht zum Verlauf von B“), Volumen des Trainings, Wochen-, Muskel- und rollierendes Volumen, Cardio-Minuten pro Woche, RPE-Anstieg und Versagensquote im Deload, XP für Training, Comeback und Wochenziel, Serie und Wochenziel, „zuletzt benutzt“ in der Übungsauswahl.

Die Entscheidung lässt sich nachträglich nicht umschalten.

## Progression und Trainingsmaximum

- Der [Progressions-Coach](progressions-coach.md) überspringt einen ersetzten Platz, als hätte es ihn in diesem Training nicht gegeben: keine Zeile, kein Vorschlag, die Vergleichskette von A läuft beim nächsten Mal mit dem vorigen Training weiter. Das gilt beim Erzeugen, beim Nachholen fehlender Ergebnisse und bei der Suche nach dem vorigen Ziel. A's Sätze von vor dem Tausch zählen damit nicht für A's Progression, wohl aber für Rekorde und Verlauf von A.
- Ein ersetzter Platz macht ältere offene Vorschläge für A nicht veraltet.
- Bei Programmen mit Trainingsmaximum fehlt eine ersetzte Karte bei den Vorschlägen. Die Woche gilt trotzdem als trainiert, nicht als verpasst.
- Die Trainingsbereitschaft überspringt ersetzte Plätze, damit A's Teilsätze keine Leistungsdelle vortäuschen.
- „Planänderungen prüfen“ lässt ersetzte Plätze in Vorschau und Übernahme aus.

## Daten (Room 19, Backup-Schema 19)

Alles additiv, ohne neue Tabelle und ohne neuen Fremdschlüssel. Migration 18→19 hat fünf `ALTER TABLE ADD COLUMN`; iOS hebt `training-state.json` beim ersten Start auf Schema 19.

| Ort | Feld | Bedeutung |
|---|---|---|
| `workout_sets` / `BackupWorkoutSet` | `excludedFromExerciseHistory` (`INTEGER NOT NULL DEFAULT 0`, im JSON nur bei `true`) | Satz zählt nicht zum Verlauf der Übung. Nur bei Sätzen ohne `planTargetSnapshotId`. |
| `workout_plan_targets` / `BackupWorkoutPlanTarget` | `replacementExerciseId` (nullable) | B am Platz von A in diesem Training |
| | `replacementCountsForHistory` (nullable) | Antwort auf „Verlauf übernehmen?“; gesetzt genau dann, wenn `replacementExerciseId` gesetzt ist |
| | `alternativeExerciseIdsJson` (`TEXT NOT NULL DEFAULT '[]'`) / `alternativeExerciseIds` | beim Start eingefrorene Alternativen |
| `plan_exercises` / `BackupPlanExercise` | `alternativeExerciseIdsJson` / `alternativeExerciseIds` | Alternativen der Planübung |

- Das Kennzeichen am Satz setzt der Store beim Einfügen selbst: Ein Satz mit Planplatz zählt immer. Ein freier Satz von B übernimmt das Kennzeichen von B's freien Sätzen in diesem Training, sonst gilt `!replacementCountsForHistory`, wenn B gerade Ersatz ist, sonst zählt er. Bearbeiten behält das Kennzeichen. Rückgängig nach dem Löschen gibt das ursprüngliche Kennzeichen mit (Android `restoreSet`, iOS `restoredExcludedFromExerciseHistory` beim Speichern des Satzes); der Store übernimmt es nur, wenn B's übrige freie Sätze nichts anderes sagen.
- Hat B beim Tausch schon freie Sätze, wird `replacementCountsForHistory` aus deren Kennzeichen abgeleitet, statt eine neue Antwort anzunehmen.
- Pro Training ist eine Übung höchstens an einem Platz Ersatz. `replacementExerciseId` ≠ `exerciseId`, gleiche Art. Alternativen: existierende IDs, keine Doppelten, nicht die eigene Übung, gleiche Art.
- Ein Platz zeigt die Sätze mit seinem Snapshot (A's Sätze von vorher) und die freien Sätze von `replacementExerciseId`. Diese stehen nicht zusätzlich als Zusatzübung im Training.
- Der Validator lehnt die neuen Felder in Backups unter Schema 19 ab (`EXERCISE_SWAP_BACKUP_SCHEMA_VERSION`). Ältere Backups importieren weiter.

## Umsetzung

| | Ort |
|---|---|
| Regeln | `ExerciseSwapRules` (`shared/.../workout/ExerciseSwap.kt`), `AlternativeExerciseIds` (`shared/.../plans/`), Store-Befehle `workout.replaceExercise` und `workout.finish` in `SharedStateStore` |
| Android, Daten | `WorkoutRepository.replaceExercise`, `finishWorkout(sessionId, decisions)`, `restoreSet`, `hasCountedHistory`; gefilterte Abfragen in `WorkoutSetDao`, `isExerciseReferenced` in `ExerciseDao` |
| Android, Training | `ExerciseSwapUi.kt`, `ExerciseSwapRows.kt`, `ExercisePickerSheet.kt` in `feature/workout` |
| Android, Plan | `PlanAlternatives.kt` in `feature/plans` |
| iOS | `Workout/IOSWorkoutReplacement.swift`, `Plans/IOSPlanAlternatives.swift`, `IOSTrainingStore.replaceExercise` |

Tests: `ExerciseSwapStoreTest`, `ExerciseSwapRulesTest` und `ExerciseSwapBackupTest` (`:shared`); `ExerciseSwapRepositoryTest`, `WorkoutSetDaoHistoryExclusionTest`, `ThrymDatabaseMigrationTest` (18→19), `ExerciseSwapRowsTest`, `ExerciseSwapFlowTest` und `PlanAlternativesFlowTest` (Android); `ExerciseReplacementTests`, `ExerciseSwapBridgeTests` und `PlanAlternativesTests` (iOS).

`ExerciseSwapFlowTest` spielt „ersetzen, loggen, beenden, als Alternative merken, nächster Start zeigt den Chip“ auf dem Emulator durch. Auf iOS deckt denselben Ablauf `testReplaceLogFinishRememberAndChipOnNextStart` in `ExerciseReplacementTests` ab, als Flow-Test gegen den echten Store statt als XCUITest.

## Was bewusst fehlt

Ersetzen von Zusatzübungen und in freien Trainings, nachträgliches Umschalten von „zählt / zählt nicht“, Alternativen in den eingebauten Programmvorlagen, Progression für B am ersetzten Platz.

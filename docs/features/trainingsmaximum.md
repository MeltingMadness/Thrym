# Trainingsmaximum, Programmwochen und Cardio

Grundlage für Programme, die in Prozent eines Trainingsmaximums rechnen (etwa 5/3/1), für Programme mit mehreren Wochen und für Cardio-Sätze.

Stand: Datenmodell, Speicherung und Backup sind in `:shared`, auf Android und auf iOS umgesetzt. Beide Plattformen benutzen die Rechenregeln aus `:shared` beim Trainingsstart, beim Wochenwechsel und für Vorschläge (siehe [Anbindung](#anbindung)). Es gibt noch keine Bedienelemente: Die neuen Schemata und die Kategorie „Cardio“ werden angezeigt, wenn sie in den Daten vorkommen, aber nicht zur Auswahl angeboten. Der Planeditor zeigt auf beiden Plattformen Übungen mit Prozent-, Wochen-, AMRAP- oder Cardio-Vorgaben unverändert an und lässt deren Satzvorgaben und Progression nicht bearbeiten; beim Speichern bleiben sie erhalten.

## Trainingsmaximum

- `trainingMaxes` (Android: Tabelle `training_maxes`) ist ein Verlauf mit `exerciseId`, `valueKg` (über 0 bis 1000 kg) und `recordedAt`. Aktuell ist der Eintrag mit dem jüngsten `recordedAt`, bei Gleichstand der mit der höchsten ID (`currentTrainingMax`, `TrainingMaxDao.getCurrent`).
- Das Trainingsmaximum gehört zur Übung, nicht zum Plan. Wird ein Plan gelöscht, bleibt es.

## Satzvorgaben

`PlannedSet` (`shared/src/commonMain/kotlin/com/thrym/shared/plans/PlannedSet.kt`) hat zusätzliche Felder. Sie stehen nur im JSON, wenn sie gesetzt sind; Pläne ohne sie behalten ihren exakten Text.

| Feld | Bedeutung |
|---|---|
| `percent` | Prozent des Trainingsmaximums, 5 bis 150 in 0,5er-Schritten. Im Plan ist `weightKg` dann 0 |
| `percentOfExerciseId` | Übung, deren Trainingsmaximum gilt; leer heißt die eigene. Nach einem Übungstausch wird ein Bezug auf die eigene Übung geleert |
| `amrap` | So viele Wiederholungen wie möglich, `reps` ist das Minimum. Nur für Arbeitssätze |
| `week` | Programmwoche 1 bis 12, lückenlos ab 1; leer heißt jede Woche |
| `trainingMaxKg` | Nur im gestarteten Training: das Trainingsmaximum, mit dem `weightKg` berechnet wurde |
| `cardio` | Cardio-Vorgabe; `reps` ist der Platzhalter 1, `weightKg` 0 |

`PlannedSets.valid` prüft Pläne, `PlannedSets.validInWorkout` die Kopie im gestarteten Training: Dort gibt es nur eine Woche, und jeder Prozentsatz hat sein Gewicht und sein Trainingsmaximum. `targetSets` ist im Plan die Zahl der Arbeitssätze in Woche 1.

## Schemata

`TM_CYCLE` (Steigerung nach einem Programmzyklus) und `TM_AMRAP` (Steigerung nach dem Ergebnis des AMRAP-Satzes) brauchen im Plan mindestens einen Satz in Prozent des eigenen Trainingsmaximums. Der normale Progressions-Coach überspringt sie wie `MANUAL` (`ProgressionSchemes.hasNoTargetSuggestion`).

## Programmstand und Kategorie

- Meta-Pläne speichern `programCycle` und `programWeek` (beide ab 1) und die Startzeiten von Woche und Zyklus. Beim Speichern eines Meta-Plans kommen diese Werte immer aus dem Speicher, nie aus dem Formular, damit ein länger offener Editor die Woche nicht zurücksetzt.
- Pläne und Meta-Pläne haben optional eine Kategorie: freier Text mit 1 bis 40 Zeichen.

## Rechenregeln

Alle Regeln sind reine Funktionen in `shared/src/commonMain/kotlin/com/thrym/shared/trainingmax/` und gelten für beide Plattformen.

### Gewichte (`TrainingMaxWeights`)

- **Satzgewicht:** Trainingsmaximum × Prozent, kaufmännisch auf 2,5 kg oder 5 lb gerundet (eine Hälfte geht nach oben), mindestens ein Schritt. Es zählt die Einheit der App beim Start; gerundet wird in dieser Einheit. Das Trainingsmaximum selbst darf zwischen den Schritten liegen.
- **Erstes Trainingsmaximum:** 85 % (Einsteiger) oder 90 % des besten geschätzten 1RM der letzten 12 Wochen, gerechnet aus Arbeitssätzen mit 1 bis 8 Wiederholungen. Gibt es keine, gilt der gespeicherte Rekord, sonst bleibt das Feld leer. Alternativ kommt es aus einem eingegebenen Satz „Gewicht × Wiederholungen“. Gerundet wird kaufmännisch: 140 kg Maximalkraft ergeben bei 90 % 125 kg, nicht 127,5 kg.
- **Einheitenwechsel:** Passt der gespeicherte Schritt nicht zur Einheit der App, gilt der übliche der neuen Einheit (2,5 kg ↔ 5 lb, 5 kg ↔ 10 lb). Das Ergebnis wird auf das neue Raster gerundet und liegt mindestens 2,5 kg oder 5 lb höher. Dasselbe gilt, wenn das Trainingsmaximum sichtbar aus der anderen Einheit stammt (95,25 kg aus 210 lb), der Schritt aber passt. Ein laufendes Training bleibt, wie es ist.
- **Rücknahme:** 90 % des Trainingsmaximums (`backoffPercent`), auf das Raster abgerundet.

### Trainingsstart (`TrainingMaxTargets`)

- Das gestartete Training bekommt nur die Sätze seiner Woche. Jeder Prozentsatz behält seinen Prozentwert und bekommt Gewicht und Trainingsmaximum dazu. Das ändert sich danach nicht mehr.
- In einem Programm mit mehreren Wochen tragen alle Sätze einer Übung mit Prozent- oder Wochenvorgaben die Programmwoche, auch das 5×10 ohne eigene Woche. Daran erkennt der Vorschlag am Zyklusende, in wie vielen Wochen etwas verfehlt wurde.
- Ohne Trainingsmaximum gibt es keinen Start. `missingExerciseIds` nennt die fehlenden, auch die der Bezugsübungen.

### Woche und Zyklus (`ProgramWeeks`)

- Ein Meta-Plan ist ein **Programm**, sobald einer seiner Pläne Wochen oder das Schema `TM_CYCLE` hat. Dann beginnen Woche 1 und Zyklus 1. Fällt beides weg, geht der Programmstand auf die Standardwerte zurück.
- Das Programm hat so viele Wochen wie die Übung mit den meisten. Eine Übung mit weniger Wochen fängt früher wieder von vorn an.
- Eine Woche hat keine feste Länge. Sie ist fertig, wenn jeder verschiedene Plan darin trainiert oder übersprungen wurde. Es zählen beendete Trainings, die aus diesem Programm gestartet wurden, aber keine im Deload. Steht ein Plan zweimal im Meta-Plan, genügt ein Training.
- Nach der letzten Woche beginnt Woche 1 des nächsten Zyklus. Wird der letzte offene Plan gelöscht, ist die Woche ebenfalls fertig.
- Die neue Woche beginnt jetzt, aber nie vor dem letzten Ereignis: Wird „Überspringen“ mit einer Zeit in der Zukunft gespeichert, zählt es nicht auch noch für die neue Woche. Ein Training zählt ab dem Wochenbeginn, ein Überspringen erst danach.
- „Woche ändern“ bleibt im selben Zyklus und führt deshalb zu keinem Vorschlag.
- Gehört ein Plan zu mehreren Programmen, zählt jedes für sich. Ein Plan mit Wochen ohne Programm fragt nach der Woche; vorgewählt ist die nach dem letzten Training.

### Neues Trainingsmaximum (`TrainingMaxSuggestions`)

Vorschläge werden nicht gespeichert, sondern aus den Daten berechnet. Korrigierte Wiederholungen ändern also auch den Vorschlag. Jede Entscheidung schreibt einen Eintrag in den Verlauf, auch „Unverändert“; „Später“ schreibt nichts. Die Zeit des Eintrags (`entryTime`) liegt immer so, dass der Vorschlag danach geschlossen ist, auch wenn die Uhr zurückgestellt wurde. „Steigerungen automatisch übernehmen“ gilt nur für Erhöhungen.

**Steuernder Satz** ist der AMRAP-Satz mit dem höchsten Prozentwert des eigenen Trainingsmaximums. Gewertet wird der erste aufgezeichnete Arbeitssatz derselben Karte mit mindestens diesem Gewicht (Toleranz 0,1 kg), egal an welcher Stelle er steht. Bei einem niedrigen Trainingsmaximum runden andere Arbeitssätze auf dasselbe Gewicht (95 % und 90 % von 35 kg ergeben beide 32,5 kg). Dann müssen alle diese Sätze aufgezeichnet sein, und der steuernde wird nach seiner Stelle unter ihnen bestimmt; fehlt einer, gilt der steuernde Satz als fehlend. Hat eine Karte keinen AMRAP-Satz, müssen alle ihre Prozentsätze geschafft sein, in beliebiger Reihenfolge.

**`TM_CYCLE`: einmal je Übung am Ende eines Zyklus.** Offen ist der Vorschlag, wenn das Trainingsmaximum älter ist als der laufende Zyklus. Gewertet werden die Trainings dieses Programms dazwischen, ohne Deload.

| Ergebnis | Vorgewählt |
|---|---|
| Alle Mindestzahlen geschafft | ein Schritt mehr (in den Vorlagen 2,5 kg / 5 lb für Bank und Schulter, 5 kg / 10 lb für Kniebeuge und Kreuzheben) |
| In einer Woche verfehlt | unverändert |
| In mindestens `stallThreshold` Wochen verfehlt (Standard 2) | 10 % weniger |
| Steuernder Satz fehlt oder war zu leicht, eine Woche wurde übersprungen, oder es gab kein Training | Nachfrage, vorgewählt ist „Unverändert“ |

Eine Woche gilt für eine Übung als übersprungen, wenn darin ein Plan mit ihr übersprungen wurde und sie auch in keinem anderen Plan trainiert wurde. Überspringen speichert keine Woche. Zu welcher es gehört, ergibt sich deshalb aus der Reihenfolge der Trainings und der übersprungenen Pläne (`ProgramWeeks.pastWeeks`); im Zweifel wird nachgefragt.

Haben mehrere Karten derselben Übung verschiedene Regeln, gilt die vorsichtigste: kleinster Schritt, kleinste Rücknahme, höchste Schwelle.

**`TM_AMRAP`: nach jedem Training.** Es zählt das letzte gewertete Training, das mit dem aktuellen Trainingsmaximum begonnen wurde. Wer es während des Trainings ändert, bekommt für dieses Training keinen Vorschlag.

| Wiederholungen im 1+-Satz | Vorschlag |
|---|---|
| 1 | nichts |
| 2 bis 5 | ein Schritt (2,5 kg / 5 lb) |
| ab 6 | zwei Schritte (5 kg / 10 lb) |

- Gezählt werden die Wiederholungen über der Mindestzahl. Ein 3+-Satz steigert also ab 4 Wiederholungen und doppelt ab 8.
- Eine Karte ohne AMRAP-Satz (Schulterdrücken in der 4-Tage-Fassung) steigert um einen Schritt, wenn alle Sätze geschafft sind.
- Fehlt der steuernde Satz, wird das Training nicht gewertet.
- `stallThreshold` gewertete Trainings in Folge ohne Steigerung seit dem letzten Eintrag: 10 % weniger. Die nSuns-Vorlage muss dafür 3 setzen, der Standardwert ist 2.

### Deload

Die Regel steht in `:shared`, die Trainingsansicht benutzt sie noch nicht: Bis dahin gilt für Prozentsätze die normale Deload-Anzeige.

`TrainingMaxTargets.forDeload` zeigt je Karte die ersten drei Prozent-Arbeitssätze mit höchstens 40, 50 und 60 %, mindestens 5 Wiederholungen und ohne AMRAP. Aufwärmsätze bleiben, Arbeitssätze mit festem Gewicht entfallen. Das ändert nur die Anzeige, nicht die gespeicherte Vorgabe. Ein Training im Deload beendet keine Woche, die Rotation läuft aber weiter. Deshalb kann eine Einheit in dieser Woche doppelt vorkommen.

## Anbindung

`TrainingPrograms` verbindet die Regeln mit den gespeicherten Daten. Eingabe ist auf beiden Plattformen ein `BackupPayloadV1`: iOS hat den ganzen Stand darin, Android füllt nur die Zeilen, die eine Funktion nennt (`TrainingMaxRepositoryImpl`).

- **Start** (`prepareStart`, `resolveStart`): `prepareStart` sagt der Oberfläche vorher, ob ein Programm oder eine Woche zu wählen ist und welche Trainingsmaxima fehlen. Der Start selbst prüft dasselbe noch einmal. Fehlt etwas, bricht er mit `ProgramException` ab und schreibt nichts. Ein Plan, der zu genau einem Programm gehört, startet in diesem Programm, auch wenn er nicht aus dem Meta-Plan geöffnet wurde. Prozentsätze bei Übungen mit Körpergewicht oder Unterstützung verhindern den Start. Pläne ohne Wochen und Prozente werden unverändert kopiert.
- **Wochenwechsel** (`advancedMetaPlans`): läuft in derselben Transaktion nach Beenden, Überspringen, dem Speichern und Löschen von Plänen und Meta-Plänen, nach dem Hinzufügen einer Vorlage und vor jedem Start. Ein gelöschtes Training dreht die Woche nicht zurück.
- **Trainingsmaximum:** Ein Befehl schreibt den ersten Wert, eine Korrektur und jede Entscheidung über einen Vorschlag. Er schließt alle offenen Vorschläge der Übung, auch die aus mehreren Programmen. Automatisch übernommen wird nur, wenn alle offenen Vorschläge der Übung Erhöhungen sind; es gilt die kleinste. Das passiert nach dem Beenden und noch einmal in der Transaktion jedes Planstarts, damit auch ein Zyklus zählt, der durch Überspringen oder durch einen gelöschten Plan endet. Das neue Training rechnet dann schon mit dem neuen Wert.
- **Android:** `TrainingMaxRepository` und `WorkoutRepository.startWorkout(week = …)`. **iOS:** die Befehle `trainingmax.set`, `metaplan.setWeek` und `workout.start` mit `unitSystem`, `week` und `autoApplyProgression` sowie die Abfragen `workoutStartJson`, `programsJson`, `trainingMaxSuggestionsJson` und `firstTrainingMaxKg` in `IosTrainingFeature`.

Sonst gilt für Übungen mit Prozentsätzen:

- „Satzwerte übernehmen“ lässt Übungen mit Prozent, Wochen oder Cardio aus. Bei einem AMRAP-Satz mit festem Gewicht bleibt die Mindestzahl stehen, nur das Gewicht wird übernommen.
- Es gibt keine Empfehlung für den nächsten Satz und kein „Ziel erreicht“.
- Sie zählen nicht im e1RM-Trend der Deload- und Readiness-Erkennung, weil das geschätzte 1RM über eine Welle auch bei genau erfülltem Plan sinkt. In Muskelvolumen und Muskelbelastung zählen sie weiter.

## Cardio

- Ein Cardio-Satz ist ein `NORMAL`-Satz mit 0 Wiederholungen, 0 kg und einem `CardioBlock`: Dauer, Strecke oder ein vollständiger Intervallblock (Runden, Belastung, Pause). Room speichert ihn in fünf Spalten, das Backup verschachtelt als `cardio`.
- `isLogged` (Wiederholungen oder Cardio) sagt, ob etwas gemacht wurde. `isStrengthSet` (kein Cardio) entscheidet, was zählt: Muskelvolumen, Muskelbelastung, Versagensquote, Rekorde und e1RM berücksichtigen nur Kraftsätze.
- Zwischen Kraft und Cardio lässt sich die Kategorie einer Übung nur wechseln, solange es keine Sätze oder Pläne zu ihr gibt.

## Löschen

- Eine eigene Übung, auf deren Trainingsmaximum ein Plan oder ein Training verweist, wird archiviert statt gelöscht. Ein Trainingsmaximum allein verhindert das Löschen nicht; es wird mitgelöscht.
- „Daten zurücksetzen“ löscht alle Trainingsmaxima, auch die der eingebauten Übungen.

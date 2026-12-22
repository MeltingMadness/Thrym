# Trainingsmaximum und Programmwochen

Grundlage für Programme, die in Prozent eines Trainingsmaximums rechnen (etwa 5/3/1), und für Programme mit mehreren Wochen. Cardio steht in [`cardio.md`](cardio.md).

Stand: Datenmodell, Speicherung und Backup sind in `:shared`, auf Android und auf iOS umgesetzt. Beide Plattformen benutzen die Rechenregeln aus `:shared` beim Trainingsstart, beim Wochenwechsel und für Vorschläge (siehe [Anbindung](#anbindung)). Trainingsstart, Training, Abschluss, Pläne-Tab und Plan-Editor zeigen und bearbeiten, was ein Programm braucht (siehe [Bedienung](#bedienung)).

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
| `cardio` | Cardio-Vorgabe, siehe [`cardio.md`](cardio.md); `reps` ist der Platzhalter 1, `weightKg` 0 |

`PlannedSets.valid` prüft Pläne, `PlannedSets.validInWorkout` die Kopie im gestarteten Training: Dort gibt es nur eine Woche, und jeder Prozentsatz hat sein Gewicht und sein Trainingsmaximum. `targetSets` ist im Plan die Zahl der Arbeitssätze in Woche 1.

## Schemata

`TM_CYCLE` (Steigerung nach einem Programmzyklus) und `TM_AMRAP` (Steigerung nach dem Ergebnis des AMRAP-Satzes) brauchen im Plan mindestens einen Satz in Prozent des eigenen Trainingsmaximums. Der normale Progressions-Coach überspringt sie wie `MANUAL` (`ProgressionSchemes.hasNoTargetSuggestion`).

## Programmstand und Kategorie

- Meta-Pläne speichern `programCycle` und `programWeek` (beide ab 1) und die Startzeiten von Woche und Zyklus. Beim Speichern eines Meta-Plans kommen diese Werte immer aus dem Speicher, nie aus dem Formular, damit ein länger offener Editor die Woche nicht zurücksetzt.
- Pläne und Meta-Pläne haben optional eine Kategorie: freier Text mit 1 bis 40 Zeichen, siehe [`kategorien.md`](kategorien.md).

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
- „Woche ändern“ bleibt im selben Zyklus und führt deshalb zu keinem Vorschlag. Eine so ausgelassene Woche gilt am Zyklusende nicht als geschafft.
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
| Steuernder Satz fehlt oder war zu leicht, eine Woche wurde übersprungen oder ausgelassen, oder es gab kein Training | Nachfrage, vorgewählt ist „Unverändert“ |

Eine Woche gilt für eine Übung als übersprungen, wenn darin ein Plan mit ihr übersprungen wurde und sie auch in keinem anderen Plan trainiert wurde. Überspringen speichert keine Woche. Zu welcher es gehört, ergibt sich deshalb aus der Reihenfolge der Trainings und der übersprungenen Pläne (`ProgramWeeks.pastWeeks`); im Zweifel wird nachgefragt.

Eine Woche gilt als ausgelassen, wenn sie in der Reihenfolge der trainierten Wochen fehlt (`ProgramWeeks.leavesOutAWeek`): weil „Woche ändern“ über sie hinwegging oder ihr Training gelöscht wurde. Die erste trainierte Woche darf jede sein, wer zu einer früheren Woche zurückgeht, lässt keine aus, und eine übersprungene Woche lässt sich bis zur letzten Woche des Zyklus nachholen.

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

### Ersetzte Karten

Wurde eine Karte im Training durch eine andere Übung ersetzt ([`uebung-ersetzen.md`](uebung-ersetzen.md)), fehlt sie bei den Vorschlägen von `TM_CYCLE` und `TM_AMRAP`. Die Woche gilt trotzdem als trainiert, nicht als verpasst. Beim Beenden fehlt für solche Karten „A durch B ersetzen“, weil B kein Trainingsmaximum hat. Sätze, die nicht zum Verlauf ihrer Übung zählen, fließen weder in den ersten Wert noch in Vorschläge ein.

### Deload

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

## Bedienung

**Start.** Jeder Startweg fragt zuerst `prepareStart`. Gehört ein Plan zu mehreren Programmen, wählst du das Programm; hat er Wochen, gehört aber zu keinem Programm, die Woche. Fehlt ein Trainingsmaximum, öffnet sich vor dem Start das Blatt „Trainingsmaximum“ mit einem Feld je Übung. Vorbelegt ist der Vorschlag aus den bisherigen Sätzen; alternativ rechnet „Gewicht × Wiederholungen“ den Wert aus einem schweren Satz. Abbrechen startet nichts und speichert nichts. Pläne ohne Prozente und Wochen starten wie bisher ohne Nachfrage.

**Training** (ausführlich und einfach).

- Im Kopf der Übung steht „Woche 2 · TM 90 kg“, am aktiven Satz „90 % von 90 kg“, bei AMRAP mit Ziel: „80 kg × 3+ · 90 % von 90 kg“. Darunter erklärt ein Satz das Plus.
- Das Wiederholungsfeld eines AMRAP-Satzes ist leer und zeigt „3+“ als Platzhalter. „+“ beginnt bei der Mindestzahl. Der Haken ohne Eingabe oder mit 0 speichert nicht, sondern setzt den Cursor ins Feld und sagt, was fehlt. Die Mindestzahl kommt aus `PlannedSet.reps`, nie aus dem Platzhaltertext.
- Android: Ist die Tastatur offen, verschwindet die Pausenleiste (Liquid Glass), und die ganze Satzzeile rückt über die Tastatur. Die Pause läuft weiter. Reicht die Breite der Leiste nicht, trägt ihr Knopf statt „Überspringen“ ein Symbol.
- iOS: Beim Tippen in ein Feld rückt die ganze Satzzeile samt Haken über die Tastatur und die Leiste mit „Fertig“ (`IOSWorkoutKeyboardClearance`, auch für den Cardio-Block). Ist die Zeile dafür zu hoch, bleibt nur das Feld sichtbar.
- „Letzte Sätze“ zeigt bei Prozentkarten nur Sätze derselben Planposition, weil das Gewicht sonst aus einer anderen Karte stammt.
- Steht dieselbe Übung auf zwei Karten, heißen sie „Teil 1 von 2“ und „Teil 2 von 2“.
- Im Deload gilt `TrainingMaxTargets.forDeload`.
- Statt „Ziel erreicht“ steht bei fertigen Prozentkarten „Erledigt“ (Android). iOS zeigt wie bei allen Übungen „Alle geplanten Sätze bestätigt“.

**Abschluss.** Die Karte „Neues Trainingsmaximum“ nennt je Übung Änderung und Grund („Kniebeuge 127,5 → 130 kg · 3 Wdh. im 1+-Satz“) mit „Übernehmen“, „Anpassen“, „Unverändert“ und „Später“. Fehlt ein Topsatz, stehen alle drei Möglichkeiten zur Wahl und die Zeile nennt nur den bisherigen Wert. „Alle übernehmen“ gibt es ab zwei übernehmbaren Vorschlägen; Übungen, bei denen du selbst wählen musst, bleiben dabei offen. Am Ende eines Zyklus heißt die Karte „Zyklus 1 abgeschlossen“, darunter steht „Neues Trainingsmaximum“, und sie enthält alle Übungen des Programms. Gezeigt werden Vorschläge aus diesem Training und, wenn es einen Zyklus beendet hat, die des Zyklus. Spätere Trainings zeigen sie nicht noch einmal; sie warten am Meta-Plan. „Später“ lässt sie offen; stammt das Training aus einem Meta-Plan, nennt die Karte ihn als Fundstelle, sonst sagt sie, dass Thrym nach dem nächsten Training mit diesen Übungen neu prüft. Automatisch Übernommenes wird genannt; diese Nennung wird nicht gespeichert.

**Meta-Plan-Karte.** Ein Meta-Plan ist ein Programm, sobald ein Plan darin mit Prozentsätzen oder Wochen rechnet. Alle anderen sehen aus wie bisher.

- Der Kopf nennt bei Programmen mit Wochen „Woche 2 von 3 · Zyklus 4“. Aufgeklappt stehen darunter „1 von 3 Workouts erledigt“ und je Workout ein Zeichen für erledigt, übersprungen oder offen. Übersprungene zählen für die Woche als erledigt. Ein übersprungenes Workout bleibt übersprungen, bis es in diesem Programm trainiert wird; ein Deload oder ein Training aus einem anderen Meta-Plan ändert daran nichts.
- Offene Vorschläge stehen als Zeile unter dem Kopf („4 Vorschläge fürs Trainingsmaximum“). Ein Tipp öffnet dieselbe Karte wie im Abschluss. Gezählt werden die Vorschläge dieses Programms und die nach dem Topsatz für seine Übungen.
- Menü **„Trainingsmaxima“:** je Übung der aktuelle Wert, welche Übungen sich nach ihr richten, und die letzten fünf Werte mit Datum. Ändern läuft über dasselbe Feld wie beim Start; Abbrechen führt ohne Speichern zur Liste zurück.
- Menü **„Woche ändern“** (nur mit Wochen): Die gewählte Woche beginnt von vorn, alle Workouts sind wieder offen. Zyklus und Verlauf bleiben. Geschrieben wird erst mit dem Knopf.

**Startseite.** Die Startkarte (Android: Liquid Glass) nennt bei Programmen statt „8 × 5“ die Zahl der Arbeitssätze und den schwersten Satz der aktuellen Programmwoche: „8 Sätze · 3+ × 90 %“.

**Plan-Editor.** „Einzelne Sätze“ öffnet das Blatt „Satzvorgaben“. Neues steht hinter „Erweitert“; was die Sätze schon nutzen, ist auch ohne den Abschnitt zu sehen. Eingaben im offenen Blatt überstehen das Drehen des Geräts.

- **Gewicht:** „Festes Gewicht“ oder „Prozent vom Trainingsmaximum“, für alle Sätze der Übung zugleich. Bei Körpergewicht und Unterstützung fehlt die Wahl. „Andere Übung“ wählt die Bezugsübung.
- **„So viele Wiederholungen wie möglich“** je Arbeitssatz; die Zahl ist dann das Minimum und trägt ein Plus.
- **Wochen:** Die erste neue Woche macht die vorhandenen Sätze zu Woche 1 und kopiert sie in Woche 2, jede weitere kopiert die letzte. Reiter erscheinen ab zwei Wochen. Nach dem Entfernen rücken spätere Wochen auf; bleibt eine übrig, gilt sie wieder für jede Woche. Ein Satz ohne Woche bleibt in jeder Woche sichtbar und ist als solcher bezeichnet. Das Blatt sagt, dass nur ein Meta-Plan die Wochen weiterzählt.
- **Ablehnung mit Grund:** Prozentwert außerhalb von 5 bis 150 oder nicht in 0,5er-Schritten, eine Lücke in den Wochen, eine Woche ohne Arbeitssatz. Das Blatt wechselt zur betroffenen Woche.
- **Progression:** „Nach jedem Zyklus“ (`TM_CYCLE`) und „Nach dem Topsatz“ (`TM_AMRAP`) stehen nur zur Wahl, wenn mindestens ein Satz vom eigenen Trainingsmaximum rechnet. Andere Schemata gibt es für solche Sätze nicht. Beim Übernehmen geänderter Sätze bleibt die Regel samt Schritt und Schwelle bestehen, solange ein solcher Satz da ist, sonst wird sie „Aus“ (iOS: „Manuell“).

**Vorlagenvorschau.** Je Übung eine Zeile pro Woche („Woche 1: 5 × 65 %, 5 × 75 %, 5+ × 85 %“) und die Bezugsübung. Was Trainingsmaximum und Plus bedeuten, steht vor den Workouts (Android). Unten steht, dass Thrym beim ersten Start nach den Trainingsmaxima fragt. „Hinzufügen“ fragt nichts.

**Android:** `core/designsystem/…/presentation/trainingmax/` enthält den Start (`WorkoutStartFlow`, `WorkoutStartSheet`), das Blatt (`TrainingMaxSheet`, `TrainingMaxInput`) die Vorschlagskarte (`TrainingMaxReview`, `TrainingMaxReviewCard`) und die Texte eines geplanten Satzes (`PlannedSetText`), `feature/workout` die Anzeige im Training (`ProgramCard.kt`). In `feature/plans` liegen Zustand und Blätter der Meta-Plan-Karte (`MetaPlanPrograms`, `MetaPlanProgramSheets`), das Blatt „Satzvorgaben“ (`IndividualSetTargetsSheet`) mit seinen Regeln ohne Oberfläche (`SetTargetsDraft`) und die Satzzeilen (`PlannedSetTexts`). `ProgramWorkoutFlowTest` spielt „5-3-1 für Einsteiger“ von der Vorlage bis zum beendeten Training durch, `ProgramPlanFlowTest` Trainingsmaxima, Wochenwechsel und den Editor.

**iOS:** `iosApp/ThrymIOS/TrainingMax/` enthält den Start (`IOSWorkoutStartSheet`, Modifier `workoutStartSheet`), das Blatt für eine Übung (`IOSTrainingMaxSheet` in `IOSTrainingMaxForm.swift`) und die Vorschlagskarte (`IOSTrainingMaxReviewCard` mit dem Modifier `trainingMaxReview`), `Workout/IOSWorkoutProgramTarget.swift` die Anzeige im Training. Unter `Plans/` liegen `IOSMetaPlanProgram` und `IOSProgramSheets` (Meta-Plan-Karte), `IOSSetTargetsEditor` mit `IOSSetTargetsDraft` (Satzvorgaben) und `IOSPlannedSetsText` (Satzzeilen). Jeder Startknopf ruft `IOSTrainingStore.requestWorkoutStart` auf; liegt er selbst in einem Blatt, nennt er es als `host`, damit die Fragen darüber erscheinen. `TrainingMaxFlowTests` spielt denselben Ablauf über die echte Brücke durch, dazu Programm- und Wochenwahl, Zyklusende und Deload. `ProgramEditorTests` prüft das Blatt „Satzvorgaben“ samt Speichern und erneutem Öffnen, die Angaben der Meta-Plan-Karte und den Wochenwechsel.

## Löschen

- Eine eigene Übung, auf deren Trainingsmaximum ein Plan oder ein Training verweist, wird archiviert statt gelöscht. Ein Trainingsmaximum allein verhindert das Löschen nicht; es wird mitgelöscht.
- „Daten zurücksetzen“ löscht alle Trainingsmaxima, auch die der eingebauten Übungen.

# Übung im Training ersetzen und Alternativen im Plan

Design, Stand 2026-12-16. Nach dem Merge wandert das Ergebnis nach `docs/features/uebung-ersetzen.md`, und dieser Plan wird gelöscht.

Stellen, die mit **(Entscheidung Claude)** markiert sind, hat Martin nicht selbst festgelegt. Es sind Vorschläge mit Begründung, die er beim Lesen korrigieren kann.

## Worum es geht

Martin startet einen Plan und muss im Studio davon abweichen: Das Gerät ist besetzt, die Übung tut heute weh, das Studio hat die Maschine nicht. Heute kann er dann nur eine Zusatzübung anhängen. Der Platz von A im Plan bleibt offen, und die App weiß nicht, dass B dafür eingesprungen ist.

Gewünscht sind zwei zusammenhängende Funktionen:

1. **Übung im laufenden Training ersetzen.** A wird an ihrem Platz durch B ersetzt, entweder durch eine vorhandene Übung oder durch eine schnell neu angelegte. Hat Martin B schon einmal trainiert, fragt die App, ob dieses Training zur Historie von B zählen soll. Bei „Nein“ zählen die Sätze nicht zur Übungshistorie von B. Beim Beenden fragt die App, ob B als Alternative zu A im Plan gemerkt werden soll.
2. **Alternativen im Plan.** Schon im Plan-Editor lassen sich zu jeder Übung Alternativen festlegen. Im Training wechselt Martin mit einem Tipp, ohne etwas suchen zu müssen.

Die zweite Funktion ist das Ziel der ersten: Was beim Beenden „gemerkt“ wird, ist genau eine Alternative im Sinne der zweiten. Deshalb kommen beide in einem PR und mit einem gemeinsamen Datenbankschritt.

Erfolg heißt: Ein Tausch dauert im Studio zwei bis drei Tipps. Der Plan bleibt unverändert, solange Martin nicht ausdrücklich zustimmt. Verlauf, Rekorde und Progression von A und B bleiben ehrlich.

## Ziele, Nicht-Ziele, Anti-Ziele

**Ziele**
- Ersetzen an Ort und Stelle: B übernimmt Platz, Reihenfolge, Supersatz und Pause von A.
- Die Frage „Verlauf von B übernehmen?“ mit spürbarer Wirkung in beide Richtungen.
- Eine Entscheidung beim Beenden: „Als Alternative merken“, „A durch B ersetzen“ oder „Nicht ändern“.
- Alternativen im Plan-Editor und als Chips im Training.
- Android und iOS gleichwertig, alle acht Sprachen, alte Backups bleiben importierbar.

**Nicht-Ziele (diesmal nicht)**
- Ersetzen von Zusatzübungen, die nicht aus dem Plan stammen. Dort genügt Hinzufügen.
- Ersetzen in freien Trainings ohne Plan.
- Die Entscheidung „zählt / zählt nicht“ nachträglich im Verlauf umschalten.
- Vorgeschlagene Alternativen in den eingebauten Programmvorlagen. Installierte Vorlagen starten mit leeren Listen.
- Progression für B im ersetzten Platz.
- Eine Funktion „Plan duplizieren“. Die gibt es auf keiner Plattform.

**Anti-Ziele (wäre ein Fehlschlag, auch wenn es technisch läuft)**
- Der Plan ändert sich ohne Zustimmung.
- Ein „Nein“-Training taucht doch in Rekorden, Kurven, Vorbelegung oder Progression von B auf, oder es verdrängt B's echte letzte Sätze.
- A bekommt einen Progressionsvorschlag aus einem Training, in dem A ersetzt wurde. Oder die Progression von A scheitert beim nächsten Mal (`check(size == 1)`).
- B erscheint doppelt im Training (einmal am Platz von A, einmal als Zusatzübung).
- Android und iOS verhalten sich unterschiedlich.

## Wie es heute funktioniert (das Fundament)

- Beim Start eines Plan-Trainings wird jede Planübung als Snapshot in `workout_plan_targets` eingefroren (iOS: `BackupWorkoutPlanTarget` im Store). Eine Zeile im Training ist entweder ein Plan-Platz (Schlüssel `planned-<snapshotId>` auf Android, `target-<snapshotId>` auf iOS) oder eine Zusatzübung (`adhoc-<exerciseId>`). Reihenfolge, Pausentimer, Entwürfe und Supersätze hängen an diesen Schlüsseln.
- Ein Satz trägt `exerciseId` und optional `planTargetSnapshotId`. Repository, Store, Progression und Backup-Validator verlangen, dass ein Satz mit Snapshot dieselbe `exerciseId` hat wie der Snapshot.
- Die Historie einer Übung ist heute „alle Sätze mit dieser `exerciseId`“. Gelesen wird sie in vielen DAO-Abfragen (Android), in `:shared` (Rekorde, Statistik, Progression, Trainingsmaximum, Bereitschaft, Deload) und an zwei Stellen in Swift (`previousExerciseSets`, `IOSWorkoutRecords.recordInputs`).
- `personal_records` wird auf Android in `recalculatePersonalRecords` bei jedem Satz neu aufgebaut, auf iOS im `PersonalRecordRebuilder`.
- Die Progression bewertet beim Beenden die Snapshots und schreibt höchstens eine Zeile pro Snapshot (Trainingsmaximum-Ziele und nicht anwendbare Ziele schreiben keine). Für die vorigen Ziele, die ein späteres Training findet, verlangt sie genau eine Zeile (`check(size == 1)`).
- Auf Android werden Plan-Übungen bei jedem Speichern gelöscht und neu eingefügt, ihre IDs sind nicht stabil. Der Schlüssel, der auf beiden Plattformen trägt, ist `(planId, orderIndex)`.
- Der Übungsauswähler kann eine neue eigene Übung anlegen. Im Einzelauswahl-Modus gibt er sie heute aber auf beiden Plattformen nicht zurück, sondern hakt sie nur an.

## Verhalten

### Ersetzen im Training

- **Wo:** Jeder Plan-Platz bekommt im Training ein Menü mit „Übung ersetzen“, in der ausführlichen und in der einfachen Ansicht, auch bei Cardio-Plätzen und in Supersätzen. Auf Android hat die ausführliche Karte heute kein Menü und bekommt eines im Kopf der Karte; auf iOS kommt ein Eintrag in das vorhandene Menü.
- **Auswahl:** Die bekannte Übungsauswahl im Einzelmodus. Oben stehen die Alternativen dieses Platzes. Neu anlegen geht über die Suche, und die neue Übung wird sofort als B übernommen. Angeboten wird nur die gleiche Art (Kraft für Kraft, Cardio für Cardio). Ausgeschlossen sind A selbst, archivierte Übungen und Übungen, die in diesem Training schon als Zusatzübung oder als Ersatz an einem anderen Platz laufen. Steht B an einer anderen Stelle im Plan, ist das erlaubt.
- **Frage „Verlauf übernehmen?“:** Sie kommt nur, wenn B schon gezählte Sätze hat, egal in welchem Plan. Text sinngemäß: „Du hast B schon trainiert. Soll dieses Training zum Verlauf von B zählen?“ mit „Ja, Werte übernehmen“ und „Nein, getrennt halten“. Hat B noch keine Sätze, gibt es keine Frage, und das Training zählt.
  - **Ja:** Vorbelegung und „Letztes Mal“ kommen aus B's eigenem Verlauf. Gesucht wird erst so, wie die Einstellung „Gewichtsverlauf über Pläne teilen“ es vorgibt. Findet sich dort nichts, was bei B im fremden Plan der Normalfall ist, greift der gesamte Verlauf. Sonst bliebe „Ja, Werte übernehmen“ bei der Standardeinstellung meist leer. Die Sätze zählen ganz normal für B. **(Entscheidung Claude)**
  - **Nein:** Gewicht und Wiederholungen sind leer. Die Sätze erscheinen im Training, im Verlauf und in den Trainingssummen, zählen aber nicht zur Übungshistorie von B (Liste siehe unten).
- **Chip-Tausch:** Unter einem Plan-Platz stehen seine Alternativen als kleine Chips. Ein Tipp tauscht ohne Frage, und das Training zählt für B. Wer dieselbe Alternative über die Übungsauswahl wählt, bekommt die Frage wie bei jeder anderen Übung. Eine im Plan hinterlegte Alternative ist eine bewusste Variante, die man normal verfolgen will. Die Frage bei jedem Tausch würde den „einen Klick“ zunichtemachen. **(Entscheidung Claude)**
- **Was B vom Platz übernimmt:** Satzzahl, Wiederholungen beziehungsweise Cardio-Ziel, Pause, Supersatz und Reihenfolge, aber **keine Gewichte**. Gewichte, Prozentwerte und Trainingsmaxima von A gelten für B nicht. Der Coach und die Deload-Anpassung arbeiten für B wie bei einer Zusatzübung. **(Entscheidung Claude)**
- **Sätze, die A schon hatte:** Sie bleiben bei A und zählen normal für A. Auf der Karte stehen sie oben als ruhige Zeile „Vorher: A · 1 Satz“. Zum Ziel des Platzes zählen A's Arbeitssätze mit, Aufwärmsätze wie heute nicht: Waren 3 Sätze geplant und A hatte 1, zeigt B noch 2 offene. B's Sätze sind ab 1 nummeriert, denn sie sind B's eigene Sätze. Bei individuellen Satzvorgaben nimmt B die noch offenen Einträge, im Beispiel also den zweiten und dritten, und davon nur Wiederholungen beziehungsweise Cardio-Ziel. **(Entscheidung Claude)**
- **Zurück oder weiter tauschen:** Auf einem ersetzten Platz steht A als erster Chip („Zurück zu A“), dahinter die übrigen Alternativen. Zurück zu A hebt den Ersatz auf. Weiter zu C (A→B→C) macht C zum Ersatz. B's schon geloggte Sätze bleiben in beiden Fällen erhalten, stehen danach als Zusatzübung B im Training und behalten ihr „zählt / zählt nicht“. Gefragt wird beim Beenden nur nach dem letzten Ersatz. **(Entscheidung Claude)**
- **Wieder zurück zu B** (A→B→A→B oder A→B→C→B): erlaubt, über Chip oder Auswahl. B's freie Sätze aus diesem Training hängen sich dann wieder an den Platz, und die frühere Antwort gilt weiter, ohne neue Frage. **Regel: Alle Sätze einer Übung ohne Snapshot haben innerhalb eines Trainings dasselbe „zählt / zählt nicht“.** Die Antwort steht fest, sobald B in diesem Training den ersten freien Satz hat. Nur eine Übung ohne freie Sätze in diesem Training löst die Frage neu aus. Gesperrt sind in Auswahl und Chips nur Übungen, die gerade an einem anderen Platz Ersatz sind. Eine Zusatzübung B, die nie Ersatz war, kann einen Platz übernehmen, ihre Sätze wandern mit, und die Frage entfällt, weil ihre Sätze schon zählen. **(Entscheidung Claude)**
- **Anzeige:** Der Kartenkopf zeigt B und darunter klein „statt A“. TalkBack und VoiceOver lesen „B, ersetzt A“. Bei „Nein“ steht zusätzlich „zählt nicht zum Verlauf von B“.

### Beim Beenden

- Gibt es mindestens einen ersetzten Platz, zeigt das Beenden-Sheet vor dem Speichern einen Abschnitt „Ersetzte Übungen“ mit einer Zeile pro Platz: „B statt A“ mit drei Optionen.
  - **Als Alternative merken** (vorausgewählt): B kommt an das Ende der Alternativen dieser Planübung.
  - **A durch B ersetzen:** Die Planübung bekommt B als Übung, siehe unten.
  - **Nicht ändern.**
- Ist B im aktuellen Plan schon Alternative von A, entfällt „Als Alternative merken“, und „Nicht ändern“ ist vorausgewählt. Maßgeblich ist der Plan beim Beenden, nicht der eingefrorene Snapshot.
- **Das Beenden scheitert nie an einer Planentscheidung.** Lässt sich eine Entscheidung nicht sauber anwenden, wird sie für diesen Platz still übersprungen, und das Training wird normal gespeichert. Das gilt für einen geänderten oder gelöschten Plan und für eine Alternative, die inzwischen schon eingetragen ist. Doppelte Einträge entstehen nicht.
- Die Entscheidungen werden zusammen mit dem Abschluss in einem Schritt gespeichert: auf Android in derselben Transaktion wie `finishWorkout`, auf iOS als Teil des Befehls `workout.finish`. So gibt es keinen offenen Zustand „Entscheidung ausstehend“, der einen Neustart überleben müsste. Das ist technisch der einfachste und robusteste Ort. **(Entscheidung Claude)**
- Hat sich der Plan während des Trainings geändert oder wurde er gelöscht, sodass `(planId, orderIndex)` nicht mehr dieselbe Übung A enthält, wird die Entscheidung für diesen Platz still übersprungen. Das Training selbst wird normal gespeichert.
- **A durch B ersetzen im Plan:** Satzzahl, Wiederholungen, Satzvorgaben ohne Gewichte, Pause und Supersatz bleiben. Zielgewichte werden geleert, damit B's eigener Verlauf vorbelegt. Die Progressionsregel bleibt. A wird automatisch erste Alternative von B; die übrigen Alternativen von A bleiben, ohne B. In Plätzen mit Trainingsmaximum oder Prozentvorgaben wird diese Option nicht angeboten, weil B dafür kein Trainingsmaximum hat und der nächste Start scheitern würde. **(Entscheidung Claude)**

### Alternativen im Plan-Editor

- Jede Planübung bekommt unten einen Bereich „Alternativen“ mit Chips und einem „+“. Das „+“ öffnet die Übungsauswahl in Mehrfachauswahl mit den gleichen Ausschlüssen wie oben (gleiche Art, nicht die Übung selbst, keine Duplikate). Ein Chip wird über sein ✕ entfernt. Die Reihenfolge ist die Reihenfolge des Hinzufügens. Eine feste Obergrenze gibt es nicht. Sie würde nur dazu führen, dass „Als Alternative merken“ beim Beenden scheitern oder still etwas verdrängen müsste. Lange Listen bricht die Chip-Zeile um. **(Entscheidung Claude)**
- Die Hauptübung einer Planübung lässt sich im Editor wie heute nicht wechseln, nur entfernen und neu hinzufügen; die Alternativen gehen dabei mit der Zeile. Wechseln geht nur über „A durch B ersetzen“ beim Beenden, und dort haben A und B ohnehin die gleiche Art.
- Kommt dieselbe Übung zweimal im Plan vor, hat jedes Vorkommen eigene Alternativen.
- **Archivierte Alternativen** stehen im Editor ausgegraut mit Hinweis und erscheinen im Training nicht als Chip.
- **Löschen einer eigenen Übung:** Ist sie irgendwo Alternative oder Ersatz, gilt sie als benutzt, wie heute eine Übung mit Sätzen oder in Plänen. Jede Plattform bleibt dabei bei ihrem heutigen Verhalten: Android archiviert statt zu löschen, iOS lehnt das Löschen mit dem vorhandenen Hinweis ab. Aus demselben Grund ist dann auch der Wechsel zwischen Kraft und Cardio gesperrt, wie heute bei Sätzen und Plänen.

### Was zur Übungshistorie zählt

Sätze mit „zählt nicht“ werden **ausgeschlossen** bei allem, was eine Aussage über die Übung macht:
Übungsseite (Statistik, Kurven, e1RM, letzte Einheiten, Cardio-Bestwerte), `personal_records` und Live-Rekorde, Satzmarken, Rekordtafel und Highlights beim Abschluss, Kraftmarken, Vorbelegung und „Letztes Mal“, „schon trainiert?“ für die Frage oben, Anzahl „N-mal trainiert / zuletzt“ in der Übungsliste, erster Wert und Vorschläge für das Trainingsmaximum, e1RM-Trend im Deload, Kraft-Trend der Bereitschaft, XP für Rekorde und Marken.

Sie werden **eingeschlossen** bei allem, was über das Training als Ganzes spricht:
Verlaufsliste, Suche und Trainingsdetail (mit Hinweis „zählt nicht zum Verlauf von B“), Gesamtvolumen des Trainings, Wochen-, Muskel- und rollierendes Volumen, Cardio-Minuten pro Woche, RPE-Anstieg und Versagensquote im Deload, Trainings-, Comeback- und Wochenziel-XP, Serien und Wochenziel, „zuletzt benutzt“ in der Übungsauswahl.

Der Körper hat die Arbeit geleistet, deshalb zählt sie für Volumen und Trainingsfluss. Nur der Vergleich der Übung mit sich selbst wäre verfälscht. **(Entscheidung Claude)**

### Progression und Trainingsmaximum

- Ein ersetzter Platz wird von der Progression übersprungen, als hätte es ihn in diesem Training nicht gegeben: keine Zeile, kein Vorschlag, die Vergleichskette von A läuft beim nächsten Mal mit dem vorigen Training weiter. Das gilt auf beiden Plattformen an allen drei Stellen: Erzeugen, Suche nach fehlenden Ergebnissen und Suche nach dem vorigen Ziel. A's Sätze von vor dem Tausch zählen damit nicht für A's Progression; für Rekorde und Verlauf von A zählen sie normal.
- Ein ersetzter Platz macht ältere offene Vorschläge für A nicht „veraltet“.
- In Programmen mit Trainingsmaximum wird eine ersetzte Karte bei den TM-Vorschlägen übersprungen. Ob die Woche dann als verpasst gilt, klärt ein Test. Bevorzugt: nicht verpasst, wenn das ohne Umbau der Wochenlogik geht. **(Entscheidung Claude, im Bau zu prüfen)**
- Die Bereitschaftsauswertung überspringt ersetzte Plätze ebenfalls, damit A's Teil-Sätze keine Leistungsdelle vortäuschen.
- „Planänderungen prüfen“ (Satzwerte in den Plan übernehmen) lässt ersetzte Plätze in Vorschau und Übernahme aus.

## Ansätze

Für das Speichern des Tauschs gab es drei Wege:

1. **Tausch am Snapshot von A, Kennzeichen am Satz (gewählt).** `workout_plan_targets` merkt sich den Ersatz und ob er zählt. Jeder Satz trägt selbst, ob er zur Übungshistorie zählt. B's Sätze hängen an keinem Snapshot. Vorteile: Jede Historienabfrage braucht nur eine zusätzliche Bedingung ohne Join. Das Kennzeichen überlebt das Löschen des Plans (Snapshots werden mitgelöscht, Sätze nicht). Alle heutigen Regeln „Satz und Snapshot haben dieselbe Übung“ bleiben unverändert. Kein Tabellenumbau, nur neue Spalten ohne Fremdschlüssel.
2. **Eigene Tabelle für Ersetzungen pro Training**, aus der die Historienabfragen ableiten, was zählt. Das wäre eine einzige Wahrheit, aber jede Abfrage bräuchte einen Join, und nach dem Löschen eines Plans würde ein „Nein“-Training rückwirkend wieder zählen. Verworfen.
3. **Sätze von B an den Snapshot von A hängen.** Das bricht sechs Regeln auf beiden Plattformen (Repository, Store, Progression, Validator) und würde A anhand von B's Sätzen bewerten. Verworfen.

Für die Alternativen im Plan: eine **JSON-Spalte an `plan_exercises`** (gewählt), wie `setTargetsJson`. Eine eigene Tabelle passt nicht, weil die Plan-Übungen bei jedem Speichern neu eingefügt werden und neue IDs bekommen. Die Alternativen werden beim Start in den Snapshot eingefroren, so wie Pause und Satzvorgaben.

Martin hat die Richtung gewählt: Was beim Beenden gemerkt wird, ist eine Alternative im Plan (statt einer Plan-Kopie oder eines dauerhaften Ersetzens als Standard).

## Datenmodell (Room 19, Backup-Schema 19)

Alles additiv, ohne Umbenennung, ohne neue Tabelle, ohne neuen Fremdschlüssel.

| Ort | Feld | Bedeutung |
|---|---|---|
| `workout_sets` / `BackupWorkoutSet` | `excludedFromExerciseHistory` (`INTEGER NOT NULL DEFAULT 0` / `Boolean = false`, im JSON nur wenn `true`) | Satz zählt nicht zur Übungshistorie. Nur erlaubt, wenn `planTargetSnapshotId` leer ist. |
| `workout_plan_targets` / `BackupWorkoutPlanTarget` | `replacementExerciseId` (nullable) | B am Platz von A in diesem Training. |
| | `replacementCountsForHistory` (nullable Boolean) | Antwort auf „Verlauf übernehmen?“. Gesetzt genau dann, wenn `replacementExerciseId` gesetzt ist. |
| | `alternativeExerciseIdsJson` (`TEXT NOT NULL DEFAULT '[]'` / `alternativeExerciseIds: List<Long>`) | Beim Start eingefrorene Alternativen. |
| `plan_exercises` / `BackupPlanExercise` | `alternativeExerciseIdsJson` / `alternativeExerciseIds` | Alternativen der Planübung. |

**Regeln, die Store, Repository und Validator durchsetzen:**
- Das Kennzeichen am Satz setzt der Store beim Einfügen selbst, nie der Aufrufer. Für einen Satz mit Snapshot ist es immer `false`. Für einen freien Satz von B gilt die Reihenfolge: (1) Hat B in dieser Session schon freie Sätze, wird deren Kennzeichen übernommen. (2) Sonst gilt `!replacementCountsForHistory`, wenn B gerade an einem Platz Ersatz ist. (3) Sonst `false`. Beim Bearbeiten wird es aus dem gespeicherten Satz übernommen. Ein Rückgängig-Löschen geht über einen eigenen Wiederherstellungsweg, der das ursprüngliche Kennzeichen mitgibt. Der Store übernimmt es nur, wenn Regel (1) nichts anderes sagt. So bleibt die Regel „ein Kennzeichen pro Übung und Training“ immer erfüllt, auch nach Zurücktauschen.
- Beim Tausch auf B, wenn B schon freie Sätze in der Session hat, setzt der Store `replacementCountsForHistory` auf das Gegenteil von deren Kennzeichen, statt eine neue Antwort anzunehmen.
- Pro Session ist eine Übung höchstens an einem Platz Ersatz. Dass B nicht zugleich als eigene Zusatzzeile erscheint, ist eine Regel der Zeilenbildung, nicht der Daten, denn freie Sätze sehen in beiden Fällen gleich aus.
- `replacementExerciseId` ≠ `exerciseId`, existiert und hat die gleiche Art. Beide Ersatzfelder sind zusammen gesetzt oder zusammen leer.
- Alternativen: existierende IDs, keine Duplikate, nicht die eigene Übung, gleiche Art.
- Der Validator lehnt alle neuen Felder in Backups unter Schema 19 ab (`EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19`, wie bei Schema 16 bis 18).
- `isExerciseReferenced` (Android) und `usesExercise` (iOS) berücksichtigen Ersatz und Alternativen.

**Zuordnung eines Satzes zu einer Zeile:** Ein Platz zeigt die Sätze mit seinem Snapshot (A's Sätze von vorher) und die Sätze ohne Snapshot mit `exerciseId == replacementExerciseId`. Diese Sätze tauchen nicht zusätzlich als Zusatzübung auf. Das betrifft auf Android den Ad-hoc-Abgleich und die Satznummer in `logSet`, auf iOS `adHocExerciseIDs`, die Zeilenbildung und den Schlüssel des Pausentimers.

**Swift:** Neben `previousExerciseSets` und `IOSWorkoutRecords.recordInputs` rechnet Swift die Cardio-Bestwerte pro Übung selbst aus `store.cardioSets()`. Dieselbe Liste speist die Cardio-Minuten pro Woche. Deshalb bekommt `CardioSetRecord` das Kennzeichen, und gefiltert wird erst beim Bestwert. `ILWorkoutSet` bekommt das Feld ebenfalls, damit der Wiederherstellungsweg es mitgeben kann.

**Folgen des Schemasprungs:** Android migriert 18→19 mit fünf `ALTER TABLE ADD COLUMN`. iOS hebt `training-state.json` beim ersten Start auf Schema 19. Ältere TestFlight-Builds können den Store danach nicht mehr lesen. Das ist dasselbe Verhalten wie bei 17→18 und kommt in die Testhinweise. Die Golden-Fixtures bleiben unangetastet und müssen grün bleiben.

## Was dem Bauenden überlassen bleibt

- Genaue Gestaltung von Menü, Chips, „statt A“-Zeile und dem Abschnitt im Beenden-Sheet im bestehenden Designsystem beider Plattformen.
- Die Namen der neuen Store-Befehle und Repository-Funktionen, etwa `workout.replaceExercise` und `workout.finish` mit Entscheidungen.
- Wie der Übungsauswähler im Einzelmodus eine neu angelegte Übung zurückgibt. Beide Plattformen brauchen dafür eine Korrektur und einen Test.
- Wie Deload-Anpassungen auf B's Vorbelegung wirken: so wie bei Zusatzübungen.
- Die Reihenfolge der Bauschritte und der Zuschnitt in Commits.

## Tests und Prüfung

- `:shared`: Store-Tests für Tausch, Zurücktauschen, Kettentausch, Kennzeichen bei Einfügen, Bearbeiten und Rückgängig, Abschluss mit Entscheidungen, Validator-Regeln und Schema-Sperre, Progressions-Überspringen inklusive des nächsten Trainings von A, TM-Karte, Rekord-Neuaufbau ohne gekennzeichnete Sätze. Golden-Fixture-Tests unverändert grün, auch unter Kotlin/Native.
- Android: Migrationstest 18→19 inklusive Identitäts-Hash, `BackupLifecycleRoundTripTest` auf 19, `BackupRepositoryImplTest`, DAO-Tests für die gefilterten Historienabfragen (insbesondere die vier Abfragen für die letzten Sätze mit ihrer Unterabfrage), Repository-Test für `recalculatePersonalRecords`, ein Instrumentation-Test „ersetzen, loggen, beenden, als Alternative merken, nächster Start zeigt Chip“.
- iOS: XCTests für Zeilenbildung, Vorbelegung und Rekord-Eingaben mit gekennzeichneten Sätzen, ein UI-Test für den Tausch. String-Kataloge vollständig in acht Sprachen.
- Selbst ansehen auf Emulator und Simulator: Tausch mit Ja, mit Nein, per Chip, zurück, Beenden mit allen drei Optionen, Plan-Editor, Update einer bestehenden Installation mit echten Daten.

## Doku

`docs/features/uebung-ersetzen.md` (neu), `docs/architektur.md` (Schema 19, Migration, Tabellenbeschreibung), `docs/features/progressions-coach.md` und `docs/features/trainingsmaximum.md` (Überspringen), `CHANGELOG.md` unter „Unveröffentlicht“, `README.md` und `README.de.md` in der Funktionsliste.

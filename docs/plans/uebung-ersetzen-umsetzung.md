# Übung ersetzen und Alternativen: Umsetzungsplan

> **Für ausführende Agenten:** Pflicht-Skill: superpowers:subagent-driven-development oder superpowers:executing-plans, Aufgabe für Aufgabe. Schritte sind Checkboxen (`- [ ]`). **Vor jeder Aufgabe den Abschnitt „Bindende Korrekturen“ lesen: Er hat Vorrang vor dem Aufgabentext.**

**Ziel:** Im laufenden Plan-Training eine Übung an ihrem Platz ersetzen (mit Frage „Verlauf übernehmen?“ und Entscheidung beim Beenden) und im Plan Alternativen pro Übung festlegen, die im Training als Chips erscheinen.

**Architektur:** Der Tausch wird am Snapshot von A gespeichert (`workout_plan_targets.replacementExerciseId`/`replacementCountsForHistory`), das „zählt nicht“ als Kennzeichen am Satz (`excludedFromExerciseHistory`), die Alternativen als JSON-Liste an Planübung und Snapshot. Reine Regeln liegen in `:shared` (`ExerciseSwapRules`) und werden von Android und iOS genutzt. Room 19 und Backup-Schema 19, beides rein additiv.

**Technik:** Kotlin, Jetpack Compose, Room (Android); Kotlin Multiplatform `:shared`; SwiftUI (iOS); kotlinx.serialization; JUnit/kotlin.test, Instrumentation-Tests, XCTest.

**Spec:** [`docs/plans/uebung-ersetzen-und-alternativen.md`](uebung-ersetzen-und-alternativen.md)

## Globale Vorgaben

- Room-Version 19, `CURRENT_BACKUP_SCHEMA_VERSION = 19`, `EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19`; nur additive Änderungen, keine Umbenennung, keine neue Tabelle, kein neuer Fremdschlüssel.
- Alte Backups (IronLog formatVersion 1, Schema ≤ 18) bleiben importierbar. Golden-Fixtures (`IronLogBackupFixtures.kt`, `data/src/test/resources/backup-fixtures/`) nie anfassen; beide `IronLogBackupFixtureImportTest` bleiben grün, der in `:shared` auch unter Kotlin/Native.
- Jede Textänderung in allen acht Sprachen im selben PR (Android `values*/`, iOS `Localizable.xcstrings` von Hand). Glossar zh „Alternative“ = 替代动作.
- `project.pbxproj` nur über `python3 iosApp/generate_project.py`.
- UI-Tests holen Texte über Ressourcen bzw. Katalog.
- Logging nur über `AppLogger`.
- Gradle-Umgebung: `export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`, `export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`.
- Nie einfaches `git stash`. Commits enden mit `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Testpolitik: pro Schritt nur die gezielten Tests; volle Suiten erst am Ende von Aufgabe 11 bzw. in der CI.

## Review-Fokus

1. **Prozess-Tod nach dem Tausch:** App wird mitten im Training beendet; nach dem Neustart steht B am Platz von A, mit „statt A“, richtigen Sätzen und Kennzeichen (Aufgabe 7: VM-Test, der das ViewModel aus dem gespeicherten Zustand neu baut; Aufgabe 9: Zeilenbildung aus dem Store).
2. **Plan während des Trainings geändert oder gelöscht:** Beenden klappt immer, Entscheidungen für betroffene Plätze werden still übersprungen (Aufgaben 2 und 5).
3. **Rückgängig nach Zurücktauschen:** ein gelöschter „Nein“-Satz von B kommt nach „Zurück zu A“ mit seinem Kennzeichen zurück (Aufgaben 2 und 5).
4. **Nächstes Training von A nach einem ersetzten:** Progression erzeugt normal einen Vorschlag, kein `check(size == 1)`-Fehler (Aufgaben 3 und 5).
5. **„Nein“-Training verdrängt nicht B's echte letzte Sätze:** Vorbelegung und „Letztes Mal“ zeigen das letzte gezählte Training von B (Aufgaben 6 und 9).

## Reihenfolge

1 → 2 → 3 → 4 → 6 → 5 → 7 → 8 → 9 → 10 → 11 (siehe Ende der Korrekturen).

## Bindende Korrekturen (haben Vorrang vor den Aufgabenabschnitten)

Geprüft gegen `/Users/maert/Code/Active/IronLog/.claude/worktrees/release-lv-ap/docs/plans/uebung-ersetzen-und-alternativen.md`, `/private/tmp/claude-501/s/325487363495/scratchpad/swap-contract.md` und den Code im Worktree (nur gelesen). Die Zeilenangaben haben gestimmt: SharedStateStore, BackupRepositoryImplTest Z. 129/176/211/212/496, ThrymDatabaseMigrationTest Z. 299/303/343/347/427/431/500/799/817/826, BackupLifecycleRoundTripTest Z. 117/147/327, ActiveWorkoutViewModelTest Z. 2547. Alle genannten Testklassen, Helfer und String-Schlüssel gibt es.

### 1. Abweichungen bei Namen, Typen und Signaturen

- **Gamification, drei verschiedene Lösungen (A3, A6, A9).**
  - A3 legt `GamificationInput.historyExcludedWorkSessionIds: Set<Long>` an.
  - A6 legt `GamificationInput.historyExcludedSets: List<RecordSetInput>` an.
  - A9 schmuggelt die Sessions über `cardioSessionIds`.
  - **Bindend:** `historyExcludedSets: List<RecordSetInput> = emptyList()`. Die Engine wendet `SessionRecords.isWorkSet` dann selbst an, also gilt auf beiden Plattformen dieselbe Aufwärmregel.
  - Umsetzen in A3:
    - A3 Schritt 26–28 übernimmt die Tests aus A6 Schritt 10 (`excludedSetsEarnTrainingButNoRecord`, `excludedWarmUpsEarnNothing`) und die Engine-Änderung aus A6 Schritt 11.
    - In Swift setzt A3 vorerst `historyExcludedSets: []`.
  - A6 Schritt 10–11 behält nur `GamificationRepositoryImpl` (partition) und `GamificationRepositoryImplTest`. Die Änderung an `GamificationEngine.kt` und am `GamificationEngineTest` fällt dort weg.
  - A9 Schritt 3:
    - Den `cardioSessionIds`-Trick streichen.
    - `IOSGamification` übergibt `historyExcludedSets` als `RecordSetInput` der gekennzeichneten Sätze, zum Beispiel über einen Parameter `includeExcluded` an `recordInputs` oder eine eigene Funktion.
- **Feld an `CardioSetRecord` (A3, A6, A9).**
  - A3 legt `countsForExerciseHistory: Boolean = true` an, A9 und A6 verwenden `excludedFromExerciseHistory`.
  - **Bindend:** `countsForExerciseHistory: Boolean = true` (aus A3). `CardioFigures.exercise` filtert danach.
  - A6 Schritt 3:
    - `StatisticsRepositoryImpl.getCardioSets` setzt `countsForExerciseHistory = !row.excludedFromExerciseHistory`, ohne Bedingung. `row` ist dort ein `WorkoutSetEntity`.
    - Die Datei `StatisticsRepositoryImpl.kt` unter „Dateien/Modify“ aufnehmen. Sie steht schon im `git add` von Schritt 5.
    - Den bedingten Satz „Hat `CardioSetRecord` …“ und „Das gilt nur, wenn …“ beim Fake streichen.
  - A9 Schritt 3:
    - `counted(forExercise:)` für die Bestwerte entfällt, weil iOS dafür schon `CardioFigures.shared.exercise` nutzt (`IOSExerciseStatisticsScreen.swift:116`, `IOSStatisticsScreen.swift:213`).
    - Nur `filteredCardioExercises` filtert noch auf `$0.countsForExerciseHistory`.
    - Der Swift-Test darf `CardioSetRecord` nicht selbst bauen, weil Kotlin/Native keine Default-Argumente exportiert. Er prüft stattdessen über `store.cardioSets()`.
- **`isTrainingMaxOrPercentSlot` (A9, A5).**
  - A9 ruft die nicht vorhandene Überladung `(setTargets:)` auf. **Bindend** ist die Überladung aus A1: `ExerciseSwapRules.shared.isTrainingMaxOrPercentSlot(scheme: target.progression.scheme, setTargets: target.setTargets.shared)`. Ohne `scheme` fehlt TM_CYCLE ohne Prozentwerte.
  - A5 Schritt 8: das private `isTrainingMaxOrPercent()` und `target.toBackup()` ersetzen durch `ExerciseSwapRules.isTrainingMaxOrPercentSlot(row.progression.scheme, PlannedSets.decode(row.setTargetsJson))` und dasselbe für `target`. Die private Fassung prüft `percentOfExerciseId` nicht.
- **Codec `AlternativeExerciseIds` (A4, A5).** A4 baut `decode` streng (wirft bei kaputtem JSON), A5 „Consumes“ beschreibt ihn als tolerant. **Bindend:** streng, wie in A4. In A5 den Satz „tolerantes decode … Heißt er anders, gilt deren Name“ streichen.
- **`FakeWorkoutRepository` (A5, A7).**
  - A5 legt `lastFinishDecisions` und `restoreSetCallCount` an. A7 legt `finishDecisions: MutableList<List<ReplacementDecisionInput>>`, `restoredSets: MutableList<WorkoutSet>` und `failReplaceExercise` an.
  - **Bindend:** Die Namen aus A7 gelten. A5 legt sie gleich so an: `replaceExerciseCalls`, `data class ReplaceCall(sessionId, targetId, exerciseId: Long?, countsForHistory: Boolean?)`, `finishDecisions`, `restoredSets`, `countedHistoryExerciseIds`, `failReplaceExercise`.
  - A7 Schritt 6 fügt keine Felder mehr hinzu.
- **Doppelter String „Zählt nicht zum Verlauf von %s“.**
  - A6 legt `exercise_history_excluded` in `core/designsystem` an, A7 `workout_swap_not_counted` in `feature/workout`. Die Übersetzungen für ru und zh weichen voneinander ab.
  - **Bindend:** nur `exercise_history_excluded` mit den Texten aus A6. A7 nutzt `com.thrym.core.designsystem.R.string.exercise_history_excluded` und streicht `workout_swap_not_counted` aus Tabelle und Liste.
- **Glossar zh für „Alternative“.** A7 verwendet 备选/备选动作, A8 und A10 verwenden 替代动作. **Bindend:** 替代动作. A7 ändert:
  - `workout_swap_picker_alternatives` → 替代动作
  - `workout_swap_decision_remember` → 保存为替代动作
- **iOS-Texte (A9 Schritt 9).** fr bis ja „nach Glossar“ ist zu unbestimmt. **Bindend:** die Tabelle aus A7 Schritt 16 wörtlich übernehmen, nur mit `%@` statt `%s` und positionsfesten `%1$@`/`%2$@`. Dann sagen beide Plattformen dasselbe.
- **Offene Sätze für B (A7, A9; VERTRAGSPROBLEM 2 aus A7).**
  - Android filtert A's Sätze vor `PlannedSets.matchedIndices` auf `isCountedWorkSet`. Damit bleibt ein WARMUP-Slot offen, auch wenn A sich aufgewärmt hat.
  - iOS nutzt `matchedSlots` mit allen Satzarten und wirft offene WARMUP-Slots zusätzlich weg, sobald A Sätze hat.
  - Ergebnis heute: Bei A = [WARMUP, NORMAL] liefert Android [W, 6, 4] und iOS [6, 4].
  - **Bindende Regel:** Offen sind die Slots, die `matchedIndices(slots, alle geloggten Satzarten von A inklusive WARMUP)` nicht belegt. Es gibt keine weitere Sonderregel für Aufwärmsätze.
  - A7 `replacementTarget`: `workKinds` wird zu `priorSets.filter { it.isLogged }.map { it.setType.name }`. Die Satzzahl ohne `setTargets` bleibt `slot.target.sets − A's gezählte Arbeitssätze`.
  - A9 `openSlots`: den Zusatz `(original.sets.isEmpty || kind != "WARMUP")` streichen.
  - Die Tests beider Plattformen bleiben gültig, wenn man das wie angegeben anpasst.
- **Beenden-Auswahl, wenn sich die Planzeile geändert hat (A7, A9).**
  - Android zeigt bei `plan == null` oder einer fehlenden Zeile alle drei Optionen. iOS zeigt in diesem Fall keine Wahl.
  - **Bindend:** Fehlt `(planId, orderIndex)` mit `exerciseId == A`, gibt es auf beiden Plattformen keine Zeile im Abschnitt. Den Test in A7 Schritt 1 („`plan = null` → [REMEMBER, …]“) entsprechend ändern.
- **Nur Store, nicht Android: Prüfungen in `replaceExercise` (A2, A5).** A5 Schritt 3 muss diese drei Regeln aus A2 übernehmen und je einen Test bekommen:
  - X darf nicht archiviert sein, als eigene Prüfung. `getExistingExerciseIds` dafür nicht filtern, denn `savePlan` braucht archivierte IDs.
  - Ist X schon am Platz, ist der Aufruf ein No-op.
  - `null` auf einem unersetzten Platz ist ein No-op.
- **`saveTrainingPlan` und `savePlan` (A2, A5, A10).**
  - Der Store normalisiert Duplikate und die eigene Übung und lehnt unbekannte IDs und eine andere Art mit IAE ab.
  - Android filtert alles still. Der A10-Test erwartet für `[b, b]` eine Ablehnung.
  - **Bindend ist die Regel des Stores:** Duplikate und die eigene Übung still entfernen, unbekannte IDs und andere Art mit IAE ablehnen.
  - A5 Schritt 11/13: 999 und die Cardio-ID werden zu `assertFailsWith`-Fällen, der Rest bleibt gefiltert.
  - A10 Schritt 11: `[b, b]` → `savePlan == true`, gespeichert `[b]`. `[cardio]` → `false`.

### 2. VERTRAGSPROBLEM-Zeilen: Bewertung und bindende Auflösung

- **A7 (1): `isTrainingMaxOrPercentSlot` mit `BackupWorkoutPlanTarget` ist aus `feature/workout` nicht erreichbar.** Berechtigt. Die Überladung `(scheme: String, setTargets: List<PlannedSet>)` aus A1 ist bindend. Android ruft sie mit `config.scheme.name` auf; `ProgressionScheme` hat TM_CYCLE und TM_AMRAP. iOS ruft sie wie in Abschnitt 1 auf.
- **A7 (2): „ab Index n“ widerspricht dem Design.** Berechtigt. Aufgelöst über die `matchedIndices`-Regel in Abschnitt 1. Im Vertrag ersetzt sie „ab Index (Anzahl A-Arbeitssätze)“.
- **A9: Überladung nur mit `setTargets`.** Abgelehnt, weil TM_CYCLE ohne Prozentsätze dann nicht erkannt würde. Es gilt `(scheme:setTargets:)`.
- **A9: `CardioSetRecord` fehlt im Vertrag.** Berechtigt, aber A3 liefert das Feld schon. Bindender Name ist `countsForExerciseHistory: Boolean = true`, nicht `excludedFromExerciseHistory`.
- **A9: XP gehen für Trainings verloren, die nur aus nicht gezählten Sätzen bestehen.** Berechtigt. Aufgelöst mit `GamificationInput.historyExcludedSets` (siehe Abschnitt 1), nicht über `cardioSessionIds`.
- **A9: Die Regel für `hasCountedHistory` fehlt.** Berechtigt. Bindend gilt auf beiden Plattformen: Es gibt einen Satz mit `exerciseId == X`, `excludedFromExerciseHistory == false`, beliebiger Satzart, in einer beendeten Session. So rechnet `WorkoutSetDao.hasCountedCompletedSets` aus A5.
  - In A5 Schritt 23 die Behauptung streichen, „Ja, Werte übernehmen“ habe damit immer Werte. Bei reinem Aufwärmverlauf bleibt die Vorbelegung leer, und das ist akzeptiert.
- **A9, Hinweis: kein XCUITest-Target.** Stimmt, `iosApp/project.yml` hat kein solches Target. Der gehostete Flow-Test in A9 Schritt 10 ersetzt den UI-Test aus dem Design. Diese Abweichung wird im PR-Text und in `docs/features/uebung-ersetzen.md` genannt.
- **A9, Hinweis: Widerspruch im Design (Z. 59 gegen Z. 67).** Stimmt. Bindend ist Z. 67: Gesperrt sind nur Übungen, die gerade an einem anderen Platz Ersatz sind. Eine Zusatzübung darf übernehmen. A7 setzt das schon so um. Die Doku-Aufgabe schreibt es ohne Widerspruch in die Feature-Doku.
- **A2, Hinweise.**
  - `updateCompletedSet` gibt es nur auf Android: korrekt.
  - Die Planzeile wird beim Beenden geprüft: korrekt, und A5 macht dasselbe.
  - Die „Ergänzung“ in A2 Schritt 8 geht über den Vertrag hinaus: Ein wiederhergestellter Satz setzt `T.replacementCountsForHistory = !flag`. **Bindend für beide Plattformen.** A5 Schritt 3 macht dasselbe in `insertSet` in derselben Transaktion mit `progressionDao.updateTarget` und bekommt einen Test analog zu `undoRestoresOriginalFlagOnlyWithoutOtherFreeSets`. Sonst gilt die Regel „ein Kennzeichen pro Übung und Training“ nur auf iOS.

### 3. Anforderungen aus dem Design ohne Schritt

- **Es fehlt eine ganze Doku-Aufgabe**, auf die alle Aufgaben verweisen. Sie muss Folgendes enthalten:
  - `docs/features/uebung-ersetzen.md`, neu
  - `docs/architektur.md`: Schema 19, Migration 18→19, Spalten
  - `docs/features/progressions-coach.md` und `docs/features/trainingsmaximum.md`: ersetzte Plätze werden übersprungen, eine ersetzte TM-Woche gilt nicht als verpasst
  - `docs/features/level-und-xp.md`: XP-Regel
  - `docs/features/einfache-trainingsansicht.md` und `docs/features/cardio.md`
  - `docs/uebersetzungen.md`: Glossarzeilen „Alternative“ (替代动作 / 代替種目), „ersetzen“, „Verlauf“
  - `docs/ios-feature-parity.md`
  - `CHANGELOG.md` unter „Unveröffentlicht“, `README.md` und `README.de.md` im selben PR
  - `iosApp/TESTFLIGHT.md`: Ältere Builds können den auf 19 gehobenen Store nicht lesen
  - `AGENTS.md` Z. 70: „(18)“ → „(19)“
  - den Plan `docs/plans/uebung-ersetzen-und-alternativen.md` löschen
- **Android-Gegenstück zu `reconcileOutstandingSuggestions` nach REPLACE_IN_PLAN.** A2 Schritt 23 ruft es auf iOS auf, auf Android fehlt es. In A7 Schritt 13 ergänzen: Nach `finishWorkout(decisions)` mit mindestens einem `REPLACE_IN_PLAN` ruft das ViewModel `progressionRepository.reconcileOutstandingSuggestions()` auf. Die Methode gibt es schon, `ActiveWorkoutViewModel.kt:1401`. Dazu ein VM-Test.
- **„Selbst ansehen“ auf dem Android-Emulator** fehlt: Tausch mit Ja, mit Nein, per Chip, zurück, Beenden mit allen drei Optionen, Plan-Editor. Auf iOS gibt es dafür A9 Schritt 7 und A10 Schritt 16.
- **„Update einer bestehenden Installation mit echten Daten“** steht in keiner Aufgabe, weder für Android (Migration 18→19 auf einem echten Gerät) noch für iOS (Hebung von `training-state.json`). Eine Abschlussaufgabe sollte das übernehmen.
- Abgedeckt sind, mit den Korrekturen oben:
  - Datenmodell (A1, A4), Store und Brücke (A2), `:shared`-Filter (A3)
  - Android-Repository, -DAO, -Progression und Löschschutz (A5, A6)
  - Training-UI (A7, A9), Plan-Editor (A8, A10)
  - Golden-Fixtures (A1 Schritt 18, A3 Schritt 36, A4 Schritt 14)
  - „N-mal trainiert“ auf iOS: läuft über `analytics.exerciseStatistics` (`IOSStatisticsScreen.swift:277`), das A3 filtert
  - Bereitschaft auf Android: läuft über den `BackupRepository`-Payload, den A4 abbildet

### 4. Probleme in der Reihenfolge

- **A3 Schritt 1–5 und A1 Schritt 12–13.** Die Änderung an `countsForPersonalRecords` kommt in beiden vor. In A3 ist Schritt 2 („FAIL“) deshalb falsch, und Schritt 3 entscheidet nichts. Die Aussage „Aufgabe 1 liefert nur das Feld“ ist ebenfalls falsch. **Auflösung:**
  - `onlyExcludedSetsLeaveNoRecord` und `legacyRepairLooksOnlyAtCountedSets` wandern in A1 Schritt 12.
  - `aSeparateReplacementGetsNoRecordWhileLogging` wandert in A2 Schritt 6 nach `ExerciseSwapStoreTest`.
  - A3 Schritt 1–5 und `LegacySingleRepE1rm.kt` fallen in A3 ganz weg.
- **A4 Schritt 11 und A1 Schritt 5.** A1 stellt `BackupRepositoryImplTest` Z. 129/176/211/212 schon auf `CURRENT_BACKUP_SCHEMA_VERSION` um. In A4 die beiden Punkte „Z. 129 … wird 19“ und „newer schema … 20“ streichen, ebenso den Satz dazu in Schritt 12.
- **`recalculatePersonalRecords` ändern A5 (Schritt 1 und 3) und A6 (Schritt 6–7).** **Auflösung:** A6 übernimmt die Änderung und kommt vor A5. In A5 den Test „Rekorde ignorieren Saetze …“ und die Zeile zu `recalculatePersonalRecords` streichen.
- **Satzmarken: A6 Schritt 12–13 und A7 Schritt 6/8 doppelt.** A6 übernimmt den Filter und den Test. A7 fügt in `setBadges` nur das Paar `replaced.original to replaced.priorSets` hinzu und streicht den Test „Satzmarken zaehlen gekennzeichnete Saetze nicht“.
- **A7 Schritt 13** braucht die Texte aus Schritt 16. Schritt 16 in Schritt 13 einarbeiten.
- **A7 Schritt 19 und A8 Schritt 9:** Der rote Instrumentation-Test wird erst nach der Umsetzung geschrieben. A7 Schritt 19 nennt dafür sogar `git stash`, was im geteilten Stash-Stapel riskant ist. **Auflösung:** Den Test vor die UI-Umsetzung legen, also A7 Schritt 19 vor Schritt 17 und A8 Schritt 9 vor Schritt 8. Den Stash-Hinweis streichen.
- **Abhängigkeiten in der neuen Reihenfolge:**
  - A3 braucht A2, weil seine Store-Tests `replaceExercise` aufrufen.
  - A7 braucht A5 und A6 (`exercise_history_excluded`, Fake-Felder).
  - A8 braucht A5 (`isExerciseReferenced` für den androidTest „archiviert“).
  - A10 braucht A9 Schritt 1 (`ILPlanExercise.alternativeExerciseIds`) und A2.
  - Mit der Reihenfolge unten verbraucht keine Aufgabe etwas, das erst später entsteht.

### 5. Falsche Befehle, Pfade und Testklassen

- **A6 Schritt 16:** `--tests` gilt nur für die Gradle-Task direkt davor. `:app:testDebugUnitTest` und `:data:testDebugUnitTest` liefen also als komplette Suiten, gegen die Testregel. Ersetzen durch:
  `./gradlew :app:testDebugUnitTest --tests '*WorkoutRepositoryImplTest' --tests '*ActiveWorkoutViewModelTest' --tests '*WorkoutHistoryAndDetailViewModelTest' :data:testDebugUnitTest --tests '*GamificationRepositoryImplTest' :core:common:testDebugUnitTest --tests '*DeloadDetectorTest'`
- **A6 Schritt 5:** `StatisticsRepositoryImpl.kt` steht im `git add`, aber nicht unter „Dateien“. Ergänzen.
- **A5 Schritt 7:** Der erwartete Fehler „Kompilierfehler … `alternativeExerciseIdsJson` wird nicht kopiert“ ist falsch. Das Feld gibt es seit A4, der Test scheitert an einer Assertion, nicht beim Kompilieren.
- Sonst sind alle genannten Pfade und Testklassen vorhanden, darunter `PlanSlotWeightPrefillTest`, `PlannedSetsDoneTest`, `CardioAndCategoryStorageTest`, `TrainingTrendEngineRegressionTest`, `ProgramPlanFlowTest`, `TrackingTransactionRunner` (innerhalb von `WorkoutRepositoryImplTest`), `recognition/*`, `IOSExerciseEditorScreen(allowsCardio:)` und `IOSButtonRow`. Auch die Signaturen der Helfer passen, etwa `checkDuplicateKeys` mit der Meldung „Backup contains duplicate …“.

### 6. Schritte, die nichts entscheiden oder ganzen Code abschreiben

- **Ganzer Code abgeschrieben:**
  - A2 Schritt 18 (`withReplacementDecisions`) und A5 Schritt 8 (`applyReplacementDecisions`) enthalten zweimal dieselbe Logik als vollständigen Rumpf. Besser: eine Regelliste mit den Fällen, in denen still übersprungen wird (Ziel fehlt, kein Ersatz, Zeile `(planId, orderIndex, exerciseId == A)` fehlt, TM/Prozent laut Snapshot oder Zeile, `distinctBy targetId`) und der Wirkung jeder Entscheidung.
  - A9 Schritt 4 (`openSlots`-Snippet) entfällt mit der Regel aus Abschnitt 1.
- **Unentschieden:**
  - A3 Schritt 3 („steht die Zeile schon da …“).
  - A6 Schritt 3 („Hat `CardioSetRecord` …“, „nur wenn …“) und A6 „Produces“ („Hat die UI-Aufgabe ihn schon angelegt …“).
  - A5 „Consumes“ („Heißt er anders, gilt deren Name“).
  - A5 Schritt 26 („mit der Backup-Mapping-Aufgabe abstimmen“). Entschieden: A4 trägt die Felder in `toBackup()`/`toBackupWorkoutSet()`, A3 filtert in `TrainingPrograms`. Schritt 26 ist ein reiner Integrationstest, ohne Notfallzweig.
  - A10 Schritt 11 („FAIL nur dann, wenn …“). Entscheiden: Der Test ist ein Regressionstest und wird grün erwartet.
  - A9 Schritt 3 („plus project.pbxproj, falls …“). Entscheiden: `IOSWorkoutReplacement.swift` entsteht in Schritt 3, der Generator läuft dort.
  - A1 Schritt 18 („Commit nur nötig, wenn …“). Unkritisch, aber als reiner Prüfschritt kennzeichnen.

### Empfohlene Reihenfolge

1. A1: Backup-Schema 19, Validator, `ExerciseSwapRules` mit der Überladung, `countsForPersonalRecords`, ergänzt um die Tests aus A3 Schritt 1.
2. A2: Store und iOS-Brücke, ergänzt um den Store-Rekordtest aus A3.
3. A3: Historie und Progression in `:shared`, ohne Schritt 1–5. Gamification mit `historyExcludedSets`, Swift vorerst `[]`. `CardioSetRecord.countsForExerciseHistory`.
4. A4: Room 19, Migration, Mapper und Backup, ohne die doppelten Zeilen in `BackupRepositoryImplTest`.
5. A6: Android-Historienfilter, Rekord-Neuaufbau, Deload, `GamificationRepositoryImpl`, Satzmarken, Trainingsdetail, `exercise_history_excluded`.
6. A5: Android-Repository, ohne `recalculatePersonalRecords`. Dazu kommen: Ablehnung archivierter Übungen, die beiden No-ops, die Angleichung beim Wiederherstellen, `isTrainingMaxOrPercentSlot` aus `:shared` und die Ablehnungsregeln in `savePlan`.
7. A7: Android-Training, mit Reconcile nach REPLACE_IN_PLAN und den vereinheitlichten Texten.
8. A8: Android-Plan-Editor.
9. A9: iOS-Training, mit `matchedIndices`-Regel, `(scheme:setTargets:)` und `historyExcludedSets`.
10. A10: iOS-Plan-Editor, mit angepasstem Test für `[b, b]`.
11. Neu A11, Doku und Abschluss: alle Doku-Dateien aus Abschnitt 3, Sichtprüfung auf Emulator und Simulator, Update einer bestehenden Installation auf beiden Plattformen, Hinweise im PR (iOS-UI-Test als Flow-Test, Instrumentation-Tests in der CI) und das Löschen des Plans.


---

## Schnittstellenvertrag

Paket-Basis shared: `shared/src/commonMain/kotlin/com/thrym/shared/` (kurz `S/`).

## Backup-Modell (S/backup/BackupPayloadV1.kt)
- `const val CURRENT_BACKUP_SCHEMA_VERSION = 19`, neu `const val EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19`.
- `BackupWorkoutSet.excludedFromExerciseHistory: Boolean = false` (`@EncodeDefault(NEVER)`)
- `BackupWorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()` (alle NEVER)
- `BackupPlanExercise.alternativeExerciseIds: List<Long> = emptyList()` (NEVER)
- Validator: `checkNoSchema19Data` lehnt alle vier Felder unter Schema 19 ab. Regeln: Flag nur bei `planTargetSnapshotId == null`; Ersatzfelder beide null oder beide gesetzt; `replacementExerciseId != exerciseId`, existiert, gleiche Art (Cardio/Kraft); pro Session ist eine replacementExerciseId höchstens einmal vergeben; Alternativen: existieren, keine Duplikate, nicht die eigene Übung, gleiche Art. Keine Obergrenze.
- `fun BackupWorkoutSet.countsForExerciseHistory(): Boolean = !excludedFromExerciseHistory`; `countsForPersonalRecords()` (S/backup/LegacySingleRepE1rm.kt) verlangt zusätzlich `countsForExerciseHistory()`.

## Reine Regeln (neu: S/workout/ExerciseSwap.kt)
```kotlin
enum class ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }
data class ReplacementDecisionInput(val targetId: Long, val decision: ReplacementDecision)

object ExerciseSwapRules {
    /** Kennzeichen eines neuen freien Satzes (planTargetSnapshotId == null) von Übung X in einer Session.
     *  existingFreeSetFlags: Kennzeichen der schon vorhandenen freien Sätze von X in dieser Session.
     *  activeReplacementCountsForHistory: replacementCountsForHistory des Platzes, an dem X gerade Ersatz ist, sonst null.
     *  restoredFlag: Kennzeichen beim Rückgängig-Wiederherstellen, sonst null. */
    fun historyExclusionForNewFreeSet(
        existingFreeSetFlags: List<Boolean>,
        activeReplacementCountsForHistory: Boolean?,
        restoredFlag: Boolean?,
    ): Boolean
    // Reihenfolge: existingFreeSetFlags nicht leer -> deren Wert (first); sonst restoredFlag, falls gesetzt;
    // sonst activeReplacementCountsForHistory?.not() ?: false

    /** countsForHistory, das beim Tausch auf X gespeichert wird: Gibt es freie Sätze von X, deren Gegenteil, sonst die Antwort. */
    fun countsForHistoryOnSwap(existingFreeSetFlags: List<Boolean>, answer: Boolean): Boolean

    /** Ob die Frage „Verlauf übernehmen?“ gestellt wird. */
    fun asksHistoryQuestion(viaAlternativeChip: Boolean, existingFreeSetsInSession: Boolean, hasCountedHistory: Boolean): Boolean
    // = !viaAlternativeChip && !existingFreeSetsInSession && hasCountedHistory

    /** Optionen im Beenden-Sheet, in Anzeigereihenfolge; erste = vorausgewählt. */
    fun decisionOptions(alreadyAlternativeInPlan: Boolean, isTrainingMaxOrPercentSlot: Boolean): List<ReplacementDecision>
    // alreadyAlternative=false: [REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN?, KEEP_PLAN]
    // alreadyAlternative=true:  [KEEP_PLAN, REPLACE_IN_PLAN?]   (REPLACE_IN_PLAN fehlt bei TM/Prozent)

    fun alternativesAfterRemember(current: List<Long>, replacement: Long): List<Long>     // anhängen, ohne Duplikat
    /** Neue Alternativen der Planzeile, deren Hauptübung von original auf replacement wechselt. */
    fun alternativesAfterReplace(current: List<Long>, original: Long, replacement: Long): List<Long> // [original] + current - replacement - original, ohne Duplikate

    /** Plätze mit Trainingsmaximum oder Prozentvorgaben (kein REPLACE_IN_PLAN, keine Gewichte für B). */
    fun isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget): Boolean
}
```

## Store (S/store/SharedStateStore.kt) und iOS-Brücke (shared/src/iosMain/.../IosTrainingFeature.kt)
- `suspend fun replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`
  - `replacementExerciseId == null` → zurück zu A (beide Ersatzfelder null).
  - Prüft: Session aktiv, Ziel gehört zur Session, gleiche Art, X ≠ A, X nicht Ersatz an anderem Platz der Session.
  - Speichert `replacementCountsForHistory = ExerciseSwapRules.countsForHistoryOnSwap(freeFlagsOfX, countsForHistory ?: true)`.
  - Brücken-Op `"workout.replaceExercise"` mit `sessionId`, `targetId`, optional `exerciseId`, optional `countsForHistory`.
- `addSet(set, intention, restoredExcludedFromExerciseHistory: Boolean? = null)`: setzt das Kennzeichen selbst über `historyExclusionForNewFreeSet`; Sätze mit Snapshot immer false. Brücke `"set.add"` liest optional `restoredExcludedFromExerciseHistory`.
- `updateSet`/`updateCompletedSet`: Kennzeichen aus dem gespeicherten Satz.
- `finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`: wendet Entscheidungen auf den aktuellen Plan an (`(planId, orderIndex)` mit `exerciseId == A`, sonst still überspringen), in derselben Schreiboperation. REPLACE_IN_PLAN: exerciseId → B, Zielgewichte und Gewichte in setTargets auf 0, Progressionsregel bleibt, Alternativen `alternativesAfterReplace`. Brücke `"workout.finish"` liest optional `replacementDecisions: [{targetId, decision}]`.
- `startWorkout` friert `alternativeExerciseIds` (ohne archivierte Übungen nicht filtern; gefiltert wird in der UI) in den Snapshot ein.
- `usesExercise` zählt Alternativen (Plan und Snapshot) und `replacementExerciseId`.
- `applyPerformedSetTargets` und Vorschau-Daten lassen ersetzte Plätze aus.

## Android (Room 19)
- `WorkoutSetEntity.excludedFromExerciseHistory: Boolean = false` (Spalte `INTEGER NOT NULL DEFAULT 0`)
- `WorkoutPlanTargetEntity.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIdsJson: String = "[]"` (`TEXT NOT NULL DEFAULT '[]'`)
- `PlanExerciseEntity.alternativeExerciseIdsJson: String = "[]"`
- `MIGRATION_18_19`: fünf `ALTER TABLE ADD COLUMN`, keine FKs, kein neuer Index nötig.
- Domain (core/model): `WorkoutSet.excludedFromExerciseHistory: Boolean = false`; `PlanExercise.alternativeExerciseIds: List<Long> = emptyList()`; `WorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()`.
- `WorkoutRepository` (core/model/.../domain/repository/WorkoutRepository.kt):
  - `suspend fun replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`
  - `suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`
  - `suspend fun restoreSet(set: WorkoutSet, intention: SetIntention = SetIntention.UNKNOWN): Long`
  - `suspend fun hasCountedHistory(exerciseId: Long): Boolean`
  - `addSet` leitet das Kennzeichen selbst ab (gleiche Regel wie Store, über `ExerciseSwapRules`).
- Alle exercise-spezifischen DAO-Abfragen filtern `excludedFromExerciseHistory = 0` (inkl. Unterabfragen der vier getMostRecentCompletedSets*-Abfragen); workout-weite Abfragen bleiben.
- `ExerciseDao.isExerciseReferenced` zählt Alternativen (LIKE-Scan auf beiden JSON-Spalten, Muster wie percentOfExerciseId) und `replacementExerciseId`.
- Progression (ProgressionRepositoryImpl, ProgressionDao): ersetzte Snapshots (`replacementExerciseId IS NOT NULL`) in generateSingleSession, den Missing-Outcome-Abfragen, getPreviousTargets und hasNewerCompletedWork überspringen.

## UI-Schlüssel und Zeilen
- Ersetzter Platz behält seinen Schlüssel (`planned-<id>` Android, `target-<id>` iOS). Sätze des Platzes = Snapshot-Sätze (A, „Vorher“) + freie Sätze mit `exerciseId == replacementExerciseId`. Diese erscheinen nicht als Zusatzzeile.
- Offene Sätze für B = geplante Arbeitssätze − A's Arbeitssätze am Platz. B's Satznummern ab 1. Individuelle Satzvorgaben: B nimmt Einträge ab Index (Anzahl A-Arbeitssätze), nur Wdh./Cardio-Ziel.
- Vorbelegung für B bei „zählt“: erst der heutige Scope, wenn leer: globaler Verlauf (nur gezählte Sätze). Bei „zählt nicht“: leer.

## Texte (Deutsch = Quelle; EN mitgeliefert, übrige 6 nach docs/uebersetzungen.md)
- „Übung ersetzen“ / "Replace exercise"
- „statt %s“ / "instead of %s"
- „Zurück zu %s“ / "Back to %s"
- „Verlauf von %s übernehmen?“ / "Use your %s history?"
- „Du hast %s schon trainiert. Soll dieses Training zu seinem Verlauf zählen?“ / "You've trained %s before. Should this workout count toward its history?"
- „Ja, Werte übernehmen“ / "Yes, use my numbers"
- „Nein, getrennt halten“ / "No, keep it separate"
- „Zählt nicht zum Verlauf von %s“ / "Doesn't count toward %s history"
- „Vorher: %1$s · %2$d Satz/Sätze“ (Plural) / "Before: %1$s · %2$d set/sets"
- „Ersetzte Übungen“ / "Replaced exercises"
- „%1$s statt %2$s“ / "%1$s instead of %2$s"
- „Als Alternative merken“ / "Save as alternative"
- „%2$s durch %1$s ersetzen“ / "Replace %2$s with %1$s"
- „Nicht ändern“ / "Keep plan"
- „Alternativen“ / "Alternatives"
- „Alternative hinzufügen“ / "Add alternative"
- „Archiviert“ (Chip-Hinweis, falls nicht vorhanden) / "Archived"
- Barrierefreiheit: „%1$s, ersetzt %2$s“ / "%1$s, replaces %2$s"; „Zu %s wechseln“ / "Switch to %s"; „Alternative %s entfernen“ / "Remove alternative %s"

---

### Aufgabe 1: Backup-Schema 19 und reine Tausch-Regeln in :shared

**Dateien:**
- Create: `shared/src/commonMain/kotlin/com/thrym/shared/workout/ExerciseSwap.kt`
- Create: `shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseSwapBackupTest.kt`
- Create: `shared/src/commonTest/kotlin/com/thrym/shared/workout/ExerciseSwapRulesTest.kt`
- Modify: `shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadV1.kt` (Konstanten, KDoc, vier Felder, `countsForExerciseHistory`)
- Modify: `shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadValidator.kt` (`checkNoSchema19Data`, `validateExerciseSwapData`)
- Modify: `shared/src/commonMain/kotlin/com/thrym/shared/backup/LegacySingleRepE1rm.kt` (`countsForPersonalRecords`)
- Modify (Test): `shared/src/commonTest/kotlin/com/thrym/shared/backup/TrainingMaxSchemaTest.kt` (pinnt 18 und benutzt 19 als „neuer“)
- Modify (Test): `data/src/test/java/com/thrym/app/data/repository/BackupRepositoryImplTest.kt` (pinnt 18 und 19, Zeilen 129, 176, 211–212; wird durch den Sprung sonst rot)
- Nicht anfassen: `shared/src/commonTest/kotlin/com/thrym/shared/backup/IronLogBackupFixtures.kt`, `data/src/test/resources/backup-fixtures/`. `SharedStateStore.decodeAndUpgrade`/`canonicalize` brauchen keine Codeänderung. Die Hebung auf 19 kommt allein über `CURRENT_BACKUP_SCHEMA_VERSION`, und die neuen Felder dürfen beim Heben nicht ausdrücklich befüllt werden.

**Schnittstellen:**
- Consumes: nichts aus anderen Aufgaben. Diese Aufgabe kommt zuerst.
- Produces (genau so, aus dem Vertrag):
  - `const val CURRENT_BACKUP_SCHEMA_VERSION = 19`, `const val EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19` (`com.thrym.shared.backup`)
  - `BackupWorkoutSet.excludedFromExerciseHistory: Boolean = false` (`@EncodeDefault(NEVER)`, letztes Feld)
  - `BackupWorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()` (alle NEVER, hinter `restSeconds`)
  - `BackupPlanExercise.alternativeExerciseIds: List<Long> = emptyList()` (NEVER, hinter `restSeconds`)
  - `fun BackupWorkoutSet.countsForExerciseHistory(): Boolean = !excludedFromExerciseHistory` (öffentlich, in `BackupPayloadV1.kt`)
  - `internal fun BackupWorkoutSet.countsForPersonalRecords()` verlangt zusätzlich `countsForExerciseHistory()`. Damit lässt `PersonalRecordRebuilder.rebuild` gekennzeichnete Sätze aus.
  - Validator-Regeln wie im Vertrag. Fehlertexte (Teilstrings, auf die Tests prüfen): `"exercise history exclusions"`, `"exercise replacements"`, `"exercise alternatives"` (Schema-Sperre); `"cannot be excluded from exercise history"`, `"incomplete replacement"`, `"replaced by its own exercise"`, `"missing replacement exercise <id>"`, `"replaced by exercise <id> of another kind"`, `"duplicate workout plan target session/replacement"`, `"twice as an alternative"`, `"its own exercise as an alternative"`, `"missing alternative exercise <id>"`, `"alternative exercise <id> of another kind"`
  - `com.thrym.shared.workout`: `enum class ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }`, `data class ReplacementDecisionInput(val targetId: Long, val decision: ReplacementDecision)`, `object ExerciseSwapRules` mit `historyExclusionForNewFreeSet(existingFreeSetFlags: List<Boolean>, activeReplacementCountsForHistory: Boolean?, restoredFlag: Boolean?): Boolean`, `countsForHistoryOnSwap(existingFreeSetFlags: List<Boolean>, answer: Boolean): Boolean`, `asksHistoryQuestion(viaAlternativeChip: Boolean, existingFreeSetsInSession: Boolean, hasCountedHistory: Boolean): Boolean`, `decisionOptions(alreadyAlternativeInPlan: Boolean, isTrainingMaxOrPercentSlot: Boolean): List<ReplacementDecision>`, `alternativesAfterRemember(current: List<Long>, replacement: Long): List<Long>`, `alternativesAfterReplace(current: List<Long>, original: Long, replacement: Long): List<Long>`, `isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget): Boolean`
  - Zusatz zum Vertrag (additiv, nichts umbenannt): die Überladung `ExerciseSwapRules.isTrainingMaxOrPercentSlot(scheme: String, setTargets: List<PlannedSet>): Boolean`. An sie delegiert die Variante mit `BackupWorkoutPlanTarget`. Android kann sie mit `config.scheme.name` und `setTargets` seines Domain-`WorkoutPlanTarget` aufrufen, ohne einen `BackupWorkoutPlanTarget` zu bauen.

Umgebung für alle Gradle-Aufrufe:
```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

- [ ] **Schritt 1: Fehlschlagende Schema-Tests schreiben**

  `ExerciseSwapBackupTest` (KDoc: „Schema 19: Übung im Training ersetzen und Alternativen im Plan.“). Die Testnamen sind englisch in camelCase, wie in `TrainingMaxSchemaTest` und `LoadDistributionBackupTest`. Json-Einstellungen wie dort (`encodeDefaults = true`, `ignoreUnknownKeys = false`, `explicitNulls = true`). `store()` und `errors()` kommen aus `TrainingMaxSchemaTest`, dazu eine private `MemoryPersistence(var value: String?)` wie in `IronLogBackupFixtureImportTest`.

  Daten:
  - Konstanten: `SQUAT = 1L`, `BENCH = 2L`, `ROW = 3L` (Kategorie `"CARDIO"`), `CURL = 4L` (alle anderen `"LANGHANTEL"`), `NEW_KEYS = listOf("excludedFromExerciseHistory", "replacementExerciseId", "replacementCountsForHistory", "alternativeExerciseIds")`.
  - `base()`: Schema `CURRENT_BACKUP_SCHEMA_VERSION`, die vier Übungen, Plan 1 „Tag 1“, `BackupPlanExercise(1L, 1L, SQUAT, 0, null, 3, 5, 100.0)`.
  - `swapped()`: `base()` und dazu:
    - Plan-Übung 1 mit `alternativeExerciseIds = listOf(BENCH, CURL)`
    - Session `BackupWorkoutSession(1L, 1_000L, 2_000L, 1L, "Tag 1", "", planId = 1L)`
    - Ziel `BackupWorkoutPlanTarget(1L, 1L, 1L, SQUAT, 0, null, BackupProgressionTarget(3, 5, 100.0), BackupProgressionConfig(), replacementExerciseId = BENCH, replacementCountsForHistory = false, alternativeExerciseIds = listOf(BENCH, CURL))`
    - Satz 1: SQUAT, 100.0 kg × 5, `NORMAL`, `planTargetSnapshotId = 1L` (A vor dem Tausch)
    - Satz 2: BENCH, 80.0 kg × 8, `NORMAL`, ohne Snapshot, `excludedFromExerciseHistory = true`

  Tests:
  ```kotlin
  @Test fun exerciseSwapCameWithSchemaNineteen() {
      assertEquals(19, EXERCISE_SWAP_BACKUP_SCHEMA_VERSION)
      assertEquals(EXERCISE_SWAP_BACKUP_SCHEMA_VERSION, CURRENT_BACKUP_SCHEMA_VERSION)
  }
  @Test fun unusedFieldsStayOutOfTheJson() {
      val plain = json.encodeToString(base())
      NEW_KEYS.forEach { assertFalse("\"$it\"" in plain, it) }
      val used = json.encodeToString(swapped())
      NEW_KEYS.forEach { assertTrue("\"$it\"" in used, it) }
      assertFalse("\"excludedFromExerciseHistory\":false" in used)
  }
  @Test fun allNewFieldsRoundTripThroughImportAndExport() = runTest {
      val source = swapped(); assertEquals(emptyList(), errors(source))
      val store = store(); store.importJson(json.encodeToString(source))
      val exported = json.decodeFromString<BackupPayloadV1>(store.exportJson())
      assertEquals(source.planExercises, exported.planExercises)
      assertEquals(source.workoutPlanTargets, exported.workoutPlanTargets)
      assertEquals(source.workoutSets, exported.workoutSets)
  }
  @Test fun olderSchemasRejectEveryNewField() {
      val cases = listOf(
          "exercise history exclusions" to /* Session 1 + nur Satz 2 (BENCH, excluded = true), Ziel ohne Ersatz */,
          "exercise replacements" to /* Ziel mit replacementExerciseId = BENCH, replacementCountsForHistory = true, keine Sätze */,
          "exercise alternatives" to base().copy(planExercises = base().planExercises.map { it.copy(alternativeExerciseIds = listOf(BENCH)) }),
          "exercise alternatives" to /* Ziel ohne Ersatz, alternativeExerciseIds = listOf(CURL) */,
      )
      cases.forEach { (text, payload) ->
          assertEquals(emptyList(), errors(payload), text)
          assertTrue(errors(payload.copy(schemaVersion = 18)).any { text in it }, text)
      }
      assertEquals(emptyList(), errors(base().copy(schemaVersion = 18)))
  }
  @Test fun schemaEighteenStateIsLiftedToNineteenWithoutNewKeys() {
      val old = json.encodeToString(/* Session 1, Ziel ohne Ersatz, Satz 1 */ .copy(schemaVersion = 18))
      val persistence = MemoryPersistence(old)
      val store = SharedStateStore(persistence, seedExercises = base().exercises, nowEpochMillis = { 5_000L })
      val written = requireNotNull(persistence.value)
      assertTrue("\"schemaVersion\":19" in written)
      NEW_KEYS.forEach { assertFalse("\"$it\"" in written, it) }
      assertEquals(store.snapshot(), SharedStateStore.decodeAndUpgradeForPreview(written))
  }
  @Test fun schemaEighteenFileWithANewFieldIsRefused() {
      val smuggled = json.encodeToString(base().copy(schemaVersion = 18,
          planExercises = base().planExercises.map { it.copy(alternativeExerciseIds = listOf(BENCH)) }))
      val error = assertFailsWith<IllegalArgumentException> { SharedStateStore.decodeAndUpgradeForPreview(smuggled) }
      assertTrue("exercise alternatives" in error.message.orEmpty())
  }
  ```

  `TrainingMaxSchemaTest` anpassen:
  - `schemaEighteenIsCurrent` wird zu `trainingMaxCameWithSchemaEighteen`: `assertEquals(18, TRAINING_MAX_BACKUP_SCHEMA_VERSION)` und `assertTrue(CURRENT_BACKUP_SCHEMA_VERSION >= TRAINING_MAX_BACKUP_SCHEMA_VERSION)`.
  - In `newerBackupGetsAnUnderstandableMessageAndChangesNothing` hängt die Version nicht mehr fest: `base().copy(schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION + 1)` und `newer.replace("\"schemaVersion\":${CURRENT_BACKUP_SCHEMA_VERSION + 1}", "\"schemaVersion\":$CURRENT_BACKUP_SCHEMA_VERSION")`.
  - `olderSchemasRejectEveryNewField` (dort 17) bleibt unverändert.

- [ ] **Schritt 2: Rot bestätigen**

  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.ExerciseSwapBackupTest' --tests 'com.thrym.shared.backup.TrainingMaxSchemaTest'
  ```
  Erwartet: BUILD FAILED, weil commonTest nicht kompiliert (`Unresolved reference 'EXERCISE_SWAP_BACKUP_SCHEMA_VERSION'` und `'alternativeExerciseIds'`).

- [ ] **Schritt 3: Schema 19 umsetzen**

  In `BackupPayloadV1.kt`:
  - `CURRENT_BACKUP_SCHEMA_VERSION = 19`, neu `const val EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19` unter `TRAINING_MAX_BACKUP_SCHEMA_VERSION`.
  - Im Datei-KDoc ein Absatz „Schema 19 adds the exercise swap …“, der die vier Felder nennt (alle aus dem JSON weggelassen, solange sie unbenutzt sind).
  - Die vier Felder kommen ans Ende ihrer Klasse, jeweils mit `@EncodeDefault(EncodeDefault.Mode.NEVER)` und KDoc. Am Ende, weil Bestandscode `BackupWorkoutPlanTarget(...)`/`BackupPlanExercise(...)` positionell aufruft. KDoc-Inhalt:
    - Kennzeichen: nur ohne Snapshot und vom Store gesetzt.
    - Ersatzfelder: beide gesetzt oder beide null.
    - Alternativen: in der Reihenfolge des Hinzufügens.
  - `fun BackupWorkoutSet.countsForExerciseHistory(): Boolean = !excludedFromExerciseHistory`, damit Schritt 1 kompiliert. Getestet wird es in Schritt 12.

  In `BackupPayloadValidator.validate`, direkt nach der Zeile mit `checkNoSchema18Data`:
  ```kotlin
  if (payload.schemaVersion < EXERCISE_SWAP_BACKUP_SCHEMA_VERSION) checkNoSchema19Data(errors, payload)
  ```
  Neue `private fun checkNoSchema19Data(errors, payload)` nach dem Muster von `checkNoSchema18Data`, mit `reject` und dem Text `"Schema ${payload.schemaVersion} backup contains $what"`:
  - `workoutSets.any { it.excludedFromExerciseHistory }` → `"exercise history exclusions"`
  - `workoutPlanTargets.any { it.replacementExerciseId != null || it.replacementCountsForHistory != null }` → `"exercise replacements"`
  - `planExercises.any { it.alternativeExerciseIds.isNotEmpty() } || workoutPlanTargets.any { it.alternativeExerciseIds.isNotEmpty() }` → `"exercise alternatives"`

  `SharedBackupPayloadCodec.decodeAndUpgrade` und `canonicalize` bleiben unverändert. Eine neue Top-Level-Liste gibt es nicht, und kein Upgrade-Schritt setzt die Felder ausdrücklich.

- [ ] **Schritt 4: Grün bestätigen**

  Befehl wie in Schritt 2. Erwartet: BUILD SUCCESSFUL. Alle Tests in `ExerciseSwapBackupTest` (6) und `TrainingMaxSchemaTest` laufen grün.

- [ ] **Schritt 5: Android-Unit-Test mitziehen, der die Backup-Version pinnt**

  In `BackupRepositoryImplTest` (Import `com.thrym.shared.backup.CURRENT_BACKUP_SCHEMA_VERSION`):
  - Z. 129 im Test `export serializes one snapshot transaction before writing the document`: `assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, payload.schemaVersion)`
  - Im Test `preview of a backup from a newer schema fails with a clear error instead of a serialization exception`:
    - Z. 176 `"schemaVersion": ${CURRENT_BACKUP_SCHEMA_VERSION + 1}` (Template im Raw-String)
    - Z. 211 `assertEquals(CURRENT_BACKUP_SCHEMA_VERSION + 1, error.backupSchemaVersion)`
    - Z. 212 `assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, error.appSchemaVersion)`
  - Z. 496 (`schemaVersion = 18` mit Trainingsmaxima) bleibt so. Ein Schema-18-Backup muss weiter importierbar sein.

  ```sh
  ./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.BackupRepositoryImplTest' --tests 'com.thrym.app.data.repository.IronLogBackupFixtureImportTest'
  ```
  Erwartet: PASS. Vor der Änderung schlagen die beiden genannten Tests fehl (`expected:<18> but was:<19>` bzw. keine `BackupSchemaTooNewException`).

- [ ] **Schritt 6: Commit**

  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadV1.kt shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadValidator.kt shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseSwapBackupTest.kt shared/src/commonTest/kotlin/com/thrym/shared/backup/TrainingMaxSchemaTest.kt data/src/test/java/com/thrym/app/data/repository/BackupRepositoryImplTest.kt
  git commit -m "Backup: Schema 19 mit Feldern für Übungstausch und Alternativen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 7: Fehlschlagende Validator-Tests schreiben**

  Zwei neue Tests in `ExerciseSwapBackupTest`. Hilfsfunktion `broken(text) { change }` wie in `TrainingMaxSchemaTest.validatorRejectsBrokenSchemaEighteenData`.

  ```kotlin
  @Test fun validatorAcceptsValidSwapData() {
      assertEquals(emptyList(), errors(swapped()))
      // Nach „Zurück zu A“: gekennzeichnete freie Sätze von B ohne aktiven Ersatz
      assertEquals(emptyList(), errors(swapped().withTarget { it.copy(replacementExerciseId = null, replacementCountsForHistory = null) }))
      // Derselbe Ersatz in einer zweiten Session (Session 2, Ziel 2, orderIndex 0, Ersatz BENCH) ist erlaubt
      assertEquals(emptyList(), errors(/* swapped() + zweite Session */))
      // Eine archivierte Alternative ist erlaubt (CURL isArchived = true)
      assertEquals(emptyList(), errors(swapped().copy(exercises = swapped().exercises.map { if (it.id == CURL) it.copy(isArchived = true) else it })))
      // Keine Obergrenze: Übungen 10..39 (Kraft) als 30 Alternativen
      assertEquals(emptyList(), errors(/* Plan-Übung und Ziel mit 30 Alternativen */))
  }
  @Test fun validatorRejectsBrokenSwapData() {
      broken("cannot be excluded from exercise history") { p -> p.copy(workoutSets = p.workoutSets.map { if (it.id == 1L) it.copy(excludedFromExerciseHistory = true) else it }) }
      broken("incomplete replacement") { it.withTarget { t -> t.copy(replacementCountsForHistory = null) } }
      broken("incomplete replacement") { it.withTarget { t -> t.copy(replacementExerciseId = null) } }
      broken("replaced by its own exercise") { it.withTarget { t -> t.copy(replacementExerciseId = SQUAT) } }
      broken("missing replacement exercise 99") { it.withTarget { t -> t.copy(replacementExerciseId = 99L) } }
      broken("replaced by exercise 3 of another kind") { it.withTarget { t -> t.copy(replacementExerciseId = ROW) } }
      broken("duplicate workout plan target session/replacement") { p -> p.copy(workoutPlanTargets = p.workoutPlanTargets +
          p.workoutPlanTargets.single().copy(id = 2L, exerciseId = CURL, orderIndex = 1, alternativeExerciseIds = emptyList(), replacementCountsForHistory = true)) }
      // Für Plan-Übung und Ziel gleichermaßen:
      broken("twice as an alternative") { /* alternativeExerciseIds = listOf(BENCH, BENCH) */ }
      broken("its own exercise as an alternative") { /* listOf(SQUAT) */ }
      broken("missing alternative exercise 99") { /* listOf(99L) */ }
      broken("alternative exercise 3 of another kind") { /* listOf(ROW) */ }
  }
  ```
  Für Cardio gilt dasselbe umgekehrt: Für ein Ziel mit ROW ist eine Kraftübung als Ersatz oder Alternative ebenfalls „another kind“. Ein `broken`-Fall mit einer zusätzlichen Plan-Übung `BackupPlanExercise(2L, 1L, ROW, 1, null, 1, 1, 0.0, setTargets = listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 600))), alternativeExerciseIds = listOf(SQUAT))` prüft das (Text `"alternative exercise 1 of another kind"`).

- [ ] **Schritt 8: Rot bestätigen**

  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.ExerciseSwapBackupTest'
  ```
  Erwartet: FAIL in `validatorRejectsBrokenSwapData` (assertTrue, die Liste `errors` enthält den Text nicht). `validatorAcceptsValidSwapData` läuft schon grün.

- [ ] **Schritt 9: Validator-Regeln umsetzen**

  In `BackupPayloadValidator.validate` nach `validateTrainingMaxData(...)`:
  ```kotlin
  validateExerciseSwapData(errors, payload, exerciseIds)
  ```
  Neue `private fun validateExerciseSwapData(errors: MutableList<String>, payload: BackupPayloadV1, exerciseIds: Set<Long>)`:
  - `val cardioIds = payload.exercises.filter { SetLoad.isCardio(it.category) }.map { it.id }.toSet()`
  - `fun sameKind(a: Long, b: Long) = (a in cardioIds) == (b in cardioIds)`. Geprüft wird nur, wenn beide IDs existieren.
  - Sätze: `excludedFromExerciseHistory && planTargetSnapshotId != null` → `"Workout set ${id} is linked to target snapshot ${snap} and cannot be excluded from exercise history"`
  - Ziele:
    - `(replacementExerciseId == null) != (replacementCountsForHistory == null)` → `"Workout plan target ${id} has an incomplete replacement"`
    - `replacementExerciseId?.let { x -> ... }`:
      - `x == exerciseId` → `"... is replaced by its own exercise"`
      - `x !in exerciseIds` → `"... references missing replacement exercise $x"`
      - `!sameKind(x, exerciseId)` → `"... is replaced by exercise $x of another kind"`
  - Eindeutigkeit des Ersatzes je Session: `checkDuplicateKeys(errors, payload.workoutPlanTargets.filter { it.replacementExerciseId != null }, { it.sessionId to it.replacementExerciseId }, "workout plan target session/replacement")`
  - Alternativen: `checkAlternatives(errors, ids, ownExerciseId, exerciseIds, ::sameKind, label)` für jede Plan-Übung (`"Plan exercise ${id}"`) und jedes Ziel (`"Workout plan target ${id}"`). Die Prüfungen:
    - Duplikate (`ids.groupingBy{it}.eachCount()`, jede ID > 1 einmal melden) → `"$label lists exercise $id twice as an alternative"`
    - `id == own` → `"$label lists its own exercise as an alternative"`
    - fehlende ID → `"$label lists missing alternative exercise $id"`
    - falsche Art → `"$label lists alternative exercise $id of another kind"`
  - Bewusst nicht dabei:
    - eine Obergrenze;
    - eine Prüfung auf archivierte Übungen (gefiltert wird in der UI);
    - die Regel „ein Kennzeichen pro Übung und Training“. Sie setzen Store und Repository durch. Im Validator würde sie ein abweichendes Android-Backup unimportierbar machen, und der Vertrag nennt sie dort nicht.

- [ ] **Schritt 10: Grün bestätigen**

  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.ExerciseSwapBackupTest' --tests 'com.thrym.shared.backup.BackupPayloadValidatorTest' --tests 'com.thrym.shared.backup.TrainingMaxSchemaTest'
  ```
  Erwartet: PASS.

- [ ] **Schritt 11: Commit**

  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadValidator.kt shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseSwapBackupTest.kt
  git commit -m "Backup: Validator prüft Ersatz, Kennzeichen und Alternativen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 12: Fehlschlagender Test für Übungshistorie und Rekorde**

  In `ExerciseSwapBackupTest` (die Klasse liegt im selben Modul, also ist `internal` sichtbar):
  ```kotlin
  @Test fun excludedSetsCountNeitherForExerciseHistoryNorForRecords() {
      val excluded = swapped().workoutSets.single { it.id == 2L }
      assertFalse(excluded.countsForExerciseHistory())
      assertFalse(excluded.countsForPersonalRecords())
      assertTrue(excluded.copy(excludedFromExerciseHistory = false).countsForPersonalRecords())
      val rebuilt = PersonalRecordRebuilder.rebuild(swapped(), setOf(SQUAT, BENCH)).personalRecords
      assertTrue(rebuilt.none { it.exerciseId == BENCH })
      assertEquals(100.0, rebuilt.single { it.exerciseId == SQUAT && it.type == "MAX_WEIGHT" }.value)
      val counted = swapped().let { p -> p.copy(workoutSets = p.workoutSets.map { it.copy(excludedFromExerciseHistory = false) }) }
      assertEquals(80.0, PersonalRecordRebuilder.rebuild(counted, setOf(BENCH)).personalRecords
          .single { it.exerciseId == BENCH && it.type == "MAX_WEIGHT" }.value)
  }
  ```
  Ausführen wie in Schritt 8. Erwartet: FAIL bei `assertFalse(excluded.countsForPersonalRecords())`.

- [ ] **Schritt 13: Umsetzen**

  In `LegacySingleRepE1rm.kt`:
  ```kotlin
  internal fun BackupWorkoutSet.countsForPersonalRecords(): Boolean =
      countsForExerciseHistory() && resolvedSetType() != WARMUP_SET_TYPE && isStrengthSet && reps >= 0 && SetLoad.isValidWeightKg(weightKg)
  ```
  Den KDoc um „and not excluded from exercise history“ ergänzen. `repairLegacySingleRepE1rm` nutzt dieselbe Funktion. Für Altdaten ändert sich nichts, denn unter Schema 19 gibt es keine Kennzeichen.

  Ausführen wie in Schritt 10, dazu `--tests 'com.thrym.shared.backup.LegacySingleRepE1rmTest'`. Erwartet: PASS.

- [ ] **Schritt 14: Commit**

  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/backup/LegacySingleRepE1rm.kt shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseSwapBackupTest.kt
  git commit -m "Rekorde: Sätze außerhalb der Übungshistorie zählen nicht

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 15: Fehlschlagende Regel-Tests schreiben**

  `ExerciseSwapRulesTest` (englische camelCase-Namen wie die übrigen `workout`-Tests):
  ```kotlin
  @Test fun aNewFreeSetTakesTheFlagOfEarlierFreeSetsThenTheRestoredOneThenTheReplacement() {
      val r = ExerciseSwapRules
      assertTrue(r.historyExclusionForNewFreeSet(listOf(true), activeReplacementCountsForHistory = true, restoredFlag = false))
      assertFalse(r.historyExclusionForNewFreeSet(listOf(false), false, true))
      assertTrue(r.historyExclusionForNewFreeSet(emptyList(), true, true))
      assertFalse(r.historyExclusionForNewFreeSet(emptyList(), false, false))
      assertTrue(r.historyExclusionForNewFreeSet(emptyList(), false, null))
      assertFalse(r.historyExclusionForNewFreeSet(emptyList(), true, null))
      assertFalse(r.historyExclusionForNewFreeSet(emptyList(), null, null))
  }
  @Test fun swappingToAnExerciseWithFreeSetsKeepsTheirAnswer() {
      assertFalse(ExerciseSwapRules.countsForHistoryOnSwap(listOf(true, true), answer = true))
      assertTrue(ExerciseSwapRules.countsForHistoryOnSwap(listOf(false), answer = false))
      assertFalse(ExerciseSwapRules.countsForHistoryOnSwap(emptyList(), answer = false))
      assertTrue(ExerciseSwapRules.countsForHistoryOnSwap(emptyList(), answer = true))
  }
  @Test fun theHistoryQuestionOnlyComesForAPickedExerciseWithCountedHistoryAndNoFreeSets() {
      assertTrue(ExerciseSwapRules.asksHistoryQuestion(false, false, true))
      assertFalse(ExerciseSwapRules.asksHistoryQuestion(true, false, true))
      assertFalse(ExerciseSwapRules.asksHistoryQuestion(false, true, true))
      assertFalse(ExerciseSwapRules.asksHistoryQuestion(false, false, false))
  }
  @Test fun finishOptionsDependOnTheCurrentPlanAndTheSlot() {
      assertEquals(listOf(REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN), ExerciseSwapRules.decisionOptions(false, false))
      assertEquals(listOf(REMEMBER_AS_ALTERNATIVE, KEEP_PLAN), ExerciseSwapRules.decisionOptions(false, true))
      assertEquals(listOf(KEEP_PLAN, REPLACE_IN_PLAN), ExerciseSwapRules.decisionOptions(true, false))
      assertEquals(listOf(KEEP_PLAN), ExerciseSwapRules.decisionOptions(true, true))
  }
  @Test fun rememberingAppendsWithoutADuplicate() {
      assertEquals(listOf(5L, 7L, 9L), ExerciseSwapRules.alternativesAfterRemember(listOf(5L, 7L), 9L))
      assertEquals(listOf(5L, 9L), ExerciseSwapRules.alternativesAfterRemember(listOf(5L, 9L), 9L))
      assertEquals(listOf(9L), ExerciseSwapRules.alternativesAfterRemember(emptyList(), 9L))
  }
  @Test fun replacingMakesTheOriginalTheFirstAlternativeAndDropsTheReplacement() {
      assertEquals(listOf(3L, 5L, 7L), ExerciseSwapRules.alternativesAfterReplace(listOf(5L, 9L, 7L), original = 3L, replacement = 9L))
      assertEquals(listOf(3L), ExerciseSwapRules.alternativesAfterReplace(emptyList(), 3L, 9L))
      assertEquals(listOf(3L, 5L), ExerciseSwapRules.alternativesAfterReplace(listOf(5L, 3L, 5L), 3L, 9L))
  }
  @Test fun trainingMaxAndPercentSlotsAreRecognised() {
      fun target(scheme: String, sets: List<PlannedSet>) = BackupWorkoutPlanTarget(1L, 1L, 1L, 1L, 0, null,
          BackupProgressionTarget(3, 5, 0.0), BackupProgressionConfig(scheme = scheme), sets)
      assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("TM_CYCLE", emptyList())))
      assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("TM_AMRAP", emptyList())))
      assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("MANUAL", listOf(PlannedSet(reps = 5, weightKg = 56.0, percent = 70.0, trainingMaxKg = 80.0)))))
      assertTrue(ExerciseSwapRules.isTrainingMaxOrPercentSlot("MANUAL", listOf(PlannedSet(percent = 50.0, percentOfExerciseId = 2L))))
      assertFalse(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("LINEAR", emptyList())))
      assertFalse(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("MANUAL", listOf(PlannedSet(reps = 8, weightKg = 60.0)))))
      assertFalse(ExerciseSwapRules.isTrainingMaxOrPercentSlot(target("MANUAL", listOf(PlannedSet(reps = 1, cardio = CardioBlock(durationSeconds = 600))))))
  }
  ```

  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.workout.ExerciseSwapRulesTest'
  ```
  Erwartet: BUILD FAILED, weil commonTest nicht kompiliert (`Unresolved reference 'ExerciseSwapRules'`).

- [ ] **Schritt 16: `ExerciseSwap.kt` umsetzen**

  Neue Datei `shared/src/commonMain/kotlin/com/thrym/shared/workout/ExerciseSwap.kt`, Paket `com.thrym.shared.workout`, mit den Signaturen und KDocs aus dem Vertrag. Die Regeln:
  - `historyExclusionForNewFreeSet` = `existingFreeSetFlags.firstOrNull() ?: restoredFlag ?: (activeReplacementCountsForHistory?.not() ?: false)`
  - `countsForHistoryOnSwap` = `existingFreeSetFlags.firstOrNull()?.not() ?: answer`
  - `asksHistoryQuestion` = `!viaAlternativeChip && !existingFreeSetsInSession && hasCountedHistory`
  - `decisionOptions`: Liste in genau der Reihenfolge des Tests. `REPLACE_IN_PLAN` nur bei `!isTrainingMaxOrPercentSlot`.
  - `alternativesAfterRemember` = `if (replacement in current) current else current + replacement`
  - `alternativesAfterReplace` = `(listOf(original) + current.filter { it != replacement && it != original }).distinct()`
  - `isTrainingMaxOrPercentSlot(scheme, setTargets)` = `ProgressionSchemes.isTrainingMax(scheme) || setTargets.any { it.percent != null || it.percentOfExerciseId != null }`. Die Variante mit `target` ruft `isTrainingMaxOrPercentSlot(target.progression.scheme, target.setTargets)` auf.
  - Keine Abhängigkeit von der Plattform, kein Logging. Die Funktionen sind rein.

  Befehl wie in Schritt 15. Erwartet: PASS (7 Tests).

- [ ] **Schritt 17: Commit**

  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/workout/ExerciseSwap.kt shared/src/commonTest/kotlin/com/thrym/shared/workout/ExerciseSwapRulesTest.kt
  git commit -m "Training: reine Regeln für Übungstausch und Entscheidungen beim Beenden

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 18: Golden-Fixtures und :shared gesamt prüfen**

  Der Sprung von `CURRENT_BACKUP_SCHEMA_VERSION` berührt jeden Store-Test. Deshalb läuft hier einmal das ganze `:shared` auf der JVM, dazu die Golden-Fixtures unter Kotlin/Native wie in der iOS-CI:
  ```sh
  ./gradlew :shared:testAndroidHostTest
  ./gradlew :shared:iosSimulatorArm64Test --tests 'com.thrym.shared.backup.IronLogBackupFixtureImportTest'
  ```
  Erwartet: beide PASS. `IronLogBackupFixtureImportTest` bleibt ohne Änderung grün, weil `expectedImportedState` nur `schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION` setzt und keins der neuen Felder im JSON erscheint. Schlägt er fehl, wird der Import-Code korrigiert, nie die Fixtures. Ein Commit ist nur nötig, wenn hier etwas korrigiert werden musste. Dann mit `git add` der geänderten Code-Dateien und der Nachricht „Backup: Golden-Fixtures unter Schema 19 grün“ plus Leerzeile und `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

**Nicht in dieser Aufgabe:**
- **Store-Operationen in `SharedStateStore`, an die Aufgabe „Store: Tausch, Kennzeichen und Abschluss in :shared“:**
  - `replaceExercise`
  - `addSet` mit `restoredExcludedFromExerciseHistory`, die Kennzeichenregel über `ExerciseSwapRules`
  - die Identitätsprüfung von `updateSet`/`updateCompletedSet` um das Kennzeichen erweitern
  - `finishWorkout(sessionId, decisions)`
  - `startWorkout`: Alternativen einfrieren
  - `saveTrainingPlan`: Alternativen normalisieren
  - `usesExercise` mit Alternativen und Ersatz
  - `applyPerformedSetTargets`: ersetzte Plätze auslassen
  - Brücken-Ops `workout.replaceExercise`, `set.add`, `workout.finish` in `IosTrainingFeature`
- **Historien-Filter und Progression in :shared, an die Aufgabe für Progression und Historie in :shared:**
  - `ProgressionLifecycle`: an drei Stellen überspringen
  - `TrainingPrograms.cards` und `firstTrainingMaxKg`
  - `SharedTrainingAnalytics`, `SharedReadinessProjection`, Deload-Trend
  - `SessionRecords`-Eingaben
- **Android (Room 19), an die Android-Aufgaben:**
  - Entities, `MIGRATION_18_19`, exportiertes Schema, DAO-Filter, `isExerciseReferenced`, Repository, Backup-Mapping in `BackupRepositoryImpl`
  - `BackupLifecycleRoundTripTest` (Z. 117/147), `ThrymDatabaseMigrationTest`, `IndividualSetTargetsTest` auf 19. Bis dahin ist nur die Emulator-CI betroffen, weil das Instrumentation-Tests sind.
- **iOS/Swift:** Modell-Decoding (`ILWorkoutSet`, `ILWorkoutPlanTarget`, `ILPlanExercise` samt Zurücksenden der Alternativen in `plan.save`), Zeilenbildung, Vorbelegung, `CardioSetRecord`.
- **UI-Texte** in allen acht Sprachen, an die UI-Aufgaben beider Plattformen.
- **Doku**, an die Doku-Aufgabe:
  - `docs/architektur.md` (Schema 19)
  - `docs/features/uebung-ersetzen.md`
  - `CHANGELOG.md`
  - Hinweis in `iosApp/TESTFLIGHT.md`, dass ältere Builds den auf 19 gehobenen Store nicht mehr lesen
  - AGENTS.md: „bis zur aktuellen (18)“ wird zu 19


---

### Aufgabe 2: Store und iOS-Brücke: Tauschen, Satz-Kennzeichen, Beenden mit Entscheidungen

Kein VERTRAGSPROBLEM. Zwei Hinweise zum Vertrag, ohne dass eine Signatur geändert werden muss:
- `updateCompletedSet` gibt es nur im Android-Repository. Im Store gibt es dafür nur `updateSet`.
- `ExerciseSwapRules.isTrainingMaxOrPercentSlot(target)` sieht nur den Snapshot. Beim Beenden prüft der Store deshalb zusätzlich die aktuelle Planzeile über eine Kopie des Snapshots mit den Werten der Planzeile, siehe Schritt 10.

**Dateien:**
- Modify: `shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt` (`usesExercise` :136, `saveTrainingPlan` :530, `applyPerformedSetTargets` :637, `startWorkout` :898-914, `finishWorkout` :948, `addSet` :1080, `updateSet` :1111, neu `replaceExercise`, private `withReplacementDecisions`)
- Modify: `shared/src/iosMain/kotlin/com/thrym/shared/ios/IosTrainingFeature.kt` (`executeCommand` :373-573, neuer Parser `optionalReplacementDecisions` bei den übrigen `optional…`-Helfern ab :646)
- Create/Test: `shared/src/commonTest/kotlin/com/thrym/shared/store/ExerciseSwapStoreTest.kt`
- Create/Test: `iosApp/ThrymIOSTests/ExerciseSwapBridgeTests.swift`
- Modify (generiert): `iosApp/ThrymIOS.xcodeproj/project.pbxproj`, nur über `python3 iosApp/generate_project.py`

**Schnittstellen:**
- *Consumes* (aus der Aufgabe für Backup-Schema 19, Validator und `ExerciseSwapRules`, voraussichtlich Aufgabe 1):
  - `BackupWorkoutSet.excludedFromExerciseHistory: Boolean = false`
  - `BackupWorkoutPlanTarget.replacementExerciseId: Long?`, `.replacementCountsForHistory: Boolean?`, `.alternativeExerciseIds: List<Long>`
  - `BackupPlanExercise.alternativeExerciseIds: List<Long>`
  - aus `com.thrym.shared.workout`: `enum class ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }` und `data class ReplacementDecisionInput(val targetId: Long, val decision: ReplacementDecision)`
  - `ExerciseSwapRules.historyExclusionForNewFreeSet(existingFreeSetFlags: List<Boolean>, activeReplacementCountsForHistory: Boolean?, restoredFlag: Boolean?): Boolean`
  - `ExerciseSwapRules.countsForHistoryOnSwap(existingFreeSetFlags: List<Boolean>, answer: Boolean): Boolean`
  - `ExerciseSwapRules.alternativesAfterRemember(current: List<Long>, replacement: Long): List<Long>`
  - `ExerciseSwapRules.alternativesAfterReplace(current: List<Long>, original: Long, replacement: Long): List<Long>`
  - `ExerciseSwapRules.isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget): Boolean`
  - Validator-Regeln für Schema 19 (Kennzeichen nur ohne Snapshot, Ersatzfelder gemeinsam gesetzt, eine `replacementExerciseId` pro Session, Alternativen gültig)
- *Produces* (Store, `com.thrym.shared.store.SharedStateStore`):
  - `suspend fun replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`. `null` bedeutet „zurück zu A“.
  - `suspend fun addSet(set: BackupWorkoutSet, intention: SetIntention = SetIntention.UNKNOWN, restoredExcludedFromExerciseHistory: Boolean? = null): Long`. Das Kennzeichen des Aufrufers wird immer überschrieben.
  - `suspend fun updateSet(set, intention)`: das Kennzeichen kommt immer aus dem gespeicherten Satz.
  - `suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`
  - `startWorkout` friert `alternativeExerciseIds` in den Snapshot ein.
  - `saveTrainingPlan` speichert normalisierte Alternativen.
  - `usesExercise` zählt Alternativen und Ersatz. Damit sind auch Löschen und der Wechsel zwischen Kraft und Cardio gesperrt.
  - `applyPerformedSetTargets` überspringt ersetzte Plätze.
- *Produces* (Brücke, JSON-Befehle):
  - `{"op":"workout.replaceExercise","sessionId":L,"targetId":L,"exerciseId":L?,"countsForHistory":Bool?}`
  - `{"op":"workout.finish","sessionId":L,"autoApplyProgression":Bool?,"unitSystem":S?,"replacementDecisions":[{"targetId":L,"decision":"REMEMBER_AS_ALTERNATIVE"|"REPLACE_IN_PLAN"|"KEEP_PLAN"}]?}`
  - `{"op":"set.add","set":{…},"intention":S?,"restoredExcludedFromExerciseHistory":Bool?}`

Gemeinsame Umgebung für alle Gradle-Aufrufe:
```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

Testfixture in `ExerciseSwapStoreTest`. Der Aufbau folgt `CardioAndCategoryStoreTest.store()`: In-Memory-Persistenz, `nowEpochMillis = { now }`, Seed-Übungen (alle `isCustom = true`):
- `A = 1_001L` („Testbank“, BRUST, LANGHANTEL)
- `B = 1_002L` (KURZHANTEL)
- `C = 1_003L` (MASCHINE)
- `D = 1_004L` (KABEL)
- `RUN = 1_005L` (CARDIO)
- `OLD = 1_006L` (LANGHANTEL, `isArchived = true`)

Hilfsfunktionen:
- `planWith(vararg rows)` legt einen Plan „Push“ an. Die Standardzeile ist `A`, 3×8 mit 60 kg, `progression = linear`, `restSeconds = 90`, `supersetGroupId = 1`.
- `startPlan()` startet ihn.
- `target(session, orderIndex)`
- `freeSet(session, exerciseId)` erzeugt `BackupWorkoutSet(0, session, exerciseId, 1, 8, 50.0, NORMAL_SET_TYPE, now)`.
- `slotSet(session, target)` ist derselbe Satz mit `exerciseId = target.exerciseId` und `planTargetSnapshotId = target.id`.

Testnamen sind englisches camelCase wie in den Nachbardateien des Pakets.

- [ ] **Schritt 1: Failing Tests für Tausch und Sperren schreiben**
  ```kotlin
  @Test fun replaceExerciseStoresReplacementAndAnswer() // A→B mit countsForHistory=false
  //   target.replacementExerciseId == B; target.replacementCountsForHistory == false;
  //   target.exerciseId == A; newStore(MemoryPersistence(persisted)).snapshot() == store.snapshot()
  @Test fun replaceExerciseWithoutAnswerCounts()      // countsForHistory=null → replacementCountsForHistory == true
  @Test fun backToOriginalClearsBothReplacementFields() // A→B, log freeSet(B), replaceExercise(s, t, null, null)
  //   replacementExerciseId == null && replacementCountsForHistory == null;
  //   der B-Satz bleibt mit planTargetSnapshotId == null und unverändertem Kennzeichen
  @Test fun replaceExerciseRejectsInvalidSwaps()
  //   Plan mit Zeilen A (0) und C (1); jeweils assertFailsWith<IllegalArgumentException>:
  //   X == A; X == RUN (Cardio für Kraft); X == OLD (archiviert); X == 999 (fehlt);
  //   targetId einer anderen Session; beendete Session;
  //   B schon Ersatz an Ziel 0 → replaceExercise(s, ziel1, B, true)
  @Test fun replacementOrAlternativeKeepsExerciseInUse()
  //   Zeile A mit alternativeExerciseIds = [D]: deleteExercise(D) → IAE "Exercise 1004 is still referenced";
  //   saveExercise(D.copy(category = "CARDIO")) → IAE mit CARDIO_CATEGORY_LOCKED_MESSAGE.
  //   Neuer Plan ohne D, aktive Session, A→D ohne Sätze: deleteExercise(D) → IAE.
  ```
- [ ] **Schritt 2: Laufen lassen (FAIL)**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.store.ExerciseSwapStoreTest'`. Erwartet ist FAIL beim Kompilieren: `Unresolved reference 'replaceExercise'`.
- [ ] **Schritt 3: `replaceExercise` und `usesExercise` umsetzen**
  - `suspend fun replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)` in `SharedStateStore.kt` nach `markSessionDeload`, unter `mutex.withLock`.
  - Vorbedingungen (`require`, englische Diagnosen, kein neuer Katalogeintrag, weil die UI diese Fälle ausschließt):
    - Die Session existiert und hat `endTime == null`.
    - Das Ziel gehört zur Session.
  - Bei `null`: Ist der Platz schon unersetzt, ist das ein No-op ohne Schreiben. Sonst werden beide Felder `null`.
  - Sonst gelten diese Prüfungen:
    - X ≠ `target.exerciseId`.
    - X existiert und ist nicht archiviert.
    - `SetLoad.isCardio(X.category) == SetLoad.isCardio(A.category)`.
    - Kein anderes Ziel der Session hat `replacementExerciseId == X`.
    - Ist schon X am Platz, ist das ein No-op.
  - `freeFlags` = Kennzeichen der Sätze mit `sessionId`, `planTargetSnapshotId == null` und `exerciseId == X`.
  - Gespeichert wird `replacementCountsForHistory = ExerciseSwapRules.countsForHistoryOnSwap(freeFlags, countsForHistory ?: true)`, über `persistAndPublish`. Die Rekorde werden nicht neu aufgebaut, weil sich keine Sätze ändern.
  - `usesExercise` (:136) bekommt zwei zusätzliche Bedingungen: `planExercises.any { exerciseId in it.alternativeExerciseIds }` und `workoutPlanTargets.any { it.replacementExerciseId == exerciseId || exerciseId in it.alternativeExerciseIds }`. Damit greifen `deleteExercise` (:516) und die Kategorie-Sperre (:482) automatisch.
- [ ] **Schritt 4: Laufen lassen (PASS)**: derselbe Befehl wie in Schritt 2, erwartet PASS.
- [ ] **Schritt 5: Commit**
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt shared/src/commonTest/kotlin/com/thrym/shared/store/ExerciseSwapStoreTest.kt
  git commit -m "Store: Übung im Training ersetzen und zurücktauschen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 6: Failing Tests für das Satz-Kennzeichen schreiben**
  ```kotlin
  @Test fun addSetDerivesHistoryExclusionItself()
  //   A→B mit false: addSet(slotSet(A).copy(excludedFromExerciseHistory = true)) → gespeichert false;
  //   addSet(freeSet(B)) → true; addSet(freeSet(C).copy(excludedFromExerciseHistory = true)) → false (C ist kein Ersatz)
  //   zweite Session A→B mit true: freeSet(B) → false
  @Test fun swappingAToBToAToBKeepsOneFlagPerExercise()
  //   A→B(false), freeSet(B) → true; replaceExercise(s, t, null, null);
  //   replaceExercise(s, t, B, countsForHistory = true) → replacementCountsForHistory == false;
  //   neuer freeSet(B) → true; snapshot.workoutSets.filter { it.exerciseId == B }.map { it.excludedFromExerciseHistory }.distinct() == listOf(true)
  @Test fun chainSwapAToBToCKeepsEarlierSets()
  //   A→B(false), freeSet(B); replaceExercise(s, t, C, true) → replacementExerciseId == C, counts == true;
  //   B-Satz unverändert true; neuer freeSet(B) (jetzt Zusatzübung) → true; freeSet(C) → false;
  //   danach replaceExercise(s, t, B, true) (A→B→C→B) → counts == false
  @Test fun adHocExerciseTakesOverSlotWithItsCountingSets()
  //   freeSet(B) vor jedem Tausch → false; replaceExercise(s, t, B, countsForHistory = false) → counts == true
  @Test fun undoRestoresOriginalFlagOnlyWithoutOtherFreeSets()
  //   A→B(false), id = addSet(freeSet(B)) → true; deleteSet(id); replaceExercise(s, t, null, null);
  //   addSet(freeSet(B), restoredExcludedFromExerciseHistory = true) → true
  //   andere Session: freeSet(B) → false, dann addSet(freeSet(B), restoredExcludedFromExerciseHistory = true) → false (Regel 1 gewinnt)
  //   addSet(slotSet(A), restoredExcludedFromExerciseHistory = true) → false
  //   A→B(false) ohne B-Sätze, addSet(freeSet(B), restoredExcludedFromExerciseHistory = false)
  //     → Satz false UND target.replacementCountsForHistory == true (im selben Schreibvorgang angeglichen)
  @Test fun updateSetKeepsStoredFlag()
  //   B-Satz mit true; updateSet(stored.copy(reps = 9, excludedFromExerciseHistory = false))
  //   → reps == 9, excludedFromExerciseHistory == true
  ```
- [ ] **Schritt 7: Laufen lassen (FAIL)**: derselbe Befehl, erwartet FAIL beim Kompilieren (`No parameter with name 'restoredExcludedFromExerciseHistory'`).
- [ ] **Schritt 8: Kennzeichen in `addSet` und `updateSet` umsetzen**
  - `addSet(set, intention = SetIntention.UNKNOWN, restoredExcludedFromExerciseHistory: Boolean? = null): Long`
  - Nach `validateTargetLink` wird das Kennzeichen bestimmt:
    - Mit `planTargetSnapshotId != null` ist es `false`.
    - Sonst `ExerciseSwapRules.historyExclusionForNewFreeSet(existingFreeSetFlags = freie Sätze dieser Session mit gleicher exerciseId, activeReplacementCountsForHistory = workoutPlanTargets.firstOrNull { it.sessionId == set.sessionId && it.replacementExerciseId == set.exerciseId }?.replacementCountsForHistory, restoredFlag = restoredExcludedFromExerciseHistory)`.
  - Gespeichert wird `set.copy(id = id, excludedFromExerciseHistory = flag)`.
  - **Ergänzung (Invariante „ein Kennzeichen pro Übung und Training“):** Ist dies der erste freie Satz von X und ist X gerade Ersatz an Ziel T, setzt derselbe Schreibvorgang `T.replacementCountsForHistory = !flag`. Ein Unterschied entsteht nur, wenn `restoredFlag` die Antwort überstimmt hat.
  - `updateSet`: `reconciledSet` wird mit `.copy(excludedFromExerciseHistory = stored.excludedFromExerciseHistory)` gebildet, vor `validateSetValues(reconciledSet)`. Das Kennzeichen kommt nicht in die Identitätsprüfung (:1122), damit ein Swift-DTO ohne das Feld weiter bearbeiten kann.
- [ ] **Schritt 9: Laufen lassen (PASS)**: derselbe Befehl, erwartet PASS.
- [ ] **Schritt 10: Commit**
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt shared/src/commonTest/kotlin/com/thrym/shared/store/ExerciseSwapStoreTest.kt
  git commit -m "Store: Kennzeichen „zählt nicht zum Verlauf“ beim Einfügen, Bearbeiten und Wiederherstellen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 11: Failing Tests für Alternativen im Plan und beim Start schreiben**
  ```kotlin
  @Test fun saveTrainingPlanNormalizesAlternatives()
  //   Zeile A mit alternativeExerciseIds = [B, B, A, C] → gespeichert [B, C] (Reihenfolge bleibt)
  //   [999] → IAE; [RUN] in einer Kraftzeile → IAE; Cardio-Zeile RUN mit [B] → IAE
  //   erneutes saveTrainingPlan ohne Alternativen → emptyList() (Zeilen werden ersetzt)
  @Test fun startWorkoutFreezesAlternatives()
  //   Zeile A mit [B, OLD] → target.alternativeExerciseIds == listOf(B, OLD) (archivierte werden nicht gefiltert)
  //   nachträgliche Planänderung auf [C] ändert den Snapshot der laufenden Session nicht
  ```
- [ ] **Schritt 12: Laufen lassen (FAIL)**: derselbe Befehl, erwartet FAIL in Assertions: Die Duplikate bleiben bzw. der Validator wirft `Invalid workout state`, und der Snapshot hat `[]`.
- [ ] **Schritt 13: Umsetzen**
  - `saveTrainingPlan` (:565): Im `exercise.copy(...)` wird `alternativeExerciseIds = exercise.alternativeExerciseIds.distinct() - exercise.exerciseId` gesetzt.
  - Davor gelten zwei `require`s: Jede ID ist in `current.exercises` (Text `"Plan exercise references missing alternative $id"`), und `SetLoad.isCardio` jeder Alternative ist gleich dem der Zeile (Text `"Alternative $id has another kind than exercise ${exercise.exerciseId}"`).
  - `asCardio()` behält das Feld per `copy`.
  - `startWorkout` (:899): `BackupWorkoutPlanTarget(..., alternativeExerciseIds = exercise.alternativeExerciseIds)`. `resolveStart` kopiert die Zeilen per `copy`, deshalb sind die Alternativen dort vorhanden.
- [ ] **Schritt 14: Laufen lassen (PASS)**: derselbe Befehl, erwartet PASS.
- [ ] **Schritt 15: Commit**
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt shared/src/commonTest/kotlin/com/thrym/shared/store/ExerciseSwapStoreTest.kt
  git commit -m "Store: Alternativen im Plan speichern und beim Start einfrieren

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 16: Failing Tests für das Beenden mit Entscheidungen, `applyPerformedSetTargets`, Abbrechen und Plan-Löschen schreiben**
  ```kotlin
  @Test fun finishWithRememberAppendsAlternativeOnce()
  //   Zeile A [C]; A→B; finishWorkout(s, listOf(ReplacementDecisionInput(t, REMEMBER_AS_ALTERNATIVE)))
  //   → planExercises.single().alternativeExerciseIds == listOf(C, B); session.endTime != null
  //   Zeile A [B] → REMEMBER → weiterhin listOf(B)
  @Test fun finishWithReplaceInPlanSwapsMainExercise()
  //   Zeile A: 3×8, 60 kg, setTargets = List(3) { PlannedSet(reps = 8, weightKg = 60.0) }, linear, restSeconds 90,
  //   supersetGroupId 1, [B, C]; A→B; REPLACE_IN_PLAN →
  //   row.exerciseId == B; row.id/orderIndex unverändert; targetWeightKg == 0.0;
  //   setTargets.map { it.weightKg } == listOf(0.0, 0.0, 0.0); setTargets.map { it.reps } == listOf(8, 8, 8);
  //   progression == linear; restSeconds == 90; supersetGroupId == 1; alternativeExerciseIds == listOf(A, C)
  @Test fun finishWithKeepPlanChangesNothing()  // planExercises == vorher
  @Test fun finishSkipsDecisionsSilentlyWhenNotApplicable()
  //   (a) Plan während des Trainings geändert (Platz 0 jetzt C) → REMEMBER → Plan == nach der Änderung, Training beendet
  //   (b) deleteTrainingPlan während des Trainings → REPLACE → kein Fehler, endTime != null
  //   (c) Entscheidung für ein unersetztes Ziel und für targetId 999 → nichts ändert sich
  //   (d) Prozentzeile PlannedSet(reps = 5, percent = 75.0), setTrainingMaxes(mapOf(A to 100.0)), A→B, REPLACE → Zeile unverändert
  @Test fun finishIsIdempotentAndIgnoresDecisionsOnRetry()
  //   finishWorkout(s, KEEP_PLAN); finishWorkout(s, REMEMBER) → Plan unverändert, endTime unverändert
  @Test fun applyPerformedSetTargetsSkipsReplacedTarget()
  //   addSet(slotSet(A).copy(reps = 10, weightKg = 70.0)); A→B; finishWorkout(s, REPLACE_IN_PLAN);
  //   applyPerformedSetTargets(s) wirft NICHT; Zeile bleibt B mit 0 kg
  //   zweite Variante mit KEEP_PLAN: Zeile A bleibt 3×8 @ 60 kg (A's Teil-Satz wird nicht übernommen)
  @Test fun cancelWorkoutRemovesReplacementWithTheSession()
  //   A→B(false), freeSet(B); cancelWorkout(s) → keine Targets und Sätze der Session, Store weiter schreibbar (addSet in neuer Session ok)
  @Test fun deletingThePlanKeepsHistoryExclusionOfSets()
  //   A→B(false), freeSet(B), slotSet vorher für A, finishWorkout(s); deleteTrainingPlan(plan)
  //   → B-Satz excludedFromExerciseHistory == true, planTargetSnapshotId == null; A-Satz false, planTargetSnapshotId == null;
  //   workoutPlanTargets leer
  ```
- [ ] **Schritt 17: Laufen lassen (FAIL)**: derselbe Befehl, erwartet FAIL beim Kompilieren: `Too many arguments for finishWorkout`.
- [ ] **Schritt 18: Umsetzen**
  - `finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())` behält den bisherigen Ablauf: Session fehlt oder ist schon beendet → `return@withLock`. Neu ist: `updated = current.copy(workoutSessions = …).withReplacementDecisions(sessionId, decisions)`. Rekorde und Wochen werden wie bisher neu aufgebaut, alles in **einem** `persistAndPublish`.
  - Neue private Funktion (nicht offensichtlich, deshalb mit Rumpf):
  ```kotlin
  private fun BackupPayloadV1.withReplacementDecisions(sessionId: Long, decisions: List<ReplacementDecisionInput>): BackupPayloadV1 {
      var rows = planExercises
      decisions.distinctBy { it.targetId }.forEach { input ->
          val target = workoutPlanTargets.firstOrNull { it.id == input.targetId && it.sessionId == sessionId } ?: return@forEach
          val replacement = target.replacementExerciseId ?: return@forEach
          val row = rows.firstOrNull {
              it.planId == target.planId && it.orderIndex == target.orderIndex && it.exerciseId == target.exerciseId
          } ?: return@forEach // Plan geändert oder gelöscht: still überspringen
          val changed = when (input.decision) {
              ReplacementDecision.KEEP_PLAN -> row
              ReplacementDecision.REMEMBER_AS_ALTERNATIVE -> row.copy(
                  alternativeExerciseIds = ExerciseSwapRules.alternativesAfterRemember(row.alternativeExerciseIds, replacement),
              )
              ReplacementDecision.REPLACE_IN_PLAN ->
                  if (ExerciseSwapRules.isTrainingMaxOrPercentSlot(target) ||
                      ExerciseSwapRules.isTrainingMaxOrPercentSlot(target.copy(setTargets = row.setTargets, progression = row.progression))
                  ) row else row.copy(
                      exerciseId = replacement,
                      targetWeightKg = 0.0,
                      setTargets = row.setTargets.map { it.copy(weightKg = 0.0) },
                      alternativeExerciseIds = ExerciseSwapRules.alternativesAfterReplace(row.alternativeExerciseIds, row.exerciseId, replacement),
                  )
          }
          if (changed != row) rows = rows.map { if (it.id == row.id) changed else it }
      }
      return copy(planExercises = rows)
  }
  ```
  - `applyPerformedSetTargets` (:643): Der Filter wird zu `targets.filter { it.replacementExerciseId == null && PlannedSets.takesPerformedValues(it.setTargets) }`.
  - `removeSession` und `withoutTrainingPlans` bleiben **unverändert**. Die Ersatzfelder liegen am Snapshot und gehen mit ihm weg. Das Kennzeichen liegt am Satz und bleibt, und es hat dort immer `planTargetSnapshotId == null`. Die Tests aus Schritt 16 halten das fest.
- [ ] **Schritt 19: Laufen lassen (PASS)**: `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.store.*'` (neue Klasse, dazu `SharedStateStoreTest`, `ProgressionLifecycleTest` und `CardioAndCategoryStoreTest` wegen der geänderten Signaturen), erwartet PASS.
- [ ] **Schritt 20: Commit**
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt shared/src/commonTest/kotlin/com/thrym/shared/store/ExerciseSwapStoreTest.kt
  git commit -m "Store: Beenden wendet Ersatz-Entscheidungen im selben Schreibvorgang an

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 21: Failing XCTest für die Brücke schreiben**
  - Datei `iosApp/ThrymIOSTests/ExerciseSwapBridgeTests.swift` mit `@MainActor final class ExerciseSwapBridgeTests: XCTestCase`.
  - `emptyStore()` und `id(_:in:)` werden wie in `CardioWorkoutTests` kopiert. Gesendet wird roh über `store.command(…)`, gelesen roh über `JSONSerialization` aus `IosTrainingFeature().currentJson()`, damit der Test nicht von den Swift-Modellen der iOS-Aufgabe abhängt.
  ```swift
  func testReplaceAddAndFinishWithDecisionThroughTheBridge() async throws
  // savePlan mit „Bankdrücken (Langhantel)“ (A) 3×8; requestWorkoutStart; t = data.workoutPlanTargets.first.id
  // XCTAssertTrue(await store.command("workout.replaceExercise", fields: ["sessionId": s, "targetId": t, "exerciseId": B, "countsForHistory": false]))
  //   mit B = „Bankdrücken (Kurzhantel)“; raw target["replacementExerciseId"] == B, ["replacementCountsForHistory"] == false
  // XCTAssertTrue(await store.command("set.add", fields: ["set": encoded(ILWorkoutSet(sessionId: s, exerciseId: B, setNumber: 1, reps: 8, weightKg: 30, setType: "NORMAL", completedAt: 1_000)), "restoredExcludedFromExerciseHistory": true]))
  //   raw set["excludedFromExerciseHistory"] == true
  // XCTAssertFalse(await store.command("workout.finish", fields: ["sessionId": s, "replacementDecisions": [["targetId": t, "decision": "MAYBE"]]]))
  //   Session danach weiterhin ohne endTime
  // XCTAssertTrue(await store.command("workout.finish", fields: ["sessionId": s, "autoApplyProgression": false, "unitSystem": "METRIC",
  //   "replacementDecisions": [["targetId": t, "decision": "REMEMBER_AS_ALTERNATIVE"]]]))
  //   raw planExercises[0]["alternativeExerciseIds"] == [B]
  func testBackToOriginalWithoutExerciseId() async throws
  // replaceExercise ohne "exerciseId" → raw target ohne "replacementExerciseId"
  ```
- [ ] **Schritt 22: Laufen lassen (FAIL)**
  ```sh
  python3 iosApp/generate_project.py
  xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/ExerciseSwapBridgeTests
  ```
  Erwartet ist FAIL: `command` liefert `false` mit „Unknown training command: workout.replaceExercise“.
- [ ] **Schritt 23: Brücke umsetzen** in `IosTrainingFeature.executeCommand`:
  - `"workout.replaceExercise" -> activeStore.replaceExercise(sessionId = command.requiredLong("sessionId"), targetId = command.requiredLong("targetId"), replacementExerciseId = command.optionalLong("exerciseId"), countsForHistory = command.optionalBool("countsForHistory"))`
  - `"workout.finish"`:
    - `val decisions = command.optionalReplacementDecisions("replacementDecisions")` wird **vor** jeder Mutation geparst.
    - Dann `activeStore.finishWorkout(sessionId, decisions)`, dann `lifecycle.generateForFinishedSession(sessionId)`.
    - Neu ist: `if (decisions.any { it.decision == ReplacementDecision.REPLACE_IN_PLAN }) lifecycle.reconcileOutstandingSuggestions()`. Ältere PENDING-Vorschläge für A an dieser Planzeile werden dadurch STALE.
    - Danach folgt wie bisher Auto-Apply.
  - `"set.add" -> activeStore.addSet(set = …, intention = …, restoredExcludedFromExerciseHistory = command.optionalBool("restoredExcludedFromExerciseHistory"))`
  - Neuer Helfer `private fun JsonObject.optionalReplacementDecisions(key: String): List<ReplacementDecisionInput>`:
    - Fehlt der Schlüssel oder ist er `JsonNull`, gibt er `emptyList()` zurück.
    - Kein Array → `IllegalArgumentException("Field '$key' is not an array")`.
    - Pro Eintrag werden `requiredLong("targetId")` und `requiredString("decision")` gelesen und streng über `ReplacementDecision.entries.firstOrNull { it.name == raw } ?: throw IllegalArgumentException("Unknown replacement decision: $raw")` aufgelöst, wie bei `requiredIntention`.
    - `require(targetIds distinct) { "Duplicate replacement decision target" }`.
    - Alle Texte sind englische Diagnosen und brauchen keinen Eintrag in `Localizable.xcstrings`.
  - Zum Kompilieren: `./gradlew :shared:compileKotlinIosSimulatorArm64`, erwartet BUILD SUCCESSFUL.
- [ ] **Schritt 24: Laufen lassen (PASS)**: dieselben zwei Befehle wie in Schritt 22, erwartet PASS (2 Tests). Danach kontrollieren, dass ein erneuter Lauf von `python3 iosApp/generate_project.py` nichts mehr ändert (`git diff --exit-code iosApp/ThrymIOS.xcodeproj`).
- [ ] **Schritt 25: Commit**
  ```sh
  git add shared/src/iosMain/kotlin/com/thrym/shared/ios/IosTrainingFeature.kt iosApp/ThrymIOSTests/ExerciseSwapBridgeTests.swift iosApp/ThrymIOS.xcodeproj/project.pbxproj
  git commit -m "iOS-Brücke: workout.replaceExercise, Entscheidungen bei workout.finish, Wiederherstellen bei set.add

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

**Nicht in dieser Aufgabe:**
- Schema-19-Felder, Validator-Regeln, `checkNoSchema19Data`, `countsForExerciseHistory()`/`countsForPersonalRecords()` und `ExerciseSwapRules` mit eigenen Tests: Aufgabe zu Backup-Schema 19 und reinen Regeln (voraussichtlich Aufgabe 1).
- Überspringen ersetzter Plätze in `ProgressionLifecycle` (`generateForSession`, `sessionNeedsGeneration`, `loadPreviousComparableOutcomes`, `hasOutdatedHistory`), `TrainingPrograms.cards`, `SharedReadinessProjection`, `PersonalRecordRebuilder` und Analytics: Aufgabe zu Progression, Trainingsmaximum und Historienfiltern in `:shared`.
- Swift-Modelle (`ILWorkoutSet.excludedFromExerciseHistory`, Ersatz- und Alternativfelder an `ILWorkoutPlanTarget`/`ILPlanExercise`, die Alternativen in `plan.save` zurückschicken). Ebenso die `IOSTrainingStore`-Wrapper für `replaceExercise`/`finishWorkout(decisions:)`/Undo, die Zeilenbildung, den Rest-Timer-Schlüssel, die Vorschau „Planänderungen prüfen“ (`IOSWorkoutCompletionScreen.changes`), das Beenden-Sheet und die Texte in `Localizable.xcstrings`: iOS-Aufgaben (Training und Plan-Editor).
- Room 19, `WorkoutRepository.replaceExercise/finishWorkout/restoreSet/hasCountedHistory`, DAO-Filter, `isExerciseReferenced`, Android-Progression und das Pendant zum Reconcile: Android-Daten-Aufgaben.
- Doku (`docs/features/uebung-ersetzen.md`, `docs/architektur.md`, `CHANGELOG.md`): Doku-Aufgabe.

---

### Aufgabe 3: Historie, Rekorde, Progression und Trainingsmaximum in :shared

Diese Aufgabe sorgt dafür, dass jeder Leser in `:shared`, der etwas über eine einzelne Übung aussagt, Sätze mit `excludedFromExerciseHistory = true` weglässt. Ersetzte Plätze (`replacementExerciseId != null`) überspringt er, als gäbe es sie nicht. Leser, die über das Training als Ganzes sprechen (Volumen, Muskelbelastung, RPE, Versagensquote, Trainings-XP, Cardio-Minuten pro Woche), bleiben unverändert. Ein Test hält das jeweils fest.

Vor jedem Gradle-Aufruf:
`export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home; export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`

**Dateien:**
- Create:
  - `shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseHistoryExclusionTest.kt`
- Modify:
  - `shared/src/commonMain/kotlin/com/thrym/shared/backup/LegacySingleRepE1rm.kt` (`countsForPersonalRecords()`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/analytics/SharedTrainingAnalytics.kt` (`exerciseStatistics`, `compoundE1rmTrends`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/analytics/SharedReadinessProjection.kt` (`assess`, `buildSessionRows`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/trainingmax/TrainingPrograms.kt` (`firstTrainingMaxKg`, private `cards()`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/cardio/CardioFigures.kt` (`CardioSetRecord`, `recordedSets`, `exercise`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/gamification/GamificationEngine.kt` (`GamificationInput`, `evaluate`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/workout/SessionRecords.kt` (nur KDoc an `RecordSetInput`)
  - `shared/src/commonMain/kotlin/com/thrym/shared/store/ProgressionLifecycle.kt` (`sessionNeedsGeneration`, `generateForSession`, `loadPreviousComparableOutcomes`, `hasOutdatedHistory`)
  - `iosApp/ThrymIOS/Gamification/IOSGamification.swift` (eine Zeile, nur damit der Build kompiliert)
- Test:
  - `shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseHistoryExclusionTest.kt` (neu)
  - `shared/src/commonTest/kotlin/com/thrym/shared/analytics/SharedTrainingAnalyticsTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/analytics/SharedReadinessProjectionTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/trainingmax/TrainingProgramStoreTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/cardio/CardioFiguresTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/gamification/GamificationEngineTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/store/ProgressionLifecycleTest.kt`

**Schnittstellen:**
- Consumes, aus Aufgabe 1 (Backup-Modell, Schema 19, Validator):
  - `BackupWorkoutSet.excludedFromExerciseHistory: Boolean = false`
  - `fun BackupWorkoutSet.countsForExerciseHistory(): Boolean = !excludedFromExerciseHistory` (öffentlich)
  - `BackupWorkoutPlanTarget.replacementExerciseId: Long? = null` und `.replacementCountsForHistory: Boolean? = null`
  - Der Validator nimmt diese Felder ab Schema 19 an: B existiert und hat die gleiche Art, das Kennzeichen nur bei `planTargetSnapshotId == null`.
- Consumes, aus Aufgabe 2 (Store: Tausch, Kennzeichen, Beenden):
  - `suspend fun SharedStateStore.replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`
  - `addSet(set, intention, restoredExcludedFromExerciseHistory: Boolean? = null)`. Der Store leitet das Kennzeichen selbst ab.
  - `finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`
- Produces:
  - `data class CardioSetRecord(..., val block: CardioBlock, val countsForExerciseHistory: Boolean = true)`. Der neue Parameter steht am Ende.
  - `data class GamificationInput(..., val cardioSessionIds: Set<Long> = emptySet(), val historyExcludedWorkSessionIds: Set<Long> = emptySet())`. Der neue Parameter steht am Ende. `RecordSetInput` bleibt unverändert, weil Swift den Konstruktor mit allen Parametern aufruft.
  - Neues Verhalten, auf das sich die Android- und iOS-Aufgaben verlassen. Die öffentlichen Signaturen bleiben gleich:
    - `PersonalRecordRebuilder.rebuild` und `repairLegacySingleRepE1rm` (über `countsForPersonalRecords()`)
    - `SharedTrainingAnalytics.summarize`: `exerciseStatistics` und der e1RM-Trend der Bereitschaft
    - `SharedReadinessProjection.assess`: Trendzeilen
    - `TrainingPrograms.openSuggestions`, `automaticIncreases`, `trainingMaxEntry` und `firstTrainingMaxKg`
    - `CardioFigures.exercise`
    - `ProgressionLifecycle.generateMissingOutcomes`, `generateOutcomesForSession` und `generateForFinishedSession`

- [ ] **Schritt 1: Failing Test – Rekord-Neuaufbau und Legacy-Reparatur ignorieren gekennzeichnete Sätze**
  Neue Klasse `ExerciseHistoryExclusionTest` (Package `com.thrym.shared.backup`). Die Testnamen folgen dem Paket: Englisch, camelCase.
  - Helfer:
    - `payload(sets, records = emptyList())`: `BackupPayloadV1`, formatVersion 1, schemaVersion 19, Übungen 1 („Bankdruecken“, LANGHANTEL) und 2 („Kurzhantelbankdruecken“, KURZHANTEL), Sessions 1 und 2 beendet
    - `set(id, sessionId, reps, weightKg, excluded = false)` für Übung 2, NORMAL, ohne Snapshot
  - `rebuildIgnoresSetsThatDoNotCountForTheirExercise`: Satz 1 = 80 kg × 5 in Session 1, Satz 2 = 120 kg × 8 in Session 2 mit `excluded = true`.
    ```kotlin
    val records = PersonalRecordRebuilder.rebuild(payload(sets), setOf(2L)).personalRecords.associateBy { it.type }
    assertEquals(80.0, records.getValue("MAX_WEIGHT").value)
    assertEquals(5.0, records.getValue("MAX_REPS").value)
    assertEquals(80.0 * (1.0 + 5.0 / 30.0), records.getValue("MAX_E1RM").value, 1e-9)
    assertEquals(400.0, records.getValue("MAX_VOLUME").value)
    ```
  - `onlyExcludedSetsLeaveNoRecord`: Nur Satz 2 ist vorhanden, gekennzeichnet. Erwartet: `assertTrue(rebuild(...).personalRecords.none { it.exerciseId == 2L })`.
  - `legacyRepairLooksOnlyAtCountedSets`: Gespeichert ist der Rekord `BackupPersonalRecord(7L, 2L, "MAX_E1RM", 100.0 * (1 + 1 / 30.0), 1_000L)`. Einziger Satz ist 100 kg × 1, gekennzeichnet. Erwartet: `assertSame(p, p.repairLegacySingleRepE1rm())`. Heute wird der Rekord auf 100.0 „repariert“.
  - `aSeparateReplacementGetsNoRecordWhileLogging` (Store, Ende zu Ende):
    1. `SharedStateStore` mit In-Memory-Persistence (Muster `MemoryPersistence` aus `ProgressionLifecycleTest`) und Plan „Push“ mit Übung 1 starten.
    2. `replaceExercise(session, target.id, 2L, countsForHistory = false)` aufrufen.
    3. `addSet(BackupWorkoutSet(0, session, 2L, 1, 8, 40.0, "NORMAL", now))` aufrufen.
    4. Prüfen: `assertTrue(snapshot().workoutSets.single { it.exerciseId == 2L }.excludedFromExerciseHistory)` und `assertTrue(snapshot().personalRecords.none { it.exerciseId == 2L })`.
    5. `finishWorkout(session)` aufrufen und erneut prüfen, dass kein Rekord für Übung 2 entsteht, auch kein `MAX_VOLUME`.

- [ ] **Schritt 2: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.ExerciseHistoryExclusionTest'`
  Erwartet: FAIL. Der Neuaufbau liefert MAX_WEIGHT 120.0, die Reparatur gibt eine neue Instanz zurück, und Übung 2 bekommt Rekorde.

- [ ] **Schritt 3: Implementieren**
  In `LegacySingleRepE1rm.kt`:
  `internal fun BackupWorkoutSet.countsForPersonalRecords(): Boolean = countsForExerciseHistory() && resolvedSetType() != WARMUP_SET_TYPE && isStrengthSet && reps >= 0 && SetLoad.isValidWeightKg(weightKg)`
  Die KDoc erwähnt „counts toward its exercise's history“. Die Ergänzung gehört laut Vertrag zum Backup-Modell, wird aber hier umgesetzt. Aufgabe 1 liefert nur das Feld und `countsForExerciseHistory()`. Steht die Zeile schon da, bleibt in diesem Schritt nur der Test. `PersonalRecordRebuilder` selbst ändert sich nicht, er filtert bereits über diese Funktion.

- [ ] **Schritt 4: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.ExerciseHistoryExclusionTest' --tests 'com.thrym.shared.backup.LegacySingleRepE1rmTest' --tests 'com.thrym.shared.backup.AssistedSetBackupTest'`
  Erwartet: PASS.

- [ ] **Schritt 5: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/backup/LegacySingleRepE1rm.kt shared/src/commonTest/kotlin/com/thrym/shared/backup/ExerciseHistoryExclusionTest.kt`
  `git commit -m "Rekorde: Sätze, die nicht zum Verlauf zählen, ergeben keinen Rekord" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 6: Failing Test – Übungsstatistik und e1RM-Trend der Bereitschaft (SharedTrainingAnalytics)**
  Im Helfer `set(...)` von `SharedTrainingAnalyticsTest` den Parameter `excludedFromExerciseHistory: Boolean = false` ergänzen.
  - `` `exercise statistics leave out sets that do not count but weekly volume keeps them` ``:
    - Sessions 1 (2026-09-01), 2 (2026-09-03) und 3 (2026-09-08)
    - Sätze, alle NORMAL: 80 kg × 5 (S1), 90 kg × 3 (S2), 200 kg × 5 (S3, gekennzeichnet)
    - `now` = 2026-09-09T12:00Z
    ```kotlin
    assertEquals(listOf(1L, 2L), stats.sessions.map { it.sessionId })
    assertEquals(99.0, stats.bestE1rmKg, 0.0001)
    assertTrue(stats.recentSets.none { it.sessionId == 3L })
    assertEquals(1670.0, result.weeklyVolume.sumOf { it.volumeKg }, 0.0001)   // Einschluss
    ```
  - `` `deload e1rm trend skips sets that do not count but rpe and failures keep them` ``:
    - Sessions am 2026-08-25, 2026-09-01 und 2026-09-08 mit je 100 kg × 5 NORMAL
    - In S3 stattdessen 60 kg × 5 NORMAL und 60 kg × 5 FAILURE, beide gekennzeichnet
    ```kotlin
    assertEquals(3, readiness.sessionCount)
    assertEquals(0.0, readiness.strongestExerciseChangePercent)
    assertFalse(TrainingReadinessSignal.E1RM_DROP in readiness.signals)
    assertEquals(0.25, readiness.failureRate, 1e-9)   // 1 Versagen von 4 Arbeitssätzen, Einschluss
    ```

- [ ] **Schritt 7: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.analytics.SharedTrainingAnalyticsTest'`
  Erwartet: FAIL. Die Statistik hat 3 Sessions, und das Signal ist E1RM_DROP mit −20 %.

- [ ] **Schritt 8: Implementieren**
  In `SharedTrainingAnalytics.kt`:
  - `exerciseStatistics`: direkt nach `.filter(::isCountedSet)` zusätzlich `.filter { it.countsForExerciseHistory() }`.
  - `compoundE1rmTrends`: in der Satzschleife `if (!set.countsForExerciseHistory()) return@forEach`.
  - `eligibleSets`, `weightedMuscleVolumes`, `volumeBins`, `forWeek`, `assessReadiness` (Sessionzählung), `rpeCreep` und `failureRate` bleiben unverändert.

- [ ] **Schritt 9: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.analytics.SharedTrainingAnalyticsTest'`
  Erwartet: PASS.

- [ ] **Schritt 10: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/analytics/SharedTrainingAnalytics.kt shared/src/commonTest/kotlin/com/thrym/shared/analytics/SharedTrainingAnalyticsTest.kt`
  `git commit -m "Statistik: Übungsseite und Deload-Trend ohne Sätze, die nicht zum Verlauf zählen" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 11: Failing Test – Bereitschaft (SharedReadinessProjection)**
  Im Helfer `set(...)` den Parameter `excludedFromExerciseHistory: Boolean = false` ergänzen, im Helfer `target(...)` den Parameter `replacementExerciseId: Long? = null`. Ist er gesetzt, ist `replacementCountsForHistory = true`.
  - `` `a replaced slot is no trend row` ``:
    - Sessions 1, 2 und 3 mit planId 1 bei `now - 3*DAY`, `now - 2*DAY` und `now - DAY`
    - Targets 10, 20 und 30 (orderIndex 0, je eine pro Session). Target 30 hat `replacementExerciseId = 2L`.
    - S1 und S2: je 3 Sätze 100 kg × 10 am Snapshot. S3: nur 1 Satz 60 kg × 10 an Target 30 (A's Teil-Satz).
    ```kotlin
    val trend = assess(p).trainingTrend.exercises.single { it.exerciseId == 1L }
    assertEquals(2, trend.comparableUnitCount)
    assertNotEquals(ExerciseTrendStatus.DECLINING, trend.status)
    ```
  - `` `sets that do not count are no trend row but still muscle load` ``: Eine Session bei `now - 3_600_000L` mit zwei Sätzen von Übung 1, beide gekennzeichnet.
    ```kotlin
    assertTrue(assessment.trainingTrend.exercises.none { it.exerciseId == 1L })
    assertEquals(2.0, assessment.muscleGroups.first { it.muscleGroup == "BRUST" }.setsInWindow)
    ```

- [ ] **Schritt 12: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.analytics.SharedReadinessProjectionTest'`
  Erwartet: FAIL. `comparableUnitCount` ist 3, und Übung 1 hat eine Trendzeile.

- [ ] **Schritt 13: Implementieren**
  In `SharedReadinessProjection.assess` einen zweiten Map-Eintrag `trendSetsBySession` anlegen: `eligibleSets.filter { it.countsForExerciseHistory() }`, gruppiert wie `setsBySession`. Nur `buildSessionRows` bekommt diese Map. `muscleLoadHistory` und `sessionMuscleGroups` behalten `setsBySession`.
  In `buildSessionRows`:
  - Gebundener Slot (`bound`) mit `targetsById[slot]?.replacementExerciseId != null`: `continue`, an derselben Stelle wie der `usesPercent`-Ausschluss. Kein `slotsByExercise`-Eintrag, also gibt es keinen falschen Slotwechsel.
  - Ungebundene Sätze: `val target = if (bound) targetsById[slot] else onlyTarget?.takeIf { it.replacementExerciseId == null }`. Ein ersetzter Snapshot liefert so nie das Ziel für freie Sätze.

- [ ] **Schritt 14: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.analytics.SharedReadinessProjectionTest' --tests 'com.thrym.shared.readiness.TrainingTrendEngineRegressionTest'`
  Erwartet: PASS.

- [ ] **Schritt 15: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/analytics/SharedReadinessProjection.kt shared/src/commonTest/kotlin/com/thrym/shared/analytics/SharedReadinessProjectionTest.kt`
  `git commit -m "Bereitschaft: ersetzte Plätze und nicht gezählte Sätze bilden keinen Kraft-Trend" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 16: Failing Test – Trainingsmaximum: erster Wert, TM-Karten, verpasste Woche**
  In `TrainingProgramStoreTest`. Die Klasse nutzt die vorhandenen Helfer `waveProgram`, `train`, `log`, `open`, `tick`, `position` und die Übung `FRONT_SQUAT` (LANGHANTEL, gleiche Art wie SQUAT).
  - `aReplacedCardIsNoMissedWeekOfTheCycle`: Dies ist der Entscheidungstest für „nicht verpasst“.
    1. `store.setTrainingMaxes(mapOf(SQUAT to 90.0, BENCH to 55.0))`.
    2. Drei Wochen trainieren. In Woche 2 läuft der Kniebeuge-Tag so: `startWorkout("Training", squatDay, program)`, dann `replaceExercise(session, target.id, FRONT_SQUAT, countsForHistory = true)`, dann `addSet(BackupWorkoutSet(0, session, FRONT_SQUAT, 1, 5, 60.0, "NORMAL", now))`, dann `finishWorkout(session)`. Alle anderen Tage über `train(...)`.
    ```kotlin
    assertEquals(2, position(program).cycle)          // die Woche gilt als trainiert
    val squat = open().single { it.exerciseId == SQUAT }
    assertEquals(TrainingMaxReason.CYCLE_COMPLETED to 95.0, squat.reason to squat.suggestedKg)
    ```
  - `aReplacedAmrapCardLeadsToNoSuggestion`:
    1. Plan `planExercise(SQUAT, nsunsSquat, amrapRule)` anlegen und `setTrainingMaxes(SQUAT to 127.5)` setzen.
    2. Starten und `log(session, reps = mapOf(2 to 6), leaveOut = (3..8).toSet())`. A schafft das AMRAP mit 6 Wiederholungen.
    3. `replaceExercise(session, target.id, FRONT_SQUAT, true)` und `finishWorkout(session)`.
    ```kotlin
    assertEquals(emptyList(), open())   // heute: [132.5]
    ```
  - `firstTrainingMaxIgnoresSetsThatDoNotCount`:
    1. Plan mit `planExercise(BENCH, …manual)` starten.
    2. `replaceExercise(session, target.id, SQUAT, countsForHistory = false)` und `addSet(BackupWorkoutSet(0, session, SQUAT, 1, 5, 120.0, "NORMAL", now))`.
    3. `finishWorkout(session)`.
    ```kotlin
    assertNull(TrainingPrograms.firstTrainingMaxKg(data, SQUAT, 90.0, UnitSystem.METRIC, now))   // heute: 125.0
    ```

- [ ] **Schritt 17: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.trainingmax.TrainingProgramStoreTest'`
  Erwartet: FAIL. Ergebnisse vorher: TOP_SET_MISSING bei 90.0, ein Vorschlag von 132.5 und ein erster Wert von 125.0.

- [ ] **Schritt 18: Implementieren**
  In `TrainingPrograms.kt`:
  - `firstTrainingMaxKg`: Satzfilter `it.exerciseId == exerciseId && it.sessionId in finished && it.isStrengthSet && it.countsForExerciseHistory()`. Der Rekord ist seit Schritt 3 schon gefiltert.
  - Private `BackupPayloadV1.cards()`: Target-Filter um `&& it.replacementExerciseId == null` ergänzen. Ein ersetzter Platz wird damit weder in `afterCycle` noch in `afterWorkout` gezählt. Die Woche selbst bleibt über `eventsOf` (Sessions) ein Ereignis. Fehlt einer Woche die Wochennummer, wirkt sie in `ProgramWeeks.pastWeeks` als Joker, also keine Umstellung der Wochenlogik.
  - KDoc von `openSuggestions` ergänzen: „Replaced cards are left out; their week counts as trained, not as missed.“

- [ ] **Schritt 19: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.trainingmax.*'`
  Erwartet: PASS. Bestehende Fälle wie `aSkippedLastWeekIsNoCompletedCycle` bleiben grün.

- [ ] **Schritt 20: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/trainingmax/TrainingPrograms.kt shared/src/commonTest/kotlin/com/thrym/shared/trainingmax/TrainingProgramStoreTest.kt`
  `git commit -m "Trainingsmaximum: ersetzte Karten überspringen, erster Wert nur aus gezählten Sätzen" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 21: Failing Test – Cardio: Kennzeichen in `CardioSetRecord`, Bestwerte ohne, Wochenminuten mit**
  Helfer `record(...)` in `CardioFiguresTest` um `counts: Boolean = true` ergänzen. Er übergibt `countsForExerciseHistory = counts`.
  - `exerciseStatisticsSkipBlocksThatDoNotCount`: `r1 = record(1, 1, monday, run(1_800, 5_000.0))` und `r2 = record(2, 2, monday + 1, run(3_600, 10_000.0), counts = false)`.
    ```kotlin
    val stats = CardioFigures.exercise(listOf(r1, r2), CardioProfile.PACE)
    assertEquals(listOf(1L), stats.sessions.map { it.sessionId })
    assertEquals(1L, stats.longestTime?.sessionId); assertEquals(1L, stats.longestDistance?.sessionId)
    assertEquals(5_400, CardioFigures.weeks(listOf(r1, r2), monday + 2, WeekStart.MONDAY, weekCount = 1).single().seconds)
    ```
  - `recordedSetsCarryTheHistoryFlag`: Minimaler `BackupPayloadV1` mit einer beendeten Session und einem Cardio-Satz (`cardio = run(600, null)`, `excludedFromExerciseHistory = true`).
    ```kotlin
    assertFalse(CardioFigures.recordedSets(p, now, "UTC").single().countsForExerciseHistory)
    ```

- [ ] **Schritt 22: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.cardio.CardioFiguresTest'`
  Erwartet: FAIL. Der Kompilierfehler lautet „No parameter named countsForExerciseHistory“.

- [ ] **Schritt 23: Implementieren**
  In `CardioFigures.kt`:
  - `CardioSetRecord` bekommt als letzten Parameter `val countsForExerciseHistory: Boolean = true`. Die KDoc sagt: „false: the block shows in the workout and the weekly minutes, not on the exercise page“.
  - `recordedSets` setzt `countsForExerciseHistory = set.countsForExerciseHistory()`.
  - `exercise(sets, profile)` arbeitet auf `sets.filter { it.countsForExerciseHistory }`. Das gilt für Sessions und Bestwerte.
  - `weeks` bleibt unverändert.
  - Swift erzeugt `CardioSetRecord` nicht selbst. Android-Aufrufer mit benannten Argumenten kompilieren unverändert.

- [ ] **Schritt 24: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.cardio.CardioFiguresTest' --tests 'com.thrym.shared.store.CardioAndCategoryStoreTest'`
  Erwartet: PASS.

- [ ] **Schritt 25: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/cardio/CardioFigures.kt shared/src/commonTest/kotlin/com/thrym/shared/cardio/CardioFiguresTest.kt`
  `git commit -m "Cardio: Bestwerte nur aus gezählten Blöcken, Wochenminuten unverändert" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 26: Failing Test – XP: Rekord- und Marken-XP ohne, Trainings-XP mit**
  Helfer `evaluate(...)` in `GamificationEngineTest` um `excluded: Set<Long> = emptySet()` ergänzen. Er übergibt `historyExcludedWorkSessionIds = excluded`.
  - `aWorkoutOfOnlyExcludedSetsStillEarnsTheTraining`: Session 1 am `monday` mit `set(1, kg = 50.0)`. Session 2 am `monday + 2`. Deren gekennzeichnete Sätze lässt der Aufrufer weg, deshalb `excluded = setOf(2L)`. Session 3 am `monday + 4` mit `set(3, kg = 55.0)`.
    ```kotlin
    assertEquals(listOf(XpEntry(XpSource.TRAINING, 1, 100)), state.session(2)?.entries)
    assertEquals(XpEntry(XpSource.RECORD, 1, 40), state.entry(3, XpSource.RECORD))   // Vergleich nur mit 50 kg
    ```
  - `unknownExcludedSessionsEarnNothing`: `evaluate(emptyList(), emptyList(), excluded = setOf(9L)).totalXp == 0L`.

- [ ] **Schritt 27: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.gamification.GamificationEngineTest'`
  Erwartet: FAIL. Kompilierfehler, weil der Parameter `historyExcludedWorkSessionIds` fehlt.

- [ ] **Schritt 28: Implementieren**
  In `GamificationEngine.kt`:
  - `GamificationInput` bekommt als letzten Parameter `val historyExcludedWorkSessionIds: Set<Long> = emptySet()`.
  - KDoc: Das sind die Trainings mit mindestens einem Arbeitssatz (`SessionRecords.isWorkSet`) mit `excludedFromExerciseHistory`. Die Aufrufer lassen diese Sätze aus `sets` weg. Die Trainings bekommen weiter TRAINING-, COMEBACK- und WEEKLY_GOAL-XP, aber nie RECORD- oder MARK-XP aus ihnen.
  - `evaluate`: `.filter { it.id in workSets || it.id in input.cardioSessionIds || it.id in input.historyExcludedWorkSessionIds }`
  In `SessionRecords.kt` nur die KDoc an `RecordSetInput` ergänzen: „Sets that do not count toward their exercise's history (`excludedFromExerciseHistory`) are left out by the caller; this holds for SessionRecords, SessionSetBadges, StrengthMarks, CompletionHighlights and GamificationEngine.“ Der Konstruktor bleibt unverändert.
  In `iosApp/ThrymIOS/Gamification/IOSGamification.swift` im Aufruf `GamificationInput(...)` nach `cardioSessionIds:` die Zeile `historyExcludedWorkSessionIds: []` ergänzen. Grund: Die Objective-C-Export-Schicht von Kotlin/Native kennt keine Default-Argumente, und Swift übergibt schon heute `cardioSessionIds` ausdrücklich. Der leere Wert hält das heutige Verhalten. Den echten Wert setzt die iOS-Aufgabe.

- [ ] **Schritt 29: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.gamification.*' --tests 'com.thrym.shared.workout.SessionRecordsTest' --tests 'com.thrym.shared.recognition.*'`
  `python3 iosApp/generate_project.py && xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/GamificationTests`
  Erwartet: beide PASS. Danach `git status` prüfen: `project.pbxproj` darf sich nicht ändern.

- [ ] **Schritt 30: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/gamification/GamificationEngine.kt shared/src/commonMain/kotlin/com/thrym/shared/workout/SessionRecords.kt shared/src/commonTest/kotlin/com/thrym/shared/gamification/GamificationEngineTest.kt iosApp/ThrymIOS/Gamification/IOSGamification.swift`
  `git commit -m "XP: Trainings mit nicht gezählten Sätzen behalten Trainings-XP" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 31: Failing Test – Progression überspringt ersetzte Plätze (inklusive des nächsten Trainings von A)**
  In `ProgressionLifecycleTest`:
  - Helfer `workoutSet(...)`: `targetId: Long?` und `excluded: Boolean = false`.
  - `newStore` zusätzlich mit `BackupExercise(2L, "Kurzhantelbankdruecken", "BRUST", "TRIZEPS", "KURZHANTEL", false)`.
  - Neuer Helfer `replacedSessionStore(firstReps: Int = 7, withNextSession: Boolean = true)`, gebaut über `runBlockingStoreTransaction`. Alle Targets haben `BackupProgressionTarget(3, 8, 100.0)` und `linearConfig()`, mit planId 10, exerciseId 1, orderIndex 0.

    | Session | Zeit | Target | Sätze |
    |---|---|---|---|
    | 20 | 1 000–2 000 | 30 | 40–42: 100 kg × `firstReps` |
    | 21 | 3 000–4 000 | 31, mit `replacementExerciseId = 2L` und `replacementCountsForHistory = false` | 50: A 100 kg × 8 an Target 31. 60–62: Übung 2, 40 kg × 8, `targetId = null`, `excluded = true` |
    | 22 (nur mit `withNextSession`) | 5 000–6 000 | 32 | 70–72: 100 kg × 7 |

  - `replacedTargetGetsNoOutcomeAndTheNextOneChainsToTheOneBefore`:
    ```kotlin
    val lifecycle = ProgressionLifecycle(store, nowEpochMillis = { 12_000L })
    assertEquals(2, lifecycle.generateMissingOutcomes())
    val rows = store.snapshot().progressionSuggestions.associateBy { it.sourceTargetSnapshotId }
    assertEquals(setOf(30L, 32L), rows.keys)
    assertEquals("REPEAT_TARGET", rows.getValue(30L).reasonCode)
    assertEquals("STALL_BACKOFF", rows.getValue(32L).reasonCode)   // zweiter Fehlschlag in Folge über 31 hinweg
    assertEquals("PENDING", rows.getValue(32L).status)
    assertEquals(90.0, rows.getValue(32L).suggestedTarget?.weightKg)
    assertEquals(0, lifecycle.generateMissingOutcomes())
    ```
  - `nextWorkoutOfAAfterAReplacedOneStillProgresses`: Das ist der Ablauf beim Beenden, mit `check(size == 1)`.
    ```kotlin
    assertEquals(1, lifecycle.generateForFinishedSession(20L).insertedCount)
    assertEquals(0, lifecycle.generateForFinishedSession(21L).insertedCount)
    assertEquals(1, lifecycle.generateForFinishedSession(22L).insertedCount)   // kein IllegalStateException
    ```
  - `aReplacedSlotDoesNotMakeAnOlderSuggestionStale`: Mit `replacedSessionStore(firstReps = 8, withNextSession = false)`. Session 20 schafft das Ziel, also gibt es einen PENDING-Vorschlag LOAD_ADVANCED. Session 21 hat A-Satz 50 am ersetzten Target.
    ```kotlin
    lifecycle.generateMissingOutcomes()
    assertEquals("PENDING", store.snapshot().progressionSuggestions.single { it.sourceTargetSnapshotId == 30L }.status)   // heute: STALE
    ```

- [ ] **Schritt 32: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.store.ProgressionLifecycleTest'`
  Erwartet: FAIL. Heute entsteht für 31 eine INFORMATIONAL-Zeile (TOO_FEW_WORK_SETS), die die Kette bricht. Für 32 kommt dann REPEAT_TARGET statt STALL_BACKOFF, `insertedCount` für Session 21 ist 1, und der Vorschlag aus Session 20 wird STALE.

- [ ] **Schritt 33: Implementieren**
  In `ProgressionLifecycle.kt` gilt eine gemeinsame private Regel: `private val BackupWorkoutPlanTarget.isReplaced: Boolean get() = replacementExerciseId != null`. Sie greift an vier Stellen:
  1. `sessionNeedsGeneration`: In `targets.any { … }` zuerst `if (target.isReplaced) return@any false`. Sonst gilt die Session bei jedem Durchlauf als offen.
  2. `generateForSession`: In `for (target in targets)` nach der Prüfung `hasNoTargetSuggestion` steht `if (target.isReplaced) continue`. Es gibt keine Bewertung, keine Zeile und keinen `insertedCount`. Die Querverweisprüfung der Sätze bleibt für alle Targets, auch die ersetzten.
  3. `loadPreviousComparableOutcomes`: Im Filter von `previousTargets` steht `!previous.isReplaced &&` vor dem `takeWhile`. Ein ersetzter Platz ist so unsichtbar, und die Kette läuft mit dem Training davor weiter. Das `check(rows.size == 1)` sieht nie einen ersetzten Snapshot.
  4. `hasOutdatedHistory`: Im `newerWork`-Prädikat steht `!target.isReplaced &&`. A's Teil-Sätze an einem ersetzten Platz machen ältere Vorschläge nicht veraltet.

  A's Sätze vor dem Tausch zählen damit nicht für A's Progression. Rekorde und Verlauf von A bleiben unberührt, denn diese Sätze sind nicht gekennzeichnet.

- [ ] **Schritt 34: Test laufen lassen, erwartet PASS**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.store.ProgressionLifecycleTest' --tests 'com.thrym.shared.store.ProgressionReliabilityTest' --tests 'com.thrym.shared.progression.*'`
  Erwartet: PASS.

- [ ] **Schritt 35: Commit**
  `git add shared/src/commonMain/kotlin/com/thrym/shared/store/ProgressionLifecycle.kt shared/src/commonTest/kotlin/com/thrym/shared/store/ProgressionLifecycleTest.kt`
  `git commit -m "Progression: ersetzte Plätze überspringen, die Kette von A läuft weiter" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"`

- [ ] **Schritt 36: Abschlussprüfung, Golden-Fixtures auf JVM und Kotlin/Native**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.backup.IronLogBackupFixtureImportTest' :shared:iosSimulatorArm64Test --tests 'com.thrym.shared.backup.IronLogBackupFixtureImportTest'`
  Erwartet: PASS, ohne Änderung an `IronLogBackupFixtures.kt` oder den Hashes. Kein Commit nötig.

**Nicht in dieser Aufgabe:**
- **Aufgabe 1 (Backup-Modell, Schema 19, Validator):** die Felder `excludedFromExerciseHistory`, `replacementExerciseId`, `replacementCountsForHistory` und `alternativeExerciseIds`, dazu `countsForExerciseHistory()`, `checkNoSchema19Data` und die Validator-Regeln.
- **Aufgabe 2 (Store: Tausch, Kennzeichen, Beenden):**
  - `replaceExercise`, die Ableitung des Kennzeichens in `addSet`, `updateSet` und `updateCompletedSet`, der Wiederherstellungsweg und `finishWorkout` mit Entscheidungen
  - `usesExercise`
  - Ersetzte Plätze in `applyPerformedSetTargets` und in der Vorschau auslassen
- **Android-Aufgaben (Room 19, DAO, Repositories):**
  - Gleiche Filter in SQL: `recalculatePersonalRecords`, alle übungsbezogenen Abfragen in `WorkoutSetDao` inklusive der Unterabfragen, `ProgressionRepositoryImpl` und `ProgressionDao`
  - Die Mapper `toBackupWorkoutSet()` und die Snapshot-Mapper in `TrainingMaxRepositoryImpl` und `ReadinessProjectionSourceImpl` müssen Kennzeichen und `replacementExerciseId` mitgeben, sonst greifen die Regeln dieser Aufgabe auf Android nicht.
  - In `StatisticsRepositoryImpl` muss `CardioSetRecord.countsForExerciseHistory` gesetzt werden.
  - `GamificationRepositoryImpl` lässt gekennzeichnete Sätze aus `sets` weg und befüllt `historyExcludedWorkSessionIds`.
  - Die `RecordSetInput`-Quellen in feature/workout und `ExerciseStatsViewModel` müssen gekennzeichnete Sätze weglassen.
- **iOS-Aufgabe (Swift):**
  - `ILWorkoutSet` und `ILWorkoutPlanTarget` um die neuen Felder erweitern.
  - Gekennzeichnete Sätze in `IOSWorkoutRecords.recordInputs` und in `previousExerciseSets` filtern, vor `guard !exerciseSets.isEmpty`.
  - In `IOSGamification` die echte `historyExcludedWorkSessionIds` statt `[]` übergeben.
  - Cardio-Übungsseite und Statistikliste in Swift über `countsForExerciseHistory`.
  - „N-mal trainiert“ und „schon trainiert?“.
- **Doku-Aufgabe:** `docs/features/progressions-coach.md` und `docs/features/trainingsmaximum.md` (Überspringen ersetzter Plätze; eine ersetzte TM-Karte gilt nicht als verpasste Woche), `docs/features/uebung-ersetzen.md` und `CHANGELOG.md`.
- Bewusst unverändert bleiben, weil sie das Training als Ganzes beschreiben: `SharedRollingVolume`, die Muskel- und Wochenvolumen in `SharedTrainingAnalytics`, `muscleLoadHistory`, `rpeCreep`, `failureRate`, `CardioFigures.weeks`, `TrainingMilestones` und `WeeklyGoal`. Ebenso die nicht produktiv genutzten Controller in commonMain (`DashboardController`, `WorkoutHistoryController`, `ActiveWorkoutController`, `StatisticsOverviewController`).
- Bewusst ohne Änderung in `:shared`: `SessionRecords`, `SessionSetBadges`, `StrengthMarks` und `CompletionHighlights` bekommen ihre Eingaben nur von den Plattformen. Gefiltert wird dort an der Quelle (Android- und iOS-Aufgabe). Hier ändert sich nur die KDoc an `RecordSetInput`.


---

### Aufgabe 4: Android Room 19, Migration, Mapper und Backup

**Dateien:**
- Create:
  - `shared/src/commonMain/kotlin/com/thrym/shared/plans/AlternativeExerciseIds.kt` (JSON-Codec für die beiden `alternativeExerciseIdsJson`-Spalten)
  - `shared/src/commonTest/kotlin/com/thrym/shared/plans/AlternativeExerciseIdsTest.kt`
  - `app/src/test/java/com/thrym/app/data/local/entity/PlanExerciseEntityTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/ProgressionEntityMapperTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/PlanBackupMappersTest.kt`
  - `core/database/schemas/com.thrym.app.data.local.ThrymDatabase/19.json` (erzeugt der KSP-Build, nicht von Hand schreiben)
- Modify:
  - `core/model/src/main/java/com/thrym/app/domain/model/WorkoutSet.kt`
  - `core/model/src/main/java/com/thrym/app/domain/model/TrainingPlan.kt` (`PlanExercise`)
  - `core/model/src/main/java/com/thrym/app/domain/model/Progression.kt` (`WorkoutPlanTarget`)
  - `core/database/src/main/java/com/thrym/app/data/local/entity/WorkoutSetEntity.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/entity/WorkoutPlanTargetEntity.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/entity/PlanExerciseEntity.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/ThrymDatabase.kt` (version 19, `MIGRATION_18_19`, `migration18To19ForTests()`, `create()`)
  - `data/src/main/java/com/thrym/app/data/repository/ProgressionEntityMapper.kt` (`toDomain(WorkoutPlanTargetEntity)`)
  - `data/src/main/java/com/thrym/app/data/repository/PlanBackupMappers.kt` (`BackupPlanExercise.toEntity`, `PlanExerciseEntity.toBackup`, `WorkoutPlanTargetEntity.toBackup`)
  - `data/src/main/java/com/thrym/app/data/repository/BackupRepositoryImpl.kt` (`BackupWorkoutPlanTarget.toEntity`, `toBackupWorkoutSet`, `toWorkoutSetEntity`, Kommentar zu `SCHEMA_VERSION`)
- Test (Modify):
  - `app/src/test/java/com/thrym/app/data/local/entity/WorkoutSetEntityTest.kt`
  - `app/src/androidTest/java/com/thrym/app/data/local/ThrymDatabaseMigrationTest.kt`
  - `app/src/androidTest/java/com/thrym/app/data/local/IndividualSetTargetsTest.kt`
  - `app/src/androidTest/java/com/thrym/app/data/backup/BackupLifecycleRoundTripTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/BackupWorkoutSetRoundTripTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/BackupRepositoryImplTest.kt`
- Nicht anfassen: `data/src/test/resources/backup-fixtures/`, `shared/src/commonTest/kotlin/com/thrym/shared/backup/IronLogBackupFixtures.kt`, `data/src/test/java/com/thrym/app/data/repository/IronLogBackupFixtureImportTest.kt`, `core/database/schemas/.../3.json` bis `18.json`, `.github/scripts/guard-zero-tests.py` (es kommt keine neue Smoke-Klasse dazu; `ThrymDatabaseMigrationTest` und `BackupLifecycleRoundTripTest` stehen schon in `EXPECTED_TEST_CLASSES`).

**Schnittstellen:**
- Consumes (aus der Aufgabe zum Backup-Modell und Validator in `:shared`, Signaturen laut Vertrag):
  - `CURRENT_BACKUP_SCHEMA_VERSION = 19`, `EXERCISE_SWAP_BACKUP_SCHEMA_VERSION = 19` (`S/backup/BackupPayloadV1.kt`)
  - `BackupWorkoutSet.excludedFromExerciseHistory: Boolean = false` (NEVER)
  - `BackupWorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()` (NEVER)
  - `BackupPlanExercise.alternativeExerciseIds: List<Long> = emptyList()` (NEVER)
  - `BackupPayloadValidator`: nimmt Schema-19-Felder unter Schema 19 an und prüft die Vertragsregeln. Schritt 8 bis 13 setzen das voraus.
- Produces (spätere Aufgaben verlassen sich darauf):
  - `object AlternativeExerciseIds { fun encode(ids: List<Long>): String; fun decode(value: String): List<Long> }` in `com.thrym.shared.plans`. `encode(emptyList()) == "[]"`, kompakt ohne Leerzeichen, Reihenfolge bleibt, keine Duplikatbereinigung (das regeln Validator, Repository und Editor).
  - Room-Entities: `WorkoutSetEntity.excludedFromExerciseHistory: Boolean = false` (`@ColumnInfo(defaultValue = "0")`), `WorkoutPlanTargetEntity.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIdsJson: String = "[]"` (`@ColumnInfo(defaultValue = "'[]'")`), `PlanExerciseEntity.alternativeExerciseIdsJson: String = "[]"` (`@ColumnInfo(defaultValue = "'[]'")`)
  - Domain: `WorkoutSet.excludedFromExerciseHistory: Boolean = false`, `PlanExercise.alternativeExerciseIds: List<Long> = emptyList()`, `WorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()`
  - `ThrymDatabase` `version = 19`, `@VisibleForTesting fun migration18To19ForTests(): Migration`
  - Mapper: `WorkoutSetEntity.fromDomain/toDomain`, `PlanExerciseEntity.fromDomain/toDomain`, `ProgressionEntityMapper.toDomain(WorkoutPlanTargetEntity)`, `internal fun WorkoutSetEntity.toBackupWorkoutSet()`, `internal fun BackupWorkoutSet.toWorkoutSetEntity()`, `internal fun WorkoutPlanTargetEntity.toBackup()` (auch von `TrainingMaxRepositoryImpl` genutzt), `internal fun PlanExerciseEntity.toBackup()`, `internal fun BackupPlanExercise.toEntity()`. Alle tragen die neuen Felder unverändert durch.

Gemeinsame Umgebung für jeden Gradle-Aufruf (im Worktree-Wurzelverzeichnis):
```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```
Instrumentation-Tests brauchen einen laufenden Emulator oder ein Gerät. Fehlt beides, laufen sie nur in der Android-CI (`android-emulator-runner`). Das gehört dann in den PR-Text.

- [ ] **Schritt 1: Fehlschlagender Test für den Codec**
  `AlternativeExerciseIdsTest` (Stil wie `PlannedSetsTest`: `kotlin.test`, camelCase-Namen):
  - `encodesInOrderWithoutSpaces`: `assertEquals("[1002,1003]", AlternativeExerciseIds.encode(listOf(1002L, 1003L)))`; `assertEquals("[3,2]", AlternativeExerciseIds.encode(listOf(3L, 2L)))`
  - `emptyListIsTheColumnDefault`: `assertEquals("[]", AlternativeExerciseIds.encode(emptyList()))`; `assertEquals(emptyList(), AlternativeExerciseIds.decode("[]"))`; `assertEquals(emptyList(), AlternativeExerciseIds.decode(""))`
  - `decodeRoundTripsEncode`: `listOf(7L, 1L, 7L)` übersteht `decode(encode(...))` unverändert (der Codec bereinigt keine Duplikate)
  - `rejectsMalformedText`: `assertFailsWith<IllegalArgumentException> { AlternativeExerciseIds.decode("[1,") }` (`SerializationException` ist eine `IllegalArgumentException`)

- [ ] **Schritt 2: Test laufen lassen, erwartet FAIL**
  `./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.plans.AlternativeExerciseIdsTest'` scheitert beim Kompilieren mit `Unresolved reference 'AlternativeExerciseIds'`.

- [ ] **Schritt 3: Codec umsetzen**
  `shared/src/commonMain/kotlin/com/thrym/shared/plans/AlternativeExerciseIds.kt`: `object AlternativeExerciseIds` mit privatem `Json {}` und `ListSerializer(Long.serializer())`. `encode(ids: List<Long>): String` liefert `json.encodeToString(...)`. `decode(value: String): List<Long>` liefert für leeren oder blanken Text `emptyList()`, sonst `json.decodeFromString(...)`, streng wie `PlannedSets.decode`. KDoc: Gilt für `plan_exercises.alternativeExerciseIdsJson` und `workout_plan_targets.alternativeExerciseIdsJson` auf Android. iOS speichert die Liste direkt im Payload. Der Codec liegt in `:shared`, weil `core/database` keine Abhängigkeit auf kotlinx-serialization-json hat (`:shared` bindet sie nur über `implementation` ein).

- [ ] **Schritt 4: Test laufen lassen, erwartet PASS**
  Derselbe Befehl wie in Schritt 2 meldet `BUILD SUCCESSFUL`, 4 Tests grün.

- [ ] **Schritt 5: Commit**
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/plans/AlternativeExerciseIds.kt shared/src/commonTest/kotlin/com/thrym/shared/plans/AlternativeExerciseIdsTest.kt
  git commit -m "$(cat <<'EOF'
  Shared: JSON-Codec für die Alternativen einer Planübung

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  EOF
  )"
  ```

- [ ] **Schritt 6: Fehlschlagende Tests für Domain, Entities und Migration**
  - `WorkoutSetEntityTest` (englische Backtick-Namen wie in der Datei):
    `` `exclusion flag round trips between domain and entity` ``: `WorkoutSet(id = 1L, sessionId = 2L, exerciseId = 3L, setNumber = 1, reps = 8, weightKg = 60.0, excludedFromExerciseHistory = true)`. Prüft `WorkoutSetEntity.fromDomain(set).excludedFromExerciseHistory == true` und `.toDomain().excludedFromExerciseHistory == true`. Ohne Angabe ist das Feld auf beiden Seiten `false`.
  - Neu `PlanExerciseEntityTest`:
    `` `alternatives round trip between domain and entity in order` ``: `PlanExercise(exerciseId = 1L, orderIndex = 0, alternativeExerciseIds = listOf(3L, 2L))`. Prüft `PlanExerciseEntity.fromDomain(5L, it).alternativeExerciseIdsJson == "[3,2]"` und `.toDomain().alternativeExerciseIds == listOf(3L, 2L)`.
    `` `entity without alternatives maps to an empty list` ``: `PlanExerciseEntity(planId = 5L, exerciseId = 1L, orderIndex = 0)`. Die Spalte hat `"[]"`, `toDomain().alternativeExerciseIds == emptyList<Long>()`.
  - Neu `ProgressionEntityMapperTest` (`data`):
    `` `swap fields of a snapshot reach the domain target` ``: `ProgressionEntityMapper().toDomain(WorkoutPlanTargetEntity(id = 30L, sessionId = 10L, planId = 5L, exerciseId = 1L, orderIndex = 0, supersetGroupId = null, target = ProgressionTargetColumns(3, 8, 80.0), progression = ProgressionConfigColumns(), replacementExerciseId = 2L, replacementCountsForHistory = false, alternativeExerciseIdsJson = "[2,4]"))` ergibt `replacementExerciseId == 2L`, `replacementCountsForHistory == false`, `alternativeExerciseIds == listOf(2L, 4L)`. Ein Snapshot ohne die Felder ergibt `null`, `null`, `emptyList()`.
  - `ThrymDatabaseMigrationTest`, neuer Test `migration18To19_addsExerciseSwapColumnsWithNeutralDefaults` nach dem Muster von `migration17To18_...`:
    - `createDatabase(dbName, 18)`. Eingefügt werden: Übungen 1 `'Squat'` und 2 `'Front Squat'` (beide `LANGHANTEL`), Plan 1, `plan_exercises` id 1 mit `setTargetsJson = '[{"kind":"NORMAL","reps":5,"weightKg":100.0}]'`, Session 1 mit `planId = 1`, `workout_plan_targets` (id 1, sessionId 1, planId 1, exerciseId 1, orderIndex 0, targetSets 3, targetReps 5, targetWeightKg 100.0), `workout_sets` id 1 mit `planTargetSnapshotId = 1`.
    - `runMigrationsAndValidate(dbName, 19, true, ThrymDatabase.migration18To19ForTests())`, danach:
      - `SELECT COUNT(*) FROM workout_sets WHERE id = 1 AND excludedFromExerciseHistory = 0` ergibt 1
      - `SELECT COUNT(*) FROM workout_plan_targets WHERE id = 1 AND replacementExerciseId IS NULL AND replacementCountsForHistory IS NULL AND alternativeExerciseIdsJson = '[]'` ergibt 1
      - `SELECT alternativeExerciseIdsJson FROM plan_exercises WHERE id = 1` ergibt `"[]"`, und `setTargetsJson` bleibt byte-identisch
      - `assertColumnDefault(db, "workout_sets", "excludedFromExerciseHistory", "0")`, `assertColumnDefault(db, "plan_exercises", "alternativeExerciseIdsJson", "'[]'")`, `assertColumnDefault(db, "workout_plan_targets", "alternativeExerciseIdsJson", "'[]'")`
      - Ein Insert in `plan_exercises` ohne die neue Spalte bekommt `'[]'`.
      - `PRAGMA foreign_keys = ON`, dann `UPDATE workout_plan_targets SET replacementExerciseId = 2, replacementCountsForHistory = 0, alternativeExerciseIdsJson = '[2]' WHERE id = 1` und `INSERT INTO workout_sets (...)`. Der freie Satz hat exerciseId 2, `planTargetSnapshotId = NULL` und `excludedFromExerciseHistory = 1`. Danach ist `PRAGMA foreign_key_check` leer, und die Werte lassen sich zurücklesen (2, 0, `'[2]'`, 1).
    - Feste Werte umstellen: `assertEquals(18, cursor.getInt(0))` in Z. 299, 343, 427 wird 19. Die drei `assertRecordedIdentityHash(db, "616454754e9b1ce13168b9072127db66")` in Z. 303, 347, 431 bekommen den Platzhalter `NEW_HASH`, den Schritt 8 ersetzt. `.addMigrations(ThrymDatabase.migration18To19ForTests())` kommt hinter jede `migration17To18ForTests()`-Kette (Z. 500, 799, 817). `SupportSQLiteOpenHelper.Callback(18)` in Z. 826 wird `Callback(19)`.
  - `IndividualSetTargetsTest.migration13To15PreservesPlanAndSnapshot`: `ThrymDatabase.migration18To19ForTests()` an die `addMigrations`-Liste anhängen. `assertEquals(18, ...version)` wird 19. Dazu kommen `assertEquals("[]", plan.alternativeExerciseIdsJson)` und `assertEquals("[]", db.progressionDao().getTargetsForSession(1).single().alternativeExerciseIdsJson)`.

- [ ] **Schritt 7: Tests laufen lassen, erwartet FAIL**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.local.entity.*' :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.ProgressionEntityMapperTest'` scheitert beim Kompilieren (`No parameter with name 'excludedFromExerciseHistory'` / `'alternativeExerciseIds'` / `'replacementExerciseId'`).

- [ ] **Schritt 8: Domain, Entities, Room 19 und Migration umsetzen**
  Alles in einem Schritt, damit kein Build die Entities bei `version = 18` kompiliert. Sonst würde KSP `18.json` überschreiben.
  - Domain (core/model), jeweils als letztes Feld mit KDoc:
    - `WorkoutSet.excludedFromExerciseHistory: Boolean = false`: „Zählt nicht zur Übungshistorie; nur bei `planTargetSnapshotId == null`, gesetzt vom Repository, nie vom Aufrufer.“
    - `PlanExercise.alternativeExerciseIds: List<Long> = emptyList()`
    - `WorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()`
  - Entities, als letzte Felder:
    - `WorkoutSetEntity`: `@ColumnInfo(defaultValue = "0") val excludedFromExerciseHistory: Boolean = false`. `toDomain` und `fromDomain` reichen das Feld durch.
    - `WorkoutPlanTargetEntity`: `val replacementExerciseId: Long? = null`, `val replacementCountsForHistory: Boolean? = null`, `@ColumnInfo(defaultValue = "'[]'") val alternativeExerciseIdsJson: String = "[]"`. Kein Fremdschlüssel und kein neuer Index; `foreignKeys` und `indices` bleiben unverändert.
    - `PlanExerciseEntity`: `@ColumnInfo(defaultValue = "'[]'") val alternativeExerciseIdsJson: String = "[]"`. `toDomain` liefert `alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)`, `fromDomain` setzt `alternativeExerciseIdsJson = AlternativeExerciseIds.encode(exercise.alternativeExerciseIds)`.
  - `ProgressionEntityMapper.toDomain(row: WorkoutPlanTargetEntity)` ergänzt `replacementExerciseId = row.replacementExerciseId`, `replacementCountsForHistory = row.replacementCountsForHistory`, `alternativeExerciseIds = AlternativeExerciseIds.decode(row.alternativeExerciseIdsJson)`.
  - `ThrymDatabase`:
    - `version = 19`
    - `private val MIGRATION_18_19 = object : Migration(18, 19)` mit KDoc „Übung ersetzen und Alternativen: fünf additive Spalten, keine Fremdschlüssel, kein Index“. Genau diese fünf Anweisungen:
      ```
      ALTER TABLE `workout_sets` ADD COLUMN `excludedFromExerciseHistory` INTEGER NOT NULL DEFAULT 0
      ALTER TABLE `workout_plan_targets` ADD COLUMN `replacementExerciseId` INTEGER
      ALTER TABLE `workout_plan_targets` ADD COLUMN `replacementCountsForHistory` INTEGER
      ALTER TABLE `workout_plan_targets` ADD COLUMN `alternativeExerciseIdsJson` TEXT NOT NULL DEFAULT '[]'
      ALTER TABLE `plan_exercises` ADD COLUMN `alternativeExerciseIdsJson` TEXT NOT NULL DEFAULT '[]'
      ```
    - `@VisibleForTesting fun migration18To19ForTests(): Migration = MIGRATION_18_19`
    - `MIGRATION_18_19` kommt ans Ende der `addMigrations(...)`-Liste in `create()`. `ensureRuntimeSchemaCompatibility` bleibt unverändert.
  - Schema erzeugen und prüfen:
    ```sh
    ./gradlew :core:database:kspDebugKotlin
    git diff --exit-code core/database/schemas/com.thrym.app.data.local.ThrymDatabase/18.json
    python3 -c "import json;print(json.load(open('core/database/schemas/com.thrym.app.data.local.ThrymDatabase/19.json'))['database']['identityHash'])"
    ```
    Erwartet: `18.json` unverändert (Exit 0), `19.json` neu, mit den fünf Spalten in den `createSql` von `workout_sets`, `workout_plan_targets` und `plan_exercises`. Den ausgegebenen Hash an den drei Stellen für `NEW_HASH` in `ThrymDatabaseMigrationTest` eintragen.

- [ ] **Schritt 9: Tests laufen lassen, erwartet PASS**
  - `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.local.entity.*' :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.ProgressionEntityMapperTest'`: grün.
  - Mit Emulator: `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.ThrymDatabaseMigrationTest,com.thrym.app.data.local.IndividualSetTargetsTest`: grün, einschließlich `migration18To19_addsExerciseSwapColumnsWithNeutralDefaults` und der Pfade v8/v9 auf die aktuelle Version mit neuem Hash.
  - Ohne Emulator: `./gradlew :app:compileDebugAndroidTestKotlin` muss grün sein, die Ausführung übernimmt die CI.

- [ ] **Schritt 10: Commit**
  ```sh
  git add core/model/src/main/java/com/thrym/app/domain/model/WorkoutSet.kt core/model/src/main/java/com/thrym/app/domain/model/TrainingPlan.kt core/model/src/main/java/com/thrym/app/domain/model/Progression.kt core/database/src/main/java/com/thrym/app/data/local/entity/WorkoutSetEntity.kt core/database/src/main/java/com/thrym/app/data/local/entity/WorkoutPlanTargetEntity.kt core/database/src/main/java/com/thrym/app/data/local/entity/PlanExerciseEntity.kt core/database/src/main/java/com/thrym/app/data/local/ThrymDatabase.kt core/database/schemas/com.thrym.app.data.local.ThrymDatabase/19.json data/src/main/java/com/thrym/app/data/repository/ProgressionEntityMapper.kt app/src/test/java/com/thrym/app/data/local/entity/WorkoutSetEntityTest.kt app/src/test/java/com/thrym/app/data/local/entity/PlanExerciseEntityTest.kt data/src/test/java/com/thrym/app/data/repository/ProgressionEntityMapperTest.kt app/src/androidTest/java/com/thrym/app/data/local/ThrymDatabaseMigrationTest.kt app/src/androidTest/java/com/thrym/app/data/local/IndividualSetTargetsTest.kt
  git commit -m "$(cat <<'EOF'
  Datenbank: Room 19 mit Ersatz am Platz, Kennzeichen am Satz und Alternativen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  EOF
  )"
  ```

- [ ] **Schritt 11: Fehlschlagende Tests für die Backup-Abbildung**
  Voraussetzung: Die Backup-Modell-Aufgabe in `:shared` ist gemergt (`CURRENT_BACKUP_SCHEMA_VERSION = 19`, neue Felder, Validator).
  - `BackupWorkoutSetRoundTripTest`, neuer Test `` `history exclusion survives export JSON import round trip and is omitted when false` ``:
    - Entity mit `planTargetSnapshotId = null` und `excludedFromExerciseHistory = true`: `exported.excludedFromExerciseHistory` ist true, `encoded.contains("\"excludedFromExerciseHistory\":true")`, nach dem Import ist das Feld true.
    - Dasselbe Entity mit `false`: `assertFalse(encoded.contains("excludedFromExerciseHistory"))`. Das gilt trotz `encodeDefaults = true` im Test-Json und belegt `@EncodeDefault(NEVER)`. Nach dem Import ist das Feld false.
  - Neu `PlanBackupMappersTest` (`data`, Paket `com.thrym.app.data.repository`):
    - `` `alternatives of a plan exercise survive both mapping directions in order` ``: `PlanExerciseEntity(id = 15L, planId = 5L, exerciseId = 1L, orderIndex = 0, alternativeExerciseIdsJson = "[3,2]")`. `.toBackup().alternativeExerciseIds == listOf(3L, 2L)` und `.toBackup().toEntity().alternativeExerciseIdsJson == "[3,2]"`. Ohne Alternativen ergibt sich `emptyList()` und zurück `"[]"`.
    - `` `snapshot export carries replacement and frozen alternatives` `` (deckt den Weg `TrainingMaxRepositoryImpl` → `WorkoutPlanTargetEntity.toBackup` ab): Entity mit `replacementExerciseId = 2L`, `replacementCountsForHistory = false`, `alternativeExerciseIdsJson = "[2,4]"`. `toBackup()` ergibt genau diese drei Werte. Ein Snapshot ohne die Felder ergibt `null`, `null`, `emptyList()`.
  - `BackupRepositoryImplTest`:
    - Z. 129: `assertEquals(18, payload.schemaVersion)` wird 19.
    - „newer schema“ (Z. 171 ff.): Im JSON wird `"schemaVersion": 19` zu `20`, `assertEquals(19, error.backupSchemaVersion)` zu 20, `assertEquals(18, error.appSchemaVersion)` zu 19.
    - Neu `` `export carries the exercise swap fields of schema 19` ``: `stubSnapshotReads(planExercise = progressionPlanExerciseEntity().copy(alternativeExerciseIdsJson = "[2]"), target = progressionTargetEntity().copy(replacementExerciseId = 2L, replacementCountsForHistory = false, alternativeExerciseIdsJson = "[2]"), sets = progressionSetEntities() + WorkoutSetEntity(id = 23L, sessionId = 10L, exerciseId = 2L, setNumber = 1, reps = 8, weightKg = 60.0, setType = "NORMAL", completedAt = 1300L, excludedFromExerciseHistory = true))`. Nach `exportBackup` gilt: `planExercises.single().alternativeExerciseIds == listOf(2L)`, das Ziel hat `replacementExerciseId == 2L`, `replacementCountsForHistory == false` und `alternativeExerciseIds == listOf(2L)`, nur Satz 23 hat das Kennzeichen, und im Dokument kommt der Text `excludedFromExerciseHistory` genau einmal vor.
    - Neu `` `import writes the exercise swap fields of schema 19 to Room` ``: `validProgressionPayload().copy(schemaVersion = 19, ...)`. Hinzu kommt Übung 2 `"Schraegbankdruecken"` (`BRUST`, `LANGHANTEL`, `isCustom = false`). Alle Sätze bekommen `isWarmup = null, setType = "NORMAL"`. Planübung 15 bekommt `alternativeExerciseIds = listOf(2L)`, Ziel 30 bekommt `replacementExerciseId = 2L, replacementCountsForHistory = false, alternativeExerciseIds = listOf(2L)`. Dazu kommt der freie Satz 23 (exerciseId 2, kein Snapshot, `excludedFromExerciseHistory = true`). Der Ablauf ist `stubSnapshotReads()`, `stubMutations()`, `previewImport` (`assertTrue(preview.validationErrors.joinToString(), preview.isValid)`), `importBackup`. Geprüft wird:
      - `coVerify { trainingPlanDao.replaceAllExercises(match { it.single().alternativeExerciseIdsJson == "[2]" }) }`
      - `coVerify { progressionDao.replaceAllTargets(match { t -> t.single().replacementExerciseId == 2L && t.single().replacementCountsForHistory == false && t.single().alternativeExerciseIdsJson == "[2]" }) }`
      - `coVerify { workoutSetDao.replaceAll(match { s -> s.single { it.id == 23L }.excludedFromExerciseHistory && s.filter { it.id != 23L }.none { it.excludedFromExerciseHistory } }) }`

- [ ] **Schritt 12: Tests laufen lassen, erwartet FAIL**
  `./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.BackupWorkoutSetRoundTripTest' --tests 'com.thrym.app.data.repository.PlanBackupMappersTest' --tests 'com.thrym.app.data.repository.BackupRepositoryImplTest'` scheitert. Die neuen Felder sind nach dem Mapping `false`, `null` oder `emptyList()` bzw. `"[]"`, die Assertions schlagen also an. Die beiden Tests, deren Schema-Nummern in Schritt 11 angepasst wurden, sind dagegen schon grün, weil `CURRENT_BACKUP_SCHEMA_VERSION` bereits 19 ist.

- [ ] **Schritt 13: Backup-Abbildung umsetzen**
  - `PlanBackupMappers.kt`:
    - `BackupPlanExercise.toEntity()` setzt `alternativeExerciseIdsJson = AlternativeExerciseIds.encode(alternativeExerciseIds)`.
    - `PlanExerciseEntity.toBackup()` setzt `alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)`.
    - `WorkoutPlanTargetEntity.toBackup()` setzt `replacementExerciseId`, `replacementCountsForHistory` und `alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)`.
  - `BackupRepositoryImpl.kt`:
    - Das private `BackupWorkoutPlanTarget.toEntity()` setzt `replacementExerciseId`, `replacementCountsForHistory` und `alternativeExerciseIdsJson = AlternativeExerciseIds.encode(alternativeExerciseIds)`.
    - `toBackupWorkoutSet()` und `toWorkoutSetEntity()` reichen `excludedFromExerciseHistory` durch. Keine eigene Prüfung im Mapper, das erledigt der Validator.
    - Der Kommentar am `SCHEMA_VERSION` sagt „currently 19 as well“.
  - `toImportData`, `readSnapshotBlock`, `deleteAllInOrder`, `insertAllInOrder` und die Konstruktorparameter bleiben unverändert. Es gibt keine neue Tabelle und kein neues DAO, also auch keine neuen Mocks im Fixture-Test.

- [ ] **Schritt 14: Tests laufen lassen, erwartet PASS, Golden-Fixtures unangetastet**
  ```sh
  ./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.BackupWorkoutSetRoundTripTest' --tests 'com.thrym.app.data.repository.PlanBackupMappersTest' --tests 'com.thrym.app.data.repository.BackupRepositoryImplTest' --tests 'com.thrym.app.data.repository.IronLogBackupFixtureImportTest' --tests 'com.thrym.app.data.repository.PlanTemplateRepositoryImplTest'
  git diff --exit-code data/src/test/resources/backup-fixtures shared/src/commonTest/kotlin/com/thrym/shared/backup/IronLogBackupFixtures.kt data/src/test/java/com/thrym/app/data/repository/IronLogBackupFixtureImportTest.kt
  ```
  Erwartet: alles grün. `IronLogBackupFixtureImportTest` ist ohne Änderung grün, weil die neuen Felder per NEVER fehlen und der Export nach dem Import gleich bleibt. `git diff` endet mit Exit 0.

- [ ] **Schritt 15: `BackupLifecycleRoundTripTest` auf Schema 19 mit den neuen Feldern**
  - `assertEquals(18, payload.schemaVersion)` (Z. 117) und `assertEquals(18, preview.schemaVersion)` (Z. 147) werden 19. `openRawConnection`: `Callback(18)` (Z. 327) wird `Callback(19)`.
  - Neue Konstante `SWAP_SET_ID = 7006L` (7004 und 7005 sind belegt).
  - `seedFullDomain()`:
    - `PLAN_EXERCISE_ID` bekommt `alternativeExerciseIdsJson = AlternativeExerciseIds.encode(listOf(CUSTOM_DEADLIFT_ID))`.
    - `TARGET_ID` bekommt `replacementExerciseId = CUSTOM_DEADLIFT_ID`, `replacementCountsForHistory = false` und `alternativeExerciseIdsJson = AlternativeExerciseIds.encode(listOf(CUSTOM_DEADLIFT_ID))`. Kniebeuge und Kreuzheben sind beide `LANGHANTEL`, die Art stimmt also.
    - Neuer freier Satz `WorkoutSetEntity(id = SWAP_SET_ID, sessionId = SESSION_ID, exerciseId = CUSTOM_DEADLIFT_ID, setNumber = 1, reps = 5, weightKg = 100.0, setType = "NORMAL", completedAt = 3400L, excludedFromExerciseHistory = true)` ohne Snapshot. Das passt zur Regel „Kennzeichen = !replacementCountsForHistory“.
  - Neuer Assertion-Block hinter dem Block „Schema 18“, Kommentar `// Schema 19: Ersatz am Platz, Kennzeichen am freien Satz, Alternativen in Plan und Snapshot.`:
    - `assertEquals(listOf(CUSTOM_DEADLIFT_ID), payload.planExercises.single { it.id == PLAN_EXERCISE_ID }.alternativeExerciseIds)`
    - `assertEquals(emptyList<Long>(), payload.planExercises.single { it.id == PERCENT_PLAN_EXERCISE_ID }.alternativeExerciseIds)`
    - `val swapped = payload.workoutPlanTargets.single()`, dann `assertEquals(CUSTOM_DEADLIFT_ID, swapped.replacementExerciseId)`, `assertEquals(false, swapped.replacementCountsForHistory)` und `assertEquals(listOf(CUSTOM_DEADLIFT_ID), swapped.alternativeExerciseIds)`
    - `assertTrue(payload.workoutSets.single { it.id == SWAP_SET_ID }.excludedFromExerciseHistory)`, `assertTrue(payload.workoutSets.filter { it.id != SWAP_SET_ID }.none { it.excludedFromExerciseHistory })`
    - `assertEquals(1, Regex("excludedFromExerciseHistory").findAll(exported.decodeToString()).count())`
  - Die privaten Testmapper am Dateiende erweitern, sonst schlägt `assertTwelveTableParity` an:
    - `WorkoutSetEntity.toBackup()` setzt `excludedFromExerciseHistory = excludedFromExerciseHistory`.
    - `PlanExerciseEntity.toBackup()` setzt `alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)`.
    - `WorkoutPlanTargetEntity.toBackup()` setzt `replacementExerciseId`, `replacementCountsForHistory` und `alternativeExerciseIds = AlternativeExerciseIds.decode(alternativeExerciseIdsJson)`.
    - Import `com.thrym.shared.plans.AlternativeExerciseIds` ergänzen.
  - Ausführen (Emulator): `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.backup.BackupLifecycleRoundTripTest`. Erwartet sind beide Tests grün (`exportMutateImport_...`, `importCreatesRealRecoveryFile...`). Vor der Anpassung scheitern sie an `expected:<18> but was:<19>` bzw. an der Tabellenparität. Ohne Emulator nur `./gradlew :app:compileDebugAndroidTestKotlin`, ausgeführt wird in der CI.

- [ ] **Schritt 16: Commit**
  ```sh
  git add data/src/main/java/com/thrym/app/data/repository/PlanBackupMappers.kt data/src/main/java/com/thrym/app/data/repository/BackupRepositoryImpl.kt data/src/test/java/com/thrym/app/data/repository/BackupWorkoutSetRoundTripTest.kt data/src/test/java/com/thrym/app/data/repository/PlanBackupMappersTest.kt data/src/test/java/com/thrym/app/data/repository/BackupRepositoryImplTest.kt app/src/androidTest/java/com/thrym/app/data/backup/BackupLifecycleRoundTripTest.kt
  git commit -m "$(cat <<'EOF'
  Backup: Ersatz, Kennzeichen und Alternativen zwischen Room und Schema 19 abbilden

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  EOF
  )"
  ```

**Nicht in dieser Aufgabe:**
- Felder in `BackupPayloadV1`, `CURRENT_BACKUP_SCHEMA_VERSION = 19`, `EXERCISE_SWAP_BACKUP_SCHEMA_VERSION`, Validatorregeln und `checkNoSchema19Data`, `countsForExerciseHistory()`, `TrainingMaxSchemaTest` (19 wird 20 als „neuer“): gehört zur Aufgabe zum Backup-Modell und Validator in `:shared`.
- `ExerciseSwapRules`, `SharedStateStore.replaceExercise/addSet/finishWorkout`, iOS-Brücke: gehört zu den Aufgaben zu den reinen Regeln und zum Store in `:shared`.
- `WorkoutRepositoryImpl`: Einfrieren von `alternativeExerciseIdsJson` in `startWorkout` (eine Zeile `alternativeExerciseIdsJson = planExercise.alternativeExerciseIdsJson`), `replaceExercise`, `finishWorkout(decisions)`, `restoreSet`, `hasCountedHistory`, Ableitung des Kennzeichens in `addSet` und Übernahme aus dem gespeicherten Satz in `updateSet/updateCompletedSet`. Gehört zur Android-Repository-Aufgabe (Ersetzen im Training und Beenden).
- Filter `excludedFromExerciseHistory = 0` in `WorkoutSetDao` (inkl. der Unterabfragen der vier `getMostRecentCompletedSets*`), `ExerciseDao.isExerciseReferenced` (LIKE-Scan auf beiden JSON-Spalten plus `replacementExerciseId`), `WorkoutSetDaoContextScopeTest`: gehört zur Android-Aufgabe zu Historienfiltern und DAO.
- Überspringen ersetzter Snapshots in `ProgressionRepositoryImpl` und `ProgressionDao`, `applyPerformedSetTargets`: gehört zur Android-Progressionsaufgabe.
- Normalisierung der Alternativen in `TrainingPlanRepositoryImpl.savePlan` (ohne sich selbst, ohne Duplikate, Art), Plan-Editor, Übungsauswahl: gehört zur Android-Plan-Editor-Aufgabe. `PlanTemplateRepositoryImpl` braucht kein Remapping, weil Vorlagen mit leeren Listen starten. Der vorhandene `PlanTemplateRepositoryImplTest` läuft in Schritt 14 nur als Absicherung mit.
- UI auf Android und iOS, Texte in acht Sprachen: gehört zu den UI-Aufgaben beider Plattformen.
- `docs/architektur.md` (Schema 19, Migration, Spalten), `docs/features/uebung-ersetzen.md`, `CHANGELOG.md`: gehört zur Doku-Aufgabe.


---

### Aufgabe 5: Android Repository: Tauschen, Kennzeichen, Beenden, Progression überspringen

**Dateien:**
- Modify:
  - `core/model/src/main/java/com/thrym/app/domain/repository/WorkoutRepository.kt`
  - `data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt`
  - `data/src/main/java/com/thrym/app/data/repository/TrainingPlanRepositoryImpl.kt`
  - `data/src/main/java/com/thrym/app/data/repository/ProgressionRepositoryImpl.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/dao/ProgressionDao.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/dao/TrainingPlanDao.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/dao/WorkoutSetDao.kt`
  - `core/database/src/main/java/com/thrym/app/data/local/dao/ExerciseDao.kt`
  - `app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt` (neue Interface-Methoden, neue `finishWorkout`-Signatur)
  - `app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt` (nur die Override-Signatur `finishWorkout` im `gatedWorkoutRepo`, ca. Zeile 2547)
  - `data/src/main/java/com/thrym/app/data/repository/TrainingMaxRepositoryImpl.kt`: **keine Codeänderung geplant**. Die Nutzdaten laufen über `WorkoutPlanTargetEntity.toBackup()` und `WorkoutSetEntity.toBackupWorkoutSet()`. Schritt 26 prüft das.
- Create:
  - `app/src/androidTest/java/com/thrym/app/data/local/ExerciseSwapRepositoryTest.kt`
- Test (bestehende Dateien erweitern):
  - `app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt` (deutsche Testnamen, wie die neueren Tests dort)
  - `app/src/test/java/com/thrym/app/data/repository/TrainingPlanRepositoryImplTest.kt` (englische Testnamen, `FakeTrainingPlanDao` erweitern)
  - `data/src/test/java/com/thrym/app/data/repository/ProgressionRepositoryImplTest.kt` (englische Testnamen)
  - `app/src/androidTest/java/com/thrym/app/data/local/IndividualSetTargetsTest.kt`
  - `app/src/androidTest/java/com/thrym/app/data/local/TrainingProgramRepositoryTest.kt`

**Schnittstellen:**
- Consumes (aus anderen Aufgaben, Namen laut Vertrag):
  - Aus `com.thrym.shared.workout` (Aufgabe zu den gemeinsamen Regeln): `ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }`, `ReplacementDecisionInput(targetId: Long, decision: ReplacementDecision)` und `ExerciseSwapRules` mit:
    - `historyExclusionForNewFreeSet(existingFreeSetFlags: List<Boolean>, activeReplacementCountsForHistory: Boolean?, restoredFlag: Boolean?): Boolean`
    - `countsForHistoryOnSwap(existingFreeSetFlags: List<Boolean>, answer: Boolean): Boolean`
    - `alternativesAfterRemember(current: List<Long>, replacement: Long): List<Long>`
    - `alternativesAfterReplace(current: List<Long>, original: Long, replacement: Long): List<Long>`
    - `isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget): Boolean`
  - Aus der Aufgabe Room 19 / Datenmodell Android:
    - Entities: `WorkoutSetEntity.excludedFromExerciseHistory: Boolean = false`, `WorkoutPlanTargetEntity.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIdsJson: String = "[]"`, `PlanExerciseEntity.alternativeExerciseIdsJson: String = "[]"`.
    - Domain: `WorkoutSet.excludedFromExerciseHistory`, `PlanExercise.alternativeExerciseIds: List<Long>`.
    - Mapping `fromDomain`/`toDomain` für diese Felder.
    - Ein JSON-Codec für die Alternativen-Spalten: tolerantes `decode(json): List<Long>` (bei kaputtem JSON `emptyList()`) und kompaktes `encode(ids): String` (`[9,8]`, ohne Leerzeichen). Hier geschrieben als `AlternativeExerciseIds.decode/encode`. Heißt er in der Datenmodell-Aufgabe anders, gilt deren Name.
  - Aus der Backup-Mapping-Aufgabe:
    - `WorkoutPlanTargetEntity.toBackup()` (`PlanBackupMappers.kt`) trägt `replacementExerciseId`, `replacementCountsForHistory` und `alternativeExerciseIds`.
    - `WorkoutSetEntity.toBackupWorkoutSet()` trägt `excludedFromExerciseHistory`.
  - Aus der Aufgabe zu den Historien-Filtern: `WorkoutSetDao.getSetsForExerciseList` filtert `excludedFromExerciseHistory = 0`. Der Rekord-Neuaufbau hier filtert zusätzlich in Kotlin und hängt deshalb nicht davon ab.
  - Aus der `:shared`-Aufgabe zu Trainingsmaximum und Progression: `TrainingPrograms` überspringt ersetzte Ziele, und `firstTrainingMaxKg` ignoriert gekennzeichnete Sätze. Gebraucht wird das nur für Schritt 26.
- Produces (spätere Aufgaben verlassen sich darauf):
  - In `WorkoutRepository`:
    - `suspend fun replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`
    - `suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`
    - `suspend fun restoreSet(set: WorkoutSet, intention: SetIntention = SetIntention.UNKNOWN): Long`
    - `suspend fun hasCountedHistory(exerciseId: Long): Boolean`
    - `addSet` und `restoreSet` setzen das Kennzeichen selbst. `updateSet` und `updateCompletedSet` übernehmen es aus dem gespeicherten Satz.
  - DAO:
    - `ProgressionDao.updateTarget(target: WorkoutPlanTargetEntity)` (`@Update`)
    - `TrainingPlanDao.getExistingExerciseIds(ids: List<Long>): List<Long>`
    - `WorkoutSetDao.hasCountedCompletedSets(exerciseId: Long): Boolean`
    - `ExerciseDao.isExerciseReferenced` erweitert (Alternativen in beiden JSON-Spalten und `replacementExerciseId`)
    - In `ProgressionDao`: `hasNewerCompletedWork`, `getPreviousTargets`, `getCompletedSessionIdsWithMissingOutcomes` und `getCompletedSessionIdsWithMissingOutcomesBefore` lassen ersetzte Ziele weg (`t.replacementExerciseId IS NULL`).
    - `TrainingPlanDao.applyPerformedSetTargets` überspringt ersetzte Plätze.
  - In `FakeWorkoutRepository`:
    - `replaceExerciseCalls: MutableList<ReplaceCall>`
    - `lastFinishDecisions: List<ReplacementDecisionInput>`
    - `restoreSetCallCount`
    - `countedHistoryExerciseIds: MutableSet<Long>`

Gradle-Umgebung für alle Befehle:
`export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home; export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`
Instrumentation-Tests brauchen einen laufenden Emulator oder ein Gerät, sonst laufen sie nur in der CI (`android-emulator-runner`).

---

#### A. Tausch und Kennzeichen am Satz

- [ ] **Schritt 1: Fehlende Tests in `WorkoutRepositoryImplTest` schreiben.**
  - Den Helfer `targetEntity(sessionId, exerciseId, id = 41L, orderIndex = 0, replacementExerciseId: Long? = null, replacementCountsForHistory: Boolean? = null)` um die Parameter ergänzen.
  - `freeSet(exerciseId, excluded)` ist ein `WorkoutSetEntity` mit `sessionId = 2L` und `planTargetSnapshotId = null`.
  - Stubs in jedem Test:
    - `progressionDao.getTargetById(41L)` und `progressionDao.getTargetsForSession(2L)`
    - `trainingPlanDao.getExistingExerciseIds(listOf(8L)) returns listOf(8L)`
    - `trainingPlanDao.getCardioExerciseIds() returns emptyList()`
    - `setDao.getSetsForSessionList(2L)`

  Tests:
  - `replaceExercise speichert Ersatz und Antwort am Snapshot`: `replaceExercise(2L, 41L, 8L, countsForHistory = false)` → `coVerify { progressionDao.updateTarget(match { it.id == 41L && it.exerciseId == 7L && it.replacementExerciseId == 8L && it.replacementCountsForHistory == false }) }`. Ein zweiter Aufruf mit `countsForHistory = null` speichert `true`.
  - `replaceExercise zurueck zu A leert beide Ersatzfelder`: Das Ziel hat `(8L, false)`. `replaceExercise(2L, 41L, null, null)` → `updateTarget(match { it.replacementExerciseId == null && it.replacementCountsForHistory == null })`.
  - `replaceExercise nimmt bei freien Saetzen von B deren Gegenteil`: Es gibt Sätze `[freeSet(8L, excluded = true)]`. Die Antwort `countsForHistory = true` speichert `replacementCountsForHistory == false`.
  - `replaceExercise lehnt gleiche Uebung, andere Art, unbekannte Uebung und doppelten Ersatz ab`. Jeder dieser Fälle wirft `IllegalArgumentException`, und `coVerify(exactly = 0) { progressionDao.updateTarget(any()) }`:
    - `replacementExerciseId = 7L`
    - `getCardioExerciseIds() returns listOf(8L)`
    - `getExistingExerciseIds(listOf(8L)) returns emptyList()`
    - `getTargetsForSession(2L)` enthält zusätzlich `targetEntity(2L, 9L, id = 42L, orderIndex = 1, replacementExerciseId = 8L, replacementCountsForHistory = true)`
  - `replaceExercise lehnt beendete Session und fremden Platz ab`: `getSessionById(2L) returns completedSession(2L)` oder ein Ziel mit `sessionId = 3L` wirft `IllegalStateException` ohne `updateTarget`.
  - `addSet kennzeichnet freien Satz des Ersatzes bei Nein`: Das Ziel ist `(7L, repl 8L, counts false)`. `addSet(WorkoutSet(sessionId = 2L, exerciseId = 8L, setNumber = 1, reps = 8, weightKg = 60.0, setType = SetType.NORMAL))` → `coVerify { setDao.insert(match { it.excludedFromExerciseHistory }) }`.
  - `addSet uebernimmt das Kennzeichen vorhandener freier Saetze`: kein aktiver Ersatz, Sätze `[freeSet(8L, true)]` → das Insert hat `excludedFromExerciseHistory == true`.
  - `addSet ignoriert das Kennzeichen des Aufrufers`: Übung 9 ohne Ersatz und ohne freie Sätze, `WorkoutSet(..., excludedFromExerciseHistory = true)` → Insert mit `false`. Ein Satz mit `planTargetSnapshotId = 41L`, Übung 7 und Kennzeichen `true` wird ebenfalls mit `false` eingefügt.
  - `restoreSet gibt das urspruengliche Kennzeichen mit`: Ohne freie Sätze ergibt `restoreSet(set(exerciseId = 9L, excludedFromExerciseHistory = true))` ein Insert mit `true`. Mit `[freeSet(9L, false)]` ergibt derselbe Aufruf `false` (Regel 1 hat Vorrang).
  - `updateSet und updateCompletedSet behalten das gespeicherte Kennzeichen`:
    - Gespeichert ist `storedSet().copy(planTargetSnapshotId = null, excludedFromExerciseHistory = true)`, das Update kommt mit Domain-Kennzeichen `false` → `coVerify { setDao.update(match { it.excludedFromExerciseHistory }) }`.
    - Dasselbe gilt für `updateCompletedSet`, mit `getSessionById returns completedSession(2L)`.
  - `Rekorde ignorieren Saetze, die nicht zum Verlauf zaehlen`: `getSetsForExerciseList(1L)` liefert 200 kg (`excludedFromExerciseHistory = true`) und 100 kg. Nach `addSet` gilt `personalRecordDao.insert(match { it.type == MAX_WEIGHT.name && it.value == 100.0 })`, und kein Insert hat den Wert 200.0.

- [ ] **Schritt 2: Tests laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest'`
  Erwartet: FAIL (Kompilierfehler `Unresolved reference 'replaceExercise'`, `'restoreSet'`, `'updateTarget'`, `'getExistingExerciseIds'`).

- [ ] **Schritt 3: Implementieren.**
  - **`WorkoutRepository`**: `replaceExercise(...)` und `restoreSet(...)` mit den Signaturen aus dem Vertrag hinzufügen. Die KDoc beschreibt:
    - `null` heißt „zurück zu A“.
    - `countsForHistory == null` heißt „zählt“.
    - `restoreSet` ist der Rückgängig-Weg und gibt das ursprüngliche Kennzeichen mit.
  - **`ProgressionDao`**: `@Update suspend fun updateTarget(target: WorkoutPlanTargetEntity)`.
  - **`TrainingPlanDao`**: `@Query("SELECT id FROM exercises WHERE id IN (:ids)") suspend fun getExistingExerciseIds(ids: List<Long>): List<Long>`. In `FakeTrainingPlanDao` dazu `val existingExerciseIds = mutableSetOf<Long>()` und `override ... = ids.filter { it in existingExerciseIds }`.
  - **`WorkoutRepositoryImpl.replaceExercise`** in einer Transaktion, in dieser Reihenfolge:
    1. `requireActiveSession(sessionId)` (sonst `IllegalStateException`).
    2. `target = progressionDao.getTargetById(targetId)`. `check(target != null && target.sessionId == sessionId)`.
    3. Ist `replacementExerciseId == null`: `updateTarget(target.copy(replacementExerciseId = null, replacementCountsForHistory = null))`. Fertig.
    4. Sonst gilt mit `x = replacementExerciseId`:
       - `require(x != target.exerciseId)`
       - `require(trainingPlanDao.getExistingExerciseIds(listOf(x)).isNotEmpty())`
       - Mit `cardio = trainingPlanDao.getCardioExerciseIds().toSet()`: `require((x in cardio) == (target.exerciseId in cardio))`
       - `require(progressionDao.getTargetsForSession(sessionId).none { it.id != targetId && it.replacementExerciseId == x })`
    5. `freeFlags = setDao.getSetsForSessionList(sessionId).filter { it.exerciseId == x && it.planTargetSnapshotId == null }.map { it.excludedFromExerciseHistory }`
    6. `updateTarget(target.copy(replacementExerciseId = x, replacementCountsForHistory = ExerciseSwapRules.countsForHistoryOnSwap(freeFlags, countsForHistory ?: true)))`
    7. Sätze werden nicht angefasst. B's freie Sätze bleiben beim Weitertauschen freie Sätze.
  - **`addSet` und `restoreSet`** laufen über ein privates `insertSet(set, intention, restoredFlag: Boolean?)`. `addSet` ruft es mit `restoredFlag = null` auf, `restoreSet` mit `set.excludedFromExerciseHistory`. Die heutigen Prüfungen bleiben unverändert vorn. Danach gilt:
    - Mit Snapshot ist das Kennzeichen `false`.
    - Sonst `ExerciseSwapRules.historyExclusionForNewFreeSet(` mit diesen Argumenten:
      - die Kennzeichen der freien Sätze derselben Übung in der Session aus `setDao.getSetsForSessionList`,
      - `progressionDao.getTargetsForSession(sessionId).firstOrNull { it.replacementExerciseId == set.exerciseId }?.replacementCountsForHistory`,
      - `restoredFlag)`.
    - Eingefügt wird `WorkoutSetEntity.fromDomain(set).copy(excludedFromExerciseHistory = flag)`.
  - **`updateSet` und `updateCompletedSet`**: `updated = WorkoutSetEntity.fromDomain(reconciled).copy(excludedFromExerciseHistory = stored.excludedFromExerciseHistory)`.
  - **`recalculatePersonalRecords`**: im Filter `!set.excludedFromExerciseHistory &&` ergänzen. Das ist die Absicherung zum DAO-Filter.
  - **`FakeWorkoutRepository`**:
    - `replaceExercise` hängt ein `ReplaceCall(sessionId, targetId, replacementExerciseId, countsForHistory)` an `replaceExerciseCalls` an.
    - `restoreSet` zählt `restoreSetCallCount` hoch und speichert wie `addSet`, mit dem mitgegebenen Kennzeichen.

- [ ] **Schritt 4: Tests laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest' --tests 'com.thrym.app.data.repository.TrainingPlanRepositoryImplTest'`
  Erwartet: PASS. Die bestehenden Tests bleiben grün, weil die entspannten Mocks leere Listen liefern.

- [ ] **Schritt 5: Commit.**
  `git add core/model/src/main/java/com/thrym/app/domain/repository/WorkoutRepository.kt data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt core/database/src/main/java/com/thrym/app/data/local/dao/ProgressionDao.kt core/database/src/main/java/com/thrym/app/data/local/dao/TrainingPlanDao.kt app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt app/src/test/java/com/thrym/app/data/repository/TrainingPlanRepositoryImplTest.kt app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt`
  ```
  Android: Übung im Training ersetzen und Kennzeichen am Satz

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

#### B. Beenden mit Entscheidungen, Start friert Alternativen ein

- [ ] **Schritt 6: Fehlende Tests schreiben.**

  In `WorkoutRepositoryImplTest`:
  - `startWorkout friert die Alternativen in den Snapshot ein`: Aufbau wie im Test `planned workout snapshots ...`, die Planzeilen haben `alternativeExerciseIdsJson = "[8,9]"` und `"[]"` → `assertEquals(listOf("[8,9]", "[]"), insertedTargets.captured.map { it.alternativeExerciseIdsJson })`. Archivierte Übungen werden nicht gefiltert.
  - Gemeinsamer Aufbau für die folgenden Tests:
    - `getSessionById(2L)` liefert `activeSession(2L)`.
    - `getTargetsForSession(2L)` liefert `[targetEntity(2L, 7L, replacementExerciseId = 8L, replacementCountsForHistory = true)]`.
    - `trainingPlanDao.getPlanExerciseAt(3L, 7L, 0)` liefert `row = PlanExerciseEntity(id = 11L, planId = 3L, exerciseId = 7L, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 100.0, setTargetsJson = PlannedSets.encode(List(2) { PlannedSet(reps = 8, weightKg = 100.0) }), progression = ProgressionConfigColumns.fromDomain(linear), restSeconds = 120, supersetGroupId = 1, alternativeExerciseIdsJson = "[9]")`.
  - `finishWorkout merkt B als Alternative in derselben Transaktion`: Mit `TrackingTransactionRunner` wird `finishWorkout(2L, listOf(ReplacementDecisionInput(41L, REMEMBER_AS_ALTERNATIVE)))` aufgerufen. Erwartet:
    - `runner.invocations == 1`
    - `coVerify { trainingPlanDao.updateExercise(match { it.id == 11L && it.exerciseId == 7L && AlternativeExerciseIds.decode(it.alternativeExerciseIdsJson) == listOf(9L, 8L) }) }`
    - `sessionDao.update(match { it.endTime != null })` genau einmal
  - `finishWorkout ersetzt A durch B im Plan ohne Gewichte` (`REPLACE_IN_PLAN`): `updateExercise(match { ... })` mit
    - `exerciseId == 8L`
    - `targetWeightKg == 0.0`
    - `PlannedSets.decode(setTargetsJson) == List(2) { PlannedSet(reps = 8, weightKg = 0.0) }`
    - `targetSets == 2 && targetReps == 8`
    - `progression == row.progression`, `restSeconds == 120`, `supersetGroupId == 1`
    - `AlternativeExerciseIds.decode(alternativeExerciseIdsJson) == listOf(7L, 9L)`
  - `finishWorkout ueberspringt Planentscheidungen still`. Jeder Fall ist ein eigener Unterlauf mit `clearMocks`. Erwartet wird jeweils `coVerify(exactly = 0) { trainingPlanDao.updateExercise(any()) }` und genau ein `sessionDao.update`:
    - `getPlanExerciseAt` liefert `null` (Plan geändert oder gelöscht).
    - `REMEMBER_AS_ALTERNATIVE`, aber `row.alternativeExerciseIdsJson = "[8]"`.
    - `REPLACE_IN_PLAN` bei einem Ziel mit `progression.scheme = "TM_AMRAP"`.
    - `REPLACE_IN_PLAN` bei einer Planzeile mit `PlannedSet(reps = 5, percent = 70.0)`.
    - Ziel ohne `replacementExerciseId`.
    - Unbekannte `targetId = 99L`.
    - `KEEP_PLAN`.
    - Zwei Entscheidungen für dieselbe `targetId`: Nur die erste wirkt (genau ein `updateExercise`).
  - `finishWorkout wendet Entscheidungen bei schon beendeter Session nicht an`: `getSessionById` liefert `completedSession(2L)` → `coVerify(exactly = 0) { trainingPlanDao.getPlanExerciseAt(any(), any(), any()) }`.

  Neu: `ExerciseSwapRepositoryTest` (androidTest, in-memory Room, Aufbau wie `TrainingProgramRepositoryTest` mit `WorkoutRepositoryImpl`, `TrainingPlanRepositoryImpl`, `ProgressionRepositoryImpl(engine = ProgressionEngine(), nowEpochMillis = { next++ })`, Übungen `bench` und `dumbbell`):
  - `rememberedAlternativeAppearsInTheNextSnapshot`: Plan `[bench]` → Start → `replaceExercise(s, t, dumbbell, true)` → `finishWorkout(s, listOf(ReplacementDecisionInput(t, REMEMBER_AS_ALTERNATIVE)))`. Erwartet:
    - `plans.getPlanById(p)!!.exercises.single().alternativeExerciseIds == listOf(dumbbell)`
    - Die Hauptübung ist weiter `bench`.
    - Der nächste Start hat im Snapshot `alternativeExerciseIdsJson`, das zu `[dumbbell]` dekodiert.
  - `replaceInPlanMovesTheSlotToTheReplacement`: Die Planzeile hat Gewichte und die Alternative `curl`. Nach `REPLACE_IN_PLAN` gilt `exerciseId == dumbbell`, alle Gewichte sind 0.0, die Alternativen sind `[bench, curl]` und die Progressionsregel ist unverändert.
  - `aPlanChangedDuringTheWorkoutSkipsTheDecisionAndStillFinishes`: Nach dem Start speichert `plans.savePlan` an Index 0 `curl`. Danach Beenden mit `REPLACE_IN_PLAN` → Die Planzeile bleibt `curl`, und `getSessionById(s)!!.endTime != null`.
  - `noAnswerKeepsFreeSetsOutOfTheRecordsOfTheReplacement`: `replaceExercise(s, t, dumbbell, false)`, dann `addSet` von Kurzhantel ohne Snapshot. Erwartet:
    - Der gespeicherte Satz hat `excludedFromExerciseHistory == true`.
    - Nach `replaceExercise(s, t, null, null)` und einem zweiten freien Satz hat auch dieser das Kennzeichen `true`.
    - Nach dem Beenden ist `personalRecordDao().getRecordsForExercisesList(listOf(dumbbell))` leer.

- [ ] **Schritt 7: Tests laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest'` → FAIL (Kompilierfehler: `finishWorkout` nimmt keine `decisions`, `alternativeExerciseIdsJson` wird beim Start nicht kopiert).
  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.ExerciseSwapRepositoryTest` → FAIL (Kompilierfehler).

- [ ] **Schritt 8: Implementieren.**
  - **`WorkoutRepository`**: `suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`.
  - **`WorkoutRepositoryImpl`**:
    - Der Override hat keinen Defaultwert.
    - In derselben `runInTransaction` wie heute, nach der Idempotenz-Rückkehr und nach `sessionDao.update(...)`: `applyReplacementDecisions(sessionId, decisions)`. Danach wie bisher der Rekord-Neuaufbau.
    - Die Methode wirft nie. Sie arbeitet nur mit Vorabprüfungen und überspringt still:

    ```kotlin
    private suspend fun applyReplacementDecisions(sessionId: Long, decisions: List<ReplacementDecisionInput>) {
        if (decisions.isEmpty()) return
        val targets = progressionDao.getTargetsForSession(sessionId).associateBy { it.id }
        decisions.distinctBy { it.targetId }.forEach { input ->
            val target = targets[input.targetId] ?: return@forEach
            val replacement = target.replacementExerciseId ?: return@forEach
            // (planId, orderIndex) with exerciseId == A, otherwise the plan changed: skip.
            val row = trainingPlanDao.getPlanExerciseAt(target.planId, target.exerciseId, target.orderIndex) ?: return@forEach
            val alternatives = AlternativeExerciseIds.decode(row.alternativeExerciseIdsJson)
            val updated = when (input.decision) {
                ReplacementDecision.KEEP_PLAN -> null
                ReplacementDecision.REMEMBER_AS_ALTERNATIVE ->
                    ExerciseSwapRules.alternativesAfterRemember(alternatives, replacement)
                        .takeIf { it != alternatives }
                        ?.let { row.copy(alternativeExerciseIdsJson = AlternativeExerciseIds.encode(it)) }
                ReplacementDecision.REPLACE_IN_PLAN ->
                    if (ExerciseSwapRules.isTrainingMaxOrPercentSlot(target.toBackup()) || row.isTrainingMaxOrPercent()) null
                    else row.copy(
                        exerciseId = replacement,
                        targetWeightKg = 0.0,
                        setTargetsJson = PlannedSets.encode(PlannedSets.decode(row.setTargetsJson).map { it.copy(weightKg = 0.0) }),
                        alternativeExerciseIdsJson = AlternativeExerciseIds.encode(
                            ExerciseSwapRules.alternativesAfterReplace(alternatives, target.exerciseId, replacement)
                        )
                    )
            }
            updated?.let { trainingPlanDao.updateExercise(it) }
        }
    }
    ```

    - `PlanExerciseEntity.isTrainingMaxOrPercent()` ist privat: `progression.scheme in setOf("TM_CYCLE", "TM_AMRAP") || PlannedSets.decode(setTargetsJson).any { it.percent != null }`. Es prüft den Plan beim Beenden, nicht nur den Snapshot.
    - Das Ganze bleibt in `trainingMaxRepository.advancingWeeksIfPresent { ... }`.
  - **`startWorkout`**: In `WorkoutPlanTargetEntity(...)` `alternativeExerciseIdsJson = planExercise.alternativeExerciseIdsJson` ergänzen. `TrainingMaxRepositoryImpl.startPlan` liefert `row.copy(...)` und behält die Spalte damit von selbst.
  - **`FakeWorkoutRepository`**: `override suspend fun finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput>)` setzt `lastFinishDecisions = decisions` und sonst wie heute.
  - **`ActiveWorkoutViewModelTest`**: Der `gatedWorkoutRepo`-Override bekommt dieselbe Signatur und ruft `workoutRepo.finishWorkout(sessionId, decisions)` auf.

- [ ] **Schritt 9: Tests laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest' --tests 'com.thrym.app.presentation.workout.ActiveWorkoutViewModelTest'` → PASS.
  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.ExerciseSwapRepositoryTest` → PASS.

- [ ] **Schritt 10: Commit.**
  `git add core/model/src/main/java/com/thrym/app/domain/repository/WorkoutRepository.kt data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt app/src/androidTest/java/com/thrym/app/data/local/ExerciseSwapRepositoryTest.kt`
  ```
  Android: Ersatz beim Beenden als Alternative merken oder im Plan übernehmen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

#### C. Alternativen beim Speichern eines Plans bereinigen

- [ ] **Schritt 11: Fehlenden Test schreiben** (`TrainingPlanRepositoryImplTest`).
  `savePlan keeps alternatives in order and drops the own exercise, duplicates, other kinds and unknown ids`:
  - Aufbau: `dao.cardioExerciseIds += 300L` und `dao.existingExerciseIds += setOf(100L, 101L, 102L, 300L, 301L)`.
  - Kraftzeile `exerciseId = 100L` mit `alternativeExerciseIds = listOf(101L, 100L, 101L, 300L, 999L, 102L)`.
  - Cardiozeile `exerciseId = 300L` mit `listOf(101L, 301L, 300L)`.
  - Erwartet nach `getPlanById`: `listOf(101L, 102L)` und `listOf(301L)`.
  - Ein Plan ohne Alternativen bleibt bei `emptyList()`.

- [ ] **Schritt 12: Test laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.TrainingPlanRepositoryImplTest'` → FAIL (`expected [101, 102] but was [101, 100, 101, 300, 999, 102]`).

- [ ] **Schritt 13: Implementieren** (`TrainingPlanRepositoryImpl.savePlan`).
  - Vor dem `requested`-Mapping: `existing = trainingPlanDao.getExistingExerciseIds(plan.exercises.flatMap { it.alternativeExerciseIds }.distinct()).toSet()`. Bei leerer Liste ohne Abfrage.
  - Im Mapping `alternativeExerciseIds = alternatives.distinct().filter { it != exercise.exerciseId && it in existing && (it in cardioIds) == isCardio }` setzen. Die Reihenfolge bleibt die des Hinzufügens. Es gibt keine Obergrenze.
  - `asCardio()` lässt die Alternativen unverändert.

- [ ] **Schritt 14: Test laufen lassen.** Gleicher Befehl → PASS.

- [ ] **Schritt 15: Commit.**
  `git add data/src/main/java/com/thrym/app/data/repository/TrainingPlanRepositoryImpl.kt app/src/test/java/com/thrym/app/data/repository/TrainingPlanRepositoryImplTest.kt`
  ```
  Android: Alternativen beim Speichern eines Plans bereinigen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

#### D. Progression und „Planänderungen übernehmen“ überspringen ersetzte Plätze

- [ ] **Schritt 16: Fehlende Tests schreiben.**

  `ProgressionRepositoryImplTest` (data):
  - `replaced snapshot is skipped by generation and stores no outcome`:
    - `targetsBySession[9] = listOf(target(id = 41).copy(replacementExerciseId = 8, replacementCountsForHistory = true), target(id = 42, orderIndex = 1))`
    - `setsBySession[9] = listOf(set(id = 1, snapshotId = 41), set(id = 2, snapshotId = 42))`
    - Erwartet nach `generateOutcomesForSession(9)`:
      - `listOf(42L) == suggestions.map { it.sourceTargetSnapshotId }`
      - `contexts.size == 1`
      - `previousTargetBounds.size == 1` (kein `getPreviousTargets` für 41)
      - `insertedCount == 1`
  - Den Mock von `hasNewerCompletedWork` um `target.replacementExerciseId == null` erweitern, damit er die SQL treu nachbildet.

  `ExerciseSwapRepositoryTest` (androidTest), Plan linear 3×8 @ 100 kg wie in `ProgressionCoachLifecycleTest.linearPlan`:
  - `replacedSlotIsSkippedAndTheChainOfAContinues`:
    1. Session 1: 3 Sätze 8 @ 100 → Beenden → `generateOutcomesForSession(s1)` → eine Zeile `PENDING`.
    2. Session 2: ein Satz von A 8 @ 100, dann `replaceExercise(s2, t2, dumbbell, true)`, zwei freie Sätze → Beenden → `generateOutcomesForSession(s2).insertedCount == 0`.
    3. `database.progressionDao().getCompletedSessionIdsWithMissingOutcomes().isEmpty()`.
    4. Die Zeile aus s1 ist weiter `PENDING` (`hasNewerCompletedWork` ignoriert den ersetzten Platz).
    5. Session 3: 3 Sätze 8 @ 100 → Beenden → `generateOutcomesForSession(s3)` wirft nicht (vorher `check(rows.size == 1)`).
    6. `progressionDao().getPreviousTargets(planId, bench, 0, s3End, s3).map { it.sessionId } == listOf(s1)`.
    7. Zwischen den Sessions `delay(2)`.

  `IndividualSetTargetsTest` (androidTest):
  - `explicitApplySkipsAReplacedSlot`: Aufbau wie in `explicitApplyKeepsOpenSlotsAndRejectsStalePlanAtomically`, zusätzlich eine zweite Übung `dumbbell` und ein Snapshot mit `replacementExerciseId = dumbbell, replacementCountsForHistory = true`. Ein Satz von A mit Snapshot hat 7 Wdh. @ 62,5. Erwartet:
    - `applyPerformedSetTargets(session)` wirft nicht.
    - `getExercisesForPlan(planId).single().setTargetsJson == json`.
    - Auch nach `updateExercise(original.copy(targetWeightKg = 70.0))` wirft der Aufruf kein `PLAN_CHANGED`, weil der Platz vorher übersprungen wird.

- [ ] **Schritt 17: Tests laufen lassen.**
  `./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.ProgressionRepositoryImplTest'` → FAIL (`expected [42] but was [41, 42]`).
  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.ExerciseSwapRepositoryTest` → FAIL. Fehlende Ergebnisse liefern `[s2]`, und s3 scheitert mit `Expected one progression outcome for target ...`.
  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.IndividualSetTargetsTest` → FAIL (`setTargetsJson` geändert oder `PlanApplyException`).

- [ ] **Schritt 18: Implementieren.**
  - **`ProgressionRepositoryImpl.generateSingleSession`**: In `targets.forEach` als erste Zeile `if (target.replacementExerciseId != null) return@forEach`. Kein Mapper-Aufruf, kein Engine-Aufruf, keine Zeile. Die Querverweis-Prüfungen für Sätze bleiben, denn A's Sätze von vorher hängen korrekt am Snapshot von A.
  - **`ProgressionDao`**: `AND t.replacementExerciseId IS NULL` in diese vier Abfragen:
    - `hasNewerCompletedWork` (WHERE nach `t.orderIndex = :orderIndex`)
    - `getPreviousTargets`
    - `getCompletedSessionIdsWithMissingOutcomes`
    - `getCompletedSessionIdsWithMissingOutcomesBefore`
  - **`TrainingPlanDao.applyPerformedSetTargets`**: In `targets.mapNotNull` als erste Zeile `if (target.replacementExerciseId != null) return@mapNotNull null`. Das kommt vor `getPlanExerciseAt`, damit ein ersetzter Platz nie `PLAN_EXERCISE_MISSING` oder `PLAN_CHANGED` auslöst. Die `NO_PLAN`-Prüfung auf die ungefilterte Liste bleibt.

- [ ] **Schritt 19: Tests laufen lassen.** Die drei Befehle aus Schritt 17 → PASS.

- [ ] **Schritt 20: Commit.**
  `git add data/src/main/java/com/thrym/app/data/repository/ProgressionRepositoryImpl.kt core/database/src/main/java/com/thrym/app/data/local/dao/ProgressionDao.kt core/database/src/main/java/com/thrym/app/data/local/dao/TrainingPlanDao.kt data/src/test/java/com/thrym/app/data/repository/ProgressionRepositoryImplTest.kt app/src/androidTest/java/com/thrym/app/data/local/ExerciseSwapRepositoryTest.kt app/src/androidTest/java/com/thrym/app/data/local/IndividualSetTargetsTest.kt`
  ```
  Android: Progression und Planübernahme überspringen ersetzte Plätze

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

#### E. „Schon trainiert?“ und Löschschutz über Alternativen und Ersatz

- [ ] **Schritt 21: Fehlende Tests schreiben.**

  `WorkoutRepositoryImplTest`:
  - `hasCountedHistory fragt gezaehlte Saetze abgeschlossener Trainings`: `coEvery { setDao.hasCountedCompletedSets(8L) } returns true` → `assertTrue(repository.hasCountedHistory(8L))`. Mit `false` → `assertFalse`.

  `ExerciseSwapRepositoryTest` (androidTest):
  - `countedHistoryNeedsACountedSetOfAFinishedWorkout`:
    - Eine beendete Session hat nur einen Satz von Kurzhantel mit `excludedFromExerciseHistory = true` (direkt über `workoutSetDao().insert`) → `workouts.hasCountedHistory(dumbbell) == false`.
    - Ein gezählter Satz in der laufenden Session ändert daran nichts (`false`).
    - Ein gezählter Satz in einer beendeten Session → `true`.
  - `alternativesAndReplacementsKeepAnExerciseReferenced`:
    - Übungen mit festen IDs 5, 7, 17, 70 und 71 (`ExerciseEntity(id = ..., isCustom = true)`).
    - Planzeile A = 5 mit `alternativeExerciseIdsJson = "[17]"`.
    - Snapshot einer Session mit `alternativeExerciseIdsJson = "[70]"`, `replacementExerciseId = 71`, `replacementCountsForHistory = true`.
    - Erwartet: `isExerciseReferenced` ist für 17, 70 und 71 `true` und für 7 `false` (keine Teilstring-Treffer bei 17 und 70).
    - Danach archiviert `ExerciseRepositoryImpl(database.exerciseDao()).deleteCustomExercise(17)` die Übung (`isArchived == true`), und `deleteCustomExercise(7)` löscht sie (`getExerciseById(7) == null`).

- [ ] **Schritt 22: Tests laufen lassen.**
  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest'` → FAIL (Kompilierfehler `hasCountedHistory`, `hasCountedCompletedSets`).
  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.ExerciseSwapRepositoryTest` → FAIL (Kompilierfehler; nach dem DAO-Teil ist `isExerciseReferenced(17)` `false`).

- [ ] **Schritt 23: Implementieren.**
  - **`WorkoutSetDao`**:
    ```kotlin
    @Query("""SELECT EXISTS(SELECT 1 FROM workout_sets ws JOIN workout_sessions s ON s.id = ws.sessionId
      WHERE ws.exerciseId = :exerciseId AND ws.excludedFromExerciseHistory = 0 AND s.endTime IS NOT NULL)""")
    suspend fun hasCountedCompletedSets(exerciseId: Long): Boolean
    ```
    Regel: jede Satzart, nur beendete Trainings, nur gezählte Sätze. Damit hat „Ja, Werte übernehmen“ immer Werte für die Vorbelegung. iOS soll dieselbe Regel verwenden.
  - **`WorkoutRepository`**: `suspend fun hasCountedHistory(exerciseId: Long): Boolean`. `WorkoutRepositoryImpl` gibt `setDao.hasCountedCompletedSets(exerciseId)` zurück.
  - **`FakeWorkoutRepository`**: `exerciseId in countedHistoryExerciseIds`.
  - **`ExerciseDao.isExerciseReferenced`**: drei weitere `OR`-Zweige.
    - Der Ersatz: `EXISTS(SELECT 1 FROM workout_plan_targets WHERE replacementExerciseId = :exerciseId)`.
    - Je einer für `plan_exercises` und `workout_plan_targets` mit diesem Vergleich, der Teilstring-Treffer wie 7 in 17 ausschließt:
      ```
      ',' || REPLACE(REPLACE(REPLACE(alternativeExerciseIdsJson, ' ', ''), '[', ''), ']', '') || ','
          LIKE '%,' || :exerciseId || ',%'
      ```
    - Die KDoc nennt die Alternativen. Der Wechsel zwischen Kraft und Cardio (`CARDIO_CATEGORY_LOCKED`) ist damit von selbst gesperrt, weil `ExerciseRepositoryImpl.isUsed` darüber läuft.

- [ ] **Schritt 24: Tests laufen lassen.** Die Befehle aus Schritt 22 → PASS. Zusätzlich `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.ExerciseRepositoryImplTest'` → PASS (unverändert).

- [ ] **Schritt 25: Commit.**
  `git add core/model/src/main/java/com/thrym/app/domain/repository/WorkoutRepository.kt data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt core/database/src/main/java/com/thrym/app/data/local/dao/WorkoutSetDao.kt core/database/src/main/java/com/thrym/app/data/local/dao/ExerciseDao.kt app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt app/src/androidTest/java/com/thrym/app/data/local/ExerciseSwapRepositoryTest.kt`
  ```
  Android: Verlaufsfrage und Löschschutz für Alternativen und Ersatz

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

#### F. Trainingsmaximum: Nutzdaten tragen den Ersatz

- [ ] **Schritt 26: Integrationstests schreiben** (`TrainingProgramRepositoryTest`).
  - `aReplacedTrainingMaxSlotLeadsToNoSuggestion`:
    1. `plan("Squat", planExercise(squat, amrapSets, amrapRule))` und `setTrainingMaxes(mapOf(squat to 127.5))`.
    2. Start, dann `log(session, reps = mapOf(2 to 6))`. Ohne Ersatz ergäbe das 132,5 (siehe `aWorkoutWithoutItsTopSetLeadsToNoSuggestion`).
    3. `workouts.replaceExercise(session, target.id, bench, true)` und `finishWorkout(session)`.
    4. Erwartet: `assertTrue(programs.observeSuggestions().first().isEmpty())`.
  - `theFirstTrainingMaxIgnoresSetsThatDoNotCount`:
    1. Eine freie, beendete Session mit `workoutSetDao().insert(WorkoutSetEntity(exerciseId = squat, reps = 5, weightKg = 140.0, setType = "NORMAL", excludedFromExerciseHistory = true, ...))`.
    2. Über `workouts.addSet` 5 × 120.
    3. Erwartet: `assertEquals(125.0, programs.firstTrainingMaxKg(squat, 90.0)!!, 0.0)`.

  `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.TrainingProgramRepositoryTest`
  - Erwartet: PASS, sobald die konsumierten Teile da sind. Hier ist keine Codeänderung geplant.
  - Ist der Test rot, weil `WorkoutPlanTargetEntity.toBackup()` oder `toBackupWorkoutSet()` die Felder nicht tragen, wird der Mapper in `PlanBackupMappers.kt` bzw. `BackupRepositoryImpl.kt` ergänzt (mit der Backup-Mapping-Aufgabe abstimmen). Liegt es an `TrainingPrograms`, gehört der Fix in die `:shared`-Aufgabe. `TrainingMaxRepositoryImpl` wird nicht umgebaut.

- [ ] **Schritt 27: Commit.**
  `git add app/src/androidTest/java/com/thrym/app/data/local/TrainingProgramRepositoryTest.kt`
  ```
  Android: Trainingsmaximum ignoriert ersetzte Plätze und nicht gezählte Sätze

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

**Nicht in dieser Aufgabe:**
- `ExerciseSwapRules`, `ReplacementDecision` und `ReplacementDecisionInput` mit ihren Tests: Aufgabe zu den gemeinsamen Regeln in `:shared`.
- Entities, Domain-Felder, JSON-Codec für die Alternativen, `MIGRATION_18_19`, Schema 19.json, Migrationstest, `ProgressionEntityMapper` für die neuen Ziel-Felder: Aufgabe Room 19 / Datenmodell Android.
- Backup-Export und -Import der neuen Felder (`PlanBackupMappers.kt`, `BackupRepositoryImpl`, `BackupLifecycleRoundTripTest`, `BackupRepositoryImplTest`): Backup-Mapping-Aufgabe.
- Filter `excludedFromExerciseHistory = 0` in allen übungsbezogenen DAO-Abfragen (Vorbelegung ×4 samt Unterabfragen, `getSetsForExerciseList`, Statistik, Cardio-Bestwerte, Übungsliste) und deren DAO-Tests: Aufgabe zu den Historien-Filtern.
- `TrainingPrograms` (TM-Karten, verpasste Woche), Bereitschaft, Deload-Trend, `PersonalRecordRebuilder`, `countsForPersonalRecords`: `:shared`-Aufgabe zu Progression und Trainingsmaximum.
- Store, Brücke und iOS (`replaceExercise`, `finishWorkout` mit Entscheidungen, `usesExercise`): Aufgaben zum Store und zu iOS.
- Alles in der Android-Oberfläche des Trainings:
  - Menü „Übung ersetzen“, Auswahl, Chips, Verlaufsfrage (`asksHistoryQuestion` mit `hasCountedHistory`)
  - Zeilenbildung, Satznummern und Vorbelegung für B
  - Abschnitt „Ersetzte Übungen“ im Beenden-Sheet (`decisionOptions`, Übergabe der `decisions`)
  - Umstellung von `undoDeleteSet` auf `restoreSet`
  - Vorschau in „Planänderungen prüfen“ (`WorkoutCompletionScreen`) ohne ersetzte Plätze
  - Instrumentation-Flow „ersetzen, loggen, beenden, merken, Chip beim nächsten Start“
- Alternativen im Plan-Editor (UI): Aufgabe zum Android-Plan-Editor.
- Doku (`docs/features/uebung-ersetzen.md`, `progressions-coach.md`, `trainingsmaximum.md`, `CHANGELOG.md`): Doku-Aufgabe.

---

### Aufgabe 6: Android-Historienabfragen und Rekorde filtern

**Dateien:**
- Create:
  - `app/src/androidTest/java/com/thrym/app/data/local/WorkoutSetDaoHistoryExclusionTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/GamificationRepositoryImplTest.kt`
- Modify:
  - `core/database/src/main/java/com/thrym/app/data/local/dao/WorkoutSetDao.kt`
  - `core/model/src/main/java/com/thrym/app/domain/repository/StatisticsRepository.kt` (nur KDoc)
  - `data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt` (`recalculatePersonalRecords`)
  - `data/src/main/java/com/thrym/app/data/repository/GamificationRepositoryImpl.kt`
  - `shared/src/commonMain/kotlin/com/thrym/shared/gamification/GamificationEngine.kt`
  - `core/common/src/main/java/com/thrym/app/domain/deload/DeloadDetector.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModel.kt` (`setBadges`)
  - `feature/history/src/main/java/com/thrym/app/presentation/history/WorkoutDetailViewModel.kt`
  - `feature/history/src/main/java/com/thrym/app/presentation/history/WorkoutDetailScreen.kt`
  - `core/designsystem/src/main/res/values{,-de,-fr,-es,-pt,-ru,-b+zh+Hans,-ja}/strings.xml`
  - `app/src/test/java/com/thrym/app/fakes/FakeStatisticsRepository.kt`
- Test:
  - `app/src/androidTest/java/com/thrym/app/data/local/WorkoutSetDaoHistoryExclusionTest.kt` (neu)
  - `app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt`
  - `core/common/src/test/java/com/thrym/app/domain/deload/DeloadDetectorTest.kt`
  - `shared/src/commonTest/kotlin/com/thrym/shared/gamification/GamificationEngineTest.kt`
  - `data/src/test/java/com/thrym/app/data/repository/GamificationRepositoryImplTest.kt` (neu)
  - `app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt`
  - `app/src/test/java/com/thrym/app/presentation/history/WorkoutHistoryAndDetailViewModelTest.kt`

**Schnittstellen:**
- Consumes (aus „Android-Datenmodell, Migration 18→19 und Backup-Mapping“):
  - `WorkoutSetEntity.excludedFromExerciseHistory: Boolean = false`, Spalte `INTEGER NOT NULL DEFAULT 0`
  - `WorkoutSet.excludedFromExerciseHistory: Boolean = false`. `WorkoutSetEntity.toDomain()` überträgt das Feld.
  - `MIGRATION_18_19`
  - `WorkoutSetEntity.toBackupWorkoutSet()` überträgt das Feld nach `BackupWorkoutSet.excludedFromExerciseHistory`.
- Consumes (aus „shared: Regeln, Store und Historienfilter“): `BackupWorkoutSet.countsForExerciseHistory()` und `countsForPersonalRecords()`. Damit filtern `TrainingPrograms.firstTrainingMaxKg`, `SharedReadinessProjection` und `PersonalRecordRebuilder` die Payload aus `currentPayload()` selbst.
- Produces:
  - **SQL-Bedeutung (bindend für spätere Aufgaben).** Diese `WorkoutSetDao`-Abfragen liefern nur Sätze mit `excludedFromExerciseHistory = 0`:
    - `getSetsForExerciseList(exerciseId: Long): List<WorkoutSetEntity>`. Die laufende Session bleibt enthalten.
    - `getSetsForExercise(exerciseId: Long): Flow<List<WorkoutSetEntity>>`
    - `getCompletedSetsForExerciseList(exerciseId: Long, nowEpochMillis: Long)`
    - `observeExerciseTrainingSummaries()`
    - `getMaxWeightForExercise(exerciseId: Long): Double?`
    - `getMaxRepsForExercise(exerciseId: Long): Int?`
    - `getMostRecentCompletedSetsForExercises`, `…ForPlanExercises`, `…ForNormalPlanExercises`, `…ForMetaPlanExercises`, jeweils in der äußeren Abfrage **und** in der Unterabfrage
    - `getCompletedCardioSets(exerciseId: Long?, untilEpochMillis: Long)`, nur wenn `exerciseId != null`
  - **Unverändert.** Diese Abfragen enthalten gekennzeichnete Sätze weiter: `getSetsForSession*`, `getSetsForSessions`, `getTotalVolumeForSession`, `getSetCountForSession`, `getExerciseIdsForSession`, `getWorkSetsCompletedSince/Between`, `getSetsOfTrainingMaxTargets`, `getAllSetsList`.
  - `GamificationInput.historyExcludedSets: List<RecordSetInput> = emptyList()` (`:shared`, additiv). Diese Sätze machen ein Training XP-berechtigt, gehen aber in keine Rekord- oder Marken-Bestwerte ein.
  - `ExerciseDetail.excludedFromExerciseHistory: Boolean = false` (feature/history).
  - String `exercise_history_excluded` mit `%s` in `core/designsystem`, Text „Zählt nicht zum Verlauf von %s“ bzw. "Doesn't count toward %s history". Die Trainingskarte verwendet ihn wieder. Hat die UI-Aufgabe ihn schon angelegt, wird er übernommen und nicht doppelt angelegt.

Umgebung für alle Gradle-Aufrufe:
```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

- [ ] **Schritt 1: DAO-Test schreiben (fehlschlagend)**

  Neue Klasse `WorkoutSetDaoHistoryExclusionTest` mit In-Memory-Room, Aufbau wie `WorkoutSetDaoContextScopeTest`. Der Helfer `insertSet(sessionId, exerciseId, weightKg, completedAt, excluded = false, setNumber = 1)` setzt `excludedFromExerciseHistory = excluded`. Übung B ist Kategorie `LANGHANTEL`, `reps = 5`.

  Sitzungen:

  | Session | start | Plan | meta | Satz von B |
  |---|---|---|---|---|
  | 201 | 1 000 | 3 | null | 70 kg, zählt |
  | 202 | 2 000 | 3 | null | 90 kg, ausgeschlossen |
  | 203 | 3 000 | 3 | 8 | 75 kg, zählt |
  | 204 | 4 000 | 3 | 8 | 95 kg, ausgeschlossen |
  | 205 | 5 000 | 3 | 8 | `endTime = null` (laufend), 100 kg, zählt |

  - `mostRecentQueriesSkipSessionsExcludedFromHistory`
    ```kotlin
    assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForExercises(205L, listOf(b)).map { it.weightKg })
    assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForPlanExercises(205L, listOf(b), 3L).map { it.weightKg })
    assertEquals(listOf(70.0), setDao.getMostRecentCompletedSetsForNormalPlanExercises(205L, listOf(b), 3L).map { it.weightKg })
    assertEquals(listOf(75.0), setDao.getMostRecentCompletedSetsForMetaPlanExercises(205L, listOf(b), 3L, 8L).map { it.weightKg })
    ```
    Steht der Filter nur außen, liefert Global `[]`. Ohne Filter liefert es `[95.0]`.
  - `mixedSessionReturnsOnlyCountedSets`: Session 204 bekommt zusätzlich einen gezählten B-Satz mit 60 kg (`setNumber = 2`). Global liefert dann `[60.0]`.
  - `exerciseQueriesIgnoreExcludedSets`:
    ```kotlin
    assertEquals(listOf(100.0, 75.0, 70.0), setDao.getSetsForExerciseList(b).map { it.weightKg })  // laufende Session bleibt
    assertEquals(listOf(75.0, 70.0), setDao.getCompletedSetsForExerciseList(b, 10_000L).map { it.weightKg })
    assertEquals(listOf(100.0, 75.0, 70.0), setDao.getSetsForExercise(b).first().map { it.weightKg })
    assertEquals(100.0, setDao.getMaxWeightForExercise(b)!!, 0.0)
    val summary = setDao.observeExerciseTrainingSummaries().first().single { it.exerciseId == b }
    assertEquals(2, summary.sessionCount)
    ```
    Übung C hat nur einen ausgeschlossenen Satz in einer beendeten Session:
    ```kotlin
    assertTrue(setDao.observeExerciseTrainingSummaries().first().none { it.exerciseId == c })
    assertNull(setDao.getMaxRepsForExercise(c))
    ```
  - `cardioOfOneExerciseIgnoresExcludedSetsButWeeklyMinutesKeepThem`: Übung `run` ist `CARDIO`. Die Sätze kommen über `row.withCardio(CardioBlock(durationSeconds = 600))` wie in `CardioAndCategoryStorageTest`; einer ist gezählt (`counted`), einer ausgeschlossen (`excluded`).
    ```kotlin
    val stats = StatisticsRepositoryImpl(database.personalRecordDao(), database.workoutSetDao())
    assertEquals(listOf(counted), stats.getCardioSets(10_000L, run).map { it.setId })
    assertEquals(setOf(counted, excluded), stats.getCardioSets(10_000L).map { it.setId }.toSet())
    ```
  - `workoutLevelQueriesKeepExcludedSets`:
    ```kotlin
    assertEquals(450.0, setDao.getTotalVolumeForSession(202L)!!, 0.0)
    assertEquals(listOf(90.0), setDao.getSetsForSessionList(202L).map { it.weightKg })
    assertTrue(90.0 in setDao.getWorkSetsCompletedBetween(0L, 10_000L).map { it.weightKg })
    assertEquals(listOf(b), setDao.getExerciseIdsForSession(204L))
    ```

- [ ] **Schritt 2: Test laufen lassen, er muss scheitern**

  Braucht einen laufenden Emulator. Ohne Emulator läuft er nur in der CI.
  ```sh
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.WorkoutSetDaoHistoryExclusionTest
  ```
  Erwartet: FAIL, z. B. `expected:<[75.0]> but was:<[95.0]>` in `mostRecentQueriesSkipSessionsExcludedFromHistory`.

- [ ] **Schritt 3: DAO-Filter umsetzen**

  In `WorkoutSetDao.kt`:
  - `getSetsForExercise` und `getSetsForExerciseList`: `WHERE exerciseId = :exerciseId AND excludedFromExerciseHistory = 0`. Den KDoc der Funktion anpassen: Sie enthält die laufende Session, aber nur Sätze, die zur Übungshistorie zählen.
  - `getCompletedSetsForExerciseList` und `observeExerciseTrainingSummaries`: `AND ws.excludedFromExerciseHistory = 0`.
  - `getMaxWeightForExercise` und `getMaxRepsForExercise`: `AND excludedFromExerciseHistory = 0`.
  - Die vier `getMostRecentCompletedSets*`-Abfragen: Filter außen und in der korrelierten Unterabfrage, sonst wählt die Unterabfrage die ausgeschlossene Session und außen bleibt nichts übrig:
    ```sql
    WHERE ws.exerciseId IN (:exerciseIds) AND ws.excludedFromExerciseHistory = 0 AND …
      AND ws.sessionId = (
          SELECT ws2.sessionId FROM workout_sets ws2 INNER JOIN workout_sessions s2 ON s2.id = ws2.sessionId
          WHERE ws2.exerciseId = ws.exerciseId AND ws2.excludedFromExerciseHistory = 0 AND …
          ORDER BY s2.startTime DESC, ws2.sessionId DESC LIMIT 1)
    ```
  - `getCompletedCardioSets`: `AND (:exerciseId IS NULL OR ws.excludedFromExerciseHistory = 0)`. Die Übungsseite filtert damit, die Cardio-Minuten pro Woche (`DashboardViewModel`, `exerciseId = null`) nicht.
  - Hat `CardioSetRecord` nach der shared-Aufgabe ein Feld `excludedFromExerciseHistory`, gibt `StatisticsRepositoryImpl.getCardioSets` `row.excludedFromExerciseHistory` mit. Sonst ändert sich das Mapping nicht.
  - `StatisticsRepository.kt`: Der KDoc von `getSetsForExerciseList` und `getCompletedSetsForExerciseList` sagt „nur Sätze, die zur Übungshistorie zählen“.
  - `FakeStatisticsRepository`: `getSetsForExercise`, `getSetsForExerciseList`, `getCompletedSetsForExerciseList`, `getMaxWeightForExercise`, `getMaxRepsForExercise` und `observeExerciseTrainingSummaries` filtern `!it.excludedFromExerciseHistory`. `getWorkSetsCompleted*` bleibt ungefiltert. `getCardioSets` filtert nur bei `exerciseId != null`. Das gilt nur, wenn `CardioSetRecord` das Feld trägt.

  Damit folgen ohne weiteren Code: Übungsseite (Statistik, Kurven, e1RM, letzte Einheiten, Kraftmarken, Cardio-Bestwerte), „N-mal trainiert / zuletzt“ in der Übungsliste, Vorbelegung und „Letztes Mal“, `TrainingMaxRepositoryImpl.firstTrainingMaxKg`, die Live-Rekord-Snapshots (`snapshotRecordSets`, `emitImprovedRecords`), `loadMarkerHistory` und `loadCompletionRecords` (Rekordtafel, Marken, Highlights) in `ActiveWorkoutViewModel`.

- [ ] **Schritt 4: Test laufen lassen, er muss bestehen**
  ```sh
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.WorkoutSetDaoHistoryExclusionTest
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.local.WorkoutSetDaoStatisticsTest
  ```
  Erwartet: PASS. `WorkoutSetDaoStatisticsTest` muss weiter grün sein, weil die Live-Abfrage die laufende Session weiter liefert.

- [ ] **Schritt 5: Commit**
  ```sh
  git add core/database/src/main/java/com/thrym/app/data/local/dao/WorkoutSetDao.kt core/model/src/main/java/com/thrym/app/domain/repository/StatisticsRepository.kt data/src/main/java/com/thrym/app/data/repository/StatisticsRepositoryImpl.kt app/src/test/java/com/thrym/app/fakes/FakeStatisticsRepository.kt app/src/androidTest/java/com/thrym/app/data/local/WorkoutSetDaoHistoryExclusionTest.kt
  git commit -m "Historie: Übungsabfragen ohne Sätze, die nicht zum Verlauf zählen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 6: Rekord-Neuaufbau, Test schreiben (fehlschlagend)**

  In `WorkoutRepositoryImplTest` den Test `deleteSession baut Rekorde ohne Saetze auf, die nicht zum Uebungsverlauf zaehlen` anlegen. Er läuft wie der vorhandene Test `deleteSession lowers personal record …`.
  - Der Mock `setDao.getSetsForExerciseList(1L)` liefert zwei Sätze:
    - id 1, Session 2, 80 kg × 5, zählt
    - id 2, Session 3, 120 kg × 5, `excludedFromExerciseHistory = true`
  - `coEvery { sessionDao.getSessionsByIds(any()) } returns listOf(completedSession(2L), completedSession(3L))`
  - Vorhandener Eintrag `MAX_WEIGHT` mit id 9 und Wert 120.0.
  ```kotlin
  repository.deleteSession(5L)
  coVerify(exactly = 1) { personalRecordDao.insert(match { it.id == 9L && it.type == RecordType.MAX_WEIGHT.name && it.value == 80.0 }) }
  coVerify(exactly = 0) { personalRecordDao.insert(match { it.value == 120.0 }) }
  coVerify { personalRecordDao.insert(match { it.type == RecordType.MAX_VOLUME.name && it.value == 400.0 }) }
  ```
  Ausführen:
  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest'
  ```
  Erwartet: FAIL. Der Mock umgeht den SQL-Filter, deshalb wird 120.0 geschrieben.

- [ ] **Schritt 7: Rekord-Neuaufbau umsetzen**

  In `WorkoutRepositoryImpl.recalculatePersonalRecords(exerciseId: Long)` bekommt der vorhandene Filter zusätzlich `!set.excludedFromExerciseHistory &&`. Das ist der einzige Schreibweg für `personal_records`. Die Tabelle hat keinen FK, deshalb gilt der Filter dort zusätzlich zum SQL. Er wirkt auf alle Aufrufer: `addSet`, `updateSet`, `updateCompletedSet`, `deleteCompletedSet`, `deleteSet`, `finishWorkout` und `deleteSession`.
  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.data.repository.WorkoutRepositoryImplTest'
  ```
  Erwartet: PASS, alle vorhandenen PR-Tests bleiben grün.
  ```sh
  git add data/src/main/java/com/thrym/app/data/repository/WorkoutRepositoryImpl.kt app/src/test/java/com/thrym/app/data/repository/WorkoutRepositoryImplTest.kt
  git commit -m "Rekorde: Neuaufbau überspringt Sätze, die nicht zum Verlauf zählen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 8: Deload, Test schreiben (fehlschlagend)**

  In `DeloadDetectorTest` zwei Tests ergänzen. Der Helfer `set(...)` bekommt den Parameter `excluded: Boolean = false`, der als `excludedFromExerciseHistory` weitergereicht wird.
  - `excluded sets do not lift the e1rm trend`: `weeklySessions(listOf(100.0, 100.0, 100.0, 100.0))`. Die Wochen 3 und 4 bekommen je einen ausgeschlossenen Kniebeuge-Satz mit 130 kg × 5.
    ```kotlin
    assertTrue(DeloadSignal.E1RM_STAGNATION in result.signals)
    assertEquals(0.0, result.strongestExerciseChangePercent!!, 0.001)
    ```
  - `excluded failure sets still count for the failure rate`: vier Wochen mit `listOf(100.0, 100.0, 100.0, 100.0)`. Jede Session bekommt zusätzlich einen ausgeschlossenen `FAILURE`-Satz mit 0 Wiederholungen.
    ```kotlin
    assertEquals(0.5, result.failureRate, 0.001)
    ```
  ```sh
  ./gradlew :core:common:testDebugUnitTest --tests 'com.thrym.app.domain.deload.DeloadDetectorTest'
  ```
  Erwartet: FAIL im ersten Test, weil die Steigerung durch 130 kg die Stagnation aufhebt.

- [ ] **Schritt 9: Deload umsetzen**

  In `DeloadDetector.compoundE1rmTrends` kommt in die Satzschleife `if (set.excludedFromExerciseHistory) continue`. `rpeCreep`, `failureRate` und der Filter `trainingSessions` bleiben unverändert und enthalten ausgeschlossene Sätze weiter. `DeloadRepositoryImpl` braucht keine Änderung, denn `toDomain()` trägt das Kennzeichen.
  ```sh
  ./gradlew :core:common:testDebugUnitTest --tests 'com.thrym.app.domain.deload.DeloadDetectorTest'
  ```
  Erwartet: PASS.
  ```sh
  git add core/common/src/main/java/com/thrym/app/domain/deload/DeloadDetector.kt core/common/src/test/java/com/thrym/app/domain/deload/DeloadDetectorTest.kt
  git commit -m "Deload: e1RM-Trend ohne Sätze, die nicht zum Verlauf zählen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 10: Gamification, Tests schreiben (fehlschlagend)**

  `GamificationEngineTest` (`:shared`): Der Helfer `evaluate(..., excluded: List<RecordSetInput> = emptyList())` reicht `historyExcludedSets = excluded` weiter.
  - `excludedSetsEarnTrainingButNoRecord`:
    ```kotlin
    val state = evaluate(listOf(session(1, monday), session(2, monday + 1)), listOf(set(1, kg = 50.0)), excluded = listOf(set(2, kg = 80.0)))
    assertEquals(listOf(XpEntry(XpSource.TRAINING, 1, 100)), state.session(2)?.entries)
    ```
    Gegenprobe: Derselbe Satz in `sets` statt in `excluded` erzeugt den Eintrag `XpSource.RECORD`.
  - `excludedWarmUpsEarnNothing`:
    ```kotlin
    evaluate(listOf(session(1, monday)), emptyList(), excluded = listOf(set(1, type = "WARMUP")))
    ```
    `session(1)` ist danach `null`.

  `GamificationRepositoryImplTest` (`:data`, neu, mockk für alle fünf Repositories):
  - `getAllCompletedSessionsList()` liefert die Sessions 1 (2026-01-05 10:00) und 2 (2026-01-06 10:00), beide mit `endTime`.
  - `getWorkSetsCompletedBetween(0L, Long.MAX_VALUE)` liefert `WorkoutSet(id = 1, sessionId = 1, exerciseId = 5, reps = 5, weightKg = 50.0)` und `WorkoutSet(id = 2, sessionId = 2, exerciseId = 5, reps = 5, weightKg = 80.0, excludedFromExerciseHistory = true)`.
  - `getExercisesByIds` liefert Übung 5 mit Kategorie `MASCHINE`.
  - `getAcceptedIncreaseSessionIds()` liefert eine leere Liste, `preferences` liefert `flowOf(AppPreferences())`.
  - Test `evaluate gibt ausgeschlossenen Saetzen Trainings-XP aber keine Rekord-XP`:
    ```kotlin
    assertEquals(listOf(XpSource.TRAINING), repository.evaluate().session(2)!!.entries.map { it.source })
    ```
  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.gamification.GamificationEngineTest'
  ./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.GamificationRepositoryImplTest'
  ```
  Erwartet: FAIL. Der shared-Test kompiliert nicht, weil der Parameter `historyExcludedSets` fehlt. Der Data-Test findet einen `RECORD`-Eintrag.

- [ ] **Schritt 11: Gamification umsetzen**
  - `GamificationInput` bekommt `val historyExcludedSets: List<RecordSetInput> = emptyList()`. Der KDoc dazu: Sätze, die nicht zum Übungsverlauf zählen. Sie machen ein Training XP-berechtigt (Training, Comeback, Wochenziel), gehen aber nie in Rekord- oder Marken-Bestwerte ein.
  - In `GamificationEngine.evaluate`: `val trainedSessionIds = (input.sets + input.historyExcludedSets).filter(SessionRecords::isWorkSet).mapTo(HashSet()) { it.sessionId }`. Der Sitzungsfilter wird zu `it.id in trainedSessionIds || it.id in input.cardioSessionIds`. Die Bestwert-Schleife nutzt weiter `workSets`, das nur aus `input.sets` gebildet wird.
  - In `GamificationRepositoryImpl.evaluate`: `val (excluded, counted) = sets.partition { it.excludedFromExerciseHistory }`. `sets` bekommt `counted` als `RecordSetInput`, `historyExcludedSets` bekommt `excluded` als `RecordSetInput`. Das Mapping wird in eine private Funktion `toRecordInput(zone)` ausgelagert. `cardioSessionIds` und `exercises` werden weiter aus allen `sets` gebildet.
  ```sh
  ./gradlew :shared:testAndroidHostTest --tests 'com.thrym.shared.gamification.GamificationEngineTest'
  ./gradlew :data:testDebugUnitTest --tests 'com.thrym.app.data.repository.GamificationRepositoryImplTest'
  ```
  Erwartet: PASS.
  ```sh
  git add shared/src/commonMain/kotlin/com/thrym/shared/gamification/GamificationEngine.kt shared/src/commonTest/kotlin/com/thrym/shared/gamification/GamificationEngineTest.kt data/src/main/java/com/thrym/app/data/repository/GamificationRepositoryImpl.kt data/src/test/java/com/thrym/app/data/repository/GamificationRepositoryImplTest.kt
  git commit -m "XP: Sätze ohne Verlauf zählen fürs Training, nicht für Rekorde und Marken

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 12: Satzmarken im Training, Test schreiben (fehlschlagend)**

  In `ActiveWorkoutViewModelTest` den Test `setBadges markiert keine Saetze, die nicht zum Verlauf zaehlen` anlegen.
  - `stats.getSetsForExerciseList(testExercise.id)` liefert `exerciseSet(id = 50L, sessionId = 99L, reps = 6, weightKg = 80.0)`.
  - `workoutRepo.addSetDirectly(WorkoutSet(id = 51L, sessionId = sessionId, exerciseId = testExercise.id, setNumber = 1, reps = 10, weightKg = 100.0, excludedFromExerciseHistory = true))`.
  - `vm.setBadges` in `backgroundScope` sammeln.
  ```kotlin
  assertTrue(vm.setBadges.value.isEmpty())
  ```
  Gegenprobe im selben Test oder als zweiter Test: Mit `excludedFromExerciseHistory = false` gilt `51L in vm.setBadges.value`.
  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.workout.ActiveWorkoutViewModelTest'
  ```
  Erwartet: FAIL, Satz 51 bekommt eine Marke.

- [ ] **Schritt 13: Satzmarken umsetzen**

  In `ActiveWorkoutViewModel.setBadges` werden die aktuellen Sätze vor `toRecordInput` gefiltert: `group.flatMap { it.sets }.distinctBy { it.id }.filterNot { it.excludedFromExerciseHistory }`. Live-Snackbar, Marker-Historie und Abschlusstafel brauchen keinen Code, weil ihre Quelle `getSetsForExerciseList` aus Schritt 3 schon gefiltert ist.
  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.workout.ActiveWorkoutViewModelTest'
  ```
  Erwartet: PASS.
  ```sh
  git add feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModel.kt app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt
  git commit -m "Training: keine Satzmarken für Sätze ohne Verlauf

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 14: Trainingsdetail, Test schreiben (fehlschlagend)**

  In `WorkoutHistoryAndDetailViewModelTest` den Test `workout detail trennt Saetze ohne Verlauf ab und zeigt dort keinen Rekord` anlegen.
  - Übung 1 ist Bankdrücken. Session 7 ist beendet.
  - Satz 101: 80 kg × 8, zählt, `completedAt = now.minusDays(1)`.
  - Satz 102: 60 kg × 8, `excludedFromExerciseHistory = true`, `completedAt = now.minusDays(1).plusMinutes(5)`.
  - `statisticsRepo.addRecord(PersonalRecord(id = 1, exerciseId = 1L, type = RecordType.MAX_WEIGHT, value = 100.0, achievedAt = now.minusDays(10)))`.
  ```kotlin
  val ex = vm.uiState.value.exercises
  assertEquals(listOf(false, true), ex.map { it.excludedFromExerciseHistory })
  assertEquals(listOf(listOf(101L), listOf(102L)), ex.map { d -> d.sets.map { it.id } })
  assertTrue(ex[0].records.isNotEmpty()); assertTrue(ex[1].records.isEmpty())
  assertEquals(1120.0, vm.uiState.value.totalVolume, 0.0)
  ```
  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.history.WorkoutHistoryAndDetailViewModelTest'
  ```
  Erwartet: FAIL. `excludedFromExerciseHistory` an `ExerciseDetail` fehlt, der Test kompiliert nicht.

- [ ] **Schritt 15: Trainingsdetail umsetzen**
  - `ExerciseDetail` bekommt `val excludedFromExerciseHistory: Boolean = false`.
  - `WorkoutDetailViewModel.reloadDetail`:
    - `grouped = sets.groupBy { it.exerciseId to it.excludedFromExerciseHistory }`. Die Reihenfolge folgt dem ersten Satz.
    - `exerciseIds = sets.map { it.exerciseId }.distinct()`.
    - `records = if (excluded) emptyList() else recordsByExercise[exerciseId].orEmpty()`.
    - Die Satzliste und `totalVolume` bleiben unverändert und enthalten die ausgeschlossenen Sätze.
  - `WorkoutDetailScreen`: Unter der Titelzeile der Karte steht, wenn `exerciseDetail.excludedFromExerciseHistory` gilt:
    ```kotlin
    Text(stringResource(R.string.exercise_history_excluded, exerciseDetail.exercise.localizedName()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ```
    `R` ist `com.thrym.core.designsystem.R`. Das PR-Abzeichen entfällt dort automatisch, weil `records` leer ist.
  - String `exercise_history_excluded` in allen acht `core/designsystem/src/main/res/values*/strings.xml`:

    | Ordner | Text |
    |---|---|
    | `values` | `Doesn\'t count toward %s history` |
    | `values-de` | `Zählt nicht zum Verlauf von %s` |
    | `values-fr` | `Ne compte pas dans l’historique de %s` |
    | `values-es` | `No cuenta para el historial de %s` |
    | `values-pt` | `Não conta para o histórico de %s` |
    | `values-ru` | `Не учитывается в истории «%s»` |
    | `values-b+zh+Hans` | `不计入%s的历史` |
    | `values-ja` | `%sの履歴には含まれません` |

  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.history.WorkoutHistoryAndDetailViewModelTest'
  python3 .github/scripts/check-translations.py --platform android
  ```
  Erwartet: PASS, und das Skript meldet keine fehlende Sprache und keinen falschen Platzhalter.
  ```sh
  git add feature/history/src/main/java/com/thrym/app/presentation/history/WorkoutDetailViewModel.kt feature/history/src/main/java/com/thrym/app/presentation/history/WorkoutDetailScreen.kt core/designsystem/src/main/res/values/strings.xml core/designsystem/src/main/res/values-de/strings.xml core/designsystem/src/main/res/values-fr/strings.xml core/designsystem/src/main/res/values-es/strings.xml core/designsystem/src/main/res/values-pt/strings.xml core/designsystem/src/main/res/values-ru/strings.xml core/designsystem/src/main/res/values-b+zh+Hans/strings.xml core/designsystem/src/main/res/values-ja/strings.xml app/src/test/java/com/thrym/app/presentation/history/WorkoutHistoryAndDetailViewModelTest.kt
  git commit -m "Trainingsdetail: Hinweis für Sätze, die nicht zum Verlauf zählen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 16: Abschlussprüfung der berührten Module**
  ```sh
  ./gradlew :app:testDebugUnitTest :data:testDebugUnitTest :core:common:testDebugUnitTest --tests '*Statistics*' --tests '*Deload*' --tests '*Gamification*' --tests '*WorkoutRepositoryImplTest' --tests '*ActiveWorkoutViewModelTest' --tests '*WorkoutHistoryAndDetailViewModelTest'
  ```
  Erwartet: PASS. Kein eigener Commit.

**Nicht in dieser Aufgabe:**
- **„Android-Datenmodell, Migration 18→19 und Backup-Mapping“:**
  - Entity-, Domain- und Spaltenfelder, `toDomain()`, `toBackupWorkoutSet()` und `toWorkoutSetEntity()` mit dem Kennzeichen
  - Migrationstest
- **„shared: Regeln, Store und Historienfilter“:**
  - `countsForExerciseHistory()` und `countsForPersonalRecords()`
  - die Filter in `SharedReadinessProjection` (Kraft-Trend der Bereitschaft über `currentPayload`), in `TrainingPrograms.firstTrainingMaxKg` und `cards()` (TM-Karten, ersetzte Plätze), im `PersonalRecordRebuilder` und in `CardioFigures`, samt eines eventuellen Felds an `CardioSetRecord`
  - `SharedRollingVolume` bleibt einschließend.
- **„Android-Repository: Tausch, Kennzeichen und Abschluss“:**
  - `WorkoutRepository.hasCountedHistory`, das die gefilterten Abfragen nutzen soll
  - das Ableiten des Kennzeichens in `addSet` und `restoreSet`
- **„Android-Progression überspringt ersetzte Plätze“:** `ProgressionDao` und `ProgressionRepositoryImpl`, also `generateSingleSession`, Missing-Outcome, `getPreviousTargets` und `hasNewerCompletedWork`.
- **„Android-Training: Ersetzen-UI und Zeilenbildung“:**
  - „statt A“, der Hinweis auf der Trainingskarte (mit `exercise_history_excluded`) und die Vorbelegung bei Ja oder Nein mit dem Rückgriff auf den globalen Verlauf
  - ersetzte Plätze in der Vorschau „Planänderungen prüfen“ und in `applyPerformedSetTargets`
- **„iOS: Historienfilter und Rekord-Eingaben“:** `IOSGamification.swift` übergibt `historyExcludedSets` an `GamificationInput`; dazu `previousExerciseSets`, `IOSWorkoutRecords.recordInputs` und die Cardio-Bestwerte.
- **„Doku und Changelog“:** `docs/features/uebung-ersetzen.md`, `docs/architektur.md` und `CHANGELOG.md`.

Der Plan bezieht sich auf: `/Users/maert/Code/Active/IronLog/.claude/worktrees/release-lv-ap/docs/plans/uebung-ersetzen-und-alternativen.md` und den Vertrag `/private/tmp/claude-501/s/325487363495/scratchpad/swap-contract.md`.


---

VERTRAGSPROBLEM: (1) `ExerciseSwapRules.isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget)` ist aus `feature/workout` nicht erreichbar. Dort gibt es nur das Domain-`WorkoutPlanTarget`, und den Mapper Domain→Backup hat nur `:data`. Minimale Korrektur: In `:shared` eine Überladung `fun isTrainingMaxOrPercentSlot(scheme: String, setTargets: List<PlannedSet>): Boolean` ergänzen, an die die Backup-Variante delegiert. Android ruft sie mit `target.config.scheme.name, target.setTargets` auf. (2) Die Regel „B nimmt Einträge ab Index (Anzahl A-Arbeitssätze)“ widerspricht dem Design („Aufwärmsätze zählen wie heute nicht“), sobald ein Plan Aufwärm- oder Backoff-Slots hat (z. B. `[W, N, N, N]`). Präzisierung ohne Namensänderung: Offen sind die Slots, die `PlannedSets.matchedIndices(slots, A's geloggte NORMAL/FAILURE-Arten)` nicht belegt. Ohne Aufwärm- und Backoff-Slots ergibt das genau „ab Index n“. iOS muss dieselbe Regel nutzen (Aufgabe „iOS: Training ersetzen“).

### Aufgabe 7: Android Training: Ersetzen, Frage, Chips, Beenden-Sheet

**Dateien:**
- Create:
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ExerciseSwapRows.kt` (reine Regeln für Zeilen, Auswahl, Chips, Beenden und Zusammenfassung)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ExerciseSwapUi.kt` (Composables: Chips, Hinweiszeilen, Frage-Dialog, Abschnitt im Beenden-Sheet)
  - `feature/workout/src/test/java/com/thrym/app/presentation/workout/ExerciseSwapRowsTest.kt`
  - `feature/workout/src/main/res/values/exercise_swap_strings.xml` und dieselbe Datei in `values-de/`, `values-fr/`, `values-es/`, `values-pt/`, `values-ru/`, `values-b+zh+Hans/`, `values-ja/`
  - `app/src/androidTest/java/com/thrym/app/presentation/navigation/ExerciseSwapFlowTest.kt`
- Modify:
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutUiState.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModel.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/SetDrafts.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutExerciseGroups.kt` (`sessionOrderRows`)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/SimpleWorkoutRules.kt` (`simpleBlockProgress`)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutCompletionScreen.kt` (Beenden-Sheet, `allPlannedSetsDone`, `takesPerformedValues`, `WorkoutPlanChangesSheet`, Zusammenfassungskarte)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutCompletionGlass.kt` (Zeile „statt A“)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutScreen.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutExerciseCard.kt` (`ExerciseCard`, `ExerciseCardHead`)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/SimpleExerciseCard.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/CardioExerciseCard.kt`
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/CardioEntries.kt` (Entwurfsschlüssel)
  - `feature/workout/src/main/java/com/thrym/app/presentation/workout/ExercisePickerSheet.kt`
- Test:
  - `feature/workout/src/test/java/com/thrym/app/presentation/workout/ExerciseSwapRowsTest.kt`
  - `app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt`
  - `app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt` (nur die aufzeichnenden Felder)
  - `app/src/androidTest/java/com/thrym/app/presentation/navigation/ExerciseSwapFlowTest.kt`

**Schnittstellen:**
- Consumes:
  - Aus der Aufgabe „:shared: Backup-Modell und ExerciseSwapRules“, Paket `com.thrym.shared.workout`:
    - `enum class ReplacementDecision { REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN }`
    - `data class ReplacementDecisionInput(val targetId: Long, val decision: ReplacementDecision)`
    - `ExerciseSwapRules.asksHistoryQuestion(viaAlternativeChip: Boolean, existingFreeSetsInSession: Boolean, hasCountedHistory: Boolean): Boolean`
    - `ExerciseSwapRules.decisionOptions(alreadyAlternativeInPlan: Boolean, isTrainingMaxOrPercentSlot: Boolean): List<ReplacementDecision>`
    - `ExerciseSwapRules.isTrainingMaxOrPercentSlot(scheme: String, setTargets: List<PlannedSet>): Boolean` (Überladung, siehe VERTRAGSPROBLEM 1)
  - Aus der Aufgabe „Android: Room 19, Domain und WorkoutRepository“:
    - Domain: `WorkoutSet.excludedFromExerciseHistory: Boolean = false`; `WorkoutPlanTarget.replacementExerciseId: Long? = null`, `.replacementCountsForHistory: Boolean? = null`, `.alternativeExerciseIds: List<Long> = emptyList()`; `PlanExercise.alternativeExerciseIds: List<Long> = emptyList()`
    - `WorkoutRepository.replaceExercise(sessionId: Long, targetId: Long, replacementExerciseId: Long?, countsForHistory: Boolean?)`
    - `WorkoutRepository.finishWorkout(sessionId: Long, decisions: List<ReplacementDecisionInput> = emptyList())`
    - `WorkoutRepository.restoreSet(set: WorkoutSet, intention: SetIntention = SetIntention.UNKNOWN): Long`
    - `WorkoutRepository.hasCountedHistory(exerciseId: Long): Boolean`
    - Dazu Implementierungen dieser Methoden in `FakeWorkoutRepository`. Die Room-Ebene filtert gekennzeichnete Sätze aus `getPreviousSessionDataForExercises` und `StatisticsRepository.getSetsForExerciseList`.
- Produces (von späteren Aufgaben, Doku und iOS-Parität genutzt):
  - In `ActiveWorkoutUiState.kt`:
    - `data class ReplacedSlotUi(val original: Exercise, val countsForHistory: Boolean, val priorSets: List<WorkoutSet>, val priorSlotCount: Int)`
    - `data class SwapChipUi(val exercise: Exercise, val backToOriginal: Boolean)`
    - `data class HistoryQuestionUi(val key: WorkoutExerciseKey.Planned, val exercise: Exercise)`
    - `data class ExerciseSwapUiState(val pickerFor: WorkoutExerciseKey.Planned? = null, val historyQuestion: HistoryQuestionUi? = null)`
    - `ExerciseWithSets` bekommt `replaced: ReplacedSlotUi? = null` und `swapChips: List<SwapChipUi> = emptyList()`
    - `ActiveWorkoutUiState.swap: ExerciseSwapUiState`
    - `WorkoutRetryDescriptor.FinishWorkout(discardEmptySession: Boolean, decisions: List<ReplacementDecisionInput> = emptyList())`
  - In `ExerciseSwapRows.kt`, alle `internal`:
    - `replacementTarget(slot: WorkoutPlanTarget, priorSets: List<WorkoutSet>): WorkoutPlanTarget`
    - `swapChips(target: WorkoutPlanTarget, exercisesById: Map<Long, Exercise>, blockedIds: Set<Long>): List<SwapChipUi>`
    - `List<ExerciseWithSets>.activeReplacementIds(): Set<Long>`
    - `List<ExerciseWithSets>.swapPickerOffer(key: WorkoutExerciseKey.Planned): SwapPickerOffer?` mit `data class SwapPickerOffer(val original: Exercise, val pinnedIds: List<Long>, val isOffered: (Exercise) -> Boolean)`
    - `ExerciseWithSets.plannedSlotCount(): Int`
    - `ExerciseWithSets.sessionSets: List<WorkoutSet>`
    - `List<ExerciseWithSets>.forSummary(): List<ExerciseWithSets>`
    - `replacedSlotChoices(rows: List<ExerciseWithSets>, plan: TrainingPlan?): List<ReplacedSlotChoice>` mit `data class ReplacedSlotChoice(val targetId: Long, val replacement: Exercise, val original: Exercise, val options: List<ReplacementDecision>)`
    - `createdExerciseHandling(singleSelection: Boolean, offered: Boolean): CreatedExerciseHandling?` mit `enum class CreatedExerciseHandling { SELECT_AND_CLOSE, TICK }`
  - `ActiveWorkoutViewModel`:
    - `openReplacePicker(key: WorkoutExerciseKey.Planned)`
    - `dismissReplacePicker()`
    - `pickReplacement(key: WorkoutExerciseKey.Planned, exercise: Exercise)`
    - `answerHistoryQuestion(countsForHistory: Boolean)`
    - `dismissHistoryQuestion()`
    - `swapToChip(key: WorkoutExerciseKey.Planned, exerciseId: Long?)`
    - `finishWorkout(decisions: List<ReplacementDecisionInput> = emptyList())`
  - `ExercisePickerSheet` bekommt die neuen Parameter `pinnedExerciseIds: List<Long> = emptyList()` und `newExerciseForm: (String) -> ExerciseForm = { ExerciseForm.new(it) }`.
  - Android-Strings in `feature/workout`: `workout_swap_action`, `workout_swap_instead_of`, `workout_swap_back_to`, `workout_swap_history_title`, `workout_swap_history_message`, `workout_swap_history_yes`, `workout_swap_history_no`, `workout_swap_not_counted`, Plural `workout_swap_prior_sets`, `workout_swap_finish_section`, `workout_swap_finish_row`, `workout_swap_decision_remember`, `workout_swap_decision_replace`, `workout_swap_decision_keep`, `workout_swap_replaces_cd`, `workout_swap_switch_to_cd`, `workout_swap_picker_alternatives`. Dazu kommt `workout_swap_failed` als Android-Fehlermeldung, die über den Vertrag hinausgeht.

Gradle-Präfix für alle Befehle:
`export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home; export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`

- [ ] **Schritt 1: Failing Test für die reinen Regeln schreiben**

  Neue Klasse `ExerciseSwapRowsTest`, Testnamen deutsch wie in `PlanSlotWeightPrefillTest`. Testdaten: A = `Exercise(id = 7, …, category = LANGHANTEL)`, B = `Exercise(id = 8, …, category = KURZHANTEL)`, C = `Exercise(id = 9, …, isArchived = true)`, D = `Exercise(id = 10, …)`, X = `Exercise(id = 11, …, category = CARDIO)`.

  - `replacementTarget zieht die Arbeitssaetze von A ab und leert Gewicht und Coach`
    - Slot `id = 41, sets = 3, reps = 8, weightKg = 100.0, config = RpeRir(8.0, 0.5, step), restSeconds = 90, supersetGroupId = 2`, Vorher-Sätze `[WARMUP, NORMAL]`.
    - `assertEquals(ProgressionTarget(2, 8, 0.0), derived.target)`
    - `assertEquals(ProgressionConfig.Manual(), derived.config)`
    - `assertEquals(90, derived.restSeconds)`, `assertEquals(2, derived.supersetGroupId)`, `assertEquals(41L, derived.id)`
  - `replacementTarget mit Satzvorgaben nimmt die offenen Eintraege nur mit Wiederholungen`
    - `setTargets = [PlannedSet("WARMUP", 10, 40.0), PlannedSet(reps = 8, weightKg = 100.0), PlannedSet(reps = 6, weightKg = 110.0, percent = 80.0, percentOfExerciseId = 7), PlannedSet(reps = 4, weightKg = 120.0, amrap = true)]`, Vorher-Sätze `[NORMAL]`.
    - `assertEquals(listOf(PlannedSet("WARMUP", 10), PlannedSet(reps = 6), PlannedSet(reps = 4)), derived.setTargets)`
    - `assertEquals(2, derived.target.sets)`
  - `replacementTarget behaelt das Cardio-Ziel`
    - `PlannedSet(reps = 0, cardio = CardioBlock(durationSeconds = 600))` zweimal, ein A-Block.
    - `assertEquals(listOf(PlannedSet(reps = 0, cardio = CardioBlock(durationSeconds = 600))), derived.setTargets)`
  - `replacementTarget ohne Saetze von A uebernimmt alle Saetze`: `derived.target.sets == 3`
  - `swapChips zeigt Alternativen ohne archivierte, ohne andere Art und ohne Ersatz an anderem Platz`
    - Target mit `alternativeExerciseIds = [8, 9, 10, 11, 8]`, `blockedIds = {10}`.
    - `assertEquals(listOf(8L), chips.map { it.exercise.id })`, alle mit `backToOriginal == false`
  - `swapChips auf ersetztem Platz beginnt mit Zurueck zu A und laesst B weg`
    - Target `exerciseId = 7`, `replacementExerciseId = 8`, Alternativen `[8, 10]`.
    - `assertEquals(listOf(7L to true, 10L to false), chips.map { it.exercise.id to it.backToOriginal })`
  - `swapPickerOffer bietet nur gleiche Art an und sperrt A, B und Ersatz anderswo`
    - Zeilen: Platz 41 (A→B), Platz 42 (D ersetzt durch Exercise 12), Zusatzzeile 13.
    - Für Platz 41: `isOffered(A) == false`, `isOffered(B) == false`, `isOffered(X) == false`, `isOffered(Exercise 12) == false`, `isOffered(Exercise 13) == true`
    - `pinnedIds == [10]` aus den Alternativen von 41, ohne B
  - `activeReplacementIds nennt nur aktuelle Ersatzuebungen`: `== setOf(8L, 12L)`
  - `plannedSlotCount zaehlt die Saetze von A mit`
    - Zeile mit `replaced.priorSlotCount = 1` und abgeleitetem Ziel `sets = 2` → `3`. Ohne Ersatz unverändert `loggingSlots().size`.
  - `forSummary teilt einen ersetzten Platz in A und B`
    - Ergebnis `[A-Zeile(planTarget = null, sets = priorSets, replaced = null), B-Zeile]`.
    - Ohne `priorSets` nur die B-Zeile. Nicht ersetzte Zeilen bleiben identisch.
  - `replacedSlotChoices nimmt den Plan beim Beenden`
    - Plan mit `PlanExercise(exerciseId = 7, orderIndex = 0, alternativeExerciseIds = [8])` → `options == [KEEP_PLAN, REPLACE_IN_PLAN]`
    - `plan = null` → `[REMEMBER_AS_ALTERNATIVE, REPLACE_IN_PLAN, KEEP_PLAN]`
    - Platz mit `config = TrainingMax(TM_CYCLE, step)` → `REPLACE_IN_PLAN !in options`
  - `sessionOrderRows laesst eine Uebung weg, die gerade Ersatz ist`
    - `sessionOrderRows(listOf(target41(replacement = 8)), listOf(B, D)).map { it.key } == listOf("planned-41", "adhoc-10")`
  - `Entwurf fuer B ohne Verlauf bleibt leer`
    - Zeile mit `replaced.countsForHistory = false`, `previousSession = null`, ohne B-Sätze.
    - `draft.entry.text == ""`, `draft.reps == ""`, `draft.repsPlaceholder == "8"`, `draft.weightSource == null`
  - `Entwurf fuer B mit Verlauf nimmt B's letztes Training, nie das Plangewicht`
    - `previousSession.sets = [40 kg × 8]`, Slot mit `weightKg = 100.0` → `draft.entry.text == "40"`, `draft.weightSource == LAST_WORKOUT`
    - Nach einem B-Satz mit 42.5 kg → `LAST_SET`
  - `createdExerciseHandling`
    - `(false, true) == TICK`
    - `(true, true) == SELECT_AND_CLOSE`
    - `(true, false) == null`

- [ ] **Schritt 2: Test laufen lassen (rot)**

  `./gradlew :feature:workout:testDebugUnitTest --tests 'com.thrym.app.presentation.workout.ExerciseSwapRowsTest'` → FAIL (Kompilierfehler: `replacementTarget`, `ReplacedSlotUi` usw. fehlen).

- [ ] **Schritt 3: Reine Regeln umsetzen**

  - `ActiveWorkoutUiState.kt`: die Typen aus „Produces“ anlegen. `ExerciseWithSets` bekommt `replaced` und `swapChips`, `ActiveWorkoutUiState` bekommt `swap`. `ActiveWorkoutChromeState` bekommt `swap: ExerciseSwapUiState = ExerciseSwapUiState()`.
  - `ExerciseSwapRows.kt`:
    - `replacementTarget`:
      - `workKinds = priorSets.filter { it.isLogged && it.setType.isCountedWorkSet }.map { it.setType.name }`
      - Mit `setTargets`: `open = setTargets.filterIndexed { i, _ -> PlannedSets.matchedIndices(setTargets, workKinds)[i] == null }.map { PlannedSet(kind = it.kind, reps = it.reps, cardio = it.cardio) }`, `target = ProgressionTarget(open.count { it.isWorkSet }, slot.target.reps, 0.0)`.
      - Ohne `setTargets`: `ProgressionTarget((slot.target.sets - workKinds.size).coerceAtLeast(0), slot.target.reps, 0.0)`.
      - `config = ProgressionConfig.Manual()`. Ein Deload wird nicht angewandt, B verhält sich wie eine Zusatzübung. Alle übrigen Felder bleiben, auch `id`, `restSeconds`, `supersetGroupId` und die Ersatzfelder.
    - `priorSlotCount = slot.loggingSlots().size - derived.loggingSlots().size`
    - `swapChips`:
      - Zuerst `SwapChipUi(original, true)`, falls `replacementExerciseId != null`.
      - Dann `alternativeExerciseIds.distinct()` mit Filter `!isArchived && id != exerciseId && id != replacementExerciseId && id !in blockedIds && category.isCardio == original.category.isCardio`.
    - `swapPickerOffer`:
      - `original = replaced?.original ?: exercise`
      - `isOffered = { it.category.isCardio == original.category.isCardio && it.id != original.id && it.id != row.exercise.id && it.id !in (activeReplacementIds() - row.exercise.id) }`
      - `pinnedIds = swapChips.filterNot { it.backToOriginal }.map { it.exercise.id }`
    - `plannedSlotCount() = (planTarget?.loggingSlots()?.size ?: 0) + (replaced?.priorSlotCount ?: 0)`
    - `sessionSets = replaced?.priorSets.orEmpty() + sets`
    - `forSummary`: siehe Test.
    - `replacedSlotChoices`:
      - `alreadyAlternative = plan?.exercises?.firstOrNull { it.orderIndex == slot.orderIndex && it.exerciseId == slot.exerciseId }?.alternativeExerciseIds?.contains(B) == true`
      - `options = ExerciseSwapRules.decisionOptions(alreadyAlternative, ExerciseSwapRules.isTrainingMaxOrPercentSlot(slot.config.scheme.name, slot.setTargets))`
      - `slot` ist hier `originalPlanTarget`.
  - `WorkoutExerciseGroups.kt`: `sessionOrderRows` filtert `addedExercises` gegen `targets.mapNotNullTo(HashSet()) { it.replacementExerciseId }`.
  - `SetDrafts.kt`: `planSlotDraft` verzweigt zuerst in `replacementSlotDraft`, wenn `replaced != null`.
    - Gewicht: `lastWorkSet?.weightKg` (LAST_SET), sonst `previousWorkoutWorkSetWeightKg(previousSession.sets)` über `SetLoad.prefillKg` (LAST_WORKOUT), sonst `null` mit leerem Feld.
    - Wiederholungen: `""`, wenn `!countsForHistory` und noch kein B-Satz da ist. Sonst `slot.reps`, wenn das abgeleitete Ziel `setTargets` hat, ansonsten `lastWorkSet?.reps ?: slot.reps`.
    - `repsPlaceholder = slot.reps`, `goal = null`
  - `SimpleWorkoutRules.simpleBlockProgress` rechnet `planned` mit `plannedSlotCount()`.
  - `WorkoutCompletionScreen.allPlannedSetsDone` nutzt ebenfalls `plannedSlotCount()`.

- [ ] **Schritt 4: Test laufen lassen (grün)**

  Derselbe Befehl wie in Schritt 2 → PASS. Danach `./gradlew :feature:workout:testDebugUnitTest` (die Modultests, wegen `sessionOrderRows`, `simpleBlockProgress` und `PlannedSetsDoneTest`) → PASS.

- [ ] **Schritt 5: Commit**

  `git add feature/workout/src/main/java/com/thrym/app/presentation/workout/ExerciseSwapRows.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutUiState.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/SetDrafts.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutExerciseGroups.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/SimpleWorkoutRules.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutCompletionScreen.kt feature/workout/src/test/java/com/thrym/app/presentation/workout/ExerciseSwapRowsTest.kt`

  Nachricht:
  ```
  Training: Regeln für ersetzte Plätze, Chips und Beenden-Auswahl

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

- [ ] **Schritt 6: Failing VM-Tests für Zeilenbildung, logSet und Rückgängig**

  `FakeWorkoutRepository` bekommt aufzeichnende Felder, sofern nicht vorhanden:
  - `val replaceExerciseCalls = mutableListOf<ReplaceCall>()` mit `data class ReplaceCall(val sessionId: Long, val targetId: Long, val exerciseId: Long?, val countsForHistory: Boolean?)`
  - `var failReplaceExercise = false`
  - `val finishDecisions = mutableListOf<List<ReplacementDecisionInput>>()`
  - `val restoredSets = mutableListOf<WorkoutSet>()`
  - `val countedHistoryExerciseIds = mutableSetOf<Long>()`, das `hasCountedHistory` beantwortet

  Neue Tests in `ActiveWorkoutViewModelTest`, aufgebaut mit `createSnapshotViewModel` und `snapshotTarget(...).copy(replacementExerciseId = 8, replacementCountsForHistory = true)`. A = `testExercise.copy(id = 7)`, B = `Exercise(id = 8, category = KURZHANTEL)`.
  - `ersetzter Platz zeigt B mit Vorher-Saetzen von A und B nicht als Zusatzzeile`
    - Sätze: `snapshotSet(1, 7, 41)` und `snapshotSet(2, 8, null)`.
    - `rows.map { it.key } == listOf(Planned(41))`, `row.exercise.id == 8`, `row.sets.map { it.id } == listOf(2L)`
    - `row.replaced!!.original.id == 7`, `row.replaced!!.priorSets.map { it.id } == listOf(1L)`
    - `row.planTarget!!.target == ProgressionTarget(2, 8, 0.0)`, `row.plannedSlotCount() == 3`, `row.openSlotCount() == 1`
    - `uiState.lastAddedExerciseKey == null`
  - `Vorbelegung fuer B faellt auf globalen Verlauf zurueck`
    - Abgeschlossene Session 50 ohne Plan, B-Satz 40 kg × 8, Plan-ID 3, `shareWeightHistoryAcrossContexts = false`.
    - `row.previousSession!!.lastWorkSetWeightKg == 40.0`
  - `zaehlt nicht laesst die Vorbelegung fuer B leer`: gleiche Daten, `replacementCountsForHistory = false` → `row.previousSession == null`
  - `Alternativen erscheinen als Chips`
    - Target 41 mit `alternativeExerciseIds = [8, 9]`, 9 archiviert.
    - `rows.single().swapChips.map { it.exercise.id } == listOf(8L)`
  - `Satzmarken zaehlen gekennzeichnete Saetze nicht`
    - `statsRepo.addExerciseSet` mit B 50 kg × 8 aus Session 99.
    - Freier B-Satz `id = 2`, 60 kg, `excludedFromExerciseHistory = true`.
    - `assertFalse(vm.setBadges.value.containsKey(2L))`
  - `logSet auf ersetztem Platz speichert B ohne Snapshot und nummeriert ab 1`
    - A-Satz `snapshotSet(1, 7, 41, setNumber = 1)`.
    - `vm.logSet(key = Planned(41), exerciseId = 8, reps = 8, weightKg = 20.0)`
    - `added.exerciseId == 8L`, `added.planTargetSnapshotId == null`, `added.setNumber == 1`
  - `Pausentimer eines ersetzten Platzes bleibt am Platzschluessel`
    - Target mit `sets = 3`, `restSeconds = 90`, ein A-Satz.
    - Ein B-Satz → `restTimers.getValue(Planned(41)).durationSeconds == 90`
    - Zweiter B-Satz (Plan erfüllt) → `Planned(41) !in restTimers`
  - `undoDeleteSet stellt ueber restoreSet mit Kennzeichen wieder her`
    - Freier B-Satz mit `excludedFromExerciseHistory = true`, `deleteSet(id)`, `undoDeleteSet()`.
    - `workoutRepo.restoredSets.single().excludedFromExerciseHistory == true`, `addSetCallCount` unverändert.

- [ ] **Schritt 7: Tests laufen lassen (rot)**

  `./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.workout.ActiveWorkoutViewModelTest'` → FAIL in den neuen Tests (z. B. `rows.map { it.key }` enthält `AdHoc(8)`, `planTargetSnapshotId == 41`, `restoredSets` leer).

- [ ] **Schritt 8: Zeilenbildung, logSet und Rückgängig umsetzen**

  In `ActiveWorkoutViewModel.kt`:
  - In der `exercisesWithSets`-Combine:
    - `activeReplacementIds = targets.mapNotNull { it.replacementExerciseId }`
    - `countedReplacementIds` = Ersatz-IDs mit `replacementCountsForHistory == true`
    - `getExercisesByIds` lädt zusätzlich Ersatz- und Alternativ-IDs.
    - `exerciseIds` für die Vorbelegung umfasst `countedReplacementIds`.
    - Fehlen davon Einträge im Scope-Ergebnis und ist der Scope nicht `Global`, folgt ein zweiter Aufruf `getPreviousSessionDataForExercises(sessionId, missing, PreviousSessionScope.Global)`. Ein Fehler darin wird wie heute mit `AppLogger.w` geloggt und ergibt `emptyMap()`.
  - Ersetzter Plan-Platz (`replacementExerciseId != null`):
    - `exercise = exercisesById[replacementExerciseId]`
    - `sets = sets.filter { it.planTargetSnapshotId == null && it.exerciseId == replacementExerciseId }`
    - `planTarget = replacementTarget(target, prior)`, `originalPlanTarget = target`, `part = null`, `trainingMaxOf = null`
    - `previousSession` nur bei `countsForHistory`, mit `lastWorkSetReachedTarget = false`
    - `replaced = ReplacedSlotUi(A, countsForHistory, prior, priorSlotCount)`, wobei `prior` die Sätze mit `planTargetSnapshotId == target.id` sind
    - `swapChips = swapChips(target, exercisesById, activeReplacementIds - replacementExerciseId)`
  - Nicht ersetzte Plätze bekommen `swapChips(target, exercisesById, activeReplacementIds.toSet())`.
  - `adHocRows` filtert `id !in activeReplacementIds`. `lastAddedExerciseKey` nimmt das letzte hinzugefügte Element, das nicht gerade Ersatz ist.
  - `observeExerciseReconciliation` bleibt unverändert. B landet in `addedExercises` und erscheint nach „Zurück zu A“ oder einem Weitertausch automatisch wieder als Zusatzübung mit seinen Sätzen.
  - `setBadges` gruppiert Paare `(Übung, Sätze)`: `row.exercise to row.sets` und `replaced.original to replaced.priorSets`. `current` lässt Sätze mit `excludedFromExerciseHistory` aus.
  - `logSet`:
    - Für `Planned` mit Ersatz: `require(exerciseId == target.replacementExerciseId)`, `persistedSets` = freie Sätze mit `exerciseId == replacementExerciseId`, `planTargetSnapshotId = null`.
    - `isPlannedExerciseComplete(planTarget = replacementTarget(target, priorSets), deloadMode = null, …)`
    - Pause über `target.restSeconds`, Timer-Schlüssel bleibt `key`.
  - `effectiveIntensitySystem` ignoriert ein Target mit Ersatz.
  - `undoDeleteSet` ruft `workoutRepository.restoreSet(set.copy(id = 0), intention)` statt `addSet`.

- [ ] **Schritt 9: Tests laufen lassen (grün)**

  Befehl wie in Schritt 7 → PASS, auch alle bestehenden Tests der Klasse.

- [ ] **Schritt 10: Commit**

  `git add feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModel.kt app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt app/src/test/java/com/thrym/app/fakes/FakeWorkoutRepository.kt`

  Nachricht:
  ```
  Training: ersetzter Platz zeigt B, Vorher-Sätze von A und eigene Satznummern

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

- [ ] **Schritt 11: Failing VM-Tests für Tausch, Frage, Chips und Beenden**

  - `Auswahl einer Uebung mit Verlauf stellt die Frage und tauscht erst nach der Antwort`
    - `countedHistoryExerciseIds += 8`, `openReplacePicker(Planned(41))` → `uiState.swap.pickerFor == Planned(41)`
    - `pickReplacement(Planned(41), B)` → `swap.pickerFor == null`, `swap.historyQuestion == HistoryQuestionUi(Planned(41), B)`, `replaceExerciseCalls.isEmpty()`
    - `answerHistoryQuestion(false)` → `replaceExerciseCalls == listOf(ReplaceCall(1, 41, 8, false))`, `historyQuestion == null`
  - `Frage abbrechen tauscht nicht`: `dismissHistoryQuestion()` → `replaceExerciseCalls.isEmpty()`
  - `Auswahl ohne Verlauf tauscht sofort und zaehlt` → `[ReplaceCall(1, 41, 8, true)]`, keine Frage
  - `B mit freien Saetzen in dieser Session fragt nicht`: freier B-Satz plus `countedHistoryExerciseIds += 8` → keine Frage, `[ReplaceCall(1, 41, 8, true)]`
  - `Chip tauscht ohne Frage und Zurueck zu A hebt den Ersatz auf`
    - `swapToChip(Planned(41), 8)`, dann `swapToChip(Planned(41), null)`
    - `== listOf(ReplaceCall(1, 41, 8, true), ReplaceCall(1, 41, null, null))`
  - `Fehler beim Tausch zeigt Meldung`: `failReplaceExercise = true` → `uiState.error!!.message.startsWith(TestUiStrings.get(UxR.string.workout_swap_failed, "").trim())`
  - `finishWorkout gibt die Entscheidungen an das Repository und beim Wiederholen erneut`
    - `failFinishWorkout = true`, `finishWorkout(listOf(ReplacementDecisionInput(41, REMEMBER_AS_ALTERNATIVE)))`
    - `failFinishWorkout = false`, `retryLastError()`
    - `finishDecisions.last() == listOf(ReplacementDecisionInput(41, REMEMBER_AS_ALTERNATIVE))`

- [ ] **Schritt 12: Tests laufen lassen (rot)**

  Befehl wie in Schritt 7 → FAIL (Methoden fehlen).

- [ ] **Schritt 13: Tausch-Aktionen und Beenden mit Entscheidungen umsetzen**

  - `private val swapState = MutableStateFlow(ExerciseSwapUiState())` kommt als fünfter Fluss in die `chromeState`-Combine und von dort nach `uiState.swap`.
  - `openReplacePicker(key)` setzt `pickerFor`. `dismissReplacePicker()` setzt es auf `null`.
  - `pickReplacement(key, exercise)`:
    - Schließt die Auswahl.
    - `freeSets = sessionSets.value.any { it.exerciseId == exercise.id && it.planTargetSnapshotId == null }`
    - `counted = runCatching { workoutRepository.hasCountedHistory(exercise.id) }`; bei einem Fehler `AppLogger.w` und `true`. Lieber einmal zu oft fragen als still zählen.
    - Liefert `ExerciseSwapRules.asksHistoryQuestion(false, freeSets, counted)` true, wird `historyQuestion` gesetzt. Sonst `replace(key, exercise.id, true)`.
  - `answerHistoryQuestion(c)` ruft `replace(q.key, q.exercise.id, c)` auf. `dismissHistoryQuestion()` setzt nur zurück.
  - `swapToChip(key, id)` ruft `replace(key, id, if (id == null) null else true)` auf, immer ohne Frage.
  - `private fun replace(key, exerciseId, counts)`:
    - Läuft unter `mutationMutex`, nur wenn `sessionIsMutable()`, und ruft `workoutRepository.replaceExercise(sessionId, key.snapshotId, exerciseId, counts)` auf.
    - Danach `_events.emit(WorkoutEvent.ExerciseFocus(key, name der neuen Übung, added = false))`, damit TalkBack den Namen hört und die Karte aktiv wird.
    - Im Fehlerfall `setError(strings.get(UxR.string.workout_swap_failed, e.toUserDetail(strings)))` ohne Retry.
    - Pausentimer- und Aufklappschlüssel bleiben `planned-<id>`.
  - `finishWorkout(decisions)` ruft `workoutRepository.finishWorkout(sessionId, decisions)` auf. `WorkoutRetryDescriptor.FinishWorkout` trägt `decisions`, und `retryLastError` gibt sie weiter. Der Weg über die leere Session bleibt unverändert.
  - Für den Test-Build kommen die acht `exercise_swap_strings.xml` schon jetzt mit allen Texten aus Schritt 16 dazu, sonst fehlt `workout_swap_failed`.

- [ ] **Schritt 14: Tests laufen lassen (grün)**

  Befehl wie in Schritt 7 → PASS.

- [ ] **Schritt 15: Commit**

  `git add feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModel.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutUiState.kt app/src/test/java/com/thrym/app/presentation/workout/ActiveWorkoutViewModelTest.kt feature/workout/src/main/res/values/exercise_swap_strings.xml feature/workout/src/main/res/values-de/exercise_swap_strings.xml feature/workout/src/main/res/values-fr/exercise_swap_strings.xml feature/workout/src/main/res/values-es/exercise_swap_strings.xml feature/workout/src/main/res/values-pt/exercise_swap_strings.xml feature/workout/src/main/res/values-ru/exercise_swap_strings.xml feature/workout/src/main/res/values-b+zh+Hans/exercise_swap_strings.xml feature/workout/src/main/res/values-ja/exercise_swap_strings.xml`

  Nachricht:
  ```
  Training: Übung ersetzen, Verlaufsfrage, Chips und Entscheidungen beim Beenden

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

- [ ] **Schritt 16: Texte in allen acht Sprachen (Inhalt der Dateien aus Schritt 13)**

  Englisch und Deutsch nach Vertrag. Plural `workout_swap_prior_sets` mit den Kategorien je Sprache: en/de `one`/`other`; fr/es/pt `one`/`many`/`other` (`many` wie `other`); ru `one`/`few`/`many`/`other` (`other` wie `few`); zh/ja nur `other`. Die Terminologie folgt dem Glossar (Übung, Satz, Training, Plan). Für „Alternative“ und „Verlauf“ gelten die Wörter unten, die die Plan-Editor-Aufgabe übernimmt.

  | Schlüssel | de | en | fr | es | pt | ru | zh-Hans | ja |
  |---|---|---|---|---|---|---|---|---|
  | `workout_swap_action` | Übung ersetzen | Replace exercise | Remplacer l’exercice | Reemplazar ejercicio | Substituir exercício | Заменить упражнение | 替换动作 | 種目を置き換える |
  | `workout_swap_instead_of` | statt %s | instead of %s | au lieu de %s | en lugar de %s | em vez de %s | вместо %s | 代替 %s | %s の代わり |
  | `workout_swap_back_to` | Zurück zu %s | Back to %s | Revenir à %s | Volver a %s | Voltar para %s | Вернуться к %s | 返回 %s | %s に戻す |
  | `workout_swap_history_title` | Verlauf von %s übernehmen? | Use your %s history? | Reprendre l’historique de %s ? | ¿Usar el historial de %s? | Usar o histórico de %s? | Использовать историю %s? | 沿用 %s 的历史记录？ | %s の履歴を使いますか？ |
  | `workout_swap_history_message` | Du hast %s schon trainiert. Soll dieses Training zu seinem Verlauf zählen? | You’ve trained %s before. Should this workout count toward its history? | Tu as déjà fait %s. Cette séance doit-elle compter dans son historique ? | Ya has entrenado %s. ¿Debe contar este entrenamiento para su historial? | Você já treinou %s. Este treino deve contar para o histórico dele? | Ты уже выполнял %s. Засчитать эту тренировку в его историю? | 你之前练过 %s。这次训练要计入它的历史记录吗？ | %s は以前にトレーニングしたことがあります。このトレーニングをその履歴に含めますか？ |
  | `workout_swap_history_yes` | Ja, Werte übernehmen | Yes, use my numbers | Oui, reprendre mes valeurs | Sí, usar mis valores | Sim, usar meus valores | Да, использовать мои значения | 是，沿用我的数值 | はい、記録を使います |
  | `workout_swap_history_no` | Nein, getrennt halten | No, keep it separate | Non, garder à part | No, mantenerlo aparte | Não, manter separado | Нет, держать отдельно | 否，单独记录 | いいえ、別にします |
  | `workout_swap_not_counted` | Zählt nicht zum Verlauf von %s | Doesn’t count toward %s history | Ne compte pas dans l’historique de %s | No cuenta para el historial de %s | Não conta para o histórico de %s | Не засчитывается в историю %s | 不计入 %s 的历史记录 | %s の履歴には含まれません |
  | `workout_swap_prior_sets` (Plural, `%1$s` Übung, `%2$d` Zahl) | Vorher: %1$s · %2$d Satz / Sätze | Before: %1$s · %2$d set / sets | Avant : %1$s · %2$d série / séries | Antes: %1$s · %2$d serie / series | Antes: %1$s · %2$d série / séries | Ранее: %1$s · %2$d подход / подхода / подходов | 之前：%1$s · %2$d 组 | 置き換え前：%1$s · %2$d セット |
  | `workout_swap_finish_section` | Ersetzte Übungen | Replaced exercises | Exercices remplacés | Ejercicios reemplazados | Exercícios substituídos | Заменённые упражнения | 已替换的动作 | 置き換えた種目 |
  | `workout_swap_finish_row` | %1$s statt %2$s | %1$s instead of %2$s | %1$s au lieu de %2$s | %1$s en lugar de %2$s | %1$s em vez de %2$s | %1$s вместо %2$s | %1$s 代替 %2$s | %2$s の代わりに %1$s |
  | `workout_swap_decision_remember` | Als Alternative merken | Save as alternative | Garder comme alternative | Guardar como alternativa | Salvar como alternativa | Запомнить как альтернативу | 保存为备选 | 代替種目として保存 |
  | `workout_swap_decision_replace` | %2$s durch %1$s ersetzen | Replace %2$s with %1$s | Remplacer %2$s par %1$s | Reemplazar %2$s por %1$s | Substituir %2$s por %1$s | Заменить %2$s на %1$s | 用 %1$s 替换 %2$s | %2$s を %1$s に置き換える |
  | `workout_swap_decision_keep` | Nicht ändern | Keep plan | Ne pas modifier | No cambiar | Não alterar | Не менять | 不更改 | プランを変更しない |
  | `workout_swap_replaces_cd` | %1$s, ersetzt %2$s | %1$s, replaces %2$s | %1$s, remplace %2$s | %1$s, reemplaza a %2$s | %1$s, substitui %2$s | %1$s, заменяет %2$s | %1$s，替换 %2$s | %1$s、%2$s の代わり |
  | `workout_swap_switch_to_cd` | Zu %s wechseln | Switch to %s | Passer à %s | Cambiar a %s | Mudar para %s | Перейти к %s | 切换到 %s | %s に切り替える |
  | `workout_swap_picker_alternatives` | Alternativen | Alternatives | Alternatives | Alternativas | Alternativas | Альтернативы | 备选动作 | 代替種目 |
  | `workout_swap_failed` | Übung konnte nicht ersetzt werden: %s | Couldn’t replace the exercise: %s | Impossible de remplacer l’exercice : %s | No se pudo reemplazar el ejercicio: %s | Não foi possível substituir o exercício: %s | Не удалось заменить упражнение: %s | 无法替换动作：%s | 種目を置き換えられませんでした：%s |

  Prüfen:
  - `python3 .github/scripts/check-translations.py --platform android` → OK
  - `./gradlew :feature:workout:lintDebug` → kein `MissingTranslation`

- [ ] **Schritt 17: Oberfläche umsetzen und bauen**

  - **`ExercisePickerSheet`**:
    - Neue Parameter `pinnedExerciseIds` und `newExerciseForm`.
    - Bei leerer Suche und dem Filter „Alle“ steht ganz oben der Abschnitt `workout_swap_picker_alternatives` mit `pinnedExerciseIds.mapNotNull(activeById)`. Die Liste respektiert `isOffered`.
    - `openCreateDialog` nutzt `newExerciseForm(name)`.
    - `onSuccess` des Anlegens:
      - `SELECT_AND_CLOSE` → `onExerciseSelected(exercise); onDismiss()`
      - `TICK` → wie heute anhaken
      - `null` → nur den Dialog schließen
      - Gewählt wird mit `createdExerciseHandling(singleSelection, isOffered(exercise))`.
  - **`ActiveWorkoutScreen`**:
    - Ist `state.swap.pickerFor != null`, öffnet `ExercisePickerSheet` mit diesen Argumenten:
      - `singleSelection = true`, `allowCreateCustomExercise = true`
      - `isOffered` und `pinnedExerciseIds` aus `state.exercisesWithSets.swapPickerOffer(key)`
      - `newExerciseForm = { ExerciseForm.new(it).copy(category = original.category, primaryMuscleGroup = original.primaryMuscleGroup) }`
      - `onExerciseSelected = { viewModel.pickReplacement(key, it) }`, `onDismiss = viewModel::dismissReplacePicker`, `onCreationError = viewModel::reportPickerError`
    - Der Auswähler für „Übung hinzufügen“ bekommt `isOffered = { it.id !in state.exercisesWithSets.activeReplacementIds() }`.
    - Ist `state.swap.historyQuestion != null`, erscheint `HistoryQuestionDialog`:
      - Titel `workout_swap_history_title(B)`, Text `workout_swap_history_message(B)`
      - Bestätigen `workout_swap_history_yes` → `answerHistoryQuestion(true)`
      - Ablehnen `workout_swap_history_no` → `answerHistoryQuestion(false)`
      - Außerhalb tippen → `dismissHistoryQuestion()`
    - Planned-Zeilen bekommen `swap = ExerciseSwapCardInput(onReplace = { viewModel.openReplacePicker(key) }, onSwapTo = { viewModel.swapToChip(key, it) })`, Zusatzzeilen `null`.
    - Innerhalb von `key(expansionKey)` wird `ExerciseCard` zusätzlich in `key(exerciseWithSets.exercise.id)` gelegt. So landen getippte Werte von A nicht bei B, und Aufklapp- und Timer-Schlüssel bleiben.
    - `WorkoutCompletionScreen(rows = state.exercisesWithSets.forSummary(), …)`
    - `WorkoutFinishSheet(rows, planId = activeSession?.planId, …, onFinish = viewModel::finishWorkout)`
    - Zeile 549 und Zeile 976 rechnen `plannedSetCount` mit `plannedSlotCount()`.
  - **`ExerciseCard` und `ExerciseCardHead`**:
    - Neuer Parameter `swap: ExerciseSwapCardInput? = null`, durchgereicht an Simple- und Cardio-Karte.
    - `ExerciseCardHead` bekommt `replacedName: String? = null`. Darunter steht klein `workout_swap_instead_of(A)`, und der Namens-Text trägt `semantics { contentDescription = workout_swap_replaces_cd(B, A) }`.
    - `ExerciseCardHead` bekommt außerdem `menuItems: List<ExerciseMenuItem> = emptyList()`. Sind Einträge da, steht `ExerciseMenu(name, moveControls = null, menuItems)` vor dem Aufklapp-Pfeil, unabhängig von `expanded` und `moveControls`, also auch in Supersätzen.
    - Der Menüeintrag ist `workout_swap_action`, aktiv bei `!isLogging`.
    - Unter Ziel und Schema stehen `ReplacedSlotNotes(row)` und `SwapChipsRow(row.swapChips, enabled = !isLogging, onSwap = swap::onSwapTo)`.
  - **`SimpleExerciseCard`**:
    - `ExerciseMenu`-Eintrag `workout_swap_action`.
    - Titel mit derselben Semantik und der Zeile „statt A“, danach `ReplacedSlotNotes` und `SwapChipsRow`.
    - Der Entwurfsschlüssel `exerciseKey` wird `"${stableListKey}-${exercise.id}"`.
  - **`CardioExerciseCard`**: in der einfachen Ansicht `ExerciseMenu` plus `workout_swap_action`, in der ausführlichen `ExerciseCardHead(menuItems, replacedName)`. Chips und Hinweise stehen unter `CardioTargetLines`.
  - **`CardioEntries.key`**: `"${row.key.stableListKey()}-${row.exercise.id}-$unitSystem"`
  - **`ExerciseSwapUi.kt`**:
    - `ReplacedSlotNotes`: Ist `!countsForHistory`, steht dort `workout_swap_not_counted(B)` in `onSurfaceVariant`. Gibt es `priorSets`, folgt die Plural-Zeile `workout_swap_prior_sets(A, n)` mit `n = priorSets.count { isLogged }`.
    - `SwapChipsRow`: `FlowRow` aus `AssistChip`. Der Chip für A zeigt `workout_swap_back_to(A)`, die übrigen zeigen den Namen mit `contentDescription = workout_swap_switch_to_cd(name)`. Mindesthöhe 48 dp, `ThrymInteractiveColors`.
    - `ReplacedExercisesSection(choices, selected, onSelect)`: Überschrift `workout_swap_finish_section`, je Platz `workout_swap_finish_row(B, A)` und Optionen als `Modifier.selectable(role = Role.RadioButton)` mit RadioButton (Muster wie `WorkoutPlanChangesSheet`):
      - `REMEMBER_AS_ALTERNATIVE` → `workout_swap_decision_remember`
      - `REPLACE_IN_PLAN` → `workout_swap_decision_replace(B, A)`
      - `KEEP_PLAN` → `workout_swap_decision_keep`
  - **`WorkoutFinishSheet`**:
    - Neue Parameter `planId: Long?`, `onFinish: (List<ReplacementDecisionInput>) -> Unit` und `planRepository: TrainingPlanRepository = koinInject()`.
    - Den Plan lädt `produceState`, ein Fehler geht über `AppLogger.w` und ergibt `null`.
    - `choices = replacedSlotChoices(rows, plan)`, Auswahl `rememberSaveable` als `Map<Long, String>` (enum name), Standard `options.first()`.
    - Solange es `choices` gibt und der Plan noch lädt, sind beide Beenden-Knöpfe deaktiviert.
    - `planned` und `confirmed` rechnen mit `plannedSlotCount()` und `sessionSets`.
    - `onFinish(choices.map { ReplacementDecisionInput(it.targetId, selected) })`
  - **Zusammenfassung**:
    - `takesPerformedValues` verlangt `replaced == null`. `WorkoutPlanChangesSheet` filtert `it.replaced == null` vor `takesPerformedValues`, Vorschau und `followUps` lassen ersetzte Plätze also aus.
    - Die Zusammenfassungskarten in `WorkoutCompletionScreen` und `WorkoutCompletionGlass` zeigen bei `replaced != null` unter dem Namen `workout_swap_instead_of(A)`.

  Bauen und prüfen:
  - `./gradlew :feature:workout:assembleDebug :feature:workout:lintDebug :app:assembleDebug` → BUILD SUCCESSFUL
  - `./gradlew :feature:workout:testDebugUnitTest :app:testDebugUnitTest --tests 'com.thrym.app.presentation.workout.*'` → PASS

- [ ] **Schritt 18: Commit**

  `git add feature/workout/src/main/java/com/thrym/app/presentation/workout/ExerciseSwapUi.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/ExercisePickerSheet.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/ActiveWorkoutScreen.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutExerciseCard.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/SimpleExerciseCard.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/CardioExerciseCard.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/CardioEntries.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutCompletionScreen.kt feature/workout/src/main/java/com/thrym/app/presentation/workout/WorkoutCompletionGlass.kt`

  Nachricht:
  ```
  Training: Menü „Übung ersetzen“, Alternativ-Chips und Abschnitt „Ersetzte Übungen“

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

- [ ] **Schritt 19: Failing Instrumentation-Test schreiben**

  `ExerciseSwapFlowTest`, aufgebaut wie `AddedExerciseFocusFlowTest`:
  - In `@Before`: `clearAllTables()` und DataStore leeren.
  - Texte nur über `getString` bzw. `getQuantityString`.
  - `setContent` einmal mit `val route = mutableStateOf(sessionId)` und `key(route.value) { ThrymNavHost(…, Screen.ActiveWorkout.createRoute(route.value, planId)) }`.

  Testfall `replaceLogFinishRememberAndNextStartShowsChip`:
  - Daten: A „Tausch Bank“ (LANGHANTEL) und B „Tausch Kurzhantel“ (KURZHANTEL) über `addCustomExercise`. Plan mit `PlanExercise(A, orderIndex = 0, targetSets = 2, targetReps = 8, targetWeightKg = 60.0)`, dann `startWorkout`.
  - Klick auf `hasContentDescription(text(WorkoutR.string.workout_simple_more_cd, A))`, dann `text(WorkoutR.string.workout_swap_action)`, dann `hasText(B) and hasAnyAncestor(isDialog())`.
  - Erwartet: kein Dialog `workout_swap_history_title(B)`, aber `hasContentDescription(text(workout_swap_replaces_cd, B, A))` und `text(workout_swap_instead_of, A)`.
  - Eingabe „20“ und „8“, `Espresso.closeSoftKeyboard()`, Klick auf `text(R.string.workout_log_set_button_short, 1)`.
  - Assert: `set.exerciseId == bId`, `set.planTargetSnapshotId == null`, `set.setNumber == 1`, `!set.excludedFromExerciseHistory`.
  - Klick auf `text(R.string.workout_finish_action)`. Erwartet: `text(workout_swap_finish_section)`, `text(workout_swap_finish_row, B, A)` und `hasText(text(workout_swap_decision_remember)) and isSelected()`.
  - Klick auf `text(R.string.workout_finish_confirm_partial)` (aktiv abwarten).
  - Warten bis `getSessionById(sessionId)?.endTime != null`, dann `plans.getPlanById(planId)!!.exercises.single().alternativeExerciseIds == listOf(bId)`.
  - `route.value = workouts().startWorkout("Tausch", planId)`. Chip `hasContentDescription(text(workout_swap_switch_to_cd, B))` abwarten und klicken.
  - Erwartet: kein Dialog `workout_swap_history_title(B)`, `text(workout_swap_instead_of, A)` sichtbar und `progression.observeTargetsForSession(second).first().single().replacementExerciseId == bId`.

  Testfall `replaceWithExerciseCreatedFromSearch`:
  - Menü → `workout_swap_action` → Suchfeld (`hasSetTextAction() and hasAnyAncestor(isDialog())`) mit „Tausch Neu“.
  - Scrollen bis `text(R.string.exercise_create_from_search, name)` mit Klickaktion, klicken, dann `text(R.string.common_create)` (aktiv abwarten).
  - Erwartet: `count(isDialog()) == 0` und `text(workout_swap_instead_of, A)`.
  - Die neue Übung hat Kategorie LANGHANTEL und ist `replacementExerciseId` des Snapshots.

  Ohne die Umsetzung aus Schritt 17 würde der Test bei `workout_swap_action` hängen. Mit Umsetzung soll er laufen, deshalb wird er vor Schritt 20 einmal gegen den Stand ohne Schritt 17 geprüft (`git stash push -m "swap-ui-check"` nur nach den Worktree-Regeln) oder direkt ausgeführt.

  Befehl: `./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.presentation.navigation.ExerciseSwapFlowTest`. Erwartet ohne Schritt 17: FAIL mit ComposeTimeoutException bei `workout_swap_action`.

- [ ] **Schritt 20: Instrumentation-Test grün und Animationen aus**

  Auf dem Emulator vorher die drei `*_animation_scale` per `adb shell settings put global … 0` abschalten (CI-Parität). Gleicher Befehl wie in Schritt 19 → PASS mit beiden Tests. `.github/scripts/guard-zero-tests.py` bleibt unverändert, Flow-Tests stehen nicht in `EXPECTED_TEST_CLASSES`.

- [ ] **Schritt 21: Commit**

  `git add app/src/androidTest/java/com/thrym/app/presentation/navigation/ExerciseSwapFlowTest.kt`

  Nachricht:
  ```
  UI-Test: ersetzen, loggen, als Alternative merken, Chip beim nächsten Start

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  ```

**Nicht in dieser Aufgabe:**
- `ExerciseSwapRules`, Backup-Felder, die Überladung `isTrainingMaxOrPercentSlot(scheme, setTargets)` und Store-Regeln → Aufgabe „:shared: Backup-Modell, ExerciseSwapRules und Validator“ bzw. „:shared: Store-Befehle“.
- Room 19, Migration, Domain-Felder, die vier `WorkoutRepository`-Methoden mit Ableitung des Kennzeichens, Anwenden der Entscheidungen in der Transaktion von `finishWorkout` sowie deren Fake-Implementierungen → Aufgabe „Android: Room 19, Domain und WorkoutRepository“.
- Filter `excludedFromExerciseHistory = 0` in DAO, Statistik, `recalculatePersonalRecords` und Vorbelegung → Aufgabe „Android: Historienfilter“.
- Ersetzte Plätze in Progression, Trainingsmaximum, Bereitschaft und `applyPerformedSetTargets` (DAO-Seite) überspringen → Aufgabe „Android: Progression und Planänderungen überspringen ersetzte Plätze“.
- Alternativen im Plan-Editor inklusive „Alternative hinzufügen“, „Archiviert“ und „Alternative %s entfernen“, `isExerciseReferenced` → Aufgabe „Android: Plan-Editor Alternativen“.
- Alles in Swift und `Localizable.xcstrings`, auch die Regel aus VERTRAGSPROBLEM 2 → Aufgaben „iOS: …“.
- `docs/features/uebung-ersetzen.md`, `docs/features/einfache-trainingsansicht.md`, `docs/features/cardio.md`, Glossarzeilen für „Alternative“, „ersetzen“ und „Verlauf“ in `docs/uebersetzungen.md`, `CHANGELOG.md` und beide READMEs → Aufgabe „Doku und CHANGELOG“.

---

### Aufgabe 8: Android Plan-Editor: Alternativen

**Dateien:**
- Create: `feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanAlternatives.kt` (Composable für den Bereich „Alternativen“)
- Create: `feature/plans/src/main/res/values/plan_alternative_strings.xml`, dazu dieselbe Datei in `values-de/`, `values-fr/`, `values-es/`, `values-pt/`, `values-ru/`, `values-b+zh+Hans/` und `values-ja/`
- Create: `app/src/androidTest/java/com/thrym/app/presentation/plans/PlanAlternativesFlowTest.kt`
- Modify: `feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanEditorViewModel.kt`
- Modify: `feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanEditorScreen.kt`
- Test: `app/src/test/java/com/thrym/app/presentation/plans/PlanEditorViewModelTest.kt`

**Schnittstellen:**
- Consumes:
  - Aus der Android-Datenaufgabe (Room 19, Domain, Mapper):
    - `PlanExercise.alternativeExerciseIds: List<Long> = emptyList()` (core/model)
    - `PlanExerciseEntity.alternativeExerciseIdsJson`, über den Mapper in `TrainingPlanRepository.savePlan` und `getPlanById` mit Hin- und Rückweg
    - `ExerciseDao.isExerciseReferenced` zählt Alternativen. Deshalb archiviert `deleteCustomExercise` eine Übung, die irgendwo Alternative ist; der androidTest baut darauf.
  - Vorhanden und unverändert:
    - `ExerciseRepository.getExercisesByIds(ids)`. Die Abfrage `SELECT * FROM exercises WHERE id IN (:ids)` liefert archivierte Übungen mit.
    - `ExercisePickerSheet(onDismiss, onExerciseSelected, allowCreateCustomExercise, onCreationError, singleSelection = false, isOffered, offersCardio, onExercisesSelected)` aus feature/workout
- Produces (in `PlanEditorViewModel.kt`, alle public):
  - `data class PlanAlternativeUi(val exerciseId: Long, val exercise: Exercise?)` mit `val isArchived: Boolean get() = exercise?.isArchived == true`
  - `fun PlanExerciseUi.offersAsAlternative(candidate: Exercise): Boolean`
  - `fun PlanEditorUiState.alternativesOf(row: PlanExerciseUi): List<PlanAlternativeUi>`
  - `PlanEditorUiState.alternativePickerFor: Int? = null`
  - `PlanEditorUiState.alternativeExercises: Map<Long, Exercise> = emptyMap()`
  - `PlanEditorViewModel.showAlternativePicker(index: Int)`, `dismissAlternativePicker()`, `addAlternatives(index: Int, exercises: List<Exercise>)`, `removeAlternative(index: Int, exerciseId: Long)`
  - String-Schlüssel (`com.thrym.feature.plans.R`): `plan_alternatives_title`, `plan_alternatives_add_cd`, `plan_alternative_archived`, `plan_alternative_remove_cd`

`PlanExerciseUi` trägt die Alternativen über `planExercise.alternativeExerciseIds`. Das ist die einzige Quelle der Wahrheit, es gibt kein zweites Feld. Damit wandern sie mit `moveUp`/`moveDown`/`removeExercise`/`normalizeExercises`. Sie überleben auch `createPlanExerciseUi` (`copy`) und gehen unverändert in `savePlan` (`exercisesWithTargets.map { it.planExercise }`).

Gemeinsam für alle Gradle-Schritte:
```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
```

- [ ] **Schritt 1: Fehlschlagende VM-Tests für Hinzufügen und Ausschlüsse schreiben**

  In `PlanEditorViewModelTest` kommen neue Fixtures dazu:
  ```kotlin
  private val dumbbellPress = Exercise(id = 3L, name = "Kurzhantel-Bankdrücken", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.KURZHANTEL)
  private val machinePress = Exercise(id = 4L, name = "Maschinen-Brustpresse", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE)
  private val archivedPress = Exercise(id = 5L, name = "Alte Presse", primaryMuscleGroup = MuscleGroup.BRUST, category = ExerciseCategory.MASCHINE, isArchived = true)
  ```
  Sie werden im Test per `fakeExerciseRepo.addExercise(...)` registriert. `jogging` (id 60, CARDIO) gibt es schon.

  Die Testnamen sind englisch in Backticks, wie im Rest der Datei:
  - `` `alternatives are appended in picking order without duplicates` ``:
    ```kotlin
    vm.addExercise(mockExercise1)
    vm.showAlternativePicker(0)
    assertEquals(0, vm.uiState.value.alternativePickerFor)
    vm.addAlternatives(0, listOf(dumbbellPress, machinePress, dumbbellPress))
    assertEquals(listOf(3L, 4L), vm.uiState.value.exercises[0].planExercise.alternativeExerciseIds)
    vm.addAlternatives(0, listOf(machinePress, dumbbellPress))   // beide schon da
    assertEquals(listOf(3L, 4L), vm.uiState.value.exercises[0].planExercise.alternativeExerciseIds)
    assertNull(vm.uiState.value.alternativePickerFor)
    assertTrue(vm.uiState.value.hasUnsavedChanges)
    assertEquals(dumbbellPress, vm.uiState.value.alternativeExercises[3L])
    ```
  - `` `the exercise itself, another kind and archived exercises are never alternatives` ``:
    ```kotlin
    vm.addAlternatives(0, listOf(mockExercise1, jogging, archivedPress, dumbbellPress))
    assertEquals(listOf(3L), vm.uiState.value.exercises[0].planExercise.alternativeExerciseIds)
    ```
    Dazu eine Cardio-Zeile (`addExercise(jogging)`, Index 1): `addAlternatives(1, listOf(mockExercise1))` lässt die Liste leer.
  - `` `offersAsAlternative excludes self, other kind, archived and existing alternatives` ``:
    ```kotlin
    val row = vm.uiState.value.exercises[0]   // mockExercise1, Alternative [3]
    assertFalse(row.offersAsAlternative(mockExercise1))
    assertFalse(row.offersAsAlternative(jogging))
    assertFalse(row.offersAsAlternative(archivedPress))
    assertFalse(row.offersAsAlternative(dumbbellPress))
    assertTrue(row.offersAsAlternative(machinePress))
    ```
  - `` `picking nothing usable leaves the plan unchanged` ``: Nach `addExercise` und `savePlan` ist `isSaved` gesetzt, deshalb hier einen geladenen Plan nehmen (`seedPlanExercise(ProgressionConfig.Manual())`, VM mit `planId`, `advanceUntilIdle()`). Dann bleibt nach `addAlternatives(0, listOf(mockExercise1))` `hasUnsavedChanges == false`, und `alternativePickerFor == null`.
  - `` `removing an alternative keeps the order of the others` ``: Liste `[3, 4]`, `removeAlternative(0, 3L)` ergibt `[4]`. Danach ändert `removeAlternative(0, 99L)` nichts.
  - `` `alternatives cannot be changed while saving or after saving` ``: `addExercise`, `savePlan()`, `advanceUntilIdle()`. Danach ändern `addAlternatives(0, listOf(dumbbellPress))` und `removeAlternative(0, 3L)` nichts, und `showAlternativePicker(0)` lässt `alternativePickerFor == null`.

- [ ] **Schritt 2: Tests laufen lassen, erwartet FAIL**

  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.plans.PlanEditorViewModelTest'
  ```
  Erwartet: Kompilierfehler „Unresolved reference: showAlternativePicker / addAlternatives / removeAlternative / offersAsAlternative / alternativePickerFor / alternativeExercises“.

- [ ] **Schritt 3: Zustand, Regeln und Mutatoren im ViewModel implementieren**

  In `PlanEditorViewModel.kt`:
  - `PlanEditorUiState`: neben `showExercisePicker` kommt `val alternativePickerFor: Int? = null` dazu, neben `referenceExercises` kommt `val alternativeExercises: Map<Long, Exercise> = emptyMap()` dazu. Die KDoc dazu lautet: „Namen und Archivstatus der Alternativen aller Zeilen“.
  - `data class PlanAlternativeUi(...)` und `fun PlanEditorUiState.alternativesOf(row)` wie unter „Produces“. Die Funktion liefert `row.planExercise.alternativeExerciseIds.map { PlanAlternativeUi(it, alternativeExercises[it]) }`.
  - `fun PlanExerciseUi.offersAsAlternative(candidate: Exercise): Boolean` gibt true zurück, wenn alles zutrifft:
    - `!candidate.isArchived`
    - `candidate.id != planExercise.exerciseId`
    - `candidate.category.isCardio == exercise.category.isCardio`
    - `candidate.id !in planExercise.alternativeExerciseIds`

    Eine Obergrenze gibt es nicht.
  - `showAlternativePicker(index)`: nichts tun, wenn `isSaving || isSaved` oder `index !in exercises.indices`. Sonst `alternativePickerFor = index`.
  - `dismissAlternativePicker()`: setzt `alternativePickerFor = null`.
  - `addAlternatives(index, exercises)`:
    - Bei `isSaving || isSaved` nichts tun.
    - Sonst zuerst immer `alternativePickerFor = null`.
    - Neue Kandidaten: `exercises.distinctBy { it.id }.filter(row::offersAsAlternative)`.
    - Ist die Liste leer, hier aufhören. Es gibt dann keine Änderung und kein `hasUnsavedChanges`.
    - Sonst `alternativeExercises += added.associateBy { it.id }` und `updateExercise(index) { it.copy(alternativeExerciseIds = it.alternativeExerciseIds + added.map { e -> e.id }) }`. `updateExercise` geht über `setExercises`, damit gilt `hasUnsavedChanges = true`.
  - `removeAlternative(index, exerciseId)`: Guard wie oben. Ist die ID nicht in der Liste der Zeile, nichts tun. Sonst `updateExercise(index) { it.copy(alternativeExerciseIds = it.alternativeExerciseIds - exerciseId) }`.
  - `addExercise` und `savePlan` bleiben unverändert. Eine neue Zeile hat den Default `emptyList()`, und gespeichert wird `planExercise` mit den IDs.

- [ ] **Schritt 4: Tests laufen lassen, erwartet PASS**

  ```sh
  ./gradlew :app:testDebugUnitTest --tests 'com.thrym.app.presentation.plans.PlanEditorViewModelTest'
  ```
  Erwartet: BUILD SUCCESSFUL, alle Tests grün.

- [ ] **Schritt 5: Fehlschlagende Tests für Laden, Wandern mit der Zeile und Speichern schreiben**

  - `` `alternatives move with their row and leave with it` ``:
    - Ausgangslage: Zeilen `[mockExercise1, mockExercise2]`, Alternativen von Zeile 0 `[3]`, von Zeile 1 `[4]`.
    - `moveDown(0)`: `exercises.map { it.planExercise.exerciseId to it.planExercise.alternativeExerciseIds }` ergibt `[(2L to listOf(4L)), (1L to listOf(3L))]`.
    - Danach `removeExercise(0)`: es bleibt `[(1L to listOf(3L))]`.
  - `` `the same exercise twice in a plan keeps separate alternatives` ``: `addExercise(mockExercise1)` zweimal, `addAlternatives(0, listOf(dumbbellPress))`. Dann gilt `exercises[0]…alternativeExerciseIds == listOf(3L)` und `exercises[1]…alternativeExerciseIds == emptyList<Long>()`.
  - `` `alternatives survive individual set targets, superset grouping and a unit change` ``:
    - Ausgangslage: Zeile 0 mit `[3]`.
    - Danach in dieser Reihenfolge:
      - `updateSetTargets(0, listOf(PlannedSet(reps = 5, weightKg = 60.0), PlannedSet(reps = 5, weightKg = 60.0)))`
      - zweite Zeile hinzufügen, dann `groupWithPrevious(1)`
      - `preferencesRepository` auf `UnitSystem.IMPERIAL`, dann `advanceUntilIdle()`
    - Danach ist Zeile 0 weiterhin `[3]`.
  - `` `saved alternatives load again with names and archived state` ``:
    - Plan mit `PlanExercise(exerciseId = 1L, …, alternativeExerciseIds = listOf(5L, 3L))` per `fakePlanRepo.seed`; `archivedPress` und `dumbbellPress` sind registriert.
    - `createViewModel(planId)`, `advanceUntilIdle()`.
    - Danach gilt:
      ```kotlin
      val alts = state.alternativesOf(state.exercises[0])
      assertEquals(listOf(5L, 3L), alts.map { it.exerciseId })
      assertEquals(listOf(true, false), alts.map { it.isArchived })
      assertEquals("Kurzhantel-Bankdrücken", alts[1].exercise?.name)
      ```
    - Eine unbekannte ID (`99L` in der Liste) ergibt `PlanAlternativeUi(99L, null)`, also nicht archiviert. Die UI zeigt dafür `plan_unknown_exercise`.
  - `` `savePlan stores alternatives and an archived one stays until removed` ``:
    - Geladener Plan wie oben.
    - `addAlternatives(0, listOf(machinePress))`, dann `savePlan()`, `advanceUntilIdle()`. Danach gilt `fakePlanRepo.getPlanById(planId)!!.exercises.single().alternativeExerciseIds == listOf(5L, 3L, 4L)`.
    - Dann ein neues VM auf `planId`, `removeAlternative(0, 5L)`, `savePlan()`. Danach ist die Liste `[3L, 4L]`.
  - Tests laufen lassen, Kommando wie in Schritt 2. Erwartet FAIL: `` `saved alternatives load again…` `` scheitert, weil `alternativeExercises` leer ist; `alts[1].exercise` ist null. Die übrigen Tests dieses Schritts dürfen schon grün sein. Sie sichern das Verhalten durch `copy` ab.

- [ ] **Schritt 6: Namen beim Laden auflösen**

  In `loadPlan()` steht neben dem `references`-Lookup:
  ```kotlin
  exerciseRepository.getExercisesByIds(plan.exercises.flatMap { it.alternativeExerciseIds }.distinct())
  ```
  Das Ergebnis kommt als `alternativeExercises = ….associateBy { it.id }` in denselben `copy`. Archivierte Übungen kommen mit, weil die Abfrage nicht filtert. Ein fehlender Eintrag bleibt einfach weg und erscheint als `exercise == null`.

  Danach das Kommando aus Schritt 2 laufen lassen. Erwartet: PASS.

- [ ] **Schritt 7: Texte in allen acht Sprachen anlegen**

  Neue Datei `plan_alternative_strings.xml` in jedem `values*`-Ordner von `feature/plans/src/main/res/`. Die Texte, in der Reihenfolge `plan_alternatives_title` / `plan_alternatives_add_cd` / `plan_alternative_archived` / `plan_alternative_remove_cd`:

  | Sprache | Titel | Hinzufügen | Archiviert | Entfernen |
  |---|---|---|---|---|
  | `values/` (en) | Alternatives | Add alternative | Archived | Remove alternative %s |
  | `values-de/` | Alternativen | Alternative hinzufügen | Archiviert | Alternative %s entfernen |
  | `values-fr/` | Alternatives | Ajouter une alternative | Archivé | Retirer l’alternative %s |
  | `values-es/` | Alternativas | Añadir alternativa | Archivado | Quitar la alternativa %s |
  | `values-pt/` | Alternativas | Adicionar alternativa | Arquivado | Remover a alternativa %s |
  | `values-ru/` | Альтернативы | Добавить альтернативу | В архиве | Удалить альтернативу %s |
  | `values-b+zh+Hans/` | 替代动作 | 添加替代动作 | 已归档 | 移除替代动作 %s |
  | `values-ja/` | 代替種目 | 代替種目を追加 | アーカイブ済み | 代替種目「%s」を削除 |

  Es gibt keine Plurale, und kein Text ist `translatable="false"`.

  Prüfen:
  ```sh
  python3 .github/scripts/check-translations.py --platform android
  ./gradlew :feature:plans:lintDebug
  ```
  Erwartet: beide ohne Fehler, also kein `MissingTranslation` und keine Platzhalter-Abweichung.

- [ ] **Schritt 8: Bereich „Alternativen“ in der Karte und Auswahl einbauen**

  Neue Datei `PlanAlternatives.kt` mit:
  ```kotlin
  @Composable
  internal fun PlanAlternativesSection(
      rowIndex: Int,
      alternatives: List<PlanAlternativeUi>,
      onAdd: () -> Unit,
      onRemove: (Long) -> Unit,
  )
  ```
  Inhalt:
  - Überschrift: `Text(stringResource(PlansR.string.plan_alternatives_title))` mit `labelLarge` und `onSurfaceVariant`, dazu `Modifier.semantics { heading() }`.
  - Darunter ein `FlowRow` (`@OptIn(ExperimentalLayoutApi::class)`, `horizontalArrangement = spacedBy(dims.spacingXs)`). Lange Listen brechen so um.
  - Pro Alternative ein `InputChip`:
    - `selected = false`, `onClick = { onRemove(alt.exerciseId) }`
    - `label`: Name über `alt.exercise?.localizedName() ?: stringResource(PlansR.string.plan_unknown_exercise)`. Bei `alt.isArchived` folgt ein zweiter `Text(stringResource(PlansR.string.plan_alternative_archived), style = labelSmall)`.
    - `trailingIcon`: `Icon(Icons.Default.Close, contentDescription = stringResource(PlansR.string.plan_alternative_remove_cd, name))`
    - Archivierte Chips sind ausgegraut: `InputChipDefaults.inputChipColors(labelColor = onSurface.copy(alpha = 0.38f), trailingIconColor = onSurface.copy(alpha = 0.38f))`. Sie bleiben trotzdem `enabled`, sonst ließen sie sich nicht mehr entfernen.
    - `Modifier.testTag("plan_alternative_${rowIndex}_${alt.exerciseId}")`
  - Am Ende des `FlowRow` steht `IconButton(onClick = onAdd, modifier = Modifier.testTag("plan_alternatives_add_$rowIndex"))` mit `Icon(Icons.Default.Add, contentDescription = stringResource(PlansR.string.plan_alternatives_add_cd))`. Der Bereich wird auch bei leerer Liste gezeigt.

  In `PlanEditorScreen.kt`:
  - `PlanExerciseCard` bekommt drei neue Parameter: `alternatives: List<PlanAlternativeUi>`, `onAddAlternative: () -> Unit` und `onRemoveAlternative: (Long) -> Unit`.
  - Als letztes Element der Karten-`Column` kommt `PlanAlternativesSection(index, alternatives, onAddAlternative, onRemoveAlternative)`. Es steht nach Pause und Progression, bei Cardio nach `PlanCardioTarget`, für beide Arten.
  - Aufruf in `itemsIndexed`: `alternatives = state.alternativesOf(item)`, `onAddAlternative = { viewModel.showAlternativePicker(index) }`, `onRemoveAlternative = { viewModel.removeAlternative(index, it) }`.
  - Neben dem bestehenden `if (state.showExercisePicker)` kommt:
    ```kotlin
    state.alternativePickerFor?.let { index -> state.exercises.getOrNull(index)?.let { row ->
        ExercisePickerSheet(
            onDismiss = viewModel::dismissAlternativePicker,
            onExerciseSelected = { viewModel.addAlternatives(index, listOf(it)) },
            allowCreateCustomExercise = true,
            onCreationError = viewModel::onPickerError,
            isOffered = row::offersAsAlternative,
            offersCardio = row.exercise.category.isCardio,
            onExercisesSelected = { viewModel.addAlternatives(index, it) },
        )
    } }
    ```
    Das ist eine Mehrfachauswahl, deshalb läuft alles in einem einzigen State-Update. Eine im Picker neu angelegte Übung der falschen Art filtert `addAlternatives` heraus.

  Bauen:
  ```sh
  ./gradlew :app:assembleDebug
  ```
  Erwartet: BUILD SUCCESSFUL.

- [ ] **Schritt 9: Fehlschlagenden Instrumentation-Test schreiben**

  Neue Klasse `PlanAlternativesFlowTest` in `app/src/androidTest/java/com/thrym/app/presentation/plans/`. Aufbau und Helfer (`text`, `await`, `waitOrDump`, `scrollTo`, `tap`, `startClean`, `show`) übernimmt sie wie in `ProgramPlanFlowTest`. Alle Texte kommen über `getString`/`getQuantityString`.

  Test `editor_addsAndRemovesAlternatives_andSavesThem`:
  - Seed per `runBlocking`: vier eigene Übungen über `exercises.addCustomExercise`:
    - `"Alt-Hauptübung"` (LANGHANTEL)
    - `"Alt-Kurzhantel"` (KURZHANTEL)
    - `"Alt-Archiv"` (MASCHINE)
    - `"Alt-Cardio"` (CARDIO)

    Danach `plans.savePlan(TrainingPlan(name = PLAN, exercises = listOf(PlanExercise(exerciseId = main, …, alternativeExerciseIds = listOf(archiv)))))` und `exercises.deleteCustomExercise(archiv)`. Diese Übung wird archiviert, weil sie Alternative ist; das kommt aus der Datenaufgabe.
  - `show(Screen.TrainingPlanList.route)`, dann `tap(hasText(PLAN) and hasClickAction())` und `await(hasContentDescription(text(R.string.plan_editor_save_cd)))`.
  - Archiviert-Hinweis:
    ```kotlin
    scrollTo(hasTestTag("plan_alternatives_add_0"))
    await(hasText(text(PlansR.string.plan_alternative_archived), substring = true))
    ```
  - Auswahl öffnen und Suche füllen: `tap(hasTestTag("plan_alternatives_add_0"))`, dann `ui.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("Alt-")`.
  - In der Auswahl, also mit `hasAnyAncestor(isDialog())`: `"Alt-Kurzhantel"` ist vorhanden. `"Alt-Hauptübung"`, `"Alt-Cardio"` und `"Alt-Archiv"` fehlen (`exists(...) == false`).
  - `"Alt-Kurzhantel"` antippen, dann den Knopf mit `quantityText(WorkoutR.plurals.workout_picker_add_selected, 1, 1)`.
  - Archivierte Alternative entfernen: `tap(hasContentDescription(text(PlansR.string.plan_alternative_remove_cd, "Alt-Archiv")))`.
  - Speichern über `plan_editor_save_cd` wie `savePlan()` in `ProgramPlanFlowTest`.
  - Ergebnis: `assertEquals(listOf(kurzhantelId), runBlocking { plans.getPlanById(planId) }!!.exercises.single().alternativeExerciseIds)`.

  Vor Schritt 8 laufen lassen bzw. gegen einen Stand ohne Schritt 8:
  ```sh
  ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.presentation.plans.PlanAlternativesFlowTest
  ```
  Dafür einen Emulator mit API 35 laufen lassen und die drei `*_animation_scale` per `adb shell settings put global … 0` abschalten. Erwartet FAIL: Timeout auf `plan_alternatives_add_0`.

- [ ] **Schritt 10: Instrumentation-Test laufen lassen, erwartet PASS**

  Kommando wie in Schritt 9. Erwartet: 1 Test, grün.

  Ohne lokalen Emulator läuft der Test in der Android-CI (`android-emulator-runner`); das im PR vermerken. `guard-zero-tests.py` bleibt unverändert, die Klasse ist kein Smoke-Gate.

- [ ] **Schritt 11: Commit**

  ```sh
  git add feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanEditorViewModel.kt \
    feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanEditorScreen.kt \
    feature/plans/src/main/java/com/thrym/app/presentation/plans/PlanAlternatives.kt \
    feature/plans/src/main/res/values/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-de/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-fr/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-es/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-pt/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-ru/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-b+zh+Hans/plan_alternative_strings.xml \
    feature/plans/src/main/res/values-ja/plan_alternative_strings.xml \
    app/src/test/java/com/thrym/app/presentation/plans/PlanEditorViewModelTest.kt \
    app/src/androidTest/java/com/thrym/app/presentation/plans/PlanAlternativesFlowTest.kt
  git commit -m "$(cat <<'EOF'
  Plan-Editor (Android): Alternativen je Planübung

  Chips mit ✕ und ein „+“ öffnen die Übungsauswahl in Mehrfachauswahl.
  Ausgeschlossen sind die Übung selbst, die andere Art, archivierte Übungen
  und Duplikate. Archivierte Alternativen stehen ausgegraut mit Hinweis.
  Die Alternativen wandern mit ihrer Zeile und werden mit dem Plan
  gespeichert. Texte in allen acht Sprachen.

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
  EOF
  )"
  ```

**Nicht in dieser Aufgabe:**
- In der Android-Datenaufgabe (Room 19, Domain, Mapper):
  - Domainfeld `PlanExercise.alternativeExerciseIds`, Spalte `plan_exercises.alternativeExerciseIdsJson`, `MIGRATION_18_19`
  - Mapper Entity↔Domain↔Backup, auch den privaten Mapper in `BackupLifecycleRoundTripTest`
  - `isExerciseReferenced`, das Alternativen zählt
  - Einfrieren der Alternativen in den Snapshot in `WorkoutRepositoryImpl.startWorkout`
- In der Shared-Aufgabe (Backup-Modell und Validator): Prüfregeln für Alternativen (existieren, keine Duplikate, nicht die eigene Übung, gleiche Art) im Backup.
- In der Android-Trainingsaufgabe (Übung ersetzen, Chips im Training, Beenden-Sheet):
  - Alternativen als Chips im Training, wo archivierte ausgeblendet werden
  - „Als Alternative merken“ und „A durch B ersetzen“ beim Beenden
  - Alternativen oben in der Auswahl beim Ersetzen
  - Die gemeinsamen Texte in `core/designsystem`
- In der Aufgabe zum iOS-Plan-Editor: dieselbe Funktion in `IOSPlanEditorScreen` und `IOSPlanExerciseDraft`, Einträge in `Localizable.xcstrings`.
- In der Aufgabe zu Doku und CHANGELOG:
  - `docs/features/uebung-ersetzen.md`
  - Eintrag unter „Unveröffentlicht“ in `CHANGELOG.md`
  - Glossarzeile „Alternative“ in `docs/uebersetzungen.md`, mit den Übersetzungen aus Schritt 7: Alternative / alternative / alternativa / alternativa / альтернатива / 替代动作 / 代替種目
  - Löschen des Plans `docs/plans/uebung-ersetzen-und-alternativen.md`


---

VERTRAGSPROBLEM: `ExerciseSwapRules.isTrainingMaxOrPercentSlot(target: BackupWorkoutPlanTarget)` lässt sich aus Swift kaum aufrufen. Swift hat nur `ILWorkoutPlanTarget`, und ein `BackupWorkoutPlanTarget` mit `BackupProgressionTarget`/`BackupProgressionConfig` müsste es erst aufwendig nachbauen. Minimaler Fix: In `S/workout/ExerciseSwap.kt` eine Überladung `fun isTrainingMaxOrPercentSlot(setTargets: List<PlannedSet>): Boolean` ergänzen. Die Target-Variante ruft sie nur noch auf (`= isTrainingMaxOrPercentSlot(target.setTargets)`). Swift ruft sie mit `target.setTargets.shared` auf (`IOSPlannedSetsText.swift:126`).
VERTRAGSPROBLEM: Die Designvorgabe „`CardioSetRecord` bekommt das Kennzeichen“ fehlt im Vertrag. Minimaler Fix: `CardioSetRecord.excludedFromExerciseHistory: Boolean = false` als letzten Parameter in `S/cardio/CardioFigures.kt` anlegen. `recordedSets` setzt ihn aus `set.excludedFromExerciseHistory`, Android `StatisticsRepositoryImpl.getCardioSets` mappt ihn ebenso. Das gehört in die Shared-Aufgabe für die Verlaufsfilter.
VERTRAGSPROBLEM: Nach dem Vertrag filtert `recordInputs` gekennzeichnete Sätze heraus. Weil `GamificationEngine.evaluate` eine Session nur zählt, wenn sie in `workSets ∪ cardioSessionIds` steht, verliert ein Training, das nur aus „zählt nicht“-Sätzen besteht, damit seine Trainings-, Comeback- und Wochenziel-XP. Das widerspricht dem Design. Minimaler Fix ohne neue API: Beide Plattformen geben Sessions mit gekennzeichneten Arbeitssätzen zusätzlich in `GamificationInput.cardioSessionIds` mit. iOS macht das in dieser Aufgabe, Android muss in `GamificationRepositoryImpl` dieselbe Regel übernehmen, sonst weichen die XP ab. Sauberer wäre ein neues Feld `GamificationInput.sessionIdsWithExcludedWork: Set<Long> = emptySet()` in `:shared`.
VERTRAGSPROBLEM: Für `hasCountedHistory` steht im Vertrag nur die Android-Signatur, nicht die Regel. iOS rechnet in dieser Aufgabe so: Es gibt einen Satz mit `exerciseId == X` und `!excludedFromExerciseHistory` in einer **beendeten** Session, die nicht die aktuelle ist. Die Satzart spielt keine Rolle. Android `WorkoutRepository.hasCountedHistory` muss dieselbe Regel verwenden.
HINWEIS: iOS hat kein XCUITest-Target (`iosApp/project.yml` kennt nur ThrymIOS, ThrymWidgets und ThrymIOSTests). Ein neues UI-Test-Target würde Generator und CI umbauen. Der verlangte „UI-Test für den Tausch“ läuft deshalb als gehosteter Flow-Test über den echten Store und die Zeilenbildung (Muster `CardioWorkoutTests`). Texte prüft er über den String-Katalog.
HINWEIS: Das Design widerspricht sich bei der Auswahl. Unter „Auswahl“ schließt es Zusatzübungen aus, unter „Wieder zurück zu B“ heißt es „Gesperrt … nur Übungen, die gerade an einem anderen Platz Ersatz sind“. Diese Aufgabe folgt der spezielleren Regel: Eine Zusatzübung darf einen Platz übernehmen, und ihre Sätze wandern mit. Das deckt sich mit der Prüfung im Store laut Vertrag.

### Aufgabe 9: iOS Training: Ersetzen, Frage, Chips, Beenden-Sheet

**Dateien:**
- Create: `iosApp/ThrymIOS/Workout/IOSWorkoutReplacement.swift`, `iosApp/ThrymIOSTests/ExerciseReplacementTests.swift`
- Modify: `iosApp/ThrymIOS/Models/TrainingData.swift`, `iosApp/ThrymIOS/IOSTrainingStore.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutScreen.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutExerciseOrder.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutProgramTarget.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutExercisePicker.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutExerciseCard.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutSimpleCard.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutCardio.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutSetEditor.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutSimpleLogging.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutCompletionScreen.swift`, `iosApp/ThrymIOS/Workout/IOSWorkoutRecords.swift`, `iosApp/ThrymIOS/Gamification/IOSGamification.swift`, `iosApp/ThrymIOS/History/IOSHistoryScreen.swift`, `iosApp/ThrymIOS/Statistics/IOSStatisticsScreen.swift`, `iosApp/ThrymIOS/Statistics/IOSExerciseStatisticsScreen.swift`, `iosApp/ThrymIOS/Localizable.xcstrings`, `iosApp/ThrymIOS.xcodeproj/project.pbxproj` (nur über `python3 iosApp/generate_project.py`)
- Test: `iosApp/ThrymIOSTests/ExerciseReplacementTests.swift` (neu), `iosApp/ThrymIOSTests/WorkoutRecordsTests.swift`, `iosApp/ThrymIOSTests/GamificationTests.swift`, `iosApp/ThrymIOSTests/StringCatalogTests.swift`

**Schnittstellen:**
- Consumes (aus den Shared-Aufgaben, Namen laut Vertrag):
  - Brücken-Op `"workout.replaceExercise"` mit den Feldern `sessionId`, `targetId`, optional `exerciseId`, optional `countsForHistory`.
  - `"set.add"` mit optionalem Feld `restoredExcludedFromExerciseHistory`.
  - `"workout.finish"` mit optionalem Feld `replacementDecisions: [{targetId, decision}]`.
  - Kotlin `ExerciseSwapRules.shared.asksHistoryQuestion(viaAlternativeChip:existingFreeSetsInSession:hasCountedHistory:) -> Bool`.
  - Kotlin `ExerciseSwapRules.shared.decisionOptions(alreadyAlternativeInPlan:isTrainingMaxOrPercentSlot:) -> [ReplacementDecision]`.
  - Kotlin `ExerciseSwapRules.shared.isTrainingMaxOrPercentSlot(setTargets: [PlannedSet]) -> Bool` (Überladung, siehe VERTRAGSPROBLEM).
  - `enum ReplacementDecision` (Swift: `.rememberAsAlternative`, `.replaceInPlan`, `.keepPlan`, `.name`) und `ReplacementDecisionInput(targetId: Int64, decision: ReplacementDecision)`.
  - JSON-Felder im Graphen: `BackupWorkoutSet.excludedFromExerciseHistory`, `BackupWorkoutPlanTarget.replacementExerciseId`, `.replacementCountsForHistory`, `.alternativeExerciseIds`, `BackupPlanExercise.alternativeExerciseIds`.
  - `CardioSetRecord.excludedFromExerciseHistory: Bool` (siehe VERTRAGSPROBLEM).
  - Store-Regeln: Das Kennzeichen setzt der Store selbst. `startWorkout` friert die Alternativen ein. `finishWorkout(sessionId, decisions)` wendet die Entscheidungen an.
- Produces:
  - `ILWorkoutSet.excludedFromExerciseHistory: Bool = false`
  - `ILWorkoutPlanTarget.replacementExerciseId: Int64?`, `.replacementCountsForHistory: Bool?`, `.alternativeExerciseIds: [Int64] = []`
  - `ILPlanExercise.alternativeExerciseIds: [Int64] = []` (letzter Init-Parameter). Die Aufgabe für den iOS-Plan-Editor verlässt sich darauf.
  - `IOSTrainingStore.replaceExercise(sessionID: Int64, targetID: Int64, exerciseID: Int64?, countsForHistory: Bool?) async -> Bool`
  - `IOSTrainingStore.finishWorkout(sessionID: Int64, decisions: [ReplacementDecisionInput] = []) async -> Bool`
  - `IOSTrainingStore.saveSet(_:intention:restoredExcludedFromExerciseHistory: Bool? = nil)`
  - freie Funktionen `iosWorkoutFinishFields(sessionID:autoApplyProgression:unitSystem:decisions:) -> [String: Any]` und `iosReplaceExerciseFields(sessionID:targetID:exerciseID:countsForHistory:) -> [String: Any]`
  - `ILTrainingData.hasCountedHistory(exerciseID: Int64, excludingSessionID: Int64) -> Bool`
  - `enum IOSWorkoutReplacement` mit `openSlots(of:)`, `restTimerRowKey(for:targets:)`, `alternativeChips(...)`, `finishChoices(session:data:)` und `asksHistoryQuestion(exercise:session:data:)`
  - `IOSWorkoutExercisePicker(..., pinnedIDs:, allowsCardioCreation:)`
  - `IOSWorkoutExercisePicker.afterCreating(_:singleSelection:selected:)`
  - Katalogschlüssel „Alternativen“. Die Aufgabe für den iOS-Plan-Editor nutzt ihn mit.

- [ ] **Schritt 1: Swift-Modelle um die neuen Felder erweitern (TrainingData.swift)**
  - Test (neue Datei `ExerciseReplacementTests.swift`, `@MainActor final class ExerciseReplacementTests: XCTestCase`, `@testable import ThrymIOS`):
    - `testWorkoutSetEncodesTheFlagOnlyWhenTrue`: `ILWorkoutSet(id: 1, sessionId: 1, exerciseId: 2, setNumber: 1)` kodiert ohne den Schlüssel `excludedFromExerciseHistory`. Mit `excludedFromExerciseHistory = true` steht `true` im JSON. Ein JSON ohne den Schlüssel dekodiert zu `false`.
    - `testPlanTargetDecodesReplacementFields`: Aus `{"id":7,"sessionId":1,"planId":3,"exerciseId":1,"orderIndex":0,"target":{…},"progression":{…},"replacementExerciseId":3,"replacementCountsForHistory":false,"alternativeExerciseIds":[2,4]}` entsteht `replacementExerciseId == 3`, `replacementCountsForHistory == false` und `alternativeExerciseIds == [2, 4]`. Ohne diese Schlüssel sind die Werte `nil`, `nil` und `[]`. Beim Kodieren erscheinen leere Listen und `nil` nicht.
    - `testPlanExerciseAlternativesSurvivePlanSave`: Echter Store nach dem Muster `PlanRestTimeTests` mit `emptyStore()`. `savePlan` mit `ILPlanExercise(exerciseId: 1, orderIndex: 0, targetSets: 3, targetReps: 8, alternativeExerciseIds: [2, 4])`. Nach dem Neuladen gilt `data.planExercises.first?.alternativeExerciseIds == [2, 4]`. Ein zweiter `savePlan` mit unveränderter Zeile behält `[2, 4]`.
  - Generator laufen lassen, die Datei ist neu. Dann:
    ```
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    python3 iosApp/generate_project.py
    xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/ExerciseReplacementTests
    ```
    Erwartet: FAIL, Build-Fehler „value of type 'ILWorkoutSet' has no member 'excludedFromExerciseHistory'“.
  - Umsetzung in `TrainingData.swift`:
    - `ILWorkoutSet`: Eigenschaft, Init-Parameter (Default `false`, letzter Parameter), CodingKey, `decodeIfPresent ?? false`, Kodierung nur bei `true` (`if excludedFromExerciseHistory { try c.encode(true, …) }`, entspricht `@EncodeDefault(NEVER)`).
    - `ILWorkoutPlanTarget`: die drei Felder mit `decodeIfPresent` bzw. `?? []` und `encodeIfPresent` bzw. Kodierung nur bei nicht leerer Liste.
    - `ILPlanExercise.alternativeExerciseIds` ebenso.
    - Doc-Kommentar jeweils „Schema 19“. `plan.save` dekodiert strikt, deshalb muss das Feld jede Speicherung mitmachen.
  - Lauf wie oben, erwartet PASS.
  - Commit:
    ```
    git add iosApp/ThrymIOS/Models/TrainingData.swift iosApp/ThrymIOSTests/ExerciseReplacementTests.swift iosApp/ThrymIOS.xcodeproj/project.pbxproj
    git commit -F - <<'EOF'
    iOS: Modelle für Ersatz, Alternativen und Verlaufskennzeichen

    Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
    EOF
    ```

- [ ] **Schritt 2: Store-Wrapper und Befehlsfelder (IOSTrainingStore.swift)**
  - Test in `ExerciseReplacementTests`:
    - `testFinishFieldsCarryDecisionsOnlyWhenPresent`: `iosWorkoutFinishFields(sessionID: 5, autoApplyProgression: false, unitSystem: "METRIC", decisions: [])` hat keinen Schlüssel `replacementDecisions`. Mit `[ReplacementDecisionInput(targetId: 7, decision: .rememberAsAlternative)]` gilt `fields["replacementDecisions"] as? [[String: Any]]` mit `targetId == 7` und `decision == "REMEMBER_AS_ALTERNATIVE"`.
    - `testReplaceFieldsLeaveOutNilValues`: `iosReplaceExerciseFields(sessionID: 5, targetID: 7, exerciseID: nil, countsForHistory: nil)` hat genau die Schlüssel `sessionId` und `targetId`. Mit `exerciseID: 3, countsForHistory: false` kommen `exerciseId == 3` und `countsForHistory == false` hinzu.
  - Lauf `-only-testing:ThrymIOSTests/ExerciseReplacementTests`, erwartet: FAIL, unbekannte Funktionen.
  - Umsetzung:
    - Freie Funktionen `iosWorkoutFinishFields` und `iosReplaceExerciseFields` neben `iosWorkoutStartFields`.
    - `finishWorkout(sessionID:decisions:)` nutzt `iosWorkoutFinishFields`, der Default `[]` hält alle bisherigen Aufrufer gültig.
    - `replaceExercise(sessionID:targetID:exerciseID:countsForHistory:)` ruft `command("workout.replaceExercise", fields:)` auf.
    - `saveSet(_:intention:restoredExcludedFromExerciseHistory:)` setzt das Feld `restoredExcludedFromExerciseHistory` nur bei `set.id == 0` und Wert `!= nil`.
  - Lauf, erwartet PASS. Commit `iosApp/ThrymIOS/IOSTrainingStore.swift iosApp/ThrymIOSTests/ExerciseReplacementTests.swift`, Nachricht „iOS: Store-Befehle für Ersetzen, Abschlussentscheidungen und Wiederherstellen“ mit Leerzeile und Co-Authored-By-Zeile.

- [ ] **Schritt 3: Verlaufsregeln in Swift (Vorbelegung, Rekord-Eingaben, gezählte Historie, XP, Cardio-Bestwerte, Hinweis im Verlauf)**
  - Tests:
    - `ExerciseReplacementTests.testPreviousSetsSkipSessionsWithOnlyExcludedSets`, Fixture `ILTrainingData`:
      - Plan-Session 1 (Plan 9, beendet, Start 1000) mit B-Satz 80 kg × 8, gezählt.
      - Plan-Session 2 (Plan 9, beendet, Start 2000) mit B-Satz 70 kg × 8, `excludedFromExerciseHistory = true`.
      - Aktuelle Plan-Session 3 (Plan 9).
      - Erwartet: `IOSWorkoutScreen.previousExerciseSets(exerciseID: B, currentSession: s3, data:, sharesHistory: false).map(\.weightKg) == [80]`.
    - `testPreviousSetsFallBackToAllHistoryOnlyWhenAsked`: B kommt nur in einer freien beendeten Session vor (60 kg). In Plan-Session 3 liefert der Aufruf ohne `fallbackToGlobal` `[]`, mit `fallbackToGlobal: true` `[60]`.
    - `testHasCountedHistory`:
      - nur gekennzeichnete Sätze → `false`
      - gezählter Satz in einer beendeten anderen Session → `true`
      - gezählter Satz nur in der aktiven Session mit `excludingSessionID: s3` → `false`
    - `testHistoryHintOnlyForExcludedSets`: `[ILWorkoutSet].historyExclusionHint(exerciseName: "B")` ergibt `String(localized: "Zählt nicht zum Verlauf von \("B")")`, wenn ein Satz gekennzeichnet ist, sonst `nil`.
    - `testCountedCardioRecordsLeaveOutExcludedBlocks`: `[CardioSetRecord].counted(forExercise: 5)` behält von zwei Blöcken der Übung 5 (einer davon `excludedFromExerciseHistory = true`) genau einen.
    - `WorkoutRecordsTests.testInputsLeaveOutSetsExcludedFromHistory`: Zwei Sätze der Übung 1, einer gekennzeichnet, `recordInputs(exerciseID: 1, data:)` liefert nur die id des anderen.
    - `GamificationTests.testAWorkoutOfExcludedSetsStillEarnsTrainingXp`: Eine beendete Session nur mit gekennzeichneten Arbeitssätzen ergibt `IOSGamification.evaluate(data:settings: settings()).sessions.count == 1`, Quelle `TRAINING` vorhanden, keine `RECORD`.
  - Lauf `-only-testing:ThrymIOSTests/ExerciseReplacementTests -only-testing:ThrymIOSTests/WorkoutRecordsTests -only-testing:ThrymIOSTests/GamificationTests`, erwartet FAIL.
  - Umsetzung:
    - `IOSWorkoutScreen.previousExerciseSets(exerciseID:currentSession:data:sharesHistory:position:fallbackToGlobal: Bool = false)`:
      - Satzfilter `$0.exerciseId == exerciseID && !$0.excludedFromExerciseHistory`, vor dem `guard !exerciseSets.isEmpty`.
      - Ist das Ergebnis leer und `fallbackToGlobal` gesetzt, wird dieselbe Schleife über alle beendeten Sessions außer der aktuellen wiederholt (ohne `position`).
    - `ILTrainingData.hasCountedHistory(exerciseID:excludingSessionID:)` in `IOSWorkoutReplacement.swift`, Regel siehe VERTRAGSPROBLEM.
    - `IOSWorkoutRecords.recordInputs` filtert `!set.excludedFromExerciseHistory`.
    - `IOSGamification.evaluate`: `cardioSessionIds` = Sessions mit Cardio-Satz ∪ Sessions mit einem gekennzeichneten Satz, der nicht `WARMUP` ist. Kommentar dazu: Das hält Trainings-, Comeback- und Wochenziel-XP, Rekord- und Marken-XP bleiben draußen.
    - `extension Array where Element == CardioSetRecord { func counted(forExercise id: Int64) -> [CardioSetRecord] }` in `IOSStatisticsScreen.swift`. Verwenden in `IOSStatisticsScreen` (Zeile 214, und `filteredCardioExercises` nimmt nur Übungen mit gezählten Blöcken) und in `IOSExerciseStatisticsScreen.cardioStats` (Zeile 117). `IOSCardioWeeksCard` bekommt weiter die ungefilterte Liste.
    - `extension Array where Element == ILWorkoutSet { func historyExclusionHint(exerciseName:) -> String? }`. `IOSHistoryExerciseSection` zeigt den Hinweis als `.caption` unter dem Titel.
  - Lauf, erwartet PASS. Commit dieser Dateien plus `project.pbxproj`, falls `IOSWorkoutReplacement.swift` hier neu entsteht (dann vorher den Generator laufen lassen). Nachricht „iOS: Gekennzeichnete Sätze aus Übungsverlauf, Rekorden und Cardio-Bestwerten“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 4: Zeilenmodell für ersetzte Plätze (offene Sätze, Vorbelegung, keine Prozent- oder Programmlogik)**
  - Tests in `ExerciseReplacementTests`. Die Zeilen werden von Hand gebaut, nach dem Muster `CardioWorkoutTests.targetRow`.
    - `testOpenSlotsSubtractWorkSetsOfTheOriginalAndDropWeights`:
      - Ausgangslage: Ziel 3 × 8 @ 100 ohne `setTargets`, A hat einen NORMAL-Satz am Platz.
      - Erwartet: `IOSWorkoutReplacement.openSlots(of: aRow)` hat Länge 2, `weightKg == 0` und `reps == 8`.
    - `testOpenSlotsTakeTheRemainingIndividualTargets`:
      - `setTargets`: `[W 5@40, N 8@100 (percent 80), N 6@110, N 4@120 amrap]`
      - Vorher-Sätze von A: `[WARMUP, NORMAL]`
      - Erwartet: Wiederholungen `[6, 4]`, alle mit `weightKg == 0`, `percent == nil`, `percentOfExerciseId == nil`, `trainingMaxKg == nil`, `amrap == false`, `week == nil`.
    - `testOpenSlotsKeepWarmupsWhileTheOriginalHasNoSets`: `[W, N, N]` ohne Vorher-Sätze ergibt 3 Plätze, Kinds `["WARMUP","NORMAL","NORMAL"]`.
    - `testCardioSlotKeepsItsBlockTarget`: Ein Cardio-Platz mit `ILCardioBlock(durationSeconds: 1_800)` behält den Block.
    - `testReplacementRowPrefill`. Ersetzte Zeile mit `replacementSlots` aus 2 × 8:
      - `countsForHistory: false`, `previousWorkWeightKg: nil` → `defaultWeightKg == 0`, `prefilledReps == 0`, `targetID == nil`, `remainingPlannedSets == 2`.
      - `countsForHistory: true`, `previousWorkWeightKg: 80` → `defaultWeightKg == 80`, `prefilledReps == 8`.
      - Mit Prozentvorgaben am Ziel: `usesPercent == false`, `hasProgramTargets == false`, `takesPerformedValues == false`, `hasBodyweightTarget == false`, `progressionTarget == nil`, `nextSetNumber == 1`.
      - Nach einem geloggten B-Satz 85 kg × 7 bei `countsForHistory: false`: `defaultWeightKg == 85`, `prefilledReps == 7`.
    - `testSpokenTitleNamesTheReplacedExercise`: `row.spokenTitle == String(localized: "\(b.displayName), ersetzt \(a.displayName)")`. Eine normale Zeile liefert `listTitle`.
  - Lauf `-only-testing:ThrymIOSTests/ExerciseReplacementTests`, erwartet FAIL.
  - Umsetzung:
    - `IOSWorkoutExerciseRow` (`IOSWorkoutScreen.swift`) bekommt:
      - `var replacedExercise: ILExercise? = nil`
      - `var priorSets: [ILWorkoutSet] = []`
      - `var countsForHistory = true`
      - `var replacementSlots: [ILPlannedSet]? = nil`
      - `var alternativeChips: [IOSWorkoutAlternativeChip] = []`
      - `var isReplacement: Bool { replacedExercise != nil }`
      - `var targetID: Int64? { isReplacement ? nil : target?.id }`
      - `var progressionTarget: ILWorkoutPlanTarget? { isReplacement ? nil : target }`
      - `var spokenTitle: String`
    - `loggingSlots`: Die erste Zeile ist `if let replacementSlots { return replacementSlots }`.
    - `storedDefaultWeightKg`: Bei `isReplacement` gilt das letzte B-Arbeitsgewicht in dieser Session, sonst `previous`. Das steht vor der Slot-Regel.
    - `targetReps`: Bei `isReplacement && !countsForHistory` gilt die Wiederholungszahl des letzten B-Arbeitssatzes, sonst 0.
    - `hasBodyweightTarget` ist bei einer Ersetzung `false`.
    - In `IOSWorkoutProgramTarget.swift` prüfen `usesPercent`, `hasProgramTargets`, `trainingMaxKg` und `programWeek` zuerst `!isReplacement`.
    - `takesPerformedValues` (`IOSWorkoutCompletionScreen.swift`) bekommt `guard !isReplacement else { return false }`.
    - Alle acht Aufrufe `planTarget: row.target` bzw. `planTarget: context.row.target` werden zu `progressionTarget`: 5× in `IOSWorkoutExerciseCard.swift`, 2× in `IOSWorkoutSetEditor.swift`, 1× in `IOSWorkoutSimpleCard.swift`.
    - `IOSWorkoutReplacement.openSlots(of original: IOSWorkoutExerciseRow) -> [ILPlannedSet]` (neu in `IOSWorkoutReplacement.swift`). `original` ist eine Hilfszeile für A mit Ziel und Vorher-Sätzen:
      ```swift
      let slots = original.loggingSlots, matched = original.matchedSlots
      return slots.indices
          .filter { matched[$0] == nil && (original.sets.isEmpty || slots[$0].kind != "WARMUP") }
          .map { ILPlannedSet(kind: slots[$0].kind, reps: slots[$0].reps, cardio: slots[$0].cardio) }
      ```
  - Lauf, erwartet PASS. Commit von `IOSWorkoutScreen.swift`, `IOSWorkoutProgramTarget.swift`, `IOSWorkoutCompletionScreen.swift`, `IOSWorkoutExerciseCard.swift`, `IOSWorkoutSetEditor.swift`, `IOSWorkoutSimpleCard.swift`, `IOSWorkoutReplacement.swift`, Test und `project.pbxproj`. Nachricht „iOS: Zeilenmodell für ersetzte Plätze“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 5: Zeilenbildung, Zusatzübungen, Satz-Schlüssel und Pausentimer**
  - Tests:
    - `testRowsBuildTheReplacedSlot`. Fixture mit aktiver Plan-Session und Ziel 7 (A = 1, 3 × 8 @ 100):
      - `replacementExerciseId: 3`, `replacementCountsForHistory: false`, `alternativeExerciseIds: [2]`
      - Sätze: ein A-Satz mit Snapshot 7, ein freier B-Satz `setNumber 1`, ein freier Satz von Übung 5 (Zusatzübung)
      - Aufruf `IOSWorkoutScreen.exerciseRows(session:data:addedAdHocIDs: [3, 5], deloadMode: "NONE", sharesHistory: false, unitSystem: "METRIC", intensitySystem: "OFF")`
      - Erwartet: `map(\.id) == ["target-7", "adhoc-5"]`. `rows[0]`: `exercise.id == 3`, `replacedExercise?.id == 1`, `priorSets.count == 1`, `sets.count == 1`, `loggingSlots.count == 2`, `remainingPlannedSets == 1`, `displayTarget?.sets == 2`, `displayTarget?.weightKg == 0`, `previousSets == []`, `part == nil`, `target?.supersetGroupId` unverändert.
    - `testAdHocIDsLeaveOutCurrentReplacements`: `IOSWorkoutExerciseLayout.adHocExerciseIDs(added: [3, 5], sets: [frei 3, frei 6], replacing: [3]) == [5, 6]`.
    - `testRestTimerKeyMapsFreeReplacementSetsToTheirSlot`. Mit `targets = [Ziel 7 in Session 1 mit Ersatz 3, Ziel 8 in Session 2 mit Ersatz 4]` liefert `IOSWorkoutReplacement.restTimerRowKey(for:targets:)`:
      - freier Satz von 3 in Session 1 → `"target-7"`
      - freier Satz von 4 in Session 1 → `"adhoc-4"`
      - Satz mit Snapshot 9 → `"target-9"`
    - `testChipsOfAReplacedSlot`:
      - Ziel 7 (A = 1, Ersatz 3), `alternativeExerciseIds: [2, 10, 11, 12, 3]`. Dabei ist 10 archiviert, 11 Cardio und 12 Ersatz an Ziel 8 derselben Session.
      - Erwartet: `alternativeChips(...).map(\.exercise.id) == [1, 2]` mit `[true, false]` für `isOriginal`.
      - Texte: `title` von Chip 0 = `String(localized: "Zurück zu \(a.displayName)")`, `accessibilityLabel` von Chip 1 = `String(localized: "Zu \(c.displayName) wechseln")`.
      - Bei einem nicht ersetzten Ziel fehlt der Chip mit `isOriginal`. In einer beendeten Session gibt es keine Chips.
  - Lauf, erwartet FAIL.
  - Umsetzung:
    - Zeilenbildung als statische Funktion: `static func exerciseRows(session:data:addedAdHocIDs:deloadMode:sharesHistory:unitSystem:intensitySystem:) -> [IOSWorkoutExerciseRow]` in `IOSWorkoutScreen`. Die private Instanzmethode `exerciseRows(session:data:)` ruft sie mit `settings.state` und `adHocExerciseIDs` auf. `deloadAdjustedTarget` wird statisch und bekommt den Modus als Parameter.
    - Für ein Ziel mit `replacementExerciseId` und einer bekannten Übung B:
      - Hilfszeile A wie heute, aber mit `sets = priorSets` (Snapshot-Sätze).
      - `replacementSlots = IOSWorkoutReplacement.openSlots(of: aRow)`
      - `displayTarget = ILProgressionTarget(sets: <Anzahl Nicht-WARMUP>, reps: aRow.displayTarget?.reps ?? target.target.reps, weightKg: 0)`
      - `sets` = freie Sätze von B, sortiert wie heute.
      - `previousSets`: bei `countsForHistory == false` leer, sonst `previousExerciseSets(B, …, position: nil, fallbackToGlobal: true)`.
      - `nextSetRecommendation`: `IOSWorkoutNextSetCoach.evaluate(sets:target: nil, …)`
      - Es gibt keine `deloadSlots` und keinen `referenceExerciseName`.
      - `countsForHistory = target.replacementCountsForHistory ?? true`
    - `parts` wird nur aus den nicht ersetzten Zielen berechnet.
    - `alternativeChips = IOSWorkoutReplacement.alternativeChips(target:original:exercisesByID:blocked:sessionActive:)`. `blocked` sind die Ersatz-IDs der anderen Ziele dieser Session. Es fallen weg: archivierte Übungen, andere Art (`isCardio != original.isCardio`), A selbst, der aktuelle Ersatz und alles in `blocked`. Ist das Ziel ersetzt, steht A mit `isOriginal: true` vorne.
    - `struct IOSWorkoutAlternativeChip: Identifiable, Equatable { let exercise: ILExercise; let isOriginal: Bool; var title; var accessibilityLabel }`
    - `IOSWorkoutExerciseLayout.adHocExerciseIDs(added:sets:replacing: Set<Int64> = [])` lässt Ersatz-IDs weg. Beide Aufrufer (`exerciseRows`, `simpleOpenGroupID`) geben die Ersatz-IDs der Session mit.
    - `iosWorkoutRestTimerRowKey(for:)` ruft `IOSWorkoutReplacement.restTimerRowKey(for:targets: data?.workoutPlanTargets ?? [])` auf.
    - `saveSet`: Der Zweig für Planpause und `isComplete` prüft `let row = rows.first { $0.id == rowKey }, row.target != nil` statt `set.planTargetSnapshotId != nil`. So zählt die Pause des Platzes auch für B und endet, wenn die offenen Sätze geschafft sind.
    - `IOSWorkoutSetEditor.swift:365` wird zu `existing?.planTargetSnapshotId ?? context.row.targetID`.
    - `IOSWorkoutRecords.summary`: Ein ersetzter Platz mit Vorher-Sätzen (`reps > 0`) bringt `replacedExercise` vor `exercise` ein, damit A's Rekorde aus den Sätzen vor dem Tausch erscheinen.
    - `exercisePickerSheet.excludedIDs` = `adHocExerciseIDs` ∪ Ersatz-IDs der Session. Damit lässt sich ein aktueller Ersatz nicht zusätzlich als Zusatzübung anlegen.
  - Lauf, erwartet PASS. Commit von `IOSWorkoutScreen.swift`, `IOSWorkoutExerciseOrder.swift`, `IOSWorkoutReplacement.swift`, `IOSWorkoutSetEditor.swift`, `IOSWorkoutRecords.swift` und Test. Nachricht „iOS: Ersetzte Plätze in Zeilenbildung, Pausentimer und Zusatzübungen“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 6: Übungsauswahl im Einzelmodus gibt eine neu angelegte Übung zurück, Alternativen stehen oben**
  - Test:
    - `testCreatedExerciseIsPickedInSingleSelection`: `IOSWorkoutExercisePicker.afterCreating(b, singleSelection: true, selected: [])` ergibt `pick?.id == b.id` und `selected == []`. Mit `singleSelection: false` ergibt es `pick == nil` und `selected == [b.id]`, ohne Duplikat bei erneutem Aufruf.
  - Lauf, erwartet FAIL.
  - Umsetzung (`IOSWorkoutExercisePicker.swift`):
    - `static func afterCreating(_ exercise: ILExercise, singleSelection: Bool, selected: [Int64]) -> (selected: [Int64], pick: ILExercise?)`
    - Der Creator-Callback hängt an `created` an und merkt den Treffer in `@State pendingCreatedPick`. `.sheet(item: $creator, onDismiss:)` ruft danach `onSelect(pick)` und `dismiss()` auf. So wird die Auswahl erst nach dem Schließen des Editor-Sheets übergeben.
    - Neue Parameter `var pinnedIDs: [Int64] = []`: Abschnitt „Alternativen“ über „Zuletzt trainiert“, nur ohne Filter und Suche, gleiche Zeilen.
    - `var allowsCardioCreation = true` wird an `IOSExerciseEditorScreen(allowsCardio:)` durchgereicht.
  - Lauf, erwartet PASS. Commit von `IOSWorkoutExercisePicker.swift` und Test. Nachricht „iOS: Übungsauswahl übernimmt neu angelegte Übung im Einzelmodus“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 7: UI im Training (Menü „Übung ersetzen“, Frage, Chips, Kopfzeilen, VoiceOver, Rückgängig)**
  - Test (Logik der Frage):
    - `testHistoryQuestionOnlyForCountedHistoryWithoutFreeSets`. `IOSWorkoutReplacement.asksHistoryQuestion(exercise:session:data:)` ruft `ExerciseSwapRules.shared.asksHistoryQuestion(viaAlternativeChip: false, existingFreeSetsInSession:, hasCountedHistory: data.hasCountedHistory(...))` auf. Erwartet:
      - B mit gezähltem Satz in einer beendeten Session → `true`
      - B mit freiem Satz in der aktiven Session → `false`
      - B nur mit gekennzeichneten Sätzen → `false`
    - `testDraftsOfARowAreRemoved`: `IOSWorkoutEntryDrafts.remove(rowID: "target-7", sessionID: 1)` entfernt die Schlüssel `"1-target-7-…"` und `"1-target-7-cardio-…"`. `"1-target-8-…"` bleibt.
  - Lauf, erwartet FAIL.
  - Umsetzung:
    - `IOSWorkoutEntryDrafts.remove(rowID:sessionID:)` in `IOSWorkoutSimpleLogging.swift`.
    - Neuer Callback `var onReplace: (() -> Void)?` und `var onSelectChip: ((IOSWorkoutAlternativeChip) -> Void)?` an den drei Karten:
      - `IOSWorkoutExerciseCard`: Menü nach „Satz hinzufügen“
      - `IOSWorkoutSimpleCard.menu`: vor dem Trenner
      - `IOSWorkoutCardioCard.controls`
      - Menüeintrag „Übung ersetzen“ mit `systemImage: "arrow.triangle.2.circlepath"`, nur sichtbar bei `row.target != nil`, `session.planId != nil` und aktiver Session.
    - Gemeinsame Views in `IOSWorkoutReplacement.swift`:
      - `IOSWorkoutReplacementLines(row:)`: „statt A“ als `.caption` mit `.accessibilityHidden(true)`. Bei `!countsForHistory` zusätzlich „Zählt nicht zum Verlauf von B“. Bei Vorher-Sätzen eine ruhige Zeile `String(localized: "Vorher: \(a.displayName) · \(n) Sätze")`, wobei `n` die Arbeitssätze sind. Die Zeile ist nicht antippbar.
      - `IOSWorkoutAlternativeChips(chips:onSelect:)` mit `ThrymFilterChip` (44 pt), umbrechend. `accessibilityLabel` = `chip.accessibilityLabel`.
      - Der Name im Kartenkopf bekommt `.accessibilityLabel(row.spokenTitle)`.
      - `IOSWorkoutCollapsedBlock` nutzt `rows.map(\.spokenTitle)` für das Label.
    - `IOSWorkoutScreen`:
      - `@State replacementPicker: IOSWorkoutReplacementPickerRequest?` (`targetID`)
      - `.sheet(item:onDismiss: askPendingReplacement)` öffnet `IOSWorkoutExercisePicker`:
        - `exercises`: `visibleExercises`, gleiche Art wie A, ohne A, ohne den aktuellen Ersatz und ohne die Ersatz-IDs anderer Ziele
        - `pinnedIDs`: Chip-IDs ohne Original
        - `allowCreateCustom: true`, `singleSelection: true`, `allowsCardioCreation: A.isCardio`
      - `onSelect`: Passt die Art einer neu angelegten Übung nicht zu A, kommt `localErrorMessage = "Die Übung konnte nicht ersetzt werden."`. Sonst gilt:
        - Wenn `asksHistoryQuestion` zutrifft, merkt sich der Screen `pendingReplacement`.
        - Andernfalls ruft er `replace(targetID:exerciseID: b.id, countsForHistory: true)` auf.
      - Nach dem Schließen setzt `askPendingReplacement` `historyQuestion`.
      - `.alert` mit Titel „Verlauf von %@ übernehmen?“ und Text „Du hast %@ schon trainiert. Soll dieses Training zu seinem Verlauf zählen?“. Knöpfe „Ja, Werte übernehmen“ (`countsForHistory: true`), „Nein, getrennt halten“ (`false`), „Abbrechen“ (`role: .cancel`, kein Tausch).
      - Chip-Tipp: `isOriginal` führt zu `replace(…, exerciseID: nil, countsForHistory: nil)`, sonst zu `replace(…, exerciseID: chip.exercise.id, countsForHistory: true)`, jeweils ohne Frage.
      - `replace(...)`:
        1. Den Wrapper aus Schritt 2 aufrufen. Schlägt er fehl, kommt `store.errorMessage ?? "Die Übung konnte nicht ersetzt werden."`.
        2. Bei Erfolg und B in `adHocExerciseIDs`: B dort entfernen und speichern, `"adhoc-B"` aus `exerciseOrder` streichen und persistieren, `dismissRestTimer(rowKey: "adhoc-B")`.
        3. `entryDrafts.remove(rowID: "target-<id>", sessionID:)`
        4. In der einfachen Ansicht `markOpen(rowID: "target-<id>")`
        5. `announce([neue Zeile .spokenTitle])`
        - Der Timer `"target-<id>"` des Platzes bleibt.
        - Die Steuerelemente sind gesperrt, solange `store.isBusy` gilt.
      - `undoDeleteSet` gibt `restoredExcludedFromExerciseHistory: restored.planTargetSnapshotId == nil ? restored.excludedFromExerciseHistory : nil` an `store.saveSet` weiter.
    - Eine Sichtprüfung im Simulator ersetzt den UI-Test. Detailansicht, einfache Ansicht, Cardio, Supersatz-Mitglied und Liquid Glass prüfen: Menüpunkt, Kopf „B / statt A“, Chips umbrechend, VoiceOver liest „B, ersetzt A“.
  - Lauf `-only-testing:ThrymIOSTests/ExerciseReplacementTests`, erwartet PASS. Der Build der App-Targets muss grün sein.
  - Commit von `IOSWorkoutScreen.swift`, `IOSWorkoutExerciseCard.swift`, `IOSWorkoutSimpleCard.swift`, `IOSWorkoutCardio.swift`, `IOSWorkoutSimpleLogging.swift`, `IOSWorkoutReplacement.swift` und Test. Nachricht „iOS: Übung im Training ersetzen, Frage zum Verlauf und Chips“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 8: Beenden-Sheet mit „Ersetzte Übungen“ und `workout.finish` mit Entscheidungen**
  - Test `testFinishChoicesFollowThePlanAtFinish`. Aktive Session mit Ziel 7 (Plan 9, orderIndex 0, A = 1, Ersatz 3). `IOSWorkoutReplacement.finishChoices(session:data:)` liefert:
    - Planzeile `(9, 0)` mit `exerciseId 1`, Alternativen `[]` → eine Wahl, `options == [.rememberAsAlternative, .replaceInPlan, .keepPlan]`, Titel `String(localized: "\(b.displayName) statt \(a.displayName)")`
    - Alternativen `[3]` → `[.keepPlan, .replaceInPlan]`
    - Ziel mit `setTargets` mit `percent: 80` → `.replaceInPlan` fehlt
    - Planzeile `(9, 0)` inzwischen mit `exerciseId 5` oder ohne Planzeile → keine Wahl
  - Lauf, erwartet FAIL.
  - Umsetzung:
    - `struct IOSWorkoutReplacementChoice: Identifiable, Equatable { let targetID: Int64; let title: String; let originalName: String; let replacementName: String; let options: [ReplacementDecision] }`
    - `finishChoices` sortiert nach `(orderIndex, id)`. `options` = `ExerciseSwapRules.shared.decisionOptions(alreadyAlternativeInPlan: planRow.alternativeExerciseIds.contains(B), isTrainingMaxOrPercentSlot: ExerciseSwapRules.shared.isTrainingMaxOrPercentSlot(setTargets: target.setTargets.shared))`.
    - `IOSWorkoutFinishSheet(rows:replacements:busy:error:onContinue:onFinish: ([ReplacementDecisionInput]) -> Void)`:
      - `@State choices: [Int64: ReplacementDecision]`, vorbelegt mit `options.first`
      - Abschnitt „Ersetzte Übungen“ vor den Knöpfen, je Wahl der Titel und Radiozeilen im Stil von `IOSWorkoutPlanChangesSheet`
      - Optionstexte: `.rememberAsAlternative` → „Als Alternative merken“, `.replaceInPlan` → `String(localized: "\(a) durch \(b) ersetzen")`, `.keepPlan` → „Nicht ändern“
      - `accessibilityValue` „Ausgewählt“ / „Nicht ausgewählt“
      - mit Wahlen die Detents `[.medium, .large]`
    - `IOSWorkoutScreen`: Das Sheet bekommt `replacements: IOSWorkoutReplacement.finishChoices(session:data:)`. `finishWorkout(decisions:)` ruft `store.finishWorkout(sessionID:decisions:)` auf.
    - `IOSWorkoutCompletionScreen` und `IOSWorkoutPlanChangesSheet` lassen ersetzte Zeilen über `takesPerformedValues == false` (Schritt 4) aus. Ein Test dazu: `testPlanChangesLeaveOutReplacedRows` prüft `rows.filter(\.takesPerformedValues)` ohne die ersetzte Zeile.
  - Lauf, erwartet PASS. Commit von `IOSWorkoutCompletionScreen.swift`, `IOSWorkoutScreen.swift`, `IOSWorkoutReplacement.swift` und Test. Nachricht „iOS: Entscheidung über ersetzte Übungen beim Beenden“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 9: Texte in `Localizable.xcstrings`, alle acht Sprachen von Hand**
  - Test `StringCatalogTests.testExerciseReplacementTextsInEachLanguage`:
    - Jeder Schlüssel unten hat Lokalisierungen für `de, en, fr, es, pt, ru, zh-Hans, ja`.
    - `en.lproj` liefert die englischen Werte, `de.lproj` den Schlüssel.
    - Für „Vorher: %@ · %lld Sätze“ gilt `String.localizedStringWithFormat` im en-Bundle mit `("A", 1)` = "Before: A · 1 set" und mit `("A", 2)` = "Before: A · 2 sets".
  - Lauf `-only-testing:ThrymIOSTests/StringCatalogTests`, erwartet FAIL (Schlüssel fehlen).
  - Umsetzung, Schlüssel → de-Wert / en-Wert. Bei zwei Argumenten positionsfest `%1$@`/`%2$@` in allen Sprachen.
    - „Übung ersetzen“ / "Replace exercise"
    - „statt %@“ / "instead of %@"
    - „Zurück zu %@“ / "Back to %@"
    - „Verlauf von %@ übernehmen?“ / "Use your %@ history?"
    - „Du hast %@ schon trainiert. Soll dieses Training zu seinem Verlauf zählen?“ / "You've trained %@ before. Should this workout count toward its history?"
    - „Ja, Werte übernehmen“ / "Yes, use my numbers"
    - „Nein, getrennt halten“ / "No, keep it separate"
    - „Zählt nicht zum Verlauf von %@“ / "Doesn't count toward %@ history"
    - „Vorher: %@ · %lld Sätze“ mit Wert „Vorher: %1$@ · %#@sets@“ und Plural-Substitution `sets` (`argNum 2`, `lld`):
      - de one/other „%arg Satz“ / „%arg Sätze“
      - en „%arg set“ / „%arg sets“
      - ru one/few/many/other
      - zh-Hans und ja nur other
    - „Ersetzte Übungen“ / "Replaced exercises"
    - „%@ statt %@“ (Argumente B, A) mit Wert „%1$@ statt %2$@“ / "%1$@ instead of %2$@"
    - „Als Alternative merken“ / "Save as alternative"
    - „%@ durch %@ ersetzen“ (Argumente A, B) mit Wert „%1$@ durch %2$@ ersetzen“ / "Replace %1$@ with %2$@"
    - „Nicht ändern“ / "Keep plan"
    - „Alternativen“ / "Alternatives"
    - „%@, ersetzt %@“ (Argumente B, A) mit Wert „%1$@, ersetzt %2$@“ / "%1$@, replaces %2$@"
    - „Zu %@ wechseln“ / "Switch to %@"
    - „Die Übung konnte nicht ersetzt werden.“ / "The exercise couldn't be replaced." (Ersatztext im Fehlerfall, neu)
    - fr, es, pt, ru, zh-Hans und ja nach Glossar und Typografie in `docs/uebersetzungen.md` (Satz = série/serie/série/подход/组/セット, Übung = exercice/ejercicio/exercício/упражнение/动作/種目). Wortstellung in ja, zh-Hans und ru über positionsfeste Platzhalter.
  - Lauf `StringCatalogTests` und `python3 .github/scripts/check-translations.py --platform ios`, erwartet PASS bzw. 0 Probleme.
  - Commit von `iosApp/ThrymIOS/Localizable.xcstrings` und `iosApp/ThrymIOSTests/StringCatalogTests.swift`. Nachricht „iOS: Texte für Übung ersetzen in acht Sprachen“ mit Co-Authored-By-Zeile.

- [ ] **Schritt 10: Flow-Test „ersetzen, loggen, beenden, merken, Chip beim nächsten Start“ (Ersatz für den UI-Test) und Abschlusslauf**
  - Test `ExerciseReplacementTests.testReplaceLogFinishRememberAndChipOnNextStart`. Echter Store (`emptyStore()` wie in `CardioWorkoutTests`), Übungen über `id(_:in:)`: A = „Bankdrücken (Langhantel)“, B = „Schrägbankdrücken (Langhantel)“, C = „Bankdrücken (Kurzhantel)“.
    1. Freies Training starten, B 80 × 8 loggen, beenden.
    2. Plan sichern: A 3 × 8 @ 100, `alternativeExerciseIds: [C]`.
    3. Plan starten. Für die Zeile `target-<t>` gilt `alternativeChips.map(\.exercise.id) == [C]`.
    4. A 100 × 8 mit Snapshot `t` loggen.
    5. `asksHistoryQuestion(B)` ist `true`.
    6. `store.replaceExercise(sessionID:targetID: t, exerciseID: B, countsForHistory: false)` ist `true`.
    7. Zeilen neu bauen (statische `exerciseRows`). Dann gilt:
       - `row.exercise.id == B`, `row.priorSets.count == 1`, `row.remainingPlannedSets == 2`, `row.defaultWeightKg == 0`, `row.previousSets.isEmpty`
       - `row.alternativeChips.map(\.isOriginal) == [true, false]`
       - `row.alternativeChips[0].title == String(localized: "Zurück zu \(a.displayName)")`
       - Das en-Bundle liefert für „Zurück zu %@“ "Back to %@".
    8. B 85 × 8 über `row.targetID` (nil) mit `setNumber: row.nextSetNumber` (1) loggen. Danach:
       - Der gespeicherte Satz hat `excludedFromExerciseHistory == true` und `planTargetSnapshotId == nil`.
       - `IOSWorkoutReplacement.restTimerRowKey(for:targets:) == "target-\(t)"`
       - Die Zeilen enthalten keine `"adhoc-\(B)"`.
       - `IOSWorkoutRecords.recordInputs(exerciseID: B, …)` enthält den Satz nicht.
    9. Den B-Satz löschen und mit `restoredExcludedFromExerciseHistory: true` wiederherstellen. Das Kennzeichen bleibt `true`.
    10. `finishChoices` ergibt eine Wahl mit `options.first == .rememberAsAlternative`.
    11. `store.finishWorkout(sessionID:decisions: [ReplacementDecisionInput(targetId: t, decision: .rememberAsAlternative)])` ist `true`.
    12. `planExercises.first?.alternativeExerciseIds == [C, B]`
    13. Nächster Plan-Start: Chips `[C, B]`. `previousExerciseSets(B, …, fallbackToGlobal: true).map(\.weightKg) == [80]` (die 85 aus dem „Nein“-Training sind nicht dabei).
  - Lauf `-only-testing:ThrymIOSTests/ExerciseReplacementTests/testReplaceLogFinishRememberAndChipOnNextStart`, erwartet PASS. Schlägt er fehl, die Schritte 2 bis 8 korrigieren, nicht den Test.
  - Abschluss, gezielt und in einem Lauf:
    ```
    export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
    python3 iosApp/generate_project.py && git diff --exit-code iosApp/ThrymIOS.xcodeproj
    xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/ExerciseReplacementTests -only-testing:ThrymIOSTests/WorkoutRecordsTests -only-testing:ThrymIOSTests/GamificationTests -only-testing:ThrymIOSTests/StringCatalogTests -only-testing:ThrymIOSTests/CardioWorkoutTests -only-testing:ThrymIOSTests/TrainingMaxFlowTests -only-testing:ThrymIOSTests/WorkoutExerciseOrderTests -only-testing:ThrymIOSTests/PlanRestTimeTests
    ```
    Erwartet: `** TEST SUCCEEDED **` und kein Diff im Projekt.
  - Commit von `iosApp/ThrymIOSTests/ExerciseReplacementTests.swift`. Nachricht „iOS: Flow-Test für Übung ersetzen“ mit Co-Authored-By-Zeile.

**Nicht in dieser Aufgabe:**
- Store-Logik von `replaceExercise`, `addSet`/`updateSet` (Kennzeichen), `finishWorkout` mit Entscheidungen, Validator, `usesExercise`, `applyPerformedSetTargets`, das Einfrieren der Alternativen beim Start und die Brücken-Ops in `IosTrainingFeature.kt`. Dazu gehören auch die manuellen `ilSharedMessage`-Einträge für neue deutsche Kotlin-Fehlertexte. Das liegt bei der Shared-Aufgabe für Backup-Modell, Store und iOS-Brücke.
- `ExerciseSwapRules` mit der Überladung für `setTargets`, das Feld `CardioSetRecord.excludedFromExerciseHistory`, die Filter in `PersonalRecordRebuilder`, `SharedTrainingAnalytics`, `SharedReadinessProjection` und `TrainingPrograms` sowie das Überspringen in der Progression. Das liegt bei den Shared-Aufgaben für Regeln, Verlaufsfilter und Progression.
- Alternativen im Plan-Editor: `IOSPlanEditorScreen`, `IOSPlanExerciseDraft`, Chips mit ✕, archivierte Alternativen, „Alternative hinzufügen“, „Alternative %@ entfernen“, „Archiviert“. Das liegt bei der Aufgabe für den iOS-Plan-Editor, die den Schlüssel „Alternativen“ und `ILPlanExercise.alternativeExerciseIds` von hier übernimmt.
- Die gleiche Präsenzregel für XP auf Android (`GamificationRepositoryImpl`) und die gleiche `hasCountedHistory`-Regel in Room. Das liegt bei den Android-Aufgaben für Daten, Verlauf und Training.
- Doku: `docs/features/uebung-ersetzen.md`, `docs/ios-feature-parity.md`, `CHANGELOG.md`, README. Das liegt bei der Doku-Aufgabe.


---

### Aufgabe 10: iOS Plan-Editor: Alternativen

**Dateien:**
- Create: `iosApp/ThrymIOS/Plans/IOSPlanAlternatives.swift` (reine Regeln und Chip-Ansicht)
- Create: `iosApp/ThrymIOSTests/PlanAlternativesTests.swift`
- Modify: `iosApp/ThrymIOS/Plans/IOSPlansSupport.swift` (`IOSPlanExerciseDraft`, ab Z. 180)
- Modify: `iosApp/ThrymIOS/Plans/IOSPlanEditorScreen.swift` (`IOSPlanExerciseRow`, Z. 279–361 und `restMenu`/`cardioTarget`)
- Modify: `iosApp/ThrymIOS/Localizable.xcstrings`
- Modify (vom Generator erzeugt): `iosApp/ThrymIOS.xcodeproj/project.pbxproj`

**Schnittstellen:**
- Consumes:
  - `ILPlanExercise.alternativeExerciseIds: [Int64]` (Default `[]`, im JSON nur wenn nicht leer, `decodeIfPresent ?? []`), Spiegel von `BackupPlanExercise.alternativeExerciseIds: List<Long>`. Kommt aus der Aufgabe, die die Swift-Codable-Spiegel in `iosApp/ThrymIOS/Models/TrainingData.swift` erweitert.
  - `SharedStateStore.saveTrainingPlan` / Brücke `"plan.save"` übernimmt `alternativeExerciseIds` unverändert und lehnt nach den Validator-Regeln des Vertrags ab: unbekannte IDs, Duplikate, die eigene Übung und eine andere Art. Es gibt keine Obergrenze.
  - Vorhandenes: `IOSWorkoutExercisePicker(exercises:excludedIDs:recentIDs:allowCreateCustom:singleSelection:onSelect:onSelectAll:)`, `IOSButtonRow` (`TrainingMax/IOSTrainingMaxReviewCard.swift:449`), `ILExercise.isCardio`, `.displayName`, `.isArchived`, `sortedByDisplayName()`, Katalogschlüssel „Archiviert“.
- Produces:
  - `enum IOSPlanAlternatives`:
    - `static func offered(for exerciseID: Int64, isCardio: Bool, in exercises: [ILExercise]) -> [ILExercise]`
    - `static func adding(_ picked: [ILExercise], to current: [Int64], exerciseID: Int64, isCardio: Bool) -> [Int64]`
    - `static func sanitized(_ ids: [Int64], exerciseID: Int64) -> [Int64]`
    - `static func chips(_ ids: [Int64], exercises: [ILExercise]) -> [IOSPlanAlternativeChip]`
  - `struct IOSPlanAlternativeChip: Identifiable, Equatable { let id: Int64; let name: String; let isArchived: Bool }`
  - `IOSPlanExerciseDraft.alternativeExerciseIDs: [Int64]` (var), `mutating func addAlternatives(_ picked: [ILExercise])`, `mutating func removeAlternative(_ id: Int64)`; `record(...)` schreibt `alternativeExerciseIds`.
  - Katalogschlüssel „Alternativen“, „Alternative hinzufügen“, „Alternative %@ entfernen“. Die iOS-Trainingsaufgaben verwenden sie wieder.

- [ ] **Schritt 1: Voraussetzungen prüfen**
  Prüfen, dass `grep -n "alternativeExerciseIds" iosApp/ThrymIOS/Models/TrainingData.swift` Property, CodingKey, decode und encode zeigt. Prüfen, dass `grep -n "alternativeExerciseIds" shared/src/commonMain/kotlin/com/thrym/shared/store/SharedStateStore.kt shared/src/commonMain/kotlin/com/thrym/shared/backup/BackupPayloadValidator.kt` Treffer liefert. Fehlt etwas, zuerst die liefernde Aufgabe abschließen. Diese Aufgabe legt die Felder nicht selbst an.

- [ ] **Schritt 2: Fehlschlagende Tests für die reinen Regeln schreiben**
  Neue Klasse `PlanAlternativesTests: XCTestCase` in `iosApp/ThrymIOSTests/PlanAlternativesTests.swift` (`@testable import ThrymIOS`, `import Shared`). Die Test-Übungen werden im Speicher angelegt, zum Beispiel `ILExercise(id: 1, name: "Bankdrücken", category: "LANGHANTEL")`, `ILExercise(id: 2, name: "Kurzhantel-Bankdrücken", category: "KURZHANTEL")`, `ILExercise(id: 3, name: "Schrägbank", category: "LANGHANTEL", isArchived: true)` und `ILExercise(id: 4, name: "Laufen", category: <Cardio-Kategorie aus SetLoad>)`. Für die Cardio-Kategorie wird der Wert benutzt, für den `SetLoad.shared.isCardio` `true` liefert; im Test steht `XCTAssertTrue(cardio.isCardio)` als Guard.
  - `testOfferedKeepsSameKindWithoutOwnAndArchived`: `XCTAssertEqual(IOSPlanAlternatives.offered(for: 1, isCardio: false, in: all).map(\.id), [2])` und `XCTAssertEqual(IOSPlanAlternatives.offered(for: 4, isCardio: true, in: all).map(\.id), [])`.
  - `testAddingAppendsInPickOrderWithoutDuplicatesOwnOrOtherKind`: `adding([ex2, ex1, ex4, ex2], to: [5], exerciseID: 1, isCardio: false) == [5, 2]`. `adding([ex2], to: [2], …) == [2]`.
  - `testSanitizedKeepsOrderAndArchivedDropsOwnAndDuplicates`: `sanitized([3, 2, 1, 3], exerciseID: 1) == [3, 2]`.
  - `testChipsFollowStoredOrderAndMarkArchived`: `chips([3, 2], exercises: all) == [IOSPlanAlternativeChip(id: 3, name: ex3.displayName, isArchived: true), IOSPlanAlternativeChip(id: 2, name: ex2.displayName, isArchived: false)]`. Für eine unbekannte ID 99 ist der Name `String(localized: "Übung nicht gefunden (ID \(99))")` und `isArchived == false`.

- [ ] **Schritt 3: Test laufen lassen (FAIL)**
  ```sh
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  python3 iosApp/generate_project.py
  xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/PlanAlternativesTests
  ```
  Erwartet: Build-Fehler „cannot find 'IOSPlanAlternatives' in scope“.

- [ ] **Schritt 4: Reine Regeln umsetzen**
  `iosApp/ThrymIOS/Plans/IOSPlanAlternatives.swift` mit den Signaturen aus „Produces“:
  - `offered`: `exercises.filter { $0.id != exerciseID && !$0.isArchived && $0.isCardio == isCardio }.sortedByDisplayName()`.
  - `adding`: `current` plus die Auswahl in der Reihenfolge der Auswahl. Übersprungen werden die eigene Übung, IDs, die schon in der Liste stehen, eine andere Art (`isCardio != isCardio`) und archivierte Übungen. Ein im Picker neu angelegtes Cardio-Gerät an einer Kraftzeile wird also nicht übernommen.
  - `sanitized`: Die Reihenfolge bleibt. Entfernt werden `exerciseID` und spätere Duplikate. Archivierte bleiben, denn sie stehen weiter im Plan.
  - `chips`: In der gespeicherten Reihenfolge. Der Name kommt aus `displayName`, eine fehlende Übung bekommt den vorhandenen Text „Übung nicht gefunden (ID \(id))“.
  
  Danach `python3 iosApp/generate_project.py` laufen lassen, weil die Datei neu ist.

- [ ] **Schritt 5: Test laufen lassen (PASS)**
  Gleicher Befehl wie in Schritt 3. Erwartet: `Test Suite 'PlanAlternativesTests' passed`.

- [ ] **Schritt 6: Commit**
  ```sh
  git add iosApp/ThrymIOS/Plans/IOSPlanAlternatives.swift iosApp/ThrymIOSTests/PlanAlternativesTests.swift iosApp/ThrymIOS.xcodeproj/project.pbxproj
  git commit -m "iOS: Regeln für Alternativen im Plan-Editor

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 7: Fehlschlagende Tests für die Abbildung Entwurf → Datensatz**
  In `PlanAlternativesTests`:
  - `testDraftLoadsAlternativesFromRecordAndStartsEmptyForNewRow`: `IOSPlanExerciseDraft(record: ILPlanExercise(id: 4, exerciseId: 1, alternativeExerciseIds: [3, 2]), category: "LANGHANTEL", unitSystem: "METRIC").alternativeExerciseIDs == [3, 2]` und `IOSPlanExerciseDraft(exerciseID: 1, unitSystem: "METRIC").alternativeExerciseIDs == []`.
  - `testRecordWritesAlternativesForStrengthAndCardio`: Ein Kraft-Entwurf mit `[3, 2]` ergibt `try record(planID: 7, orderIndex: 0, exerciseName: "X", unitSystem: "METRIC").get().alternativeExerciseIds == [3, 2]`. Ein Cardio-Entwurf (`exerciseID: 4`, Cardio-Kategorie) mit `alternativeExerciseIDs = [5]` ergibt `[5]`.
  - `testRecordSanitizesOwnAndDuplicates`: `draft.alternativeExerciseIDs = [2, 1, 2]` führt zu `record(...).alternativeExerciseIds == [2]`.
  - `testAddAndRemoveAlternativeOnDraft`: `draft.addAlternatives([ex2, ex4, ex1])` ergibt `[2]`. Danach `draft.removeAlternative(2)` ergibt `[]`. `XCTAssertNotEqual(before, after)` belegt, dass `.onChange(of: row)` → `hasEdits` auslöst.
  - `testRecordKeepsAlternativesWhenOtherFieldsChange`: `restSeconds = 90` und `targetSets = "4"` ändern, dann bleibt `alternativeExerciseIds == [3, 2]`.
  - `testInvalidTargetsStillFailBeforeAlternativesMatter`: Bei `targetReps = "0"` liefert `record(...)` `.failure` mit der Meldung „Sätze, Wiederholungen und Gewicht müssen gültige Zielwerte sein.“, die mit `String(localized:)` geholt wird.

- [ ] **Schritt 8: Test laufen lassen (FAIL)**
  Befehl wie in Schritt 3, mit `-only-testing:ThrymIOSTests/PlanAlternativesTests`. Erwartet: Build-Fehler „value of type 'IOSPlanExerciseDraft' has no member 'alternativeExerciseIDs'“.

- [ ] **Schritt 9: Entwurf erweitern**
  In `IOSPlanExerciseDraft` (`IOSPlansSupport.swift`):
  - Neu ist `var alternativeExerciseIDs: [Int64]`. Das Feld liegt in der synthetisierten `Equatable`-Konformität.
  - `init(record:category:unitSystem:)` setzt `alternativeExerciseIDs = record.alternativeExerciseIds`; `init(exerciseID:category:unitSystem:)` setzt `[]`.
  - `mutating func addAlternatives(_ picked: [ILExercise])` ruft `IOSPlanAlternatives.adding(picked, to: alternativeExerciseIDs, exerciseID: exerciseID, isCardio: isCardio)` auf.
  - `mutating func removeAlternative(_ id: Int64)` ruft `alternativeExerciseIDs.removeAll { $0 == id }` auf.
  - `record(...)`: Direkt nach `record.restSeconds = restSeconds` folgt `record.alternativeExerciseIds = IOSPlanAlternatives.sanitized(alternativeExerciseIDs, exerciseID: exerciseID)`. Die Zeile steht vor dem Cardio-Zweig, damit beide Arten sie bekommen.

- [ ] **Schritt 10: Test laufen lassen (PASS)**
  Befehl wie in Schritt 3. Erwartet: alle Tests in `PlanAlternativesTests` grün.

- [ ] **Schritt 11: Fehlschlagender Round-Trip-Test über die strikte Brücke `plan.save`**
  `@MainActor func testPlanSaveRoundTripKeepsAlternativesPerRow() async throws` folgt dem Muster von `PlanRestTimeTests.testPlanSaveRoundTripKeepsTheRestTime`. Es nutzt den echten `IOSTrainingStore()` und einen Plan mit eindeutigem Namen `"XCTest Alternativen \(UUID().uuidString)"`. Der Teardown ruft `plan.delete` auf. Die Kraftübungen `a`, `b`, `c` sind die ersten drei aus `data.exercises.filter { !$0.isArchived && !$0.isCardio }`, `cardio` ist die erste aus `.filter { !$0.isArchived && $0.isCardio }`.
  - Gespeichert wird `[ILPlanExercise(exerciseId: a, orderIndex: 0, alternativeExerciseIds: [b, c]), ILPlanExercise(exerciseId: a, orderIndex: 1, alternativeExerciseIds: [c])]`. Danach gilt `XCTAssertEqual(rows.map(\.alternativeExerciseIds), [[b, c], [c]])`. Das belegt, dass jedes Vorkommen eigene Alternativen hat und die Reihenfolge bleibt.
  - Wie der Editor: `IOSPlanExerciseDraft(record:)` → `removeAlternative(b)` → `record(...)` → `savePlan`. Danach ist `[[c], [c]]` gespeichert. Ein zweites Speichern ohne Änderung lässt den Wert unverändert, die Brücke verliert also nichts.
  - Abgelehnt wird mit `XCTAssertFalse(await store.savePlan(plan, exercises: …))`, und zwar für Zeile 0 mit `alternativeExerciseIds: [cardio]` (andere Art) und für Zeile 0 mit `[b, b]` (Duplikat; der Weg geht bewusst nicht über `record`). Danach ist der gespeicherte Stand weiter `[[c], [c]]`.

  Befehl wie in Schritt 3. Erwartet FAIL nur dann, wenn Schritt 9 die Zuweisung in `record` noch nicht hat, sonst PASS. Ist das Ergebnis direkt PASS, wurde es durch Schritt 9 erfüllt; das im Commit nicht weiter erwähnen.

- [ ] **Schritt 12: Commit**
  ```sh
  git add iosApp/ThrymIOS/Plans/IOSPlansSupport.swift iosApp/ThrymIOSTests/PlanAlternativesTests.swift
  git commit -m "iOS: Plan-Entwurf speichert Alternativen über plan.save

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

- [ ] **Schritt 13: Bereich „Alternativen“ in `IOSPlanExerciseRow`**
  - Die private computed View `alternativesSection` steht in `IOSPlanAlternatives.swift` als `struct IOSPlanAlternativesSection: View`. Ihre Parameter sind `chips: [IOSPlanAlternativeChip]`, `exerciseName: String`, `onAdd: () -> Void` und `onRemove: (Int64) -> Void`. Aufbau:
    - Überschrift `Text("Alternativen")` (`.font(.geist(.subheadline))`).
    - Dann `IOSButtonRow(spacing: 8)`, das lange Listen umbricht.
    - Pro Chip eine Kapsel mit der Optik eines unausgewählten `ThrymFilterChip` (`palette.surfaceMuted` + `separator`, bei Liquid Glass `.liquidGlass(.standard, in: Capsule())`) und dem Namen. Dahinter steht ein `Button` mit `Image(systemName: "xmark.circle.fill")` und einer Tippfläche von mindestens 44 pt, `.accessibilityLabel(String(localized: "Alternative \(chip.name) entfernen"))` und `accessibilityIdentifier("plan-alternative-remove-\(chip.id)")`.
    - Ein archivierter Chip ist ausgegraut (`.thrymSecondaryText()`, `.opacity(0.6)`). Hinter dem Namen steht klein `Text("Archiviert")`, für VoiceOver `.accessibilityValue(Text("Archiviert"))`. Ein archivierter Chip lässt sich ebenfalls entfernen.
    - Zuletzt steht der Button `Label("Alternative hinzufügen", systemImage: "plus")` (`.font(.geist(.caption))`, `accessibilityIdentifier("plan-add-alternative")`).
  - Einbau im Row-`body`: Bei Cardio steht der Bereich nach `cardioTarget`, sonst nach `restMenu`.
  - In der Row gibt es neu `@State private var showingAlternativesPicker = false` und ein drittes `.sheet(isPresented:)` neben den beiden vorhandenen:
    ```swift
    IOSWorkoutExercisePicker(
        exercises: IOSPlanAlternatives.offered(for: row.exerciseID, isCardio: row.isCardio, in: exercises),
        excludedIDs: Set(row.alternativeExerciseIDs),
        allowCreateCustom: true,
        onSelect: { row.addAlternatives([$0]) },
        onSelectAll: { row.addAlternatives($0) }
    )
    ```
    Das ist die Mehrfachauswahl. Schon gewählte Alternativen erscheinen angehakt und gesperrt („Bereits hinzugefügt“). Die eigene Übung, archivierte Übungen und die andere Art fehlen in der Liste. Eine im Picker neu angelegte Übung der falschen Art filtert `adding` heraus.
  - `chips` kommt aus `IOSPlanAlternatives.chips(row.alternativeExerciseIDs, exercises: exercises)`. `exercises` ist schon der ganze Katalog, also mit archivierten Übungen. `IOSPlanEditorScreen` selbst braucht keine neuen Parameter.
  - `hasEdits` läuft über das vorhandene `.onChange(of: row.wrappedValue)`. Gespeichert wird über das vorhandene `save()` → `record` → `store.savePlan`. Die Alternativen gehen beim Entfernen der Zeile mit; einen Wechsel der Hauptübung gibt es im Editor nicht.

- [ ] **Schritt 14: Texte im Katalog anlegen (alle acht Sprachen, von Hand)**
  In `iosApp/ThrymIOS/Localizable.xcstrings` kommen drei Einträge, jeweils mit `state` `translated`:
  - „Alternativen“: en Alternatives, fr Alternatives, es Alternativas, pt Alternativas, ru Альтернативы, zh-Hans 替代动作, ja 代替種目.
  - „Alternative hinzufügen“: en Add alternative, fr Ajouter une alternative, es Añadir alternativa, pt Adicionar alternativa, ru Добавить альтернативу, zh-Hans 添加替代动作, ja 代替種目を追加.
  - „Alternative %@ entfernen“: en Remove alternative %@, fr Retirer l’alternative %@, es Quitar la alternativa %@, pt Remover alternativa %@, ru Удалить альтернативу «%@», zh-Hans 移除替代动作 %@, ja 代替種目 %@ を削除.
  
  „Archiviert“ gibt es schon und wird wiederverwendet. Hinweis: fr, es und pt stehen dort im Plural („Archivés“ und so weiter), weil der Eintrag ein Filtername ist. Das wird bewusst nicht geändert, damit der Filter gleich bleibt.

- [ ] **Schritt 15: Katalog und Build prüfen (PASS)**
  ```sh
  python3 .github/scripts/check-translations.py --platform ios
  export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
  python3 iosApp/generate_project.py && git diff --exit-code iosApp/ThrymIOS.xcodeproj/project.pbxproj
  xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO -only-testing:ThrymIOSTests/PlanAlternativesTests -only-testing:ThrymIOSTests/StringCatalogTests -only-testing:ThrymIOSTests/PlanRestTimeTests
  ```
  Erwartet: Das Skript meldet keine Fehler, der Generator ändert nichts, und alle drei Klassen sind grün. `PlanRestTimeTests` belegt, dass der bisherige `plan.save`-Round-Trip unverändert funktioniert.

- [ ] **Schritt 16: Im Simulator ansehen (kurz, ohne Testsuite)**
  Einen Plan öffnen. Bei einer Kraft- und einer Cardio-Zeile mit „+“ zwei Alternativen wählen, eine über ✕ entfernen und sichern. Danach erneut öffnen: Die Reihenfolge stimmt. Eine Alternative in der Bibliothek archivieren: Der Chip ist ausgegraut und trägt „Archiviert“. In Englisch und mit großer Schrift prüfen, dass die Chip-Zeile umbricht. Das Ergebnis im PR nennen.

- [ ] **Schritt 17: Commit**
  ```sh
  git add iosApp/ThrymIOS/Plans/IOSPlanAlternatives.swift iosApp/ThrymIOS/Plans/IOSPlanEditorScreen.swift iosApp/ThrymIOS/Localizable.xcstrings iosApp/ThrymIOS.xcodeproj/project.pbxproj
  git commit -m "iOS: Alternativen im Plan-Editor wählen und entfernen

  Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  ```

**Nicht in dieser Aufgabe:**
- Folgende Teile kommen aus der Aufgabe zu den Swift-Codable-Spiegeln und der Brücke (`Models/TrainingData.swift`): das Feld `ILPlanExercise.alternativeExerciseIds` mit Codable sowie die Felder an `ILWorkoutPlanTarget` und `ILWorkoutSet`.
- Die Store-Aufgaben in `:shared` liefern: Validierung der Alternativen in `plan.save` und Backup-Validator, Schemasperre unter 19, Einfrieren in den Snapshot beim Start und `usesExercise` (Löschsperre für Übungen, die als Alternative eingetragen sind). Falls dabei neue feste deutsche Fehlermeldungen entstehen, gehören die manuellen `ilSharedMessage`-Einträge in jene Aufgabe.
- Die Aufgaben zum iOS-Training (Tausch per Auswahl und Chip, Frage „Verlauf übernehmen?“, Beenden-Entscheidungen) liefern: die Chips im Training (archivierte ausgeblendet), „Übung ersetzen“ sowie „Zu %s wechseln“ und die übrigen Trainingstexte.
- Die Android-Aufgabe zum Plan-Editor liefert die Alternativen im Android-Plan-Editor.
- Die Doku-Aufgabe liefert: `docs/features/uebung-ersetzen.md`, den Eintrag in `docs/ios-feature-parity.md`, `CHANGELOG.md` „Unveröffentlicht“ und `README.md`/`README.de.md`.


---

### Aufgabe 11: Doku, Sichtprüfung, Update mit echten Daten, PR

**Dateien:**
- Create: `docs/features/uebung-ersetzen.md` (Verhalten aus der Spec als aktueller Stand, ohne „Entscheidung Claude“-Marker; Abweichung: iOS-Ablauf als gehosteter Flow-Test statt XCUITest)
- Modify: `docs/architektur.md` (Schema/Room 19, Migration 18→19, Spalten in der Tabellenbeschreibung, Satz-Zeilen-Zuordnung), `docs/features/progressions-coach.md`, `docs/features/trainingsmaximum.md`, `docs/features/level-und-xp.md`, `docs/features/einfache-trainingsansicht.md`, `docs/features/cardio.md`, `docs/uebersetzungen.md` (Glossar: Alternative, ersetzen, Verlauf), `docs/ios-feature-parity.md`, `CHANGELOG.md` („Unveröffentlicht“), `README.md` + `README.de.md` (Funktionsliste), `iosApp/TESTFLIGHT.md` (ältere Builds lesen den gehobenen Store nicht), `AGENTS.md` (Schema „(18)“ → „(19)“)
- Delete: `docs/plans/uebung-ersetzen-und-alternativen.md`, `docs/plans/uebung-ersetzen-umsetzung.md`

- [ ] **Schritt 1:** Doku schreiben und `python3 .github/scripts/check-translations.py` → keine Fehler.
- [ ] **Schritt 2:** Volle lokale Prüfung einmal: `./gradlew test :shared:testAndroidHostTest lintDebug`, `./gradlew :shared:iosSimulatorArm64Test --tests 'com.thrym.shared.backup.IronLogBackupFixtureImportTest'`, iOS `xcodebuild test` (alle Tests der App), `./gradlew :app:connectedDebugAndroidTest` für die neuen und geänderten Instrumentation-Klassen auf dem Emulator (Animationen aus).
- [ ] **Schritt 3: Sichtprüfung Android-Emulator und iOS-Simulator:** Tausch mit Ja, mit Nein, per Chip, Zurück zu A, A→B→C, Beenden mit allen drei Optionen, nächster Start zeigt Chip, Plan-Editor (hinzufügen, entfernen, archiviert), Übungsseite von B nach „Nein“ ohne das Training, Verlaufsdetail mit Hinweis, einfache Ansicht, Cardio-Platz, TalkBack/VoiceOver-Beschriftungen per Accessibility-Baum.
- [ ] **Schritt 4: Update mit echten Daten:** alte Version (main, Schema 18) mit dem Testdatensatz aus der letzten Release-Prüfung installieren, auf diese Version aktualisieren; prüfen: nichts verloren oder geändert, Schema 19, integrity ok (Android), Store gehoben (iOS), Trainings und Pläne sichtbar.
- [ ] **Schritt 5:** Commit, Push, PR mit Beschreibung (Verhalten, Datenmodell, Prüfungen, nicht Geprüftes), Ende mit „🤖 Generated with [Claude Code](https://claude.com/claude-code)“. CI abwarten, bei grün und CLEAN mergen.

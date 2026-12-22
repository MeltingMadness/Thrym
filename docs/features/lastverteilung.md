# Lastverteilung

Für Geräte mit mehreren Hebelarmen (etwa plattenbeladene Maschinen mit getrennten Hörnern) lässt sich pro Übung festhalten, wie das Gewicht auf die Hebelarme verteilt ist: **Ladung oben**, **Ladung Mitte** und **Ladung unten** (englisch „Top load“, „Middle load“, „Bottom load“). Diese Reihenfolge gilt überall: Eingabefelder, Anzeige, Vorlesetext und Tastaturleiste. Das Gesamtgewicht eines Satzes bleibt die Summe der drei Teile.

Stand: Datenmodell, Regeln, Backup, Store und Oberfläche sind auf Android und iOS umgesetzt (Abschnitte „Android-Oberfläche“ und „Oberfläche auf iOS“).

## Schalter pro Übung

- Feld `loadDistribution` an der Übung, Standard aus. Der Nutzer kann ihn für eigene **und** eingebaute Übungen jederzeit ein- und wieder ausschalten, auf beiden Plattformen im Übungseditor. Auf Android sind eingebaute Übungen sonst schreibgeschützt; dort wird nur der Schalter gespeichert (`ExerciseRepository.setLoadDistribution`). Auf iOS sind eingebaute Übungen im Editor ohnehin bearbeitbar; der Schalter wird mit der Übung gespeichert (`exercise.save`).
- Im Training gibt es keinen eigenen Schalter: Android hat dort kein Übungsmenü, iOS nur im Ember-Design ein Aktionsmenü der Übungskarte. Der Weg ist auf beiden Plattformen die Übungsbibliothek.
- Hinweistext unter dem Schalter: „Für Geräte mit mehreren Hebelarmen: Gewicht getrennt als Ladung oben, Mitte und unten eintragen.“
- Ausschalten: Die Satzeingabe zeigt wieder ein Gewichtsfeld statt der drei Felder. Gespeicherte Verteilungen bleiben erhalten und in Satzliste, Verlauf und Detail sichtbar; ein solcher Satz lässt sich weiter in drei Feldern korrigieren.
- Die Katalogpflege (`BuiltInCatalogUpgrades`, Android `BuiltInCatalogMaintenance`) wertet den Schalter nicht als Änderung einer eingebauten Übung und trägt ihn unverändert weiter.
- „Daten zurücksetzen“ schaltet die Lastverteilung bei allen eingebauten Übungen wieder aus, wie nach einer Neuinstallation: iOS seedet den Katalog neu, Android setzt den Schalter in derselben Transaktion zurück (`ExerciseDao.clearAllLoadDistribution`). Eigene Übungen werden ohnehin gelöscht.

## Satz

- Drei optionale Gewichte in kg: `loadTopKg` (Ladung oben), `loadMidKg` (Ladung Mitte), `loadBottomKg` (Ladung unten). Ohne Verteilung sind alle drei leer.
- `weightKg` bleibt das Gesamtgewicht und ist die Summe der Teile (Toleranz 0,01 kg). Statistik, Rekorde, rollierendes Volumen, Progression und der Fremdimport rechnen nur mit `weightKg`.
- Gültig ist ein Satz ohne Teile oder mit allen drei Teilen ≥ 0, deren Summe `weightKg` ist (`LoadDistribution.isConsistent`).

## Regeln in `:shared`

`shared/src/commonMain/kotlin/com/thrym/shared/workout/LoadDistribution.kt`:

- `LoadParts`, `LoadPosition` (`TOP` · `MID` · `BOTTOM`, also Ladung oben · Mitte · unten), `LoadDistribution.sum`.
- **Vorbelegung** (`LoadDistribution.prefill`): derselbe Arbeitssatz des letzten Trainings, sonst dessen letzter Arbeitssatz, sonst der letzte Arbeitssatz des laufenden Trainings, sonst der Rückfallwert (etwa das Planziel). Hat das Vorbild keine Verteilung, landet sein Gesamtgewicht in „Ladung Mitte“. Das Planziel bleibt eine Summe und wird nur als Hinweis gezeigt, nie automatisch verteilt. Ein geplanter Aufwärm- oder Backoff-Satz (`slotKind`) übernimmt kein Arbeitsgewicht: Vorbild ist nur derselbe Satz seiner Art im letzten Training, sonst gilt sein eigenes Gewicht (bei einer ersetzten Übung, die kein Plangewicht hat, das ihres letzten Arbeitssatzes), verteilt wie der letzte Satz mit genau diesem Gewicht, ohne einen solchen in „Ladung Mitte“. Rechnet der Plan mit Prozenten vom Trainingsmaximum (`usesPercent`), ist kein früherer Satz Vorbild: Das berechnete Gewicht dieser Woche steht in „Ladung Mitte“.
- **Korrektur** (`LoadDistribution.reconcileEdit`, genutzt von iOS-Store und Android-Repository): Neue Teile, die aufgehen, werden übernommen. Ohne Teile bleibt die gespeicherte Verteilung, solange die Summe gleich ist; bei neuer Summe wird sie verworfen. Widersprüchliche neue Teile werden abgelehnt.
- **Korrigieren in drei Feldern** (beide Plattformen gleich): Ein Satz ohne Verteilung zeigt seine Summe in „Ladung Mitte“. Bleiben die drei Felder so, wie sie vorbelegt wurden (etwa wenn nur die Wiederholungen korrigiert werden), behält der Satz nur sein Gesamtgewicht und bekommt keine Verteilung „0 · Summe · 0“ (`LoadDistribution.partsToSave`; iOS prüft dasselbe als `keepsPlainTotal`). Felder, die noch ihren vorbelegten Text zeigen, behalten die exakten kg, damit die Rundung in lb das Gesamtgewicht nicht verschiebt (`LoadDistribution.keepUnchangedParts`, Android `LoadPartsInput.toLoadPartsKg(unit, unchangedFrom, original)`, iOS `IOSLoadPartsInput.kilograms(unitSystem:unchangedFrom:original:)`). Das gilt beim Korrigieren und, für die Rundung, auch beim Loggen eines vorbelegten Satzes.
- **Anzeige** (`LoadDistributionFormatter`): der übliche Lasttext mit der Verteilung in Klammern, „50 kg (20 · 20 · 10)“, bei Körpergewichtsübungen „Körpergewicht + 50 kg (20 · 20 · 10)“. Eine Verteilung mit Summe 0 wird weggelassen (`LoadDistributionFormatter.shownParts`). Der Screenreader nennt alle drei Positionen ausgeschrieben, etwa „50 kg: Ladung oben 20 kg, Ladung Mitte 20 kg, Ladung unten 10 kg“.

## Eingabe

- Bei eingeschaltetem Schalter zeigt die Satzeingabe statt eines Gewichtsfelds drei Felder „Ladung oben“, „Ladung Mitte“ und „Ladung unten“ und darunter die Summe. Ein leeres Feld zählt als 0. Jedes Feld wird einzeln aus kg/lb umgerechnet.
- Der Scheibenrechner ist bei eingeschalteter Lastverteilung ausgeblendet.
- Im Verlaufsdetail lassen sich die drei Felder ebenfalls korrigieren.

## Android-Oberfläche

- **Übungseditor** (`ExerciseEditorDialog`): Schalter „Lastverteilung“ mit Hinweistext unter der Notiz, für neue und eigene Übungen; im Entwurf einer Übung aus dem Fremdimport ausgeblendet (`showLoadDistribution = false`), weil der Import Übungen ohne Verteilung anlegt. Eingebaute Übungen haben in der Übungsbibliothek einen Bearbeiten-Knopf; ihr Dialog zeigt nur den Namen und den Schalter. Die Bibliothek nennt „Lastverteilung“ in der Zeile unter dem Namen.
- **Satzeingabe** (`ActiveSetCockpitCard`, Ember und Liquid Glass): drei Felder `LoadPartsInputFields` (`core/designsystem/.../common/LoadPartsInputFields.kt`) nebeneinander, Beschriftung über dem Feld, Einheit im Feld, Platzhalter „0“. Die Tastatur springt mit „Weiter“ von Feld zu Feld und weiter zu den Wiederholungen. Darunter „Summe 50 kg“ neben den Wiederholungen; bei einer ungültigen Zahl rot umrandetes Feld und „Bitte gib ein gültiges Gewicht ein.“ Auf 320 dp Breite geprüft. Ab Schriftgröße 130 % stehen die drei Felder untereinander, die Beschriftung links daneben. Scheibenrechner und „Coach-Gewicht übernehmen“ entfallen bei Lastverteilung; die Empfehlung bleibt als Hinweis.
- **Vorbelegung**: `loadDistributionPrefill` für den nächsten geplanten Satz, Extra-Sätze und freie Übungen. Die Herkunft („aus dem letzten Training“, „letzter Satz“, „Plan“) folgt der Quelle der gemeinsamen Regel. Ein Teil von 0 bleibt ein leeres Feld.
- **Korrigieren**: Im Training und im Verlaufsdetail (`HistorySetEditDialog`) zeigt die Bearbeitung die drei Felder, wenn die Übung den Schalter hat oder der Satz eine Verteilung trägt; ein Satz ohne Verteilung beginnt mit seiner Summe in „Ladung Mitte“ und bleibt ohne Verteilung, solange die Felder unverändert bleiben (siehe „Korrigieren in drei Feldern“).
- **Anzeige**: Satzliste im Training, letzte Einheit, Zusammenfassung nach dem Training, Verlaufsdetail und „Letzte Sätze“ der Übungsstatistik zeigen „50 kg (20 · 20 · 10)“ (`setLoadTextWithDistribution`). Satzliste, Verlaufsdetail, letzte Einheit, Zusammenfassung und Übungsstatistik geben TalkBack die ausgeschriebenen Positionen (`setLoadContentDescription`).

## Plattformen

- **Android:** Room-Version 17 (`MIGRATION_16_17`). Texte in `core/designsystem/src/main/res/values*/load_distribution_strings.xml`, Formatierer und Eingabezustand `LoadPartsInput` in `core/designsystem/.../presentation/common/LoadDistributionText.kt`. ViewModels: `ActiveWorkoutViewModel.logSet/updateSet(…, loadParts)`, `WorkoutDetailViewModel.updateSet(…, loadParts)`, `ExerciseLibraryViewModel.onLoadDistributionChange`, Vorbelegung `loadDistributionPrefill` in `WorkoutRules.kt`.
- **iOS:** Persistenz über den Backup-Graphen im `SharedStateStore`. `ILExercise.loadDistribution` und die drei Felder an `ILWorkoutSet` (`Models/TrainingData.swift`), Befehl `exercise.setLoadDistribution` (`IOSTrainingStore.setLoadDistribution`), Formatierer, Eingabe und Vorbelegung in `Workout/IOSLoadDistribution.swift`.

## Backup

Backup-Schema 17: `loadDistribution` an `exercises`, die drei Teile an `workoutSets`, ohne Wert nicht im JSON. Ältere Backups importieren unverändert. Der Validator lehnt die Felder in Backups unter Schema 17 ab und verlangt Teile ≥ 0 mit passender Summe. Widersprüchliche Teile verwirft der Import vor der Prüfung, statt abzubrechen; der Satz bleibt mit seinem Gesamtgewicht erhalten.

## Oberfläche auf iOS

- **Übungseditor** (`IOSExerciseEditorScreen`): Schalter „Lastverteilung“ mit Hinweistext, auch für eingebaute Übungen (Tippen auf die Zeile in der Übungsbibliothek oder „Bearbeiten“ im Kontextmenü); im Entwurf einer importierten Übung ausgeblendet.
- **Satzeingabe im Training** (`IOSWorkoutInlineSetEntry`, Liquid-Glass-Eingabe, Satz-Sheet `IOSWorkoutSetEditor`): drei Felder in `IOSLoadPartsFields`, jedes mit der Einheit „kg“/„lb“ im Feld (Ember neben, Liquid Glass unter der Zahl), darunter die Summenzeile („Summe 60 kg“). Über der Ziffern-Tastatur führen „Nächstes Feld“ von Ladung oben über Ladung Mitte zu Ladung unten und „Fertig“ schließt sie. Bei Dynamic Type in Barrierefreiheitsgrößen stehen die Felder untereinander. Die Coach-Empfehlung in der Übungskarte bleibt als Hinweis, ohne „Übernehmen“ und „Backoff übernehmen“. Vorbelegte Werte, die unverändert bleiben, werden mit den ursprünglichen kg gespeichert, damit lb-Rundung nichts verschiebt. Der Scheibenrechner ist ausgeblendet. Ein Gewichtsvorschlag (etwa aus der RPE-Hilfe) steht im Satz-Sheet nur als „Vorschlag: …“ unter den Feldern und wird nicht verteilt.
- **Anzeige:** Satzliste, Abschlussbildschirm, Verlaufsdetail und Übungsstatistik zeigen „50 kg (20 · 20 · 10)“, VoiceOver liest alle drei Positionen (`iosSetLoadText`, `iosSetLoadAccessibilityText`), auch auf dem Abschlussbildschirm. Die Übungsbibliothek nennt „Lastverteilung“ in der Zeile unter dem Namen.
- **Verlaufsdetail:** `IOSHistorySetEditor` bietet die drei Felder, solange die Übung den Schalter hat oder der Satz eine Verteilung trägt; ein Satz ohne Verteilung bleibt ohne, solange die Felder unverändert bleiben.
- Die Trainingsliste ist ein `VStack` statt `LazyVStack`: Mit laufendem Pausentimer hing der `LazyVStack` nach dem Scrollen zur hohen Satzeingabe in einer endlosen Layout-Schleife (iPhone SE, Ember).

## Tests

- `:shared`: `LoadDistributionTest`, `LoadDistributionBackupTest`, `BuiltInMuscleGroupSplitTest` (Schalter ist keine Katalogänderung).
- Android: `ThrymDatabaseMigrationTest` (16→17), `BackupLifecycleRoundTripTest`, `BackupRepositoryImplTest`, `BuiltInCatalogMaintenanceTest`, `ActiveWorkoutViewModelTest`, `WorkoutHistoryAndDetailViewModelTest`, `ExerciseLibraryViewModelTest` (Schalter an und aus, eingebaut und eigen), `LoadDistributionTextTest`, `HistorySetInputTest`; UI-Test `LoadDistributionFlowTest` (Erfassung zweier Sätze mit Verteilung, Summe, ausgeblendeter Scheibenrechner, Vorbelegung des zweiten Satzes; Schalter einer eingebauten Übung in der Bibliothek an und aus; bei ausgeschaltetem Schalter ein Gewichtsfeld, während der alte Satz seine Verteilung behält).
- iOS: `LoadDistributionTests` (Formatierer, Körpergewicht-Präfix, Eingabe, lb-Umrechnung, Vorbelegung; Schalter einer eingebauten Übung über `exercise.save` und `exercise.setLoadDistribution` an und aus; bei ausgeschaltetem Schalter ein Gewichtsfeld, während der alte Satz seine Verteilung zeigt), `StringCatalogTests` (neue Texte in `de` und `en`).

# Architektur

Thrym hat zwei gleichberechtigte native Clients: **Android** (Kotlin, Jetpack Compose, dieses Gradle-Projekt, `applicationId` `com.thrym.app`) und **iOS** (SwiftUI in `iosApp/`, Bundle-ID `com.thrym.ios`). Beide nutzen den gemeinsamen Kotlin-Multiplatform-Kern `:shared` für Regeln, Backup-Format und Auswertungen. Die Datenhaltung ist plattformspezifisch: Room auf Android, eine JSON-Datei auf iOS.

Android folgt MVVM mit Clean-Architecture-Schichten, aufgeteilt in Gradle-Module. Die Kotlin-Pakete heißen in allen Android-Modulen `com.thrym.app.*`, auch wenn die Module anders aufgeteilt sind. Die Gradle-Namespaces (und damit die `R`-Klassen) folgen dagegen dem Modul: `com.thrym.app` für `app`, `com.thrym.core.<modul>`, `com.thrym.data` und `com.thrym.feature.<modul>`. Der KMP-Kern liegt in `com.thrym.shared.*`.

## Module

```
app/                    Einstieg: MainActivity, Koin-DI (di/AppModule.kt), Navigation, Bottom-Nav
core/
  model/                Domain-Modelle (domain.model) und Repository-Interfaces (domain.repository)
  common/               Logik ohne UI: Formatierung, AppLogger (einzige Android-API: android.util.Log),
                        Progressions-Engine, Deload-Erkennung, Scheibenrechner, Muskelvolumen
  database/             Room: Entities, DAOs, Migrationen, exportierte Schemas (core/database/schemas/)
  designsystem/         Theme, Design-Tokens, gemeinsame Compose-Komponenten, gemeinsame UI-Texte
                        (values/ Englisch, values-de/ Deutsch), Fonts
data/                   Repository-Implementierungen, DataStore-Einstellungen, Backup,
                        Erinnerungen (WorkManager), Incident-Reports
feature/
  dashboard/            Home: Training starten, Plan-Auswahl, Tagesform/Bereitschaft, Deload,
                        Wochenvolumen je Muskelgruppe, Volumentrend
  workout/              Aktives Workout, Übungsauswahl, Abschlussdialog und Zusammenfassung
  plans/                Trainingspläne, Meta-Pläne, Plan-Editor inkl. Progressions-Konfiguration
  progression/          Review-Bildschirm für Progressionsvorschläge
  history/              Verlauf mit Erfolgen (Heldenreise, XP je Quelle) und Workout-Detail
  exercises/            Übungsbibliothek
  statistics/           Statistik pro Übung
  settings/             Einstellungen, Backup, Incident-Report
  onboarding/           Einführung beim ersten Start (inkl. Einheit)
shared/                 Kotlin Multiplatform (Android + iOS), siehe unten
iosApp/                 Native SwiftUI-App (ThrymIOS), Projekt per generate_project.py, siehe iosApp/README.md
```

**Abhängigkeitsrichtung:** `feature/*` → `core/*`. `data` implementiert die Interfaces aus `core:model`. Nur `app` kennt alle Module und verdrahtet sie über Koin.

**Bottom-Navigation:** Home, Pläne, Verlauf, Übungen. Einstellungen, aktives Workout, Progressions-Review und Detailseiten sind eigene Ziele ohne Tab. Tab-Wechsel laufen über `navigateToTopLevel` (`TopLevelNavigation.kt`); dieselben Optionen nutzt der Sprung von der Level-Karte in Verlauf › Erfolge, der den Bereich als einmalige Anfrage im `SavedStateHandle` des Verlaufs ablegt.

## Datenbank (Room, Version 16)

Die Datenbankklasse ist `ThrymDatabase` (`core/database`), die Datei heißt `thrym.db`. Das exportierte Schema liegt in `core/database/schemas/com.thrym.app.data.local.ThrymDatabase/16.json`. Es gibt durchgehende Migrationen von 1 bis 16. Migration 14→15 ergänzt die Erfolgsbestätigung und stellt aktive Planregeln auf Revision 2 um; historische Snapshots behalten ihre Revision. Migration 15→16 ergänzt die nullable Spalte `restSeconds` (Pause pro Übung) in `plan_exercises` und `workout_plan_targets`. Tests dazu: `app/src/androidTest/.../ThrymDatabaseMigrationTest.kt`.

| Tabelle | Zweck | Wichtige Beziehungen |
|---|---|---|
| `exercises` | Übungen (Seed-Daten + eigene), archivierbar | – |
| `workout_sessions` | Ein Training. `endTime = NULL` heißt: läuft noch. `planId`/`metaPlanId` für den Kontext, `isDeload` für den Deload-Kontext (`NULL` = unbekannt, bei Altbeständen) | – |
| `workout_sets` | Ein Satz mit Gewicht, Wdh., Satztyp (`NORMAL`, `WARMUP`, `DROP_SET`, `FAILURE`, `BACKOFF`), RPE | → session (CASCADE), → exercise (RESTRICT), → plan-target-snapshot (SET NULL) |
| `personal_records` | Rekorde pro Übung | → exercise (CASCADE) |
| `training_plans` | Trainingspläne | – |
| `plan_exercises` | Übungen im Plan: Zielwerte, optionale individuelle Satzvorgaben (`setTargetsJson`), Supersatz-Gruppe, Progressions-Konfiguration (flach gespeichert), optionale Pause `restSeconds` (`NULL` = globale Einstellung) | → plan (CASCADE), → exercise (CASCADE) |
| `meta_training_plans` | Meta-Pläne | – |
| `meta_plan_items` | Reihenfolge der Teilpläne im Meta-Plan | → meta-plan, → plan (CASCADE) |
| `meta_plan_skips` | „Überspringen“-Ereignisse für die Rotation | → meta-plan, → plan (CASCADE) |
| `workout_plan_targets` | Unveränderlicher Snapshot der Planziele, Satzvorgaben und der Pause pro Übung beim Workout-Start | → session, → plan (CASCADE), → exercise (RESTRICT) |
| `progression_suggestions` | Ergebnisse des Progressions-Coachs (offen, angenommen, verworfen, veraltet, Info) | → snapshot, → session, → plan (CASCADE), → exercise (RESTRICT) |
| `readiness_data` | Eine Zeile mit einem JSON-Dokument: Tagesform-Check-ins und Satzintentionen (Format in `:shared`, `readinessdata`) | – |

Gewichte werden immer in **kg** gespeichert. Die Umrechnung nach lb passiert nur in der Anzeige.

## Wichtige Invarianten

- **Höchstens ein laufendes Workout.** Der DAO liest immer nur die jüngste offene Session (`endTime IS NULL`). Die Migration 2 → 3 hat Altbestände mit mehreren offenen Sessions bereinigt.
- **Pläne ändern sich nur nach Bestätigung.** Der Progressions-Coach schreibt Vorschläge, nie direkt Zielwerte. Details: [`features/progressions-coach.md`](features/progressions-coach.md).
- **Workouts arbeiten mit einem Snapshot des Plans.** Wird der Plan während oder nach dem Training geändert, bleibt die damalige Vorgabe erhalten.
- **Import ist fail-closed.** Ein ungültiges Backup verändert keine Daten.

## Reihenfolge im laufenden Training

Übungen und Supersätze lassen sich im laufenden Training mit Pfeilen nach oben und unten verschieben, auch Zusatzübungen. Die Anzeigereihenfolge ist vom Snapshot getrennt:

- Android speichert sie im DataStore unter `active_workout_exercise_order` (`WorkoutExerciseOrderStore` in `feature/workout`), iOS in `UserDefaults` unter `thrym.workout.exerciseOrder` (`IOSWorkoutExerciseOrderPersistence` in `IOSWorkoutExerciseOrder.swift`). Es gibt höchstens einen Eintrag. Format und Regeln liegen in `:shared` (`SessionExerciseOrder`, `SessionExerciseOrderCodec`).
- Der Eintrag ist durch Session-ID und Startzeit geschützt. Ein Eintrag einer anderen Session oder Startzeit wird ignoriert und entfernt, auf Android nur beim Laden einer laufenden Session. Verwerfen löscht ihn (auf Android ein leeres Training). Nach normalem Beenden bleibt er für den Abschlussbildschirm stehen. iOS sichert dabei die angezeigte Reihenfolge, auch ohne vorheriges Verschieben, und löscht den Eintrag beim Schließen des Abschlussbildschirms.
- Gespeichert werden Zeilenschlüssel: Android `planned-<snapshotId>`, iOS `target-<snapshotId>`, beide `adhoc-<exerciseId>`. Auf Android stehen Zusatzübungen auch ohne Sätze darin und kommen so nach einem Kaltstart zurück; iOS merkt sich die hinzugefügten Zusatzübungen davon getrennt je Training. Android verschiebt und ergänzt erst, wenn die Planziele der Session geladen sind, damit eine gespeicherte Reihenfolge nicht aus einer leeren Liste neu berechnet wird.
- Ein Supersatz bewegt sich als Block; innerhalb wird nicht umsortiert. Die Blöcke entstehen immer aus der Standardreihenfolge (`orderIndex`, dann Zusatzübungen in Einfügereihenfolge; iOS hängt Zusatzübungen, die nur über ihre Sätze bekannt sind, nach ihrem ersten Satz an).
- `workout_plan_targets.orderIndex` und `supersetGroupId` bleiben unberührt. Sie gehören zur Identität der Planposition, die Coach, „Satzwerte übernehmen“ (unter „Planänderungen prüfen“) und Readiness nutzen.
- Die Reihenfolge ist nicht im Backup. Soll sie dort einmal hinein, dann als additives, nullable Feld mit `@EncodeDefault(NEVER)` und einer neuen Backup-Schemaversion (17; Schema 16 ist die Pause pro Planübung).

## Rekorde eines Trainings

`personal_records` (Android Room, iOS Trainingsgraph) hält je Übung und Typ nur den aktuellen Bestwert, ohne Verlauf; Dashboard, Statistik und Verlauf lesen diese Werte. Was ein Training geschafft hat, leiten beide Plattformen dagegen allein aus den Sätzen ab, mit `SessionRecords` in `:shared` (`shared/src/commonMain/kotlin/com/thrym/shared/workout/SessionRecords.kt`). Gespeichert wird dafür nichts, Room-Schema und Backup bleiben unverändert.

- Verglichen werden die Arbeitssätze des Trainings mit denen aller anderen Sessions. Arbeitssatz: kein Aufwärmsatz, Wiederholungen > 0, endliches Gewicht ≥ 0. Gewicht, Wiederholungen und e1RM (Epley, bei einer Wiederholung das Gewicht selbst) gelten je Satz, Volumen als Summe des Trainings; dessen früherer Bestwert zählt nur abgeschlossene Sessions. Werte ≤ 0 sind kein Rekord, eine Übung mit 0 kg hat also nur Wiederholungsrekorde. Bei Eigengewichtsübungen ist das Gewicht eine Zusatzlast; für sie (`addedLoadExerciseIds` bzw. `addedLoad`) zählen nur Gewicht und Wiederholungen, weil e1RM und Volumen der Zusatzlast allein nichts über die Übung sagen.
- Ein Rekord braucht einen Zuwachs von mindestens einem Schritt (0,1 kg, 1 Wdh, 1 kg Volumen). Gleichstand zählt nicht. Eine Übung ohne früheren Arbeitssatz hat keine Rekorde, sondern „erste Bestwerte“.
- `summarize` liefert die Tafel des Abschlusses, `liveImprovements` die Rekorde, die ein Log oder eine Änderung bringt (für Haptik und Screenreader-Ansage). Live braucht eine Bestmarke aus einem früheren Training und meldet nie Volumen; der Zuwachs bezieht sich in beiden Fällen auf den Bestwert vor dem Training.
- Den Marker an Satz und Übungskopf berechnet `SessionSetBadges` (`shared/.../workout/SessionSetBadges.kt`) aus denselben Sätzen: „PR“ für jeden Satz, der eine Zeile von `summarize` hält (ohne Volumen), die Marke für den ersten Arbeitssatz, der eine neue Marke von `StrengthMarks` erreicht.
- Die Feier nach „Beenden“ wählt `CompletionHighlights` (`shared/.../recognition/CompletionHighlights.kt`) aus der Tafel von `summarize`, den Marken des Trainings und den `CompletionFacts`: höchstens drei, je Übung einer, nur Gewinne.
- Android liest die Sätze über `StatisticsRepository.getSetsForExerciseList` (live vor und nach der Änderung, unter dem Mutation-Mutex), iOS aus dem Trainingsgraphen (`IOSWorkoutRecords.swift`).
- Die gespeicherten e1RM-Bestwerte folgen derselben Regel: Android über `WorkoutCalculations.calculateE1RM`, der iOS-Store (`SharedStateStore`) über `SessionRecords.estimatedOneRepMaxKg`. Ältere iOS-Builds speicherten eine Einzelwiederholung rein nach Epley (100 kg × 1 als 103,3 kg). Solche Werte repariert `repairLegacySingleRepE1rm` in `:shared` (`com.thrym.shared.backup`): Ein gespeicherter e1RM, der genau dem alten Bestwert der Sätze entspricht und über dem heutigen liegt, bekommt Wert und Zeitpunkt des heutigen Bestsatzes (bei Gleichstand der spätere). Dasselbe gilt, wenn ein Satz mit mehreren Wiederholungen den alten Bestwert erreicht, der Rekord aber noch das Datum der Einzelwiederholung trägt, die die alte Regel als spätere bevorzugte (85 kg × 1 und 77,5 kg × 4 ergeben beide 87,8 kg); die ID bleibt, alle anderen Rekorde bleiben, wie sie sind. Der iOS-Store ruft die Reparatur bei jedem Dekodieren auf (Start, Import, Vorschau, Wiederherstellung), Android beim Import und bei der Wiederherstellung, bevor die Rekorde geschrieben werden. Sie ist idempotent, braucht keine Markierung und ändert weder Backup-Format noch Room-Schema.

## Backup

- Format: JSON, `BackupPayloadV1` mit `formatVersion = 1` und `schemaVersion = 16` (`CURRENT_BACKUP_SCHEMA_VERSION`). Es enthält auch die Readiness-Daten, Satzvorgaben, Erfolgsbestätigung, den Satztyp `BACKOFF` und ab Schema 16 die Pause pro Planübung (`restSeconds` an `planExercises` und `workoutPlanTargets`, ohne Wert nicht im JSON). Der Validator lehnt `restSeconds` in Backups unter Schema 16 ab und erlaubt nur 15 bis 600 s in 15-s-Schritten (`PlanRestTime` in `:shared`, `com.thrym.shared.plans`). Modelle und Validator liegen in `:shared` (`com.thrym.shared.backup`). `data` nutzt sie über Typaliase. Beim Import werden nur aktive Plan-Konfigurationen auf die aktuelle Regelrevision umgestellt; historische Quellen bleiben erhalten.
- Android und iOS verwenden dasselbe Format aus `:shared`. Ein Backup ist sprachunabhängig, weil gespeicherte Werte keine übersetzten Texte enthalten (siehe Lokalisierung): Ein Export aus der deutschen Oberfläche importiert in die englische und umgekehrt.
- Ältere Backups ohne neuere Felder (Meta-Plan-Skips, Progression, Readiness, Satzvorgaben) lassen sich weiter importieren. Backups aus einer neueren App-Version werden mit einer klaren Meldung abgelehnt. Fehlende Felder bekommen sichere Standardwerte.
- **Umzug von IronLog:** Thrym ist wegen der neuen IDs eine neue App mit leerer Sandbox und sieht die IronLog-Daten nicht. Der Weg ist „Backup exportieren“ in den Einstellungen von IronLog und „Backup importieren“ in den Einstellungen von Thrym. Der Import ersetzt alle Trainingsdaten in Thrym; eingebaute Übungen, die erst Thrym kennt, ergänzt er (siehe Katalog-Nachpflege). IronLog-Backups (`formatVersion` 1, jede `schemaVersion` bis 15) und Thrym-Backups bis Schema 16 importieren auf beiden Plattformen. Diese Kompatibilität ist eine feste Zusage und braucht Tests, wenn sich das Format ändert. Abgesichert wird sie durch eingefrorene Golden-Backups von IronLog (Android 1.4.0 und iOS, Schema 15) in `IronLogBackupFixtures` (`:shared`, commonTest) und `data/src/test/resources/backup-fixtures/`, die beide `IronLogBackupFixtureImportTest` importieren. Die Fixtures sind per SHA-256 festgenagelt und werden nie geändert; schlägt ein solcher Test fehl, wird der Import-Code korrigiert.
- Vor jedem Import und jeder Wiederherstellung legt die App ein **internes Sicherheitsbackup** an und prüft es per SHA-256 (`FileRecoveryBackupStore`).
- Einstellungen (Einheiten, Design, Pausen-Timer, Scheiben …) und Erinnerungen sind **nicht** Teil des Backups. Nach einem Umzug müssen sie neu gesetzt werden.

## Einstellungen

`AppPreferences` (in `core:model`) wird per DataStore gespeichert. Standardwerte: metrisch, Wochenstart Montag, dunkles Design in der Darstellung Liquid Glass, Farbschema Amber, RPE als Intensitätssystem, getrennte Gewichtshistorie zwischen Einzel- und Meta-Plänen, automatischer Pausen-Timer aus (Standarddauer 120 s; eine Pause pro Planübung hat Vorrang und zählt immer herunter, Regel in `PlanRestTime.resolve`), Scheibenrechner an (Scheiben 25 bis 1,25 kg, Stange 20 kg), kein Deload-Modus, Backup-Erinnerung aus, Wochenziel an (ohne Historie Ziel 3).

## Kotlin Multiplatform (`:shared`)

Enthält den plattformneutralen Kern (`com.thrym.shared.*`): Transportmodelle, Backup-Format und -Validator, Progressionsregeln, Satzvorgaben (`plans`), Scheibenrechner (`plates`), Deload- und Auswertungslogik (`deload`, `analytics`), Trainingsbereitschaft (`readiness`), Tagesform/Satzintention (`readinessdata`), einen kanonischen Trainingsgraphen samt Store (`store`), Next-Set-Hinweise, Reihenfolge und Rekorde im laufenden Training (`workout`), Wochenziel, Meilensteine und Marken (`recognition`, siehe [`features/wochenziel-und-marken.md`](features/wochenziel-und-marken.md)), XP und Level (`gamification`, siehe [`features/level-und-xp.md`](features/level-und-xp.md)), den Import aus anderen Apps (`importing`: Formaterkennung, Parser, Zuordnung, Vorschau und Zusammenführen, siehe [`features/fremdimport.md`](features/fremdimport.md)) sowie Controller für Dashboard, Workout, Verlauf, Pläne, Statistik und Einstellungen.

Android nutzt daraus vor allem Backup-Format und Validator, Readiness, das rollierende Volumen der Statistik (`SharedRollingVolume`, siehe [`features/rollierendes-volumen.md`](features/rollierendes-volumen.md)), Progression (über `PortableProgressionAdapter`), Satzvorgaben, Scheibenrechner und die Einstellungs-Controller. Die Android-Datenhaltung bleibt Room. Die iOS-App bindet `:shared` als statisches Framework `Shared` ein, speichert den Trainingsgraphen aus `store` als JSON-Datei unter `Application Support/Thrym/training-state.json` und greift über `IosTrainingFeature` und `IosSettingsFeature` (`shared/src/iosMain`) auf den Kern zu, siehe [`ios-feature-parity.md`](ios-feature-parity.md). Einstellungen liegen auf iOS in `UserDefaults`.

`:shared` liefert überwiegend Werte und Codes (z. B. Reason-Codes der Progression und Bereitschaft), die die Plattformen in ihre lokalisierten Texte übersetzen. Ausnahme: Einige Fehlermeldungen aus `SharedStateStore` und den iOS-Brücken (`IosTrainingFeature`, `IosSettingsFeature`) sind feste deutsche Texte. iOS übersetzt sie über `ilSharedMessage` (`iosApp/ThrymIOS/SharedBootstrap.swift`), das den deutschen Text als Schlüssel im String-Katalog nachschlägt (Einträge mit `extractionState` `manual`). Wer eine solche Meldung ändert, zieht den Katalogeintrag im selben PR mit, sonst erscheint sie in der englischen Oberfläche auf Deutsch. Technische Meldungen des Backup-Validators und der Progressions-Lifecycle-Prüfung sind englisch und erscheinen, wenn sie die Oberfläche erreichen, unverändert.

Die Tests von `:shared` laufen über `./gradlew :shared:testAndroidHostTest`, **nicht** über `./gradlew test`. Die iOS-CI führt zusätzlich die Golden-Fixture-Tests (`IronLogBackupFixtureImportTest`) unter Kotlin/Native aus (`./gradlew :shared:iosSimulatorArm64Test`), weil die iOS-App den Kern nativ ausführt.

## Lokalisierung

Die App gibt es auf **Englisch** (Standard und Fallback) und **Deutsch**. Sie folgt der Systemsprache; ab Android 13 lässt sich die Sprache auch pro App wählen (`localeConfig` mit `en` und `de`), auf iOS in den Systemeinstellungen der App.

- **Android:** Jedes Modul mit UI-Texten hat `res/values/` (Englisch) und `res/values-de/` (Deutsch) mit denselben Schlüsseln. Gemeinsame Texte und Plurale liegen in `core:designsystem`, featurespezifische im Feature-Modul. Sprachneutrale Strings stehen nur in `values/` mit `translatable="false"`. ViewModels arbeiten mit Ressourcen-IDs oder lösen sie über `UiStrings` auf. Lint (`MissingTranslation`) und `.github/scripts/check-translations.py` sichern ab, dass beide Sprachen vollständig sind und die Platzhalter übereinstimmen.
- **iOS:** Zwei String-Kataloge: `iosApp/ThrymIOS/Localizable.xcstrings` für UI-Texte und `iosApp/ThrymIOS/Exercises.xcstrings` für die Namen der eingebauten Übungen. Schlüssel ist der deutsche Text (`sourceLanguage` `de`), jeder Eintrag hat eine `en`- und eine `de`-Lokalisierung, Mengen als Plural-Varianten. Die `developmentRegion` des Projekts ist `en`, damit Englisch der Fallback für andere Systemsprachen ist. Auch hier prüft `check-translations.py` Vollständigkeit und Platzhalter, allerdings nur für Schlüssel, die schon im Katalog stehen. Das generierte Projekt extrahiert keine Strings; neue Texte werden von Hand in den Katalog eingetragen (siehe [`iosApp/README.md`](../iosApp/README.md#lokalisierung)).
- **Gespeicherte Werte sind sprachneutral.** Enum-Konstanten wie `BRUST`, `RUECKEN`, `LANGHANTEL`, `WARMUP` oder `PLANNED_FAILURE` sind Speicherschlüssel in Room, im iOS-Store und im Backup. Übersetzt wird nur ihre Anzeige.
- **Eingebaute Übungen** werden unter ihrem deutschen kanonischen Namen gespeichert (Android-Seed `ExerciseSeedData.kt` in `core/database`, iOS-Katalog `DefaultExerciseCatalog` in `:shared`). Beide Plattformen übersetzen diese Namen nur für die Anzeige: Android über `BuiltInExerciseNames` (`core:designsystem`) mit `values/` und `values-de/exercise_names.xml`, iOS über `ilExerciseDisplayName` mit `Exercises.xcstrings`. Eigene Übungen erscheinen so, wie sie eingegeben wurden. Beide Plattformen lehnen eine neue eigene Übung ab, deren Name eine aktive Übung schon trägt oder der dem Namen einer eingebauten Übung in irgendeiner App-Sprache entspricht. So wird ein eigenes „Deadlift“ auch in der deutschen Oberfläche abgelehnt und steht nach einem Wechsel auf Englisch nicht doppelt in der Liste. Archivierte Übungen zählen nicht, weil die Übungsauswahl sie ausblendet und eine erfolglose Suche anbietet, den Begriff als eigene Übung anzulegen. Android prüft im Repository (`ExerciseRepositoryImpl`), iOS beim Anlegen im Editor (`IOSExerciseCreation.isNameTaken`, eingebaute Namen aus der kompilierten `Exercises`-Tabelle jeder Sprache); der gemeinsame Store prüft das nicht.
- **Namenstabelle in `:shared`:** `BuiltInExerciseNameTable` (`com.thrym.shared.catalog`) führt jede eingebaute Übung mit deutschem kanonischem und englischem Namen, dazu Platz für Aliasse (andere Schreibweisen, etwa aus dem Export einer anderen App; nur zum Erkennen, nie gespeichert). Gemeinsame Logik, die eine eingebaute Übung am Namen erkennen muss, nutzt diese Tabelle statt der Plattformressourcen. `BuiltInExerciseNameTableSyncTest` (app, JVM) hält sie mit `exercise_names.xml` und `Exercises.xcstrings` gleich.
- **Formatierung:** Zahlen und die Reihenfolge in Datumsangaben folgen der Geräteregion („82,5 kg“ auf Deutsch, „82.5 kg“ auf Englisch), Monats- und Wochentagsnamen der Sprache, in der die App tatsächlich angezeigt wird. Auf einem Gerät mit einer nicht unterstützten Sprache (etwa fr-FR) erscheinen Texte und Datumsnamen also einheitlich auf Englisch. Android bildet dafür aus der aufgelösten Ressourcensprache (`ui_language_tag`) und der Geräteregion ein eigenes Locale (`currentLocale()`, `Resources.uiLocale()` in `core:designsystem`). Vorbelegte Eingabefelder nutzen immer ASCII-Ziffern ohne Tausendertrennzeichen; nur das Dezimalzeichen (Komma oder Punkt) folgt der Sprache, wie auf iOS. Die Parser akzeptieren beide Dezimalzeichen und auch Ziffern anderer Schriften. Gewichte bleiben in kg gespeichert; lb ist nur Anzeige.
- **Sprachwechsel zur Laufzeit:** Android-ViewModels überleben einen Sprachwechsel. Sie halten deshalb sprachneutrale Daten (Übungen, Datumswerte) im UI-State, und erst die Composables lösen Namen und Datumstexte auf.

## Katalog-Nachpflege

Neue eingebaute Übungen werden an `ExerciseSeedData` und `DefaultExerciseCatalog` **angehängt**, damit eine Neuinstallation auf beiden Plattformen dieselben IDs vergibt (zurzeit 1 bis 81). Eine Neuinstallation seedet den aktuellen Katalog. Bestehende Daten bringt `BuiltInCatalogUpgrades` (`com.thrym.shared.catalog`) auf den aktuellen Stand:

- **Katalogversionen:** Version 1 ist der Katalog von IronLog (79 Übungen). Jeder Eintrag in `BuiltInCatalogUpgrades.steps` hebt die Version; Version 2 ergänzt „Antirotations-Kabelzug (einarmig)“ und „Pallof Press“, Version 3 schlüsselt die eingebauten Beinübungen von `BEINE` auf `QUADRIZEPS` und `BEINBIZEPS` um (siehe Muskelgruppen). Ein Schritt (`BuiltInCatalogStep`) bekommt die Übungsliste und gibt sie geändert zurück; neue Zeilen erhalten die nächste freie ID. Er muss idempotent sein und darf eigene Übungen und vom Nutzer geänderte eingebaute Übungen nicht anfassen. `ReassignBuiltInMuscleGroups` ändert eine Zeile deshalb nur, solange sie noch eingebaut ist (`isCustom == false`), den kanonischen Namen trägt und exakt die alte primäre und sekundäre Zuordnung hat (`LEGS_BEFORE_SPLIT`; Groß- und Kleinschreibung, Leerzeichen und die Reihenfolge der sekundären Gruppen zählen nicht, weil der iOS-Editor sie beim Speichern umsortiert).
- **Ergänzen ohne Dubletten:** `AddBuiltInExercises` überspringt eine Übung, wenn irgendeine Zeile (eigen oder eingebaut, auch archiviert) schon ihren deutschen oder englischen Namen trägt, ohne Rücksicht auf Groß- und Kleinschreibung und Leerzeichen. Die vorhandene Zeile bleibt unverändert.
- **App-Start:** Die erreichte Version steht lokal, nicht in den Daten und nicht im Backup: Android in den SharedPreferences `built_in_catalog`, iOS in `UserDefaults` (`thrym.builtInCatalogVersion`). Fehlt sie, gilt Version 1. Beim Start laufen nur die Schritte darüber, danach wird die aktuelle Version notiert. Android: `BuiltInCatalogMaintenance` (`data`), gestartet aus `ThrymApplication`, schreibt in einer Room-Transaktion. iOS: `SharedStateStore` beim Laden der Datei (mit `IosCatalogVersionStore`). Die Version verhindert, dass eine auf iOS umbenannte eingebaute Übung bei jedem Start neu angelegt wird.
- **Import:** Ein Backup trägt keine Katalogversion. Deshalb laufen dort alle Schritte ab Version 1 (`upgradeImported`), auf Android in `importVerifiedBytes`, auf iOS in allen Importmethoden von `SharedStateStore`. Ein altes IronLog-Backup bekommt so die neuen Übungen, ein neueres keine Dubletten. Die Vorschau zeigt das Backup, wie es ist. Bekannte Grenze: Hat ein Nutzer eine der ergänzten Übungen auf iOS umbenannt und dieses Backup später importiert, kommt sie ein zweites Mal hinzu.
- **Wiederherstellung:** iOS legt die lokale Katalogversion mit jedem Wiederherstellungspunkt ab (`catalogVersion` im Eintrag von `recovery-backups.json`, nicht im Backup selbst). `restoreWithRecovery` führt nur die Schritte darüber aus; ein rückgängig gemachter Import bringt den alten Stand also genau zurück, auch mit umbenannten eingebauten Übungen. Ältere Punkte ohne Angabe gelten als Version 1. Android speichert keine Version am Wiederherstellungspunkt und pflegt ab Version 1 nach. Das genügt dort, weil Android eingebaute Übungen weder umbenennen noch ändern lässt.
- **Daten zurücksetzen:** iOS seedet den ganzen aktuellen Katalog neu. Android behält die eingebauten Zeilen, löscht die eigenen Übungen und ergänzt in derselben Transaktion fehlende eingebaute Übungen. So kommt etwa eine eingebaute „Pallof Press“ zurück, die beim Start wegen einer gleichnamigen eigenen Übung übersprungen wurde.
- **Import aus anderen Apps:** Er baut auf den lokalen Daten auf, die schon auf dem aktuellen Katalogstand sind, und braucht deshalb keinen eigenen Schritt. Neue eigene Übungen, die er anlegt, bekommen nur wählbare Muskelgruppen (siehe [`features/fremdimport.md`](features/fremdimport.md)).
- Room-Version und Backup-Schema bleiben dafür unverändert.

## Muskelgruppen

`MuscleGroup` gibt es zweimal mit denselben Konstanten: in `core/model` (Android) und in `:shared` (`WorkoutModels.kt`, auch für iOS). Die Namen sind Speicherschlüssel in Room, im iOS-Store, in Backups und in den Muskelkater-Angaben des Check-ins. Neue Gruppen werden **angehängt**, nichts wird umbenannt oder umsortiert.

- **Beine aufgeteilt:** `QUADRIZEPS` und `BEINBIZEPS` (Anzeige „Quadrizeps“/„Beinbizeps“, englisch „Quads“/„Hamstrings“) ersetzen `BEINE` für neue Auswahl. `BEINE` bleibt gültig, weil alte Backups (auch das Golden-Fixture mit Muskelkater `BEINE`), Check-ins und eigene Übungen den Wert tragen und `Map<MuscleGroup, Int>` streng decodiert wird. Eigene Übungen werden nicht automatisch umgestellt; sie zeigen „Beine“, bis man im Editor eine andere Gruppe wählt. Die eingebauten Beinübungen stellt Katalogversion 3 um, beim Start und nach jedem Import.
- **Eine Quelle für Auswahl und Reihenfolge:** `MuscleGroupOrder` (`com.thrym.shared.model`) legt die Anzeigereihenfolge fest (Oberkörper, Arme, Beine, Core; `BEINE` steht bei den Beingruppen) und welche Gruppen wählbar sind (`SELECTABLE`, ohne `BEINE`). Android liest das über `MuscleGroup.displayOrder`/`selectable`, iOS über `ILMuscleGroups` (`Models/MuscleGroups.swift`), das auch die einzigen Anzeigenamen auf iOS liefert.
- **Editor, Filter, Check-in:** Bibliotheksfilter, Übungsauswahl und Muskelkater-Abfrage bieten nur die wählbaren Gruppen. Der Übungseditor zeigt zusätzlich einen Altwert, den die bearbeitete Übung schon hat, samt Hinweis; ohne Änderung bleibt die Zuordnung beim Speichern gleich (auch auf iOS, wo der Editor unbekannte Werte früher auf `BRUST` setzte). Ein gespeicherter Check-in mit `BEINE` zeigt den Wert weiter an.
- **Statistik:** Die MEV/MAV/MRV-Schwellen stehen in `MuscleVolumeLandmarks` (`:shared`, mit Quellen im Kommentar). `MuscleVolumeCalculator` (Android) und `SharedTrainingAnalytics` lesen dieselben Werte; jede Gruppe hat eine Schwelle (`when` über alle Konstanten). Das Wochenvolumen zeigt jede wählbare Gruppe, auch mit 0 Sätzen, und eine Zeile „Beine“ nur in Wochen, in denen Altdaten dafür Volumen bringen. Weil Version 3 die eingebauten Übungen umschlüsselt, ändert sich die Aufteilung auch für vergangene Wochen.

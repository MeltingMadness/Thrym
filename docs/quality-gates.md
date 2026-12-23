# Quality Gates und SLOs

## Verbindliche PR-Gates

Die acht Gates gelten für Pull Requests. Bis auf Gate 6 prüfen sie Debug-Builds. Sie entscheiden über den Merge, nicht über die Release-Freigabe.

**Android** (`.github/workflows/android-ci.yml`):

1. **Unit-Tests:** `./gradlew test` und `./gradlew :shared:testAndroidHostTest` müssen grün sein. Die KMP-Tests von `:shared` laufen nicht über `test`; die CI führt beide im selben Schritt aus.
2. **Lint:** `./gradlew lintDebug` darf keine Lint-Errors enthalten. Dazu gehört `MissingTranslation`: Jeder String in `res/values/` (Englisch) braucht eine Entsprechung in jedem Übersetzungsordner (`values-de/`, `values-fr/`, `values-es/`, `values-pt/`, `values-ru/`, `values-b+zh+Hans/`, `values-ja/`).
3. **Übersetzungen vollständig:** `python3 .github/scripts/check-translations.py` muss grün sein. Es prüft, dass jeder Text in allen acht Sprachen vorliegt und die Platzhalter (`%1$s`, `%d`, `%@` …) übereinstimmen; Plurale brauchen die Kategorien ihrer Sprache (Englisch und Deutsch `one`/`other`, Französisch, Spanisch und Portugiesisch zusätzlich `many`, Russisch `one`/`few`/`many`/`other`, Chinesisch und Japanisch `other`). Der Android-Job `unit-lint-build` prüft damit `values/` gegen alle Übersetzungsordner (`--platform android`), der iOS-Job die String-Kataloge `Localizable.xcstrings` und `Exercises.xcstrings` (`--platform ios`). Lokal prüft der Aufruf ohne Option beide Plattformen. Auf iOS prüft das Skript nur Schlüssel, die schon im Katalog stehen: Das generierte Projekt extrahiert keine Strings, ein neues SwiftUI-Literal ohne Katalogeintrag fällt also nicht auf und muss von Hand eingetragen werden (siehe [`iosApp/README.md`](../iosApp/README.md#lokalisierung)).
4. **Build:** `./gradlew assembleDebug` muss erfolgreich bauen.
5. **Instrumentation-Smoke:** `connectedDebugAndroidTest` muss in CI (Emulator API 35, Animationen aus) grün sein und nachweislich Tests ausgeführt haben. Der Zero-Tests-Guard (`.github/scripts/guard-zero-tests.py`) schlägt bei fehlenden Reports, 0 ausgeführten Tests, Fehlern oder einer nur teilweise gelaufenen Smoke-Suite fehl: Jede Klasse aus `EXPECTED_TEST_CLASSES` muss mindestens einen Test ausgeführt haben, insgesamt mindestens `MIN_TEST_COUNT` (15). Wer eine dieser Testklassen umbenennt oder entfernt, passt die Liste im Skript an. Die Suite enthält auch die Tests für beschädigte Datenbank (`DatabaseSafeguardTest`), interne Kopien (`SafetyCopyLifecycleTest`), Ordner-Sicherung (`FolderBackupProviderTest`) und den [Speichervergleich](#speichervergleich).
6. **Start der Release-App:** Der Job `release-start` baut die mit R8 verkleinerte Release-APK und startet sie auf einem Emulator (API 35), siehe [unten](#start-der-release-app).

**iOS** (`.github/workflows/ios-ci.yml`, Job `simulator-build-test`, Runner `macos-26` mit Xcode 26.6):

7. **Generator-Drift:** `python3 iosApp/generate_project.py` darf am eingecheckten `iosApp/ThrymIOS.xcodeproj` nichts ändern. Wer Swift-Dateien oder Ressourcen hinzufügt, entfernt oder umbenennt, committet das neu erzeugte Projekt mit.
8. **Build und Tests:** Zuerst muss `./gradlew :shared:iosSimulatorArm64Test --tests 'com.thrym.shared.backup.IronLogBackupFixtureImportTest'` grün sein. Damit laufen die Golden-Fixture-Tests für den Import alter IronLog-Backups auch unter Kotlin/Native, mit dem die iOS-App `:shared` ausführt; Gate 1 prüft `:shared` nur auf der JVM. Danach muss `xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO` grün sein. Der Build erzeugt dabei `Shared.framework` mit Gradle und JDK 17. Wie auf Android schlägt der Job fehl, wenn kein Test lief (Zero-Tests-Guard über das `xcresult`-Bundle).

Merge-fähig ist nur, wer alle acht Gates grün bekommt. Branch Protection ist als manuelle GitHub-Einstellung einzurichten (siehe [`release-envelope.md`](release-envelope.md)).

## Start der Release-App

Alle anderen Android-Gates laufen mit dem Debug-Build. Nur `release-start` merkt, wenn R8 etwas entfernt, das die App braucht, wenn der Release-Build beim Start abstürzt oder wenn ein Update Trainings verliert. `.github/scripts/release-start-test.py` bedient dafür die echte Oberfläche:

- **Neu installiert:** Einführung, Startseite, Beenden erzwingen, zweiter Start, Backup über den Dateidialog des Systems importieren, wieder exportieren, beide Dateien vergleichen.
- **Update:** alte APK installieren, Backup importieren und exportieren, neue APK darüber installieren, zweimal starten, Startseite und Verlauf öffnen, exportieren und mit dem Export der alten Version vergleichen.

Jeder Absturz und jedes ANR der App lässt den Job scheitern, ebenso jeder verschwundene oder veränderte Datensatz. Zusätzliche Felder im Backup sind erlaubt. Bei einem Fehler liegen Screenshot und Log im Artefakt `reports-release-start`.

Die alte Version steht als `OLD_COMMIT` im Workflow. Der Commit muss von `main` aus erreichbar bleiben. Nach der ersten Veröffentlichung gehört dort die älteste Version hinein, die Nutzer noch haben. Der Job signiert beide APKs mit einem Schlüssel, der nur für diesen Lauf entsteht; den Release-Schlüssel kennt die CI nicht.

Lokal, nur gegen einen Emulator (das Skript bricht ab, wenn Thrym dort schon installiert ist):

```sh
./gradlew :app:assembleRelease
python3 .github/scripts/release-start-test.py \
  --apk app/build/outputs/apk/release/app-release-unsigned.apk --fresh-only
```

Für den Update-Teil statt `--fresh-only` die Optionen `--old-apk <alte APK>` und `--old-source <Quellbaum der alten Version>` angeben. Liegt eine `keystore.properties` vor, heißt die gebaute Datei `app-release.apk`.

## Speichervergleich

`StoreParityTest` (`app/src/androidTest/.../data/parity/`) führt 50 feste Zufallsfolgen mit je 200 Schritten auf Room mit den Repositories und auf dem iOS-Speicher `SharedStateStore` aus und vergleicht nach jedem Schritt die Backups beider Seiten. Schlägt er fehl, nennt er den Startwert, die kürzeste gefundene Schrittfolge und den ersten Unterschied. Wiederholen:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.thrym.app.data.parity.StoreParityTest \
  -Pandroid.testInstrumentationRunnerArguments.paritySeed=<Startwert>
```

`paritySteps=<A+B+…>` spielt zusätzlich eine kurze Schrittfolge ab (Trennzeichen ist `+`, weil Gradle solche Werte am Komma abschneidet), `paritySequences=<n>` ändert die Zahl der Folgen. Gewollte Unterschiede stehen im Kommentar in `ParityStep.kt` und `StoreParityTest.kt`.

Der iOS-Speicher läuft dabei auf Android, nicht unter Kotlin/Native. ViewModels, `IosTrainingFeature` und Swift prüft der Test nicht.

## Metrik-Ziele (teamweit)

- Coverage wird aktuell weder gemessen noch in CI erzwungen. Das Ziel von mindestens 60 % Unit-Test-Coverage auf Domain-, Repository- und ViewModel-Schicht ist eine Absicht, kein bestehendes Gate.
- Kritische Flows (Navigation, Workout-Datenpfad) sollen Smoke-Tests besitzen. Der aktuelle Instrumentation-Smoke ist der nachgewiesene Kern davon.
- UI-Tests lösen Texte über Ressourcen bzw. den String-Katalog auf, damit sie in jeder Sprache laufen.
- P0/P1-Defects nach Release: 0 offene Defects nach 5 Werktagen.

## Defect-SLO

- P0: Fix/Hotfix innerhalb von 24 h.
- P1: Fix innerhalb von 3 Werktagen.
- P2: Fix innerhalb von 1 Sprint.
- P3: Backlog, priorisiert nach Nutzen/Risiko.

## Nachweis in CI

- Pflichtartefakte: Unit-Test-Report, Lint-Report und AndroidTest-Report, bei einem Fehler auch `reports-release-start` (Android) sowie das Testergebnis `ThrymIOS.xcresult` mit Zusammenfassung (iOS).
- Debug-PR-Gates und Release-Evidence sind getrennt: Auf `main` und bei `v*`-Tags baut der `release-build`-Job zusätzlich `:app:assembleRelease` und `:app:bundleRelease` **ohne** Signing-Secrets. Die daraus hochgeladenen APK/AAB/Mapping/Manifest-Artefakte sind unsignierte CI-Evidence, kein Release. Signierung und Veröffentlichung sind manuelle Schritte (siehe [`release-envelope.md`](release-envelope.md)).
- Merge und Release-Freigabe sind zwei verschiedene Entscheidungen: Grüne Debug-Gates erlauben den Merge, eine Freigabe erfordert zusätzlich die Release-Evidence und die signierte, versionierte Auslieferung.

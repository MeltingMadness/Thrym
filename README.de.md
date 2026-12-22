<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/lockup-light.svg">
    <img src="docs/brand/lockup-dark.svg" alt="Thrym" width="300">
  </picture>
</h1>

[English](README.md) · **Deutsch**

[![Android CI](https://github.com/MeltingMadness/Thrym/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/MeltingMadness/Thrym/actions/workflows/android-ci.yml)
[![iOS CI](https://github.com/MeltingMadness/Thrym/actions/workflows/ios-ci.yml/badge.svg?branch=main)](https://github.com/MeltingMadness/Thrym/actions/workflows/ios-ci.yml)
[![Lizenz: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

Thrym ist ein Trainingstagebuch für Krafttraining auf Android und iPhone, das komplett offline funktioniert. Du planst dein Training, loggst Sätze im Studio mit wenigen Tipps, und ein Progressions-Coach schlägt dir die nächsten Ziele vor. Ob du sie übernimmst, entscheidest du. Deine Daten bleiben auf deinem Gerät: kein Konto, kein Server, keine Werbung, kein Tracking. Die App gibt es in acht Sprachen. Beide Apps sind nativ: Android nutzt Kotlin und Jetpack Compose, iOS nutzt SwiftUI, und die gemeinsame Trainingslogik liegt in einem Kern aus Kotlin Multiplatform.

> Die englische [README.md](README.md) ist die Referenz. Bei Abweichungen gilt sie.

## Bilder

Beide Apps mit erfundenen Trainingsdaten:

| | Nächstes Training | Sätze loggen | Progressions-Coach | Verlauf pro Übung |
|---|---|---|---|---|
| **Android** | <img src="docs/bilder/de/start-android.webp" alt="Startseite mit dem nächsten Training Pull, seinen Übungen und dem Wochenziel in Thrym auf Android" width="150"> | <img src="docs/bilder/de/training-android.webp" alt="Laufendes Training mit geloggten Sätzen Bankdrücken und vorbelegtem Gewicht und Wiederholungen in Thrym auf Android" width="150"> | <img src="docs/bilder/de/coach-android.webp" alt="Vorschläge des Progressions-Coachs mit neuen Zielgewichten und Begründung in Thrym auf Android" width="150"> | <img src="docs/bilder/de/statistik-android.webp" alt="Statistik der Kniebeuge mit Verlaufskurve, Rekorden und runden Marken in Thrym auf Android" width="150"> |
| **iPhone** | <img src="docs/bilder/de/start-iphone.webp" alt="Startseite mit dem nächsten Training Pull, seinen Übungen und dem Wochenziel in Thrym auf dem iPhone" width="150"> | <img src="docs/bilder/de/training-iphone.webp" alt="Laufendes Training mit geloggten Sätzen Bankdrücken und vorbelegtem Gewicht und Wiederholungen in Thrym auf dem iPhone" width="150"> | <img src="docs/bilder/de/coach-iphone.webp" alt="Vorschläge des Progressions-Coachs mit neuen Zielgewichten und Begründung in Thrym auf dem iPhone" width="150"> | <img src="docs/bilder/de/statistik-iphone.webp" alt="Statistik der Kniebeuge mit Verlaufskurve, Rekorden und runden Marken in Thrym auf dem iPhone" width="150"> |

## Auf einen Blick

| | |
|---|---|
| **Android** | Android 8.0 oder neuer (API 26), Target-API 35 |
| **iOS** | iPhone mit iOS 17 oder neuer |
| **Sprachen** | Englisch (Standard), Deutsch, Französisch, Spanisch, Portugiesisch (Brasilien), Russisch, vereinfachtes Chinesisch und Japanisch. Die Texte auf Französisch, Spanisch, Portugiesisch, Russisch, Chinesisch und Japanisch sind maschinell übersetzt und noch nicht von Muttersprachlern geprüft; Korrekturen sind willkommen. Die App folgt der Gerätesprache. Ab Android 13 lässt sich die Sprache für Thrym auch einzeln in den Systemeinstellungen festlegen. |
| **Status** | Beta. Thrym wird von einer Gruppe Beta-Tester auf Android und iOS getestet (iOS über TestFlight). Öffentliche Downloads gibt es noch nicht, du baust die App also vorerst selbst aus dem Quellcode. Die Verteilung über GitHub Releases, F-Droid und den App Store ist geplant. |
| **Lizenz** | [Apache License 2.0](LICENSE) für den Quellcode. Name, Logo und Icon sind davon ausgenommen, siehe [Lizenz](#lizenz). |

## Funktionen

| Bereich | Was die App kann |
|---|---|
| **Erster Start** | Eine kurze Einführung, die auch die Gewichtseinheit (kg/lb) abfragt; entfällt automatisch, wenn schon Trainingsdaten da sind |
| **Startseite** | Training starten (vorgeschlagener Plan, anderer Plan, Meta-Plan oder freies Training), eine Liste „Offen“ mit dem, was auf dich wartet (Progressionsvorschläge prüfen, Deload-Hinweis und Deload-Modus mit halben Sätzen oder −15 % Gewicht, Angebot zum leichteren Wiedereinstieg nach drei Wochen Pause), das Wochenziel mit einer Serie, die eine Deload-Woche oder eine verdiente Pufferwoche am Leben hält, ein täglicher Check-in zur Tagesform, ein einmaliger Hinweis auf die automatische Sicherung nach dem dritten Training, eine Meldung, wenn diese Sicherung fehlgeschlagen ist, und optionale Spielelemente (Level und Kapitel der Heldenreise; ab Werk aus) |
| **Statistik** | Trainingstrend, Volumenverlauf über 8 Wochen, Wochenvolumen pro Muskelgruppe (MEV/MAV), neue Rekorde, Cardio-Minuten pro Woche und rollierendes Volumen über 30/60/90/365 Tage oder seit Beginn, mit Planfilter und Vergleich zum Zeitraum davor |
| **Training** | Direktes Loggen mit vorbelegten Werten (Gewicht, Wiederholungen), aufklappbare Zusatzfelder (RPE/RIR, Satztyp, Satzabsicht, Scheibenrechner), Satztypen Normal/Aufwärmen/Drop/Versagen, Cardio mit Zeit, Strecke oder Intervallen, Lastverteilung für Geräte mit mehreren Hebelarmen (Ladung oben, Mitte und unten, angezeigt als „50 kg (20 · 20 · 10)“), Pausentimer (auch auf dem Sperrbildschirm: Android-Benachrichtigung, iOS Live Activity), Supersätze, Übungen und Supersätze während des Trainings verschieben, eine Planübung an ihrem Platz ersetzen, wenn ein Gerät besetzt ist (mit der Wahl, ob das Training zum Verlauf der neuen Übung zählt), Alternativen per Tipp unter jeder Planübung, Mehrfachauswahl beim Hinzufügen von Übungen, Live-Erkennung persönlicher Rekorde mit dem Zuwachs gegenüber dem bisherigen Bestwert, ein Abschlussknopf am Ende der Liste, sobald alle geplanten Sätze geloggt sind, vorzeitiges Beenden mit offenen Sätzen und eine Zusammenfassung mit Trainingsnummer, Wochenziel, Jubiläen und Comebacks sowie einer Rekordtafel, die auch zum ersten Mal erreichte runde Marken (etwa 100 kg) nennt |
| **Pläne** | Trainingspläne mit Zielen und optional einzelnen Satzzielen pro Übung, Meta-Pläne (Rotation durch mehrere Pläne, auch mit „Überspringen“), 19 fertige Programme für 2 bis 6 Tage pro Woche, die du ansiehst und als eigene, änderbare Kopie hinzufügst, Prozentprogramme wie 5/3/1, die ihre Gewichte aus deinem Trainingsmaximum berechnen (fertig oder selbst gebaut, auch über mehrere Wochen), Progressionsschema, Alternativen und optional eine eigene Pause pro Planübung (zählt immer herunter und hat Vorrang vor dem globalen Pausentimer); nach einem Training mit ersetzter Übung wählst du, ob sie als Alternative gemerkt wird, die Übung im Plan ersetzt oder der Plan bleibt |
| **Progressions-Coach** | Nach dem Training: Vorschläge für neue Ziele, die erst nach deiner Bestätigung in den Plan übernommen werden |
| **Verlauf** | Alle Trainings (seitenweise) mit Suche und Filtern nach Zeitraum und Plan, Detailansicht zum Korrigieren oder Löschen einzelner Sätze und für eine Trainingsnotiz, Löschen per Wischen; bei eingeschalteten Spielelementen ein Bereich „Erfolge“ mit deinem Stand auf der Heldenreise, ihren acht Kapiteln und wofür es XP gibt |
| **Übungen** | Übungsbibliothek mit Suche und Muskelfilter, Kennzahlen pro Übung (Einheiten, zuletzt trainiert), eigene Übungen (in der Bibliothek oder direkt aus der Übungsauswahl angelegt, vorbelegt mit einem Suchbegriff ohne Treffer), Schalter für Lastverteilung pro Übung (auch für eingebaute Übungen), Archivieren, Statistik pro Übung (Rekorde, geschätztes 1RM, Verlaufsdiagramm, erreichte runde Marken) |
| **Einstellungen** | Einheiten (kg/lb), erster Wochentag, Erscheinungsbild (Stil Liquid Glass oder Ember, 7 Farbschemata, hell/dunkel/System, Dynamic Color), reduzierte Bewegung, RPE/RIR/aus, Wochenziel, Pausentimer, Scheiben und Stangengewicht, Trainingserinnerungen, optionale automatische Sicherung in einen Ordner deiner Wahl, Backup-Export und -Import mit optionaler Erinnerung, Import aus Liftin, Alpha Progression und Boostcamp (Trainings, dazu Pläne aus Alpha Progression), interne Sicherheitskopien, die sich einzeln wiederherstellen lassen, Problembericht per E-Mail, Open-Source-Lizenzen der App und ihrer Komponenten |

Die Tabelle beschreibt die Android-App, die funktionale Referenz ist. Die iOS-App deckt dieselben Bereiche ab. Ihren aktuellen Stand und was auf iOS geprüft ist, hält [`docs/ios-feature-parity.md`](docs/ios-feature-parity.md) fest. Manche Funktionen hängen von der Plattform ab, zum Beispiel Dynamic Color, das Android 12 oder neuer braucht.

## Datenschutz

Die vollständige Datenschutzerklärung für die Store-Einträge steht auf der Website: [meltingmadness.github.io/Thrym/de/privacy](https://meltingmadness.github.io/Thrym/de/privacy/). Kurz gesagt:

- **Die Daten bleiben auf dem Gerät.** Trainings und Pläne werden lokal gespeichert: auf Android in einer Room/SQLite-Datenbank, auf iOS im Ordner „Application Support“ der App. Auch die Einstellungen bleiben auf dem Gerät. Thrym hat keinen Server und keine Cloud-Synchronisation und enthält keine SDKs für Analyse, Werbung oder Absturzberichte. Daten verlassen die App nur, wenn du sie exportierst, einen Ordner für die automatische Sicherung wählst oder selbst einen Bericht verschickst.
- **Verlierst du dein Handy, brauchst du ein Backup an einem anderen Ort.** Ohne ein solches sind deine Trainings weg, und niemand kann sie wiederherstellen. Das gilt, wenn du weder einen Ordner für die Sicherung gewählt noch einen Export woanders gespeichert hast, und auch, wenn dein Ordner nur auf dem Handy liegt. Auf iOS zählt auch deine normale Gerätesicherung, wenn sie eingeschaltet ist.
- **Keine Internet-Berechtigung auf Android.** Die App fordert `android.permission.INTERNET` nicht an. Das zusammengeführte Manifest enthält `ACCESS_NETWORK_STATE`, das WorkManager (für Erinnerungen) hinzufügt. Diese Berechtigung lässt die App nur prüfen, ob eine Verbindung besteht. Daten senden oder empfangen kann sie damit nicht.
- **Sicherungen des Systems.** Auf Android sind die Daten von Thrym von der Cloud-Sicherung des Systems ausgenommen. Die direkte Übertragung vom alten auf ein neues Handy ist ab Android 12 erlaubt. Ob Thrym dabei mitkommt, hängt aber vom Gerät ab, verlass dich also nicht darauf. Auf iOS sind die Daten der App wie bei jeder anderen App in deiner normalen Gerätesicherung (iCloud oder Computer) enthalten, wenn du sie eingeschaltet hast.
- **Backups sind Dateien, über die du bestimmst.** Ein Backup ist eine JSON-Datei mit deinem gesamten Trainingsverlauf. Sie ist nicht verschlüsselt, bewahre sie also sicher auf. Du kannst jederzeit eine exportieren und bestimmst in der Dateiauswahl, wohin sie geht.
- **Automatische Sicherung in einen Ordner deiner Wahl.** Sie ist aus, bis du unter **Einstellungen → Automatische Sicherung** einen Ordner wählst. Dann speichert Thrym dort nach jedem Training, nach einem Import und nach dem Wiederherstellen einer internen Kopie ein Backup. Jede Datei liest es zur Prüfung zurück, bevor es ältere löscht, und behält die 10 neuesten sowie die neueste aus jedem der letzten 12 Monate, in denen es eine gibt. Dateien, die es nicht selbst geschrieben hat, rührt es nicht an. Thrym schreibt nur Dateien in den Ordner und sendet nichts. Gehört der Ordner zu einer Cloud-App, kann diese sie hochladen.
- **Interne Sicherheitskopien.** Thrym behält außerdem einige Kopien auf dem Gerät: nach jedem Training und vor einem Import, einem Wiederherstellen oder einem Zurücksetzen. Jede davon lässt sich in den Einstellungen wiederherstellen. Sind die gespeicherten Daten beschädigt, legt Thrym die beschädigte Datei beiseite und bietet die neueste gute Kopie an. Deinstallierst du die App oder verlierst du das Handy, sind auch diese Kopien weg.
- **Neues Handy.** Wähle auf dem alten Handy **Backup exportieren** und auf dem neuen **Backup importieren**, oder importiere die neueste Datei aus deinem Sicherungsordner. Das geht auch zwischen Android und iOS. Der Import ersetzt die Daten auf dem neuen Handy. Einstellungen sind nicht im Backup, und den Ordner wählst du dort neu.
- **Berichte nur, wenn du sie verschickst.** **Problem melden** in den Einstellungen fasst deinen eigenen Text mit App-Version, Betriebssystemversion, Gerätemodell und Uhrzeit zusammen. Nach einem Absturz speichert Thrym einen Bericht auf dem Gerät und fragt bei einem späteren Start einmal, ob du ihn ansehen willst. Er enthält dieselben technischen Angaben, die Art des Fehlers und die Stellen im Code, aber keine Trainingsdaten. Du siehst zuerst den ganzen Text. **Senden** öffnet deine Mail-App mit einer E-Mail an support@m4zworks.de, und verschickt wird erst etwas, wenn du diese E-Mail selbst abschickst.

## Name

Thrym hieß früher **IronLog**. Backups aus IronLog (Backup-Format 1, Schemaversion bis 15) lassen sich weiterhin unter **Einstellungen → Backup importieren** einlesen, auf Android und iOS. Ein ungültiges Backup oder eines aus einer neueren App-Version wird mit einer Meldung abgelehnt, und deine Daten bleiben unverändert.

## Aus dem Quellcode bauen

**Android:** Du brauchst JDK 17 und ein Android SDK mit den Plattformen 35 und 37.0 und build-tools 36.0.0. Gradle findet das SDK über `ANDROID_HOME` oder eine Datei `local.properties` mit `sdk.dir=...`.

```bash
./gradlew assembleDebug                      # → app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                       # bauen und auf ein angeschlossenes Gerät installieren
./gradlew test :shared:testAndroidHostTest   # Unit-Tests (`test` allein lässt die gemeinsamen KMP-Tests aus)
./gradlew lintDebug                          # Lint
```

**iOS:** Du brauchst einen Mac mit Xcode 26, Python 3 und JDK 17. Eine Build-Phase im Xcode-Projekt ruft Gradle auf, um das gemeinsame Kotlin-Framework zu bauen.

```bash
python3 iosApp/generate_project.py           # iosApp/ThrymIOS.xcodeproj erzeugen
xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS \
  -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO
```

Simulator-Builds brauchen keine Signierung. Um Thrym auf deinem eigenen iPhone laufen zu lassen, trägst du dein Apple-Team und eine eigene Bundle-ID in eine lokale, nicht versionierte Konfigurationsdatei ein. [`CONTRIBUTING.md`](CONTRIBUTING.md) beschreibt das ausführlich, zusammen mit Voraussetzungen, Tests und CI-Prüfungen (auf Englisch).

**Anzeigename:** Der sichtbare App-Name steht an genau einer Stelle: `appDisplayName` in [`branding.properties`](branding.properties). Android liest ihn beim Bauen. Auf iOS danach `python3 iosApp/generate_project.py` ausführen.

## Aufbau des Projekts

```
app/                 Android-Einstieg: MainActivity, Dependency Injection (Koin), Navigation, Absturzberichte
core/
  model/             Domänenmodelle und Repository-Schnittstellen
  common/            Logik ohne UI: Formatierung, AppLogger, Progressions-Engine, Deload, Scheiben
  database/          Room-Entities, DAOs, Migrationen, exportierte Schemata (core/database/schemas/)
  designsystem/      Theme, Design-Tokens, gemeinsame Compose-Komponenten, String-Ressourcen, Schriften
data/                Repository-Implementierungen, Einstellungen (DataStore), Backup, automatische Ordner-Sicherung, Erinnerungen
feature/             Android-Bildschirme: Startseite, Training, Pläne, Progression, Verlauf,
                     Übungen, Statistik, Einstellungen, Onboarding
shared/              Kotlin-Multiplatform-Kern für Android und iOS: Backup-Format und Validator,
                     Progressionsregeln, Auswertungen, Tagesform, Scheiben, der Text der Problem- und
                     Absturzberichte und der Trainingsspeicher von iOS
iosApp/              Native SwiftUI-App (ThrymIOS), ihre Tests (ThrymIOSTests) und der Projektgenerator
```

Die Datenschicht auf Android nutzt Room. Die iOS-App speichert den gemeinsamen Trainingsgraphen als JSON-Datei und nutzt dieselben Regeln aus `:shared`. Mehr dazu in [`docs/architektur.md`](docs/architektur.md).

## Dokumentation

Die internen Design- und Technikdokumente in `docs/` sind auf **Deutsch**.

| Datei | Inhalt |
|---|---|
| [`docs/architektur.md`](docs/architektur.md) | Module, Schichten, Datenbankschema, Backup-Format, Invarianten |
| [`docs/design-system.md`](docs/design-system.md) | Aktuelles Design (Liquid Glass, Ember als Option): Farbschemata, Typografie, Komponenten |
| [`docs/brand/README.md`](docs/brand/README.md) | Logo und App-Icon: Quelldateien, Verwendung, Markenregeln |
| [`docs/features/progressions-coach.md`](docs/features/progressions-coach.md) | Regeln und Ablauf des Progressions-Coachs |
| [`docs/features/meta-plaene.md`](docs/features/meta-plaene.md) | Rotation der Meta-Pläne, Überspringen, Gewichtsverlauf |
| [`docs/features/kategorien.md`](docs/features/kategorien.md) | Kategorien für Pläne und Meta-Pläne: Verhalten und Regeln |
| [`docs/features/programmvorlagen.md`](docs/features/programmvorlagen.md) | Programmvorlagen: Verhalten, Katalog, Quellen, neue ergänzen |
| [`docs/features/onboarding.md`](docs/features/onboarding.md) | Einführung beim ersten Start: Schritte, wann sie erscheint, Umsetzung |
| [`docs/features/wochenziel-und-marken.md`](docs/features/wochenziel-und-marken.md) | Wochenziel und Serie, Trainingsfakten, runde Marken |
| [`docs/features/level-und-xp.md`](docs/features/level-und-xp.md) | XP, Level und Kapitel, Level-Karte und Erfolge |
| [`docs/features/datensicherheit.md`](docs/features/datensicherheit.md) | Interne Kopien, automatische Sicherung in einen Ordner, Rettung beschädigter Daten, neues Handy, Problem- und Absturzberichte, Grenzen |
| [`docs/features/fremdimport.md`](docs/features/fremdimport.md) | Import von Trainings aus Liftin, Alpha Progression und Boostcamp und von Plänen aus Alpha Progression: Parser, Übungszuordnung, Vorschau, Zusammenführen |
| [`docs/features/rollierendes-volumen.md`](docs/features/rollierendes-volumen.md) | Rollierendes Trainingsvolumen in der Statistik: Zeiträume, Anzeigen, Planfilter, Vergleich |
| [`docs/features/trainingsmaximum.md`](docs/features/trainingsmaximum.md) | Trainingsmaximum und Programmwochen: Datenmodell, Speicher- und Rechenregeln, Bedienung |
| [`docs/features/cardio.md`](docs/features/cardio.md) | Cardio: Eingabe, Einheiten, Ziele im Plan, Auswertung, Datenmodell |
| [`docs/features/uebung-ersetzen.md`](docs/features/uebung-ersetzen.md) | Übung im Training ersetzen und Alternativen im Plan: Verhalten, was zum Verlauf zählt, Datenmodell |
| [`docs/features/lastverteilung.md`](docs/features/lastverteilung.md) | Lastverteilung für Geräte mit mehreren Hebelarmen: Datenmodell, Regeln, Anzeige |
| [`docs/features/pausentimer-sperrbildschirm.md`](docs/features/pausentimer-sperrbildschirm.md) | Pausentimer auf dem Sperrbildschirm: Android-Benachrichtigung, iOS Live Activity, gemeinsame Regeln |
| [`docs/readiness-data-integration.md`](docs/readiness-data-integration.md) | Täglicher Check-in und Satzabsicht: Datenmodell und Einbindung |
| [`docs/ios-feature-parity.md`](docs/ios-feature-parity.md) | Funktionsstand und Abnahme der iOS-App |
| [`iosApp/README.md`](iosApp/README.md) | iOS-Projekt erzeugen, native Prüfungen |
| [`docs/quality-gates.md`](docs/quality-gates.md) | Prüfungen für Pull Requests und Service-Level |
| [`docs/release-envelope.md`](docs/release-envelope.md) | Release-Kette, Signierung, Verteilung |
| [`docs/release/erstes-release.md`](docs/release/erstes-release.md) | Schritte zum ersten öffentlichen Release, Entwurf der Release-Notizen |
| [`docs/uebersetzungen.md`](docs/uebersetzungen.md) | Übersetzungen: Regeln, Sprachcodes, Pluralformen, Glossar, neue Sprache hinzufügen |
| [`docs/logging-guideline.md`](docs/logging-guideline.md) | Regeln fürs Logging |
| [`CHANGELOG.md`](CHANGELOG.md) | Änderungen pro Version |

`docs/validation/`, `docs/design/` und `docs/research/` enthalten datierte, historische Aufzeichnungen aus der IronLog-Zeit: Testberichte, Designvergleiche und Hintergrundrecherchen. Sie tragen noch den alten Namen und bleiben so, wie sie geschrieben wurden. Den aktuellen Stand beschreiben sie nicht.

## Mitmachen

Fehlerberichte, Übersetzungen und Pull Requests sind willkommen. Lies bitte zuerst [`CONTRIBUTING.md`](CONTRIBUTING.md) (auf Englisch); dort steht auch, [wie Übersetzungen funktionieren](CONTRIBUTING.md#ui-text-and-translations). Halte dich bitte an den [Verhaltenskodex](CODE_OF_CONDUCT.md) und melde Sicherheitslücken vertraulich wie in [`SECURITY.md`](SECURITY.md) beschrieben, nicht in einem öffentlichen Issue. Issues und Pull Requests bitte auf Englisch; in Diskussionen ist Deutsch willkommen. Wer mit einem KI-Coding-Agenten arbeitet, findet in [`AGENTS.md`](AGENTS.md) Hinweise für ihn.

## Lizenz

Der Quellcode von Thrym steht unter der [Apache License, Version 2.0](LICENSE). Die Hinweise zur Urheberschaft stehen in [`NOTICE`](NOTICE). Die App zeigt ihre Open-Source-Komponenten und deren Lizenztexte unter **Einstellungen → Über die App → Open-Source-Lizenzen**; die Liste steht in `shared/src/commonMain/kotlin/com/thrym/shared/licenses/OpenSourceLicenses.kt`. Die mitgelieferte Schrift Geist steht unter der [SIL Open Font License 1.1](docs/licenses/Geist-OFL.txt).

**Name und Icon.** Die Apache-Lizenz deckt den Code ab, nicht die Marke. Wie Abschnitt 6 der Lizenz sagt, erlaubt sie nicht, den Namen „Thrym“ zu verwenden. Auch das Thrym-Logo und das App-Icon sind für Forks nicht lizenziert: die SVG-Quellen in [`docs/brand/`](docs/brand/), die Launcher-Icons in `app/src/main/res/` und `iosApp/ThrymIOS/Assets.xcassets/AppIcon.appiconset/` und das Store-Icon `fastlane/metadata/android/en-US/images/icon.png` (alle in [`NOTICE`](NOTICE) aufgeführt). Sie liegen im Repository, damit sich die offizielle App daraus bauen lässt. Wer einen Fork veröffentlicht, gibt ihm einen eigenen Namen, ein eigenes Icon und Logo, eine eigene Android-`applicationId` und eine eigene iOS-Bundle-ID. Zu sagen, dass der Fork auf Thrym basiert, ist in Ordnung.

# Thrym über TestFlight testen

Stand der Verteilung: Seit 2026-12-07 gibt es in App Store Connect den App-Eintrag „Thrym“ (Bundle-ID `com.thrym.ios`, SKU `thrym-ios`, Primärsprache Deutsch). Der erste Build war 1.5.0 (4). Die interne Testgruppe „Intern“ bekommt neue Builds automatisch; der externen Gruppe „Extern“ wird jeder neue Build von Hand zugeordnet. Unter der früheren Bundle-ID `com.ironlog.ios` wurde nie ein Build hochgeladen.

## Weitere Builds hochladen

Voraussetzung: In Xcode → Settings → Apple Accounts ist das Konto des bezahlten Teams angemeldet, und `iosApp/Local.xcconfig` setzt nur `DEVELOPMENT_TEAM` (kein `THRYM_BUNDLE_ID`).

1. `CFBundleVersion` in `iosApp/ThrymIOS/Info.plist` **und** `iosApp/ThrymWidgets/Info.plist` erhöhen, auf denselben Wert. Jeder Upload braucht eine höhere Build-Nummer; App Store Connect lehnt einen Build ab, dessen Extension eine andere Version hat als die App (`RestTimerLockScreenTests` prüft das).
2. Archivieren, mit `JAVA_HOME` auf JDK 17:
   `xcodebuild archive -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS -configuration Release -destination 'generic/platform=iOS' -archivePath <pfad>/Thrym.xcarchive -allowProvisioningUpdates`
3. Hochladen mit einer `ExportOptions.plist` mit `method` `app-store-connect`, `destination` `upload`, `teamID` und `signingStyle` `automatic`:
   `xcodebuild -exportArchive -archivePath <pfad>/Thrym.xcarchive -exportOptionsPlist ExportOptions.plist -exportPath <pfad>/upload -allowProvisioningUpdates`
4. Das `.xcarchive` mit seinen `dSYMs/` je Build dauerhaft außerhalb des Repositorys aufheben, benannt nach Version und Build-Nummer. Ohne die dSYM genau dieses Builds ist ein Absturzbericht nicht auswertbar (siehe [`docs/release-envelope.md`](../docs/release-envelope.md#symbole-je-build-aufheben)).
5. Apple verarbeitet den Build in etwa 10 bis 30 Minuten. Danach erscheint er für die Gruppe „Intern“ in der TestFlight-App.

## Bereits vorbereitete App

- Bundle-ID: `com.thrym.ios` (aus `iosApp/Config/Signing.xcconfig`, `THRYM_BUNDLE_ID`). In App Store Connect ist dafür ein **neuer App-Eintrag** nötig. Verfügbarkeit und Zuordnung zum späteren Team sind noch nicht bestätigt.
- Mindestversion: iOS 17; native SwiftUI-App mit gemeinsamem Kotlin-Kern.
- Version und Build: `CFBundleShortVersionString` und `CFBundleVersion` in `iosApp/ThrymIOS/Info.plist` und gleichlautend in `iosApp/ThrymWidgets/Info.plist`. Jeder Upload braucht eine höhere Build-Nummer als der vorige.
- Widget-Extension `ThrymWidgets` (Bundle-ID `com.thrym.ios.widgets`, aus `$(THRYM_BUNDLE_ID).widgets`) für den Pausentimer auf dem Sperrbildschirm. Mit automatischer Signierung und `-allowProvisioningUpdates` legt Xcode die App-ID und das Profil beim Archivieren selbst an.
- Sprachen: Englisch, Deutsch, Französisch, Spanisch, Portugiesisch (Brasilien), Russisch, vereinfachtes Chinesisch und Japanisch (seit Build 8).
- Export-Compliance: `ITSAppUsesNonExemptEncryption` ist in `Info.plist` auf `false` gesetzt. Thrym nutzt keine eigene Verschlüsselung, nur die von iOS; App Store Connect fragt deshalb nicht bei jedem Build nach.
- Privacy-Manifest (`iosApp/ThrymIOS/PrivacyInfo.xcprivacy`) beschreibt app-eigene UserDefaults für Einstellungen und Timer mit `CA92.1` und die Systemlaufzeit (`ProcessInfo.systemUptime`, Schutz vor Doppeltipps) mit `35F9.1`.
- Simulator-Builds sind keine auf iPhones installierbaren TestFlight-Builds. Ein unsigniertes Gerätearchiv ist ebenfalls noch kein hochladbarer TestFlight-Build.

## Ersten TestFlight-Build hochladen (erledigt, zum Nachlesen)

1. Den zugehörigen Apple-Account in Xcode → Settings → Accounts anmelden und die Team-ID notieren.
2. `iosApp/Local.xcconfig` aus `iosApp/Local.xcconfig.example` anlegen (git-ignoriert) und dort `DEVELOPMENT_TEAM` setzen. `THRYM_BUNDLE_ID` für die offizielle App nicht überschreiben, damit `com.thrym.ios` aus `Signing.xcconfig` gilt. Die Team-ID gehört nicht ins Repository.
3. Bundle-ID `com.thrym.ios` im Team registrieren und den App-Eintrag für Thrym in App Store Connect anlegen. Keine fremde Bundle-ID überschreiben.
4. `python3 iosApp/generate_project.py` ausführen, in Xcode die Scheme `ThrymIOS` und „Any iOS Device“ wählen und unter Signing & Capabilities prüfen, dass Team und Bundle-ID stimmen. Anschließend Product → Archive. `JAVA_HOME` muss auf JDK 17 zeigen, weil der Build `Shared.framework` mit Gradle erzeugt.
5. Im Organizer das signierte Archiv validieren und über App Store Connect hochladen. Nicht „TestFlight Internal Only“ wählen, wenn externe Tester eingeladen werden sollen.
6. Nach Verarbeitung des Builds Export-Compliance beantworten, Beta-Beschreibung und tatsächliche Kontaktangaben ergänzen. Die App benötigt keinen Login; Zugangsdaten sind für die Prüfung nicht erforderlich.
7. Eine externe Testgruppe anlegen, Build hinzufügen und zur Beta-Prüfung einreichen. Erst nach Freigabe einen Einladungslink bereitstellen oder die vom Maintainer benannten Tester einladen.

Keine erfundenen Kontaktdaten oder pauschalen Compliance-Antworten eintragen. Die Mitgliedschaft, Anmeldung und Apple-Freigabe lassen sich durch ein lokal erzeugtes IPA nicht ersetzen.

## Gehobener Store

Ein neuer Build kann `Application Support/Thrym/training-state.json` beim ersten Start auf ein neueres Schema heben. Ältere Builds können den Store danach nicht mehr lesen, ein Zurück auf einen älteren TestFlight-Build geht nur über eine Neuinstallation und ein Backup, das dieser Build lesen kann. Zuletzt geschah das mit Schema 19 („Übung ersetzen“ und Alternativen, vorher 18 mit Trainingsmaximum, Kategorien und Cardio). Vor dem Heben sichert die App die alte Datei als Wiederherstellungspunkt „Vor einem App-Update“. Das schützt vor einem Fehler beim Heben, ist aber kein Weg zurück auf einen älteren Build: Die Kopie liegt in der App und verschwindet mit einer Neuinstallation. In die Testhinweise eines solchen Builds gehört deshalb: vor dem Update ein Backup exportieren, danach nicht auf einen älteren Build zurückgehen.

## Entwurf für „Was soll getestet werden?“

Bitte testet Trainingspläne und Meta-Rotationen, Satzlogging und RPE-Eingabe, Pausentimer einschließlich Deload, Verlauf und Muskelgruppen-Wochenvolumen sowie Progressionsvorschläge. Neu sind „Übung ersetzen“ im Menü einer Übung im Plan-Training und Alternativen im Plan-Editor: Tauscht eine Übung mit „Ja“ und mit „Nein“, per Chip und zurück, und prüft beim Beenden alle drei Optionen. Ebenfalls neu ist „Automatische Sicherung“ in den Einstellungen: Wählt einen Ordner, am besten in iCloud Drive oder einer anderen Cloud-App, beendet ein Training und schaut nach, ob „Zuletzt gesichert“ stimmt und die Datei auf einem anderen Gerät ankommt. Unter „Wiederherstellungspunkte“ stehen jetzt mehrere Stände zur Wahl. Fragt Thrym nach einem Absturz, ob ihr den Bericht ansehen wollt, schickt ihn bitte ab. Achtet besonders auf die Gewichtsreihe 4 / 5,5 / 7 / 8,5 kg und das gezielte Steigern des Gewichts. Die App gibt es in acht Sprachen (Englisch, Deutsch, Französisch, Spanisch, Portugiesisch, Russisch, Chinesisch, Japanisch); meldet fehlende oder falsche Übersetzungen. Bei Problemen bitte Bildschirm, Schritte und erwartetes Ergebnis nennen. Für Import-/Wiederherstellungstests zunächst ein Backup erstellen und möglichst Testdaten verwenden. Wer IronLog genutzt hat: dort ein Backup exportieren und in Thrym importieren. Einstellungen sind nicht im Backup und müssen neu gesetzt werden.

## Apple-Quellen

- [Voraussetzungen für Beta-Verteilung](https://developer.apple.com/documentation/xcode/distributing-your-app-for-beta-testing-and-releases)
- [Externe TestFlight-Tester](https://developer.apple.com/help/app-store-connect/test-a-beta-version/invite-external-testers)
- [UserDefaults-Grund CA92.1](https://developer.apple.com/documentation/bundleresources/app-privacy-configuration/nsprivacyaccessedapitypes/nsprivacyaccessedapitype)

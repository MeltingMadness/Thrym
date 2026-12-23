# Was die Prüfungen im Projekt nicht schaffen

Hier steht nur, was weder Tests noch CI, Emulator oder Simulator nachweisen können, je mit Ursache und nächstem Versuch. Aufgaben, die bloß noch niemand erledigt hat, gehören nicht hierher. Gelingt ein Nachweis, wird der Eintrag gelöscht. Wie die Funktionen arbeiten: [`docs/features/datensicherheit.md`](docs/features/datensicherheit.md).

Stand: 22. Dezember 2026. Keiner der Versuche unten ist bisher gemacht.

## Sicherung in echte Cloud-Ordner

- **Nicht nachweisbar:** dass eine automatische Sicherung bei Google Drive, Nextcloud, iCloud Drive und ähnlichen Diensten ankommt und auf einem anderen Gerät lesbar ist.
- **Ursache:** Das braucht ein Konto, Netz und die App des Anbieters. Alle drei gibt es in der CI nicht, und jeder Anbieter verhält sich anders (Umbenennen, verzögertes Schreiben, nachladbare Dateien). Außerdem erfährt Thrym nie, ob eine Datei hochgeladen wurde: Das System meldet nur, dass sie sich im Ordner zurücklesen lässt.
- **Was stattdessen geprüft ist:** Android gegen einen absichtlich unzuverlässigen Speicheranbieter (`FolderBackupProviderTest`), iOS gegen nachgebaute Ordner mit Fehlern (`FolderBackupTests`).
- **Nächster Versuch:** auf je einem echten Gerät Ordner in Google Drive, Nextcloud und iCloud Drive wählen (und festhalten, welche dieser Apps in der Ordnerauswahl gar keinen Ordner anbieten), zwei Trainings beenden (eines ohne Netz), die Dateien auf einem zweiten Gerät öffnen und dort importieren.

## Umzug auf ein neues Gerät

- **Nicht nachweisbar:** dass die Trainings bei der direkten Übertragung zwischen zwei Handys mitkommen und die App danach um eine neue Ordnerwahl bittet.
- **Ursache:** Der Umzug läuft über die Einrichtung des Systems zwischen zwei Geräten; auf Android bringen die Hersteller eigene Umzugs-Apps mit. Ein Emulator führt nur den Sicherungsteil aus, und der Simulator kennt keinen Umzug.
- **Was stattdessen geprüft ist:** Auf dem Emulator (API 35) nimmt die direkte Übertragung Datenbank, Dateien und Einstellungen mit, und die Cloud-Sicherung wird abgelehnt.
- **Nächster Versuch:** je einmal Android zu Android per Kabel und iPhone zu iPhone per Schnellstart. Auf beiden neuen Geräten Zahl der Trainings, Wiederherstellungspunkte und die Meldung zum Ordner prüfen.

## Absturzbericht über MetricKit

- **Nicht nachweisbar:** dass iOS nach einem Swift- oder Systemabsturz einen Bericht liefert und wann.
- **Ursache:** Der Simulator stellt keine echten MetricKit-Berichte zu, und über den Zeitpunkt entscheidet iOS allein.
- **Was stattdessen geprüft ist:** Ablage, Auswahl und Text (`CrashReportsTests`). Kotlin-Abstürze laufen über einen eigenen Hook und brauchen MetricKit nicht.
- **Nächster Versuch:** auf einem echten iPhone einen Testbuild mit eingebautem Swift-Absturz ohne Debugger starten, abstürzen lassen, neu starten und auf die Rückfrage warten. Den Bericht danach mit der dSYM auflösen.

## Start vor dem ersten Entsperren

- **Nicht nachweisbar:** dass Thrym die Trainingsdaten in Ruhe lässt, wenn iOS die App nach einem Neustart des iPhones im Voraus startet, bevor der Code eingegeben wurde.
- **Ursache:** Der Simulator setzt den Dateischutz nicht durch, die Dateien sind dort immer lesbar. Den Vorabstart kann ein Test nicht auslösen.
- **Was stattdessen geprüft ist:** Eine nicht zu öffnende Datei gilt als `UNAVAILABLE`, bleibt unberührt und wird beim nächsten Versuch gelesen (`TrainingDataVaultTest`, `dataThatCannotBeOpenedYetAreReadLater`).
- **Nächster Versuch:** Testbuild mit einer Hintergrundaufgabe auf ein echtes iPhone, neu starten, gesperrt liegen lassen, dann entsperren und Protokoll und Daten prüfen.

# Plan: kein Trainingsverlust, dann das erste öffentliche Release

Wird nach dem Merge gelöscht; das Ergebnis steht dann in `docs/architektur.md` und `docs/features/`.

**Ziel:** Kein Defekt, Absturz, Zurücksetzen, Update oder Handywechsel löscht ein bestätigtes Training. Bis zum Release keine neuen Funktionen.

**Unantastbar:** keine INTERNET-Berechtigung, kein Server, kein Tracking, nichts wird ohne Knopfdruck verschickt. Alte Backups bleiben importierbar, Golden-Fixtures und ihre Hashes unverändert. Backup-Format und Datenbankschema ändern sich in diesem Vorhaben nicht. Alle neuen Texte in acht Sprachen.

## Entscheidungen

1. **Regeln einmal:** Aufbewahrung interner Kopien = `SafetyCopyPolicy`, Namen und Rotation im gewählten Ordner = `FolderBackupPolicy` (beide `:shared`, `backup/`). Beide Plattformen rufen sie auf und bauen nichts davon nach.
2. **Interne Kopien** entstehen vor Import, Wiederherstellen und Zurücksetzen (`BEFORE_CHANGE`), vor dem Hochstufen auf ein neues Schema (`BEFORE_UPGRADE`) und nach jedem beendeten Training (`DAILY`). Schlägt die Kopie vor einer ersetzenden Aktion fehl, passiert die Aktion nicht. Schlägt die Tageskopie fehl, stört das das Training nicht. Bereits vorhandene Kopien der alten Version bleiben lesbar.
3. **Auswahl statt nur der neuesten:** Die Einstellungen zeigen alle internen Kopien (Datum, Anlass, Zahl der Trainings), eine lässt sich wiederherstellen. Eine beschädigte Kopie macht die anderen nicht unbrauchbar.
4. **Beschädigter Bestand:** nie löschen, sondern unter einem eigenen Namen beiseitelegen. Die App sagt, was passiert ist, und bietet die neueste gute Kopie an. Das geht auch, wenn der Bestand nicht geladen werden konnte.
5. **Automatische Sicherung:** Nutzer wählt einmal einen Ordner. Nach jedem beendeten Training wird eine neue Datei geschrieben, zurückgelesen und geprüft, erst danach werden alte eigene Dateien entfernt. Ohne Trainings wird nichts geschrieben. Fehler (Ordner weg, Berechtigung weg) stehen sichtbar in den Einstellungen und auf der Startseite.
6. **Ehrlichkeit:** Wer keinen Ordner wählt und auf Android sein Handy verliert, verliert die Daten. Das sagt die App nach dem dritten Training einmal auf der Startseite, wegtippbar.
7. **Geräteumzug Android:** direkte Übertragung ausdrücklich erlaubt, Cloud-Sicherung vollständig ausgeschlossen (jede Domain einzeln). `allowBackup` bleibt `false`, sofern der Test am Gerät das hergibt.
8. **Absturzbericht:** wird nur lokal gespeichert, beim nächsten Start gezeigt und nur auf Knopfdruck an `support@m4zworks.de` in der Mail-App geöffnet. Kein Trainingsinhalt.

## Prüfungen

- Fehlertests: jede schreibende, ersetzende oder löschende Stelle mit Abbruch, beschädigter Datei und vollem Speicher.
- Speichervergleich: zufällige Bedienfolgen auf Android- und iOS-Speicher ergeben dasselbe Backup.
- Die verkleinerte Release-APK startet in der CI, neu installiert und als Update mit vorhandenen Trainings.

# Datensicherheit

Thrym hält Trainings an drei Stellen fest: im laufenden Bestand, in internen Kopien auf demselben Gerät und, wenn du einen Ordner wählst, als Backup-Dateien in diesem Ordner. Dazu kommt der Export von Hand. Nichts davon braucht eine Internetberechtigung, einen Server oder ein Konto.

**Die Grenze:** Wer keinen Ordner wählt (oder nur einen auf dem Gerät), kein Backup exportiert und sein Handy verliert, verliert seine Daten. Interne Kopien helfen nur auf demselben Gerät; mit der App werden auch sie gelöscht. Auf iOS stehen die Trainingsdaten zusätzlich im iCloud-Backup des Geräts, sofern es eingeschaltet ist. Auf Android schließt Thrym die Cloud-Sicherung des Systems aus.

| Was passiert | Was hilft |
|---|---|
| Import, Wiederherstellung oder Zurücksetzen war ein Fehler | Interne Kopie |
| App-Update bricht beim Umbau der Daten ab | Kopie von vor dem Update |
| Datei mit den Trainingsdaten ist beschädigt | Rettung beim Start mit der neuesten intakten Kopie |
| Gerät verloren oder defekt, App gelöscht | Nur eine Datei außerhalb des Geräts (gewählter Ordner, Export; auf iOS auch das iCloud-Backup des Geräts) |

## Regeln an einer Stelle

Beide Plattformen rufen dieselben Regeln aus `:shared` (`com.thrym.shared.backup`) auf und bauen nichts davon nach:

- `SafetyCopyPolicy` entscheidet, welche internen Kopien bleiben. `SafetyCopyKind` nennt den Anlass.
- `FolderBackupPolicy` legt Dateinamen und Aufräumen im gewählten Ordner fest, wann etwas nachzuholen ist und wann der Hinweis auf der Startseite erscheint.

Backup-Format und Datenbankschema kommen ohne Änderung aus. Der Ordner und der Stand der Sicherung gehören zum Gerät und sind nicht Teil des Backups.

## Interne Kopien

### Wann

| Anlass | `SafetyCopyKind` | Android | iOS |
|---|---|---|---|
| Vor Import, Import aus anderer App, Wiederherstellung und Zurücksetzen | `BEFORE_CHANGE` | „Vor dem Ersetzen oder Löschen von Daten“ | „Vor Import, Wiederherstellung oder Zurücksetzen“ |
| Nach einem Update, das die Daten umbaut (iOS speichert den Stand davor) | `BEFORE_UPGRADE` | „Nach einem App-Update“ | „Vor einem App-Update“ |
| Nach jedem beendeten Training und nach jedem Import | `DAILY` | „Nach einem Training oder Import“ | „Nach einem Training oder Import“ |

Beim Start legt die App außerdem eine Tageskopie an, solange es noch keine Kopie mit Trainings gibt. So sind Bestände aus der Zeit vor dieser Funktion sofort abgedeckt. Tageskopien entstehen nur, wenn es Trainings gibt.

- **Scheitert die Kopie vor einer ersetzenden Aktion, passiert die Aktion nicht.** Die App sagt, dass nichts geändert wurde.
- **Scheitert die Tageskopie, stört das das Training nicht.** Sie läuft im Hintergrund, der Fehler steht nur im Protokoll.
- Eine Kopie gilt erst, wenn sie gespeichert und mit gleichem Inhalt zurückgelesen ist.
- Eine Kopie, die du wiederherstellst, bleibt mindestens, bis das gelungen ist; danach gelten wieder die Regeln unten. Der Stand davor bekommt eine eigene Kopie.

### Wie viele

- `BEFORE_CHANGE`: die 3 neuesten, dazu die jeweils erste der letzten 5 Tage, an denen es welche gab. Wer nacheinander mehrere Kopien ausprobiert, kommt so an den Ausgangspunkt zurück.
- `BEFORE_UPGRADE`: die neueste.
- `DAILY`: je Tag nur die neueste, für die letzten 5 Tage mit Kopie.
- Kopien ohne Trainings zählen getrennt; davon bleibt eine. Ein leerer Stand verdrängt so nie eine Kopie mit Trainings.

Tage gelten in der Zeitzone des Geräts. Aufgeräumt wird erst nach dem erfolgreichen Speichern, auf iOS bei ersetzenden Aktionen erst nach dem Ersetzen.

### Wo

**Android:** `files/recovery_backups/`, je Kopie eine JSON-Datei im Backup-Format (`FileRecoveryBackupStore`). Der Name enthält Zeitpunkt, SHA-256, Anlass und Zahl der Trainings. Eine Datei, deren Inhalt nicht zum Hash passt, erscheint nicht in der Liste, zählt nicht mit und wird nicht gelöscht. Kopien älterer Versionen ohne Anlass gelten als `BEFORE_CHANGE`.

Vor einer Room-Migration sichert `DatabaseSafeguard` zusätzlich die Datenbankdateien unverändert nach `files/database_copies/before-upgrade-<Zeit>/`, höchstens eine solche Kopie. Reicht der freie Speicher nicht (doppelte Größe plus 8 MB), entfällt sie und die App startet trotzdem. Diese Rohkopie ist für die Fehlersuche da und steht in keiner Liste. Die `BEFORE_UPGRADE`-Kopie in der Liste entsteht direkt nach der Migration.

**iOS:** `Application Support/Thrym/safety-copy-<Zeit>-<Anlass>-<Trainings>-<Katalogversion>.json` neben `training-state.json` (`SafetyCopyArchive`, verwaltet von `TrainingDataVault`). Die `BEFORE_UPGRADE`-Kopie enthält die Bytes der alten Datei unverändert. Sie entsteht auch, wenn nur der Übungskatalog wächst oder die App beim Laden Werte repariert. Kann sie nicht gespeichert werden, bleibt die alte Datei stehen: Die App zeigt die Daten, jede Änderung schlägt aber fehl, bis die Kopie gelingt. Die frühere Sammeldatei `recovery-backups.json` wird beim Start in einzelne Kopien zerlegt und erst danach gelöscht.

### Wiederherstellen

- **Android:** Einstellungen › „Datenkontrolle“ listet die internen Sicherheitsbackups mit Zeitpunkt, Anlass und Zahl der Trainings, jedes mit „Wiederherstellen“.
- **iOS:** Einstellungen › „Wiederherstellungspunkte“ (`IOSRestorePointsScreen`). Die Liste liest keine Kopie; eine beschädigte fällt beim Wiederherstellen auf und ändert nichts, die übrigen bleiben nutzbar.

## Automatische Sicherung in einen Ordner

Unter Einstellungen › „Automatische Sicherung“ wählst du einmal einen Ordner. Danach legt Thrym dort normale Backup-Dateien ab, die „Backup importieren“ wieder einliest, auf Android und iOS gleichermaßen.

### Auslöser

- die Wahl des Ordners
- ein beendetes Training
- ein Import, auch aus einer anderen App
- das Wiederherstellen einer internen Kopie

Solange es kein beendetes Training gibt, passiert nichts (Android prüft beim Sichern nur, ob es überhaupt ein Training gibt; ein laufendes zählt dort mit). Spätere Korrekturen im Verlauf, Planänderungen und das Zurücksetzen lösen keine Sicherung aus; Korrekturen und Pläne sind in der nächsten Datei enthalten.

### Nachholen

Beim Öffnen der App wird nachgeholt, was noch nicht im Ordner liegt: wenn die letzte Sicherung fehlschlug oder unterbrochen wurde oder das neueste Trainingsende nach der letzten Sicherung liegt. iOS prüft das auch bei jeder Rückkehr in den Vordergrund, weil das System die App selten beendet. Ein Trainingsende in der Zukunft (falsche Uhr, importierte Daten) zählt hier nicht, sonst entstünde bei jedem Start eine weitere Datei.

### Dateien und Aufräumen

- Name: `thrym-auto-<Kennung>-<Zeit>.json`, zum Beispiel `thrym-auto-k3x9ab-20261222T181500Z.json`. Die Zeit ist UTC, die Kennung sind sechs zufällige Zeichen und bei jeder Ordnerwahl neu.
- Es bleiben die 10 neuesten Dateien und zusätzlich die jeweils neueste der letzten 12 Monate mit Sicherung.
- Gelöscht werden nur Dateien mit der eigenen Kennung. Mehrere Geräte können denselben Ordner nutzen, ohne sich in die Quere zu kommen. Nach einem Wechsel des Ordners oder nach „Ausschalten“ bleiben die bisherigen Dateien liegen.
- Jede Sicherung ist eine neue Datei. Sie wird zurückgelesen und verglichen; erst wenn der Inhalt stimmt, werden alte Dateien entfernt und „Zuletzt gesichert“ rückt vor. Diese Zeit nennt den Stand der Daten in der Datei. Eine Datei, die den Vergleich nicht besteht, wird gelöscht.

### Fehleranzeige

Eine Sicherung kann weder ein Training noch einen Import scheitern lassen. Schlägt sie fehl, steht der Grund in den Einstellungen und die Karte „Automatische Sicherung fehlgeschlagen“ auf der Startseite. Unterschieden werden: kein Zugriff, Ordner nicht da, zu wenig Speicher, keine Antwort (Android nach 2 Minuten, iOS nach 20 Sekunden) und eine unvollständige Datei. Auf Android läuft der Versuch nach den 2 Minuten weiter; gelingt er noch, verschwindet der Fehler.

„An externes Backup erinnern“ (iOS „An Backup erinnern“) wertet eine automatische Sicherung aus den letzten sieben Tagen wie einen Export.

### Hinweis auf der Startseite

Ab dem dritten beendeten Training weist die Startseite einmal darauf hin, dass die Trainings nur auf dem Gerät liegen, solange kein Ordner gewählt ist und kein Training läuft. Ein gewählter Ordner und „Nicht jetzt“ beenden den Hinweis dauerhaft. Wer die Ordnerwahl abbricht, sieht ihn weiter.

### Umsetzung

- **Android:** `AutomaticFolderBackup` steuert, `DocumentTreeBackupFolder` spricht über das Storage Access Framework mit dem Ordner. Die Verbindung zur Speicher-App ist bewusst instabil (`acquireUnstableContentProviderClient`): Stürzt diese App ab, schlägt nur die Sicherung fehl und Thrym läuft weiter. Der Stand liegt in einem eigenen DataStore (`folder_backup`).
- **iOS:** `iosApp/ThrymIOS/Backup/`. `IOSFolderBackup` steuert, `IOSFolderBackupWriter` schreibt, vergleicht und räumt auf, `IOSFolderBookmark` hält den Zugriff auf den Ordner. Die Bookmark-Datei ist vom Geräte-Backup ausgenommen, weil sie auf einem anderen Gerät nicht gilt. Nach einem Training beendet die App die Sicherung im Hintergrund, solange iOS das zulässt; sonst holt sie sie beim nächsten Öffnen nach. `IosFolderBackupSource` (`:shared`, `iosMain`) liefert die Auslöser und den Inhalt.

## Rettung bei beschädigten Daten

Eine beschädigte Datei wird **nie gelöscht**, sondern bleibt unter eigenem Namen auf dem Gerät.

**Android** (`DatabaseSafeguard`, `DamagedDataDialog`):

1. Fällt der Schaden beim Öffnen auf, wandert die Datenbank samt `-wal`, `-shm` und `-journal` nach `files/database_copies/damaged-<Zeit>/`, und die App beginnt mit einer leeren Datenbank. Ohne diesen Schritt würde AndroidX die beschädigte Datei löschen.
2. Der Dialog „Deine Trainingsdaten waren beschädigt“ nennt das neueste intakte Sicherheitsbackup und bietet „Wiederherstellen“ und „Ohne Daten weiter“ an. Kopien mit Trainings haben Vorrang.
3. Zeigt sich der Schaden erst im Betrieb, sperrt die App weitere Zugriffe und bittet um einen Neustart („Deine Trainingsdaten sind beschädigt“ › „Neu starten“). Verschoben wird erst dann: Eine spät schließende Verbindung würde sonst die `-wal`-Datei der neuen Datenbank löschen.

**iOS** (`TrainingDataVault`, `RootView`): Lässt sich `training-state.json` nicht öffnen, bleibt sie unberührt. Der Bildschirm „Trainingsdaten nicht verfügbar“ nennt den Grund (`TrainingDataProblem`):

| Grund | Bedeutung |
|---|---|
| `DAMAGED` | Inhalt unlesbar oder ungültig |
| `MISSING` | Datei fehlt, obwohl es Spuren früherer Daten gibt. Die App tut dann nicht so, als wäre sie neu |
| `UNAVAILABLE` | Gerade nicht zu öffnen, etwa vor dem ersten Entsperren nach einem Neustart |
| `NEWER_APP` | Daten einer neueren App-Version. Hier hilft nur ein App-Update; Wiederherstellung, Import und Zurücksetzen lehnt die App ab |

„Erneut versuchen“ öffnet die Datei wirklich noch einmal. „Diesen Stand wiederherstellen“ nimmt die neueste intakte Kopie, „Andere Wiederherstellungspunkte und Backup“ führt zu den übrigen. Vor dem Ersetzen prüft die App ein letztes Mal, ob die Datei inzwischen lesbar ist; dann ersetzt sie nichts. Sonst legt sie die Datei als `training-state.damaged-<Zeit>.json` beiseite.

## Gerätewechsel

- **Android:** Die direkte Übertragung von Gerät zu Gerät (Kabel oder WLAN) ist in `data_extraction_rules.xml` erlaubt, die Cloud-Sicherung je Bereich ausgeschlossen (`allowBackup` bleibt `false`). Die Ordnerfreigabe zieht nicht mit; die App meldet das beim nächsten Start und bittet, den Ordner neu zu wählen.
- **iOS:** Die Trainingsdaten sind im Geräte-Backup enthalten. Auch hier muss der Ordner auf dem neuen Gerät neu gewählt werden.
- **Immer möglich:** „Backup exportieren“ und „Backup importieren“, auch zwischen Android und iOS.

## Problem- und Absturzbericht

- **„Problem melden“** in den Einstellungen: Kurzbeschreibung und Details eintippen, mit „Bericht ansehen“ den vollständigen Text lesen, mit „Senden“ die Mail-App öffnen. Empfänger ist support@m4zworks.de. Ohne Mail-App bleibt „Text kopieren“. Thrym selbst verschickt nichts.
- **Nach einem Absturz** fragt die App beim nächsten Start einmal „Thrym ist beim letzten Mal abgestürzt. Bericht ansehen?“, nicht während eines laufenden Trainings. Der Bericht ist mit der Frage verbraucht, auch wenn die Mail danach abgebrochen wird.
- **Inhalt** (`ReportText` in `:shared`): App-Version, System, Gerät, Zeitpunkt, Art des Fehlers und die Stellen im Code. Fehlermeldungen aus Exceptions bleiben draußen, weil sie Trainingsdaten zitieren können.
- **Quellen:** Android schreibt über einen Handler für nicht abgefangene Exceptions nach `noBackupFilesDir/crash-report.txt` (`CrashReports`). iOS hat zwei Quellen (`IOSCrashReports`): einen Kotlin-Hook und MetricKit für alles andere, beide unter `Application Support/CrashReports/`.
- **Auswerten:** Android-Stacktraces brauchen das R8-`mapping.txt`, iOS-Adressen die dSYM genau dieses Builds. Beides je veröffentlichtem Build aufheben, siehe [`release-envelope.md`](../release-envelope.md#symbole-je-build-aufheben).

## Bekannte Grenzen

- Einzelnes Löschen (ein Training, ein Satz, ein Plan, eine eigene Übung) legt keine Kopie an. Das gelöschte Stück steht dann höchstens noch in einer älteren internen Kopie, einem früheren Export oder einer älteren Datei im gewählten Ordner. Die Android-Beschriftung „Vor dem Ersetzen oder Löschen von Daten“ meint nur Import, Wiederherstellung und Zurücksetzen.
- Ein Ordner auf demselben Gerät schützt nicht bei Verlust. Thrym erkennt nicht, wo ein Ordner liegt und ob eine Cloud-App ihn schon hochgeladen hat. „Zuletzt gesichert“ heißt: Die Datei ließ sich im Ordner zurücklesen.
- Die Dateien im Ordner sind unverschlüsseltes JSON, wie jeder Export.
- Einstellungen und Erinnerungen stehen in keinem Backup.
- Beiseitegelegte beschädigte Dateien werden nie aufgeräumt, und die Oberfläche zeigt sie nicht.
- Ob ein Ordner verschwunden ist, merkt die App erst bei der nächsten Sicherung.
- Benennt ein Speicherdienst Dateien um, erkennt Thrym sie nicht mehr als eigene und löscht sie nicht.
- Ist auf Android die Datenbankdatei leer und die `-wal`-Datei weg, sieht das aus wie eine Neuinstallation; die App startet ohne Hinweis. Interne Kopien stehen dann weiter in den Einstellungen.
- Was sich im Projekt nicht prüfen lässt (echte Cloud-Ordner, echter Geräteumzug, Zustellung durch MetricKit, Start vor dem ersten Entsperren), steht in [`IMPOSSIBLE.md`](../../IMPOSSIBLE.md).

## Tests

- **Regeln** (`:shared`): `SafetyCopyPolicyTest`, `FolderBackupPolicyTest`, `ReportTextTest`; `TrainingDataVaultTest` und `WriteFailureTest` für Kopien, Rettung und abgebrochenes Schreiben auf iOS-Seite.
- **Android, JVM:** `FileRecoveryBackupStoreTest`, `FinishedWorkoutBackupTest`, `AutomaticFolderBackupTest`, `DamagedDataViewModelTest`, `FolderBackupCardViewModelTest`, `CrashReportsTest`.
- **Android, Emulator:** `DatabaseSafeguardTest`, `SafetyCopyLifecycleTest`, `FolderBackupProviderTest` (mit einem absichtlich unzuverlässigen Speicheranbieter), `CrashReportPromptTest`.
- **iOS:** `TrainingDataFilesTests`, `RecoveryBridgeTests`, `FolderBackupWriterTests`, `FolderBackupTests`, `CrashReportsTests`.
- **Beide Speicher im Vergleich:** `StoreParityTest`, siehe [`quality-gates.md`](../quality-gates.md#speichervergleich).
- **Update mit vorhandenen Trainings:** CI-Job `release-start`, siehe [`quality-gates.md`](../quality-gates.md#verbindliche-pr-gates).

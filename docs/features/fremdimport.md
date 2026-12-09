# Import aus anderen Apps

Trainings aus Liftin, Alpha Progression und Boostcamp lassen sich in Thrym übernehmen, auf Android und iOS. Die Logik liegt in `:shared` (`com.thrym.shared.importing`): Formaterkennung, Parser, Zuordnung zu Thrym-Übungen, Vorschau und Zusammenführen. Die Plattformen zeigen die Prüfung und speichern das Ergebnis über ihren Backup-Pfad mit Wiederherstellungspunkt.

## Bedienung

In den Einstellungen unter „Daten“ steht unter „Backup exportieren“/„Backup importieren“ der Knopf „Aus anderer App importieren“ mit dem Hinweis „Liftin, Alpha Progression oder Boostcamp. Ergänzt deine Daten um die Trainings und ersetzt nichts.“ Er öffnet die Dateiauswahl für CSV, Text und JSON (Android: CSV- und Text-Typen, `application/json`, `application/octet-stream`; iOS: `.commaSeparatedText`, `.plainText`, `.text`, `.json`). Das Format erkennt Thrym am Inhalt.

- Eine unbekannte Datei meldet, welche Apps unterstützt sind. Ein Thrym- oder IronLog-Backup verweist auf „Backup importieren“. Leere, zu große und Dateien ohne lesbares Training haben eigene Meldungen.
- Sonst öffnet sich „Import aus Liftin“ (bzw. der App) als eigener Bildschirm (Android: Vollbild mit Schließen-Knopf und Zurück-Taste; iOS: Sheet mit „Abbrechen“ und „Importieren“):
  - **Überblick:** Zeitraum, Trainings, Sätze, neue eigene Übungen, Trainings, die schon in Thrym sind und übersprungen werden, und der Hinweis auf den Wiederherstellungspunkt.
  - **Nicht übernommen:** übersprungene Sätze und Zeilen, nach Grund gruppiert („1 Satz nicht erledigt (0 Wdh.)“, „1 Satz mit Zeit oder Strecke statt Wiederholungen“ …).
  - **Übungen:** jede fremde Übung mit Satzzahl und Ziel („→ Bankdrücken (Langhantel)“). Nennt die Quelle das Gerät getrennt (Alpha Progression, Boostcamp), steht es am Namen („Kreuzheben · Kurzhantel“), und jede Kombination aus Name und Gerät ist eine eigene Zeile. Die unterstützten Sätze einer Übung (negatives Gewicht) stehen in einer eigenen Zeile mit Hinweis. „Neu“ markiert eine Übung, die der Import anlegt, „Bitte prüfen“ einen unsicheren Vorschlag, ein Hinweis eine unterstützte Übung („Unterstützt: wird mit 0 kg gespeichert …“). Ein Tipp öffnet die Auswahl (Android: Menü an der Zeile; iOS: Dialog an der Zeile; für Screenreader ist die Zeile eine Schaltfläche mit „Zuordnung ändern“): „Übung wählen“ (die bekannte Übungsauswahl, mit einem Tipp gewählt), „Als eigene Übung anlegen“ bzw. „Neue Übung bearbeiten“ (der Übungseditor mit Name, Muskelgruppe, Nebenmuskeln, Kategorie und Notiz, vorbelegt mit dem fremden Namen und geschätzten Werten; ein schon vergebener Name wird mit „Eine Übung mit diesem Namen gibt es schon, vielleicht archiviert oder eingebaut. Wähle einen anderen Namen oder die Übung über „Übung wählen“.“ abgelehnt) und bei einem Vorschlag „Vorschlag passt“. Unsichere Zeilen sind getönt und tragen „Bitte prüfen“ in der Warnfarbe des Design-Systems (iOS: `ThrymSemanticInk.warning` auf einer `warningFill`-Tönung über dem Zeilenhintergrund der Darstellung).
- „Importieren“ speichert. Ist nichts Neues dabei, steht dort „Nichts Neues zu importieren.“, und der Import ist gesperrt. Danach meldet Thrym das Ergebnis: Android als Snackbar „Import fertig. Trainings: 2, Sätze: 11, neue Übungen: 3.“, iOS als Meldung mit dem Titel „Import fertig“ und dem Text „Trainings: 2, Sätze: 11, neue Übungen: 3“. Konnten die Progressionen danach nicht nachgezogen werden, sagen beide Plattformen „Daten wurden importiert, aber Progressionen konnten noch nicht vollständig nachberechnet werden. Bitte starte die App erneut.“ (Android als eigene Snackbar, iOS unter dem Ergebnis).
- Haben sich die Trainingsdaten seit dem Öffnen der Prüfung geändert, speichert der Import nichts. Die Prüfung wird auf dem neuen Stand neu aufgebaut, die Auswahl bleibt, wo sie noch passt, und Thrym meldet „Deine Trainingsdaten haben sich seit der Prüfung geändert. Die Prüfung zeigt jetzt den aktuellen Stand, deine Auswahl bleibt, wo es geht. Bitte sieh sie dir an und importiere noch einmal.“ Ein zweites „Importieren“ speichert dann.

Der Name einer neuen Übung darf weder leer sein noch einer vorhandenen Übung (auch einer archivierten) oder einer eingebauten Übung in irgendeiner Sprache gehören.

## Ablauf

`ForeignImport.parse(bytes, timeZone)` erkennt das Format und liest die Trainings. Das Ergebnis ist entweder `ForeignImportResult.Success` mit einem `ParsedForeignImport` (Format, Trainings, Warnungen) oder `ForeignImportResult.Failure` mit einem `ForeignImportFailure`.

1. **Text:** `ImportTextDecoder` entfernt ein BOM (UTF-8, UTF-16 LE/BE) und liest ohne BOM als UTF-8. Ist das kein gültiges UTF-8, liest er als Windows-1252, wie Tabellenprogramme unter Windows CSV speichern.
2. **Format:** `ForeignImportDetector` entscheidet nur am Inhalt, nicht an Dateiname oder MIME-Typ:
   - Liftin: Die erste Zeile ist eine Kopfzeile mit `Date`, `Exercise`, `Weight` und `Reps/Time`.
   - Alpha Progression: In den ersten 200 Zeilen steht eine Spaltenzeile wie `#;KG;REPS` oder eine Trainingszeile mit Startzeit im zweiten Feld.
   - Boostcamp: JSON mit Sitzungen, deren `records` `sets` haben.
   - Ein Thrym- oder IronLog-Backup (JSON mit `formatVersion` und `workoutSessions`) wird mit eigenem Grund `THRYM_BACKUP` abgelehnt, weil es über „Backup importieren“ läuft.
3. **Parser:** je Format einer, alle in dasselbe Zwischenmodell.

Fehlergründe (`ForeignImportFailureReason`): `EMPTY_FILE`, `FILE_TOO_LARGE` (über 32 MiB), `THRYM_BACKUP`, `UNSUPPORTED_FORMAT` und `NO_WORKOUTS` (Format erkannt, aber kein Training lesbar; die Warnungen sind dabei). `ForeignImportFailure.supportedApps` nennt immer die unterstützten Apps (`Liftin`, `Alpha Progression`, `Boostcamp`), damit die Meldung sagen kann, welche Exporte gehen. Gründe und Warnungen sind Codes; die Texte schreiben später die Plattformen in en und de, wie bei den übrigen Reason-Codes aus `:shared`.

## Zwischenmodell

- `ImportedWorkout`: Startzeit als lokale Uhrzeit ohne Zeitzone (`LocalDateTime`), Dauer in Sekunden, Name, Routine bzw. Plan, Notiz, Übungen, Zeilennummer in der Datei. `startIsApproximate` ist gesetzt, wenn die Quelle keine Startzeit hat (Boostcamp).
- `ImportedExercise`: Name so, wie die Quelle ihn schreibt (nur getrimmt), Gerät, wenn die Quelle es getrennt nennt, Ziel-Wiederholungen, wenn sie eine einzelne Zahl sind, Notiz.
- `ImportedSet` in der Reihenfolge der Quelle: `weightKg` (aus lb umgerechnet, null ohne Last), `reps`, `durationSeconds`, `distanceMeters`, `isWarmup`, `rpe` (nur 0 bis 10), `assistedKg` für Unterstützung (negatives Gewicht in der Quelle, dann ist `weightKg` null), `note` für Quelltext ohne eigenes Feld. Wiederholungen, Zeit oder Strecke: mindestens eins ist gesetzt und nicht 0.
- `ImportWarning` mit Grund, Zeilennummer (null bei JSON) und dem auslösenden Rohtext. Gründe: `NOT_COMPLETED` (0 Wiederholungen, `-;-`, `skipped`), `WRONG_COLUMN_COUNT`, `INVALID_DATE`, `INVALID_DURATION` (Training bleibt, ohne Dauer), `INVALID_WEIGHT`, `INVALID_REPS`, `IMPLAUSIBLE_VALUE` (über 1000 kg, über 1000 Wiederholungen, Satz länger als ein Tag), `MISSING_EXERCISE`, `ROW_OUTSIDE_WORKOUT`, `UNKNOWN_LINE`, `EMPTY_WORKOUT`.

Die Trainings sind nach Startzeit aufsteigend sortiert. Gewichte werden auf Gramm gerundet (135 lb = 61,235 kg).

## Zuordnung (`ExerciseMatcher`)

Je fremder Übung (Name, getrennt genanntes Gerät und ob die Sätze unterstützt sind) schlägt der Matcher eine Thrym-Übung vor, mit einer von drei Stufen (`ExerciseMatchConfidence`):

- `CERTAIN` (sicher, ohne Markierung): gleicher Name wie eine Übung des Nutzers, der deutsche, englische oder Alias-Name einer eingebauten Übung (`BuiltInExerciseNameTable`), dieselben Wörter nach dem Normalisieren (`ExerciseNameNormalizer`: Groß-/Kleinschreibung, Umlaute, Plural, Wortreihenfolge, Gerätewörter wie Dumbbell/Kurzhantel) oder ein sicherer Eintrag der App-Aliasliste (`ForeignExerciseAliases`).
- `SUGGESTION` („Bitte prüfen“): ein unsicherer Alias oder die ähnlichste Übung ab einer Ähnlichkeit von 0,72, nie über verschiedene Geräte hinweg.
- `NONE` („Neu“): eine neue eigene Übung mit dem fremden Namen. Muskelgruppe und Kategorie schätzt der Matcher aus Schlüsselwörtern und der ähnlichsten Übung. Er wählt nur Gruppen, die der Editor anbietet: Kniebeugen, Beinpresse, Ausfallschritte und Beinstrecker werden Quadrizeps, Beinbeuger, Nordic Curls, Glute Ham Raises und rumänisches oder gestrecktes Kreuzheben Beinbizeps, übriges Kreuzheben Rücken. Hat die ähnlichste Übung noch das alte „Beine“ (eine eigene Übung von vor der Aufteilung), bekommt die neue Quadrizeps. Auch beim Speichern ersetzt `ForeignImportSession` ein „Beine“ durch Quadrizeps, damit keine neue Übung mit der alten Gruppe entsteht. Für die Kategorie gilt der erste Hinweis: (1) ein Gerät in Name oder Geräteangabe der Quelle (Kurzhantel, Langhantel, Kabel, Maschine, Smith/Multipresse, Körpergewicht/Bodyweight), auch in zusammengesetzten Wörtern wie „Crunchmaschine“ oder „Kabelcrunch“; (2) ein Schlüsselwort für Eigengewichtsübungen (Klimmzug, Pull-Up, Chin-Up, Dips, Liegestütz, Push-Up, Plank, Pistol, Nordic Curl, Sissy Squat, Glute Ham Raise, Hanging Leg Raise, Rückenstrecker, Crunch …) ergibt Eigengewicht; (3) hat kein Satz der Übung in der Datei mehr als 0 kg, ebenfalls Eigengewicht; (4) die Kategorie der ähnlichsten Übung; (5) sonst Langhantel, der Standard des Übungseditors. Unterstützte Übungen sind immer Eigengewicht.

Nennt die Quelle das Gerät getrennt, zählen gleicher Name und Name der eingebauten Übung nur, wenn das Gerät der Übung (aus Name oder Kategorie) nicht widerspricht: „Kreuzheben · Kurzhantel“ ist nicht das eingebaute „Kreuzheben“ (Langhantel).

Unterstützte Sätze (negatives Gewicht in der Quelle) bilden eine eigene Zuordnung, getrennt von den Sätzen mit Körpergewicht oder Zusatzlast unter demselben Namen; ein Name, der selbst „assistiert“, „unterstützt“ oder „assisted“ sagt, ist ganz unterstützt. Sie passen nur zu einer eigenen Übung gleichen Namens oder zu der, die ein früherer Import dafür angelegt hat („Pull-Up (assistiert)“ für „Pull-Up“), nie zu einer eingebauten Übung. Sonst werden sie eine eigene Übung (Kategorie Eigengewicht). Ihre Sätze stehen mit 0 kg da und sollen die Rekorde der normalen Übung nicht verfälschen.

Jede vorgeschlagene neue Übung bekommt einen Namen, den noch keine Übung trägt (auch keine archivierte, keine eingebaute in irgendeiner Sprache) und kein anderer Vorschlag desselben Imports. Ist der fremde Name vergeben, hängt `ForeignImportSession` das Gerät an („Kreuzheben (Kurzhantel)“), bei unterstützten Übungen den Zusatz „assistiert“ bzw. „assisted“ aus der App-Sprache („Pull-Up (assistiert)“, weil „Pull-Up“ der englische Name von „Klimmzug“ ist), notfalls eine Zahl. So landen die Sätze einer als „Neu“ gezeigten Übung nie still in einer vorhandenen.

`ForeignImportReview` hält den Prüfzustand für beide Plattformen: Ziele je Übung, `chooseExisting`, `confirmSuggestion`, `newExerciseDraft`/`setNewExercise` (prüft den Namen und liefert `NewExerciseNameProblem.EMPTY` oder `TAKEN`), `rows()` für die Liste, `preview()` und `rebasedOn(newCurrent)`, das die Prüfung auf geänderten Daten neu aufbaut und die Auswahl übernimmt, wo sie noch geht (vorhandene Übung noch da, Name der neuen Übung noch frei).

## Vorschau und Zusammenführen (`ForeignImportSession`)

- `preview(targets)` zählt, was der Import mit dieser Zuordnung hinzufügt: Zeitraum, Trainings, Sätze, Duplikate, neue Übungen und übersprungene Einträge je `ForeignImportSkipReason` (`NOT_COMPLETED`, `TIMED_SET`, `INVALID_DATE`, `INVALID_WEIGHT`, `INVALID_REPS`, `IMPLAUSIBLE_VALUE`, `MISSING_EXERCISE`, `UNREADABLE_LINE`, `EMPTY_WORKOUT`).
- `merge(targets, texts)` liefert das vollständige `BackupPayloadV1` aus den aktuellen Daten plus den neuen Trainings. Vorhandene Zeilen behalten Ids und Inhalt; nichts wird ersetzt. Neue Übungen, Trainings und Sätze bekommen frische Ids, die Rekorde der berührten Übungen werden neu aufgebaut.

Regeln beim Übernehmen:

- Importierte Trainings sind freie, beendete Trainings ohne Plan, mit Startzeit und Dauer der Quelle (ohne Dauer, etwa bei Boostcamp: Dauer 0). Die lokale Uhrzeit der Quelle wird in der Zeitzone des Geräts gespeichert.
- Aufwärmsätze werden `WARMUP`, alle anderen normale Sätze. RPE von 1 bis 10 bleibt erhalten.
- Unterstützte Sätze stehen mit 0 kg da; die Unterstützung steht in der Trainingsnotiz („Importiert aus Liftin“, darunter „Klimmzug (assistiert) – Unterstützung: 14, 12,5 kg“). Die Texte liefert die Plattform in der App-Sprache (`ForeignImportTexts`).
- Sätze mit Zeit oder Strecke statt Wiederholungen und Sätze mit 0 Wiederholungen werden übersprungen und gezählt, ebenso Trainings ohne einen übernehmbaren Satz.
- **Duplikat:** Ein Training gilt als schon vorhanden, wenn ein gespeichertes Training in derselben Minute beginnt, gleich viele Sätze und dieselben Übungen hat. Dieselben Übungen heißt: Die zugeordneten Übungen stimmen überein (Übungen, die der Import neu anlegen würde, zählen als Platzhalter), oder das gespeicherte Training hat gleich viele Übungen mit denselben Satzzahlen je Übung. So findet ein zweiter Import derselben Datei seine Trainings auch dann wieder, wenn beim ersten anders zugeordnet oder eine neue Übung umbenannt wurde.

## Speichern

Beide Plattformen speichern wie nach einem Backup-Import, nur ohne zu ersetzen:

- **Android:** `ForeignImportViewModel` (feature/settings) liest die Datei, hält das `ForeignImportReview` und ruft `BackupRepository.importMerged(expectedCurrent, merged)`. Das schreibt im selben Pfad wie ein Backup-Import (`replaceAllWithRecovery`): Der Stand, der Wiederherstellungspunkt wird, muss `expectedCurrent` entsprechen, und die Transaktion prüft vor dem Ersetzen, dass die Daten noch genau diesem Wiederherstellungspunkt entsprechen. Dazwischen kann also nichts verloren gehen. Sonst kommt `BackupConcurrentModificationException`; das ViewModel baut die Prüfung dann mit `rebasedOn` neu auf. Danach werden die XP-Feier zurückgesetzt, fehlende Progressions-Ergebnisse erzeugt und offene Vorschläge abgeglichen.
- **iOS:** `IosForeignImportFeature` (shared/iosMain) ist die Brücke für Swift. `importReview` speichert über `SharedStateStore.mergeIfUnchangedWithRecovery` mit Wiederherstellungspunkt (`IosTrainingStore.saveRecovery`; Prüfung und Schreiben laufen unter dem Store-Mutex) und lässt danach `ProgressionLifecycle` laufen; ein Fehlschlag dabei kommt als `progressionRecoveryFailed` in der Zusammenfassung. Haben sich die Daten geändert, baut die Brücke die Prüfung neu auf und meldet `DATA_CHANGED`. `IOSForeignImportViewModel` und `IOSForeignImportReviewScreen` bilden die Oberfläche; Fehlergründe kommen als Codes und werden in Swift übersetzt, Meldungen des Stores über `ilSharedMessage`.

Rekorde, e1RM und Progression werden also wie nach einem Backup-Import nachgezogen.

## Formate

Was an echten Dateien belegt und was angenommen ist, steht je Format dabei. Angenommenes ist tolerant gelesen und durch synthetische Tests abgedeckt, aber erst an echten Exporten bestätigt, wenn es hier so steht.

### Liftin (`LiftinCsvParser`)

**Belegt** an einem echten Export: Kopfzeile `Date;Duration;Routine;Exercise;Set;Warmup;Weight;Reps/Time;Goal;Perception`, `;`, keine Anführungszeichen, UTF-8 ohne BOM, eine Zeile pro Satz. Datum `2025-08-12 09:50` ohne Zeitzone, Dauer `38m`, `1h 2m` oder `1h`. Gewicht `57.5 kg`, bei unterstützten Übungen negativ (`-14 kg`), `0 kg` bei Körpergewicht. Aufwärmsätze mit `x` und eigener Nummerierung ab 1. Übungsnamen in der App-Sprache, obwohl die Kopfzeile englisch ist; ein Name mit Leerzeichen am Ende. Sätze mit 0 Wiederholungen.

**Angenommen, nicht gesehen:** `lb`/`lbs`, Dezimalkomma, Zeiten in `Reps/Time` (`45s`, `1:30` als M:SS, `1m 30s`), Werte in `Perception` (Zahl von 0 bis 10 wird RPE, sonst Notiz), andere Spaltenreihenfolge (Spalten werden über den Kopf gefunden), `,` oder Tab als Trenner. Eine deutsche Kopfzeile ist nicht belegt und wird nicht erkannt.

Regeln: Zeilen mit gleichem `Date`, `Duration` und `Routine` bilden ein Training, `Routine` wird `routine`. Innerhalb eines Trainings bilden Zeilen mit gleichem Übungsnamen eine Übung, in der Reihenfolge ihres ersten Auftretens. Die Spalte `Set` wird nicht benutzt, weil Aufwärmsätze neu zählen. `Goal` wird `targetReps` (erster ganzzahliger Wert der Übung). Sätze mit 0 Wiederholungen werden als nicht erledigt übersprungen.

Der Parser liest einen echten Export vollständig: Jede Satzzeile wird ein Satz oder eine Warnung, die einzigen Warnungen sind Sätze mit 0 Wiederholungen. Der Export liegt nicht im Repository.

### Alpha Progression (`AlphaProgressionCsvParser`)

Kein echter Export lag vor. **Belegt** ist, dass es unter „Export training data“ eine CSV-Datei „Workouts“ gibt (Hersteller, App Store). Das Layout stammt aus zwei unabhängigen Parsern anderer Open-Source-Projekte (`gdewael/st-alpha-progression`, englisch; `tuke307/luki-fitti`, deutsch) und den Test-Fixtures eines dritten (`timkrebs/ryft-app`, als synthetisch gekennzeichnet). Code oder Fixtures daraus sind nicht übernommen.

Aufbau, ein Block je Training, neueste zuerst, mit BOM:

```
"Push · Standalone workout";"2026-03-14 5:45 pm";"42 min"
"1. Overhead Press · Barbell · 6 reps"
#;KG;REPS
1;40;8
2;-;-
```

- **Von mehreren Quellen gestützt:** `;`, Trainingszeile mit drei Feldern in Anführungszeichen, nummerierte Übungszeile `Name · Gerät · Ziel`, Spaltenzeile `#;KG;REPS` bzw. `#;KG;WDH`, `-` für keinen Wert. Deutsch: `2025-03-10 07:05 Uhr`, `1:05 Std.` bzw. `42 Min.`, `5 Wdh.`, Dezimalkomma, Ausdauer als `#;KM;MIN.`.
- **Nur aus einer Quelle oder angenommen:** Datum `14.03.2026 17:45` und Dauer `1 Std. 10 Min.` (nur Fixtures), 12-Stunden-Zeit `5:45 pm` und Dauer `1:12 hr` (Fixtures, die englische Quelle schneidet drei Zeichen am Ende ab), `+10` als Zusatzlast und `-20` als Unterstützung, `LB`/`LBS`, `SEC`, `RPE`, Windows-1252. Aufwärmsätze markiert Alpha Progression nach allen Quellen nicht; alle Sätze sind Arbeitssätze.

Regeln: Titel vor dem ersten `·` wird `name`, der Rest `routine` („Standalone workout“, „Day 2 · Week 4 · Plan“). Aus der Übungszeile werden Name, Gerät und ein Ziel wie `6 reps`/`5 Wdh.` (Spannen wie `8-12 reps` ergeben kein `targetReps`). Eine Übung ohne eigene Spaltenzeile nimmt die letzte der Datei, sonst KG und REPS. Ein Training mit unlesbarem Datum wird mit allen seinen Zeilen übersprungen, damit seine Sätze nicht beim vorigen landen. Aus demselben Grund schließt eine unverständliche Zeile die laufende Übung: Die folgenden Sätze erscheinen als Warnung, bis eine neue Übungszeile kommt. Übungszeilen dürfen von einer Tabellenkalkulation mit leeren Feldern aufgefüllt sein (`"1. Squat";;`). Daten mit Schrägstrich (`05/03/2026 18:10`, etwa nach dem Speichern in einer Tabellenkalkulation) gelten in allen Formaten als unlesbar (`INVALID_DATE`), weil Tag und Monat nicht eindeutig sind. Die zweite Datei „Plans“ wird nicht gelesen; ihre Zeilen erscheinen als Warnungen.

### Boostcamp (`BoostcampParser`)

Boostcamp hat **keinen dokumentierten Export**. Lesbar ist das JSON, das die Web-App auf boostcamp.app/history lädt (Anfrage `history?…` im Netzwerk-Tab des Browsers, „Copy value“). Die Struktur ist nur durch `blaekhossa/boostc_2_dataframe` (Konverter mit Beispieldatei und aus echten Daten abgeleiteter Feldliste) belegt; alle Werte unten sind daraus, nichts an einer eigenen Datei geprüft.

- Wurzel: Objekt Datum → Liste von Sitzungen, auch in `{"data": …}` verpackt oder als reine Liste.
- Sitzung: `title` wird `name`, `name` wird `routine` (wenn anders), `finished_at` (UTC, ISO oder Epoch) wird in die übergebene Zeitzone umgerechnet und als **ungefähre Startzeit** benutzt; die Dauer bleibt leer. Ohne `finished_at` gilt der Datumsschlüssel um 0:00.
- Übung (`records`): `name`, `equipments` als Gerät, `user_notes`/`notes` als Notiz.
- Satz: `value` ist das Gewicht (negativ = Unterstützung), `weight_unit` `kg`/`lbs`, `amount` die Wiederholungen oder, wenn `target_type` eine Zeit nennt, die Zeit (`time_unit` `sec`/`min`). `skipped` wird übersprungen, `isWarmup` markiert Aufwärmsätze, `valueEmpty`/`amountEmpty` heißen kein Wert. RPE nur aus einem Feld `rpe`; was `archived_rpe` bedeutet, ist unklar.

Das CSV der Chrome-Erweiterung „Boostcamp History → CSV“ und „Workout als Text speichern“ werden nicht gelesen; ihr Format ist unbekannt.

## Offen

- Echte Exporte von Alpha Progression (deutsch und englisch) und Boostcamp besorgen und die Annahmen oben bestätigen oder korrigieren. Bisher ist nur Liftin an einer echten Datei geprüft.
- Thrym speichert weder Zeit noch Strecke pro Satz noch Unterstützung; solche Werte gehen nur als Zählung bzw. Notiz mit.

## Tests

- `shared/src/commonTest/kotlin/com/thrym/shared/importing/`: `LiftinCsvParserTest`, `AlphaProgressionCsvParserTest`, `BoostcampParserTest`, `ForeignImportDetectorTest`, `ImportValuesTest`, `ImportTextDecoderTest`, `ExerciseMatcherTest`, `ForeignImportSessionTest`, `ForeignImportReviewTest`.
- Android: `ForeignImportViewModelTest` (app), `BackupRepositoryImplTest` (data, `importMerged`).
- iOS: `ForeignImportTests` (Vorschau, Zuordnung, Namensprüfung und Speichern über die Brücke). Die Beispieldateien in `ForeignImportFixtures` sind synthetisch: Sie bilden die Formate nach, enthalten aber keine echten Trainingsdaten.

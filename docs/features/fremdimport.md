# Import aus anderen Apps

Trainings aus Liftin, Alpha Progression und Boostcamp lassen sich in Thrym übernehmen, auf Android und iOS, dazu die Trainingspläne aus dem Planexport von Alpha Progression (Abschnitt [Pläne aus Alpha Progression](#pläne-aus-alpha-progression)). Die Logik liegt in `:shared` (`com.thrym.shared.importing`): Formaterkennung, Parser, Zuordnung zu Thrym-Übungen, Vorschau und Zusammenführen. Die Plattformen zeigen die Prüfung und speichern das Ergebnis über ihren Backup-Pfad mit Wiederherstellungspunkt.

## Bedienung

In den Einstellungen unter „Daten“ steht unter „Backup exportieren“/„Backup importieren“ der Knopf „Aus anderer App importieren“ mit dem Hinweis „Liftin, Alpha Progression oder Boostcamp. Ergänzt deine Daten um die Trainings oder Pläne und ersetzt nichts.“ Er öffnet die Dateiauswahl für CSV, Text und JSON (Android: CSV- und Text-Typen, `application/json`, `application/octet-stream`; iOS: `.commaSeparatedText`, `.plainText`, `.text`, `.json`). Das Format erkennt Thrym am Inhalt.

- Eine unbekannte Datei meldet, welche Apps unterstützt sind. Ein Thrym- oder IronLog-Backup verweist auf „Backup importieren“. Leere, zu große und Dateien ohne lesbares Training haben eigene Meldungen.
- Sonst öffnet sich „Import aus Liftin“ (bzw. der App) als eigener Bildschirm (Android: Vollbild mit Schließen-Knopf und Zurück-Taste; iOS: Sheet mit „Abbrechen“ und „Importieren“):
  - **Überblick:** Zeitraum, Trainings, Sätze, neue eigene Übungen, Trainings, die schon in Thrym sind und übersprungen werden, und der Hinweis auf den Wiederherstellungspunkt.
  - **Nicht übernommen:** übersprungene Sätze und Zeilen, nach Grund gruppiert („1 Satz nicht erledigt (0 Wdh.)“, „1 Satz mit Zeit oder Strecke statt Wiederholungen“ …).
  - **Übungen:** jede fremde Übung mit Satzzahl und Ziel („→ Bankdrücken (Langhantel)“). Nennt die Quelle das Gerät getrennt (Alpha Progression, Boostcamp), steht es am Namen („Kreuzheben · Kurzhantel“), und jede Kombination aus Name und Gerät ist eine eigene Zeile. Die unterstützten Sätze einer Übung (negatives Gewicht) stehen in einer eigenen Zeile mit Hinweis. „Neu“ markiert eine Übung, die der Import anlegt, „Bitte prüfen“ einen unsicheren Vorschlag, ein Hinweis eine unterstützte Übung („Unterstützt: Die Unterstützung wird vom Körpergewicht abgezogen.“). Ein Tipp öffnet die Auswahl (Android: Menü an der Zeile; iOS: Dialog an der Zeile; für Screenreader ist die Zeile eine Schaltfläche mit „Zuordnung ändern“): „Übung wählen“ (die bekannte Übungsauswahl, mit einem Tipp gewählt), „Als eigene Übung anlegen“ bzw. „Neue Übung bearbeiten“ (der Übungseditor mit Name, Muskelgruppe, Nebenmuskeln, Kategorie und Notiz, vorbelegt mit dem fremden Namen und geschätzten Werten; ein schon vergebener Name wird mit „Eine Übung mit diesem Namen gibt es schon, vielleicht archiviert oder eingebaut. Wähle einen anderen Namen oder die Übung über „Übung wählen“.“ abgelehnt) und bei einem Vorschlag „Vorschlag passt“. Unsichere Zeilen sind getönt und tragen „Bitte prüfen“ in der Warnfarbe des Design-Systems (iOS: `ThrymSemanticInk.warning` auf einer `warningFill`-Tönung über dem Zeilenhintergrund der Darstellung).
- „Importieren“ speichert. Ist nichts Neues dabei, steht dort „Nichts Neues zu importieren.“, und der Import ist gesperrt. Danach meldet Thrym das Ergebnis: Android als Snackbar „Import fertig. Trainings: 2, Sätze: 11, neue Übungen: 3.“, iOS als Meldung mit dem Titel „Import fertig“ und dem Text „Trainings: 2, Sätze: 11, neue Übungen: 3“. Konnten die Progressionen danach nicht nachgezogen werden, sagen beide Plattformen „Daten wurden importiert, aber Progressionen konnten noch nicht vollständig nachberechnet werden. Bitte starte die App erneut.“ (Android als eigene Snackbar, iOS unter dem Ergebnis).
- Haben sich die Trainingsdaten seit dem Öffnen der Prüfung geändert, speichert der Import nichts. Die Prüfung wird auf dem neuen Stand neu aufgebaut, die Auswahl bleibt, wo sie noch passt, und Thrym meldet „Deine Trainingsdaten haben sich seit der Prüfung geändert. Die Prüfung zeigt jetzt den aktuellen Stand, deine Auswahl bleibt, wo es geht. Bitte sieh sie dir an und importiere noch einmal.“ Ein zweites „Importieren“ speichert dann.

Der Name einer neuen Übung darf weder leer sein noch einer vorhandenen Übung (auch einer archivierten) oder einer eingebauten Übung in irgendeiner Sprache gehören.

## Ablauf

`ForeignImport.parse(bytes, timeZone)` erkennt das Format und liest die Trainings. Das Ergebnis ist `ForeignImportResult.Success` mit einem `ParsedForeignImport` (Format, Trainings, Warnungen), für einen Planexport `ForeignImportResult.PlansSuccess` mit einem `ParsedPlanImport` (Format, Pläne, Warnungen) oder `ForeignImportResult.Failure` mit einem `ForeignImportFailure`.

1. **Text:** `ImportTextDecoder` entfernt ein BOM (UTF-8, UTF-16 LE/BE) und liest ohne BOM als UTF-8. Ist das kein gültiges UTF-8, liest er als Windows-1252, wie Tabellenprogramme unter Windows CSV speichern.
2. **Format:** `ForeignImportDetector` entscheidet nur am Inhalt, nicht an Dateiname oder MIME-Typ:
   - Liftin: Die erste Zeile ist eine Kopfzeile mit `Date`, `Exercise`, `Weight` und `Reps/Time`.
   - Alpha Progression, Pläne (`ALPHA_PROGRESSION_PLANS_CSV`): In den ersten 200 Zeilen steht eine Planzeile (Name mit Dauer in Wochen, Datum ohne Uhrzeit im zweiten Feld) und eine Übungszeile mit Satzzahl, aber keine Spaltenzeile des Trainingsexports. Das wird vor den Trainings geprüft; Trainingsexporte haben nie eine solche Planzeile, weil ihr zweites Feld eine Uhrzeit trägt.
   - Alpha Progression, Trainings: In den ersten 200 Zeilen steht eine Spaltenzeile wie `#;KG;REPS` oder eine Trainingszeile mit Startzeit im zweiten Feld.
   - Boostcamp: JSON mit Sitzungen, deren `records` `sets` haben.
   - Ein Thrym- oder IronLog-Backup (JSON mit `formatVersion` und `workoutSessions`) wird mit eigenem Grund `THRYM_BACKUP` abgelehnt, weil es über „Backup importieren“ läuft.
3. **Parser:** je Format einer, alle in dasselbe Zwischenmodell.

Fehlergründe (`ForeignImportFailureReason`): `EMPTY_FILE`, `FILE_TOO_LARGE` (über 32 MiB), `THRYM_BACKUP`, `UNSUPPORTED_FORMAT`, `NO_WORKOUTS` (Format erkannt, aber kein Training lesbar; die Warnungen sind dabei) und `NO_PLANS` (Planexport erkannt, aber kein Plan mit einer Übung mit Sätzen). `ForeignImportFailure.supportedApps` nennt immer die unterstützten Apps (`Liftin`, `Alpha Progression`, `Boostcamp`, jede einmal), damit die Meldung sagen kann, welche Exporte gehen. Gründe und Warnungen sind Codes; die Texte schreiben später die Plattformen in en und de, wie bei den übrigen Reason-Codes aus `:shared`.

## Zwischenmodell

- `ImportedWorkout`: Startzeit als lokale Uhrzeit ohne Zeitzone (`LocalDateTime`), Dauer in Sekunden, Name, Routine bzw. Plan, Notiz, Übungen, Zeilennummer in der Datei. `startIsApproximate` ist gesetzt, wenn die Quelle keine Startzeit hat (Boostcamp).
- `ImportedExercise`: Name so, wie die Quelle ihn schreibt (nur getrimmt), Gerät, wenn die Quelle es getrennt nennt, Ziel-Wiederholungen, wenn sie eine einzelne Zahl sind, Notiz.
- `ImportedSet` in der Reihenfolge der Quelle: `weightKg` (aus lb umgerechnet, null ohne Last), `reps`, `durationSeconds`, `distanceMeters`, `isWarmup`, `rpe` (nur 0 bis 10), `assistedKg` für Unterstützung (negatives Gewicht in der Quelle, dann ist `weightKg` null), `note` für Quelltext ohne eigenes Feld. Wiederholungen, Zeit oder Strecke: mindestens eins ist gesetzt und nicht 0.
- `ImportWarning` mit Grund, Zeilennummer (null bei JSON) und dem auslösenden Rohtext. Gründe: `NOT_COMPLETED` (0 Wiederholungen, `-;-`, `skipped`), `WRONG_COLUMN_COUNT`, `INVALID_DATE`, `INVALID_DURATION` (Training bleibt, ohne Dauer), `INVALID_WEIGHT`, `INVALID_REPS`, `IMPLAUSIBLE_VALUE` (über 1000 kg, über 1000 Wiederholungen, Satz länger als ein Tag), `MISSING_EXERCISE`, `ROW_OUTSIDE_WORKOUT`, `UNKNOWN_LINE`, `UNKNOWN_VALUE` (ein unbekanntes Feld; der Rest der Zeile gilt, bisher nur im Planexport), `EMPTY_WORKOUT`.

Die Trainings sind nach Startzeit aufsteigend sortiert. Gewichte werden auf Gramm gerundet (135 lb = 61,235 kg).

## Zuordnung (`ExerciseMatcher`)

Je fremder Übung (Name, getrennt genanntes Gerät und ob die Sätze unterstützt sind) schlägt der Matcher eine Thrym-Übung vor, mit einer von drei Stufen (`ExerciseMatchConfidence`):

- `CERTAIN` (sicher, ohne Markierung): gleicher Name wie eine Übung des Nutzers, der deutsche, englische oder Alias-Name einer eingebauten Übung (`BuiltInExerciseNameTable`), ihr Name in einer anderen App-Sprache („Tractions“ ist „Klimmzug“; die Plattform reicht die Namen als `localizedBuiltInNames` herein), dieselben Wörter nach dem Normalisieren (`ExerciseNameNormalizer`: Groß-/Kleinschreibung, Umlaute, Plural, Wortreihenfolge, Gerätewörter wie Dumbbell/Kurzhantel) oder ein sicherer Eintrag der App-Aliasliste (`ForeignExerciseAliases`).
- `SUGGESTION` („Bitte prüfen“): ein unsicherer Alias oder die ähnlichste Übung ab einer Ähnlichkeit von 0,72, nie über verschiedene Geräte hinweg.
- `NONE` („Neu“): eine neue eigene Übung mit dem fremden Namen. Muskelgruppe und Kategorie schätzt der Matcher aus Schlüsselwörtern und der ähnlichsten Übung. Er wählt nur Gruppen, die der Editor anbietet: Kniebeugen, Beinpresse, Ausfallschritte und Beinstrecker werden Quadrizeps, Beinbeuger, Nordic Curls, Glute Ham Raises, Good Mornings und rumänisches oder gestrecktes Kreuzheben Beinbizeps, übriges Kreuzheben Rücken. Hat die ähnlichste Übung noch das alte „Beine“ (eine eigene Übung von vor der Aufteilung), bekommt die neue Quadrizeps. Auch beim Speichern ersetzt `ForeignImportSession` ein „Beine“ durch Quadrizeps, damit keine neue Übung mit der alten Gruppe entsteht. Für die Kategorie gilt der erste Hinweis: (1) ein Gerät in Name oder Geräteangabe der Quelle (Kurzhantel, Langhantel, Kabel, Maschine, Smith/Multipresse, Körpergewicht/Bodyweight), auch in zusammengesetzten Wörtern wie „Crunchmaschine“ oder „Kabelcrunch“; (2) ein Schlüsselwort für Eigengewichtsübungen (Klimmzug, Pull-Up, Chin-Up, Dips, Liegestütz, Push-Up, Plank, Pistol, Nordic Curl, Sissy Squat, Glute Ham Raise, Hanging Leg Raise, Rückenstrecker, Crunch …) ergibt Eigengewicht; (3) hat kein Satz der Übung in der Datei mehr als 0 kg, ebenfalls Eigengewicht; (4) die Kategorie der ähnlichsten Übung; (5) sonst Langhantel, der Standard des Übungseditors. Vor allen diesen Hinweisen gilt: Unterstützte Übungen sind immer „Assistiert“ (`ASSISTIERT`).

Nennt die Quelle das Gerät getrennt, zählen gleicher Name und Name der eingebauten Übung nur, wenn das Gerät der Übung (aus Name oder Kategorie) nicht widerspricht: „Kreuzheben · Kurzhantel“ ist nicht das eingebaute „Kreuzheben“ (Langhantel). Ein Alias ohne Gerät gilt auch dann, wenn die Quelle eines nennt und die Übung dazu passt: „Overhead Press · Barbell“ ist „Schulterdrücken (Langhantel)“, „Overhead Press · Cable“ nicht.

Unterstützte Sätze (negatives Gewicht in der Quelle) bilden eine eigene Zuordnung, getrennt von den Sätzen mit Körpergewicht oder Zusatzlast unter demselben Namen; ein Name, der selbst „assistiert“, „unterstützt“ oder „assisted“ sagt, ist ganz unterstützt. Sie passen nur zu einer eigenen Eigengewichts- oder assistierten Übung gleichen Namens oder zu einer assistierten Übung derselben Bewegung: zuerst zu einer eigenen, etwa aus einem früheren Import („Pull-Up (assistiert)“ für „Pull-Up“), sonst zur eingebauten („Klimmzug (assistiert)“). Gibt es keine, werden sie eine neue eigene Übung der Kategorie „Assistiert“. Umgekehrt wird ein Name ohne Unterstützung nie wegen Ähnlichkeit einer assistierten Übung zugeordnet. So bleiben die Rekorde beider Übungen getrennt.

Jede vorgeschlagene neue Übung bekommt einen Namen, den noch keine Übung trägt (auch keine archivierte, keine eingebaute in irgendeiner Sprache) und kein anderer Vorschlag desselben Imports. Diese Regeln stehen in `ImportExerciseCatalog` und gelten für Trainings- und Planimport gleich. Ist der fremde Name vergeben, hängt `ForeignImportSession` das Gerät an („Kreuzheben (Kurzhantel)“), bei unterstützten Übungen den Zusatz „assistiert“ bzw. „assisted“ aus der App-Sprache („Pull-Up (assistiert)“, weil „Pull-Up“ der englische Name von „Klimmzug“ ist), notfalls eine Zahl. So landen die Sätze einer als „Neu“ gezeigten Übung nie still in einer vorhandenen.

`ForeignImportReview` hält den Prüfzustand für beide Plattformen: Ziele je Übung, `chooseExisting`, `confirmSuggestion`, `newExerciseDraft`/`setNewExercise` (prüft den Namen und liefert `NewExerciseNameProblem.EMPTY` oder `TAKEN`), `rows()` für die Liste, `preview()` und `rebasedOn(newCurrent)`, das die Prüfung auf geänderten Daten neu aufbaut und die Auswahl übernimmt, wo sie noch geht (vorhandene Übung noch da, Name der neuen Übung noch frei).

## Vorschau und Zusammenführen (`ForeignImportSession`)

- `preview(targets)` zählt, was der Import mit dieser Zuordnung hinzufügt: Zeitraum, Trainings, Sätze, Duplikate, neue Übungen und übersprungene Einträge je `ForeignImportSkipReason` (`NOT_COMPLETED`, `TIMED_SET`, `INVALID_DATE`, `INVALID_WEIGHT`, `INVALID_REPS`, `IMPLAUSIBLE_VALUE`, `MISSING_EXERCISE`, `UNREADABLE_LINE`, `EMPTY_WORKOUT`).
- `merge(targets, texts)` liefert das vollständige `BackupPayloadV1` aus den aktuellen Daten plus den neuen Trainings. Vorhandene Zeilen behalten Ids und Inhalt; nichts wird ersetzt. Neue Übungen, Trainings und Sätze bekommen frische Ids, die Rekorde der berührten Übungen werden neu aufgebaut.

Regeln beim Übernehmen:

- Importierte Trainings sind freie, beendete Trainings ohne Plan, mit Startzeit und Dauer der Quelle (ohne Dauer, etwa bei Boostcamp: Dauer 0). Die lokale Uhrzeit der Quelle wird in der Zeitzone des Geräts gespeichert.
- Aufwärmsätze werden `WARMUP`, alle anderen normale Sätze. RPE von 1 bis 10 bleibt erhalten.
- Unterstützte Sätze behalten ihre Unterstützung als negatives Gewicht (`SetLoad`, angezeigt als „Körpergewicht − 14 kg“). Sagt schon der Name der Übung, dass sie unterstützt ist, gilt auch ein Gewicht ohne Vorzeichen als Unterstützung („Assisted Pull-Up“ mit 40 kg).
- Die Trainingsnotiz beginnt mit der Herkunft („Importiert aus Liftin“) in der App-Sprache (`ForeignImportTexts`).
- Sätze mit Zeit oder Strecke statt Wiederholungen und Sätze mit 0 Wiederholungen werden übersprungen und gezählt, ebenso Trainings ohne einen übernehmbaren Satz.
- **Duplikat:** Ein Training gilt als schon vorhanden, wenn ein gespeichertes Training in derselben Minute beginnt, gleich viele Sätze und dieselben Übungen hat. Dieselben Übungen heißt: Die zugeordneten Übungen stimmen überein (Übungen, die der Import neu anlegen würde, zählen als Platzhalter), oder das gespeicherte Training hat gleich viele Übungen mit denselben Satzzahlen je Übung. So findet ein zweiter Import derselben Datei seine Trainings auch dann wieder, wenn beim ersten anders zugeordnet oder eine neue Übung umbenannt wurde.

## Speichern

Beide Plattformen speichern wie nach einem Backup-Import, nur ohne zu ersetzen:

- **Android:** `ForeignImportViewModel` (feature/settings) liest die Datei, hält das `ForeignImportReview` und ruft `BackupRepository.importMerged(expectedCurrent, merged)`. Das schreibt im selben Pfad wie ein Backup-Import (`replaceAllWithRecovery`): Der Stand, der Wiederherstellungspunkt wird, muss `expectedCurrent` entsprechen, und die Transaktion prüft vor dem Ersetzen, dass die Daten noch genau diesem Wiederherstellungspunkt entsprechen. Dazwischen kann also nichts verloren gehen. Sonst kommt `BackupConcurrentModificationException`; das ViewModel baut die Prüfung dann mit `rebasedOn` neu auf. Danach werden die XP-Feier zurückgesetzt, fehlende Progressions-Ergebnisse erzeugt und offene Vorschläge abgeglichen.
- **iOS:** `IosForeignImportFeature` (shared/iosMain) ist die Brücke für Swift. `importReview` speichert über `SharedStateStore.mergeIfUnchangedWithRecovery` mit Wiederherstellungspunkt (`IosTrainingStore.withSafetyCopy`; Prüfung und Schreiben laufen unter dem Store-Mutex) und lässt danach `ProgressionLifecycle` laufen; ein Fehlschlag dabei kommt als `progressionRecoveryFailed` in der Zusammenfassung. Haben sich die Daten geändert, baut die Brücke die Prüfung neu auf und meldet `DATA_CHANGED`. `IOSForeignImportViewModel` und `IOSForeignImportReviewScreen` bilden die Oberfläche; Fehlergründe kommen als Codes und werden in Swift übersetzt, Meldungen des Stores über `ilSharedMessage`.

Rekorde, e1RM und Progression werden also wie nach einem Backup-Import nachgezogen. Danach folgen auf beiden Plattformen eine interne Kopie des neuen Stands und, wenn ein Ordner gewählt ist, eine automatische Sicherung (siehe [`datensicherheit.md`](datensicherheit.md)).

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

Regeln: Titel vor dem ersten `·` wird `name`, der Rest `routine` („Standalone workout“, „Day 2 · Week 4 · Plan“). Aus der Übungszeile werden Name, Gerät und ein Ziel wie `6 reps`/`5 Wdh.` (Spannen wie `8-12 reps` ergeben kein `targetReps`). Eine Übung ohne eigene Spaltenzeile nimmt die letzte der Datei, sonst KG und REPS. Ein Training mit unlesbarem Datum wird mit allen seinen Zeilen übersprungen, damit seine Sätze nicht beim vorigen landen. Aus demselben Grund schließt eine unverständliche Zeile die laufende Übung: Die folgenden Sätze erscheinen als Warnung, bis eine neue Übungszeile kommt. Übungszeilen dürfen von einer Tabellenkalkulation mit leeren Feldern aufgefüllt sein (`"1. Squat";;`). Daten mit Schrägstrich (`05/03/2026 18:10`, etwa nach dem Speichern in einer Tabellenkalkulation) gelten in allen Formaten als unlesbar (`INVALID_DATE`), weil Tag und Monat nicht eindeutig sind. Die zweite Datei „Plans“ liest `AlphaProgressionPlanCsvParser` (nächster Abschnitt).

### Boostcamp (`BoostcampParser`)

Boostcamp hat **keinen dokumentierten Export**. Lesbar ist das JSON, das die Web-App auf boostcamp.app/history lädt (Anfrage `history?…` im Netzwerk-Tab des Browsers, „Copy value“). Die Struktur ist nur durch `blaekhossa/boostc_2_dataframe` (Konverter mit Beispieldatei und aus echten Daten abgeleiteter Feldliste) belegt; alle Werte unten sind daraus, nichts an einer eigenen Datei geprüft.

- Wurzel: Objekt Datum → Liste von Sitzungen, auch in `{"data": …}` verpackt oder als reine Liste.
- Sitzung: `title` wird `name`, `name` wird `routine` (wenn anders), `finished_at` (UTC, ISO oder Epoch) wird in die übergebene Zeitzone umgerechnet und als **ungefähre Startzeit** benutzt; die Dauer bleibt leer. Ohne `finished_at` gilt der Datumsschlüssel um 0:00.
- Übung (`records`): `name`, `equipments` als Gerät, `user_notes`/`notes` als Notiz.
- Satz: `value` ist das Gewicht (negativ = Unterstützung), `weight_unit` `kg`/`lbs`, `amount` die Wiederholungen oder, wenn `target_type` eine Zeit nennt, die Zeit (`time_unit` `sec`/`min`). `skipped` wird übersprungen, `isWarmup` markiert Aufwärmsätze, `valueEmpty`/`amountEmpty` heißen kein Wert. RPE nur aus einem Feld `rpe`; was `archived_rpe` bedeutet, ist unklar.

Das CSV der Chrome-Erweiterung „Boostcamp History → CSV“ und „Workout als Text speichern“ werden nicht gelesen; ihr Format ist unbekannt.

## Pläne aus Alpha Progression

Der Planexport von Alpha Progression enthält die Trainingspläne, nicht die Trainings. Thrym legt daraus Pläne und Meta-Pläne an. Dauer und Startdatum eines Plans speichert Thrym nicht; Datenbank und Backup-Format ändern sich dafür nicht.

### Format (`AlphaProgressionPlanCsvParser`)

**Belegt** an einem echten deutschen Export (13 Pläne, 42 Tage; er liegt nicht im Repository): UTF-8 mit BOM, CRLF, `;`, Felder in Anführungszeichen, Blöcke durch Leerzeilen getrennt, neuester Plan zuerst.

```
"Herbstblock · 12 Wochen";2026-09-10                          Plan: Name · Dauer; Startdatum
"Tag 1 · Tag 1: SCHWERE BEINE"                                Tag: Tag n · Name des Tages
"1. Kniebeugen · Langhantel";"4 Sätze";"8 Wdh"                Übung: n. Name · Gerät; Sätze; Ziel
"2. Rudern weit · Maschine";"3 Sätze";"1 Dropset";"8 Wdh"     mit Dropsets („1 Dropset“, „2 Dropsets“)
"3. Seitheben · Maschine · Superset 1";"3 Sätze";"15 Wdh"     Supersatz innerhalb des Tages
"4. Beinpresse dual · Maschine";"0 Sätze";"15 Wdh"            0 Sätze kommen vor
```

Der Name des Tages steht hinter „Tag n · “ und kann „Tag 1“, „Tag 1: NAME“, „Tag 1-Oberkörper“ oder „A“ sein; die Nummer im Namen muss nicht zur Nummer davor passen. „1 Woche“ und „1 Satz“ stehen im Singular, Namen können Ziffern enthalten („Schrägbankdrücken 20°“).

**Angenommen, nicht gesehen:** der englische Export („Day 1 · Push“, „4 sets“, „1 set“, „8 reps“, „1 drop set“/„dropsets“, „6 weeks“/„1 week“), Wiederholungsbereiche („8-12 Wdh“), Zeitziele („30 Sek“, „45 sec“, „2 Min“), Datum als `10.09.2026` oder `2026/09/10`, Dateien ohne BOM, mit LF und ohne Anführungszeichen. Ein unbekanntes Feld meldet der Parser als `UNKNOWN_VALUE` und behält den Rest der Zeile, eine Übungszeile ohne Satzzahl als `UNKNOWN_LINE`, mehr als 100 Sätze oder über 1000 Wiederholungen als `IMPLAUSIBLE_VALUE`. Ein Plan mit unlesbarem Datum bleibt (ohne Datum) und meldet `INVALID_DATE`; ein leeres oder fehlendes Datum ist kein Fehler. Tage und Übungen vor dem ersten Plan bzw. Tag melden `ROW_OUTSIDE_WORKOUT`.

Kopfzeilen liest der Parser nachsichtig, damit nichts still im falschen Plan oder Tag landet: Die erste Zeile eines Blocks (Dateianfang oder nach einer Leerzeile), die weder Tag noch Übung ist, beginnt einen neuen Plan, auch ohne Datum oder Dauer; ebenso jede Zeile mit Dauer in Wochen oder einem datumsähnlichen zweiten Feld. Ein Tag darf auch „Tag1 · Push“, „Tag 1: Push“, „Day 1 - Push“, „Day 2 Pull“ oder nur „Tag 3“ heißen. Nach einer Leerzeile und nach einer unverständlichen Zeile mit nur einem Feld (vermutlich ein Kopf in unbekannter Form, `UNKNOWN_LINE`) gehören Übungen zu keinem Tag mehr; sie melden `ROW_OUTSIDE_WORKOUT`, bis die nächste Tageszeile kommt.

Zwischenmodell (`ImportedPlan.kt`): `ImportedPlan` (Name ohne Dauer, Dauer in Wochen, Startdatum, Tage, Zeile), `ImportedPlanDay` (Nummer, Name, Übungen), `ImportedPlanExercise` (Nummer, Name, Gerät, Supersatznummer, Sätze, Dropsets, Ziel als `ImportedPlanGoal.Reps(min, max)` oder `Seconds(min, max)`).

### Prüfung (`ForeignPlanImportSession`, `ForeignPlanImportReview`)

- **Planauswahl:** `plans` listet die importierbaren Pläne in Dateireihenfolge mit Name, Startdatum, Wochen und der Zahl der Tage und Übungen, die der Import anlegt. Vorausgewählt ist nur der neueste (`defaultSelection`: spätestes Startdatum, bei Gleichstand der erste in der Datei). Weitere lassen sich mit `togglePlan(index)` dazuwählen. Ein Plan ohne Tag mit Übungen wird nicht angeboten und als `EMPTY_PLANS` gezählt.
- **Zuordnung:** dieselbe wie beim Trainingsimport (`ExerciseMatcher`, `ForeignImportReviewRow`, „Übung wählen“, „Als eigene Übung anlegen“, „Vorschlag passt“), aber nur für die Übungen der ausgewählten Pläne. Eine Wahl bleibt, wenn ihr Plan ab- und wieder angewählt wird. Satzzahl einer Zeile ist die Summe der geplanten Sätze, das Gerät gehört wie beim Trainingsimport zum Schlüssel.
- **Vorschau** (`ForeignPlanImportPreview`): ausgewählte Pläne, anzulegende Thrym-Pläne und Meta-Pläne, Übungen in den Plänen, neue eigene Übungen und Hinweise je `ForeignPlanImportNoteReason`: `ZERO_SET_EXERCISES` (Übungen mit 0 Sätzen, ausgelassen), `DROP_SETS_NOT_IMPORTED` (Übungen mit Dropsets), `TIME_GOALS_NOT_IMPORTED` (Übungen mit Zeitziel), `MISSING_GOAL`, `EMPTY_DAYS`, `EMPTY_PLANS`, `UNREADABLE_LINES` (Warnungen des Parsers, je Plan nach Zeilen zugeordnet).

### Abbildung auf Thrym (`ForeignPlanImportSession.merge`)

- Ein Plan mit mehreren Tagen wird je Tag ein Trainingsplan „<Plan> · <Tag>“ und ein Meta-Plan mit dem Plannamen, die Tagespläne in Dateireihenfolge. Ein Plan mit einem Tag wird ein einzelner Trainingsplan mit dem Plannamen, ohne Meta-Plan.
- Der Tagesteil ist der Name hinter „Tag n · “. Beginnt er nicht schon mit „Tag n“ oder „Day n“, steht „Tag n: “ davor, mit dem Wort für Tag aus der App-Sprache (`ForeignPlanImportTexts.dayLabel`, Android `foreign_import_plans_day_label`, iOS `IOSForeignImportTexts.planDayLabel`): „Plan · Tag 1: A“, aber „Plan · Tag 1-Oberkörper“. Ohne Namen heißt der Tag „Tag n“.
- Trägt ein bestehender Plan oder Meta-Plan den Namen schon (Groß-/Kleinschreibung egal), oder ein früherer Plan desselben Imports, bekommt der neue „ (2)“, „ (3)“ … Ein zweiter Import derselben Datei legt die Pläne also noch einmal an, mit Nummer; die neuen Übungen des ersten Imports werden dabei wiederverwendet.
- Je Übung: Sätze als Zielsätze, die untere Grenze des Wiederholungsziels als Zielwiederholungen (10, der Standard des Planeditors, bei Zeitziel oder ohne Ziel), 0 kg, Standardpause, manuelle Progression, keine Einzelsatzziele. Dropsets werden nicht übernommen, weil Planvorgaben keine Drop-Satzart kennen (`PlannedSets.valid` erlaubt `NORMAL`, `WARMUP` und `BACKOFF`); Zeitziele nicht, weil Pläne keine kennen. Übungen mit 0 Sätzen, Tage ohne Übungen und Pläne ohne Tage entfallen.
- „Superset n“ wird eine Supersatzgruppe des Tagesplans, wie der Planeditor sie speichert: aufeinanderfolgende Übungen mit derselben Nummer und mindestens zwei Mitgliedern bilden eine Gruppe, nummeriert 1, 2, … je Plan; eine Nummer an einer einzelnen Übung entfällt. Die Reihenfolge der Datei bleibt.
- Die Pläne werden vom ältesten zum neuesten angelegt (`createdAt` aufsteigend), damit der neueste Plan der Datei auch in Thrym der neueste ist. Innerhalb eines Plans bekommt Tag 1 die späteste Anlagezeit: Die Planliste auf Android sortiert neueste zuerst (`ORDER BY createdAt DESC`) und zeigt die Tage so von Tag 1 abwärts; iOS sortiert nach Namen. Alles bekommt frische Ids über den vorhandenen.

### Speichern

Wie beim Trainingsimport ein vollständiges `BackupPayloadV1`, gespeichert in einem Schritt mit Wiederherstellungspunkt: Android `ForeignImportViewModel.confirmPlans` über `BackupRepository.importMerged` (eine Room-Transaktion mit Prüfung auf zwischenzeitliche Änderungen), iOS `IosForeignImportFeature.importPlans` über `SharedStateStore.mergeIfUnchangedWithRecovery`. Pläne, Meta-Pläne und neue Übungen entstehen also ganz oder gar nicht. Haben sich die Daten seit der Prüfung geändert, wird nichts gespeichert und die Prüfung mit Auswahl neu aufgebaut, wie beim Trainingsimport. XP und Progression werden nicht nachgezogen, weil keine Trainings dazukommen. Das Ergebnis lautet „X Tagespläne und Y Meta-Pläne angelegt“ (Android `foreign_import_plans_done`, iOS `IOSForeignImportTexts.plansImportDone`). „Tagespläne“ heißen hier die angelegten Thrym-Trainingspläne, damit sie nicht mit den „Plänen“ der Datei verwechselt werden.

### Oberfläche (iOS)

`IOSForeignImportReviewScreen` (dasselbe Sheet wie beim Trainingsimport, Titel „Planimport“): oben „Pläne“ mit allen Plänen der Datei, je Zeile Haken, Name und „Start 28. Juli 2026 · 8 Wochen · 2 Tage · 4 Übungen“; ein Tipp wählt den Plan an oder ab (Fußzeile „Der neueste Plan ist ausgewählt. Wähle weitere Pläne, um sie mit zu importieren.“). Darunter „Überblick“ mit „Tagespläne“, „Meta-Pläne“, „Übungen in den Plänen“ und „Neue eigene Übungen“, dem Hinweis zur Abbildung auf Tagespläne und Meta-Plan und dem Wiederherstellungspunkt; ohne gewählten Plan steht dort „Wähle mindestens einen Plan.“, und „Importieren“ ist gesperrt. Es folgen „Hinweise“ (`IOSForeignImportTexts.planNote`) und „Übungen“ mit derselben Zuordnung wie beim Trainingsimport. Nach dem Import schließt das Sheet, und die Einstellungen melden „Import fertig“ mit etwa „5 Tagespläne und 2 Meta-Pläne angelegt“. VoiceOver liest eine Planzeile als Name mit Details, dem Zustand „Ausgewählt“ und dem Hinweis „Nimmt den Plan in den Import auf.“ bzw. „Nimmt den Plan aus dem Import.“, eine Übungszeile als „Quelle, n Sätze, Zuordnung: Ziel, Neu/Bitte prüfen“ ohne den Pfeil (`IOSForeignImportTexts.planAccessibilityLabel`, `rowAccessibilityLabel`; gilt auch beim Trainingsimport). Das Sheet hängt an `IOSForeignImportViewModel.isShowingAnyReview`; `canConfirm` und `confirm()` gelten für die offene Prüfung.

Schnittstellen für die Oberfläche: Android `ForeignImportUiState.planReview` (`ForeignPlanImportReviewUi` mit `plans`, `preview`, `rows`), `togglePlan(index)`, `confirmPlans(texts)` und das Ereignis `ForeignImportEvent.ImportedPlans`; die Aktionen der Zuordnung gelten für die offene Prüfung. iOS `IosForeignImportFeature.inspect` liefert eine `IosForeignPlanImportReview`, dazu `togglePlan`, `planChooseExisting`, `planConfirmSuggestion`, `planDraftForNewExercise`, `planSetNewExercise`, `importPlans`; `IOSForeignImportViewModel` hat `planReview`, `isShowingPlanReview`, `togglePlan(index:)` und `confirmPlanImport()`.

### Oberfläche (Android)

`ForeignPlanImportReviewScreen` (feature/settings) ersetzt wie die Trainingsprüfung die Einstellungen, solange `ForeignImportUiState.planReview` gesetzt ist: Vollbild „Import aus Alpha Progression“ mit Schließen-Knopf und Zurück-Taste (beides verwirft die Prüfung ohne Änderung).

- **Pläne:** „Der neueste Plan ist ausgewählt. Wähle weitere Pläne, um sie mit zu importieren.“ Darunter jeder Plan als Karte mit Kontrollkästchen, Name und „Start 28.07.2026 · 8 Wochen · 2 Tage · 4 Übungen“ (Datum im Gerätelocale; was die Datei nicht nennt, fehlt). Die ganze Karte schaltet um (`toggleable`, Rolle Checkbox), TalkBack liest sie als ein Kontrollkästchen mit Name, Details und Zustand.
- **Überblick:** Tagespläne, Meta-Pläne, Übungen in den Plänen, neue eigene Übungen, der Hinweis zur Abbildung („Jeder Tag eines Plans wird ein eigener Tagesplan; ein Plan mit mehreren Tagen bekommt dazu einen Meta-Plan …“) und der Wiederherstellungspunkt.
- **Hinweise:** nur wenn es welche gibt, je Grund eine Zeile („5 Übungen mit 0 Sätzen ausgelassen“, „Dropsets nicht übernommen bei 12 Übungen“ …).
- **Übungen:** dieselben Zeilen und dasselbe Menü wie bei der Trainingsprüfung (`MappingRow`, `ExerciseAssignmentOverlays`), nur für die gewählten Pläne; die Satzzahl ist die Summe der geplanten Sätze.
- „Importieren“ ist gesperrt, solange kein Plan gewählt ist; der Knopf sagt dann „Wähle mindestens einen Plan.“ Nach dem Import schließt die Prüfung, und die Einstellungen zeigen als Snackbar „Import fertig: 6 Tagespläne und 2 Meta-Pläne angelegt.“ (Pluralformen in en und de).

## Offen

- Echte Exporte von Alpha Progression (Trainings deutsch und englisch, Pläne englisch) und Boostcamp besorgen und die Annahmen oben bestätigen oder korrigieren. Bisher sind Liftin und der deutsche Planexport von Alpha Progression an echten Dateien geprüft.
- Thrym speichert weder Zeit noch Strecke pro Satz; solche Werte gehen nur als Zählung mit.

## Tests

- `shared/src/commonTest/kotlin/com/thrym/shared/importing/`: `LiftinCsvParserTest`, `AlphaProgressionCsvParserTest`, `AlphaProgressionPlanCsvParserTest`, `BoostcampParserTest`, `ForeignImportDetectorTest`, `ImportValuesTest`, `ImportTextDecoderTest`, `ExerciseMatcherTest`, `ForeignImportSessionTest`, `ForeignImportReviewTest`, `ForeignPlanImportSessionTest`, `ForeignPlanImportReviewTest`.
- Android: `ForeignImportViewModelTest` (app, auch Planprüfung und `confirmPlans`), `BackupRepositoryImplTest` (data, `importMerged`, auch Pläne und Meta-Plan in einer Transaktion).
- Android-UI: `ForeignPlanImportFlowTest` (androidTest in app): Prüfansicht mit synthetischer Plandatei, Vorauswahl nach Startdatum, „Wähle mindestens einen Plan.“, zweiten Plan dazuwählen, Zuordnung über die Übungsauswahl ändern, importieren; prüft Snackbar und gespeicherte Pläne, Meta-Plan, Supersatz, Sätze und Wiederholungen. Texte über `getString`, läuft in Englisch und Deutsch.
- iOS: `ForeignImportTests` (Vorschau, Zuordnung, Namensprüfung und Speichern über die Brücke, Planprüfung und Planauswahl, gesperrtes „Importieren“ ohne Plan, VoiceOver-Texte), `LocalizationTests` (Pluralformen der Plantexte in beiden Sprachen). Die Beispieldateien in `ForeignImportFixtures` und `ForeignPlanImportFixtures` sind synthetisch: Sie bilden die Formate nach (beim Planexport alle Formen des echten deutschen Exports), enthalten aber keine echten Trainingsdaten.

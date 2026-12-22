# Cardio

Cardio-Übungen loggst du mit Zeit, Strecke oder Intervallen statt mit Gewicht und Wiederholungen, zusammen mit Kraftübungen oder als reine Cardio-Einheit. Ein Eintrag heißt „Block“.

14 Übungen sind eingebaut: Gehen, Steigungsgehen, Joggen, Laufband, Sprintintervalle, Fahrrad, Ergometer, Air Bike, Rudergerät, Ski-Ergometer, Crosstrainer, Treppensteiger, Seilspringen und Schwimmen. Eigene Übungen bekommen die Kategorie „Cardio“. Zwischen Kraft und Cardio lässt sie sich nur wechseln, solange es keine Sätze oder Pläne zu der Übung gibt.

## Eingabe

Dieselben Felder gelten im Training (ausführlich und einfach), im Plan und beim Korrigieren im Verlauf.

- **Durchgehend:** Zeit und Strecke, mindestens eines von beiden. **Intervalle:** Runden, Belastung, Pause und optional die Gesamtstrecke. Die Pause nach der letzten Runde zählt nicht zur Gesamtzeit: 8 × 1:00 / 1:00 sind 15 Minuten.
- **Zeit:** `30` heißt 30 Minuten, in den Intervallfeldern 30 Sekunden. `12:30` heißt überall Minuten und Sekunden, `1:05:00` Stunden. Komma und Punkt gelten als Doppelpunkt, danach braucht es zwei Ziffern; `1,5` wird deshalb abgelehnt.
- **Tippen:** Ein vorbelegter Wert ist beim Antippen markiert, die erste Ziffer ersetzt ihn. Von Feld zu Feld geht es über die Tastatur.
- **Grenzen:** 24 Stunden, 1.000 km, 1.000 Runden.

| Übung | Strecke | Ergebnis |
|---|---|---|
| Rudergerät, Ski-Ergometer | m | Zeit je 500 m |
| Schwimmen | m | Zeit je 100 m |
| Fahrrad, Ergometer, Air Bike | km oder mi | km/h oder mph |
| alle übrigen und eigene | km oder mi | min/km oder min/mi |

Tempo und Geschwindigkeit gibt es nur für durchgehende Blöcke mit Zeit und Strecke.

## Plan und Training

- **Plan:** Anzahl der Blöcke und, wenn „Mit Ziel“ an ist, ein Ziel, das für jeden Block gilt. Progression und Pausenzeit gibt es für Cardio nicht.
- **Ziel als Text:** „30 min“, „2 × 20 min“, „3 × (8 × 1:00 / 1:00)“. Verschiedene Blöcke, die nur ein Backup mitbringen kann, stehen hintereinander („30 min, 10 min“, `CardioPlan.groups`).
- **Vorbelegt** sind Art, Zeit und Intervalle aus dem Plan, sonst vom letzten Mal. Die Strecke bleibt leer; die geplante, sonst die letzte, steht nur grau im Feld, damit niemand sie mit einem Tipp auf den Haken loggt. TalkBack und VoiceOver sagen dazu „Ziel“ oder „Letztes Mal“. Ohne Ziel und ohne Verlauf sind alle Felder leer, und der Haken setzt den Cursor ins erste.
- Auf der Cardio-Karte fehlen Gewicht, Wiederholungen, Scheiben, Satztyp, Aufwärm- und Dropsatz und der Coach. RPE gibt es nur in der ausführlichen Ansicht, immer als RPE, auch wenn sonst RIR eingestellt ist.
- Nach einem Block startet kein Pausentimer. Sind alle geplanten Blöcke geloggt, steht auf Android „Erledigt“ auf der Karte; ob das Ziel erreicht ist, vergleicht die App nicht.
- Blöcke lassen sich korrigieren, löschen und zurückholen. Sie zählen im Satzfortschritt und bei „Alle geplanten Sätze geschafft“.
- Im Deload bleibt Cardio unverändert. „Satzwerte übernehmen“ lässt es aus.

## Auswertung

- **Abschluss und Verlauf** nennen Zeit und Strecke zusätzlich zum Volumen („Cardio: 45 min · 5 km“), bei einer reinen Cardio-Einheit statt des Volumens.
- **Übungsseite:** längste Zeit, längste Strecke, bestes Durchschnittstempo und die letzten Einheiten. Das Tempo zählt erst ab 1 km am Stück (Rudergerät und Ski-Ergometer 500 m, Schwimmen 100 m), Intervalle zählen dafür nicht.
- **Statistik:** „Cardio-Minuten pro Woche“ über 8 Wochen, nur wenn es Cardio gibt. Ein Block gehört zu dem Tag, an dem er abgeschlossen wurde, auch in der Woche auf der Startseite. Bei Intervallen zählen die Pausen dazwischen mit.
- **XP:** Eine Einheit mit mindestens einem Cardio-Block zählt als Training. Für Cardio-Bestwerte gibt es keine XP.
- Blöcke, die nach „Übung ersetzen“ nicht zum Verlauf ihrer Übung zählen ([`uebung-ersetzen.md`](uebung-ersetzen.md)), fehlen bei den Bestwerten der Übungsseite (`CardioSetRecord.countsForExerciseHistory`), zählen aber für Abschluss, Verlauf und Cardio-Minuten pro Woche.
- Cardio zählt nie für Volumen, geschätztes 1RM, Rekorde, Muskelgruppen, Progression oder die Belastung in der Trainingsbereitschaft.

## Daten

Ein Block ist ein `NORMAL`-Satz mit 0 Wiederholungen, 0 kg und einem `CardioBlock`. Room speichert ihn in fünf Spalten von `workout_sets`, das Backup verschachtelt als `cardio`. Gespeichert werden Sekunden und Meter; Gesamtzeit und Tempo werden berechnet. Das Ziel steht als ein `PlannedSet` je Block in den Satzvorgaben (`CardioPlan`), mit `reps` 1 und 0 kg als Platzhalter.

`isLogged` (Wiederholungen oder Cardio) sagt, ob etwas gemacht wurde. `isStrengthSet` (kein Cardio) entscheidet, ob ein Satz für die Kraftauswertung zählt.

Welche Einheit gilt, folgt aus dem gespeicherten Namen der Übung (`CardioProfile.forExercise`). Dazu wird nichts gespeichert.

## Umsetzung

| | Ort |
|---|---|
| Regeln (Eingabe, Einheiten, Ziel, Auswertung) | `shared/src/commonMain/kotlin/com/thrym/shared/cardio/` |
| Android, gemeinsam | `core/designsystem/…/presentation/cardio/`: Felder, RPE-Auswahl, Texte, Summen |
| Android, Training | `CardioExerciseCard.kt` und `CardioEntries.kt` in `feature/workout` |
| Android, Plan und Verlauf | `PlanCardioTarget.kt` in `feature/plans`, `HistoryCardio.kt` in `feature/history` |
| Android, Auswertung | `CardioStats.kt` in `feature/statistics`, `CardioWeeksCard.kt` in `feature/dashboard` |
| iOS | `iosApp/ThrymIOS/Cardio/`, `Workout/IOSWorkoutCardio.swift`, `Plans/IOSCardioTargetEditor.swift`, `Statistics/IOSCardioStatistics.swift` |

`CardioWorkoutFlowTest` (Android) spielt ein Training mit Kraft, Intervallen und Laufen sowie eine reine Cardio-Einheit vom Start bis zum Verlauf durch, `CardioWorkoutTests` (iOS) prüft dieselben Abläufe über die Brücke. Für TalkBack und VoiceOver werden Zeiten ausgeschrieben („30 Minuten“).

## Was bewusst fehlt

Stoppuhr, Puls, Kalorien, Steigung, GPS, Werte je Runde, Cardio in den Programmvorlagen und der Import von Ausdauersätzen aus anderen Apps.

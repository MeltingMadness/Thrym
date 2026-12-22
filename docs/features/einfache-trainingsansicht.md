# Einfache Trainingsansicht

Unter Einstellungen → Training (Android: App-Verhalten) lässt sich die „Trainingsansicht“ wählen:

- **Ausführlich** (Standard): die volle Satzeingabe mit RPE/RIR, Satztyp, Absicht, Scheiben und Vorschlägen.
- **Einfach**: je Übung eine Tabelle mit Satz, Gewicht, Wiederholungen und einem Haken zum Loggen.

Gespeichert wird `WorkoutLoggingStyle` (`DETAILED`/`SIMPLE`, in `:shared` und `core/model`); fehlende und unbekannte Werte gelten als `DETAILED`. Wie alle Einstellungen ist sie nicht Teil des Backups. Die geloggten Daten sind in beiden Ansichten dieselben, umschalten geht auch während eines Trainings.

## Aufbau

- Offen ist nur die aktuelle Übung, bei einem Supersatz der ganze Block. Alle anderen sind eine Zeile mit Fortschritt („0/3“) und öffnen sich per Tipp. Ist ein Block fertig, öffnet sich der nächste des Plans. Im freien Training ist die zuletzt hinzugefügte oder angetippte Übung offen.
- Die Tabelle hat eine Zeile je Planplatz, nummeriert nach Platz. Zusatzsätze stehen dahinter. Auch die Zusammenfassung zählt die Sätze einer Übung durch (in beiden Ansichten), denn die gespeicherten Nummern haben nach dem Löschen Lücken. Geloggte Zeilen tragen einen Haken und öffnen per Tipp die Korrektur, genau eine Zeile ist aktiv, kommende sind gedimmt.
- Das Menü „…“ (Android: drei Punkte) enthält „Weiterer Satz“, „Aufwärmsatz“, „Dropsatz“ und das Verschieben. „Weiterer Satz“ ist gesperrt, solange die aktive Zeile schon ein Arbeitssatz ist.
- Nicht zu sehen sind Volumen, Übungsleiste, Coach-Vorschläge, Absicht und Scheibenrechner. Die Vollbildpause öffnet sich nicht von selbst, ein Tipp auf die Pausenleiste öffnet sie.
- RPE/RIR erscheint nur bei Plänen mit dem Schema RPE/RIR und nur bei Arbeitssätzen, weil diese Pläne sonst nie steigern würden.
- Bei Plan-Plätzen enthält das Menü auch „Übung ersetzen“ ([`uebung-ersetzen.md`](uebung-ersetzen.md)). Auf einem ersetzten Platz zählt der Fortschritt die Sätze mit, die die geplante Übung vor dem Tausch hatte.
- [Cardio](cardio.md) hat statt der Tabelle Blöcke mit Zeit, Strecke oder Intervallen, ohne RPE.
- Bei großer Schrift stehen die Felder untereinander.

## Regeln beim Speichern

- Es gibt einen Speicherweg für beide Ansichten: Android `logAction` in `ActiveSetCockpitCard`, iOS `IOSWorkoutInlineSetEntry.save()`.
- Der Satztyp kommt aus dem Planplatz oder dem Menü. „Standard-Aufwärmsatz“ bzw. „Warmup standardmäßig markieren“ gilt hier nicht.
- Fehlt Gewicht oder Wiederholung, loggt der Haken nicht und setzt den Fokus in das Feld. Dasselbe gilt für ein unberührtes 0 kg bei Übungen mit Gerät; eine selbst getippte 0 zählt.
- Nach dem Loggen nimmt die nächste Zeile 500 ms lang keine Tipps an, damit ein Doppeltipp nur einen Satz speichert (`LogTapGuard`, `IOSWorkoutLogTapGuard`). Auf iOS gilt dieselbe Sperre für die Alternativen-Chips und, in beiden Ansichten, für die Knöpfe des Abschlusses direkt nach dem Beenden.
- Die Korrektur ändert nur, was sie zeigt. Satztyp, RPE, Absicht und Lastverteilung bleiben erhalten.
- Getippte, noch nicht geloggte Werte überstehen das Öffnen einer anderen Übung (`SetEntries`, `IOSWorkoutEntryDrafts`), wandern beim Umschalten der Ansicht aber nicht mit. Unter Android gilt das in beiden Ansichten, auch für offene Korrekturen, und dort überstehen die Werte auch das Drehen des Geräts und ein Prozessende. Wird die Übung eines Planplatzes ersetzt, sind sie auf beiden Plattformen verworfen, auch nach dem Weg zurück.

## Code

- Android: `SimpleExerciseCard`, `SimpleSetTable`, `SimpleWorkoutRules`, `SetDrafts`, `SetEntries` in `feature/workout`; Tests `SimpleWorkoutRulesTest`, `SetEntriesTest` und `SimpleWorkoutFlowTest`.
- iOS: `IOSWorkoutSimpleCard`, `IOSWorkoutSimpleLogging`; Test `WorkoutSimpleLoggingTests`.

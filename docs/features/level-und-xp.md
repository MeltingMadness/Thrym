# Level und XP

Thrym zeigt den Weg durch die Thrymskvida, die Sage vom gestohlenen Hammer: acht Kapitel mit je drei Stufen, auf Android und iOS gleich. XP, Level und Kapitel werden aus dem Trainingsverlauf berechnet und nie gespeichert. Room-Schema und Backup bleiben unverändert, alte Trainings und importierte IronLog-Backups bekommen ihren Stand rückwirkend. Pausen kosten nichts.

Die Regeln liegen in `:shared` (`shared/src/commonMain/kotlin/com/thrym/shared/gamification/`), getestet in `LevelCurveTest`, `GamificationEngineTest` und `HeroJourneyTest`. Android liest die Daten über `GamificationRepository`, iOS über `IOSGamification`; beide rechnen im Hintergrund.

## XP

| Ereignis | XP | Grenze |
|---|---|---|
| Abgeschlossenes Training mit mindestens einem Arbeitssatz oder Cardio-Block | 100 | eins je Kalendertag voll, weitere am selben Tag 25 |
| Rekord (wie `SessionRecords`) | 40 | je Übung einmal, höchstens 3 Übungen je Training |
| Neue Marke (`StrengthMarks`) | 60 | je Übung einmal |
| Übernommene Steigerung (`ACCEPTED`, `ProgressionAutoApply.isSafeIncrease`) | 30 | höchstens 3 je Training |
| Wochenziel erreicht | 75 | einmal je Woche, auch wenn die Anzeige des Ziels aus ist |
| Comeback (vorheriges Training mindestens 21 Tage her) | 150 | |

- Höchstens 400 XP je Training; was darüber liegt, fällt in der Aufschlüsselung von unten weg.
- Volumen bringt keine XP. Das erste Training einer Übung bringt keinen Rekord. Für Bestwerte im [Cardio](cardio.md) gibt es keine XP; Feier und „So sammelst du XP“ sagen das.
- Sätze, die nicht zum Verlauf ihrer Übung zählen ([Übung ersetzen](uebung-ersetzen.md)), bringen keine Rekord- und Marken-XP. Das Training zählt trotzdem für Trainings-, Comeback- und Wochenziel-XP (`GamificationInput.historyExcludedSets`).
- Wer ein Training löscht, verliert dessen XP. Das wird nicht gefeiert und nicht angezeigt.

## Level, Kapitel und Sterne

- Der Schritt von Level n zu n+1 kostet `round(300 · n^1,2 / 50) · 50` XP (`LevelCurve`). 24 Level ergeben 8 Kapitel mit den Stufen I bis III. Die Levelnummer erscheint nirgends.
- Kapitel: Der Ruf, Das Federkleid, Die Spur, Die List, Der Wagen, Jötunheim, Das Festmahl, Der Hammer. Der Hammer liegt anfangs acht Rasten tief, jedes Kapitel holt ihn eine Rast höher („Hammer noch 5 Rasten tief“), im letzten ist er „heimgeholt“.
- Nach Kapitel 8 folgen „weitere Taten“ als Sterne, je 13.000 XP einer („Der Hammer · 2 ★“).
- Jede Stufe hat ein Emblem: eine bis drei Scheiben auf der Hülse, im Material des Kapitels. Android `core/designsystem/src/main/res/drawable-nodpi/emblem_chapter_N_tier_M.webp`, iOS `Assets.xcassets/Emblems/emblem-N-M`.

## Anzeige

- **Startseite:** Karte unter „Heute“ mit Emblem im Fortschrittsring, „Kapitel 3 von 8“, „Die Spur II“ und „Hammer noch 5 Rasten tief · 1.240 XP bis Stufe III“. Auf Stufe III nennt sie das nächste Kapitel, nach dem letzten Level die nächste Tat. Die Karte folgt auch korrigierten Sätzen und übernommenen Steigerungen sofort. Ein Tipp auf die Karte (Pfeil rechts) öffnet den Verlauf im Bereich „Erfolge“, immer auf dessen oberster Ebene und oben beim Stand, auch wenn dort zuletzt ein Training offen oder die Erfolge weiter unten gescrollt waren. Bereitschaft und Tagesform bleiben bis zur Etappe 4 des Plans.
- **Erfolge im Verlauf:** Oben im Verlauf wechselt ein Umschalter zwischen „Trainings“ und „Erfolge“; die Wahl bleibt beim Tab-Wechsel erhalten. Suche und Filter gibt es nur bei den Trainings. „Erfolge“ zeigt:
  - den Stand: Emblem im großen Ring, „Kapitel 3 von 8“, Titel, Szene des Kapitels, Tiefe des Hammers mit dem Weg zur nächsten Stufe und die XP gesamt;
  - „Die Heldenreise“: die acht Kapitel von oben nach unten. Abgeschlossene zeigen alle drei Scheiben, „Abgeschlossen“ (Kapitel 8: „Hammer heimgeholt“) und ihre Szene; das aktuelle ist in Kapitelfarbe hervorgehoben und nennt „Stufe II von III“; die übrigen sind grau gedimmt und nennen ihre Schwelle („Ab 19.300 XP“). Nach dem letzten Level folgt „Weitere Taten“ mit den Sternen;
  - „So sammelst du XP“: je Quelle die Regel und deine bisherigen XP mit Anzahl („1.200 XP“, „12×“), darunter die Grenze von 400 XP je Training.

  Die Erfolge werden neu berechnet, wenn ein Training abgeschlossen, geändert oder gelöscht wird, wenn sich ein Rekord oder eine Einstellung ändert, von der die XP abhängen (Wochenstart, Wochenziel, Einheit), und jedes Mal, wenn sie sichtbar werden. So zählen auch übernommene Steigerungen. Bis der neue Stand da ist, bleibt der alte stehen, ohne Ladeanzeige. Auf Android behalten Trainings, Filterleiste und Erfolge beim Umschalten jeweils ihre Scrollposition; auf iOS beginnt der andere Bereich oben. Kann Android die Erfolge nicht berechnen, zeigt es „Erfolge konnten nicht berechnet werden.“ mit „Erneut versuchen“. iOS braucht diesen Zustand nicht: Der Verlauf erscheint erst, wenn die Trainingsdaten geladen sind, und einen Ladefehler fängt die App für den ganzen Tab ab.

  Die Regeln für Kapitelstand und XP je Quelle stehen in `HeroJourney` (`:shared`). Android: `AchievementsView.kt` und `AchievementsViewModel.kt` in `feature/history`, Sprung über `openAchievements` in `TopLevelNavigation.kt`. iOS: `IOSHistoryAchievements.swift`, Sprung über `IOSTrainingStore.showAchievements()`.
- **Feier:** Schritt „Erfahrung“ mit „+245 XP“, Balken und Aufschlüsselung. Beim Aufstieg folgt „Neue Stufe“, „Neues Kapitel“ (mit der Szene des Kapitels und der Tiefe des Hammers) oder „Weitere Tat“, mit Konfetti und Erfolgs-Haptik. Details in [`../design-system.md`](../design-system.md).
- **Einstellungen:** Abschnitt „Erfolge“ mit „Spielelemente anzeigen“ (Standard aus, auch nach einer Neuinstallation). Aus verschwinden Level-Karte, der Umschalter im Verlauf mit den Erfolgen und die Feier; die XP zählen weiter, die Rekord-Marker im Training bleiben. Es gibt keinen Eintrag im Backup; die Einstellungen sind wie immer nicht Teil davon.

## Schon gefeiert

Jedes Gerät merkt sich die zuletzt gefeierte XP-Summe (Android DataStore, iOS UserDefaults). Nur daran entscheidet sich, ob die Feier einen Aufstieg zeigt, also auch einen Aufstieg, der durch rückwirkende XP entstand. Ohne Stand (erste Nutzung, nach Backup-Import, Wiederherstellung oder „Daten zurücksetzen“) vergleicht die Feier mit dem Stand vor dem Training, sodass nichts über Jahre nachgeholt wird.

Beendet Android den Prozess mitten in der Feier, geht sie danach beim selben Schritt weiter: Das Ergebnis liegt im gespeicherten Zustand des Trainings und wird nicht neu bestimmt, weil die gefeierte Summe da schon weitergerückt ist und der Aufstieg sonst fehlte. Endet der Prozess, bevor das Ergebnis dort liegt, wird die Feier neu bestimmt, aber mit der gefeierten Summe von vor dem Training, die ebenfalls dort liegt.

Auf Android wartet die Feier bis zu 3 Sekunden auf den Coach, damit automatisch übernommene Steigerungen schon zählen. Auf iOS gehören sie zum Beenden des Trainings.

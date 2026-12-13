# Rollierendes Volumen

Karte „Rollierendes Volumen“ in der Statistik, auf Android (`DashboardStatisticsScreen`) und iOS (`IOSStatisticsScreen`) gleich. Sie steht direkt unter „Volumen über acht Wochen“ und beantwortet die Frage, ob das Trainingsvolumen über Wochen und Monate steigt, stagniert oder fällt. Alles wird aus den gespeicherten Trainings und Sätzen abgeleitet. Room-Schema und Backup bleiben unverändert; neu ist nur eine lokale Einstellung für Zeitraum und Anzeige.

Die Berechnung liegt einmal in `:shared` (`shared/src/commonMain/kotlin/com/thrym/shared/analytics/SharedRollingVolume.kt`), getestet in `SharedRollingVolumeTest`. Android rechnet sie im `DashboardViewModel` aus dem Payload von `ReadinessProjectionSource.observePayload()`, iOS über `IosTrainingFeature.rollingVolumeJson` und `IOSTrainingStore.rollingVolume(filter:)`. Die Plattformen wählen nur das Fenster aus und formatieren.

## Volumen

- Gewicht × Wiederholungen der Arbeitssätze, dieselbe Regel wie die Acht-Wochen-Linie (`SharedTrainingAnalytics.workSetTonnage`): Normal-, Drop-, Failure- und Backoff-Sätze zählen, Aufwärmsätze und unbekannte Satztypen nicht. Sätze ohne Wiederholungen und mit ungültigem Gewicht fallen heraus.
- Nur abgeschlossene Trainings, nur Sätze mit `completedAt` bis jetzt.
- Körpergewichtsübungen zählen nur mit ihrer Zusatzlast; ein Satz ohne Zusatzlast oder mit Unterstützung bringt 0 kg, zählt aber als Arbeitssatz. Deshalb zeigt die Karte immer auch die Zahl der Arbeitssätze (und der Trainings).
- Deload-Trainings zählen mit. Enthält der Zeitraum oder die Vorperiode ein Training mit `isDeload`, steht darunter ein Hinweis („Enthält Deload-Trainings“, „Die Vorperiode enthält …“, „Beide Zeiträume …“).
- [Cardio](cardio.md) zählt nicht mit.

## Zeiträume

- 30, 60, 90 und 365 Tage sowie „Gesamt“. Die Fenster sind lokale Kalendertage und enden heute einschließlich: 30 Tage sind heute und die 29 Tage davor. Ein Satz gehört zum lokalen Tag seines `completedAt`; Zeitumstellung oder ein Training über Mitternacht verschieben nichts.
- Die Vorperiode ist gleich lang und endet am Tag vor dem Zeitraum.
- „Gesamt“ läuft vom ersten Arbeitssatz (im gewählten Filter) bis heute und hat keine Vorperiode.

## Anzeige

Wählbar, alle drei mit derselben Zusatzzeile (Pfeil und Vergleich) und der Satzzahl:

- **Ø pro Woche** (Standard): Volumen geteilt durch die Wochen des Zeitraums. Liegt das erste Training im Zeitraum, zählen nur die Tage ab dann, mindestens eine Woche. Ein Nutzer, der vor drei Monaten angefangen hat, sieht bei 365 Tagen also denselben Wochenwert wie bei 90 und nicht ein Viertel davon. Bei „Gesamt“ sind es die Wochen seit dem ersten Training.
- **Summe:** das Volumen des Zeitraums.
- **Veränderung:** Prozent gegenüber der Vorperiode, auf eine Nachkommastelle gerundet. Die Zusatzzeile nennt dann den Wert der Vorperiode („Vorher: 49.900 kg“).

Pfeil: bis ±3 % „stabil“ (waagerecht), darüber steigend oder fallend. Steigend in Erfolgsfarbe, fallend in Warnfarbe, weil ein Rückgang (Deload, Urlaub) nicht falsch sein muss.

Kein Vergleich, sondern ein Strich und ein Satz, wenn

- „Gesamt“ gewählt ist (keine Vorperiode),
- die Trainings im Filter nicht bis zum Beginn der Vorperiode zurückreichen (sonst entstünden bei neuen Nutzern Pfeile wie +400 %),
- die Vorperiode kein Volumen hat (etwa nach einer Pause oder nur Körpergewicht ohne Zusatzlast). Es gibt dann keine Division durch 0 und nie „0 %“.

Zeitraum und Anzeige merkt sich jedes Gerät lokal: Android im DataStore (`rolling_volume_view`, Text `"DAYS_30|PER_WEEK"` aus `RollingVolumeView.encode`), iOS in `UserDefaults` (`thrym.statistics.rollingVolume.range` und `.mode`). Beides ist nicht im Backup.

## Planfilter

Auf Android oben rechts neben dem Titel als Filter-Chip mit Menü, auf iOS als Menü direkt unter dem Titel: „Alle Pläne“, darunter die Meta-Pläne (mit „(Meta-Plan)“) und die Pläne, jeweils nur mit mindestens einem abgeschlossenen Training, nach Namen sortiert.

- **Plan:** zählt Trainings mit `session.planId`. Ein Plan, der in einer Meta-Plan-Rotation lief, trägt dort ebenfalls seine `planId`; er zählt also innerhalb und außerhalb der Rotation. So vergleicht man bei gleichem Plan.
- **Meta-Plan:** zählt Trainings mit `session.metaPlanId`, also die ganze Rotation (etwa Push, Pull und Beine zusammen). Wer rotiert, vergleicht damit am ehesten Gleiches mit Gleichem, weil ein einzelner Teilplan nur jede dritte Einheit trifft.
- Freie Trainings und aus Fremd-Apps importierte Trainings haben keine `planId` und erscheinen nur unter „Alle Pläne“.
- Der Filter gilt auch für „erstes Training“, Wochen-Durchschnitt und Vergleich. Er wird nicht gespeichert. Verschwindet der gewählte Plan (gelöscht), fällt die Karte auf „Alle Pläne“ zurück.

## Was bewusst fehlt

- Kein Muskelgruppen-Filter: Er hinge an der geplanten feineren Aufteilung der Muskelgruppen und kommt danach.
- Androids Acht-Wochen-Linie rechnet weiter im `DashboardViewModel` über Room (`getWorkSetsCompletedBetween`) und nicht über `:shared`. Sie weicht nur bei unbekannten Satztypen sowie negativen oder nicht endlichen Gewichten ab, die die Linie mitzählt. Die Umstellung bräuchte das Payload schon im ersten Laden und neue Tests für die Startseite (Volumen der Woche); sie bleibt ein eigener Schritt.

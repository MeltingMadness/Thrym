# Pausentimer auf dem Sperrbildschirm

Die laufende Pause eines Trainings ist auch außerhalb der App sichtbar: auf Android als laufende Benachrichtigung, auf iOS als Live Activity auf dem Sperrbildschirm und in der Dynamic Island. Am Ende einer Pause mit fester Dauer ertönt ein Signal, wenn der Trainingsbildschirm nicht zu sehen ist; dort gibt die App selbst Rückmeldung.

Stand: Android und iOS sind umgesetzt. Updates sind rein lokal, es gibt keine Push-Updates und keinen Server.

## Einstellung

- „Pausentimer auf dem Sperrbildschirm“ (englisch „Rest timer on lock screen“) in den Einstellungen im Abschnitt „Pause“ (Android) bzw. „Rest-Timer“ (iOS), Standard **an**.
- Android: Feld `lockScreenRestTimerEnabled` in `AppPreferences`, DataStore-Schlüssel `lock_screen_rest_timer_enabled`. iOS: `IosSettingsFeature`, UserDefaults-Schlüssel `settings.lockScreenRestTimerEnabled`. Beide laufen über `SettingsPreferencesController` in `:shared`.
- Ausschalten entfernt eine laufende Anzeige sofort und streicht das Endsignal, auch wenn der Trainingsbildschirm gerade nicht offen ist. Einstellungen sind nicht Teil des Backups.

## Gemeinsame Regeln in `:shared`

`shared/src/commonMain/kotlin/com/thrym/shared/workout/LockScreenRestTimer.kt`, Tests in `LockScreenRestTimerRulesTest`:

- Jede Übungszeile hat ihren eigenen Pausen-Timer, im Supersatz können mehrere gleichzeitig laufen (`LockScreenRestTimerCandidate`). Dauer > 0 ist ein Countdown, Dauer 0 zählt hoch.
- **Welche Pause gezeigt wird** (`select`): der laufende Countdown, der zuerst endet (bei Gleichstand der früher gestartete, dann der Schlüssel); ohne laufenden Countdown die zuletzt gestartete hochzählende Pause.
- **Was sich ändert** (`next`): `Start`, wenn noch nichts gezeigt wird; `Update` bei −15 s, +30 s, neuer Pause oder anderer Übung; `End(finished = true)`, wenn der gezeigte Countdown abgelaufen ist (Toleranz 1 s) oder −15 s ihn bis zu seinem Ende gekürzt hat (`hasEnded`); `End(finished = false)` bei Überspringen, Trainingsende, Verwerfen oder ausgeschalteter Einstellung.
- „Pause vorbei“ bleibt 15 s nach dem Ende der Pause stehen (`FINISHED_VISIBLE_SECONDS`).
- Die Knöpfe folgen der App: **−15 s** und **+30 s** (`SHORTEN_SECONDS`, `EXTEND_SECONDS`), nicht ±15 s.

## Android

Code in `feature/workout/src/main/java/com/thrym/app/presentation/workout/lockscreen/`, Tests in `RestTimerLockScreenTest`.

- **Benachrichtigung:** Kanal „Pausentimer“ (`rest_timer`, Wichtigkeit Standard, ohne Ton, Sichtbarkeit öffentlich), laufend und lautlos. Ein Countdown nutzt `setUsesChronometer`, `setChronometerCountDown` und `setWhen(Ende)`; `setTimeoutAfter` nimmt die Benachrichtigung am Ende weg, auch wenn der Prozess eingefroren oder beendet ist. Titel „Pause“ bzw. „Pause läuft“, Text „Als Nächstes: Bankdrücken · Satz 3“.
- **Knöpfe:** −15 s und +30 s (nur beim Countdown) und „Überspringen“. Ein Tipp öffnet das laufende Training (`MainActivity` mit `EXTRA_OPEN_SESSION_ID`).
- **Ende:** Ein Alarm (`AlarmManager`, exakt mit `setExactAndAllowWhileIdle`, wenn exakte Alarme erlaubt sind, sonst `setAndAllowWhileIdle`) weckt `RestTimerLockScreenReceiver`. Läuft der Trainingsbildschirm noch, entfernt er den abgelaufenen Timer oft schon vorher; wer zuerst kommt, löst das Signal aus, es ertönt nur einmal. Ist der Trainingsbildschirm nicht zu sehen (andere App, Sperrbildschirm, aber auch Startseite, Verlauf oder Einstellungen der App), erscheint „Pause vorbei“ auf dem Kanal „Pausenende“ (`rest_timer_finished`, hohe Wichtigkeit, Ton und Vibration) für 15 s. Ab Android 14 sind exakte Alarme („Wecker & Erinnerungen“) bei einer Neuinstallation aus, nur der Nutzer kann sie erlauben; ohne sie kann das Signal einige Minuten zu spät kommen, die Anzeige selbst endet trotzdem pünktlich. Ein Signal, das mehr als 5 Minuten zu spät käme, entfällt. Solange die Einstellung an und exakte Alarme aus sind, zeigt der Eintrag in den Einstellungen einen Hinweis mit „Erlauben“, das die Systemseite öffnet (`ExactRestAlarmHint`, `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`); nach der Rückkehr stellt die App den Alarm der laufenden Pause exakt neu. `USE_EXACT_ALARM` und ein Foreground-Service kommen nicht in Frage: Play erlaubt sie nur Wecker- und Kalender-Apps.
- **Kein Foreground-Service.** Die Zeit läuft im Chronometer der Benachrichtigung; der Prozess muss dafür nicht leben.
- **Knöpfe ohne laufende App:** Lebt das `ActiveWorkoutViewModel`, ändert es die Pause wie die Knöpfe in der App. Sonst ändert der Receiver die gespeicherten Pausen-Timer in DataStore und die Anzeige direkt (`RestTimerLockScreen.onCommand`).
- **Keine Benachrichtigung ohne Training:** `ThrymApplication` gleicht beim Kaltstart, bei jedem Wechsel des aktiven Trainings und bei jeder Änderung des Schalters ab (`reconcile`), `MainActivity` zusätzlich bei jeder Rückkehr in die App (`onResume`). Der letzte Stand liegt in den SharedPreferences `rest_timer_lock_screen`.
- **Neu anzeigen statt vertrauen:** Beim Abgleich wird eine noch laufende Pause neu gepostet und ihr Alarm neu gestellt (`refresh`). Nach einem Neustart, einem erzwungenen Beenden oder dem Wegwischen aus den letzten Apps (bei manchen Herstellern) fehlen Benachrichtigung und Alarm sonst, obwohl der gespeicherte Stand sie als sichtbar führt. Eine Pause, die inzwischen vorbei ist, gibt dabei einmal ihr Signal. Alarm und Knöpfe lesen den Schalter selbst, statt dem gespeicherten Stand zu trauen.
- **Berechtigung:** Ab Android 13 fragt die App beim ersten Pausen-Timer einmal nach der Benachrichtigungsberechtigung, nicht beim Start (`RequestRestTimerNotificationPermission`). Nach der Antwort erscheint die laufende Pause sofort.
- **Android 16 Live Updates:** Die Benachrichtigung fordert die Hervorhebung an (`setRequestPromotedOngoing`, Berechtigung `POST_PROMOTED_NOTIFICATIONS`); sie erfüllt die Bedingungen (laufend, mit Titel, Standardstil, ohne eigene Ansicht, nicht eingefärbt). Laut Android-Doku hängt das nicht vom targetSdk ab; die App bleibt bei targetSdk 35. Auf Android 16 zeigt das System dann den Countdown als Chip in der Statusleiste.

## iOS

- **Live Activity:** Widget-Extension `ThrymWidgets` (Bundle-ID `com.thrym.ios.widgets`, in die App eingebettet), `NSSupportsLiveActivities` in der `Info.plist` der App. `RestTimerActivityAttributes` (`iosApp/ThrymShared/`) wird in beide Targets kompiliert; die App übergibt fertig übersetzte Texte, die Extension hat keinen eigenen Katalog.
- **Darstellung** (`iosApp/ThrymWidgets/RestTimerLiveActivity.swift`): Sperrbildschirm mit Übung, nächstem Satz, Countdown (`Text(timerInterval:countsDown:)`) und Fortschritt (`ProgressView(timerInterval:)`); Dynamic Island kompakt, minimal und erweitert. Eine hochzählende Pause zeigt die laufende Zeit ohne Fortschritt. `staleDate` ist das Ende der Pause, damit „Pause vorbei“ auch erscheint, wenn die App schläft.
- **Steuerung** (`iosApp/ThrymIOS/Workout/IOSRestTimerLockScreen.swift`): `IOSWorkoutScreen` meldet jede Änderung der Pausen-Timer, der Übungszeilen und der Einstellung (`sync`), `RootView` gleicht beim Start und bei jedem Wechsel des aktiven Trainings ab (`reconcile`). Eine Live Activity, die einen Neustart der App überlebt hat, wird übernommen statt verdoppelt. Hat der Nutzer sie weggewischt oder das System sie beendet, gilt sie nicht mehr als gezeigt: Dieselbe Pause kommt nicht zurück, die nächste startet eine neue. Am Ende einer Pause bleibt „Pause vorbei“ über `dismissalPolicy: .after(Ende + 15 s)` kurz stehen. ActivityKit und die Mitteilungszentrale liegen hinter Protokollen (`RestTimerActivityControlling`, `RestTimerEndNotifying`); Tests in `RestTimerLockScreenTests`.
- **Endsignal:** eine lokale Mitteilung (`UNUserNotificationCenter`) zum Ende jedes laufenden Countdowns, mit Ton; im Supersatz also eine je Pause, Kennung `thrym.restTimer.end.<Training>.<Schlüssel>`. Bei jeder Änderung gleicht die App gegen die tatsächlich ausstehenden Mitteilungen ab (`pendingNotificationRequests`), nicht nur gegen ihren Speicher; so verschwindet nach einem Neustart auch die Mitteilung einer übersprungenen Pause oder eines beendeten Trainings. Beim Kaltstart (`reconcile` in `RootView`) bleiben die Mitteilungen des laufenden Trainings stehen, solange der Schalter an ist: Ohne übernommene Live Activity kennt die App dessen Pausen erst, wenn der Trainings-Tab sie abgleicht, und die Pause soll trotzdem am Ende klingen. Mitteilungen anderer Trainings fallen weg. Solange der Trainingsbildschirm oder sein Vollbild-Pausenbildschirm zu sehen ist, unterdrückt `RestTimerNotificationDelegate` sie, weil die App selbst Rückmeldung gibt; auf anderen Tabs erscheint sie als Banner. Die Erlaubnis fragt die App beim ersten Pausen-Timer, nicht beim Start. Sind Live Activities in den Systemeinstellungen aus (`areActivitiesEnabled`), kommt das Signal trotzdem.
- **Grenzen:** iOS-Live-Activities haben hier keine Knöpfe; −15 s, +30 s und Überspringen gibt es nur in der App. Läuft die App nicht, kann sie die Activity nach dem Ende nicht selbst schließen: Sie zeigt dann „Pause vorbei“ (über `staleDate`), bis die App wieder geöffnet oder der nächste Satz geloggt wird.

## Versionen

Die Extension hat eine eigene `Info.plist` (`iosApp/ThrymWidgets/Info.plist`) mit `CFBundleShortVersionString` und `CFBundleVersion`. Sie müssen gleich denen der App sein; `RestTimerLockScreenTests.testEmbeddedWidgetExtensionHasTheAppVersion` prüft das.

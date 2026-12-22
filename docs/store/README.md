# Store-Auftritte

Hier steht, woraus die Einträge von Thrym im App Store, bei Google Play und bei F-Droid bestehen, wo die Dateien liegen und was Martin in den Konsolen von Hand erledigen muss. Die Schritte zum ersten öffentlichen Release stehen in [`release/erstes-release.md`](../release/erstes-release.md), Signierung und Release-Kette in [`release-envelope.md`](../release-envelope.md), TestFlight in [`iosApp/TESTFLIGHT.md`](../../iosApp/TESTFLIGHT.md).

## Kernaussagen

Store-Texte, Bilder und Website tragen dieselben fünf Aussagen, in dieser Reihenfolge der Wichtigkeit. Ausnahme: Auf Bildern und im App-Store-Untertitel steht nichts zum Preis, also auch kein „kostenlos“. Apples App-Review-Richtlinie 2.3.7 nennt Name, Untertitel und Screenshots ausdrücklich unter den Metadaten, die keine Preise enthalten sollen.

1. **Für immer kostenlos.** Kein Abo, keine In-App-Käufe.
2. **Open Source** unter der Apache License 2.0.
3. **Deine Daten gehören dir.** Thrym speichert auf dem Gerät, kein Konto, kein Server. Backups gehen nur dorthin, wo du sie haben willst.
4. **Kein Tracking.**
5. **Keine Werbung.**

Danach kommen die Funktionen: schnelles Loggen, Pläne und Meta-Pläne, Progressions-Coach, Statistik, Pausentimer auf dem Sperrbildschirm, Import aus anderen Apps, automatische Sicherung in einen eigenen Ordner. Wo die Sicherung vorkommt, steht auch die Grenze: Ohne Backup außerhalb des Handys sind die Trainings weg, wenn es verloren geht. Spielelemente (Level, XP, Heldenreise) sind ab Werk aus und werden nicht beworben, ebenso der Begleiter. Ton: sachlich, per Du, keine Ausrufezeichen, keine Superlative („die beste App …“).

## Dateien

| Was | Wo | Für |
|---|---|---|
| Android-Texte | `fastlane/metadata/android/<locale>/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/`) | F-Droid und Google Play (fastlane `supply`) |
| Android-Bilder | `fastlane/metadata/android/<locale>/images/` (`icon.png` nur `en-US`, `featureGraphic.jpg`, `phoneScreenshots/`) | F-Droid und Google Play |
| iOS-Texte | `fastlane/metadata/ios/<locale>/` (`name.txt`, `subtitle.txt`, `promotional_text.txt`, `description.txt`, `keywords.txt`, `release_notes.txt`, URLs) | App Store Connect (fastlane `deliver` oder von Hand) |
| iOS-Screenshots | `fastlane/screenshots/<locale>/` | App Store Connect |
| iOS-Kopfzeile und Suchergebnis | `fastlane/store-assets/ios/<locale>/` | App Store Connect, von Hand |
| Bilder für README und Website | `docs/bilder/<sprache>/` (Motive 1 bis 4, je Android und iPhone, WebP) | `README.md`, `README.de.md`, Startseite der Website |
| Screenshot-Werkzeuge | `tools/store-screenshots/` (`captions.json`, `render.mjs`, `header.mjs`, `web.mjs`, `android/`, `raw/`) | erzeugt die Bilder oben |
| Website | `site/` (`i18n/<lang>.json`, `config.json`, `build.py`), Workflow `.github/workflows/pages.yml` | Datenschutzerklärung, Support-URL, Marketing-URL |

Sprachordner: Android `en-US`, `de-DE`, `fr-FR`, `es-ES`, `pt-BR`, `ru-RU`, `zh-CN`, `ja-JP`; iOS `en-US`, `de-DE`, `fr-FR`, `es-ES`, `pt-BR`, `ru`, `zh-Hans`, `ja`; Website und Bildtexte `en`, `de`, `fr`, `es`, `pt`, `ru`, `zh`, `ja`.

### Regeln für die Texte

- Jede Änderung kommt in **allen acht Sprachen**. Englisch und Deutsch werden sorgfältig formuliert, die übrigen folgen dem Glossar in [`uebersetzungen.md`](../uebersetzungen.md) und nutzen für Menüpunkte die Bezeichnungen der App.
- Plattformunterschiede: Nur die Android-Texte sagen „fordert nicht einmal Internetzugriff an“ (iOS kennt keine solche Berechtigung, dort „funktioniert ohne Internetverbindung“). Der Pausentimer heißt auf Android „auf dem Sperrbildschirm, mit −15 s, +30 s und Überspringen“, auf iOS „auf dem Sperrbildschirm und in der Dynamic Island“. Sonst sind die Beschreibungen gleich; Android setzt Zwischentitel in `<b>`, iOS als einfache Zeile.
- Längen (Zeichen): Name/Titel 30, Untertitel 30, Play-Kurzbeschreibung 80, Werbetext 170, Keywords 100 (durch Kommas, ohne Leerzeichen, ohne Wörter aus Name und Untertitel), Beschreibung 4000, Play-Änderungstext 500.
- Keine Funktion nennen, die es nicht auf beiden Plattformen gibt, und keine, die standardmäßig aus und nicht für alle gedacht ist.
- `changelogs/default.txt` ist der Änderungstext für Google Play. F-Droid liest `changelogs/<versionCode>.txt`; vor einem Release den Text als `<versionCode>.txt` anlegen (siehe [`release-envelope.md`](../release-envelope.md)). Für das erste öffentliche Release liegt `16.txt` bereit. `default.txt`, `16.txt` und `release_notes.txt` (iOS) haben je Sprache denselben Text.

## Website (Datenschutz, Support)

`python3 site/build.py` (Python 3.9 oder neuer, also auch das `python3` von macOS) baut 24 Seiten nach `site/_build/` (git-ignoriert): je Sprache Startseite, Datenschutzerklärung und Hilfe. Englisch liegt an der Wurzel, die anderen Sprachen unter `/<lang>/`. Der Workflow „Website“ baut bei jedem PR, der `site/`, `docs/bilder/` oder `tools/store-screenshots/captions.json` ändert, und veröffentlicht nach dem Merge auf `main`.

Einmalig von Hand: **Settings → Pages → Build and deployment → Source: „GitHub Actions“**. Danach gelten diese Adressen (sie stehen schon in `fastlane/metadata/ios/*/…_url.txt`):

- Startseite (Marketing-URL): `https://meltingmadness.github.io/Thrym/` bzw. `…/Thrym/de/`
- Datenschutz: `https://meltingmadness.github.io/Thrym/privacy/` bzw. `…/Thrym/de/privacy/`
- Support: `https://meltingmadness.github.io/Thrym/support/` bzw. `…/Thrym/de/support/`

In `site/config.json` stehen der Betreiber (`operator`, „Martin Zimmermann (m4zworks)“), die öffentliche Kontaktadresse (`email`, derzeit `support@m4zworks.de`; leer = nur GitHub-Issues), der Link zum Impressum (`imprint_url`, das Impressum von m4zworks), die Aufsichtsbehörde für das Beschwerderecht (`supervisory_authority`, LDI NRW) und die Store-Links (leer = nicht angezeigt; nach dem Start eintragen). Anschrift und Telefonnummer stehen bewusst nicht im Repository, sondern nur im Impressum. Die Datenschutzerklärung nennt den Betreiber als Verantwortlichen und verlinkt Impressum und Aufsichtsbehörde; jede Seite hat im Fuß einen Link zum Impressum. Platzhalter in den Texten (`{operator}`, `{email}`, `{imprint}`, `{authority}`) setzt `build.py` ein; ein unbekannter Platzhalter oder ein Schlüssel, der in einer Sprache fehlt, bricht den Build ab.

Die Datenschutzerklärung beschreibt, was die App **tatsächlich** tut. Bekommt Thrym je eine Netzwerkfunktion, ein Konto, Analyse oder ein SDK eines Dritten, müssen vor dem Merge die Website (alle Sprachen), die Datenschutzangaben in App Store Connect und das Datensicherheitsformular von Google Play angepasst werden. Dasselbe gilt, wenn sich ändert, was in einem Problem- oder Absturzbericht steht (`ReportText` in `:shared`) oder wie er verschickt wird.

### Datenschutzangaben und Berichte per Mail

Geprüft am 22.12.2026 am Text von Apple und Google. Es geht um die Frage, ob „keine Daten erfasst“ stimmt, obwohl Nutzer einen Problem- oder Absturzbericht an `support@m4zworks.de` schicken können. Der Bericht öffnet sich in der Mail-App; Thrym überträgt nichts, und ohne Absenden in der Mail-App geht nichts hinaus.

- **Apple** versteht unter „erfassen“, dass Daten vom Gerät übertragen werden und der Entwickler oder ein Partner länger darauf zugreifen kann, als die Anfrage es erfordert. Die App selbst überträgt nichts. Den Weg über die Mail-App spricht Apple nicht ausdrücklich an. Zählt man ihn mit, muss eine Datenart nur dann nicht angegeben werden, wenn alle Bedingungen erfüllt sind: kein Tracking und keine Werbung, selten und freiwillig, nicht Teil der Hauptfunktion, von der Person selbst in der Oberfläche der App eingegeben, klar erkennbar, jedes Mal neu entschieden und mit gut sichtbarem Namen oder Kontonamen im Formular. Freiwilliges Feedback und Support-Anfragen nennt Apple als Beispiele. Offen bleibt der letzte Punkt: Den Absender zeigt erst die Mail-App, nicht das Formular in Thrym. Auch hat die Person die technischen Angaben nicht selbst eingegeben. [Apple: App-Datenschutz](https://developer.apple.com/app-store/app-privacy-details/)
- **Google** versteht unter „erfassen“, dass Daten **aus der App** vom Gerät übertragen werden. Das tut Thrym nicht. Als „teilen“ zählt auch die Weitergabe an eine andere App auf dem Gerät, also an die Mail-App oder eine Cloud-App hinter dem Sicherungsordner. Davon ausgenommen ist eine Weitergabe, die jemand selbst auslöst und erwartet. Beides trifft hier zu: Die Person tippt auf „Senden“ bzw. wählt den Ordner. Die Mail-App nennt Google nicht eigens. [Google: Datensicherheit](https://support.google.com/googleplay/android-developer/answer/10787469)

**Empfehlung:** bei beiden „Nein“. Das ist eine Auslegung, keine Zusage von Apple oder Google. Wer bei Apple jede Unschärfe vermeiden will, gibt „Absturzdaten“, „Kundensupport“ und „E-Mail-Adresse“ mit dem Zweck „App-Funktionalität“ an; im Store steht dann nicht mehr „Keine Daten erfasst“. Die Entscheidung liegt bei Martin.

## Screenshots

Sechs Motive je Plattform. 1 bis 5 sind echte Bildschirme im Rahmen, 6 ist eine Texttafel ohne Screenshot.

| Nr. | Überschrift (EN) | Bildschirm | Zustand |
|---|---|---|---|
| 1 | Log sets in seconds | Laufendes Training, Satzeingabe offen | Plan „Push“, Bankdrücken 3 von 4 Sätzen geloggt (iPhone: 2 von 4), Werte vorbelegt, kein Pausen-Dock |
| 2 | Your next workout, ready | Startseite | Meta-Plan „Push Pull Legs“, Hauptkarte mit „Pull“ und drei Übungen, Wochenleiste mit 2 von 3 |
| 3 | A coach that explains | „Progression prüfen“ | Eine Karte „100 kg → 102,5 kg“ mit Begründung, darunter weitere |
| 4 | See your strength grow | Übungsstatistik | Kniebeuge mit Verlaufskurve über einige Monate, Rekord-Kacheln |
| 5 | Rest timer, always in view | Sperrbildschirm | iOS: Live Activity mit Countdown; Android: Benachrichtigung mit Countdown und nächstem Satz |
| 6 | Open source. Private. Yours. | – | Texttafel mit Icon und fünf Punkten, ohne Preisangabe |

So aufnehmen:

- Darstellung **Liquid Glass**, Farbschema **Amber**, **dunkel**. Spielelemente aus.
- App-Sprache: Aufnahmen gehören in allen acht Sprachen nach `raw/ios/<sprache>/` und `raw/android/<sprache>/`. Jede Sprache ohne eigene Aufnahme nimmt die englische.
- Glaubwürdige Daten: ein paar Monate Verlauf, runde, realistische Gewichte, keine Testnamen wie „asdf“.
- Saubere Statusleiste: iOS-Simulator `xcrun simctl status_bar booted override --time 9:41 --batteryState charged --batteryLevel 100 --cellularBars 4 --wifiBars 3`; Android macht das Skript unten im Demo-Modus.
- iOS: iPhone 17 Pro Max (Simulator oder Gerät), ergibt 1320 × 2868. Android: Emulator mit 1080 × 2400, siehe unten.
- Rohbilder als PNG nach `tools/store-screenshots/raw/ios/en/1.png` … `5.png` und `raw/android/en/1.png` … `5.png`.
- Rohbilder, `fastlane/screenshots/` und `fastlane/store-assets/` sind git-ignoriert, weil sie zusammen über 150 MB groß sind. Sie liegen nur lokal und werden von Hand in App Store Connect geladen. Die fertigen Android-Bilder unter `phoneScreenshots/` sind eingecheckt (zusammen rund 9,5 MB), weil F-Droid sie aus dem Repository holt.

### Android-Rohbilder

`tools/store-screenshots/android/capture.py` nimmt die Motive 1 bis 5 in allen acht Sprachen in einem Lauf auf (etwa 35 Minuten):

```sh
./gradlew :app:assembleDebug
python3 tools/store-screenshots/android/capture.py                      # alles
python3 tools/store-screenshots/android/capture.py --lang de --shots 2  # ein Bild
```

Nötig sind ein laufender **Wegwerf-Emulator** mit Android 15 (API 35), 1080 × 2400 und 420 dpi, auf dem Thrym nicht installiert ist, dazu `ANDROID_HOME`, JDK 17 und Python 3.9 oder neuer. Auf einem echten Gerät bricht das Skript ab. Es bedient die App wie `.github/scripts/release-start-test.py`, stellt am Emulator Uhr, Systemsprache, dunkles Design und Flugmodus um, blendet fremde Benachrichtigungen aus und deinstalliert Thrym am Ende wieder. Scheitert ein Schritt, liegen Bildschirm und Log im Temp-Ordner unter `thrym-store-screenshots/`.

- **Daten:** `demo-backup.py` im selben Ordner erzeugt ein erfundenes Backup mit 17 Wochen Push/Pull/Beine; das Skript importiert es über die Einstellungen der App. Gleiche Angaben ergeben immer dieselbe Datei. Die Plannamen je Sprache stehen dort in `NAMES` und entsprechen den Planvorlagen der App.
- **Datum:** Die Uhr des Emulators steht fest auf Samstag, 12. Dezember 2026, 9:41 Uhr (`NOW` in `capture.py`), wie auf den iOS-Bildern.
- **Systemsprache:** Der Sperrbildschirm zeigt Datum und Uhr in der Sprache des Systems. Deshalb stellt `SystemLocale.java` die ganze Systemsprache um, nicht nur die der App (`cmd locale set-app-locales`).
- **Motiv 1:** RPE ist aus und die Pause läuft mit fester Dauer. Die Liste steht so, dass die geloggten Sätze und der Knopf im gerahmten Bild zu sehen sind.
- **Motiv 5:** Android 15 zeigt die Benachrichtigung auf dem Sperrbildschirm immer eingeklappt. −15 s, +30 s und Überspringen erscheinen erst nach dem Aufklappen, das in die Benachrichtigungsleiste führt. Wo die eine Zeile zu lang ist (Deutsch, Spanisch, Französisch), stellt das Skript für dieses Bild die Systemschrift kleiner (`LOCK_SCREEN_TYPE`). Der Flugmodus verhindert, dass der Name eines Mobilfunkanbieters im Bild steht.

### iOS-Rohbilder

Für iOS gibt es kein Skript im Repository. Die Daten kommen aus demselben `demo-backup.py`: Die App speichert ihre Trainings im selben Format, die Datei lässt sich im Simulator also bei beendeter App als `Library/Application Support/Thrym/training-state.json` in den Datenordner der App legen (`xcrun simctl get_app_container <udid> com.thrym.ios data`). Sprache und Region gehen als Startargumente mit (`-AppleLanguages "(de)" -AppleLocale de_DE`), RPE/RIR ist aus. Der Simulator nutzt die Uhr des Macs; `--now` muss dazu passen. Motiv 1 zeigt auf dem iPhone 2 von 4 Sätzen, damit der Knopf zum Loggen ohne Scrollen über der Tab-Leiste steht.

### Bilder rahmen

Aus dem Repository-Wurzelordner `node tools/store-screenshots/render.mjs` (braucht Playwright mit Chromium). Ergebnis: App Store 1206 × 2622 (6,3 Zoll, Pflichtgröße) und 1320 × 2868 (6,9 Zoll, optional, damit große iPhones keine hochskalierten Bilder zeigen), Google Play/F-Droid 1080 × 2160 (2 : 1) und je Sprache eine Feature-Grafik 1024 × 500. Alle Bilder sind JPEG ohne Transparenz. Mit `--preview` entstehen Platzhalterbilder unter `tools/store-screenshots/preview/` (git-ignoriert), um Texte und Umbrüche zu prüfen. Chinesisch und Japanisch brauchen eine CJK-Schrift auf dem Rechner (macOS hat sie, Linux z. B. Noto Sans CJK); ein `\n` in `captions.json` erzwingt einen Zeilenumbruch, ein `\u00a0` hält zwei Wörter zusammen.

Stil: dunkler Grund `#0C0806` mit Amber-Glut oben und schwachem Türkis und Violett wie der Liquid-Glass-Hintergrund der App, Überschrift in Geist ExtraBold, Gerät als schlichter dunkler Rahmen ohne Hersteller-Hardware. Das iPhone ist ganz zu sehen; im kürzeren Android-Format läuft das Gerät unten aus dem Bild. Die CJK-Schrift hängt an der Sprache (Japanisch Hiragino Sans, Chinesisch PingFang SC), damit eine Überschrift nicht zwei Schriften mischt. Keine Emojis, keine Badges wie „Nr. 1“.

### Bilder für README und Website

`node tools/store-screenshots/web.mjs` verkleinert die Rohbilder der Motive 1 bis 4 auf 840 Pixel Höhe, rundet die Ecken ab und schreibt sie als WebP nach `docs/bilder/<sprache>/` (`training`, `start`, `coach`, `statistik`, je `-android` und `-iphone`). Die 64 Dateien sind eingecheckt und bleiben zusammen unter 1,5 MB. `site/build.py` übernimmt sie auf die Startseite jeder Sprache; Überschrift und Zeile darunter kommen aus `captions.json`, die Alternativtexte aus `home.screens` in `site/i18n/<sprache>.json`. Die READMEs zeigen die englischen bzw. deutschen Bilder mit denselben Alternativtexten. Ändert sich das Aussehen eines gezeigten Bildschirms, Rohbilder neu aufnehmen und das Skript noch einmal laufen lassen.

### Kopfzeile und Suchergebnis (App Store, ab iOS 27)

`node tools/store-screenshots/header.mjs` erzeugt je Sprache zwei PNGs ohne Transparenz nach `fastlane/store-assets/ios/<locale>/`, aus den iOS-Rohbildern und den vorhandenen Überschriften:

| Datei | Platz in App Store Connect | Sicherer Bereich laut Apple | Motiv |
|---|---|---|---|
| `header_3840x1646.png` | nur Kopfzeile (21 : 9) | 1646 × 661 ab (1097, 493) | Überschrift 4, Übungsstatistik |
| `universal_5244x2950.png` | Kopfzeile und Suchergebnisse (16 : 9) | 1402 × 962 ab (1921, 660) | Überschrift 1 links, Satzeingabe rechts |

Im sicheren Bereich liegen die Überschrift und der Teil des Hauptgeräts, um den es geht (Kurve bzw. geloggte Sätze mit Gewicht und Wiederholungen), alles andere darf beschnitten werden. `art` in `captions.json` ersetzt dort die Überschrift, wenn sie eigene Umbrüche braucht. `--guides` zeichnet den sicheren Bereich ein und schreibt nach `tools/store-screenshots/preview/header/` (git-ignoriert). Vor dem Einreichen die Vorschau in App Store Connect ansehen. Ein eigenes Suchergebnis-Bild wäre 3 : 2 (1920 × 1280 bis 3840 × 2560) und ist mit der Universaldatei nicht nötig. Apple rät in diesen Bildern von Preisen, Rabatten, Web-Adressen, unbelegten Auszeichnungen und fremden Logos ab; kurzer Text ist erlaubt und soll in allen Sprachen der App vorliegen.

Quellen: [Maße](https://developer.apple.com/help/app-store-connect/reference/app-information/creative-assets-specifications/), [Gestaltung](https://developer.apple.com/app-store/asset-best-practices/). Für ein App-Vorschauvideo (6,9 Zoll: 886 × 1920, 15 bis 30 s, höchstens 30 fps, H.264, Stereo-Tonspur, nur Aufnahmen aus der App) gelten [diese Vorgaben](https://developer.apple.com/help/app-store-connect/reference/app-information/app-preview-specifications/); es liegt nicht im Repository.

## Checkliste App Store Connect

Der App-Eintrag „Thrym“ (`com.thrym.ios`, Primärsprache Deutsch) existiert seit TestFlight.

1. **App-Informationen:** Name und Untertitel je Sprache aus `fastlane/metadata/ios/<locale>/`. Für jede der acht Sprachen eine Lokalisierung anlegen. Kategorie: primär „Gesundheit und Fitness“, sekundär „Sport“. Inhaltsrechte: keine Inhalte Dritter.
2. **Altersfreigabe:** „Gesundheits- oder Wellness-Themen“ → **Ja**, denn Apple zählt dazu ausdrücklich Übungsempfehlungen, und der Progressions-Coach gibt welche. Sonst überall „Nein“ bzw. „Nie“ → 9+. Unter „App-Prüfungsrichtlinien“ zusätzlich: kein reguliertes Medizinprodukt.
3. **App-Datenschutz:** Datenschutz-URL eintragen, dann „Erfasst ihr Daten von dieser App?“ → **Nein, wir erfassen keine Daten** (Begründung unter [Datenschutzangaben und Berichte per Mail](#datenschutzangaben-und-berichte-per-mail)). Apples eigene Absturzberichte und Analysen, denen Nutzer in iOS zustimmen, zählen nicht dazu.
4. **Preise und Verfügbarkeit:** kostenlos. Länder: alle außer China (Festland). Dort verlangt Apple eine ICP-Registrierung; die chinesischen Texte gelten trotzdem in Singapur, Malaysia, Taiwan u. a.
5. **EU-Händlerstatus (DSA):** unter Business angeben, ob du als Händler auftrittst. Als Händler zeigt der App Store in der EU Adresse, Telefon und E-Mail öffentlich an; als Nicht-Händler nicht. Für eine kostenlose Hobby-App ohne Einnahmen ist „kein Händler“ naheliegend. Apple nennt aber auch den Zusammenhang mit einem Gewerbe oder Beruf als Merkmal ([Apple: Händlerstatus](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements/)). Die Entscheidung liegt bei dir.
6. **Version 1.5.0 vorbereiten:** Screenshots (6,3 Zoll ist Pflicht, 6,9 Zoll optional; beide Größen über „Alle Größen in Medienverwaltung anzeigen“), App-Vorschauvideo (Deutsch eigenes, alle anderen Sprachen das englische, sonst erben sie das deutsche), Kopfzeile und Suchergebnis (optional, siehe oben), Werbetext, Beschreibung, Keywords, Support-URL, Marketing-URL aus den Dateien; Copyright „2026 Martin …“. „Neue Funktionen“ gibt es erst ab der zweiten Version.
7. **App-Review-Informationen:** keine Anmeldung nötig; Kontakt (Name, Telefon, E-Mail) ist nur für Apple sichtbar. Notiz an die Prüfer, Vorschlag: „Thrym works fully offline and needs no account. To see a workout, open the Workout tab, start a free workout and add an exercise.“
8. **Build** aus TestFlight auswählen, Exportkonformität ist schon beantwortet (`ITSAppUsesNonExemptEncryption` = `false`). Veröffentlichung: manuell nach Freigabe, phasenweise Veröffentlichung optional.

Mit fastlane statt von Hand (Texte und Bilder, ohne Binary):
`fastlane deliver --metadata_path fastlane/metadata/ios --screenshots_path fastlane/screenshots --skip_binary_upload --app_identifier com.thrym.ios`
Den Pfad immer angeben: Der Standardpfad `fastlane/metadata` enthält auch den Android-Ordner.

## Checkliste Google Play

Nur nötig, wenn Thrym auch bei Google Play erscheint.

1. **Konto:** Play-Console-Konto (einmalig 25 US-$), Identitätsprüfung. Neue private Konten müssen vor der Produktion einen **geschlossenen Test mit mindestens 12 Testern über 14 Tage am Stück** fahren. Die Android-Beta-Tester dafür als Testgruppe einladen.
2. **App anlegen:** Name „Thrym: Gym Workout Log“, Standardsprache Englisch (USA), App, kostenlos.
3. **Signierung:** Play App Signing mit eigenem Upload-Schlüssel. Google signiert dann mit einem eigenen Schlüssel; Play-Installationen und APKs von F-Droid oder GitHub lassen sich nicht gegenseitig aktualisieren (siehe [`release-envelope.md`](../release-envelope.md)).
4. **Store-Eintrag:** Texte und Bilder aus `fastlane/metadata/android/` (je Sprache eine Übersetzung anlegen). Kategorie „Gesundheit & Fitness“. Kontakt: E-Mail `support@m4zworks.de` (Pflicht, öffentlich), Website, Datenschutz-URL.
5. **App-Inhalte:** Datenschutzerklärung (URL); Werbung: nein; App-Zugriff: alles ohne Anmeldung; Einstufung (IARC-Fragebogen): Kategorie „Alle anderen App-Typen“, überall „Nein“; Zielgruppe: ab 18 (keine Kinder, sonst gilt die Familienrichtlinie); Gesundheits-Apps-Erklärung: Fitness-Tracking, keine medizinischen Funktionen, kein Health Connect; Behörden-, Finanz-, Nachrichten-Funktionen: nein.
6. **Datensicherheit:** „Erfasst oder teilt deine App erforderliche Nutzerdatentypen?“ → **Nein** (Begründung unter [Datenschutzangaben und Berichte per Mail](#datenschutzangaben-und-berichte-per-mail)). Kontolöschung: entfällt, es gibt keine Konten.
7. **Geschlossener Test** mit dem AAB aus dem signierten Build, nach 14 Tagen Zugang zur Produktion beantragen.

Mit fastlane: `fastlane supply --metadata_path fastlane/metadata/android --package_name com.thrym.app --skip_upload_apk --skip_upload_aab` lädt Texte und Bilder hoch.

## Checkliste F-Droid

1. **Signierung entscheiden** (F-Droid-Schlüssel oder reproduzierbarer Build mit eigener Signatur), siehe [`release-envelope.md`](../release-envelope.md).
2. **Release-Tag** `v<versionName>` und `changelogs/<versionCode>.txt` in allen Sprachen.
3. **Merge Request an `fdroiddata`** mit `metadata/com.thrym.app.yml`: Kategorie „Sports & Health“, Lizenz `Apache-2.0`, `SourceCode`, `IssueTracker`, `Changelog` auf GitHub, `AutoUpdateMode: Version`, `UpdateCheckMode: Tags`, Build-Eintrag mit `subdir: app` und `gradle: [yes]`. Texte, Icon, Feature-Grafik und Screenshots holt F-Droid selbst aus `fastlane/metadata/android/`.
4. Klären, ob F-Droid das nicht frei lizenzierte Logo als Anti-Feature `NonFreeAssets` markiert, und ob der Linux-Build ohne Kotlin/Native-Downloads auskommt (beides in [`release-envelope.md`](../release-envelope.md)).
5. Google führt 2026/2027 schrittweise eine Pflicht-Registrierung für Android-Entwickler ein, auch für Apps außerhalb von Play, also auch für die APK auf GitHub ([Zeitplan](https://developer.android.com/developer-verification)). Vor dem Start den aktuellen Stand prüfen.

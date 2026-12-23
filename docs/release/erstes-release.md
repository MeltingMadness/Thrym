# Erstes öffentliches Release: Schritte

Kurze Liste für Martin. Einzelheiten stehen in [`release-envelope.md`](../release-envelope.md) (Signierung, Release-Kette), [`store/README.md`](../store/README.md) (Store-Konsolen) und [`TESTFLIGHT.md`](../../iosApp/TESTFLIGHT.md) (iOS-Build). Der Text für GitHub liegt in [`github-release-notizen.md`](github-release-notizen.md).

## Vorher entscheiden (nur Martin)

- [ ] **Versionsnummer.** Im Code stehen 1.5.0, `versionCode` 15 (Android) und Build 12 (iOS). Vorbereitet sind Änderungstexte für `versionCode` 16. Zu entscheiden ist nur der sichtbare Name: bei 1.5.0 bleiben oder für das erste Release eine neue Nummer nehmen. Android und iOS sollten dieselbe tragen.
- [ ] **EU-Händlerstatus** in App Store Connect unter Business → Agreements → Compliance. Apple verlangt eine eigene Einschätzung und kann sie nicht abnehmen. Als Händler stehen Adresse, Telefon und E-Mail in der EU öffentlich im App Store. Dagegen spricht, dass Thrym kostenlos ist und nichts einnimmt. Dafür kann sprechen, dass der Betreiber als m4zworks auftritt, denn Apple nennt auch den Zusammenhang mit einem Gewerbe oder Beruf als Merkmal. [Apple: Händlerstatus](https://developer.apple.com/help/app-store-connect/manage-compliance-information/manage-european-union-digital-services-act-trader-requirements/)
- [ ] **App-Datenschutz**: „Keine Daten erfasst“ oder den freiwilligen Bericht angeben. Begründung und Empfehlung stehen in [`store/README.md`](../store/README.md#datenschutzangaben-und-berichte-per-mail).
- [ ] **Datenschutzerklärung freigeben.** Neu ist der Abschnitt zu Problem- und Absturzberichten. Rechtsgrundlage und Aufbewahrungsdauer für eingegangene E-Mails stehen dort noch nicht.
- [ ] **Schalter „Private vulnerability reporting“** auf GitHub (Settings → Code security). Am 22.12.2026 war er **aus**. `SECURITY.md` und die Hilfe-Seite verweisen auf den Knopf „Report a vulnerability“, der ohne den Schalter fehlt. Prüfen: `gh api repos/MeltingMadness/Thrym/private-vulnerability-reporting`
- [ ] **Entwickler-Registrierung bei Google** für die APK von GitHub. Google führt die Prüfung von Entwicklern 2027 weltweit für alle Apps auf zertifizierten Geräten ein. [Google: Zeitplan](https://developer.android.com/developer-verification)

## Vorbereiten

1. Pull Request mergen, alle CI-Prüfungen auf `main` grün. Die Website mit der neuen Datenschutzerklärung liegt in einem eigenen Pull Request (Zweig `thrym/website-release`); erst dessen Merge veröffentlicht sie.
2. Version setzen: `versionCode` 16 und `versionName` in `app/build.gradle.kts`; `CFBundleShortVersionString` und eine höhere `CFBundleVersion` in beiden `Info.plist` (App und Widgets).
3. In `CHANGELOG.md` „Unveröffentlicht“ in den Abschnitt dieser Version umwandeln.
4. Auf echten Geräten prüfen: Update über eine vorhandene Installation, Neuinstallation, automatische Sicherung in einen Cloud-Ordner, Import auf einem zweiten Handy, Problembericht in der Mail-App.

## Android über GitHub

5. Signierte APK bauen und Signatur prüfen ([`release-envelope.md`](../release-envelope.md#release-kette-android), Schritt 4). SHA-256 notieren.
6. `mapping.txt` dieses Builds aufheben. Ohne sie lassen sich Absturzberichte nicht lesen.
7. Tag `v<versionName>` auf den gebauten Commit setzen und pushen.
8. GitHub Release zum Tag anlegen: Text aus [`github-release-notizen.md`](github-release-notizen.md), Platzhalter ersetzen, APK anhängen, zuerst als Entwurf speichern und ansehen.
9. Veröffentlichen, die APK von dort herunterladen, SHA-256 vergleichen und installieren.

## iPhone über den App Store

10. Archiv bauen, hochladen und in TestFlight prüfen. dSYM-Dateien dieses Builds aufheben.
11. [Checkliste App Store Connect](../store/README.md#checkliste-app-store-connect) abarbeiten: Texte und Bilder je Sprache, Altersfreigabe, App-Datenschutz, Länder, Händlerstatus.
12. Zur Prüfung einreichen, Veröffentlichung auf „manuell“. Nach der Freigabe selbst veröffentlichen.

GitHub Release und App Store müssen nicht am selben Tag kommen. Fehlt der App-Store-Link noch, die iPhone-Zeile aus den Release-Notizen nehmen und später ergänzen.

## Danach

13. Store-Link in `site/config.json` eintragen und den Text unter „Thrym bekommen“ in allen acht Sprachen anpassen (`home.get_text`, dort steht noch „in der Beta“).
14. Status in `README.md` und `README.de.md` ändern (dort steht noch „Beta“ und „keine öffentlichen Downloads“), ebenso „no public release yet“ in `SECURITY.md`.
15. Diesen Ordner löschen oder für das nächste Release anpassen.

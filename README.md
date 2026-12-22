<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/lockup-light.svg">
    <img src="docs/brand/lockup-dark.svg" alt="Thrym" width="300">
  </picture>
</h1>

**English** · [Deutsch](README.de.md)

[![Android CI](https://github.com/MeltingMadness/Thrym/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/MeltingMadness/Thrym/actions/workflows/android-ci.yml)
[![iOS CI](https://github.com/MeltingMadness/Thrym/actions/workflows/ios-ci.yml/badge.svg?branch=main)](https://github.com/MeltingMadness/Thrym/actions/workflows/ios-ci.yml)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

Thrym is a strength training log for Android and iPhone that works completely offline. You plan your training, log sets quickly at the gym, and a progression coach suggests your next targets. You decide whether to accept them. Your data stays on your device: there is no account, no server, no ads and no tracking. The app is available in eight languages. Both apps are native: Android uses Kotlin and Jetpack Compose, iOS uses SwiftUI, and the training logic shared between them lives in a common Kotlin Multiplatform core.

## Screenshots

Both apps with invented training data:

| | Next workout | Logging sets | Progression coach | Progress per exercise |
|---|---|---|---|---|
| **Android** | <img src="docs/bilder/en/start-android.webp" alt="Home screen with the next workout, Pull, its exercises and this week’s goal in Thrym on Android" width="150"> | <img src="docs/bilder/en/training-android.webp" alt="Running workout with logged bench press sets and prefilled weight and reps in Thrym on Android" width="150"> | <img src="docs/bilder/en/coach-android.webp" alt="Suggestions of the progression coach with new target weights and the reason in Thrym on Android" width="150"> | <img src="docs/bilder/en/statistik-android.webp" alt="Squat statistics with a progress chart, records and round marks in Thrym on Android" width="150"> |
| **iPhone** | <img src="docs/bilder/en/start-iphone.webp" alt="Home screen with the next workout, Pull, its exercises and this week’s goal in Thrym on iPhone" width="150"> | <img src="docs/bilder/en/training-iphone.webp" alt="Running workout with logged bench press sets and prefilled weight and reps in Thrym on iPhone" width="150"> | <img src="docs/bilder/en/coach-iphone.webp" alt="Suggestions of the progression coach with new target weights and the reason in Thrym on iPhone" width="150"> | <img src="docs/bilder/en/statistik-iphone.webp" alt="Squat statistics with a progress chart, records and round marks in Thrym on iPhone" width="150"> |

## At a glance

| | |
|---|---|
| **Android** | Android 8.0 or later (API 26), target API 35 |
| **iOS** | iPhone with iOS 17 or later |
| **Languages** | English (default), German, French, Spanish, Portuguese (Brazil), Russian, Simplified Chinese and Japanese. The French, Spanish, Portuguese, Russian, Chinese and Japanese texts are machine-translated and not yet reviewed by native speakers; corrections are welcome. The app follows the device language. On Android 13 or later you can also set the language for Thrym alone in the system settings. |
| **Status** | Beta. Thrym is being tested by a group of beta testers on Android and iOS (iOS through TestFlight). There are no public downloads yet, so for now you build the app from source. Distribution through GitHub Releases, F-Droid and the App Store is planned. |
| **License** | [Apache License 2.0](LICENSE) for the source code. The name, logo and icon are not covered, see [License](#license). |

## Features

| Area | What the app does |
|---|---|
| **First start** | A short introduction that also asks for the weight unit (kg/lb); skipped automatically if training data already exists |
| **Home** | Start a workout (the suggested plan, another plan, a meta-plan or a free session), an "Open" list with what is waiting for you (progression suggestions to review, a deload hint and deload mode with half the sets or −15 % weight, an offer to ease back in after three weeks off), this week's goal with a streak that a deload week or an earned buffer week keeps alive, a daily readiness check-in, a one-time hint after your third workout that points to the automatic backup, a notice when that backup has failed, and optional game elements (level and chapter on the hero's journey; off by default) |
| **Statistics** | Training trend, 8-week volume trend, weekly volume per muscle group (MEV/MAV), new records, cardio minutes per week, and rolling volume over 30/60/90/365 days or all time with a plan filter and a comparison with the period before |
| **Active workout** | Direct logging with prefilled values (weight, reps), expandable extra fields (RPE/RIR, set type, set intention, plate calculator), set types normal/warm-up/drop/failure, cardio by time, distance or intervals, load distribution for machines with several lever arms (separate top, middle and bottom load, shown as "50 kg (20 · 20 · 10)"), rest timer (also on the lock screen: an Android notification, an iOS Live Activity), supersets, moving exercises and supersets up or down during the session, replacing a plan exercise in place when a machine is taken (with a choice whether the session counts toward the replacement's history), one-tap alternatives below each plan exercise, multi-select when adding exercises, live detection of personal records with the gain over your previous best, a finish button at the end of the list once every planned set is logged, finishing early with open sets, and a summary with the workout number, the weekly goal, jubilees and comebacks, and a records board that also names round marks reached for the first time (such as 100 kg) |
| **Plans** | Training plans with targets and optional individual set targets per exercise, meta-plans (a rotation through several plans, including "skip"), 19 ready-made programs for 2 to 6 days a week that you preview and add as your own editable copy, percentage-based programs such as 5/3/1 that take their weights from your training max (ready-made or built yourself, with several weeks), a progression scheme, alternatives and an optional rest time per plan exercise (it always counts down and overrides the global rest timer); after a workout with a replaced exercise you choose to save it as an alternative, replace the exercise in the plan or keep the plan |
| **Progression coach** | After the workout: suggestions for new targets, which are applied to the plan only after you confirm them |
| **History** | All workouts (paged) with search and filters by time period and plan, a detail view to correct or delete single sets and add a workout note, swipe to delete; with game elements turned on, an Achievements view with your place on the hero's journey, its eight chapters and how you earn XP |
| **Exercises** | Exercise library with search and muscle filter, training figures per exercise (sessions, last trained), custom exercises (created in the library or straight from the exercise picker, prefilled with a search term that found nothing), a per-exercise load distribution switch (also for built-in exercises), archiving, statistics per exercise (records, estimated 1RM, progress chart, round marks reached) |
| **Settings** | Units (kg/lb), first day of the week, appearance (Liquid Glass or Ember style, 7 color schemes, light/dark/system, Dynamic Color), reduced motion, RPE/RIR/off, weekly goal, rest timer, plates and bar weight, workout reminders, an optional automatic backup to a folder you choose, backup export/import with an optional reminder, import from Liftin, Alpha Progression and Boostcamp (workouts, and plans from Alpha Progression), internal safety backups that can be restored one by one, a problem report by email, open-source licenses of the app and its components |

The table describes the Android app, which is the functional reference. The iOS app covers the same areas. Its current state and what has been verified on iOS are tracked in [`docs/ios-feature-parity.md`](docs/ios-feature-parity.md) (German). Some features depend on the platform, for example Dynamic Color, which needs Android 12 or later.

## Privacy

The full privacy policy for the store listings is on the website: [meltingmadness.github.io/Thrym/privacy](https://meltingmadness.github.io/Thrym/privacy/). In short:

- **Data stays on the device.** Workouts and plans are stored locally: on Android in a Room/SQLite database, on iOS in the app's Application Support folder. Settings are kept on the device as well. Thrym has no server and no cloud sync, and it includes no analytics, advertising or crash-reporting SDKs. Data only leaves the app when you export it, choose a folder for the automatic backup or send a report yourself.
- **If you lose your phone, you need a backup somewhere else.** Without one, your workouts are gone, and nobody can restore them. That applies if you have neither chosen a backup folder nor saved an export elsewhere, and also if your folder exists only on the phone. On iOS, your regular device backup also counts, if it is turned on.
- **No internet permission on Android.** The app does not request `android.permission.INTERNET`. The merged manifest does contain `ACCESS_NETWORK_STATE`, which WorkManager (used for reminders) adds. That permission only lets the app check whether a connection exists. It cannot send or receive any data.
- **System backups.** On Android, Thrym's data is excluded from the system's cloud backup. The direct transfer from an old to a new phone is allowed from Android 12 on, but whether it includes Thrym depends on the device, so don't rely on it. On iOS, the app's data is included in your regular device backup (iCloud or computer) if you have one turned on, like any other app's data.
- **Backups are files you control.** A backup is a JSON file with your full training history. It is not encrypted, so keep it somewhere safe. You can export one at any time and choose where it goes in the file picker.
- **Automatic backup to a folder you choose.** It is off until you pick a folder in **Settings → Automatic backup**. Thrym then saves a backup there after every workout, after an import and after restoring an internal copy. It reads each file back to check it before it deletes older ones, and keeps the 10 newest plus the newest of each of the last 12 months that have one. Files it did not write are left alone. Thrym only writes files to the folder and sends nothing. If the folder belongs to a cloud app, that app may upload them.
- **Internal safety backups.** Thrym also keeps a few copies on the device: after every workout, and before an import, a restore or a reset. You can restore any of them in the settings. If the stored data is damaged, Thrym sets the damaged file aside and offers the newest good copy. These copies are gone when you uninstall the app or lose the phone.
- **New phone.** Choose **Export backup** on the old phone and **Import backup** on the new one, or import the newest file from your backup folder. This also works between Android and iOS. The import replaces the data on the new phone. Settings are not part of a backup, and the folder has to be chosen again.
- **Reports only when you send them.** **Report a problem** in the settings combines your own words with the app version, OS version, device model and time. After a crash, Thrym saves a report on the device and asks once, on a later start, whether you want to view it. It contains the same technical data, the type of the error and the places in the code, but no training data. You see the full text first. **Send** opens your mail app with an email to support@m4zworks.de, and nothing is sent until you send that email yourself.

## Name

Thrym was previously called **IronLog**. Backups exported from IronLog (backup format version 1, schema version up to 15) can still be imported in **Settings → Import backup**, on Android and iOS. A backup that is invalid or comes from a newer app version is rejected with a message, and your data is not changed.

## Building from source

**Android:** you need JDK 17 and an Android SDK with platforms 35 and 37.0 and build-tools 36.0.0. Point Gradle to the SDK with `ANDROID_HOME` or a `local.properties` file containing `sdk.dir=...`.

```bash
./gradlew assembleDebug                      # → app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                       # build and install on a connected device
./gradlew test :shared:testAndroidHostTest   # unit tests (`test` alone skips the shared KMP tests)
./gradlew lintDebug                          # lint
```

**iOS:** you need a Mac with Xcode 26, Python 3 and JDK 17. A build phase in the Xcode project runs Gradle to build the shared Kotlin framework.

```bash
python3 iosApp/generate_project.py           # generate iosApp/ThrymIOS.xcodeproj
xcodebuild test -project iosApp/ThrymIOS.xcodeproj -scheme ThrymIOS \
  -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO
```

Simulator builds work without signing. To run Thrym on your own iPhone, set your Apple team and a bundle ID of your own in a local, untracked config file. [`CONTRIBUTING.md`](CONTRIBUTING.md) describes this, along with prerequisites, tests and CI checks, in detail.

**Display name:** the visible app name is defined in one place only: `appDisplayName` in [`branding.properties`](branding.properties). Android reads it at build time. On iOS, run `python3 iosApp/generate_project.py` after changing it.

## Project layout

```
app/                 Android entry point: MainActivity, dependency injection (Koin), navigation, crash reports
core/
  model/             Domain models and repository interfaces
  common/            Logic without UI: formatting, AppLogger, progression engine, deload, plates
  database/          Room entities, DAOs, migrations, exported schemas (core/database/schemas/)
  designsystem/      Theme, design tokens, shared Compose components, string resources, fonts
data/                Repository implementations, settings (DataStore), backup, automatic folder backup, reminders
feature/             Android screens: dashboard, workout, plans, progression, history,
                     exercises, statistics, settings, onboarding
shared/              Kotlin Multiplatform core for Android and iOS: backup format and validator,
                     progression rules, analytics, readiness, plates, the text of problem and crash
                     reports, and the training store used by iOS
iosApp/              Native SwiftUI app (ThrymIOS), its tests (ThrymIOSTests) and the project generator
```

The Android data layer uses Room. The iOS app stores the shared training graph as a JSON file and uses the same rules from `:shared`. [`docs/architektur.md`](docs/architektur.md) has more on this.

## Documentation

The internal design and engineering documents in `docs/` are written in **German**.

| File | Contents |
|---|---|
| [`docs/architektur.md`](docs/architektur.md) | Modules, layers, database schema, backup format, invariants |
| [`docs/design-system.md`](docs/design-system.md) | Current design (Liquid Glass, with Ember as an option): color schemes, typography, components |
| [`docs/brand/README.md`](docs/brand/README.md) | Logo and app icon: source files, where they are used, brand rules |
| [`docs/features/progressions-coach.md`](docs/features/progressions-coach.md) | Rules and flow of the progression coach |
| [`docs/features/meta-plaene.md`](docs/features/meta-plaene.md) | Meta-plan rotation, skipping, weight history |
| [`docs/features/kategorien.md`](docs/features/kategorien.md) | Categories for plans and meta-plans: behavior and rules |
| [`docs/features/programmvorlagen.md`](docs/features/programmvorlagen.md) | Program templates: behavior, catalog, sources, adding one |
| [`docs/features/onboarding.md`](docs/features/onboarding.md) | First-start introduction: steps, when it appears, implementation |
| [`docs/features/wochenziel-und-marken.md`](docs/features/wochenziel-und-marken.md) | Weekly goal and streak, workout facts, round marks |
| [`docs/features/level-und-xp.md`](docs/features/level-und-xp.md) | XP, levels and chapters, the level card and the achievements view |
| [`docs/features/datensicherheit.md`](docs/features/datensicherheit.md) | Internal copies, automatic backup to a folder, recovery of damaged data, new phone, problem and crash reports, limits |
| [`docs/features/fremdimport.md`](docs/features/fremdimport.md) | Importing workouts from Liftin, Alpha Progression and Boostcamp and training plans from Alpha Progression: parsers, exercise matching, preview and merge |
| [`docs/features/rollierendes-volumen.md`](docs/features/rollierendes-volumen.md) | Rolling training volume in statistics: periods, display modes, plan filter, comparison |
| [`docs/features/trainingsmaximum.md`](docs/features/trainingsmaximum.md) | Training max and program weeks: data model, storage, calculation rules and use |
| [`docs/features/cardio.md`](docs/features/cardio.md) | Cardio: entry, units, plan targets, statistics, data model |
| [`docs/features/uebung-ersetzen.md`](docs/features/uebung-ersetzen.md) | Replacing an exercise during a workout and alternatives in the plan: behavior, history rules, data model |
| [`docs/features/lastverteilung.md`](docs/features/lastverteilung.md) | Load distribution for machines with several lever arms: data model, rules, display |
| [`docs/features/pausentimer-sperrbildschirm.md`](docs/features/pausentimer-sperrbildschirm.md) | Rest timer on the lock screen: Android notification, iOS Live Activity, shared rules |
| [`docs/readiness-data-integration.md`](docs/readiness-data-integration.md) | Daily check-in and set intention: data model and integration |
| [`docs/ios-feature-parity.md`](docs/ios-feature-parity.md) | Feature status and acceptance of the iOS app |
| [`iosApp/README.md`](iosApp/README.md) | Generating the iOS project, native checks |
| [`docs/quality-gates.md`](docs/quality-gates.md) | Pull request gates and service levels |
| [`docs/release-envelope.md`](docs/release-envelope.md) | Release chain, signing, distribution |
| [`docs/release/erstes-release.md`](docs/release/erstes-release.md) | Steps for the first public release, draft of the release notes |
| [`docs/uebersetzungen.md`](docs/uebersetzungen.md) | Translations: rules, language codes, plural forms, glossary, adding a language |
| [`docs/logging-guideline.md`](docs/logging-guideline.md) | Logging rules |
| [`CHANGELOG.md`](CHANGELOG.md) | Changes per version |

`docs/validation/`, `docs/design/` and `docs/research/` contain dated, historical records from the IronLog era: test reports, design comparisons and background research. They still use the old name and are kept as they were written. They do not describe the current state.

## Contributing

Bug reports, translations and pull requests are welcome. Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) first; it also explains [how translations work](CONTRIBUTING.md#ui-text-and-translations). Please follow the [Code of Conduct](CODE_OF_CONDUCT.md), and report security issues privately as described in [`SECURITY.md`](SECURITY.md), not in a public issue. If you work with an AI coding agent, [`AGENTS.md`](AGENTS.md) has notes for it.

## License

The source code of Thrym is licensed under the [Apache License, Version 2.0](LICENSE). Attribution notices are in [`NOTICE`](NOTICE). The app lists its open-source components and their license texts in **Settings → About → Open-source licenses**; the list lives in `shared/src/commonMain/kotlin/com/thrym/shared/licenses/OpenSourceLicenses.kt`. The bundled Geist font is licensed under the [SIL Open Font License 1.1](docs/licenses/Geist-OFL.txt).

**Name and icon.** The Apache License covers the code, not the brand. As section 6 of the license says, it grants no permission to use the name "Thrym". The Thrym logo and app icon, which are the SVG sources in [`docs/brand/`](docs/brand/), the launcher icon files in `app/src/main/res/` and `iosApp/ThrymIOS/Assets.xcassets/AppIcon.appiconset/` and the store icon `fastlane/metadata/android/en-US/images/icon.png` (all listed in [`NOTICE`](NOTICE)), are not licensed for use by forks either. They are in this repository so that the official app can be built from it. If you publish a fork, give it its own name, its own icon and logo, its own Android `applicationId` and its own iOS bundle ID. Saying that your fork is based on Thrym is fine.

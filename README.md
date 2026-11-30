# HOS

A personal Android app for daily life: habits, tasks and money in one place. All data stays on the device, with optional encrypted backups.

## Features

- **Habits**: daily tracking with streaks, stats and streak freezes. Reminders can be set at a fixed time or relative to a prayer time (Fajr, Dhuhr, Asr, Maghrib, Isha), worked out on the device for a chosen city.
- **Tasks**: to-dos with reminders that survive reboots.
- **Money**: income and spending, with tasks that can carry an amount.
- **AI assist**: optional, through Gemini.
- **Widgets and shortcuts**: balance and tasks home-screen widgets, plus a Quick Settings tile for logging a spend.
- **Backup**: password-protected local copy or Google Drive, with an automatic snapshot before each app update.
- **App lock**: biometric unlock.

## Tech stack

Kotlin, Jetpack Compose (Material 3), Room, DataStore, Glance widgets, kotlinx.serialization, and a baseline profile for startup speed.

Minimum Android version: 8.0 (API 26). Target SDK: 37.

## Building

Requirements: Android Studio (or the Android SDK) and JDK 17.

```sh
./gradlew assemblePlayDebug    # debug APK
./gradlew installPlayDebug     # build and install on a connected device
```

Two flavors: `play` (with optional Google Drive backup, uses Play Services) and `fdroid` (no proprietary libraries, no Drive backup). Swap `Play` for `Fdroid` in any task name.

Optional settings go in `local.properties` (gitignored):

```properties
# Google Drive backup. Without it the app still builds; Drive backup shows as not configured.
DRIVE_WEB_CLIENT_ID=...

# Release signing. Without these, release builds are unsigned.
RELEASE_STORE_FILE=...
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=...
RELEASE_KEY_PASSWORD=...
```

Then `./gradlew assemblePlayRelease` (or `assembleFdroidRelease`) for a release build.

## Tests

```sh
./gradlew test                  # unit tests
./gradlew connectedAndroidTest  # instrumented tests (migrations, backup round trip, etc.), needs a device
```

## Project layout

```
app/src/main/java/com/hos/app/
  feature/    screens and view models: home, habits, tasks, money
  core/       database, backup, notifications, widgets, prayer, ai, datastore
  ui/         shared components and theme
app/schemas/  exported Room schemas (never edit)
baselineprofile/  baseline profile generator
```

## Changing the database

User data can't be recovered once lost, so schema changes follow strict rules: no destructive migrations, never edit old schema files, and every change gets a migration and a test. See [database-upgrades.md](database-upgrades.md) before touching anything in `core/database`.

## License

GPL-3.0-or-later. See [LICENSE](LICENSE).

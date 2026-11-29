# HOS

Android app (Kotlin, Compose, Room). Main module: `app/`.

## Keeping sessions cheap

- Screenshots: resize before reading. `adb exec-out screencap -p | convert - -resize 35% shot.png`, and crop to the area being changed when possible. Never read a full-resolution screencap.
- Logs: never dump the whole log. Use `adb logcat -d -t 300 | grep -E 'AndroidRuntime|FATAL|com.hos'`.
- Builds: pipe Gradle output through `tail -40` or `grep -E 'error|warning:|FAILED|BUILD'`.
- UI iteration: batch several visual tweaks per build/install cycle instead of one change per screenshot.

## Database changes (user data is irreplaceable)

Full steps and release checklist: [database-upgrades.md](database-upgrades.md).

- Never use `fallbackToDestructiveMigration`, never edit or delete old files in `app/schemas/`, never remove a migration.
- Schema change: bump `version` in `AppDatabase.kt` and add an `AutoMigration` (or a `Migration` in `ALL_MIGRATIONS` for renames/deletes).
- New columns need a default in Kotlin and in `@ColumnInfo(defaultValue = ...)`.
- Commit the new `app/schemas/.../<version>.json` together with the code.
- New user data goes into `BackupFile` in `Backup.kt` with a default, and bump `BACKUP_VERSION`.
- Every release bumps `versionCode` in `app/build.gradle.kts` (the pre-update snapshot depends on it).

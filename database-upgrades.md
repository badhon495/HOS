# Keeping user data safe across app updates

HOS keeps everything on the device: money records, habit history, tasks and quit trackers. None of it can be rebuilt from a server, so an app update must never lose it. This file explains what protects the data and what to do when you change the database or ship a release.

## What protects the data

1. **No destructive migrations.** The database is opened without `fallbackToDestructiveMigration`. If a migration is missing, the app fails to open the database instead of wiping it. See `HosApplication.kt`.
2. **A migration for every version.** Every schema version has a migration in `AppDatabase.kt` (`autoMigrations`) or in `Migrations.kt` (`ALL_MIGRATIONS`). The current version is 12.
3. **Exported schemas.** `exportSchema = true` writes each version's schema to `app/schemas/com.hos.app.core.database.AppDatabase/<version>.json`. Room uses these files at build time to generate and check AutoMigrations, so a broken AutoMigration fails the build, not the user's phone.
4. **Snapshot before each update.** `PreUpdateSnapshot.kt` copies the raw database files the first time a new `versionCode` starts, before Room opens the database. The newest 2 copies are kept in `noBackupFilesDir/pre-update`. If a migration ever mangles data, a fixed release can open the copy and restore from it.
5. **Migration test.** `MigrationTest` (instrumented) upgrades every exported schema to the latest version and checks that no rows are lost.
6. **User backups.** Backup files (`Backup.kt`) hold all user data, including newer tables such as `quit_event`. Older backup files still restore because new fields have defaults.

## When you change the database

1. Change the entity in `Entities.kt`.
   - A new column needs a default, both in Kotlin and as `@ColumnInfo(defaultValue = "...")`. Without the SQL default, existing rows can't be migrated automatically.
   - A new table needs its class added to `entities` in `AppDatabase.kt`.
2. Increase `version` in `AppDatabase.kt` by one.
3. Add the migration:
   - Adding columns or tables: add `AutoMigration(from = N, to = N + 1)`.
   - Renaming or deleting columns or tables, or changing how data is stored: write a `Migration` in `Migrations.kt` (or an AutoMigration with an `AutoMigrationSpec`), and add it to `ALL_MIGRATIONS`.
4. Build. Room writes the new `<version>.json`.
5. **Commit the new schema file together with the code.** The next migration can't be generated without it, and `MigrationTest` can't check it.
6. If the new data belongs to the user, add it to `BackupFile` in `Backup.kt` with a default value (export, import and clear), and increase `BACKUP_VERSION`.
7. Run the migration test on a phone or emulator:

   ```sh
   ./gradlew :app:connectedPlayDebugAndroidTest
   ```

Never delete or edit an old schema file, and never remove a migration from the list.

## Before every release

- [ ] Increase `versionCode` in `app/build.gradle.kts`. The pre-update snapshot only runs when it changes (and Play requires it).
- [ ] Every schema file in `app/schemas/` is committed.
- [ ] `MigrationTest` passes on a device.
- [ ] Unit tests pass: `./gradlew :app:testPlayDebugUnitTest`.
- [ ] Install the new build over the previous release on a test phone with real data, and check that everything is still there.

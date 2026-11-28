package com.hos.app

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hos.app.core.database.ALL_MIGRATIONS
import com.hos.app.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opening an old database with the current app must keep the user's rows. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val db = "migration-test"
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, AppDatabase::class.java)

    private fun exportedVersions(): List<Int> =
        instrumentation.context.assets.list(AppDatabase::class.java.canonicalName!!)!!
            .map { it.removeSuffix(".json").toInt() }.sorted()

    @Test
    fun everyExportedSchemaUpgradesToLatestKeepingData() {
        val versions = exportedVersions()
        check(versions.isNotEmpty()) { "No exported schemas in androidTest assets" }
        for (v in versions) {
            instrumentation.targetContext.deleteDatabase(db)
            // v1 columns; later migrations must keep these tables readable.
            helper.createDatabase(db, v).apply {
                execSQL("INSERT INTO wallet (id, name, emoji, color, currency, rateToMain, initialMinor, isArchived, isHidden, sortOrder) VALUES (1, 'Cash', 'wallet', 0, 'BDT', 1.0, 5000, 0, 0, 0)")
                execSQL("INSERT INTO txn (id, type, amountMinor, walletId, title, note, tags, epochMillis) VALUES (1, 0, 1200, 1, 'Tea', '', '', 0)")
                close()
            }
            // Room validates the migrated schema against the entities on open.
            val room = Room.databaseBuilder(instrumentation.targetContext, AppDatabase::class.java, db)
                .addMigrations(*ALL_MIGRATIONS).build()
            try {
                val wallets = runBlocking { room.backupDao().wallets() }
                val txns = runBlocking { room.backupDao().txns() }
                assertEquals("from v$v", listOf("Cash"), wallets.map { it.name })
                assertEquals("from v$v", listOf(1200L), txns.map { it.amountMinor })
            } finally {
                room.close()
            }
        }
        instrumentation.targetContext.deleteDatabase(db)
    }
}

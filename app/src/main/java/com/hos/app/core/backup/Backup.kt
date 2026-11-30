package com.hos.app.core.backup

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.room.withTransaction
import com.hos.app.core.database.ALL_MIGRATIONS
import com.hos.app.core.database.AppDatabase
import com.hos.app.core.database.Budget
import com.hos.app.core.database.Category
import com.hos.app.core.database.Debt
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Favorite
import com.hos.app.core.database.DayNote
import com.hos.app.core.database.Routine
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.RecurringTxn
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskList
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.Wallet
import com.hos.app.core.time.Dates
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

// 2: wallet kind/savings goal, debts, task focus minutes. 3: favourites, splits, habit rewards, rollover.
// 4: daily check-ins, habit stacking. 5: routines, partial debt repayments. 6: quit trackers, challenges, task/habit extras.
// 7: quit urge/slip log, quit reason and moved savings.
// Older files decode with defaults.
const val BACKUP_VERSION = 7

@Serializable
data class BackupFile(
    val app: String = "HOS",
    val version: Int = BACKUP_VERSION,
    val createdAt: Long,
    val wallets: List<Wallet>,
    val categories: List<Category>,
    val txns: List<Txn>,
    val recurring: List<RecurringTxn>,
    val budgets: List<Budget>,
    val goals: List<LifeGoal>,
    val habits: List<Habit>,
    val entries: List<HabitEntry>,
    val lists: List<TaskList>,
    val tasks: List<Task>,
    val debts: List<Debt> = emptyList(),
    val favorites: List<Favorite> = emptyList(),
    val dayNotes: List<DayNote> = emptyList(),
    val routines: List<Routine> = emptyList(),
    val quits: List<com.hos.app.core.database.Quit> = emptyList(),
    val quitEvents: List<com.hos.app.core.database.QuitEvent> = emptyList(),
    val challenges: List<com.hos.app.core.database.Challenge> = emptyList(),
)

/** True when there is anything worth keeping beyond the seeded categories and lists. */
fun BackupFile.hasData(): Boolean =
    listOf(wallets, txns, recurring, budgets, goals, habits, entries, tasks, debts, favorites, dayNotes, routines, quits, challenges).any { it.isNotEmpty() }

private val DATE = Regex("""\d{4}-\d{2}-\d{2}""")
internal fun dateIn(name: String): String? = DATE.find(name)?.value

/** Dates (yyyy-MM-dd) of daily backups to keep: the newest [daily], plus the oldest of each of the newest [monthly] months. */
internal fun retainedDates(dates: Collection<String>, daily: Int = 7, monthly: Int = 6): Set<String> {
    val sorted = dates.distinct().sortedDescending()
    return sorted.take(daily).toSet() + sorted.groupBy { it.take(7) }.values.take(monthly).map { it.last() }
}

class BackupRepository(private val context: Context, private val db: AppDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dao get() = db.backupDao()

    suspend fun snapshot(): BackupFile = db.withTransaction {
        BackupFile(
            createdAt = System.currentTimeMillis(),
            wallets = dao.wallets(), categories = dao.categories(), txns = dao.txns(),
            recurring = dao.recurring(), budgets = dao.budgets(), goals = dao.goals(),
            habits = dao.habits(), entries = dao.entries(), lists = dao.lists(), tasks = dao.tasks(), debts = dao.debts(),
            favorites = dao.favorites(), dayNotes = dao.dayNotes(), routines = dao.routines(), quits = dao.quits(), quitEvents = dao.quitEvents(), challenges = dao.challenges(),
        )
    }

    fun encode(b: BackupFile): String = json.encodeToString(BackupFile.serializer(), b)

    /** Throws IllegalArgumentException with a readable message when the file isn't a HOS backup. */
    fun decode(text: String): BackupFile =
        checked(runCatching { json.decodeFromString(BackupFile.serializer(), text) }.getOrElse { throw IllegalArgumentException("Not a HOS backup file") })

    private fun checked(b: BackupFile): BackupFile {
        require(b.app == "HOS") { "Not a HOS backup file" }
        require(b.version <= BACKUP_VERSION) { "Backup is from a newer app version" }
        return b
    }

    /** Streams JSON straight to [out]: no whole-backup String in memory (large histories on small phones). */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun encodeTo(b: BackupFile, out: OutputStream) = json.encodeToStream(BackupFile.serializer(), b, out)

    /** With a [password], the file is encrypted (see [BackupCrypto]). */
    suspend fun exportTo(uri: Uri, password: CharArray? = null) {
        val b = snapshot()
        val bytes = if (password == null) null else BackupCrypto.encrypt(encode(b).toByteArray(), password)
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            if (bytes != null) out.write(bytes) else out.buffered().let { encodeTo(b, it); it.flush() }
        } ?: error("Could not open file")
    }

    /** The current data as a backup file's bytes (encrypted with [password] if given), or null when there is nothing to keep. */
    suspend fun currentBytes(password: CharArray?): ByteArray? {
        val b = snapshot()
        if (!b.hasData()) return null // never let an empty app overwrite a real backup
        return encode(b).toByteArray().let { if (password != null) BackupCrypto.encrypt(it, password) else it }
    }

    fun readBytes(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open file")

    /** Encrypted files need [password]; throws [BackupCrypto.WrongPassword] when it doesn't match. */
    fun decodeBytes(bytes: ByteArray, password: CharArray? = null): BackupFile =
        decode((if (BackupCrypto.isEncrypted(bytes)) BackupCrypto.decrypt(bytes, requireNotNull(password)) else bytes).decodeToString())

    /**
     * Replaces all data atomically: on any failure nothing changes. The current data is saved as a safety
     * copy first; if that fails, nothing is restored.
     */
    suspend fun restore(b: BackupFile) {
        safetyCopy("restore")
        replaceAll(b)
    }

    private suspend fun replaceAll(b: BackupFile) = db.withTransaction {
        clearAll()
        dao.insertDebts(b.debts)
        dao.insertWallets(b.wallets); dao.insertCategories(b.categories); dao.insertTxns(b.txns)
        dao.insertRecurring(b.recurring); dao.insertBudgets(b.budgets); dao.insertGoals(b.goals)
        dao.insertHabits(b.habits); dao.insertEntries(b.entries); dao.insertLists(b.lists)
        // Parents before subtasks (snapshot orders them so).
        dao.insertTasks(b.tasks.sortedBy { it.parentId != null })
        dao.insertFavorites(b.favorites)
        dao.insertDayNotes(b.dayNotes)
        dao.insertRoutines(b.routines)
        dao.insertQuits(b.quits)
        dao.insertQuitEvents(b.quitEvents)
        dao.insertChallenges(b.challenges)
    }

    /** Saves a safety copy first (see [localCopies]); if that fails, nothing is deleted. */
    suspend fun wipe() {
        safetyCopy("wipe")
        db.withTransaction { clearAll() }
    }

    private suspend fun clearAll() {
        dao.clearFavorites(); dao.clearDayNotes(); dao.clearRoutines(); dao.clearQuits(); dao.clearChallenges(); dao.clearTasks(); dao.clearLists(); dao.clearEntries(); dao.clearHabits(); dao.clearGoals()
        dao.clearBudgets(); dao.clearRecurring(); dao.clearTxns(); dao.clearCategories(); dao.clearWallets(); dao.clearDebts()
    }

    /** Zip of transactions.csv, habit_entries.csv, tasks.csv. */
    suspend fun exportCsv(uri: Uri) {
        val b = snapshot()
        context.contentResolver.openOutputStream(uri, "wt")?.use { writeCsvZip(b, it) } ?: error("Could not open file")
    }

    fun writeCsvZip(b: BackupFile, out: OutputStream) {
        val wallets = b.wallets.associateBy { it.id }
        val cats = b.categories.associateBy { it.id }
        val habits = b.habits.associateBy { it.id }
        val goals = b.goals.associateBy { it.id }
        ZipOutputStream(out).use { zip ->
            fun file(name: String, header: List<String>, rows: List<List<Any?>>) {
                zip.putNextEntry(ZipEntry(name))
                val sb = StringBuilder()
                (listOf(header) + rows).forEach { r -> sb.append(r.joinToString(",") { csv(it) }).append('\n') }
                zip.write(sb.toString().toByteArray())
                zip.closeEntry()
            }
            file(
                "transactions.csv",
                listOf("date", "type", "amount", "wallet", "to_wallet", "category", "title", "note", "tags"),
                b.txns.sortedBy { it.epochMillis }.map { t ->
                    listOf(
                        java.time.Instant.ofEpochMilli(t.epochMillis).atZone(Dates.zone).toLocalDateTime(),
                        when (t.type) { TxnType.EXPENSE -> "expense"; TxnType.INCOME -> "income"; else -> "transfer" },
                        t.amountMinor / 100.0, wallets[t.walletId]?.name, t.toWalletId?.let { wallets[it]?.name },
                        t.categoryId?.let { cats[it]?.name }, t.title, t.note, t.tags,
                    )
                },
            )
            file(
                "habit_entries.csv",
                listOf("date", "goal", "habit", "value", "notes"),
                b.entries.sortedWith(compareBy({ it.habitId }, { it.epochDay })).map { e ->
                    val h = habits[e.habitId]
                    val value = if (h?.kind == 1) (e.value / 1000.0).toString() else when (e.value) {
                        EntryValue.YES_MANUAL -> "yes"; EntryValue.SKIP -> "skip"; EntryValue.NO -> "no"; else -> ""
                    }
                    listOf(Dates.date(e.epochDay), h?.let { goals[it.goalId]?.title }, h?.name, value, e.notes)
                },
            )
            file(
                "tasks.csv",
                listOf("title", "priority", "due", "habit", "completed_at", "notes", "tags"),
                b.tasks.map { t ->
                    listOf(
                        t.title, "P${t.priority}", t.dueEpochDay?.let { Dates.date(it) }, t.habitId?.let { habits[it]?.name },
                        t.completedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(Dates.zone).toLocalDateTime() }, t.notes, t.tags,
                    )
                },
            )
        }
    }

    private fun csv(v: Any?): String {
        val s = v?.toString() ?: ""
        return if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** Restorable copies on this phone, private to the app and left out of Android cloud backup (the database itself is in it). */
    private val localDir get() = File(context.noBackupFilesDir, "backups").apply { mkdirs() }

    /** Older versions kept daily files in external app storage, which other apps can read on Android 10 and below. */
    private fun moveLegacyFiles() {
        val legacy = File(context.getExternalFilesDir(null) ?: return, "backups")
        legacy.listFiles()?.forEach { f -> runCatching { f.copyTo(File(localDir, f.name), overwrite = false); f.delete() } }
    }

    /** Writes to a temp file, syncs, checks it decodes, then renames over [target], so a crash never leaves a broken file. */
    private fun writeVerified(target: File, b: BackupFile) {
        val tmp = File(target.path + ".tmp")
        try {
            java.io.FileOutputStream(tmp).use { fos ->
                fos.buffered().let { encodeTo(b, it); it.flush() }
                fos.fd.sync()
            }
            @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
            tmp.inputStream().buffered().use { checked(json.decodeFromStream(BackupFile.serializer(), it)) }
            check(tmp.renameTo(target)) { "Could not save backup" }
        } finally {
            tmp.delete()
        }
    }

    /**
     * Daily auto-backup on this phone: one file per day, keeping the last 7 days and the first file of each of
     * the last 6 months. An empty database is never saved, so a wipe or a bug can't rotate real backups out.
     */
    suspend fun autoBackup() = withContext(Dispatchers.IO) {
        val b = snapshot()
        moveLegacyFiles()
        if (!b.hasData()) return@withContext
        writeVerified(File(localDir, "hos-${Dates.date(Dates.today())}.json"), b)
        val daily = localDir.listFiles { f -> f.name.startsWith("hos-") && f.name.endsWith(".json") }.orEmpty()
        val keep = retainedDates(daily.mapNotNull { dateIn(it.name) })
        daily.filter { dateIn(it.name) !in keep }.forEach { it.delete() }
    }

    /** Copy of the current data taken before something replaces it. Kept apart from daily files; the newest 10 stay. */
    private suspend fun safetyCopy(reason: String) = withContext(Dispatchers.IO) {
        val b = snapshot()
        if (!b.hasData()) return@withContext
        writeVerified(File(localDir, "safety-$reason-${System.currentTimeMillis()}.json"), b)
        localDir.listFiles { f -> f.name.startsWith("safety-") && f.name.endsWith(".json") }.orEmpty()
            .sortedByDescending { it.lastModified() }.drop(10).forEach { it.delete() }
    }

    class LocalCopy(val label: String, val at: Long, internal val file: File)

    /** Every copy kept on this phone, newest first: daily backups, safety copies and databases from before an update. */
    suspend fun localCopies(): List<LocalCopy> = withContext(Dispatchers.IO) {
        moveLegacyFiles()
        val files = localDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().map { f ->
            val kind = when {
                f.name.startsWith("safety-restore-") -> "Before restore"
                f.name.startsWith("safety-wipe-") -> "Before delete all"
                else -> "Daily backup"
            }
            LocalCopy(kind, f.lastModified(), f)
        }
        val updates = PreUpdateSnapshot.root(context).listFiles { f -> File(f, "hos.db").exists() }.orEmpty()
            .map { LocalCopy("Before app update", File(it, "hos.db").lastModified(), it) }
        (files + updates).sortedByDescending { it.at }
    }

    /** A pre-update copy is a raw database: open a scratch copy of it (Room migrates it) and read it out. */
    suspend fun load(copy: LocalCopy): BackupFile = withContext(Dispatchers.IO) {
        if (copy.file.isFile) return@withContext decode(copy.file.readText())
        val work = File(context.cacheDir, "pre-update-read").apply { deleteRecursively(); mkdirs() }
        try {
            copy.file.listFiles()!!.forEach { it.copyTo(File(work, it.name)) }
            val old = Room.databaseBuilder(context, AppDatabase::class.java, File(work, "hos.db").path).addMigrations(*ALL_MIGRATIONS).build()
            try { BackupRepository(context, old).snapshot() } finally { old.close() }
        } finally {
            work.deleteRecursively()
        }
    }

    /**
     * Daily backup into a folder the person picked (SD card, Drive, Downloads…): one file per day, kept like
     * [autoBackup]. With [password] the files are encrypted like manual protected backups.
     */
    suspend fun autoBackupToTree(tree: Uri, password: CharArray?) {
        val resolver = context.contentResolver
        val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, android.provider.DocumentsContract.getDocumentId(dir))
        val existing = ArrayList<Pair<String, Uri>>()
        resolver.query(children, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID, android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cur ->
            while (cur.moveToNext()) {
                val name = cur.getString(1) ?: continue
                if (name.startsWith("hos-auto-")) existing += name to android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, cur.getString(0))
            }
        }
        val b = snapshot()
        if (!b.hasData()) return
        val ext = if (password != null) "hosbackup" else "json"
        // Unique name: the new file is written and checked before older ones are removed.
        val name = "hos-auto-${Dates.date(Dates.today())}-${System.currentTimeMillis()}.$ext"
        val file = android.provider.DocumentsContract.createDocument(resolver, dir, if (password != null) "application/octet-stream" else "application/json", name)
            ?: error("Could not create backup file")
        try {
            val bytes = encode(b).toByteArray().let { if (password != null) BackupCrypto.encrypt(it, password) else it }
            resolver.openOutputStream(file, "wt")?.use { it.write(bytes) } ?: error("Could not write backup file")
            decodeBytes(readBytes(file), password)
        } catch (e: Exception) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, file) }
            throw e
        }
        val today = dateIn(name)
        existing.filter { dateIn(it.first) == today }.forEach { runCatching { android.provider.DocumentsContract.deleteDocument(resolver, it.second) } }
        val keep = retainedDates(existing.mapNotNull { dateIn(it.first) } + listOfNotNull(today))
        existing.filter { dateIn(it.first) !in keep }.forEach { runCatching { android.provider.DocumentsContract.deleteDocument(resolver, it.second) } }
    }
}

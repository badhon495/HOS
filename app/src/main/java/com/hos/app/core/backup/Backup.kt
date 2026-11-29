package com.hos.app.core.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// 2: wallet kind/savings goal, debts, task focus minutes. 3: favourites, splits, habit rewards, rollover.
// 4: daily check-ins, habit stacking. 5: routines, partial debt repayments. 6: quit trackers, challenges, task/habit extras.
// Older files decode with defaults.
const val BACKUP_VERSION = 6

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
    val challenges: List<com.hos.app.core.database.Challenge> = emptyList(),
)

class BackupRepository(private val context: Context, private val db: AppDatabase) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val dao get() = db.backupDao()

    suspend fun snapshot(): BackupFile = db.withTransaction {
        BackupFile(
            createdAt = System.currentTimeMillis(),
            wallets = dao.wallets(), categories = dao.categories(), txns = dao.txns(),
            recurring = dao.recurring(), budgets = dao.budgets(), goals = dao.goals(),
            habits = dao.habits(), entries = dao.entries(), lists = dao.lists(), tasks = dao.tasks(), debts = dao.debts(),
            favorites = dao.favorites(), dayNotes = dao.dayNotes(), routines = dao.routines(), quits = dao.quits(), challenges = dao.challenges(),
        )
    }

    fun encode(b: BackupFile): String = json.encodeToString(BackupFile.serializer(), b)

    /** Throws IllegalArgumentException with a readable message when the file isn't a HOS backup. */
    fun decode(text: String): BackupFile {
        val b = runCatching { json.decodeFromString(BackupFile.serializer(), text) }
            .getOrElse { throw IllegalArgumentException("Not a HOS backup file") }
        require(b.app == "HOS") { "Not a HOS backup file" }
        require(b.version <= BACKUP_VERSION) { "Backup is from a newer app version" }
        return b
    }

    /** With a [password], the file is encrypted (see [BackupCrypto]). */
    suspend fun exportTo(uri: Uri, password: CharArray? = null) {
        val bytes = encode(snapshot()).toByteArray().let { if (password == null) it else BackupCrypto.encrypt(it, password) }
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
            ?: error("Could not open file")
    }

    fun readBytes(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open file")

    /** Encrypted files need [password]; throws [BackupCrypto.WrongPassword] when it doesn't match. */
    fun decodeBytes(bytes: ByteArray, password: CharArray? = null): BackupFile =
        decode((if (BackupCrypto.isEncrypted(bytes)) BackupCrypto.decrypt(bytes, requireNotNull(password)) else bytes).decodeToString())

    /** Replaces all data atomically: on any failure nothing changes. */
    suspend fun restore(b: BackupFile) = db.withTransaction {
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
        dao.insertChallenges(b.challenges)
    }

    suspend fun wipe() = db.withTransaction { clearAll() }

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

    /** Local auto-backup: one file per day in app storage, keeping the newest [keep]. */
    suspend fun autoBackup(keep: Int = 7) {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups").apply { mkdirs() }
        File(dir, "hos-${Dates.date(Dates.today())}.json").writeText(encode(snapshot()))
        dir.listFiles { f -> f.name.startsWith("hos-") }?.sortedByDescending { it.name }?.drop(keep)?.forEach { it.delete() }
    }

    /**
     * Daily backup into a folder the person picked (SD card, Drive, Downloads…): one file per day,
     * newest [keep] kept. With [password] the files are encrypted like manual protected backups.
     */
    suspend fun autoBackupToTree(tree: Uri, password: CharArray?, keep: Int = 7) {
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
        val ext = if (password != null) "hosbackup" else "json"
        val name = "hos-auto-${Dates.date(Dates.today())}.$ext"
        existing.filter { it.first == name }.forEach { android.provider.DocumentsContract.deleteDocument(resolver, it.second) }
        val file = android.provider.DocumentsContract.createDocument(resolver, dir, if (password != null) "application/octet-stream" else "application/json", name)
            ?: error("Could not create backup file")
        val bytes = encode(snapshot()).toByteArray().let { if (password != null) BackupCrypto.encrypt(it, password) else it }
        resolver.openOutputStream(file, "wt")?.use { it.write(bytes) } ?: error("Could not write backup file")
        (existing.filter { it.first != name } + (name to file)).sortedByDescending { it.first }.drop(keep)
            .forEach { runCatching { android.provider.DocumentsContract.deleteDocument(resolver, it.second) } }
    }

    fun autoBackupDir(): String = File(context.getExternalFilesDir(null) ?: context.filesDir, "backups").absolutePath
}

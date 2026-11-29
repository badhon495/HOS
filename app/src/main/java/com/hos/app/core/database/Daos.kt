package com.hos.app.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val TXN_ROW_SELECT = """
    SELECT t.*, c.name AS catName, c.emoji AS catEmoji, c.color AS catColor,
           w.name AS walletName, w.rateToMain AS walletRate, tw.name AS toWalletName
    FROM txn t
    JOIN wallet w ON w.id = t.walletId
    LEFT JOIN wallet tw ON tw.id = t.toWalletId
    LEFT JOIN category c ON c.id = t.categoryId
"""

@Dao
interface MoneyDao {
    // Wallets
    @Query(
        """
        SELECT w.*, w.initialMinor
          + COALESCE((SELECT SUM(CASE WHEN t.type = 1 THEN t.amountMinor ELSE -t.amountMinor END)
                      FROM txn t WHERE t.walletId = w.id), 0)
          + COALESCE((SELECT SUM(COALESCE(t.toAmountMinor, t.amountMinor))
                      FROM txn t WHERE t.type = 2 AND t.toWalletId = w.id), 0) AS balance
        FROM wallet w ORDER BY w.isArchived, w.sortOrder, w.id
        """
    )
    fun observeWalletBalances(): Flow<List<WalletBalance>>

    @Query("SELECT * FROM wallet ORDER BY sortOrder, id")
    suspend fun wallets(): List<Wallet>

    @Upsert suspend fun upsertWallet(w: Wallet): Long
    @Delete suspend fun deleteWallet(w: Wallet)
    @Query("SELECT COUNT(*) FROM txn WHERE walletId = :id OR toWalletId = :id")
    suspend fun txnCountForWallet(id: Long): Int
    @Query("SELECT COUNT(*) FROM wallet") suspend fun walletCount(): Int

    // Categories
    @Query("SELECT * FROM category ORDER BY isArchived, type, sortOrder, id")
    fun observeCategories(): Flow<List<Category>>
    @Upsert suspend fun upsertCategory(c: Category): Long
    @Delete suspend fun deleteCategory(c: Category)
    @Insert suspend fun insertCategories(c: List<Category>)
    @Query("SELECT COUNT(*) FROM category") suspend fun categoryCount(): Int

    // Transactions
    @Query("$TXN_ROW_SELECT ORDER BY t.epochMillis DESC, t.id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TxnRow>>

    @Query("$TXN_ROW_SELECT WHERE t.epochMillis >= :from AND t.epochMillis < :to ORDER BY t.epochMillis DESC, t.id DESC")
    fun observeBetween(from: Long, to: Long): Flow<List<TxnRow>>

    /** Income/expense in main currency; aggregated in SQL so Home never loads a month of rows. */
    @Query(
        """
        SELECT CAST(COALESCE(ROUND(SUM(CASE WHEN t.type = 1 THEN t.amountMinor * w.rateToMain ELSE 0 END)), 0) AS INTEGER) AS income,
               CAST(COALESCE(ROUND(SUM(CASE WHEN t.type = 0 THEN t.amountMinor * w.rateToMain ELSE 0 END)), 0) AS INTEGER) AS expense
        FROM txn t JOIN wallet w ON w.id = t.walletId
        WHERE t.epochMillis >= :from AND t.epochMillis < :to
        """
    )
    fun observeTotals(from: Long, to: Long): Flow<MonthTotals>

    @Query("$TXN_ROW_SELECT WHERE t.epochMillis >= :from AND t.epochMillis < :to")
    suspend fun between(from: Long, to: Long): List<TxnRow>

    @Query("SELECT * FROM txn WHERE id = :id") suspend fun txn(id: Long): Txn?
    @Upsert suspend fun upsertTxn(t: Txn): Long
    @Insert suspend fun insertTxns(t: List<Txn>)
    @Query("DELETE FROM txn WHERE id IN (:ids)") suspend fun deleteTxns(ids: List<Long>)

    @Query("SELECT DISTINCT title FROM txn WHERE title != '' AND title LIKE :prefix || '%' ORDER BY epochMillis DESC LIMIT 5")
    suspend fun titleSuggestions(prefix: String): List<String>

    // Recurring
    @Query("SELECT * FROM recurring ORDER BY nextMillis") fun observeRecurring(): Flow<List<RecurringTxn>>
    @Query("SELECT * FROM recurring WHERE nextMillis <= :now") suspend fun dueRecurring(now: Long): List<RecurringTxn>
    @Query("SELECT * FROM recurring") suspend fun allRecurring(): List<RecurringTxn>
    @Query("SELECT * FROM recurring WHERE id = :id") suspend fun recurring(id: Long): RecurringTxn?
    @Upsert suspend fun upsertRecurring(r: RecurringTxn): Long
    @Delete suspend fun deleteRecurring(r: RecurringTxn)

    @Transaction
    suspend fun applyRecurring(generated: List<Txn>, updated: List<RecurringTxn>) {
        insertTxns(generated)
        updated.forEach { upsertRecurring(it) }
    }

    // Budgets
    @Query("SELECT * FROM budget ORDER BY isArchived, id") fun observeBudgets(): Flow<List<Budget>>
    @Query("SELECT * FROM budget WHERE isArchived = 0") suspend fun activeBudgets(): List<Budget>
    @Query("SELECT * FROM budget WHERE id = :id") suspend fun budget(id: Long): Budget?
    @Upsert suspend fun upsertBudget(b: Budget): Long
    @Delete suspend fun deleteBudget(b: Budget)

    @Query("SELECT photoPath FROM txn WHERE photoPath IS NOT NULL") suspend fun photoPaths(): List<String>

    // Debts
    @Query("SELECT * FROM debt ORDER BY settledAt IS NOT NULL, settledAt DESC, dueEpochDay IS NULL, dueEpochDay, createdAt DESC")
    fun observeDebts(): Flow<List<Debt>>
    @Upsert suspend fun upsertDebt(d: Debt): Long
    @Query("SELECT * FROM debt WHERE id = :id") suspend fun debt(id: Long): Debt?
    @Query("SELECT * FROM debt WHERE settledAt IS NULL AND dueEpochDay IS NOT NULL") suspend fun openDebtsWithDue(): List<Debt>
    @Delete suspend fun deleteDebt(d: Debt)

    // Favourites
    @Query("SELECT * FROM favorite ORDER BY sortOrder, id") fun observeFavorites(): Flow<List<Favorite>>
    @Upsert suspend fun upsertFavorite(f: Favorite): Long
    @Delete suspend fun deleteFavorite(f: Favorite)

    // Goal money, task cost / fun-money links
    @Query("$TXN_ROW_SELECT WHERE t.goalId = :goalId AND t.epochMillis >= :from ORDER BY t.epochMillis DESC")
    fun observeForGoal(goalId: Long, from: Long): Flow<List<TxnRow>>
    @Query("SELECT id FROM txn WHERE costTaskId = :taskId OR rewardTaskId = :taskId") suspend fun taskLinkedTxns(taskId: Long): List<Long>

    // Habit rewards
    @Query("SELECT id FROM txn WHERE rewardHabitId = :habitId AND epochMillis >= :from AND epochMillis < :to")
    suspend fun rewardTxns(habitId: Long, from: Long, to: Long): List<Long>
    @Query("SELECT COUNT(*) FROM wallet WHERE id = :id AND isArchived = 0") suspend fun activeWalletCount(id: Long): Int

    @Query("SELECT * FROM txn") suspend fun allTxns(): List<Txn>
    /** Each wallet's change from records before [at], initial balance not included. Same sums as [observeWalletBalances]. */
    @Query(
        """
        SELECT w.id AS walletId,
          COALESCE((SELECT SUM(CASE WHEN t.type = 1 THEN t.amountMinor ELSE -t.amountMinor END)
                    FROM txn t WHERE t.walletId = w.id AND t.epochMillis < :at), 0)
          + COALESCE((SELECT SUM(COALESCE(t.toAmountMinor, t.amountMinor))
                      FROM txn t WHERE t.type = 2 AND t.toWalletId = w.id AND t.epochMillis < :at), 0) AS delta
        FROM wallet w
        """
    )
    suspend fun walletDeltasBefore(at: Long): List<WalletDelta>
    @Query("SELECT MIN(epochMillis) FROM txn") suspend fun firstTxnMillis(): Long?
    @Query("SELECT * FROM debt") suspend fun allDebts(): List<Debt>
    /** Latest generated amounts per recurring rule, newest first (to spot price changes). */
    @Query("SELECT amountMinor FROM txn WHERE recurringId = :id ORDER BY epochMillis DESC LIMIT 2")
    suspend fun lastRecurringAmounts(id: Long): List<Long>

    @Query("$TXN_ROW_SELECT WHERE t.epochMillis >= :from AND t.epochMillis < :to AND (:q = '' OR t.title LIKE '%' || :q || '%' OR t.note LIKE '%' || :q || '%' OR t.tags LIKE '%' || :q || '%' OR c.name LIKE '%' || :q || '%') ORDER BY t.epochMillis DESC LIMIT 300")
    suspend fun searchTxnsBetween(q: String, from: Long, to: Long): List<TxnRow>

    // Search
    @Query("$TXN_ROW_SELECT WHERE t.title LIKE '%' || :q || '%' OR t.note LIKE '%' || :q || '%' OR t.tags LIKE '%' || :q || '%' OR c.name LIKE '%' || :q || '%' ORDER BY t.epochMillis DESC LIMIT 30")
    suspend fun searchTxns(q: String): List<TxnRow>
}

@Dao
interface HabitDao {
    @Query("SELECT * FROM goal ORDER BY isArchived, sortOrder, id") fun observeGoals(): Flow<List<LifeGoal>>
    @Query("SELECT * FROM goal WHERE id = :id") suspend fun goal(id: Long): LifeGoal?
    @Upsert suspend fun upsertGoal(g: LifeGoal): Long
    @Delete suspend fun deleteGoal(g: LifeGoal)
    @Query("SELECT COUNT(*) FROM habit WHERE goalId = :goalId") suspend fun habitCountForGoal(goalId: Long): Int

    @Query("SELECT * FROM habit ORDER BY isArchived, priority, position, id") fun observeHabits(): Flow<List<Habit>>
    @Query("SELECT * FROM habit WHERE id = :id") suspend fun habit(id: Long): Habit?
    @Query("SELECT * FROM habit WHERE isArchived = 0 AND reminderMinute IS NOT NULL") suspend fun habitsWithReminders(): List<Habit>
    @Upsert suspend fun upsertHabit(h: Habit): Long
    @Delete suspend fun deleteHabit(h: Habit)
    @Query("UPDATE habit SET position = :position WHERE id = :id") suspend fun setPosition(id: Long, position: Int)

    @Query("SELECT * FROM habit_entry") fun observeEntries(): Flow<List<HabitEntry>>
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId") fun observeEntriesOf(habitId: Long): Flow<List<HabitEntry>>
    @Query("SELECT * FROM habit_entry WHERE habitId IN (:ids)") fun observeEntriesIn(ids: List<Long>): Flow<List<HabitEntry>>
    @Query("SELECT * FROM habit WHERE id = :id") fun observeHabit(id: Long): Flow<Habit?>
    @Query("SELECT * FROM habit_rev") fun observeRevs(): Flow<List<HabitRev>>
    @Query("SELECT * FROM habit WHERE afterHabitId = :id AND isArchived = 0") suspend fun stackedAfter(id: Long): List<Habit>
    @Query("SELECT * FROM habit WHERE autoRule IS NOT NULL AND isArchived = 0") suspend fun autoHabits(): List<Habit>

    // Daily check-in
    @Query("SELECT * FROM day_note WHERE epochDay = :day") fun observeDayNote(day: Long): Flow<DayNote?>
    @Query("SELECT * FROM day_note WHERE mood > 0") fun observeMoods(): Flow<List<DayNote>>
    @Upsert suspend fun upsertDayNote(n: DayNote)
    @Query("SELECT * FROM day_note WHERE epochDay = :day") suspend fun dayNote(day: Long): DayNote?
    @Query("SELECT * FROM day_note WHERE note LIKE '%' || :q || '%' ORDER BY epochDay DESC LIMIT 30") suspend fun searchDayNotes(q: String): List<DayNote>
    @Query("SELECT * FROM day_note WHERE epochDay >= :from AND epochDay < :to") fun observeDayNotes(from: Long, to: Long): Flow<List<DayNote>>
    @Query("SELECT * FROM day_note WHERE epochDay >= :from AND epochDay < :to") suspend fun dayNotesBetween(from: Long, to: Long): List<DayNote>

    // Quit trackers and challenges
    @Query("SELECT * FROM quit ORDER BY createdAt") fun observeQuits(): Flow<List<Quit>>
    @Upsert suspend fun upsertQuit(q: Quit): Long
    @Delete suspend fun deleteQuit(q: Quit)
    @Query("SELECT * FROM quit WHERE id = :id") suspend fun quit(id: Long): Quit?
    @Query("SELECT * FROM quit_event ORDER BY atMillis DESC") fun observeQuitEvents(): Flow<List<QuitEvent>>
    @Query("SELECT * FROM quit_event WHERE quitId = :quitId AND kind = 1 ORDER BY atMillis DESC LIMIT 1") suspend fun lastSlip(quitId: Long): QuitEvent?
    @Upsert suspend fun upsertQuitEvent(e: QuitEvent): Long
    @Delete suspend fun deleteQuitEvent(e: QuitEvent)
    @Query("SELECT * FROM challenge ORDER BY completedAt IS NOT NULL, endDay") fun observeChallenges(): Flow<List<Challenge>>
    @Upsert suspend fun upsertChallenge(c: Challenge): Long
    @Delete suspend fun deleteChallenge(c: Challenge)
    @Query("SELECT * FROM habit WHERE isArchived = 0") suspend fun activeHabits(): List<Habit>
    @Query("SELECT * FROM habit WHERE isArchived = 0 AND prayer IS NOT NULL") suspend fun prayerHabits(): List<Habit>

    // Routines
    @Query("SELECT * FROM routine ORDER BY sortOrder, id") fun observeRoutines(): Flow<List<Routine>>
    @Upsert suspend fun upsertRoutine(r: Routine): Long
    @Delete suspend fun deleteRoutine(r: Routine)
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId") suspend fun entries(habitId: Long): List<HabitEntry>
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId AND epochDay = :day") suspend fun entry(habitId: Long, day: Long): HabitEntry?
    @Upsert suspend fun upsertEntry(e: HabitEntry)
    @Query("DELETE FROM habit_entry WHERE habitId = :habitId AND epochDay = :day") suspend fun deleteEntry(habitId: Long, day: Long)
    @Query("SELECT * FROM habit_entry WHERE habitId = :habitId AND notes != '' ORDER BY epochDay DESC")
    fun observeNotes(habitId: Long): Flow<List<HabitEntry>>

    @Query("SELECT * FROM habit WHERE name LIKE '%' || :q || '%' OR question LIKE '%' || :q || '%' ORDER BY isArchived, name LIMIT 20")
    suspend fun searchHabits(q: String): List<Habit>
    @Query("SELECT * FROM goal WHERE title LIKE '%' || :q || '%' OR why LIKE '%' || :q || '%' ORDER BY isArchived, title LIMIT 20")
    suspend fun searchGoals(q: String): List<LifeGoal>
}

private const val TASK_ROW_SELECT = """
    SELECT t.*, h.name AS habitName, h.goalId AS goalId, l.name AS listName,
      (SELECT COUNT(*) FROM task s WHERE s.parentId = t.id) AS subtaskCount,
      (SELECT COUNT(*) FROM task s WHERE s.parentId = t.id AND s.completedAt IS NOT NULL) AS subtaskDone,
      (SELECT b.title FROM task b WHERE b.id = t.blockedById AND b.completedAt IS NULL) AS blockedBy
    FROM task t
    LEFT JOIN habit h ON h.id = t.habitId
    LEFT JOIN task_list l ON l.id = t.listId
"""

private const val TASK_ORDER = "ORDER BY t.priority, t.dueEpochDay IS NULL, t.dueEpochDay, t.dueMinute IS NULL, t.dueMinute, t.position, t.id"

@Dao
interface TaskDao {
    @Query("$TASK_ROW_SELECT WHERE t.parentId IS NULL AND t.completedAt IS NULL AND t.someday = 0 $TASK_ORDER")
    fun observeOpen(): Flow<List<TaskRow>>

    @Query("$TASK_ROW_SELECT WHERE t.parentId IS NULL AND t.completedAt IS NULL AND t.someday = 1 ORDER BY t.createdAt DESC")
    fun observeSomeday(): Flow<List<TaskRow>>
    @Query("SELECT COUNT(*) FROM task WHERE parentId IS NULL AND completedAt IS NULL AND someday = 1") suspend fun somedayCount(): Int

    /** Finished tasks with both an estimate and timed focus, newest first, for estimate accuracy. */
    @Query("SELECT completedAt FROM task WHERE parentId IS NULL AND completedAt >= :from AND completedAt < :to") suspend fun completedTimes(from: Long, to: Long): List<Long>
    @Query("SELECT * FROM task WHERE completedAt IS NOT NULL AND estimateMinutes > 0 AND spentMinutes > 0 ORDER BY completedAt DESC LIMIT 30")
    suspend fun estimateSamples(): List<Task>
    @Query("SELECT * FROM task WHERE parentId IS NULL AND completedAt IS NULL AND someday = 0 AND dueEpochDay < :today AND (startEpochDay IS NULL OR startEpochDay <= :today) ORDER BY dueEpochDay")
    suspend fun overdue(today: Long): List<Task>
    @Query("UPDATE task_list SET deadlineEpochDay = :day WHERE id = :id") suspend fun setListDeadline(id: Long, day: Long?)

    @Query("$TASK_ROW_SELECT WHERE t.parentId IS NULL AND t.completedAt IS NOT NULL ORDER BY t.completedAt DESC LIMIT 200")
    fun observeCompleted(): Flow<List<TaskRow>>

    @Query("$TASK_ROW_SELECT WHERE t.parentId IS NULL AND t.completedAt IS NULL AND t.someday = 0 AND t.dueEpochDay <= :today AND (t.startEpochDay IS NULL OR t.startEpochDay <= :today) $TASK_ORDER LIMIT :limit")
    fun observeTopToday(today: Long, limit: Int): Flow<List<TaskRow>>

    @Query("SELECT COUNT(*) FROM task WHERE parentId IS NULL AND completedAt IS NULL AND someday = 0 AND dueEpochDay <= :today AND (startEpochDay IS NULL OR startEpochDay <= :today)")
    fun observeLeftToday(today: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM task WHERE parentId IS NULL AND completedAt >= :dayStart AND completedAt < :dayEnd")
    fun observeDoneToday(dayStart: Long, dayEnd: Long): Flow<Int>

    @Query("SELECT * FROM task WHERE parentId = :parentId ORDER BY completedAt IS NOT NULL, position, id")
    fun observeSubtasks(parentId: Long): Flow<List<Task>>

    @Query("$TASK_ROW_SELECT WHERE h.goalId = :goalId AND t.parentId IS NULL ORDER BY t.completedAt IS NOT NULL, t.completedAt DESC, t.priority, t.id")
    fun observeForGoal(goalId: Long): Flow<List<TaskRow>>

    @Query("$TASK_ROW_SELECT WHERE t.habitId = :habitId AND t.parentId IS NULL ORDER BY t.completedAt IS NOT NULL, t.priority, t.id")
    fun observeForHabit(habitId: Long): Flow<List<TaskRow>>

    @Query("SELECT * FROM task WHERE id = :id") suspend fun task(id: Long): Task?
    @Query("SELECT * FROM task WHERE id = :id") fun observeTask(id: Long): Flow<Task?>
    @Query("SELECT * FROM task WHERE completedAt IS NULL AND remindAtMillis > :now") suspend fun pendingReminders(now: Long): List<Task>
    @Upsert suspend fun upsertTask(t: Task): Long
    @Delete suspend fun deleteTask(t: Task)
    @Query("UPDATE task SET completedAt = :at WHERE id = :id") suspend fun setCompleted(id: Long, at: Long?)

    @Query("SELECT * FROM task_list ORDER BY sortOrder, id") fun observeLists(): Flow<List<TaskList>>
    @Upsert suspend fun upsertList(l: TaskList): Long
    @Delete suspend fun deleteList(l: TaskList)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertLists(l: List<TaskList>)
    @Query("SELECT COUNT(*) FROM task_list") suspend fun listCount(): Int

    @Query("$TASK_ROW_SELECT WHERE t.parentId IS NULL AND t.someday = 0 AND t.dueEpochDay >= :from AND t.dueEpochDay < :to $TASK_ORDER")
    fun observeDueBetween(from: Long, to: Long): Flow<List<TaskRow>>
    @Query("SELECT COUNT(*) FROM task WHERE parentId IS NULL AND completedAt >= :from AND completedAt < :to")
    suspend fun doneBetween(from: Long, to: Long): Int
    @Query("UPDATE task SET spentMinutes = spentMinutes + :minutes WHERE id = :id") suspend fun addSpent(id: Long, minutes: Int)
    @Query("$TASK_ROW_SELECT WHERE t.title LIKE '%' || :q || '%' OR t.notes LIKE '%' || :q || '%' OR t.tags LIKE '%' || :q || '%' ORDER BY t.completedAt IS NOT NULL, t.id DESC LIMIT 30")
    suspend fun search(q: String): List<TaskRow>
}

/** Full-table access for backup/restore only. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM wallet") suspend fun wallets(): List<Wallet>
    @Query("SELECT * FROM category") suspend fun categories(): List<Category>
    @Query("SELECT * FROM txn") suspend fun txns(): List<Txn>
    @Query("SELECT * FROM recurring") suspend fun recurring(): List<RecurringTxn>
    @Query("SELECT * FROM budget") suspend fun budgets(): List<Budget>
    @Query("SELECT * FROM goal") suspend fun goals(): List<LifeGoal>
    @Query("SELECT * FROM habit") suspend fun habits(): List<Habit>
    @Query("SELECT * FROM debt") suspend fun debts(): List<Debt>
    @Query("SELECT * FROM favorite") suspend fun favorites(): List<Favorite>
    @Query("SELECT * FROM day_note") suspend fun dayNotes(): List<DayNote>
    @Query("SELECT * FROM routine") suspend fun routines(): List<Routine>
    @Query("SELECT * FROM quit") suspend fun quits(): List<Quit>
    @Insert suspend fun insertQuits(x: List<Quit>)
    @Query("DELETE FROM quit") suspend fun clearQuits()
    @Query("SELECT * FROM quit_event") suspend fun quitEvents(): List<QuitEvent>
    @Insert suspend fun insertQuitEvents(x: List<QuitEvent>)
    @Query("SELECT * FROM challenge") suspend fun challenges(): List<Challenge>
    @Insert suspend fun insertChallenges(x: List<Challenge>)
    @Query("DELETE FROM challenge") suspend fun clearChallenges()
    @Insert suspend fun insertRoutines(x: List<Routine>)
    @Query("DELETE FROM routine") suspend fun clearRoutines()
    @Insert suspend fun insertDayNotes(x: List<DayNote>)
    @Query("DELETE FROM day_note") suspend fun clearDayNotes()
    @Insert suspend fun insertFavorites(x: List<Favorite>)
    @Query("DELETE FROM favorite") suspend fun clearFavorites()
    @Insert suspend fun insertDebts(x: List<Debt>)
    @Query("DELETE FROM debt") suspend fun clearDebts()
    @Query("SELECT * FROM habit_entry") suspend fun entries(): List<HabitEntry>
    @Query("SELECT * FROM task_list") suspend fun lists(): List<TaskList>
    @Query("SELECT * FROM task ORDER BY parentId IS NOT NULL, id") suspend fun tasks(): List<Task>

    @Insert suspend fun insertWallets(x: List<Wallet>)
    @Insert suspend fun insertCategories(x: List<Category>)
    @Insert suspend fun insertTxns(x: List<Txn>)
    @Insert suspend fun insertRecurring(x: List<RecurringTxn>)
    @Insert suspend fun insertBudgets(x: List<Budget>)
    @Insert suspend fun insertGoals(x: List<LifeGoal>)
    @Insert suspend fun insertHabits(x: List<Habit>)
    @Insert suspend fun insertEntries(x: List<HabitEntry>)
    @Insert suspend fun insertLists(x: List<TaskList>)
    @Insert suspend fun insertTasks(x: List<Task>)

    @Query("DELETE FROM task") suspend fun clearTasks()
    @Query("DELETE FROM task_list") suspend fun clearLists()
    @Query("DELETE FROM habit_entry") suspend fun clearEntries()
    @Query("DELETE FROM habit") suspend fun clearHabits()
    @Query("DELETE FROM goal") suspend fun clearGoals()
    @Query("DELETE FROM budget") suspend fun clearBudgets()
    @Query("DELETE FROM recurring") suspend fun clearRecurring()
    @Query("DELETE FROM txn") suspend fun clearTxns()
    @Query("DELETE FROM category") suspend fun clearCategories()
    @Query("DELETE FROM wallet") suspend fun clearWallets()
}

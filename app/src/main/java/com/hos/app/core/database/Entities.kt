package com.hos.app.core.database

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

// ---------- Money ----------

object TxnType { const val EXPENSE = 0; const val INCOME = 1; const val TRANSFER = 2 }

/** Liquid = spendable any time, counted in the Home balance. Savings = put away for later, shown apart. */
object WalletKind { const val LIQUID = 0; const val SAVINGS = 1 }

@Immutable @Serializable
@Entity(tableName = "wallet")
data class Wallet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String = "wallet", // AppIcons key
    val color: Int = 0,
    val currency: String = "BDT",
    /** Manual conversion rate: 1 unit of this wallet's currency in the main currency. */
    val rateToMain: Double = 1.0,
    val initialMinor: Long = 0,
    val isArchived: Boolean = false,
    /** Hidden wallets are excluded from the Home total. */
    val isHidden: Boolean = false,
    val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "0") val kind: Int = WalletKind.LIQUID,
    /** Savings goal: target amount (minor units, wallet currency), optional deadline and Life Goal. */
    val goalMinor: Long? = null,
    val goalEpochDay: Long? = null,
    val goalId: Long? = null,
)

@Immutable @Serializable
@Entity(tableName = "category")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String,
    val color: Int = 0,
    /** [TxnType.EXPENSE] or [TxnType.INCOME]. */
    val type: Int,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
)

@Immutable @Serializable
@Entity(
    tableName = "txn",
    foreignKeys = [
        ForeignKey(Wallet::class, ["id"], ["walletId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Wallet::class, ["id"], ["toWalletId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("epochMillis"), Index("walletId"), Index("toWalletId"), Index("categoryId")],
)
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    /** Always positive; [type] carries the sign. */
    val amountMinor: Long,
    val walletId: Long,
    val toWalletId: Long? = null,
    /** Amount landing in [toWalletId] when currencies differ; null = same as [amountMinor]. */
    val toAmountMinor: Long? = null,
    val categoryId: Long? = null,
    val title: String = "",
    val note: String = "",
    /** Comma separated, no spaces around. */
    val tags: String = "",
    val epochMillis: Long,
    val recurringId: Long? = null,
    /** Receipt image in app storage (filesDir/receipts); not included in JSON backups. */
    val photoPath: String? = null,
    /** Records saved together by splitting one payment across categories share this id. */
    val splitGroup: Long? = null,
    /** Set on the transfer a habit check-in made as its savings reward. */
    val rewardHabitId: Long? = null,
    /** Life goal this money serves (e.g. gym fee -> Health). */
    val goalId: Long? = null,
    /** Expense recorded by completing a task with a cost. */
    val costTaskId: Long? = null,
    /** "Fun money" transfer earned by completing a task. */
    val rewardTaskId: Long? = null,
)

/** A saved record added again with one tap. */
@Immutable @Serializable
@Entity(
    tableName = "favorite",
    foreignKeys = [
        ForeignKey(Wallet::class, ["id"], ["walletId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Wallet::class, ["id"], ["toWalletId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("walletId"), Index("toWalletId"), Index("categoryId")],
)
data class Favorite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val amountMinor: Long,
    val walletId: Long,
    val toWalletId: Long? = null,
    val categoryId: Long? = null,
    val title: String = "",
    val tags: String = "",
    val sortOrder: Int = 0,
)

object PeriodUnit { const val DAY = 0; const val WEEK = 1; const val MONTH = 2; const val YEAR = 3 }

@Immutable @Serializable
@Entity(tableName = "recurring")
data class RecurringTxn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val amountMinor: Long,
    val walletId: Long,
    val toWalletId: Long? = null,
    val categoryId: Long? = null,
    val title: String = "",
    val note: String = "",
    val tags: String = "",
    val unit: Int = PeriodUnit.MONTH,
    val every: Int = 1,
    /** Next occurrence not yet generated. */
    val nextMillis: Long,
    val endMillis: Long? = null,
)

/** The occurrence after [millis], same time of day. */
fun RecurringTxn.occurrenceAfter(millis: Long): Long {
    val day = com.hos.app.core.time.Dates.dayOf(millis)
    return com.hos.app.core.time.Dates.startOfDay(com.hos.app.core.time.Dates.plus(day, unit, every.toLong())) +
        (millis - com.hos.app.core.time.Dates.startOfDay(day))
}

object BudgetType { const val EXPENSE = 0; const val SAVING = 1 }

@Immutable @Serializable
@Entity(tableName = "budget")
data class Budget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: Int = BudgetType.EXPENSE,
    val targetMinor: Long,
    val startEpochDay: Long,
    /** Only for one-off budgets ([unit] == null). */
    val endEpochDay: Long? = null,
    /** Null = one-off budget from start to end. */
    val unit: Int? = PeriodUnit.MONTH,
    val every: Int = 1,
    /** Comma separated ids; empty = all. */
    val categoryIds: String = "",
    val walletIds: String = "",
    val tags: String = "",
    val alertPercent: Int = 80,
    /** Highest alert level already sent for [lastAlertCycleStart]: 0 none, 1 warn, 2 over. */
    val lastAlertLevel: Int = 0,
    val lastAlertCycleStart: Long = Long.MIN_VALUE,
    val isArchived: Boolean = false,
    /** Repeating budgets: what was left (or overspent) last cycle is added to this cycle's limit. */
    @ColumnInfo(defaultValue = "0") val rollover: Boolean = false,
    /** Life goal this budget serves; shown on the goal page. */
    val goalId: Long? = null,
)

@Immutable @Serializable
@Entity(tableName = "debt", indices = [Index("settledAt")])
data class Debt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val person: String,
    val amountMinor: Long,
    /** true = I owe them (borrowed); false = they owe me (lent). */
    val iOwe: Boolean,
    val note: String = "",
    val dueEpochDay: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val settledAt: Long? = null,
    /** Paid back so far (partial repayments); settled once it reaches [amountMinor]. */
    @ColumnInfo(defaultValue = "0") val paidMinor: Long = 0,
) {
    val remainingMinor: Long get() = (amountMinor - paidMinor).coerceAtLeast(0)
}

/** A reusable checklist (e.g. morning routine); starting it creates today's task with these steps. */
@Immutable @Serializable
@Entity(tableName = "routine")
data class Routine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** One step per line. */
    val steps: String,
    val sortOrder: Int = 0,
)

// ---------- Goals / habits ----------

@Immutable @Serializable
@Entity(tableName = "goal")
data class LifeGoal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val why: String = "",
    val emoji: String = "target", // AppIcons key
    val color: Int = 0,
    val targetEpochDay: Long? = null,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
)

object HabitKind { const val YES_NO = 0; const val NUMERICAL = 1 }
object TargetType { const val AT_LEAST = 0; const val AT_MOST = 1 }

@Immutable @Serializable
@Entity(
    tableName = "habit",
    foreignKeys = [ForeignKey(LifeGoal::class, ["id"], ["goalId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("goalId")],
)
data class Habit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val name: String,
    val question: String = "",
    val color: Int = 0,
    val kind: Int = HabitKind.YES_NO,
    val targetType: Int = TargetType.AT_LEAST,
    val targetValue: Double = 0.0,
    val unit: String = "",
    /** Frequency = freqNum times in freqDen days (Loop model). */
    val freqNum: Int = 1,
    val freqDen: Int = 1,
    /** 1 = highest, 4 = lowest. */
    val priority: Int = 2,
    /** Minute of day; null = no reminder. */
    val reminderMinute: Int? = null,
    /** Bit 0 = Monday .. bit 6 = Sunday. */
    val reminderDays: Int = 127,
    val isArchived: Boolean = false,
    val position: Int = 0,
    /** Savings reward: each day the habit is done, move [rewardMinor] from one wallet to another. */
    val rewardMinor: Long? = null,
    val rewardFromWalletId: Long? = null,
    val rewardToWalletId: Long? = null,
    /** Habit stacking: when that habit is done, this one is suggested next. */
    val afterHabitId: Long? = null,
    /** Ticked automatically from money records; see [com.hos.app.core.habits.AutoRule]. */
    val autoRule: Int? = null,
    val autoCategoryId: Long? = null,
    val autoAmountMinor: Long? = null,
    /** [TimeOfDay] group for the Habits screen and its "Now" view. */
    @ColumnInfo(defaultValue = "0") val timeOfDay: Int = TimeOfDay.ANY,
    /** Remind at a prayer time ([com.hos.app.core.prayer.Prayer] index) plus [prayerOffset] minutes, instead of [reminderMinute]. */
    val prayer: Int? = null,
    @ColumnInfo(defaultValue = "0") val prayerOffset: Int = 0,
    /** Streak freezes in hand (earned one per 7-day streak, at most 3) and the day the last one was earned. */
    @ColumnInfo(defaultValue = "0") val freezes: Int = 0,
    @ColumnInfo(defaultValue = "0") val freezeEarnedDay: Long = 0,
    /** Days the habit is due, bit 0 = Monday .. bit 6 = Sunday; other days don't count against it. 127 = every day. */
    @ColumnInfo(defaultValue = "127") val scheduleDays: Int = 127,
)

object TimeOfDay { const val ANY = 0; const val MORNING = 1; const val AFTERNOON = 2; const val EVENING = 3; const val NIGHT = 4 }

/** A bad habit being quit: clean since [startMillis]; a relapse starts the count again. */
@Immutable @Serializable
@Entity(tableName = "quit")
data class Quit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startMillis: Long,
    /** What the habit used to cost per day (minor units), for "money saved". */
    val costPerDayMinor: Long = 0,
    /** Longest clean run so far, in millis. */
    val bestMillis: Long = 0,
    val relapses: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** The person's own reason for quitting, shown when a craving hits. */
    @ColumnInfo(defaultValue = "") val reason: String = "",
    /** Of the current run's savings, how much was already moved into a savings wallet. */
    @ColumnInfo(defaultValue = "0") val movedMinor: Long = 0,
)

object QuitEventKind { const val URGE = 0; const val SLIP = 1 }

/**
 * Quit tracker log. An urge has [intensity] 1..5, [feeling] and [place]. A slip keeps the tracker's state before it
 * ([prevStartMillis], [prevBestMillis], [prevMovedMinor]) so a slip logged by mistake can be undone.
 */
@Immutable @Serializable
@Entity(
    tableName = "quit_event",
    foreignKeys = [ForeignKey(Quit::class, ["id"], ["quitId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("quitId")],
)
data class QuitEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val quitId: Long,
    val atMillis: Long,
    val kind: Int = QuitEventKind.URGE,
    val intensity: Int = 0,
    val feeling: String = "",
    val place: String = "",
    val prevStartMillis: Long = 0,
    val prevBestMillis: Long = 0,
    val prevMovedMinor: Long = 0,
)

object ChallengeKind { const val DAYS = 0; const val TOTAL = 1 }

/** "30 days of walking" ([ChallengeKind.DAYS]) or "read 1000 pages" ([ChallengeKind.TOTAL]) for one habit between two days. */
@Immutable @Serializable
@Entity(tableName = "challenge")
data class Challenge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val habitId: Long,
    val kind: Int = ChallengeKind.DAYS,
    /** Days to complete, or the total (habit units) to reach. */
    val target: Double,
    val startDay: Long,
    val endDay: Long,
    val completedAt: Long? = null,
)

/** Daily check-in: mood 1 (bad) .. 5 (great), 0 = not set, plus an optional note. */
@Immutable @Serializable
@Entity(tableName = "day_note")
data class DayNote(
    @PrimaryKey val epochDay: Long,
    val mood: Int = 0,
    val note: String = "",
)

object EntryValue {
    const val UNKNOWN = -1
    const val NO = 0
    const val YES_AUTO = 1
    const val YES_MANUAL = 2
    const val SKIP = 3
}

@Immutable @Serializable
@Entity(
    tableName = "habit_entry",
    primaryKeys = ["habitId", "epochDay"],
    foreignKeys = [ForeignKey(Habit::class, ["id"], ["habitId"], onDelete = ForeignKey.CASCADE)],
)
data class HabitEntry(
    val habitId: Long,
    val epochDay: Long,
    /** Yes/no: [EntryValue]. Numerical: amount × 1000. */
    val value: Int,
    val notes: String = "",
    /** When it was marked (for "usually done at"); null for older entries. */
    val at: Long? = null,
)

// ---------- Tasks ----------

@Immutable @Serializable
@Entity(tableName = "task_list")
data class TaskList(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val emoji: String = "list", // AppIcons key
    val color: Int = 0,
    val sortOrder: Int = 0,
    /** Lists with a deadline act as projects (progress bar, days left). */
    val deadlineEpochDay: Long? = null,
)

@Immutable @Serializable
@Entity(
    tableName = "task",
    foreignKeys = [
        ForeignKey(Habit::class, ["id"], ["habitId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(Task::class, ["id"], ["parentId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(TaskList::class, ["id"], ["listId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("dueEpochDay"), Index("completedAt"), Index("habitId"), Index("parentId"), Index("listId")],
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    /** 1 = highest (P1), 4 = none. */
    val priority: Int = 4,
    val dueEpochDay: Long? = null,
    val dueMinute: Int? = null,
    /** Hidden from Today, Inbox and Home until this day; null = available now. */
    val startEpochDay: Long? = null,
    val habitId: Long? = null,
    val parentId: Long? = null,
    val listId: Long? = null,
    val tags: String = "",
    /** [PeriodUnit] or null = not repeating. */
    val repeatUnit: Int? = null,
    val repeatEvery: Int = 1,
    val repeatFromCompletion: Boolean = false,
    val remindAtMillis: Long? = null,
    val estimateMinutes: Int? = null,
    /** Logged by the focus timer. */
    @ColumnInfo(defaultValue = "0") val spentMinutes: Int = 0,
    /** Cost: completing the task records this expense (category / wallet optional). */
    val costMinor: Long? = null,
    val costCategoryId: Long? = null,
    val costWalletId: Long? = null,
    /** Can't start until that task is done (projects). */
    val blockedById: Long? = null,
    /** Parked idea: kept out of Today/Upcoming until brought in. */
    @ColumnInfo(defaultValue = "0") val someday: Boolean = false,
    val completedAt: Long? = null,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

// ---------- Query rows ----------

@Immutable
data class TxnRow(
    @Embedded val txn: Txn,
    val catName: String?,
    val catEmoji: String?,
    val catColor: Int?,
    val walletName: String,
    val walletRate: Double,
    val toWalletName: String?,
)

data class WalletDelta(val walletId: Long, val delta: Long)

/**
 * Change counter per habit, bumped by SQLite triggers on every habit_entry write (see [HabitRevTriggers]).
 * Derived, not user data: lets habit stats re-read only the habits that changed. Not in backups.
 */
@Entity(tableName = "habit_rev")
data class HabitRev(
    @PrimaryKey val habitId: Long,
    @ColumnInfo(defaultValue = "0") val rev: Long = 0,
)

@Immutable
data class WalletBalance(
    @Embedded val wallet: Wallet,
    val balance: Long,
)

/** Sum of visible, unarchived wallets of [kind], converted to the main currency. */
fun List<WalletBalance>.totalOf(kind: Int): Long =
    filter { it.wallet.kind == kind && !it.wallet.isHidden && !it.wallet.isArchived }
        .sumOf { kotlin.math.round(it.balance * it.wallet.rateToMain).toLong() }

data class MonthTotals(val income: Long, val expense: Long)

@Immutable
data class TaskRow(
    @Embedded val task: Task,
    val habitName: String?,
    val listName: String?,
    val subtaskCount: Int,
    val subtaskDone: Int,
    /** Title of the unfinished task this one waits on, if any. */
    val blockedBy: String? = null,
    /** Life goal through the linked habit. */
    val goalId: Long? = null,
)

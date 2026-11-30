package com.hos.app.core.backup

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRetentionTest {
    @Test fun keepsLastSevenDaysAndFirstOfEachOfSixMonths() {
        val start = LocalDate.of(2026, 1, 1)
        val dates = (0L until 330).map { start.plusDays(it).toString() } // 1 Jan to 26 Nov
        val kept = retainedDates(dates)
        assertEquals((0L until 7).map { LocalDate.of(2026, 11, 26).minusDays(it).toString() }.toSet() +
            setOf("2026-11-01", "2026-10-01", "2026-09-01", "2026-08-01", "2026-07-01", "2026-06-01"), kept)
    }

    @Test fun fewFilesAreAllKept() {
        assertEquals(setOf("2026-11-01", "2026-11-03"), retainedDates(listOf("2026-11-03", "2026-11-01", "2026-11-03")))
    }

    @Test fun findsDateInFileNames() {
        assertEquals("2026-11-28", dateIn("hos-2026-11-28.json"))
        assertEquals("2026-11-28", dateIn("hos-auto-2026-11-28-1764300000000.hosbackup"))
        assertNull(dateIn("notes.json"))
    }

    @Test fun emptyDatabaseHasNoData() {
        val empty = BackupFile(createdAt = 0, wallets = emptyList(), categories = emptyList(), txns = emptyList(), recurring = emptyList(),
            budgets = emptyList(), goals = emptyList(), habits = emptyList(), entries = emptyList(), lists = emptyList(), tasks = emptyList())
        assertTrue(!empty.hasData())
        assertTrue(empty.copy(dayNotes = listOf(com.hos.app.core.database.DayNote(1, 3, ""))).hasData())
    }
}

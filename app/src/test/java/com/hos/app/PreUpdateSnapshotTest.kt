package com.hos.app

import com.hos.app.core.backup.PreUpdateSnapshot
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PreUpdateSnapshotTest {
    private fun snapshots(root: File) = root.listFiles { f -> f.isDirectory }!!.toList()

    @Test fun copiesOnlyWhenVersionChanges() {
        val tmp = Files.createTempDirectory("snap").toFile()
        val db = File(tmp, "hos.db").apply { writeText("v1-data") }
        File(tmp, "hos.db-wal").writeText("wal")
        val root = File(tmp, "pre-update")

        PreUpdateSnapshot.run(db, root, versionCode = 1)
        assertEquals(1, snapshots(root).size) // first version with the check: copy anyway
        PreUpdateSnapshot.run(db, root, versionCode = 1)
        assertEquals(1, snapshots(root).size) // same version: no copy

        PreUpdateSnapshot.run(db, root, versionCode = 2)
        val latest = snapshots(root).single { it.name.startsWith("v1-to-v2") }
        assertEquals("v1-data", File(latest, "hos.db").readText())
        assertTrue(File(latest, "hos.db-wal").exists())

        Thread.sleep(20)
        PreUpdateSnapshot.run(db, root, versionCode = 3)
        assertEquals(2, snapshots(root).size) // keeps newest 2
        tmp.deleteRecursively()
    }

    @Test fun freshInstallWritesMarkerOnly() {
        val tmp = Files.createTempDirectory("snap").toFile()
        val root = File(tmp, "pre-update")
        PreUpdateSnapshot.run(File(tmp, "hos.db"), root, versionCode = 5)
        assertEquals("5", File(root, "last_version_code").readText())
        assertEquals(0, snapshots(root).size)
        tmp.deleteRecursively()
    }
}

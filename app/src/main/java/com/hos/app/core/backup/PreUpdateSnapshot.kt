package com.hos.app.core.backup

import java.io.File

/**
 * Copies the raw database files the first time a new app version starts, before Room opens the
 * database and runs migrations. If a migration loses or mangles data, the copy still holds the
 * old-schema database, which a fixed version can open (Room migrates it) and restore from.
 */
object PreUpdateSnapshot {
    private val SUFFIXES = listOf("", "-wal", "-shm")

    /** Not part of Android cloud backup: a copy of the database would double its size there. */
    fun root(context: android.content.Context) = File(context.noBackupFilesDir, "pre-update")

    /**
     * Must run before anything opens [db]: with no connection open, copying the main file plus its
     * WAL and SHM files gives a consistent database. Keeps the newest [keep] snapshots.
     * Never throws: a failed copy must not stop the app from starting.
     */
    fun run(db: File, root: File, versionCode: Int, keep: Int = 2) {
        val marker = File(root, "last_version_code")
        val last = runCatching { marker.readText().trim().toInt() }.getOrNull()
        if (last == versionCode) return
        runCatching {
            root.mkdirs()
            // last == null: fresh install, or the first version that has this check.
            if (db.exists()) {
                val dir = File(root, "v${last ?: "unknown"}-to-v$versionCode-${System.currentTimeMillis()}")
                try {
                    dir.mkdirs()
                    SUFFIXES.map { File(db.path + it) }.filter { it.exists() }.forEach { it.copyTo(File(dir, it.name), overwrite = true) }
                } catch (e: Exception) {
                    dir.deleteRecursively()
                    throw e
                }
                root.listFiles { f -> f.isDirectory && f.name.startsWith("v") }
                    ?.sortedByDescending { it.lastModified() }?.drop(keep)?.forEach { it.deleteRecursively() }
            }
        }
        runCatching { marker.writeText(versionCode.toString()) }
    }
}

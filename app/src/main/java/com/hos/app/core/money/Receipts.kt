package com.hos.app.core.money

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Receipt photos live in filesDir/receipts; a Txn stores only the file name. */
object Receipts {
    private fun dir(context: Context) = File(context.filesDir, "receipts").apply { mkdirs() }

    fun file(context: Context, name: String) = File(dir(context), name)

    fun newName() = "r-${System.currentTimeMillis()}.jpg"

    /** content:// URI the camera app can write to. */
    fun uriFor(context: Context, name: String): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file(context, name))

    /** Copies a picked image into app storage; returns its name. */
    suspend fun copyFrom(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val name = newName()
        context.contentResolver.openInputStream(uri)?.use { input -> file(context, name).outputStream().use { input.copyTo(it) } }
            ?: error("Could not open image")
        name
    }

    /** Decodes at roughly [maxPx] on the longest side so big camera photos don't blow memory. */
    suspend fun load(context: Context, name: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val f = file(context, name)
        if (!f.exists()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    /** Deletes photos no record points to (deleted records, discarded edits, restores). */
    suspend fun cleanup(context: Context, inUse: Collection<String>) = withContext(Dispatchers.IO) {
        val keep = inUse.toHashSet()
        dir(context).listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }
}

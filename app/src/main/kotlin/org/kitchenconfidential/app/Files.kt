// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Photos, and handing files to other apps. */
object Files {
    fun newPhoto(store: Store): File {
        store.photos.mkdirs()
        return File(store.photos, UUID.randomUUID().toString().take(12) + ".jpg")
    }

    fun uri(app: Context, f: File): Uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)

    /** Camera photos are 3 to 10 MB; a kitchen shelf reads fine at a tenth of that. */
    suspend fun shrink(app: Context, f: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val b = Pictures.load(app, f.path, 1200) ?: return@withContext false
            val side = maxOf(b.width, b.height)
            val s = if (side <= 1800) b else Bitmap.createScaledBitmap(b, b.width * 1800 / side, b.height * 1800 / side, true)
            val tmp = File(f.path + ".new")
            tmp.outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            tmp.renameTo(f)
        } catch (e: Exception) {
            Logs.error("a photo", e)
            f.length() > 0
        }
    }

    /** Copies a picture that was picked into the app's own photos. */
    suspend fun keep(store: Store, from: Uri): File? = withContext(Dispatchers.IO) {
        try {
            val f = newPhoto(store)
            store.app.contentResolver.openInputStream(from)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            if (shrink(store.app, f)) f else { f.delete(); null }
        } catch (e: Exception) {
            Logs.error("a picture", e)
            null
        }
    }

    class Read(val name: String, val bytes: ByteArray) {
        val text: String get() = String(bytes)
        val zip: Boolean get() = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
    }

    suspend fun read(app: Context, from: Uri): Read? = withContext(Dispatchers.IO) {
        try {
            val name = app.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: from.lastPathSegment ?: "file"
            app.contentResolver.openInputStream(from)?.use { s ->
                val b = s.readNBytesUpTo(80_000_000)
                Read(name, b)
            }
        } catch (e: Exception) {
            Logs.error("opening a file", e)
            null
        }
    }

    private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val b = ByteArray(32_768)
        while (out.size() < max) { val n = read(b); if (n < 0) break; out.write(b, 0, n) }
        return out.toByteArray()
    }

    fun write(app: Context, to: Uri, text: String): Boolean = try {
        app.contentResolver.openOutputStream(to, "wt")?.use { it.write(text.toByteArray()) } != null
    } catch (e: Exception) {
        Logs.error("writing a file", e)
        false
    }

    fun shareText(app: Context, text: String, title: String) = send(app, Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, title), title)

    fun shareFile(app: Context, name: String, text: String, type: String = "text/plain") {
        val dir = File(app.cacheDir, "share")
        dir.deleteRecursively()
        dir.mkdirs()
        val f = File(dir, name)
        f.writeText(text)
        val u = uri(app, f)
        val i = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, u).putExtra(Intent.EXTRA_SUBJECT, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(name, u)
        send(app, i, name)
    }

    private fun send(app: Context, i: Intent, title: String) = open(app, Intent.createChooser(i, title))

    fun openPage(app: Context, url: String) = open(app, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun open(app: Context, i: Intent) {
        try { app.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) { Logs.add("error", "Nothing on this phone opens that: $e") }
    }
}

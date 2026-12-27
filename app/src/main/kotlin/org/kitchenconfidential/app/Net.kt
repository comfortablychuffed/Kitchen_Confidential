// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** The few things the app fetches: recipes, recipe pictures, and barcodes that aren't on the phone. */
object Net {
    private val agent = "KitchenConfidential/${BuildConfig.VERSION_NAME} (Android; +https://github.com/comfortablychuffed/Kitchen_Confidential)"

    class Refused(val code: Int, url: String) : IOException("HTTP $code from $url")

    fun esc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun get(url: String, max: Int = 12_000_000): ByteArray {
        if (!url.startsWith("https://")) throw IOException("not a secure address: $url")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 25_000
            c.setRequestProperty("User-Agent", agent)
            if (c.responseCode !in 200..299) throw Refused(c.responseCode, url)
            val out = ByteArrayOutputStream()
            c.inputStream.use { s ->
                val b = ByteArray(16_384)
                while (true) {
                    val n = s.read(b)
                    if (n < 0) break
                    out.write(b, 0, n)
                    if (out.size() > max) throw IOException("too large: $url")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    /** For people: why something couldn't be fetched. */
    fun why(e: Throwable): String = when {
        e is Refused && e.code == 404 -> "It isn't there any more."
        e is Refused && e.code == 429 -> "Too many requests just now. Try again in a minute."
        e is Refused -> "The site didn't answer properly (${e.code})."
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "No connection. Check that the phone is online."
        e is java.net.SocketTimeoutException -> "The site took too long to answer."
        else -> "That couldn't be fetched. It's in the error log."
    }
}

/** Pictures, from the phone or the web, sized for where they're shown. */
object Pictures {
    private val memory = object : LruCache<String, Bitmap>(40 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024 + 1
    }
    private val failed = HashSet<String>()
    private val few = Semaphore(4)

    fun ready(src: String, px: Int): Bitmap? = memory.get("$px $src")

    suspend fun load(app: Context, src: String, px: Int): Bitmap? {
        ready(src, px)?.let { return it }
        if (src in failed) return null
        return withContext(Dispatchers.IO) {
            few.withPermit {
                try {
                    val f = if (src.startsWith("http")) fetched(app, src) else File(src)
                    decode(f, px)?.also { memory.put("$px $src", it) }
                } catch (e: Exception) {
                    synchronized(failed) { if (src.startsWith("http")) failed.add(src) }
                    null
                } catch (e: OutOfMemoryError) {
                    memory.evictAll()
                    null
                }
            }
        }
    }

    private fun fetched(app: Context, url: String): File {
        val dir = File(app.cacheDir, "pictures")
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val f = File(dir, name)
        if (!f.exists()) {
            dir.mkdirs()
            val tmp = File(dir, "$name.new")
            tmp.writeBytes(Net.get(url.replaceFirst("http://", "https://")))
            tmp.renameTo(f)
        } else f.setLastModified(System.currentTimeMillis())
        return f
    }

    private fun decode(f: File, px: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 28) {
            // Turns photos the right way up by itself.
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
                val s = maxOf(1, minOf(info.size.width, info.size.height) / px)
                d.setTargetSampleSize(s)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = maxOf(1, minOf(o.outWidth, o.outHeight) / px) })
    }

    /** Keeps the fetched pictures under 80 MB: the ones not seen for longest go. */
    fun trim(app: Context) {
        val l = File(app.cacheDir, "pictures").listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var sum = 0L
        for (f in l) { sum += f.length(); if (sum > 80_000_000) f.delete() }
    }
}

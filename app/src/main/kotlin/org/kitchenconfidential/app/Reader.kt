// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.kitchenconfidential.core.Piece
import org.kitchenconfidential.core.Receipts

/**
 * Reads the text of receipts out of photos, screenshots and PDFs. All of it happens on the phone
 * (ML Kit). What comes back is lines, with a name and its price on the same one.
 */
object Reader {
    private const val SIDE = 3600

    /** Copies what was picked or shared first: some apps only let it be read once, and a PDF has to be a file. */
    private suspend fun <T> copied(app: Context, from: Uri, then: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        val f = File.createTempFile("read", null, app.cacheDir)
        try {
            (app.contentResolver.openInputStream(from) ?: throw IOException("can't open $from")).use { i -> f.outputStream().use { i.copyTo(it) } }
            then(f)
        } finally {
            f.delete()
        }
    }

    suspend fun picture(app: Context, from: Uri): List<String> = copied(app, from) { picture(it) }

    suspend fun picture(f: File): List<String> = withContext(Dispatchers.Default) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) throw IOException("not a picture")
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            // A scrolling screenshot is one very tall picture: made small enough to read at once, its letters would be gone.
            if (o.outHeight > SIDE && o.outHeight > o.outWidth * 2.6) tall(reader, o.outWidth, o.outHeight) { r -> part(f, r) }
            else {
                val (b, turn) = whole(f)
                val tilts = ArrayList<Double>()
                val found = pieces(reader.read(InputImage.fromBitmap(b, turn)), 0, tilts)
                b.recycle()
                Receipts.lines(found, middle(tilts))
            }
        } finally {
            reader.close()
        }
    }

    /** Each page of a PDF, drawn and read. Order pages printed to PDF and stores' own receipts both come out well. */
    suspend fun pdf(app: Context, from: Uri, onPage: (Int, Int) -> Unit = { _, _ -> }): List<List<String>> = copied(app, from) { pdf(it, onPage) }

    suspend fun pdf(f: File, onPage: (Int, Int) -> Unit = { _, _ -> }): List<List<String>> = withContext(Dispatchers.Default) {
        val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val out = ArrayList<List<String>>()
        try {
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { doc ->
                    val pages = min(doc.pageCount, 25)
                    for (i in 0 until pages) {
                        onPage(i + 1, pages)
                        doc.openPage(i).use { p ->
                            val scale = (1700f / p.width).coerceIn(1f, 6f)
                            val w = (p.width * scale).toInt()
                            val h = (p.height * scale).toInt()
                            fun draw(r: Rect): Bitmap {
                                val b = Bitmap.createBitmap(r.width(), r.height(), Bitmap.Config.ARGB_8888)
                                b.eraseColor(Color.WHITE)
                                p.render(b, null, Matrix().apply { setScale(scale, scale); postTranslate(-r.left.toFloat(), -r.top.toFloat()) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                return b
                            }
                            out.add(tall(reader, w, h) { draw(it) })
                        }
                    }
                }
            }
        } finally {
            reader.close()
        }
        out
    }

    /** Reads a tall picture in strips that overlap a little. */
    private suspend fun tall(reader: TextRecognizer, w: Int, h: Int, part: (Rect) -> Bitmap): List<String> {
        val high = max(1600, w * 2)
        val lap = max(120, w / 8)
        val all = ArrayList<Piece>()
        val tilts = ArrayList<Double>()
        var top = 0
        while (true) {
            val r = Rect(0, top, w, min(h, top + high))
            val b = part(r)
            val t = reader.read(InputImage.fromBitmap(b, 0))
            b.recycle()
            for (p in pieces(t, top, tilts)) {
                // A line the cut goes through is read whole in the other strip.
                if (r.bottom < h && p.y + p.height / 2 > r.bottom - 10) continue
                if (top > 0 && p.y - p.height / 2 < top + 10) continue
                if (all.none { abs(it.y - p.y) < min(it.height, p.height) / 2 && min(it.right, p.right) - max(it.left, p.left) > 0.5 * min(it.right - it.left, p.right - p.left) }) all.add(p)
            }
            if (r.bottom >= h) break
            top = r.bottom - lap
        }
        return Receipts.lines(all, middle(tilts))
    }

    private fun pieces(t: Text, dy: Int, tilts: MutableList<Double>): List<Piece> = t.textBlocks.flatMap { it.lines }.mapNotNull { l ->
        val box = l.boundingBox ?: return@mapNotNull null
        val c = l.cornerPoints
        var y = box.exactCenterY().toDouble()
        var high = box.height().toDouble()
        if (c != null && c.size == 4) {
            // The corners of a leaning line say more than the upright box around it.
            y = c.sumOf { it.y } / 4.0
            high = (abs(c[3].y - c[0].y) + abs(c[2].y - c[1].y)) / 2.0
            if (l.text.length >= 6 && c[1].x - c[0].x > box.height()) tilts.add(atan2((c[1].y - c[0].y).toDouble(), (c[1].x - c[0].x).toDouble()))
        }
        Piece(l.text, box.left.toDouble(), y + dy, box.right.toDouble(), high.coerceAtLeast(6.0))
    }

    private fun middle(l: List<Double>): Double = if (l.isEmpty()) 0.0 else l.sorted()[l.size / 2].takeIf { abs(it) < 0.35 } ?: 0.0

    private suspend fun TextRecognizer.read(image: InputImage): Text = suspendCancellableCoroutine { c ->
        process(image).addOnSuccessListener { c.resume(it) }.addOnFailureListener { c.resumeWithException(it) }
    }

    @Suppress("DEPRECATION")
    private fun part(f: File, r: Rect): Bitmap {
        val d = BitmapRegionDecoder.newInstance(f.path, false) ?: throw IOException("can't read a part of the picture")
        try {
            return d.decodeRegion(r, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: throw IOException("can't read a part of the picture")
        } finally {
            d.recycle()
        }
    }

    /** The picture at a size that's good to read, and how far it still has to be turned. */
    private fun whole(f: File): Pair<Bitmap, Int> {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
            val side = max(info.size.width, info.size.height)
            if (side > SIDE) d.setTargetSize(info.size.width * SIDE / side, info.size.height * SIDE / side)
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        } to 0
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = max(1, max(o.outWidth, o.outHeight) / SIDE) }) ?: throw IOException("not a picture")
        val turn = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) { ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0 }
        return b to turn
    }
}

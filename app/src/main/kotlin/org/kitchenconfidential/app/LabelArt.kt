// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.provider.MediaStore
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.kitchenconfidential.core.*

/**
 * Draws labels at print quality, 300 dots to the inch: the code for this app, and the same in
 * words for people. Only black on white, so a label printer that knows no gray prints them too.
 */
object LabelArt {
    private const val DPI = 300
    private const val PT = DPI / 72f

    fun draw(app: Context, l: Label, size: LabelSize): Bitmap {
        val w = (size.wide * DPI).toInt()
        val h = (size.high * DPI).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.WHITE)
        val small = size == LabelSize.SMALL
        val m = (DPI * 0.08f).toInt()
        val side = when (size) { LabelSize.SMALL -> h - 2 * m; LabelSize.MEDIUM -> (DPI * 1.2f).toInt(); LabelSize.LARGE -> (DPI * 1.7f).toInt() }
        code(c, l.text(), m.toFloat(), m.toFloat(), side, small)

        val x = m + side + (DPI * (if (small) 0.05f else 0.1f)).toInt()
        val wide = w - x - m
        val head = ResourcesCompat.getFont(app, R.font.barlow_condensed_semibold) ?: Typeface.DEFAULT_BOLD
        val (big, least, text) = when (size) { LabelSize.SMALL -> Triple(16f, 9f, 7.5f); LabelSize.MEDIUM -> Triple(24f, 12f, 11f); LabelSize.LARGE -> Triple(34f, 16f, 15f) }
        val facts = listOfNotNull(
            l.made?.let { (if (l.meal) "Made " else "Packed ") + date(it) } to false, l.useBy?.let { "Use by " + date(it) } to true,
            listOfNotNull(l.amt?.show()?.ifEmpty { null }, if (l.frozen) "frozen" else null).joinToString(", ").ifEmpty { null } to false,
        ).filter { it.first != null }.map { (t, bold) -> fit(t!!, if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT, wide, Int.MAX_VALUE, 1, text, 5.5f) }
        val gap = DPI / 60
        val below = facts.sumOf { it.height + gap }
        val name = fit(l.name, head, wide, side - below - gap, if (small) 3 else 4, big, least)
        var y = m
        y = put(c, name, x, y) + gap
        for (f in facts) y = put(c, f, x, y) + gap
        // Under the code, all the way across: what's in it. A small label has no room; there it's only in the code.
        val from = maxOf(y, m + side) + DPI / 25
        if (!small && l.with.isNotEmpty() && h - m - from > DPI / 8) put(c, fit("With " + l.with.joinToString(", "), Typeface.DEFAULT, w - 2 * m, h - m - from, 20, text - 1, 6f), m, from)
        return b
    }

    private val day = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    private fun date(d: Int) = Days.date(d).format(day)

    private fun put(c: Canvas, l: StaticLayout, x: Int, y: Int): Int {
        c.save()
        c.translate(x.toFloat(), y.toFloat())
        l.draw(c)
        c.restore()
        return y + l.height
    }

    /** The text as large as it goes in this space; at the smallest size it's cut off with dots. */
    private fun fit(text: String, face: Typeface, wide: Int, high: Int, lines: Int, from: Float, to: Float): StaticLayout {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; color = Color.BLACK }
        val words = text.split(Regex("\\s+"))
        var pt = from
        while (true) {
            p.textSize = pt * PT
            val l = StaticLayout.Builder.obtain(text, 0, text.length, p, wide).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
            val whole = l.lineCount == 0 || l.getEllipsisCount(l.lineCount - 1) == 0
            if (pt <= to || (whole && l.height <= high && words.all { p.measureText(it) <= wide })) return l
            pt -= 0.5f
        }
    }

    /** A small label's code trades some of its spare information for bigger squares. */
    private fun code(c: Canvas, text: String, x: Float, y: Float, side: Int, small: Boolean) {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to if (small) ErrorCorrectionLevel.L else ErrorCorrectionLevel.M))
        val one = (side / m.width).coerceAtLeast(1)
        val at = (side - one * m.width) / 2f
        val p = Paint().apply { color = Color.BLACK; isAntiAlias = false }
        for (j in 0 until m.height) for (i in 0 until m.width) if (m.get(i, j)) c.drawRect(x + at + i * one, y + at + j * one, x + at + (i + 1) * one, y + at + (j + 1) * one, p)
    }

    fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    /** US Letter pages with the labels at their real size, and a dashed line around each to cut along. */
    fun pdf(labels: List<Bitmap>, size: LabelSize): ByteArray {
        val doc = PdfDocument()
        try {
            val edge = 36f
            val gap = 14f
            val w = (size.wide * 72).toFloat()
            val h = (size.high * 72).toFloat()
            val across = ((612 - 2 * edge + gap) / (w + gap)).toInt()
            val down = ((792 - 2 * edge + gap) / (h + gap)).toInt()
            val line = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 0.5f; color = Color.GRAY; pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f) }
            val soft = Paint(Paint.FILTER_BITMAP_FLAG)
            labels.chunked(across * down).forEachIndexed { n, l ->
                val p = doc.startPage(PdfDocument.PageInfo.Builder(612, 792, n + 1).create())
                l.forEachIndexed { i, b ->
                    val r = RectF(0f, 0f, w, h).apply { offset(edge + (i % across) * (w + gap), edge + (i / across) * (h + gap)) }
                    p.canvas.drawBitmap(b, null, r, soft)
                    p.canvas.drawRect(r, line)
                }
                doc.finishPage(p)
            }
            return ByteArrayOutputStream().also { doc.writeTo(it) }.toByteArray()
        } finally {
            doc.close()
        }
    }

    /** From Android 10 on, an app may add pictures to the phone's photos without asking for all of them. */
    val canSave: Boolean get() = Build.VERSION.SDK_INT >= 29

    fun toPhotos(app: Context, files: List<Pair<String, ByteArray>>): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            files.all { (name, bytes) ->
                val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "image/png"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Kitchen Confidential") }
                val to = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                to != null && app.contentResolver.openOutputStream(to)?.use { it.write(bytes) } != null
            }
        } catch (e: Exception) {
            Logs.error("saving a label", e)
            false
        }
    }
}

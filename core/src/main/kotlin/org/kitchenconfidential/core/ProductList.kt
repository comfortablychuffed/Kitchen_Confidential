// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * The USDA's list of packaged foods, made small enough to ship in the app: sorted by barcode and
 * packed 128 at a time, so looking one up unpacks a few kilobytes and nothing has to be copied
 * out of the app first. `read` gives `n` bytes from a place in the file.
 */
class ProductList(private val read: (Long, Int) -> ByteArray) {
    /** `usda` is the product's number at the USDA, where its nutrition facts can be found later. */
    data class Row(val code: String, val name: String, val brand: String, val size: String, val shelf: String, val usda: Long) {
        fun product(book: FoodBook): Product = Product(name, brand.ifEmpty { null }, Amt.parse(size), shelf, book.product(name, shelf)?.key, "From the USDA's list", usda)
    }

    val date: String
    val count: Int
    private val shelves: List<String>
    private val first: LongArray
    private val at: IntArray
    private val base: Long

    init {
        val start = DataInputStream(ByteArrayInputStream(read(0, 12)))
        require(start.readInt() == MAGIC) { "not a product list" }
        val packed = start.readInt()
        val full = start.readInt()
        val head = DataInputStream(ByteArrayInputStream(inflate(read(12, packed), full)))
        date = head.readUTF()
        count = head.readInt()
        shelves = List(head.readInt()) { head.readUTF() }
        val blocks = head.readInt()
        first = LongArray(blocks) { head.readLong() }
        at = IntArray(blocks + 1) { head.readInt() }
        base = 12L + packed
    }

    fun find(code: String): Row? {
        val want = key(code) ?: return null
        var i = first.binarySearch(want)
        if (i < 0) i = -i - 2
        if (i < 0) return null
        val text = String(inflate(read(base + at[i], at[i + 1] - at[i]), 8192), Charsets.UTF_8)
        var k = 0L
        for (l in text.split('\n')) {
            val p = l.split('\t')
            if (p.size < 6) continue
            k += p[0].toLong()
            if (k == want) return Row(code, p[1], p[2], p[3], shelves.getOrElse(p[4].toInt()) { "" }, p[5].toLong())
            if (k > want) return null
        }
        return null
    }

    companion object {
        private const val MAGIC = 0x4B435031 // "KCP1"
        private const val BLOCK = 128

        /** A barcode as a number; an 8-digit EAN isn't the same as a 12-digit one that starts 0000. */
        fun key(code: String): Long? = code.toLongOrNull()?.let { it * 2 + (if (code.length == 8) 1 else 0) }

        private fun inflate(b: ByteArray, about: Int): ByteArray {
            val out = ByteArrayOutputStream(about.coerceIn(64, 16_000_000))
            InflaterInputStream(ByteArrayInputStream(b)).use { it.copyTo(out) }
            return out.toByteArray()
        }

        private fun deflate(b: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(b.size / 2)
            DeflaterOutputStream(out, Deflater(Deflater.BEST_COMPRESSION)).use { it.write(b) }
            return out.toByteArray()
        }

        /** Used by tools/, when the app is built. */
        fun write(out: OutputStream, date: String, rows: List<Row>) {
            val sorted = rows.mapNotNull { r -> key(r.code)?.let { it to r } }.sortedBy { it.first }.distinctBy { it.first }
            val shelves = sorted.map { it.second.shelf }.distinct().sorted()
            val shelfAt = shelves.withIndex().associate { it.value to it.index }
            val body = ByteArrayOutputStream()
            val first = ArrayList<Long>()
            val at = ArrayList<Int>()
            fun one(s: String) = s.replace(Regex("[\\t\\n\\r]+"), " ").trim()
            for (block in sorted.chunked(BLOCK)) {
                first.add(block[0].first)
                at.add(body.size())
                var last = 0L
                val text = block.joinToString("\n") { (k, r) -> "${k - last}\t${one(r.name)}\t${one(r.brand)}\t${one(r.size)}\t${shelfAt[r.shelf]}\t${r.usda}".also { last = k } }
                body.write(deflate(text.toByteArray()))
            }
            at.add(body.size())
            val head = ByteArrayOutputStream()
            DataOutputStream(head).use { d ->
                d.writeUTF(date)
                d.writeInt(sorted.size)
                d.writeInt(shelves.size)
                shelves.forEach { d.writeUTF(it) }
                d.writeInt(first.size)
                first.forEach { d.writeLong(it) }
                at.forEach { d.writeInt(it) }
            }
            val packed = deflate(head.toByteArray())
            DataOutputStream(out.buffered()).use { d ->
                d.writeInt(MAGIC)
                d.writeInt(packed.size)
                d.writeInt(head.size())
                d.write(packed)
                body.writeTo(d)
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-only
//
// Makes the product list: reads the USDA's branded foods (the zip named in
// scripts/data/sources.json, 3 GB unpacked), keeps the newest entry for each barcode, and writes
// what the app needs to know when it's scanned:
//   Products <zip> <date> <out file>

import java.io.File
import java.io.Reader
import java.util.zip.ZipFile
import org.kitchenconfidential.core.*

fun main(args: Array<String>) {
    val (zip, date, out) = args
    ZipFile(zip).use { z -> Products(z).make(date, File(out)) }
}

private class Products(private val zip: ZipFile) {
    private class Best(val id: Long, val day: String, val brand: String, val size: String, val shelf: String)

    private fun <T> csv(name: String, use: (Sequence<List<String>>) -> T): T {
        val e = zip.entries().asSequence().first { it.name.substringAfterLast('/') == name }
        return zip.getInputStream(e).bufferedReader(Charsets.UTF_8).use { use(rows(it)) }
    }

    fun make(date: String, out: File) {
        val best = HashMap<String, Best>(1 shl 20)
        val shelves = HashMap<String, String>()
        var read = 0
        var bad = 0
        csv("branded_food.csv") { rows ->
            val i = rows.iterator()
            val h = i.next().withIndex().associate { it.value to it.index }
            fun col(r: List<String>, k: String) = h[k]?.let { r.getOrNull(it) }?.trim().orEmpty()
            while (i.hasNext()) {
                val r = i.next()
                read++
                val code = Barcode.of(col(r, "gtin_upc"))?.code
                val id = col(r, "fdc_id").toLongOrNull()
                if (code == null || id == null) { bad++; continue }
                val day = maxOf(col(r, "available_date"), col(r, "modified_date"))
                val had = best[code]
                if (had != null && (had.day > day || had.day == day && had.id > id)) continue
                val brand = col(r, "brand_name").ifEmpty { col(r, "brand_owner") }.replace(Regex(",?\\s+(?:Inc|LLC|L\\.L\\.C|Ltd|Co|Corp|Corporation|Company|Incorporated|L\\.?P)\\b\\.?.*$", RegexOption.IGNORE_CASE), "")
                val size = Amt.parse(col(r, "package_weight"))?.takeIf { it.n > 0 }?.let { Num.file(it.n) + (if (it.u == U.EACH) " each" else " " + it.u.names[0]) }.orEmpty()
                val shelf = col(r, "branded_food_category").let { s -> shelves.getOrPut(s) { s } }
                best[code] = Best(id, day, nice(brand), size, shelf)
            }
        }
        println("branded foods: $read rows, $bad without a valid barcode, ${best.size} products")
        val codes = HashMap<Long, String>(best.size * 2).also { m -> for ((c, b) in best) m[b.id] = c }
        val list = ArrayList<ProductList.Row>(best.size)
        csv("food.csv") { rows ->
            val i = rows.iterator()
            val h = i.next().withIndex().associate { it.value to it.index }
            val at = h.getValue("fdc_id")
            val name = h.getValue("description")
            while (i.hasNext()) {
                val r = i.next()
                val id = r.getOrNull(at)?.toLongOrNull() ?: continue
                val code = codes[id] ?: continue
                val n = nice(r.getOrNull(name).orEmpty())
                if (n.isEmpty()) continue
                val b = best.getValue(code)
                list.add(ProductList.Row(code, n, b.brand, b.size, b.shelf, id))
            }
        }
        out.parentFile.mkdirs()
        ProductList.write(out.outputStream(), date, list)

        // Read it back the way the app does, and say how good it is.
        val file = java.io.RandomAccessFile(out, "r")
        val pl = ProductList { p, n -> ByteArray(n).also { file.seek(p); file.readFully(it) } }
        val book = Core.foods
        val some = list.shuffled(java.util.Random(7))
        some.take(2000).firstOrNull { pl.find(it.code) != it }?.let { error("the list doesn't read back: $it, ${pl.find(it.code)}") }
        check(pl.find("999999999993") == null)
        val known = some.take(20000).count { it.product(book).food != null }
        println("product list: ${pl.count} products, ${out.length() / 1024 / 1024} MB; a food for ${known / 200}% of them, a size for ${list.count { it.size.isNotEmpty() } * 100L / list.size}%")
        println("=====SAMPLE====="); for (r in some.take(4000)) println("S|${r.name}|${r.brand}|${r.size}|${r.shelf}"); println("=====END=====")
        for (r in some.take(1)) { val p = r.product(book); println("  ${r.code} ${p.label} | ${r.size} | ${r.shelf} -> ${p.food}") }
        println("shelves with no food for many products: " + some.take(20000).filter { it.product(book).food == null }.groupingBy { it.shelf }.eachCount().entries.sortedByDescending { it.value }.take(40).joinToString { "${it.key} ${it.value}" })
        check(pl.count > 200_000) { "too few products" }
    }

    /** "GREAT VALUE, WHOLE MILK" -> "Great Value, Whole Milk". */
    private fun nice(s: String): String {
        val t = Html.text(s).replace(Regex("\\s+"), " ").trim().trimEnd(',', '.')
        if (t.any { it.isLowerCase() }) return t.take(120).trim()
        return t.lowercase().split(' ').withIndex().joinToString(" ") { (i, w) -> if (i > 0 && w in small) w else w.replaceFirstChar { it.uppercase() } }.take(120).trim()
    }

    private val small = setOf("and", "with", "of", "in", "the", "a", "an", "or", "for", "to", "on")

    /** A CSV as it's read, one row at a time: the ingredients column has commas, quotes and line ends in it. */
    private fun rows(r: Reader): Sequence<List<String>> = sequence {
        val c = StringBuilder()
        var row = ArrayList<String>()
        var quoted = false
        val buf = CharArray(1 shl 16)
        var after = false // just past a closing quote
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val ch = buf[i]
                if (quoted) {
                    if (after) {
                        after = false
                        if (ch == '"') { c.append('"'); continue }
                        quoted = false
                    } else {
                        if (ch == '"') after = true else c.append(ch)
                        continue
                    }
                }
                when (ch) {
                    '"' -> quoted = true
                    ',' -> { row.add(c.toString()); c.setLength(0) }
                    '\n' -> { row.add(c.toString()); c.setLength(0); if (row.size > 1) yield(row); row = ArrayList(row.size) }
                    '\r' -> {}
                    else -> c.append(ch)
                }
            }
        }
        if (c.isNotEmpty() || row.isNotEmpty()) { row.add(c.toString()); yield(row) }
    }
}

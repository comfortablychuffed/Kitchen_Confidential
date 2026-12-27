// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** One line of a setup file, ready to be looked over before it's added. */
data class SetupRow(
    val name: String, val food: Food?, val size: Amt, val count: Int = 1, val place: Place, val left: Double = 1.0, val expires: Int? = null, val opened: Boolean = false, val note: String = "", val barcode: String? = null, val price: Double? = null, val store: String? = null,
)

/**
 * A list of what's in the kitchen, as a plain CSV anyone (or Claude, from a video of the
 * shelves) can make: docs/setup-file.md. The first line names the columns; only "name" is
 * needed. The same format is what "Export the list" writes.
 */
object Setup {
    val columns = listOf("name", "counts_as", "size", "count", "left", "place", "expires", "opened", "note", "barcode", "price", "store")

    fun parse(text: String, book: FoodBook, today: Int): List<SetupRow> {
        val rows = csv(text.removePrefix("\ufeff"))
        if (rows.isEmpty()) return emptyList()
        val head = rows[0].map { Names.fold(it).lowercase().trim().replace(Regex("[\\s-]+"), "_") }
        val named = head.any { it in setOf("name", "item", "product") }
        val at = if (named) head else listOf("name", "size", "count", "place", "expires")
        fun col(r: List<String>, vararg ks: String): String? = ks.firstNotNullOfOrNull { k -> at.indexOf(k).takeIf { it >= 0 }?.let { r.getOrNull(it)?.trim()?.takeIf { v -> v.isNotEmpty() } } }
        return (if (named) rows.drop(1) else rows).mapNotNull { r ->
            val name = col(r, "name", "item", "product") ?: return@mapNotNull null
            val asked = col(r, "counts_as", "food", "ingredient", "type")
            val food = asked?.let { a -> book[a] ?: book.match(a) } ?: book.product(name)
            val place = Place.of(col(r, "place", "location", "where")) ?: food?.place ?: Place.PANTRY
            val sizeText = col(r, "size", "amount", "package", "package_size")
            val size = sizeText?.let { s -> Amt.parse(s + (col(r, "unit")?.let { " $it" } ?: "")) } ?: food?.pack ?: Amt(1.0, U.EACH)
            SetupRow(
                name = Names.title(name), food = food, size = size, count = col(r, "count", "packages", "qty", "quantity")?.let { Num.read(it)?.first?.toInt() }?.coerceIn(1, 200) ?: 1, place = place,
                left = left(col(r, "left", "remaining", "full")), expires = col(r, "expires", "expiration", "exp", "best_by", "date")?.let { Days.parse(it, today) },
                opened = col(r, "opened", "open")?.lowercase() in setOf("yes", "y", "true", "1", "opened", "open"), note = col(r, "note", "notes") ?: "", barcode = col(r, "barcode", "upc")?.let { Barcode.of(it)?.code },
                price = col(r, "price", "cost")?.replace("$", "")?.toDoubleOrNull(), store = col(r, "store"),
            )
        }
    }

    /** "half", "3/4", "60%", "0.6", "almost empty". */
    fun left(s: String?): Double {
        val t = s?.trim()?.lowercase() ?: return 1.0
        if (t.endsWith("%")) return (t.dropLast(1).trim().toDoubleOrNull() ?: 100.0).div(100).coerceIn(0.01, 1.0)
        when {
            t in setOf("full", "new", "unopened", "all", "sealed") -> return 1.0
            "almost empty" in t || "nearly empty" in t || t == "low" -> return 0.1
            "almost full" in t || "mostly full" in t || "nearly full" in t -> return 0.9
        }
        val n = Num.read(t)?.first ?: return 1.0
        return (if (n > 1) n / 100 else n).coerceIn(0.01, 1.0)
    }

    fun add(k: Kitchen, rows: List<SetupRow>, a: Actions): Kitchen {
        var out = k
        for (r in rows) {
            val food = r.food ?: continue
            out = a.add(out, NewPack(food.key, r.name, r.size, r.count, r.place, r.expires, r.price, r.store, r.barcode, r.left, r.opened, r.note))
        }
        return out
    }

    fun write(k: Kitchen, book: FoodBook): String {
        val b = StringBuilder(columns.joinToString(",")).append('\n')
        val same = k.packs.groupBy { listOf(it.food, it.label, it.size, it.amt, it.place, it.expires.takeIf { _ -> !it.guessed }, it.opened != null, it.note, it.barcode, it.price, it.store) }
        for ((_, l) in same) {
            val p = l[0]
            val cells = listOf(
                p.label, if (p.meal) "leftovers" else book[p.food]?.name ?: p.food, Num.file(p.size.n) + " " + p.size.u.names[0], l.size.toString(), "${Math.round(p.left * 100)}%", p.place.label.lowercase(),
                if (p.expires != null && !p.guessed) Days.date(p.expires).toString() else "", if (p.opened != null) "yes" else "", p.note, p.barcode ?: "", p.price?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "", p.store ?: "",
            )
            b.append(cells.joinToString(",") { quote(it) }).append('\n')
        }
        return b.toString()
    }

    private fun quote(s: String): String {
        // A cell that starts like a formula would run in a spreadsheet.
        val t = if (s.isNotEmpty() && s[0] in "=+-@") "'$s" else s
        return if (t.any { it in ",\"\n\r" }) "\"" + t.replace("\"", "\"\"") + "\"" else t
    }

    fun csv(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val c = StringBuilder()
        var q = false
        val sep = if (text.lineSequence().firstOrNull()?.let { l -> l.count { it == '\t' } > l.count { it == ',' } } == true) '\t' else ','
        var i = 0
        fun cell() { row.add(c.toString()); c.setLength(0) }
        fun end() { cell(); if (row.any { it.isNotBlank() }) out.add(row); row = ArrayList() }
        while (i < text.length) {
            val ch = text[i]
            when {
                q && ch == '"' && i + 1 < text.length && text[i + 1] == '"' -> { c.append('"'); i++ }
                q && ch == '"' -> q = false
                q -> c.append(ch)
                ch == '"' && c.isBlank() -> { c.setLength(0); q = true }
                ch == sep -> cell()
                ch == '\n' -> end()
                ch == '\r' -> {}
                else -> c.append(ch)
            }
            i++
        }
        end()
        return out
    }
}

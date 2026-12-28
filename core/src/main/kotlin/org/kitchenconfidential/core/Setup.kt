// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** One line of a setup file or a receipt, ready to be looked over before it's added. */
data class SetupRow(
    val name: String, val food: Food?, val size: Amt, val count: Int = 1, val place: Place, val left: Double = 1.0, val expires: Int? = null, val opened: Boolean = false, val note: String = "", val barcode: String? = null, val price: Double? = null, val store: String? = null,
    /** The name of the spot it's in: "Spice cabinet". */
    val spot: String? = null,
    /** How the receipt has it, when it comes from one. */
    val printed: String? = null,
    /** Why it's left out unless it's ticked: "Not food", "Already in the kitchen". */
    val out: String? = null,
    /** The day it was bought, when that's known. */
    val day: Int? = null,
)

/**
 * A list of what's in the kitchen, as a plain CSV anyone (or Claude, from a video of the
 * shelves) can make: docs/setup-file.md. The first line names the columns; only "name" is
 * needed. The same format is what "Export the list" writes.
 */
object Setup {
    val columns = listOf("name", "counts_as", "size", "count", "left", "place", "expires", "opened", "note", "barcode", "price", "store", "spot")

    private val known = columns.toSet() + setOf("item", "product", "food", "ingredient", "location", "expiration", "best_by", "exp", "qty", "quantity", "amount", "notes", "upc", "cost", "remaining", "unit")

    /** The line with the names of the columns, wherever it is: an assistant may talk first. */
    private fun head(text: String): IntRange? = Regex("(?m)^.*$").findAll(text.take(6000)).firstOrNull { m ->
        val cells = m.value.split(',', '\t').map { it.trim().trim('"', '\ufeff').lowercase().replace(Regex("[\\s-]+"), "_") }
        cells.size >= 3 && cells.count { it in known } >= 3 && cells.any { it in setOf("name", "item", "product") }
    }?.range

    /** Is this a list of foods, as a file or pasted from another app? */
    fun looks(text: String): Boolean = head(text) != null && !Cook.looks(text)

    /** From the names of the columns to the end of the code block it came in, or of the text. */
    fun only(text: String): String = head(text)?.let { text.substring(it.first).substringBefore("\n```") } ?: text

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
            val said = col(r, "place", "location", "where")
            val place = Place.of(said) ?: inside(said) ?: food?.place ?: Place.PANTRY
            val sizeText = col(r, "size", "amount", "package", "package_size")
            val size = sizeText?.let { s -> Amt.parse(s + (col(r, "unit")?.let { " $it" } ?: "")) } ?: food?.pack ?: Amt(1.0, U.EACH)
            SetupRow(
                name = Names.title(name), food = food, size = size, count = col(r, "count", "packages", "qty", "quantity")?.let { Num.read(it)?.first?.toInt() }?.coerceIn(1, 200) ?: 1, place = place,
                left = left(col(r, "left", "remaining", "full")), expires = col(r, "expires", "expiration", "exp", "best_by", "date")?.let { Days.parse(it, today) },
                opened = col(r, "opened", "open")?.lowercase() in setOf("yes", "y", "true", "1", "opened", "open"), note = col(r, "note", "notes") ?: "", barcode = col(r, "barcode", "upc")?.let { Barcode.of(it)?.code },
                price = col(r, "price", "cost")?.replace("$", "")?.toDoubleOrNull(), store = col(r, "store"),
                // "Fridge door" as the place is a spot in the fridge.
                spot = (col(r, "spot", "shelf") ?: said?.takeIf { Place.of(it) == null && inside(it) != null })?.let { Names.title(it) }?.takeIf { s -> Place.entries.none { it.label.equals(s, true) } },
            )
        }
    }

    /** The place a spot is part of, going by its name. */
    fun inside(spot: String?): Place? {
        val s = " " + (spot ?: return null).lowercase().replace(Regex("[^a-z]+"), " ") + " "
        return when {
            "freezer" in s || "deep freeze" in s -> Place.FREEZER
            "fridge" in s || "refrigerator" in s || "crisper" in s -> Place.FRIDGE
            Regex(" (?:pantry|cabinet|cupboard|drawer|shelf|shelves|rack|counter|closet|garage|basement|cellar|larder|bin|basket) ").containsMatchIn(s) -> Place.PANTRY
            else -> null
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
            out = spots(out, r, a)
            out = a.add(out, NewPack(food.key, r.name, r.size, r.count, r.place, r.expires, r.price, r.store, r.barcode, r.left, r.opened, r.note, spot = spot(out, r)?.id, day = r.day, receipt = r.printed != null))
        }
        return out
    }

    /** The spot a line names, made when it isn't there yet. */
    private fun spots(k: Kitchen, r: SetupRow, a: Actions): Kitchen =
        if (r.spot == null || spot(k, r) != null) k else a.saveSpot(k, Spot("s" + (k.spots.size + 1) + "-" + Names.key(r.spot).replace(' ', '-').take(24), r.spot, r.place))

    private fun spot(k: Kitchen, r: SetupRow): Spot? = r.spot?.let { s -> k.spots.firstOrNull { !it.whole && Names.key(it.name) == Names.key(s) && it.place == r.place } }

    /** The package in the kitchen a line of a file is about, when that's there already: the same name, food and size. */
    fun same(k: Kitchen, r: SetupRow): Pack? = k.packs.firstOrNull { p -> !p.meal && p.food == r.food?.key && Names.key(p.label) == Names.key(r.name) && (p.size == r.size || (p.size.u.kind == r.size.u.kind && Math.abs(p.size.n * p.size.u.base - r.size.n * r.size.u.base) < r.size.n * r.size.u.base * 0.02)) }

    /** Lines about things that are in the kitchen already are left out, so opening a file again doesn't double it. */
    fun compare(k: Kitchen, rows: List<SetupRow>): List<SetupRow> = rows.map { r -> if (r.out == null && same(k, r) != null) r.copy(out = HERE) else r }

    /** Those lines can still say where things are kept: it's set for what isn't in a spot yet. */
    fun place(k: Kitchen, rows: List<SetupRow>, a: Actions): Pair<Kitchen, Int> {
        var out = k
        var n = 0
        for (r in rows) {
            if (r.spot == null) continue
            val ids = out.packs.filter { p -> p.spot == null && p.place == r.place && same(Kitchen(packs = listOf(p)), r) != null }.map { it.id }
            if (ids.isEmpty()) continue
            out = spots(out, r, a)
            out = a.putIn(out, ids, spot(out, r)?.id)
            n += ids.size
        }
        return out to n
    }

    const val HERE = "Already in the kitchen"

    fun write(k: Kitchen, book: FoodBook): String {
        val b = StringBuilder(columns.joinToString(",")).append('\n')
        val same = k.packs.groupBy { listOf(it.food, it.label, it.size, it.amt, it.place, it.expires.takeIf { _ -> !it.guessed }, it.opened != null, it.note, it.barcode, it.price, it.store, it.spot) }
        for ((_, l) in same) {
            val p = l[0]
            val cells = listOf(
                p.label, if (p.meal) "leftovers" else book[p.food]?.name ?: p.food, Num.file(p.size.n) + " " + p.size.u.names[0], l.size.toString(), "${Math.round(p.left * 100)}%", p.place.label.lowercase(),
                if (p.expires != null && !p.guessed) Days.date(p.expires).toString() else "", if (p.opened != null) "yes" else "", p.note, p.barcode ?: "", p.price?.let { String.format(java.util.Locale.US, "%.2f", it) } ?: "", p.store ?: "", k.spot(p.spot)?.name ?: "",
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

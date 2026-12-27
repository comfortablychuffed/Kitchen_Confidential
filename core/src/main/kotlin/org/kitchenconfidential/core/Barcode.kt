// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** A barcode as a number, the same however it was written: UPC-E, UPC-A and EAN-13 agree. */
data class Barcode(val code: String) {
    val number: Long get() = code.toLong()
    /** Printed by the store's own scale: a meat counter or deli label. */
    val store: StoreLabel? get() = StoreLabel.of(code)
    /** What the product is remembered under. A store's own labels are only good at that store. */
    fun key(storeName: String?): String = store?.let { "2:${it.item}" + (storeName?.let { s -> "@" + Names.key(s) } ?: "") } ?: code

    companion object {
        /** Null when it isn't a product barcode. `short` says it was read as UPC-E. */
        fun of(text: String?, short: Boolean = false): Barcode? {
            var d = text?.filter { it.isDigit() } ?: return null
            if (short || d.length == 6 || (d.length == 8 && d[0] in "01" && !valid(d) )) d = expand(d) ?: return null
            if (d.length !in 8..14) return null
            if (!valid(d)) return null
            // An 8-digit EAN-8 stays as it is; the rest lose leading zeros down to 12 digits.
            if (d.length == 8) return Barcode(d)
            d = d.trimStart('0')
            if (d.isEmpty()) return null
            return Barcode(d.padStart(12, '0'))
        }

        /** The last digit checks the others. */
        fun valid(d: String): Boolean {
            if (d.length < 8) return false
            var sum = 0
            for (i in 0 until d.length - 1) sum += (d[d.length - 2 - i] - '0') * (if (i % 2 == 0) 3 else 1)
            return (10 - sum % 10) % 10 == d.last() - '0'
        }

        fun checkDigit(d: String): Int {
            var sum = 0
            for (i in d.indices) sum += (d[d.length - 1 - i] - '0') * (if (i % 2 == 0) 3 else 1)
            return (10 - sum % 10) % 10
        }

        /** UPC-E (the short one on small packages) back to the full 12 digits. */
        private fun expand(s: String): String? {
            val b = when (s.length) { 6 -> "0$s"; 7 -> s; 8 -> s.dropLast(1); else -> return null }
            val n = b[0]
            val d = b.substring(1)
            val body = when (d[5]) {
                '0', '1', '2' -> "${d.substring(0, 2)}${d[5]}0000${d.substring(2, 5)}"
                '3' -> "${d.substring(0, 3)}00000${d.substring(3, 5)}"
                '4' -> "${d.substring(0, 4)}00000${d[4]}"
                else -> "${d.substring(0, 5)}0000${d[5]}"
            }
            val x = "$n$body"
            val full = x + checkDigit(x)
            return if (s.length == 8 && s.last() != full.last()) null else full
        }
    }
}

/** What a store's own label says: its number for the item, and usually the price. */
data class StoreLabel(val item: String, val price: Double?) {
    companion object {
        fun of(code: String): StoreLabel? {
            if (code.length != 12 || code[0] != '2') return null
            val item = code.substring(1, 6)
            val four = code.substring(7, 11).toInt() / 100.0
            val five = code.substring(6, 11).toInt() / 100.0
            // Digit 7 either checks a 4-digit price or is the first digit of a 5-digit one.
            val price = if (code[6] - '0' == priceCheck(code.substring(7, 11))) four else if (five < 200) five else four
            return StoreLabel(item, price.takeIf { it > 0 })
        }

        private val two = intArrayOf(0, 2, 4, 6, 8, 9, 1, 3, 5, 7)
        private val three = intArrayOf(0, 3, 6, 9, 2, 5, 8, 1, 4, 7)
        private val five = intArrayOf(0, 5, 9, 4, 8, 3, 7, 2, 6, 1)

        fun priceCheck(p: String): Int = (two[p[0] - '0'] + two[p[1] - '0'] + three[p[2] - '0'] + five[p[3] - '0']) * 3 % 10
    }
}

/** A product found for a barcode: on the phone's list, or at Open Food Facts. */
data class Product(
    val name: String, val brand: String?, val size: Amt?, val shelf: String?, val food: String?, val from: String,
    /** The USDA's number for it. Nothing uses it yet: it's where nutrition facts will come from. */
    val usda: Long? = null,
) {
    val label: String get() = if (brand.isNullOrBlank() || Names.key(name).contains(Names.key(brand))) name else "$brand $name"

    companion object {
        /** Open Food Facts' answer for one barcode. */
        fun openFoodFacts(json: String, book: FoodBook): Product? {
            val m = try { Json.map(json) } catch (e: IllegalArgumentException) { return null }
            val p = m["product"].asMap() ?: return null
            val name = p.str("product_name_en") ?: p.str("product_name") ?: p.str("generic_name") ?: return null
            val shelf = p.strs("categories_tags").asReversed().map { it.substringAfter(':').replace('-', ' ') }
            val food = book.product(name) ?: shelf.firstNotNullOfOrNull { book.match(it) } ?: shelf.firstNotNullOfOrNull { s -> Shelves.of(s)?.let { book[it.food] } }
            return Product(Names.title(name), p.str("brands")?.substringBefore(',')?.trim(), p.str("quantity")?.let { Amt.parse(it) }, shelf.firstOrNull(), food?.key, "Open Food Facts")
        }
    }
}

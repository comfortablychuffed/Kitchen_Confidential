// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

enum class Kind { MASS, VOLUME, COUNT }

/**
 * Units a cook uses. MASS is in grams, VOLUME in millilitres, COUNT in pieces. A count unit's
 * weight depends on the food (a slice of bread, a clove of garlic): see Food.pieces.
 */
enum class U(val kind: Kind, val base: Double, val one: String, val many: String, vararg val names: String) {
    G(Kind.MASS, 1.0, "g", "g", "g", "gram", "gm", "gr", "gramme"),
    KG(Kind.MASS, 1000.0, "kg", "kg", "kg", "kilo", "kilogram"),
    OZ(Kind.MASS, 28.3495, "oz", "oz", "oz", "ounce", "onz"),
    LB(Kind.MASS, 453.592, "lb", "lb", "lb", "pound", "#"),

    ML(Kind.VOLUME, 1.0, "ml", "ml", "ml", "milliliter", "millilitre", "cc"),
    L(Kind.VOLUME, 1000.0, "L", "L", "l", "liter", "litre"),
    TSP(Kind.VOLUME, 4.92892, "tsp", "tsp", "tsp", "teaspoon", "teaspoonful", "tspn", "tea spoon"),
    TBSP(Kind.VOLUME, 14.7868, "tbsp", "tbsp", "tbsp", "tablespoon", "tablespoonful", "tbs", "tbl", "tblsp", "tbspn", "table spoon"),
    FLOZ(Kind.VOLUME, 29.5735, "fl oz", "fl oz", "fl oz", "fluid ounce", "floz", "fluid oz"),
    CUP(Kind.VOLUME, 236.588, "cup", "cups", "cup", "c", "cupful"),
    PINT(Kind.VOLUME, 473.176, "pint", "pints", "pint", "pt"),
    QUART(Kind.VOLUME, 946.353, "quart", "quarts", "quart", "qt"),
    GAL(Kind.VOLUME, 3785.41, "gal", "gal", "gal", "gallon"),
    PINCH(Kind.VOLUME, 0.31, "pinch", "pinches", "pinch"),
    DASH(Kind.VOLUME, 0.62, "dash", "dashes", "dash", "splash", "shake"),
    DROP(Kind.VOLUME, 0.05, "drop", "drops", "drop"),

    EACH(Kind.COUNT, 1.0, "", "", "each", "ea", "whole", "count", "ct", "piece", "pc", "unit", "large", "medium", "small", "extra large", "jumbo"),
    DOZEN(Kind.COUNT, 12.0, "dozen", "dozen", "dozen", "doz"),
    CLOVE(Kind.COUNT, 1.0, "clove", "cloves", "clove"),
    HEAD(Kind.COUNT, 1.0, "head", "heads", "head", "bulb"),
    SLICE(Kind.COUNT, 1.0, "slice", "slices", "slice", "strip", "rasher"),
    STALK(Kind.COUNT, 1.0, "stalk", "stalks", "stalk", "rib", "spear", "stem"),
    BUNCH(Kind.COUNT, 1.0, "bunch", "bunches", "bunch"),
    SPRIG(Kind.COUNT, 1.0, "sprig", "sprigs", "sprig"),
    LEAF(Kind.COUNT, 1.0, "leaf", "leaves", "leaf"),
    EAR(Kind.COUNT, 1.0, "ear", "ears", "ear", "cob"),
    FILLET(Kind.COUNT, 1.0, "fillet", "fillets", "fillet", "filet"),
    STICK(Kind.COUNT, 1.0, "stick", "sticks", "stick"),
    HANDFUL(Kind.COUNT, 1.0, "handful", "handfuls", "handful"),
    KNOB(Kind.COUNT, 1.0, "piece", "pieces", "knob", "thumb", "inch", "chunk"),
    WEDGE(Kind.COUNT, 1.0, "wedge", "wedges", "wedge"),
    SHEET(Kind.COUNT, 1.0, "sheet", "sheets", "sheet"),
    CUBE(Kind.COUNT, 1.0, "cube", "cubes", "cube"),
    PATTY(Kind.COUNT, 1.0, "patty", "patties", "patty"),
    LINK(Kind.COUNT, 1.0, "link", "links", "link"),
    SCOOP(Kind.COUNT, 1.0, "scoop", "scoops", "scoop"),

    // Containers: one of these is one whole package, whatever its size.
    CAN(Kind.COUNT, 1.0, "can", "cans", "can", "tin"),
    JAR(Kind.COUNT, 1.0, "jar", "jars", "jar"),
    BOX(Kind.COUNT, 1.0, "box", "boxes", "box"),
    BAG(Kind.COUNT, 1.0, "bag", "bags", "bag", "sack"),
    BOTTLE(Kind.COUNT, 1.0, "bottle", "bottles", "bottle"),
    CARTON(Kind.COUNT, 1.0, "carton", "cartons", "carton", "container", "tub", "punnet"),
    LOAF(Kind.COUNT, 1.0, "loaf", "loaves", "loaf"),
    PACKAGE(Kind.COUNT, 1.0, "package", "packages", "package", "pkg", "pack", "packet", "pouch", "envelope", "sachet", "block", "tube", "sleeve"),
    SERVING(Kind.COUNT, 1.0, "serving", "servings", "serving", "portion");

    val container: Boolean get() = this in CONTAINERS

    fun label(n: Double): String = if (n > 1.0001) many else one

    companion object {
        private val CONTAINERS by lazy { setOf(CAN, JAR, BOX, BAG, BOTTLE, CARTON, LOAF, PACKAGE) }
        private val byName: Map<String, U> by lazy {
            HashMap<String, U>().also { m -> for (u in entries) for (n in u.names) m.putIfAbsent(n, u) }
        }

        /** "Tablespoons", "lbs.", "fl. oz", "T" (tablespoon) and "t" (teaspoon). */
        fun of(text: String): U? {
            val raw = text.trim().trimEnd('.')
            if (raw == "T" || raw == "Tb") return TBSP
            if (raw == "t") return TSP
            var s = raw.lowercase().replace(".", " ").replace(Regex("\\s+"), " ").trim()
            byName[s]?.let { return it }
            s = singular(s)
            return byName[s]
        }

        private fun singular(s: String): String = when {
            s == "leaves" -> "leaf"
            s == "loaves" -> "loaf"
            s == "patties" -> "patty"
            s == "ounces" -> "ounce"
            s.endsWith("ches") || s.endsWith("shes") || s.endsWith("xes") -> s.dropLast(2)
            s.endsWith("s") -> s.dropLast(1)
            else -> s
        }
    }
}

/** Numbers the way recipes write them: "1 1/2", "½", "2-3", "0.25", "a", "two". */
object Num {
    private val vulgar = mapOf(
        '½' to "1/2", '⅓' to "1/3", '⅔' to "2/3", '¼' to "1/4", '¾' to "3/4", '⅕' to "1/5", '⅖' to "2/5",
        '⅗' to "3/5", '⅘' to "4/5", '⅙' to "1/6", '⅚' to "5/6", '⅛' to "1/8", '⅜' to "3/8", '⅝' to "5/8", '⅞' to "7/8",
    )
    private val words = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0, "six" to 6.0,
        "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "twelve" to 12.0, "half" to 0.5, "quarter" to 0.25,
        "couple" to 2.0, "few" to 3.0, "several" to 3.0,
    )

    /** "1½" -> "1 1/2", odd dashes -> "-", the fraction slash -> "/". */
    fun plain(s: String): String {
        val b = StringBuilder()
        for (c in s) {
            val v = vulgar[c]
            when {
                v != null -> { if (b.isNotEmpty() && b.last().isDigit()) b.append(' '); b.append(v) }
                c == '⁄' || c == '∕' -> b.append('/')
                c == '–' || c == '—' || c == '‐' || c == '‑' || c == '−' -> b.append('-')
                c == '\u00a0' || c == '\u2009' || c == '\u202f' -> b.append(' ')
                else -> b.append(c)
            }
        }
        return b.toString()
    }

    private const val ONE = "(?:\\d+\\s*-\\s*\\d+/\\d+(?!\\d)|\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d*[.,]\\d+|\\d+)"
    private val lead = Regex("^($ONE)(?:\\s*(?:-|to|or|–)\\s*($ONE))?")

    private val halfAndHalf = Regex("^half\\s*(?:-|&|and|n)", RegexOption.IGNORE_CASE)

    /** The number a text starts with: low, high (the same when it isn't a range) and what follows. */
    fun read(text: String): Triple<Double, Double, String>? {
        val s = plain(text).trimStart()
        val m = lead.find(s)
        if (m != null) {
            val lo = one(m.groupValues[1]) ?: return null
            val hi = m.groupValues[2].takeIf { it.isNotEmpty() }?.let { one(it) } ?: lo
            return Triple(lo, max(lo, hi), s.substring(m.range.last + 1))
        }
        if (halfAndHalf.containsMatchIn(s)) return null
        val w = Regex("^([A-Za-z]+)\\b").find(s) ?: return null
        val v = words[w.groupValues[1].lowercase()] ?: return null
        var rest = s.substring(w.range.last + 1)
        var n = v
        val more = Regex("^\\s+(?:(a|an)\\s+)?(dozen|half)\\b", RegexOption.IGNORE_CASE).find(rest)
        if (more != null && v >= 1) {
            n = if (more.groupValues[2].equals("dozen", true)) v * 12 else v * 0.5
            rest = rest.substring(more.range.last + 1)
        }
        val a = Regex("^\\s+(a|an)\\s+").find(rest)
        if (v == 0.5 && a != null) rest = rest.substring(a.range.last)
        return Triple(n, n, rest)
    }

    private fun one(s: String): Double? {
        val t = s.replace(',', '.').trim()
        val mixed = Regex("^(\\d+)[\\s-]+(\\d+)/(\\d+)$").find(t)
        if (mixed != null) {
            val (w, a, b) = mixed.destructured
            return if (b.toInt() == 0) null else w.toDouble() + a.toDouble() / b.toDouble()
        }
        val f = Regex("^(\\d+)/(\\d+)$").find(t)
        if (f != null) return f.groupValues[2].toDouble().takeIf { it != 0.0 }?.let { f.groupValues[1].toDouble() / it }
        return t.toDoubleOrNull()
    }

    private val shown = listOf(0.125 to "⅛", 0.25 to "¼", 1.0 / 3 to "⅓", 0.375 to "⅜", 0.5 to "½", 0.625 to "⅝", 2.0 / 3 to "⅔", 0.75 to "¾", 0.875 to "⅞")

    /** For cooks: 1.5 -> "1½", 0.33 -> "⅓", 12.0 -> "12", 2.37 -> "2.4". */
    fun show(d: Double): String {
        if (d <= 0) return "0"
        if (d >= 100) return d.roundToInt().toString()
        val w = floor(d + 1e-9)
        val f = d - w
        if (f < 0.04) return w.toInt().toString().let { if (it == "0") decimal(d) else it }
        if (f > 0.96) return (w + 1).toInt().toString()
        val near = shown.minByOrNull { abs(it.first - f) }!!
        if (abs(near.first - f) < 0.03) return (if (w > 0) w.toInt().toString() else "") + near.second
        return decimal(d)
    }

    fun decimal(d: Double): String {
        val r = if (d < 1) (d * 100).roundToInt() / 100.0 else (d * 10).roundToInt() / 10.0
        return if (r == Math.rint(r)) r.toLong().toString() else r.toString()
    }

    /** For Cooklang files: "1.5", "2", "0.333". */
    fun file(d: Double): String {
        val r = Math.rint(d * 1000) / 1000
        return if (r == Math.rint(r)) r.toLong().toString() else r.toString()
    }
}

/** An amount in one unit. */
data class Amt(val n: Double, val u: U) {
    override fun toString(): String = show()

    fun show(): String {
        // 1.03 cans are shown as "1", so they're "1 can".
        val l = if (Num.show(n) == "1") u.one else u.label(n)
        return if (l.isEmpty()) Num.show(n) else "${Num.show(n)} $l"
    }

    /** Easier units for the same amount: 48 tsp -> 1 cup, 20 oz -> 1¼ lb. */
    fun nice(): Amt {
        val b = n * u.base
        return when (u) {
            U.OZ, U.LB -> if (b >= 453.592 * 0.99) Amt(b / U.LB.base, U.LB) else Amt(b / U.OZ.base, U.OZ)
            U.G, U.KG -> if (b >= 1000) Amt(b / 1000, U.KG) else Amt(b, U.G)
            U.ML, U.L -> if (b >= 1000) Amt(b / 1000, U.L) else Amt(b, U.ML)
            U.TSP, U.TBSP, U.CUP, U.PINT, U.QUART, U.GAL, U.FLOZ -> when {
                b >= U.GAL.base * 0.45 -> Amt(b / U.GAL.base, U.GAL)
                b >= U.CUP.base * 0.24 -> Amt(b / U.CUP.base, U.CUP)
                b >= U.TBSP.base * 0.98 -> Amt(b / U.TBSP.base, U.TBSP)
                else -> Amt(b / U.TSP.base, U.TSP)
            }
            else -> this
        }
    }

    /**
     * For a recipe made larger or smaller: a measure a cook has at hand. 6 tsp are 2 tbsp, half of
     * ¼ cup is 2 tbsp and three times 2 tbsp is 6 tbsp, but 8 cups stay cups.
     */
    fun cook(): Amt {
        val b = n * u.base
        fun even(x: Double, vararg parts: Double): Boolean = x >= 0.2 && (x - floor(x + 0.01)).let { f -> f < 0.02 || parts.any { abs(it - f) < 0.02 } }
        val thirds = doubleArrayOf(0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75)
        val quarters = doubleArrayOf(0.25, 0.5, 0.75)
        return when (u) {
            U.TSP, U.TBSP, U.CUP -> {
                val cups = b / U.CUP.base
                val tbsp = b / U.TBSP.base
                when {
                    cups >= 0.98 || even(cups, *thirds) -> Amt(cups, U.CUP)
                    tbsp >= 0.98 -> Amt(tbsp, U.TBSP)
                    else -> Amt(b / U.TSP.base, U.TSP)
                }
            }
            U.OZ -> (b / U.LB.base).let { lb -> if (lb >= 0.99 && even(lb, *quarters)) Amt(lb, U.LB) else this }
            U.LB -> if (n >= 1 || even(n, *thirds)) this else Amt(b / U.OZ.base, U.OZ)
            U.G, U.KG, U.ML, U.L -> nice()
            else -> this
        }
    }

    companion object {
        /** "16 oz", "1.5 lb", "2 x 10 oz", "12 each", "1 gal (3.78 L)". Null when there's no amount. */
        fun parse(text: String): Amt? {
            val s = Num.plain(text)
            val times = Regex("(\\d+)\\s*(?:x|×|ct\\s*/|/|-)\\s*(\\d*\\.?\\d+)\\s*([a-zA-Z. ]+)").find(s)
            if (times != null) {
                val u = unit(times.groupValues[3])
                val each = times.groupValues[2].toDoubleOrNull()
                if (u != null && u.kind != Kind.COUNT && each != null) return Amt(times.groupValues[1].toDouble() * each, u)
            }
            var i = 0
            while (i < s.length) {
                if (s[i].isDigit() || (s[i] == '.' && i + 1 < s.length && s[i + 1].isDigit())) {
                    val r = Num.read(s.substring(i)) ?: return null
                    val u = unit(r.third)
                    if (u != null) return Amt(r.second, u)
                    i = s.length - r.third.length
                    if (r.third.isBlank()) return Amt(r.second, U.EACH)
                } else i++
            }
            return null
        }

        private fun unit(after: String): U? {
            val t = after.trimStart(' ', '-', '.')
            val two = Regex("^(fl\\.?\\s*oz|fluid\\s+ounces?|fluid\\s+oz)\\b", RegexOption.IGNORE_CASE).find(t)
            if (two != null) return U.FLOZ
            val w = Regex("^([A-Za-z]+)").find(t) ?: return null
            return U.of(w.groupValues[1])
        }
    }
}

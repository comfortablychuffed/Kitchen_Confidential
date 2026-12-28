// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Words a text reader found together in a picture, and where: `y` is the middle of the line. */
data class Piece(val text: String, val left: Double, val y: Double, val right: Double, val height: Double)

/** One thing on a receipt. `code` is the number printed with it, `price` is for one. */
data class Bought(
    val printed: String, val code: String? = null, val count: Int = 1, val price: Double? = null, val weight: Amt? = null,
    /** True when the receipt marks it as food, false when it marks others but not this one. */
    val food: Boolean? = null,
    /** Not delivered after all: out of stock, or replaced by something else. */
    val missing: Boolean = false,
    /** From a register, where names are squeezed: "GV HVY CRM". */
    val short: Boolean = false,
)

/** A receipt as it was read, before its things are matched to foods. */
data class Receipt(val store: String?, val day: Int?, val items: List<Bought>)

/**
 * Reads receipts: a register's ("GV 2% MILK 007874235186 F 3.48 N") and the order pages of store
 * apps ("Great Value 2% Milk, 128 fl oz", "Qty 2", "$6.96"). What comes in is lines of text, from a
 * photo, a screenshot, a PDF or the clipboard; what goes out are lines for the same list that
 * setup files are looked over in, so nothing gets into the kitchen unseen.
 */
object Receipts {
    // ---- the word list (resources/kc/receipts.txt) -------------------------------------------

    private class Lists(text: String) {
        val short = HashMap<String, String>()
        val plu = HashMap<String, String>()
        val stores = ArrayList<Pair<List<String>, String>>()
        val brands = ArrayList<Pair<Regex, String>>()
        private val never = ArrayList<String>()
        private val maybe = ArrayList<String>()

        init {
            for (l in text.lineSequence()) {
                val p = l.split('|')
                when (p[0]) {
                    "s" -> short[p[1]] = p[2]
                    "p" -> plu[p[1]] = p[2]
                    "n" -> never.addAll(p[1].split(',').map { it.trim() })
                    "m" -> maybe.addAll(p[1].split(',').map { it.trim() })
                    "b" -> brands.add(any(p[1].split(',').map { it.trim() }) to p[2])
                    "t" -> stores.add(p[1].split(',').map { it.trim() } to p[2])
                }
            }
        }

        private fun any(words: List<String>) = Regex("(?<![a-z0-9])(?:" + words.sortedByDescending { it.length }.joinToString("|") { w -> Regex.escape(w.removeSuffix("*")) + (if (w.endsWith("*")) "[a-z]*" else "") } + ")(?![a-z0-9])")
        /** Words of store brands. "Great Value" on both says nothing about what's in the package. */
        val brandWords: Set<String> by lazy { short.values.filter { it.first().isUpperCase() }.flatMap { Names.words(it) }.toSet() }
        val notFood = any(never)
        val maybeNot = any(maybe)
        /** The same squeezed words with nothing between them ("FRESHMOZZ"): what one long word may be made of. */
        val parts: Map<String, String> by lazy {
            val out = HashMap<String, String>()
            for (f in Core.foods.all) for (n in listOf(f.name) + f.names) for (w in Names.fold(n).lowercase().split(' ', '-')) if (w.length >= 3 && w.all { it.isLetter() }) out[w] = w
            for ((k, v) in short) if (' ' !in k && k.length >= 2) out[k] = v
            for (w in listOf("fresh", "string", "light", "slim", "thin", "style", "family", "pack", "bulk", "honey", "roasted", "smoked", "frozen", "mini")) out[w] = w
            out
        }
    }

    private val lists by lazy { Lists(Core.text("receipts.txt")) }

    // ---- lines out of a picture --------------------------------------------------------------

    /**
     * Puts what was found in a picture back into lines, the way a person reads them: a receipt's
     * names are on the left and its prices far to the right, which a text reader takes for two
     * columns. `tilt` is how far the picture leans, in radians.
     */
    fun lines(pieces: List<Piece>, tilt: Double = 0.0): List<String> {
        class Row(val on: ArrayList<Piece>) { val y: Double get() = on.sumOf { it.y } / on.size; val h: Double get() = on.sumOf { it.height } / on.size }

        val flat = if (abs(tilt) < 0.003) pieces else pieces.map { p ->
            val x = (p.left + p.right) / 2
            p.copy(y = p.y * cos(tilt) - x * sin(tilt), left = p.left * cos(tilt) + p.y * sin(tilt), right = p.right * cos(tilt) + p.y * sin(tilt))
        }
        val rows = ArrayList<Row>()
        for (p in flat.filter { it.text.isNotBlank() }.sortedBy { it.y }) {
            val fit = rows.filter { r ->
                abs(r.y - p.y) < 0.55 * min(r.h, p.height).coerceAtLeast(1.0) && r.on.none { o -> min(o.right, p.right) - max(o.left, p.left) > 0.3 * min(o.right - o.left, p.right - p.left) }
            }.minByOrNull { abs(it.y - p.y) }
            if (fit != null) fit.on.add(p) else rows.add(Row(arrayListOf(p)))
        }
        return rows.sortedBy { it.y }.map { r -> r.on.sortedBy { it.left }.joinToString("  ") { it.text.trim() } }
    }

    /** Pictures of one long receipt, from the top down, usually overlap. What's on both is kept once. */
    fun join(pictures: List<List<String>>): List<String> {
        var out = emptyList<String>()
        for (p in pictures) out = if (out.isEmpty()) p else stitch(out, p)
        return out
    }

    private fun stitch(a: List<String>, b: List<String>): List<String> {
        fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
        val x = a.map { key(it) }
        val y = b.map { key(it) }
        fun same(p: String, q: String) = p == q || (p.length >= 8 && abs(p.length - q.length) <= 2 && near(p, q, max(1, p.length / 8)))
        var best = 0
        var at = a.size to 0
        // A screenshot has the phone's clock and the app's bars above and below the list.
        for (i in max(0, a.size - 60) until a.size) for (j in 0 until min(14, b.size)) {
            var n = 0
            var letters = 0
            while (i + n < a.size && j + n < b.size && same(x[i + n], y[j + n])) { letters += x[i + n].length; n++ }
            val rest = a.size - (i + n)
            if (n > best && letters >= 12 && rest <= 6 && (n >= 2 || letters >= 20)) { best = n; at = i to j }
        }
        return if (best == 0) a + b else a.subList(0, at.first) + b.subList(at.second, b.size)
    }

    /** No more than `k` letters different: 0 and O, 1 and l are often mixed up. */
    private fun near(a: String, b: String, k: Int): Boolean {
        var last = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val now = IntArray(b.length + 1)
            now[0] = i
            for (j in 1..b.length) now[j] = min(min(last[j] + 1, now[j - 1] + 1), last[j - 1] + (if (a[i - 1] == b[j - 1]) 0 else 1))
            if (now.min() > k) return false
            last = now
        }
        return last[b.length] <= k
    }

    // ---- reading the lines -------------------------------------------------------------------

    private const val MONEY = "(\\d{1,4})\\s?[.,]\\s?(\\d{2})(?!\\d)"
    private val dollars = Regex("\\$\\s?(\\d{1,3}(?:,\\d{3})+|\\d{1,5})(?:\\s?[.,]\\s?(\\d{2})(?!\\d)|\\s(\\d{2})(?![\\d.]))?")
    private val qty = Regex("\\b(?:qty|quantity)\\b\\.?\\s*:?\\s*(\\d{1,3})(?![\\d.])", RegexOption.IGNORE_CASE)
    private val summary = Regex("^(?:order |estimated |sub ?|grand |item )?(?:sub ?total|total(?=\\W*(?:\\$|\\(|$)| (?:savings|paid|charged|for|items?|before|after|due|amount|tax|cost|price|refund)|\\W+\\d+[.,]\\d{2}$)|tax(?:es)?)\\b|^items? \\(\\d+\\)|^(?:sales |state |local |food )?tax\\b|^savings\\b|^you saved|^payment|^order (?:summary|total)|^price details|^(?:delivery|bag|service|driver|basket|pickup) (?:fee|tip)|^fees?\\b|^tip(?=\\W*(?:\\$|\\d|$))|^free delivery|^ending in|^temporary|^refund(?:ed)? total|^gift card|^walmart cash|^sam'?s cash|^credit card|^charged|^balance(?! bar)|^amount", RegexOption.IGNORE_CASE)

    /** Is this text a receipt or an order, and not a recipe or a list? */
    fun looks(text: String): Boolean {
        if (Cook.looks(text)) return false
        val prices = Regex("\\$?\\b\\d{1,4}\\.\\d{2}\\b").findAll(text).take(40).count()
        return prices >= 3 && Regex("sub ?total|\\btotal\\b|\\bqty\\b|\\btax\\b|order\\s?#|\\bst# ?\\d|items sold|receipt|purchase|\\d+ (?:shopped|items? (?:delivered|received))", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    fun read(lines: List<String>, today: Int): Receipt {
        val all = lines.map { it.replace('\u00a0', ' ').replace('\ufeff', ' ').replace(Regex("[\\t ]+"), " ").trim() }.filter { it.isNotEmpty() }.let { whole(it) }
        val text = all.joinToString("\n")
        val asPage = all.count { qty.containsMatchIn(it) } >= 1 || (all.count { dollars.containsMatchIn(it) } >= 2 && all.count { code(it) != null } < 2)
        return Receipt(store(text), day(all, today), if (asPage) page(all) else register(all))
    }

    /** Copied from a page, "$21.00" can come as "$", "21", "00" on lines of their own. */
    private fun whole(l: List<String>): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < l.size) {
            if (l[i] == "$" && i + 2 < l.size && l[i + 1].matches(Regex("\\d{1,4}\\.?")) && l[i + 2].matches(Regex("\\d{2}"))) { out.add("$" + l[i + 1].trimEnd('.') + "." + l[i + 2]); i += 3 } else out.add(l[i++])
        }
        return out
    }

    fun store(text: String): String? {
        val t = Names.fold(text).lowercase()
        val named = lists.stores.flatMap { (words, name) -> words.map { w -> t.indexOf(w) to name } }.filter { it.first >= 0 }.minByOrNull { it.first }?.second
        return named ?: if (Regex("\\bst# ?\\d+ ?op# ?\\d+").containsMatchIn(t)) "Walmart" else null
    }

    private val months = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
    private val dates = listOf(
        Regex("\\b(?:$months)[a-z]*\\.? \\d{1,2}(?:, ?\\d{4})?\\b", RegexOption.IGNORE_CASE), Regex("\\b\\d{1,2}/\\d{1,2}/(?:\\d{4}|\\d{2})\\b"), Regex("\\b20\\d{2}-\\d{2}-\\d{2}\\b"),
    )

    /** The day it was bought: the first date that can be, and one next to "delivered" or "order" before others. */
    private fun day(lines: List<String>, today: Int): Int? {
        val found = ArrayList<Pair<Int, Int>>()
        for (l in lines) {
            if (Regex("eligible|return|expire|valid|until", RegexOption.IGNORE_CASE).containsMatchIn(l)) continue
            for (r in dates) for (m in r.findAll(l)) {
                val d = Days.parse(m.value.replace(".", " ").replace(Regex("^([A-Za-z]{3})[a-z]*"), "$1"), today) ?: continue
                if (d in today - 400..today + 1) found.add((if (Regex("deliver|pick(?:ed)? ?up|order|purchase", RegexOption.IGNORE_CASE).containsMatchIn(l)) 0 else 1) to min(d, today))
            }
        }
        // Several about the order: the last of them is when it came.
        val best = found.minOfOrNull { it.first } ?: return null
        return found.filter { it.first == best }.let { l -> if (best == 0) l.maxOf { it.second } else l[0].second }
    }

    // ---- order pages -------------------------------------------------------------------------

    private val gone = Regex("unavailable|out of stock|not available|not received|cancel(?:l)?ed|refunded|couldn'?t (?:get|find)|sold out", RegexOption.IGNORE_CASE)
    private val part = Regex("^(?:\\d+\\s+)?(?:items? )?(?:shopped|weight[- ]adjusted|substitut\\w+|substitutions?|delivered|received|picked up|unavailable(?: items?)?|out of stock|cancel(?:l)?ed|refunded|not available|items? (?:delivered|received|shipped)|items?|products?)(?: \\(?\\d+\\)?)?:?$", RegexOption.IGNORE_CASE)
    private val junk = Regex(
        "^(?:order ?(?:#|number|details|again|placed|date)|\\d{1,2}:\\d{2}|delivery (?:from|to|address|instructions)|delivered\\b|deliver(?:s|y) by|pick(?:ed)? ?up\\b(?! truck)|ready (?:for|by|at)\\b|curbside|in-?\\s?(?:store|club) (?:purchase|pick)|shipping\\b|shipped|ship to|arriv(?:es|ed|al|ing)|returns?\\b|reviews?\\b|write a|buy (?:it )?again|add to|remove\\b|reorder|view\\b|see (?:all|more|details|less)|show (?:more|less)|track\\b|get help|need help|chat\\b|start (?:a\\b|return)|leave (?:a\\b|feedback)|sold (?:and shipped )?by|fulfilled by|shopped by|free (?:returns?|shipping|pick ?up|delivery|\\d+[- ]day)|\\d+ (?:of \\d+ )?items?\\b(?: \\w+)?$|subscri(?:be|ption)|digital (?:receipt|coupon)|seller\\b|(?:complete|current|placed|shopping|hello|hi|thanks)(?:,|\\W*$)|placed on|on the way|purchase history|my items|your (?:\\w+ )?(?:items?|orders?|receipt|purchase|delivery|pick ?up|package|driver|shopper|substitut)|(?:items?|products?|description)(?: (?:name|description|no\\.?|number|#|qty|quantity|unit|price|each|cost|ext(?:ended)?\\.?|total|amount|sku|upc))+$|(?:allow|don'?t|do not|no) (?:allow )?substitut|thanks for|thank you|(?:store|club) location|edit (?:order|items?)|print (?:receipt|invoice|order)|download\\b|captured|unit price|price per|priced per|snap\\b(?! ?pea)|ebt\\b|item ?(?:#|no\\.? ?\\d|number|id)|sku\\b|upc\\b|best ?(?:seller|match)|rollback|reduced price|clearance|popular pick|from savings|was \\$|member savings|instant savings|you save|gift eligible|bought\\b|times? purchased|rate (?:it|this|your|the|items?|order)|tell us|how was|receipt\\b|barcode\\b|membership\\b|return eligible|final price|ea\\.?$|protection plan|warranty|continue shopping|today\\b|yesterday\\b|wi-?fi|\\d{1,3}%$|(?:add|help|edit|share|print|home|search|account|cart|menu|back|next|close|continue|rate|cards?|avg|each|lte|5g|protection|shop|orders?|deals|save|more|options|price|(?:item|total|unit) price|departments)\\W*$|skip to|you (?:might|may) also|recommended|similar items|frequently)",
        RegexOption.IGNORE_CASE,
    )
    /** What kind of a thing it is, on a line of its own: "Flavor: Original", "Multipack Quantity: 1". */
    private val sort = Regex("^(multi-?pack quantity|pack(?:age)? (?:quantity|size)|size|(?:actual )?colou?r|flavou?r|scent|style|variant|count(?: per pack)?|condition|model)\\s?:\\s*(.*?)\\s*(?=\\b(?:qty|quantity)\\b|\\$|$)", RegexOption.IGNORE_CASE)
    /** A size or a weight with nothing else on the line. */
    private val only = Regex("^(\\d+(?:\\.\\d+)?)\\s?-?\\s?(fl\\.? ?oz|oz|lbs?|kg|g|ct|count|pk|pack|gal|gallon|qt|l|ml)\\.?$", RegexOption.IGNORE_CASE)

    private class Line2(var name: String) { var count: Int? = null; var total: Double? = null; var each: Double? = null; var weight: Amt? = null; var rows = 1; var gone = false; var food: Boolean? = null; /** The price just above the name. */ var above: Double? = null }

    private fun page(lines: List<String>): List<Bought> {
        val out = ArrayList<Line2>()
        var now: Line2? = null
        var missing = false
        var over = false
        /** The next one is what was ordered, not what came. */
        var asked = false
        fun words(s: String) = s.count { it.isLetter() } >= 3
        fun bare(s: String): String = s.replace(qty, " ").replace(Regex(dollars.pattern + "\\s*(?:ea|each)\\b\\.?", RegexOption.IGNORE_CASE), " ").replace(dollars, " ").replace(Regex("^x ?\\d+\\b|^\\d+ ?x\\b", RegexOption.IGNORE_CASE), " ").replace(Regex("^[\\s•·|:;,.\\-–—*]+|[\\s•·|:;\\-–—*]+$"), "").replace(Regex("\\s+"), " ").trim()
        // Is the price on the line of the name, or on one of its own below it?
        val beside = lines.count { l -> dollars.containsMatchIn(l) && words(bare(l)) && !summary.containsMatchIn(l) && !junk.containsMatchIn(l) }
        val below = lines.count { l -> dollars.containsMatchIn(l) && !words(bare(l)) }
        val inline = beside > below
        /** "Total" before this line is for one of the things; after it, for the order. */
        val last = lines.indexOfLast { qty.containsMatchIn(it) }
        /** A price that hasn't had a name after it yet. */
        var loose: Double? = null
        var above = false

        for ((i, raw) in lines.withIndex()) {
            var r = raw.trim()
            if (part.matches(r)) { now = null; over = false; loose = null; missing = gone.containsMatchIn(r); continue }
            sort.find(r)?.let { m ->
                // "Size: 128 fl oz" only says something when the name doesn't.
                now?.let { if (Regex("size|count", RegexOption.IGNORE_CASE).containsMatchIn(m.groupValues[1]) && size(it.name).first == null) it.name = it.name.trimEnd(',', ' ') + ", " + m.groupValues[2] + (if (m.groupValues[2].all { c -> c.isDigit() }) " count" else "") }
                r = r.substring(m.range.last + 1).trim()
            }
            if (r.isEmpty() || isStore(r)) continue
            only.find(r)?.let { m ->
                now?.let { n ->
                    val u = U.of(m.groupValues[2].lowercase())
                    if (size(n.name).first == null) n.name = n.name.trimEnd(',', ' ') + ", $r"
                    // "Tray, 4.7 - 6.1 lb" and then "5.21 lb": what this one weighed.
                    else if (n.weight == null && (n.count ?: 1) == 1 && '.' in m.groupValues[1] && u?.kind == Kind.MASS && Regex("\\d ?- ?\\d|\\bper (?:lb|pound)", RegexOption.IGNORE_CASE).containsMatchIn(n.name)) n.weight = Amt(m.groupValues[1].toDouble(), u)
                }
            }
            if (only.matches(r)) continue
            val sum = summary.containsMatchIn(r)
            if (sum && (i > last || now?.count == null || !dollars.containsMatchIn(r))) { now = null; loose = null; if (i > last) over = true; continue }
            if (over) { if (!qty.containsMatchIn(r)) continue else over = false }
            if (dates.any { d -> d.find(r)?.let { it.value.length >= r.length - 6 } == true }) continue
            if (Regex("^(?:original(?:ly)?(?: ordered| item)?|you ordered|requested)\\b:?", RegexOption.IGNORE_CASE).find(r)?.also { x -> if (!words(bare(r.substring(x.range.last + 1)))) asked = true } != null) continue
            if (Regex("^(?:substituted|replaced) (?:with|by)|^replacement(?! for)", RegexOption.IGNORE_CASE).containsMatchIn(r)) {
                // What was asked for didn't come; the next one did.
                (now ?: out.lastOrNull())?.gone = true
                now = null
                val rest = bare(r.replace(Regex("^(?:substituted|replaced) (?:with|by):?|^replacement:?", RegexOption.IGNORE_CASE), ""))
                if (words(rest)) now = Line2(rest).also { out.add(it) }
                continue
            }
            if (Regex("^(?:substituted? for|subbed for|replacement for|instead of|in place of)", RegexOption.IGNORE_CASE).containsMatchIn(r)) continue
            val n = now
            if (Regex("\\b(?:snap|ebt)\\b.*eligible", RegexOption.IGNORE_CASE).containsMatchIn(r)) { n?.food = true; continue }
            Regex("(?:final |approx\\.? |est\\.? )?(?:weight|wt)\\.?:?\\s*(\\d+(?:\\.\\d+)?)\\s*(lbs?|oz|kg|g)\\b", RegexOption.IGNORE_CASE).find(r)?.let { m -> n?.weight = Amt(m.groupValues[1].toDouble(), U.of(m.groupValues[2])!!) }
            if (Regex("^(?:final |approx\\.? |est\\.? )?(?:weight|wt)\\b", RegexOption.IGNORE_CASE).containsMatchIn(r) && !dollars.containsMatchIn(r)) continue
            if (junk.containsMatchIn(r)) { if (Regex("^was\\b|savings", RegexOption.IGNORE_CASE).containsMatchIn(r)) continue; if (!dollars.containsMatchIn(r)) continue }

            val q = qty.find(r)?.groupValues?.get(1)?.toIntOrNull() ?: Regex("^(\\d{1,2}) ?(?:x\\b|[×@] ?(?=\\$))|^x ?(\\d{1,2})\\b", RegexOption.IGNORE_CASE).find(r)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() }
            // "Qty 10.500 gal" is fuel.
            if (Regex("\\bqty \\d+\\.\\d+ ?gal", RegexOption.IGNORE_CASE).containsMatchIn(r)) { out.remove(n); now = null; continue }
            val per = Regex("(?:/|per |^)\\s?(?:lb|oz|fl oz|ea|each|ct|count|100)\\b|\\bea\\.?$|\\beach$|¢", RegexOption.IGNORE_CASE).containsMatchIn(r)
            val money = dollars.findAll(r).map { amount(it) }.toList()
            var text = if (sum) null else bare(r).takeIf { words(it) && !junk.containsMatchIn(it) }
            // A table: "Whole Milk 1 gal  2  $3.12  $6.24".
            val row = if (money.size == 2) (q?.toDouble() ?: text?.let { Regex(" (\\d{1,3})$").find(it)?.groupValues?.get(1)?.toDouble() })?.takeIf { abs(it * money[0] - money[1]) < 0.02 }?.toInt() else null
            if (row != null && q == null) text = text?.replace(Regex(" \\d{1,3}$"), "")
            if (text != null && !(per && money.isNotEmpty() && text.length < 12)) {
                val done = n != null && (n.count != null || n.total != null || n.weight != null)
                val goesOn = n != null && n.rows < 5 && (!done || (inline && n.count == null && money.isEmpty()))
                if (goesOn && n != null) { n.name += " " + text; n.rows++ } else now = Line2(text).also { it.gone = missing || asked; asked = false; if (money.isEmpty()) it.above = loose; out.add(it) }
                loose = null
            } else if (money.isNotEmpty() && !per && !sum) { loose = money[0]; if (now == null) above = true }
            val to = now ?: continue
            if (q != null && q in 1..200) to.count = q
            if (row != null && to.total == null) { to.count = row; to.each = money[0]; to.total = money[1] }
            else if (money.isNotEmpty()) {
                if (per && money.size == 1) to.each = to.each ?: money[0]
                else if (to.total == null) to.total = money[0]
                // "$10.50, Qty 2, $21.00": the first was for one.
                else if (to.total!! * (to.count ?: 1) in money[0] - 0.02..money[0] + 0.02) { to.each = to.total; to.total = money[0] }
            }
        }
        // Some pages have the price first, then the name. Read the usual way, each would get the next one's.
        if (above && out.isNotEmpty() && out.all { it.above != null }) for (l in out) l.total = l.above
        // Is "$0.86" next to "Qty 3" for one of them, or for all three? What the order comes to tells.
        val stated = lines.indices.filter { Regex("total", RegexOption.IGNORE_CASE).containsMatchIn(lines[it]) }.flatMap { i -> dollars.findAll(lines[i]).toList().ifEmpty { lines.getOrNull(i + 1)?.let { dollars.findAll(it).toList() }.orEmpty() } }.map { amount(it) }
        val came = out.filter { !it.gone && it.total != null }
        fun all(l: Line2) = if (l.each == null && l.weight == null) l.total!! * (l.count ?: 1) else l.total!!
        fun fits(d: Double) = stated.any { abs(it - d) < 0.015 }
        if (!fits(came.sumOf { it.total!! }) && fits(came.sumOf { all(it) })) for (l in came) l.total = cents(all(l))
        return out.filter { it.name.count { c -> c.isLetter() } >= 3 && (it.count != null || it.total != null || it.weight != null) }.map { l ->
            val c = if (l.weight != null) 1 else l.count ?: 1
            // Some pages show the names as the register has them: "GV WHL MLK".
            Bought(l.name.trim(), count = c, price = l.total?.let { cents(it / c) } ?: l.each, weight = l.weight, food = l.food, missing = l.gone, short = !Regex("[a-z]{3}").containsMatchIn(l.name))
        }
    }

    /** The store's sign at the top, and not something bought. */
    private fun isStore(line: String): Boolean {
        val x = Names.fold(line).lowercase().filter { it.isLetter() }
        return lists.stores.any { (_, name) -> x.startsWith(name.lowercase().filter { it.isLetter() }) && x.drop(name.count { it.isLetter() }) in setOf("", "com", "supercenter", "receipt", "purchase", "order") }
    }

    /** "$3.48", "$3 48", "$348" (the small cents run together), "$1,204.10". */
    private fun amount(m: MatchResult): Double {
        val whole = m.groupValues[1].replace(",", "")
        val c = m.groupValues[2].ifEmpty { m.groupValues[3] }
        return if (c.isNotEmpty()) "$whole.$c".toDouble() else if (whole.length >= 3) whole.toDouble() / 100 else whole.toDouble()
    }

    private fun cents(d: Double) = Math.rint(d * 100) / 100

    // ---- register receipts -------------------------------------------------------------------

    private val end = Regex("^(.*?)\\s*(-)?\\s?\\$?\\s?$MONEY\\s?(-)?\\s?([A-Z*]{0,2})\\s?(-)?$")
    private val stop = Regex("^\\W*(?:sub ?-?total|s[uo]b[tl]otal|total\\b|\\*+ ?total|balance|bal due|amount due)", RegexOption.IGNORE_CASE)
    private val skip = Regex(
        "^tend(?:er)?\\b|\\b(?:tax ?\\d?|(?:card|cash|gc|mc) tend(?:er)?|change due|change|visa|debit|credit|mastercard|cash|account|approval|auth|ref ?#|trans|terminal|items? sold|item count|you saved|savings?|regular price|card price|reg price|bottle dep|deposit|crv|bag fee|fee|points|rewards?|loyalty|member ?#|membership|cashier|manager|mgr|store ?#|store|st#|op#|te#|tr#|tc#|phone|save money|live better|thank you|www|http|signature|aid|feedback|survey|id ?#|coupon total|net |purchase|payment|ebt|snap(?! ?pe?a)|fs total)\\b",
        RegexOption.IGNORE_CASE,
    )
    /** Never an item, even with numbers on it: the store's own lines at the top. */
    private val header = Regex("\\b(?:ST|OP|TE|TR|TC|REG|STORE|CLUB) ?# ?\\d|\\b[A-Z]{2} \\d{5}(?:-\\d{4})?$|\\b\\d{3}[-) ]+\\d{3}-\\d{4}\\b|\\b(?:BLVD|AVE|HWY|STREET|ROAD|RD|DR|LN|PKWY)\\b\\.?$")
    private val many = Regex("(\\d{1,3})\\s*(?:@|AT|X)\\s*(?:(\\d{1,2})\\s*(?:FOR|/)\\s*)?\\$?\\s?$MONEY", RegexOption.IGNORE_CASE)
    private val weighed = Regex("(\\d{1,3}[.,]\\s?\\d{1,3})\\s*(LBS?|KG|OZ|1b|Ib)\\b\\.?\\s*(?:@|AT|X)?", RegexOption.IGNORE_CASE)
    private val offFood = Regex("^(?:household|gen(?:eral)? ?(?:merch\\w*|mdse)|gm|health.*beauty|hba|hbc|pet|pets|apparel|pharmacy|floral|electronics|cleaning|cleaning supplies|paper goods|paper products|paper)$", RegexOption.IGNORE_CASE)
    private val onFood = Regex("^(?:grocery|produce|meat|dairy|frozen(?: foods?)?|deli|bakery|seafood|refrig\\w*|beverages?|snacks)$", RegexOption.IGNORE_CASE)

    private val pays = Regex("^\\$? ?$MONEY ?-? ?[A-Z]{0,2}$")
    private val counts = Regex("^[\\dOoIlSB]{9,14} ?[A-Z]{0,2}$")
    private val about = Regex("^(?:YOUR )?(?:ORDER|INVOICE|RECEIPT|TRANSACTION|CONFIRMATION|MEMBER(?:SHIP)?|TRACKING|PHONE)\\b ?(?:#|:|NO\\b|NUM|ID\\b|DATE|\\d)")

    /** Text copied from a page can have a register's line in pieces: the name, its number, its price. */
    private fun inOnePiece(l: List<String>): List<String> {
        val out = ArrayList<String>()
        for (x in l) {
            val up = out.lastOrNull()?.uppercase()
            // "2.42 LB @ 1 LB /0.58" and "4 AT 1 FOR 0.86" have one price already; what it came to is still missing.
            val scale = up?.let { weighed.find(it) }?.takeIf { it.range.first <= 3 }
            val open = up != null && when (Regex(MONEY).findAll(if (scale != null) up.substring(scale.range.last + 1) else up).count()) { 0 -> true; 1 -> scale != null || (many.find(up)?.range?.first ?: 9) <= 6; else -> false }
            val y = x.uppercase().trim()
            if (open && (pays.matches(y) || (counts.matches(y) && code(up!!) == null && up.count { it.isLetter() } >= 3))) out[out.size - 1] += " $x" else out.add(x)
        }
        return out
    }

    /** A table's line: "LARGE EGGS 24 CT  2  $9.84" and what it comes to, or the price first and then how many. */
    private fun tabled(name: String, price: Double): Pair<String, Int>? {
        val a = Regex("^(.*[A-Z)%].*?) (\\d{1,3}) (?:@ ?|X )?\\$? ?(\\d{1,4}\\.\\d{2})$").find(name)?.let { Triple(it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3].toDouble()) }
        val b = a ?: Regex("^(.*[A-Z)%].*?) \\$? ?(\\d{1,4}\\.\\d{2}) (?:X )?(\\d{1,3})$").find(name)?.let { Triple(it.groupValues[1], it.groupValues[3].toInt(), it.groupValues[2].toDouble()) } ?: return null
        return if (b.second in 1..200 && abs(b.second * b.third - price) < 0.02) b.first to b.second else null
    }

    private class Till(var name: String, val code: String?, var flag: Boolean?, var total: Double?) { var count = 1; var weight: Amt? = null; var out = false }

    /** The long number on a register line, and what's around it. */
    private class Coded(val before: String, val code: String, val after: String)

    private fun code(line: String): Coded? {
        for (m in Regex("(?<![\\w.,/$])[\\dOoIlSB]{4,14}(?=[KFX]{0,2}(?:\\s|$))").findAll(line)) {
            val d = m.value.map { c -> when (c) { 'O', 'o' -> '0'; 'I', 'l' -> '1'; 'S' -> '5'; 'B' -> '8'; else -> c } }.joinToString("")
            if (m.value.count { it.isDigit() } < m.value.length * 0.7) continue
            // A year, a price without its point, or "7000" in a name isn't an item number.
            if (d.length < 5 && m.range.first > 2) continue
            return Coded(line.substring(0, m.range.first).trim(), d, line.substring(m.range.last + 1).trim())
        }
        return null
    }

    private fun register(lines: List<String>): List<Bought> {
        val out = ArrayList<Till>()
        var ahead: Triple<Int, Double, Amt?>? = null
        var over = false
        var voids = false
        var aside = false
        var off = 1
        /** A name with no price yet: "WT GRAPES", weighed on the next line. */
        var alone: String? = null
        val sams = Regex("^(?:[A-Z] )?\\d{5,10} \\S").let { r -> lines.count { r.containsMatchIn(it) } } >= 2
        for (raw in inOnePiece(lines)) {
            val r = raw.uppercase().replace(Regex("\\s+"), " ").trim()
            // "TOTAL 2% YOGURT 068954400123" has an item's number, so it's one.
            if (stop.containsMatchIn(r.replace('0', 'O')) && (code(r)?.code?.length ?: 0) < 9) { over = true; continue }
            if ((header.containsMatchIn(r) || about.containsMatchIn(r)) && end.find(r) == null) continue
            if (Regex("VOID(?:ED)? (?:ENTRY|ITEM)|^\\*+ ?VOID").containsMatchIn(r)) { voids = true; continue }
            if (offFood.matches(r)) { aside = true; continue }
            if (onFood.matches(r)) { aside = false; continue }
            // A photo can lose the point in a price: "990312230 EM BFBN BURF 12 86 N".
            val m = end.find(r) ?: if (code(r) == null) null else Regex("^(.*?[A-Z].*?) (\\d{1,3}) (\\d{2}) ?([A-Z]{0,2})$").find(r)?.let { x -> end.find("${x.groupValues[1]} ${x.groupValues[2]}.${x.groupValues[3]} ${x.groupValues[4]}".trim()) }
            val price = m?.let { "${it.groupValues[3]}.${it.groupValues[4]}".toDouble() }
            val minus = m != null && (m.groupValues[2].isNotEmpty() || m.groupValues[5].isNotEmpty() || m.groupValues[7].isNotEmpty())
            val left = (m?.groupValues?.get(1) ?: r).trim()
            val coded = code(left)
            // After the total only a line with its own number can still be an item (a second photo).
            if (over && (coded == null || price == null)) continue

            // "4 AT 1 FOR 0.86  3.44", "2 @ 3.99", "2.42 lb @ 1 lb /0.58  1.40"
            val w = weighed.find(r)
            val c = many.find(r)
            if (coded == null && (w != null && w.range.first <= 3 || c != null && c.range.first <= 6)) {
                val count = if (w != null && w.range.first <= 3) 1 else c!!.groupValues[1].toInt()
                val each = if (w != null && w.range.first <= 3) price ?: 0.0 else ("${c!!.groupValues[3]}.${c.groupValues[4]}".toDouble() / (c.groupValues[2].toDoubleOrNull() ?: 1.0))
                val amt = w?.takeIf { it.range.first <= 3 }?.let { x -> x.groupValues[1].replace(',', '.').replace(" ", "").toDoubleOrNull()?.let { n -> Amt(n, U.of(x.groupValues[2].lowercase().replace("1b", "lb").replace("ib", "lb").trimEnd('s')) ?: U.LB) } }
                // The number after "@" is the price of one; another one after it is what it came to.
                val total = if (amt != null) price?.takeIf { Regex("$MONEY\\D+$MONEY|$MONEY\\s?[A-Z]{0,2}$").containsMatchIn(r.substring(w!!.range.last + 1)) } else price?.takeIf { r.length > (c!!.range.last + 3) }
                if (minus) { ahead = null; off = count; continue }
                alone?.let { a -> if (total != null) out.add(Till(a, null, null, null)) }
                alone = null
                val last = out.lastOrNull()
                when {
                    last != null && last.total == null -> { last.total = total ?: cents(count * each); last.count = count; last.weight = amt }
                    last != null && total == null && amt == null && abs(last.total!! - count * each) < 0.02 && count > 1 && last.count == 1 -> last.count = count
                    last != null && total != null && last.total == total && last.count == 1 && last.weight == null -> { last.count = count; last.weight = amt }
                    else -> ahead = Triple(count, each, amt)
                }
                continue
            }
            if (minus) {
                // Money off one of the things above, or one that was taken back.
                val name = (coded?.let { (it.before + " " + it.after).trim() } ?: left).replace(Regex("^(?:[A-Z] )*INST(?:ANT)? SV\\w*|^COUPON|^/|[^A-Z ]"), " ").replace(Regex("\\s+"), " ").trim()
                val of = out.filter { t -> (coded != null && t.code != null && (t.code.trimStart('0').startsWith(coded.code.trimStart('0')) || coded.code.trimStart('0').startsWith(t.code.trimStart('0')) || left.contains(t.code.trimStart('0')))) || (name.length >= 4 && t.name.startsWith(name.take(9))) }
                val to = of.lastOrNull()
                if (to != null) {
                    if (voids || abs((to.total ?: 0.0) - price!!) < 0.005) out.remove(to)
                    // "2 @ 2.00-" and then 4.00 off: for both of them.
                    else if (off > 1 && of.size >= off) for (t in of.takeLast(off)) t.total = cents((t.total ?: 0.0) - price / off)
                    else to.total = cents((to.total ?: 0.0) - price)
                }
                off = 1
                voids = false
                continue
            }
            if (skip.containsMatchIn(left) && coded == null) continue
            if (coded == null && price == null) { alone = left.removePrefix("WT ").takeIf { x -> x.count { it.isLetter() } >= 4 && x.none { it == ':' } && !header.containsMatchIn(r) }; continue }
            alone = null

            var name: String
            var flag: Boolean? = null
            var number: String? = null
            if (coded != null) {
                val lead = coded.before.count { it.isLetter() } < 3
                number = coded.code
                if (lead) {
                    // Sam's Club and Costco: the number, the name (cut at 11 letters), then F for food.
                    if (coded.before == "E" || coded.before.endsWith(" E")) flag = true
                    name = coded.after
                    if (name.matches(Regex(".* F$"))) { name = name.dropLast(2); flag = true } else if (sams && name.length in 11..13 && name.endsWith("F")) { name = name.dropLast(1); flag = true }
                } else {
                    // Walmart: the name, the barcode, then F for food.
                    name = coded.before
                    val tail = Regex("[KFX]{1,2}$").find(left.substringAfter(' '))?.value ?: coded.after
                    if (Regex("(?:^|[\\dK ])F\\b").containsMatchIn(coded.after) || coded.after == "F" || Regex("\\d(?:K|X)?F$").containsMatchIn(left)) flag = true else if (tail.isEmpty()) flag = null
                }
            } else name = left.replace(Regex("\\s+(?:F|FS|T|B|N|X)$"), "")
            val times = price?.let { tabled(name, it) }?.also { name = it.first }?.second
                ?: Regex("^(\\d{1,2}) ?QTY |^(\\d{1,2}) ?X (?=[A-Z])").find(name)?.also { name = name.substring(it.range.last + 1) }?.let { (it.groupValues[1] + it.groupValues[2]).toInt() } ?: 1
            name = mend(name.replace(Regex("^[^A-Z0-9]+|[^A-Z0-9%)]+$"), "").trim())
            if (name.count { it.isLetter() } < 2) continue
            if (voids) { voids = false; out.removeAll { it.code != null && it.code == number }; continue }
            val t = Till(name, number, flag, price)
            t.out = aside
            t.count = times.coerceIn(1, 200)
            ahead?.let { (n, each, amt) ->
                if (price != null && amt != null) t.weight = amt
                else if (price != null && abs(n * each - price) < 0.02) t.count = n
                ahead = null
            }
            out.add(t)
        }
        // When some lines say they're food, the ones that don't are not.
        val marks = out.count { it.flag == true } >= 2
        val merged = LinkedHashMap<String, Till>()
        for (t in out) {
            if (t.total != null && t.total!! <= 0) continue
            // No price anywhere: only believed when it has a real item number.
            if (t.total == null && (t.code == null || t.code.length < 8)) continue
            val k = (t.code ?: "") + "|" + t.name + "|" + t.total?.let { cents(it / t.count) } + "|" + t.weight
            val had = merged[k]
            if (had == null || t.weight != null) merged[if (had == null) k else k + "|" + merged.size] = t else { had.count += t.count; had.total = had.total?.plus(t.total ?: 0.0) }
        }
        return merged.values.map { t -> Bought(t.name, t.code, t.count, t.total?.let { cents(it / t.count) }, t.weight, if (t.out) false else t.flag ?: if (marks) false else null, short = true) }
    }

    private val alike = mapOf('0' to "O", '1' to "IL", '5' to "S", '6' to "G", '8' to "B")

    /**
     * Read out of a photo, an O is often a 0, an I a 1, an S a 5 and a B an 8. Inside a word that's
     * put right when it makes a word the app knows: "M0ZZ", "BUTTERM1LK", "160Z".
     */
    private fun mend(name: String): String = name.split(' ').joinToString(" ") { w ->
        Regex("^(\\d+(?:\\.\\d+)?)0Z$").find(w)?.let { return@joinToString it.groupValues[1] + "OZ" }
        if (w == "0Z") return@joinToString "OZ"
        if (w.none { it in alike } || w.count { it.isLetter() } < 2 || sized.matches(w)) return@joinToString w
        var ways = listOf("")
        for (c in w) ways = alike[c]?.takeIf { ways.size < 40 }?.let { l -> ways.flatMap { x -> l.map { x + it } + (x + c) } } ?: ways.map { it + c }
        fun known(x: String) = x.length >= 3 && x.lowercase().let { it in lists.short || it in lists.parts || Names.singular(it) in lists.parts }
        ways.firstOrNull { known(it) } ?: w.replace(Regex("(?<![0-9.])0(?=[A-Z])|(?<=[A-Z])0(?![0-9])"), "O")
    }

    // ---- what the things are -----------------------------------------------------------------

    /**
     * The barcodes a number on a receipt may stand for. Walmart prints a product's barcode with a
     * zero in front and without its last digit, which only checks the others.
     */
    fun barcodes(code: String): List<String> {
        val d = code.filter { it.isDigit() }
        val out = ArrayList<String>()
        if (d.length in 11..13) {
            val body = d.takeLast(11)
            if (d.length == 11 || d.dropLast(11).all { it == '0' }) out.add(body + Barcode.checkDigit(body))
            if (d.length == 13 && d[0] == '0' && d[1] != '0') d.drop(1).let { out.add(it + Barcode.checkDigit(it)) } // a 13-digit one from abroad
        }
        Barcode.of(d)?.code?.let { out.add(it) }
        return out.distinct().filter { it.trimStart('0').length >= 6 }
    }

    /** The produce number in a code: "000000004011" and "94011" (organic) are bananas. */
    fun produce(code: String): String? {
        val n = code.trimStart('0')
        return lists.plu[n] ?: if (n.length == 5 && (n[0] == '9' || n[0] == '8')) lists.plu[n.drop(1)] else null
    }

    private val sized = Regex("^(\\d+(?:\\.\\d+)?)(OZ|Z|LBS?|#|CT|PK|GAL|GL|QT|PT|LT|L|ML|FO|FZ|FLOZ|KG|G|DZ|P)$", RegexOption.IGNORE_CASE)

    /** "GV HVY CRM 32Z" -> "Great Value heavy cream 32 oz". Words it doesn't know stay as they are. */
    fun spell(printed: String): String {
        val w = Names.fold(printed).lowercase().replace(Regex("(?<![\\d.])(\\d+(?:\\.\\d+)?) (?=(?:oz|lbs?|ct|pk|gal|qt|pt|ml|kg|dz)\\b)"), "$1").replace("&", " ").replace(Regex("[^a-z0-9.%#'/ ]+"), " ").replace(Regex("(?<=[a-z])/|/(?=[a-z])"), " ").split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var i = 0
        while (i < w.size) {
            val two = if (i + 1 < w.size) lists.short[w[i] + " " + w[i + 1]] else null
            if (two != null) { out.add(two); i += 2; continue }
            val x = w[i++]
            val m = sized.find(x)
            out.add(
                when {
                    m != null -> m.groupValues[1] + " " + when (m.groupValues[2].uppercase()) { "OZ", "Z" -> "oz"; "LB", "LBS", "#" -> "lb"; "CT" -> "count"; "PK", "P" -> "pack"; "GAL", "GL" -> "gal"; "QT" -> "qt"; "PT" -> "pt"; "FO", "FZ", "FLOZ" -> "fl oz"; "DZ" -> "dozen"; "KG" -> "kg"; "G" -> "g"; "ML" -> "ml"; else -> "L" }
                    else -> lists.short[x] ?: if (x.length >= 6 && x.all { it.isLetter() } && x !in lists.parts) apart(x) ?: x else x
                },
            )
        }
        return out.joinToString(" ")
    }

    /** "ltstringchs" -> "light string cheese": a long word that's really several squeezed ones, when all of it fits. */
    private fun apart(s: String): String? {
        val best = arrayOfNulls<List<String>>(s.length + 1)
        best[0] = emptyList()
        for (i in s.indices) {
            val so = best[i] ?: continue
            for (j in i + 2..min(s.length, i + 14)) {
                val v = lists.parts[s.substring(i, j)] ?: continue
                val had = best[j]
                if (had == null || so.size + 1 < had.size) best[j] = so + v
            }
        }
        return best[s.length]?.takeIf { it.size in 2..4 }?.joinToString(" ")
    }

    /** Paper towels, shampoo, dog food. */
    fun notFood(name: String, food: Food?): Boolean {
        val n = Names.fold(name).lowercase()
        return lists.notFood.containsMatchIn(n) || (food == null && lists.maybeNot.containsMatchIn(n))
    }

    /** The size a full product name gives: "Great Value Black Beans, 15 oz Can, 4 Pack" is four of 15 oz. */
    fun size(name: String): Pair<Amt?, Int> {
        val s = Num.plain(name.lowercase()).replace(Regex("(\\d+(?:\\.\\d+)?) ?%"), " ")
        val found = Regex("(\\d+(?:\\s+\\d+/\\d+|/\\d+|\\.\\d+)?|\\.\\d+)\\s?-?\\s?(fl\\.? ?oz|fluid ounces?|ounces?|oz|pounds?|lbs?|gallons?|gal|quarts?|qt|pints?|pt|liters?|litres?|l|ml|kg|grams?|g|count|ct|dozen|pack|pk|pc|pieces?|each|bags?|cans?|bottles?|cartons?|cups?|sticks?|rolls?|pouches|loaf)\\b\\.?").findAll(s).mapNotNull { m ->
            val n = Num.read(m.groupValues[1])?.first ?: return@mapNotNull null
            n to m.groupValues[2]
        }.toList()
        val amt = found.firstNotNullOfOrNull { (n, u) -> U.of(u.replace(".", "").replace("fluid ounces", "fluid ounce").replace(Regex("fl ?oz"), "fl oz"))?.takeIf { it.kind != Kind.COUNT }?.let { Amt(n, it) } }
            ?: if (Regex("(?:^|, ?| )(?:1 )?gallon\\b").containsMatchIn(s) && !s.contains("half gallon")) Amt(1.0, U.GAL) else if ("half gallon" in s) Amt(0.5, U.GAL) else null
        val packs = found.firstOrNull { it.second in setOf("pack", "pk", "cans", "can", "bottles", "cartons", "cups", "pouches") }?.first?.toInt()?.takeIf { it in 2..48 } ?: 1
        val pieces = found.firstOrNull { it.second in setOf("count", "ct", "each", "pc", "piece", "pieces") }?.first
        // "5.3 oz, 4 Count" is four cups of that; "20 oz, 10 Count" is ten tortillas that weigh 20 oz.
        // And a case of water, 40 bottles of 16.9 fl oz, is one package with all of them.
        val cups = amt != null && pieces != null && pieces in 2.0..60.0 && amt.n * amt.u.base <= (if (amt.u.kind == Kind.VOLUME) 1010.0 else 8.05 * U.OZ.base)
        val dozen = found.firstOrNull { it.second == "dozen" }?.first
        return when {
            amt != null -> (if (cups) Amt(amt.n * pieces!!, amt.u) else amt) to packs
            dozen != null -> Amt(dozen * 12, U.EACH) to 1
            pieces != null -> Amt(pieces, U.EACH) to packs
            packs > 1 -> Amt(packs.toDouble(), U.EACH) to 1
            else -> null to 1
        }
    }

    /** What a store's name for something is remembered under. "-" as the food means: leave it out. */
    fun key(store: String?, printed: String): String = "r:" + Names.key(store ?: "") + ":" + Names.fold(printed).lowercase().filter { it.isLetterOrDigit() || it == '%' }

    const val LEAVE_OUT = "-"

    /**
     * The receipt as lines to look over. `find` looks a barcode up (on the phone, or online).
     * What isn't food or didn't come is there too, left out unless it's ticked.
     */
    fun rows(r: Receipt, k: Kitchen, book: FoodBook, today: Int, find: (code: String, food: Boolean) -> Product?): List<SetupRow> = r.items.map { b ->
        val spelled = if (b.short) spell(b.printed) else b.printed
        val known = k.learned[key(r.store, b.printed)]
        val number = b.code
        val plu = number?.let { produce(it) }
        val codes = if (number == null || plu != null || !b.short) emptyList() else barcodes(number)
        val scanned = codes.firstNotNullOfOrNull { c -> k.learned[c]?.let { c to it } }
        val product = if (known != null || scanned != null) null else codes.firstNotNullOfOrNull { c -> find(c, b.food != false)?.let { c to it } }?.takeIf { agrees(spelled, it.second, book) }
        val food = when {
            known != null -> book[known.food]
            scanned != null -> book[scanned.second.food]
            plu != null -> book.match(plu)
            else -> product?.second?.food?.let { book[it] } ?: food(plainName(spelled), book)
        }
        val name = when {
            known != null -> known.label
            scanned != null -> scanned.second.label
            product != null -> product.second.label
            plu != null -> Names.title(plainName(spelled).takeIf { book.match(it) != null } ?: plu)
            // A size or a loose number in a squeezed name isn't part of it; "2% milk" and "80/20" are.
            b.short -> Names.title(plainName(spelled).replace(Regex("(?<= )\\d{1,2}(?= |$)"), "").replace(Regex("\\s+"), " ").trim())
            else -> tidy(Names.title(spelled))
        }
        val (told, packs) = size(if (b.short) spelled else b.printed)
        val written = when {
            // "3L" of onions is what's left of "3LB".
            told != null && b.short && told.u == U.L && food != null && food.category != Category.DRINKS && food.category != Category.OILS && told.n <= 50 -> Amt(told.n, U.LB)
            // "HVY CRM 32": a number alone at the end is the size, in what this food is usually measured in.
            told == null && b.short && food?.pack != null -> Regex(" (8|10|12|14|15|16|18|20|22|24|28|30|32|36|40|42|46|48|52|64|96|128)$").find(b.printed.trim())?.let { Amt(it.groupValues[1].toDouble(), when (food.pack.u.kind) { Kind.VOLUME -> U.FLOZ; Kind.MASS -> U.OZ; Kind.COUNT -> U.EACH }) }
            else -> told
        }
        val loose = food?.category == Category.PRODUCE && (written == null || (written.u == U.EACH && written.n == 1.0)) && b.weight == null && (food.pack == null || food.pack.u.kind == Kind.COUNT || Regex("\\beach\\b", RegexOption.IGNORE_CASE).containsMatchIn(b.printed))
        val size = b.weight ?: known?.size ?: scanned?.second?.size ?: product?.second?.size ?: written ?: if (loose) Amt(1.0, U.EACH) else food?.pack ?: Amt(1.0, U.EACH)
        // Six loose bananas are one bunch of six, not six packages.
        val one = b.weight != null || (loose && b.count > 1 && size.u == U.EACH)
        val not = when {
            b.missing -> "Didn't come"
            known?.food == LEAVE_OUT -> "Left out last time"
            known != null || scanned != null -> null
            notFood(if (b.short) spelled + " " + b.printed else b.printed, food) -> "Not food"
            // Weighed at the register, or with a produce number: that's food without the mark too.
            b.food == false && product == null && plu == null && b.weight == null && !(food != null && "rotisserie" in spelled.lowercase()) -> "Not marked as food"
            else -> null
        }
        SetupRow(
            name = name, food = if (known?.food == LEAVE_OUT || not == "Not food") null else food, size = if (one && b.weight == null) Amt(b.count.toDouble(), U.EACH) else size, count = if (one) 1 else (b.count * (if (b.weight == null && known == null && scanned == null) packs else 1)).coerceIn(1, 200),
            place = known?.place ?: scanned?.second?.place ?: food?.place ?: Place.PANTRY, barcode = scanned?.first ?: product?.first,
            price = b.price?.let { p -> if (one && b.weight == null) cents(p * b.count) else if (packs > 1 && known == null && scanned == null) cents(p / packs) else p }, store = r.store, printed = b.printed, out = not, day = r.day?.takeIf { it <= today },
        )
    }

    /** "Great Value Whole Milk, Gallon, Plastic, Jug, 128 Fl Oz" without how it's packed: the size has a box of its own. */
    fun tidy(name: String): String {
        val parts = name.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val packing = Regex("^(?:each|gallon|half gallon|plastic|jug|bag|box|can|cans|jar|bottle|tub|clamshell|container|carton|pack|tray|bunch|frozen|fresh|refrigerated|shelf[- ]stable|ambient|approximately|priced per pound|family size|party size|value pack|brick|block|pouch|canister|squeeze|resealable|packaging may vary|.*\\b\\d+(?:\\.\\d+)?\\s?-?(?:fl\\.? ?oz|oz|lbs?|ct|count|pack|pk|g|kg|ml|l|liters?|gal|gallon|quart|pint|each|rolls?|inch|bars?|pouches|bottles?|cans?)\\b.*)\\.?$", RegexOption.IGNORE_CASE)
        val first = parts.firstOrNull() ?: return name
        // The size can be in the first part too: "Tyson Chicken Breasts 2.5 lb Bag".
        val head = first.replace(Regex("\\s+\\d+(?:\\.\\d+)?\\s?-?(?:fl\\.? ?oz|oz|lbs?|ct|count|pk|gal|gallon)\\b.*$", RegexOption.IGNORE_CASE), "").trim().ifEmpty { first }
        return (listOf(head) + parts.drop(1).filter { !packing.matches(it) }.take(2)).joinToString(", ")
    }

    /** The food a name says, or else the one its brand does. */
    fun food(name: String, book: FoodBook): Food? {
        book.product(name)?.let { f -> return if (f.key == "pepper" && Regex("\\bpeppers\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)) book["bell-pepper"] ?: f else f }
        // Registers put the thing first: "GRAPES RED SEEDLESS", "LETTUCE ICEBERG".
        val w = name.split(' ').filter { it.isNotEmpty() }
        if (w.size in 2..5) for (i in 1..min(2, w.size - 1)) book.match((w.drop(i) + w.take(i)).joinToString(" "))?.let { return it }
        val n = Names.fold(name).lowercase()
        return lists.brands.firstOrNull { it.first.containsMatchIn(n) }?.let { book[it.second] }
    }

    /** A name without its sizes. */
    private fun plainName(s: String): String = s.replace(Regex("\\b\\d+(?:\\.\\d+)?\\s?(?:oz|lb|count|pack|gal|qt|pt|fl oz|kg|g|ml|l|dozen)\\b", RegexOption.IGNORE_CASE), " ").replace(Regex("\\s+"), " ").trim(' ', ',')

    /** A digit read wrong makes another product's number: the names must have something in common. */
    private fun agrees(spelled: String, p: Product, book: FoodBook): Boolean {
        val brand = lists.brandWords + Names.words(p.brand ?: "")
        val mine = Names.words(plainName(spelled)).filter { it.length >= 3 && it !in brand && it.none { c -> c.isDigit() } }
        if (mine.isEmpty()) return true
        val theirs = Names.words(p.name + " " + (book[p.food]?.name ?: "")).filter { it !in brand }
        if (mine.any { a -> theirs.any { b -> a == b || (a.length >= 4 && b.startsWith(a)) || (b.length >= 4 && a.startsWith(b)) } }) return true
        val f = book.product(mine.joinToString(" ")) ?: return mine.none { w -> book.match(w) != null }
        return p.food != null && (p.food in book.line(f.key) || f.key in book.line(p.food))
    }

    // ---- after it's added --------------------------------------------------------------------

    /** A receipt added twice doubles the kitchen, so each leaves its mark for a while. */
    fun mark(r: Receipt): String = "receipt:" + (r.store ?: "") + ":" + (r.day ?: 0) + ":" + r.items.map { it.printed + it.count + it.price }.sorted().joinToString("|").hashCode()

    /**
     * What came into the kitchen some other way since that day, scanned at home or with a first
     * list of everything, is left out: it's most likely the same milk.
     */
    fun compare(k: Kitchen, rows: List<SetupRow>, day: Int?): List<SetupRow> {
        if (day == null) return rows
        // Checked off the grocery list is something else: the receipt takes the place of those (Actions.add).
        val here = k.packs.filter { it.added >= day && !it.listed && !it.meal }.toMutableList()
        return rows.map { r ->
            if (r.out != null || r.food == null) return@map r
            val same = here.filter { p ->
                p.food == r.food.key && (p.size.u.kind != r.size.u.kind || (p.size.n * p.size.u.base) / (r.size.n * r.size.u.base).coerceAtLeast(1e-9) in 0.75..1.34)
            }.take(r.count)
            if (same.size < r.count) r else { here.removeAll(same); r.copy(out = Setup.HERE) }
        }
    }

    /** Remembers what this store's names stand for, the way they were just put right. */
    fun remember(k: Kitchen, added: List<SetupRow>, left: List<SetupRow>): Kitchen {
        val m = HashMap(k.learned)
        for (r in added) { val p = r.printed ?: continue; val f = r.food ?: continue; m[key(r.store, p)] = Learned(r.name, f.key, r.size, r.place) }
        // Nobody said what it is, twice asked is once too many.
        for (r in left) { val p = r.printed ?: continue; if (r.food == null && r.out != "Didn't come") m[key(r.store, p)] = Learned(r.name, LEAVE_OUT) }
        return k.copy(learned = m)
    }
}

// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/**
 * One ingredient as a recipe writes it. "2 (15-ounce) cans black beans, rinsed" is 2 cans,
 * each = 15 oz, name = "black beans", note = "rinsed".
 */
data class Line(
    val text: String,
    val amt: Amt?,
    val name: String,
    val note: String = "",
    val each: Amt? = null,
    /** Other foods that would do: "vegetable or chicken broth". */
    val or: List<String> = emptyList(),
    /** Not needed to make it: "optional", "for garnish". */
    val optional: Boolean = false,
    /** No real amount: "to taste", "for frying". Nothing is subtracted. */
    val loose: Boolean = false,
)

object Lines {
    private val bullets = Regex("^[\\s•▢☐□◦‣·*\\-–—+]+(?=[^\\s])")
    private val approx = Regex("^(?:about|approximately|approx\\.?|around|roughly|circa|ca\\.?|scant|heaping|heaped|generous|level|rounded|a good|another|an additional|additional|up to|at least|~)\\s+", RegexOption.IGNORE_CASE)
    private val tasteRe = Regex("\\b(?:to taste|as needed|as desired|as required|if needed|to (?:grease|fry|coat|drizzle|dust|brush)|for (?:deep |pan |shallow )?frying|for (?:greasing|brushing|dusting|drizzling|sprinkling|rolling|the pan|coating|oiling))\\b", RegexOption.IGNORE_CASE)
    private val garnishRe = Regex("\\b(?:optional|for (?:garnish(?:ing)?|serving|topping|decoration|decorating|dipping|the table)|to (?:serve|garnish|decorate)|garnish|if desired|if you like)\\b", RegexOption.IGNORE_CASE)
    private const val UNIT_WORD = "(fl\\.?\\s*oz\\.?|fluid\\s+ounces?|[A-Za-z]+)\\.?"
    private val sizeFirst = Regex("^\\(?\\s*(?:about\\s+)?(\\d+(?:\\s+\\d+/\\d+|/\\d+|[.,]\\d+)?)(?:\\s*(?:-|to)\\s*(\\d+(?:[.,]\\d+)?))?\\s*-?\\s*$UNIT_WORD(?:\\s*/[^)]*)?\\s*\\)?\\s*-?\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val eachRe = Regex("^\\(\\s*(?:about\\s+)?(\\d[\\d\\s./,]*)\\s*-?\\s*$UNIT_WORD[^)]*\\)\\s*", RegexOption.IGNORE_CASE)

    // the patterns the functions below use, compiled once
    private val r1 = Regex("\\s+")
    private val r2 = Regex("^(?:for )?the [a-z ]+$", RegexOption.IGNORE_CASE)
    private val r3 = Regex("^((?:.*?\\b)?salt)(?:\\s*(?:and|&|\\+|,|/)\\s*)((?:fresh(?:ly)?\\s+)?(?:ground\\s+|cracked\\s+|coarse\\s+)*(?:black\\s+|white\\s+)?pepper)\\b(.*)$", RegexOption.IGNORE_CASE)
    private val r4 = Regex("lemon|garlic|bell", RegexOption.IGNORE_CASE)
    private val r5 = Regex("\\beach\\b", RegexOption.IGNORE_CASE)
    private val r6 = Regex("^((?:finely |freshly )?(?:grated |squeezed )?(?:zest|juice|rind|peel)(?:\\s*(?:and|&)\\s*(?:zest|juice))?)\\s+(?:of|from)\\s+(.*)$", RegexOption.IGNORE_CASE)
    private val r7 = Regex("^[x×]\\s*(?=\\d)", RegexOption.IGNORE_CASE)
    private val r8 = Regex("^(?:/|\\bor\\b)\\s*")
    private val r9 = Regex("^(?:plus|\\+|and|&)\\s+", RegexOption.IGNORE_CASE)
    private val r10 = Regex("^\\s*of\\b", RegexOption.IGNORE_CASE)
    private val r11 = Regex("^\\s*(?:of|the)\\s+", RegexOption.IGNORE_CASE)
    private val r12 = Regex("\\(([^()]*(?:\\([^()]*\\)[^()]*)*)\\)?")
    private val r13 = Regex("\\s+([,;])")
    private val r14 = Regex("\\s*[,;]\\s*|\\s+[-–—]\\s+")
    private val r15 = Regex("\\s+(?:to taste|as needed|as desired|as required|optional|to (?:grease|fry|coat|drizzle|dust|brush)\\b.*|to serve|to garnish|plus (?:more|extra)\\b.*|for (?:garnish|serving|the|frying|topping|dusting|greasing|drizzling|rolling|sprinkling|brushing|deep|pan|coating|decoration|dipping)\\b.*|at room temperature|(?:mixed|whisked|beaten|combined|dissolved|soaked|diluted|blended|thinned|tossed) (?:with|in|into)\\b.*|\\+ .*|plus \\d.*|if (?:needed|desired).*|cut (?:in|into|to)\\b.*|(?:about|approximately) \\d.*|such as\\b.*|like\\b.*|\\*.*|see notes?.*|or (?:more|less|to taste)\\b.*)$", RegexOption.IGNORE_CASE)
    private val r16 = Regex("\\s+or\\s+", RegexOption.IGNORE_CASE)
    private val r17 = Regex("^\\d[\\d/ .]*(?:cups?|tbsp|tsp|tablespoons?|teaspoons?|oz|ounces?|g|ml)?\\s*", RegexOption.IGNORE_CASE)
    private val r18 = Regex("^(fl\\.?\\s*oz\\.?|fluid\\s+ounces?|fluid\\s+oz)(?=[\\s.,)]|$)\\.?", RegexOption.IGNORE_CASE)
    private val r19 = Regex("^([A-Za-z#]+)\\.?(?=[\\s.,()/]|$)")
    private val r20 = Regex("^([A-Za-z]+)\\.?(?=[\\s.,()]|$)")
    private val r21 = Regex("[\\s-]+")

    fun clean(s: String): String = Html.text(Num.plain(s)).replace(r1, " ").trim()

    /** A heading inside the list: "For the sauce:". */
    fun heading(s: String): String? {
        val t = clean(s)
        if (t.isEmpty() || t.length > 60 || t.first().isDigit()) return null
        if (t.endsWith(":")) return t.dropLast(1).trim()
        if (r2.matches(t) && t.length < 40) return t
        return null
    }

    fun parse(text: String): List<Line> {
        val whole = clean(text).replace(bullets, "").trim()
        if (whole.isEmpty()) return emptyList()
        // "Salt and freshly ground black pepper" is two things.
        val sp = r3.find(whole)
        if (sp != null && !r4.containsMatchIn(whole)) {
            val first = one(sp.groupValues[1].replace(r5, "") + sp.groupValues[3].takeIf { tasteRe.containsMatchIn(it) }.orEmpty(), whole)
            val amt = first.amt.takeIf { r5.containsMatchIn(whole) }
            val second = one(sp.groupValues[2], whole).copy(amt = amt, loose = amt == null)
            return listOf(first.copy(loose = first.amt == null || first.loose), second)
        }
        return listOf(one(whole, whole))
    }

    /** An ingredient given without an amount ("@salt{}" in a Cooklang file): no number is looked for in the name. */
    fun named(name: String, note: String = ""): Line {
        val l = one(name, name, false)
        return if (note.isBlank()) l else l.copy(note = listOf(l.note, note).filter { it.isNotBlank() }.joinToString("; "), optional = l.optional || garnishRe.containsMatchIn(note))
    }

    private fun one(line: String, original: String, numbers: Boolean = true): Line {
        var s = line
        var optional = garnishRe.containsMatchIn(s)
        var loose = tasteRe.containsMatchIn(s)
        s = s.replace(approx, "")

        var amt: Amt? = null
        var each: Amt? = null
        val notes = ArrayList<String>()

        // "Juice of 1 lemon", "Zest and juice of 2 limes"
        val juice = r6.find(s)
        if (juice != null) { notes.add(juice.groupValues[1]); s = juice.groupValues[2] }

        val num = if (numbers) Num.read(s) else null
        if (num != null) {
            val n = if (num.first == num.second) num.first else (num.first + num.second) / 2
            var rest = num.third.trimStart()
            // "2 (15 oz) cans", "1 14-ounce can", "2 x 400g tins"
            val x = r7.find(rest)
            if (x != null) rest = rest.substring(x.range.last + 1)
            val size = if (rest.startsWith("(") || rest.firstOrNull()?.isDigit() == true) sizeFirst.find(rest) else null
            val sizeUnit = size?.let { U.of(it.groupValues[3]) }
            if (size != null && sizeUnit != null && sizeUnit.kind != Kind.COUNT) {
                val one = Num.read(size.groupValues[1])!!.first
                each = Amt(one, sizeUnit)
                val (u, after) = unit(size.groupValues[4])
                amt = Amt(n, u ?: U.EACH)
                rest = after
                if (u == null) { // "2 (6-ounce) salmon fillets": the weight is what matters
                    amt = Amt(n * one, sizeUnit)
                    notes.add("${Num.show(n)} × ${Amt(one, sizeUnit).show()}")
                    each = null
                }
            } else {
                val (u, after) = unit(rest)
                amt = Amt(n, u ?: U.EACH)
                rest = after
                // "1 can (15 oz) black beans"
                val e = eachRe.find(rest)
                if (e != null) {
                    val eu = U.of(e.groupValues[2])
                    val en = Num.read(e.groupValues[1])
                    if (eu != null && en != null && eu.kind != Kind.COUNT) {
                        if (u != null && u.container) each = Amt(en.first, eu)
                        rest = rest.substring(e.range.last + 1)
                    }
                }
                // "1 cup / 240 ml milk", "200g/7oz spaghetti", "1 cup (240 ml) milk"
                val alt = r8.find(rest)
                if (alt != null) {
                    val r2 = Num.read(rest.substring(alt.range.last + 1))
                    if (r2 != null) { val (u2, a2) = unit(r2.third.trimStart()); if (u2 != null && u2 != U.EACH) rest = a2 }
                }
                // "1/4 cup plus 2 tablespoons sugar"
                val more = r9.find(rest)
                if (more != null && u != null) {
                    val r2 = Num.read(rest.substring(more.range.last + 1))
                    if (r2 != null) {
                        val (u2, a2) = unit(r2.third.trimStart())
                        if (u2 != null && u2.kind == u.kind && u.kind != Kind.COUNT) { amt = Amt(n + r2.first * u2.base / u.base, u); rest = a2 }
                    }
                }
            }
            s = rest
        } else if (numbers) {
            // "Pinch of salt", "Handful of basil"
            val (u, after) = unit(s)
            if (u != null && u != U.EACH && r10.containsMatchIn(after)) { amt = Amt(1.0, u); s = after }
        }
        s = s.replace(r11, "").replace(approx, "").trim()

        // Anything in brackets is a note.
        s = r12.replace(s) { m -> m.groupValues[1].trim().takeIf { it.isNotEmpty() }?.let { notes.add(it) }; " " }
        s = s.replace(r1, " ").replace(r13, "$1").trim(' ', ',', ';', '.', '*', ')')

        // The name ends at the first comma, unless what's before it is only description
        // ("boneless, skinless chicken thighs, trimmed").
        val parts = s.split(r14).filter { it.isNotBlank() }
        var name = parts.firstOrNull() ?: ""
        var used = 1
        while (used < parts.size && used < 4 && describes(name)) { name = name + " " + parts[used]; used++ }
        if (used < parts.size) notes.addAll(0, listOf(parts.drop(used).joinToString(", ")))

        // "for garnish" and the like at the end of the name go with the notes.
        val tail = r15
        repeat(3) { tail.find(name)?.let { m -> if (m.range.first > 0) { notes.add(m.value.trim()); name = name.substring(0, m.range.first) } } }

        // "vegetable or chicken broth": the second is as good as the first.
        val or = ArrayList<String>()
        val o = name.split(r16).map { it.trim() }.filter { it.isNotEmpty() }
        if (o.size > 1) {
            val last = o.last().split(' ')
            name = o[0]
            if (o[0].split(' ').size == 1 && last.size > 1) or.add(o[0] + " " + last.last())
            or.addAll(o.drop(1).map { it.replace(r17, "") })
        }
        if (amt == null) loose = true
        if (optional && amt != null && !garnishRe.containsMatchIn(line.substringAfter(name, line))) optional = garnishRe.containsMatchIn(line)
        return Line(original, amt, name.trim(' ', '.', ':', '*', '-'), notes.filter { it.isNotBlank() }.joinToString("; "), each, or.filter { it.isNotBlank() }, optional, loose)
    }

    /** The unit a text starts with, and what follows it. */
    private fun unit(text: String): Pair<U?, String> {
        val t = text.trimStart(' ', '-')
        val fl = r18.find(t)
        if (fl != null) return U.FLOZ to t.substring(fl.range.last + 1).trimStart()
        val w = r19.find(t) ?: return null to t
        var u = U.of(w.groupValues[1])
        var rest = t.substring(w.range.last + 1).trimStart()
        // "2 large eggs", "3 medium cloves garlic", "1 small bunch cilantro": the word after may be the unit
        if (u == U.EACH && !rest.startsWith("(")) {
            val w2 = r20.find(rest)
            val u2 = w2?.let { U.of(it.groupValues[1]) }
            if (u2 != null && u2.kind == Kind.COUNT && u2 != U.EACH && w2.range.last + 1 < rest.length) { u = u2; rest = rest.substring(w2.range.last + 1).trimStart() }
        }
        if (u == null || (rest.isEmpty() && u != U.EACH)) return null to t // not a unit; or "2 cloves", the food itself
        return u to rest
    }

    private val describing = setOf(
        "boneless", "skinless", "fresh", "freshly", "large", "small", "medium", "ripe", "firm", "cooked", "uncooked", "skin", "on", "bone", "in", "lean", "extra", "thick", "thin", "cold", "warm", "hot",
        "dried", "dry", "raw", "frozen", "canned", "peeled", "chopped", "finely", "coarsely", "roughly", "sliced", "thinly", "diced", "minced", "grated", "shredded", "unsalted", "salted", "low", "sodium", "fat", "free",
        "sweet", "tart", "crisp", "baby", "young", "good", "quality", "organic", "packed", "light", "dark", "plain", "full", "whole", "unsweetened", "reduced", "center", "cut", "smoked", "toasted", "roasted", "crusty", "day", "old",
        "red", "yellow", "orange", "green", "white", "black", "purple",
    )

    private fun describes(s: String): Boolean = s.lowercase().split(r21).filter { it.isNotEmpty() }.let { w -> w.isEmpty() || w.all { it in describing } }
}

/** Text out of web pages: entities and tags gone. */
object Html {
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "frac12" to "½", "frac14" to "¼", "frac34" to "¾", "frac13" to "⅓", "frac23" to "⅔", "frac18" to "⅛",
        "deg" to "°", "ndash" to "–", "mdash" to "—", "rsquo" to "’", "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "eacute" to "é", "egrave" to "è", "ntilde" to "ñ", "ccedil" to "ç",
        "agrave" to "à", "aacute" to "á", "iacute" to "í", "oacute" to "ó", "uacute" to "ú", "uuml" to "ü", "ouml" to "ö", "auml" to "ä", "ecirc" to "ê", "icirc" to "î", "ocirc" to "ô", "times" to "×", "bull" to "•", "frasl" to "/", "reg" to "®", "trade" to "™", "copy" to "©",
    )

    fun text(s: String): String {
        if ('&' !in s && '<' !in s) return s
        var t = s
        repeat(2) { // "&amp;frac12;" happens
            t = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z0-9]+);").replace(t) { m ->
                val e = m.groupValues[1]
                when {
                    e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { c -> code(c) } ?: m.value
                    e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { c -> code(c) } ?: m.value
                    else -> named[e] ?: named[e.lowercase()] ?: m.value
                }
            }
        }
        t = t.replace(Regex("(?i)<\\s*(?:br|/p|/li|/div|/h\\d)\\s*/?>"), "\n").replace(Regex("<[^>]{1,400}>"), "")
        return Num.plain(t)
    }

    /** A saved web page as the lines a person would see on it. Also one saved whole by a phone's browser (.mhtml). */
    fun page(html: String): List<String> {
        var t = html
        if (Regex("content-transfer-encoding:\\s*quoted-printable", RegexOption.IGNORE_CASE).containsMatchIn(t.take(20_000))) {
            t = t.substring(Regex("<(?:!doctype|html)", RegexOption.IGNORE_CASE).find(t)?.range?.first ?: 0).let { x -> x.substringBefore("\n------MultipartBoundary") }
            t = t.replace(Regex("=\\r?\\n"), "")
            t = Regex("(?:=[0-9A-F]{2})+").replace(t) { m -> String(ByteArray(m.value.length / 3) { i -> m.value.substring(i * 3 + 1, i * 3 + 3).toInt(16).toByte() }) }
        }
        t = t.replace(Regex("(?is)<(script|style|head|noscript|svg)\\b[^>]*>.*?</\\1>"), " ").replace(Regex("(?s)<!--.*?-->"), " ")
        // Every box on the page is a line of its own; bold words inside one aren't.
        t = t.replace(Regex("\\s+"), " ").replace(Regex("(?i)</?(?:b|i|em|strong|a|sup|sub|u|small|font)(?:\\s[^>]*)?>"), "").replace(Regex("<[^>]*>"), "\n")
        return text(t).lines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun code(c: Int): String? = if (c in 1..0x10FFFF && c !in 0xD800..0xDFFF) String(Character.toChars(c)) else null
}

// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** What a recipe is for. */
enum class Meal(val label: String) {
    DINNER("Dinner"), BREAKFAST("Breakfast"), SIDE("Sides"), SNACK("Snacks"), DESSERT("Dessert"), BREAD("Bread"), SAUCE("Sauces & basics"), DRINK("Drinks");

    companion object {
        fun of(s: String?): Meal? = entries.firstOrNull { it.name.equals(s, true) }
    }
}

/** One ingredient of a recipe, with the same one's amounts added up. */
data class Ing(
    val name: String,
    val amt: Amt? = null,
    val each: Amt? = null,
    val note: String = "",
    val or: List<String> = emptyList(),
    val optional: Boolean = false,
    val loose: Boolean = false,
    /** The part of the recipe it's for ("Sauce"), when the recipe has parts. */
    val part: String? = null,
) {
    fun amount(times: Double = 1.0): String {
        val a = amt ?: return ""
        // As written when it isn't scaled: 4 tbsp stay 4 tbsp.
        val s = (if (times == 1.0) a else Amt(a.n * times, a.u).cook()).show()
        return if (each != null) "$s (${each.show()})" else s
    }
}

/** A piece of a step: plain words, an ingredient, or a time. */
data class Span(val text: String, val ing: Int = -1, val seconds: Int = 0)

data class Step(val spans: List<Span>, val part: String? = null, val note: Boolean = false) {
    val text: String get() = spans.joinToString("") { it.text }
    /** The "Get out 2 eggs, 1 cup milk." that Cook.write puts first: the list, not something to do. */
    val gather: Boolean get() = spans.firstOrNull()?.text == "Get out " && spans.any { it.ing >= 0 } && spans.drop(1).all { it.ing >= 0 || it.text.trim() in setOf(",", ".") }

    /** A long paragraph as pieces of a few sentences each; a normal step as it is. */
    fun pieces(long: Int = 380, about: Int = 200): List<Step> {
        if (text.length <= long) return listOf(this)
        val out = ArrayList<Step>()
        var now = ArrayList<Span>()
        var size = 0
        fun cut() { if (now.any { it.text.isNotBlank() }) out.add(copy(spans = now)); now = ArrayList(); size = 0 }
        for (s in spans) {
            if (s.ing >= 0 || s.seconds > 0) { now.add(s); size += s.text.length; continue }
            var from = 0
            // A sentence ends at ". A", not in "1.5" or "approx. 5".
            for (m in ends.findAll(s.text)) {
                val to = m.range.last + 1
                if (size + to - from < about) continue
                now.add(Span(s.text.substring(from, to).trimEnd()))
                cut()
                from = to
            }
            val rest = s.text.substring(from).let { if (now.isEmpty()) it.trimStart() else it }
            if (rest.isNotEmpty()) { now.add(Span(rest)); size += rest.length }
        }
        // A last crumb ("Enjoy!") stays with what's before it.
        if (out.isNotEmpty() && size < 40) out[out.size - 1] = out.last().let { it.copy(spans = it.spans + Span(" ") + now) } else cut()
        return out
    }

    private companion object { val ends = Regex("[.!?][)\"”]?\\s+(?=[\\p{Lu}(])") }
}

data class Recipe(
    val title: String,
    val ings: List<Ing>,
    val steps: List<Step>,
    val servings: Double? = null,
    val minutes: Int? = null,
    val tags: List<String> = emptyList(),
    val url: String? = null,
    val image: String? = null,
    val author: String? = null,
    val meal: Meal? = null,
    /** Everything the file says about itself, kept as it was (nutrition too, for later). */
    val meta: Map<String, String> = emptyMap(),
) {
    /** What there is to do, without the list of ingredients. */
    val method: List<Step> get() = steps.filter { !it.gather }

    /**
     * The method as things to check off one by one. A step that's really a whole paragraph is cut
     * between sentences; `step` is still the number of the one it came from. Remarks go with what's before them.
     */
    val tasks: List<Task> get() {
        val out = ArrayList<Task>()
        var n = -1
        for (s in method) {
            if (s.note) { if (out.isEmpty()) out.add(Task(-1, s, listOf(s.text))) else out[out.size - 1] = out.last().let { it.copy(notes = it.notes + s.text) }; continue }
            n++
            for (x in s.pieces()) out.add(Task(n, x))
        }
        // A remark before the first step belongs to the first step.
        if (out.size > 1 && out[0].step < 0) { val first = out.removeAt(0); out[0] = out[0].copy(notes = first.notes + out[0].notes) }
        return out
    }
}

/** One thing to do and check off. */
data class Task(val step: Int, val does: Step, val notes: List<String> = emptyList())

/**
 * Recipes are kept as Cooklang files (https://cooklang.org): plain text anyone can read, where
 * each ingredient carries its amount, "@ground beef{1%lb}". Every recipe is saved this way, so
 * any Cooklang app can open one shared from here.
 */
object Cook {
    private val emoji = Regex(":[a-z0-9_]{2,40}:\\s*")

    fun parse(text: String, fallbackTitle: String = "Recipe"): Recipe {
        val meta = LinkedHashMap<String, String>()
        var body = text.replace("\r\n", "\n").replace('\r', '\n').removePrefix("\ufeff")
        val front = Regex("^\\s*---[ \\t]*\\n(.*?)\\n---[ \\t]*(?:\\n|$)", RegexOption.DOT_MATCHES_ALL).find(body)
        if (front != null && front.range.first == 0) {
            yaml(front.groupValues[1], meta)
            body = body.substring(front.range.last + 1)
        }
        body = body.replace(Regex("\\[-.*?-]", RegexOption.DOT_MATCHES_ALL), "")

        // Lines into paragraphs. A paragraph is a step; in older files each line is one.
        val lines = body.split('\n').map { it.replace(Regex("(?:^|(?<=\\s))--(?!-).*$"), "").trimEnd() }
        val blocks = ArrayList<Pair<String?, MutableList<String>>>()
        var part: String? = null
        var open = false
        for (raw in lines) {
            val l = raw.trim()
            if (l.startsWith(">>")) {
                val m = Regex("^>>\\s*([^:]+):\\s*(.*)$").find(l)
                if (m != null) meta[m.groupValues[1].trim().lowercase()] = m.groupValues[2].trim()
                continue
            }
            if (l.isEmpty()) { open = false; continue }
            if (l.startsWith("=")) { part = l.trim('=', ' ').ifEmpty { null }; open = false; continue }
            if (l.startsWith("#") && Regex("^#{1,4}\\s+\\S").containsMatchIn(l) && '{' !in l) { part = l.trimStart('#', ' ').ifEmpty { null }; open = false; continue }
            if (!open) { blocks.add(part to ArrayList()); open = true }
            blocks.last().second.add(l)
        }
        val oneBlock = blocks.size <= 1
        val ings = ArrayList<Ing>()
        val steps = ArrayList<Step>()
        for ((p, ls) in blocks) {
            val perLine = ls.size > 1 && (oneBlock || ls.count { Regex("^(?:\\d+[.)]|[-*•])\\s").containsMatchIn(it) } > ls.size / 2)
            for (t in if (perLine) ls else listOf(ls.joinToString(" ") { it.removePrefix("> ").removePrefix(">") })) {
                val note = ls[0].startsWith(">")
                val s = t.removePrefix(">").trim().replace(Regex("^(?:\\d+[.)]|[-*•])\\s+"), "")
                if (s.isNotEmpty()) steps.add(step(s, p, note, ings))
            }
        }
        return Recipe(
            title = (meta["title"] ?: fallbackTitle).replace(emoji, " ").trim().ifEmpty { fallbackTitle },
            ings = ings, steps = steps,
            servings = pick(meta, "servings", "serves", "yield", "portions", "portion", "makes")?.let { people(it) },
            minutes = time(meta),
            tags = listOf("tags", "tag", "category", "categories", "course", "cuisine", "diet").flatMap { k -> meta[k]?.split(',', ';', '|').orEmpty() }.map { it.trim().trimStart('#') }.filter { it.isNotEmpty() }.distinct(),
            url = pick(meta, "source", "source.url", "source url", "url", "link", "web")?.takeIf { it.startsWith("http") } ?: meta.values.firstOrNull { it.startsWith("http") && !Regex("\\.(jpe?g|png|webp|gif)(\\?.*)?$", RegexOption.IGNORE_CASE).containsMatchIn(it) },
            image = pick(meta, "image", "images", "picture", "img", "photo", "cover")?.split(',')?.first()?.trim()?.takeIf { it.startsWith("http") },
            author = pick(meta, "author", "source.author", "source.name"),
            meal = Meal.of(meta["meal"]),
            meta = meta,
        )
    }

    private fun pick(m: Map<String, String>, vararg ks: String): String? = ks.firstNotNullOfOrNull { k -> m[k]?.takeIf { it.isNotBlank() } }

    private fun yaml(s: String, out: MutableMap<String, String>) {
        var key: String? = null
        for (raw in s.split('\n')) {
            if (raw.isBlank() || raw.trimStart().startsWith("#")) continue
            val indent = raw.length - raw.trimStart().length
            val l = raw.trim()
            if (l.startsWith("- ") || l == "-") {
                val k = key ?: continue
                val v = unquote(l.removePrefix("-").trim())
                out[k] = listOfNotNull(out[k]?.takeIf { it.isNotEmpty() }, v).joinToString(", ")
                continue
            }
            val m = Regex("^([^:]+?):(?:\\s+(.*)|)$").find(l) ?: continue
            var k = unquote(m.groupValues[1].trim()).lowercase()
            if (indent > 0 && key != null) k = key.substringBefore('.') + "." + k else key = k
            var v = m.groupValues[2].trim()
            if (v.startsWith("[") && v.endsWith("]")) v = v.drop(1).dropLast(1).split(',').joinToString(", ") { unquote(it.trim()) }
            if (v == "|" || v == ">" || v == "|-" || v == ">-") v = ""
            out[k] = unquote(v)
            if (indent == 0) key = k
        }
    }

    private fun unquote(s: String): String =
        if (s.length > 1 && (s.first() == '"' && s.last() == '"' || s.first() == '\'' && s.last() == '\'')) s.substring(1, s.length - 1).replace("\\\"", "\"") else s

    /** "4", "4|6|8", "Serves 4-6", "24 cookies". */
    fun people(s: String): Double? = Regex("\\d+(?:[.,]\\d+)?(?:\\s*/\\s*\\d+)?").find(s)?.let { Num.read(it.value)?.first }?.takeIf { it > 0 && it <= 500 }

    private fun time(m: Map<String, String>): Int? {
        pick(m, "time", "total time", "time required", "duration", "total_time", "totaltime", "time.total", "cooking time")?.let { v -> minutes(v)?.let { return it } }
        val prep = pick(m, "prep time", "prep_time", "preptime", "time.prep", "prep", "preparation time")?.let { minutes(it) }
        val cook = pick(m, "cook time", "cook_time", "cooktime", "time.cook", "cook")?.let { minutes(it) }
        return if (prep == null && cook == null) null else (prep ?: 0) + (cook ?: 0)
    }

    /** "1 hour 30 minutes", "1h30m", "PT1H30M", "45 min", "90". */
    fun minutes(s: String): Int? {
        val t = Num.plain(s.trim())
        Regex("^P(?:(\\d+)D)?(?:T(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val (d, h, mi, sec) = m.destructured
            val n = (d.toDoubleOrNull() ?: 0.0) * 1440 + (h.toDoubleOrNull() ?: 0.0) * 60 + (mi.toDoubleOrNull() ?: 0.0) + (sec.toDoubleOrNull() ?: 0.0) / 60
            return if (n >= 1 && n < 20160) n.toInt() else null
        }
        var total = 0.0
        var any = false
        for (m in Regex("(\\d+(?:\\s+\\d+/\\d+|/\\d+|\\.\\d+)?)(?:\\s*(?:-|to)\\s*(\\d+(?:\\.\\d+)?))?\\s*(d(?:ays?)?|h(?:ours?|rs?|r)?|m(?:in(?:ute)?s?)?)(?![a-z])", RegexOption.IGNORE_CASE).findAll(t)) {
            val n = Num.read(m.groupValues[2].ifEmpty { m.groupValues[1] })?.first ?: continue
            any = true
            total += n * when (m.groupValues[3].first().lowercaseChar()) { 'd' -> 1440; 'h' -> 60; else -> 1 }
        }
        if (!any) total = t.toDoubleOrNull() ?: return null
        return total.toInt().takeIf { it in 1..20160 }
    }

    private fun step(s: String, part: String?, note: Boolean, ings: MutableList<Ing>): Step {
        val spans = ArrayList<Span>()
        val plain = StringBuilder()
        fun flush() { if (plain.isNotEmpty()) { spans.add(Span(plain.toString())); plain.setLength(0) } }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] in "@#~{}\\") { plain.append(s[i + 1]); i += 2; continue }
            if (c != '@' && c != '#' && c != '~') { plain.append(c); i++; continue }
            val t = token(s, i)
            if (t == null) { plain.append(c); i++; continue }
            when (c) {
                '@' -> if (t.made) plain.append(t.name) else {
                    val shown = t.name.substringAfter('|').ifEmpty { t.name }
                    val at = ingredient(t, part, ings)
                    flush()
                    spans.add(Span(shown.substringAfterLast('/'), ing = at))
                }
                '#' -> plain.append(t.name.substringAfter('|'))
                else -> {
                    val sec = seconds(t.qty)
                    val words = t.qty.split('%', limit = 2).let { q -> if (q.size == 2) q[0].trim() + " " + q[1].trim() else q[0].trim() }
                    if (words.isEmpty()) plain.append(t.name) else { flush(); spans.add(Span(words, seconds = sec)) }
                }
            }
            i = t.end
        }
        flush()
        return Step(spans, part, note)
    }

    /** `made` is something an earlier step made ("@&(~2)crisped bacon{}"), not an ingredient. */
    private class Token(val name: String, val qty: String, val note: String, val optional: Boolean, val end: Int, val made: Boolean = false)

    private fun token(s: String, at: Int): Token? {
        var i = at + 1
        val from = i
        var optional = false
        var made = false
        while (i < s.length && s[at] == '@' && s[i] in "&?+-@") {
            if (s[i] == '?') optional = true
            i++
            if (i < s.length && s[i - 1] == '&' && s[i] == '(') {
                val p = s.indexOf(')', i)
                if (p < 0) return null
                made = true
                i = p + 1
            }
        }
        if (i >= s.length) return null
        if (s[at] != '~' && !(s[i].isLetterOrDigit() || s[i] in "\"'.(")) return null
        val start = i
        // A name of more words ends at "{"; without one, it's a single word.
        var brace = -1
        var j = i
        while (j < s.length && s[j] !in "@#~\n") { if (s[j] == '{') { brace = j; break }; j++ }
        if (brace >= 0 && brace - start > 80) brace = -1
        if (brace < 0) {
            if (s[at] == '~') return null
            var e = wordEnd(s, start)
            if (e == start) return null
            // "@kosher salt", "@freshly ground black pepper", "@olive oil": written without braces,
            // where the format wants them. The name goes on past words that only describe.
            if (s[at] == '@') {
                var last = s.substring(start, e).lowercase()
                var n = 0
                while (n < 4 && e + 1 < s.length && s[e] == ' ' && s[e + 1].isLetter()) {
                    val f = wordEnd(s, e + 1)
                    val next = s.substring(e + 1, f).lowercase()
                    if (last !in leading && next !in trailing) break
                    if (next in stop) break
                    e = f
                    last = next
                    n++
                }
            }
            return Token(s.substring(start, e), "", "", optional, e, made)
        }
        val close = s.indexOf('}', brace)
        if (close < 0) return null
        var end = close + 1
        var note = ""
        if (end < s.length && s[end] == '(' && s[at] == '@') {
            val p = s.indexOf(')', end)
            if (p > 0) { note = s.substring(end + 1, p); end = p + 1 }
        }
        return Token(s.substring(start, brace).trim(), s.substring(brace + 1, close).trim(), note.trim(), optional, end, made)
    }

    private fun wordEnd(s: String, from: Int): Int {
        var e = from
        while (e < s.length && (s[e].isLetterOrDigit() || s[e] == '-' || s[e] == '_' || s[e] == '\'' || s[e] == '’')) e++
        return e
    }

    private val leading = setOf(
        "kosher", "sea", "freshly", "fresh", "extra", "virgin", "extra-virgin", "ground", "black", "white", "red", "green", "yellow", "brown", "unsalted", "salted", "all-purpose", "all", "purpose", "baking", "sour", "heavy",
        "whole", "dried", "minced", "chopped", "grated", "sliced", "diced", "roasted", "toasted", "smoked", "boneless", "skinless", "large", "small", "medium", "granulated", "powdered", "light", "dark", "low-sodium", "neutral",
        "high", "heat", "ground", "cracked", "coarse", "fine", "flaky", "frozen", "canned", "cooked", "warm", "cold", "hot", "boiling", "plain", "greek", "italian", "bay", "spring", "sweet", "soy", "fish", "best", "good", "quality", "organic",
    )
    private val trailing = setOf("oil", "vinegar", "powder", "juice", "broth", "stock", "sugar", "flour", "salt", "pepper", "peppers", "paste", "zest", "extract", "seeds", "cheese", "beans", "sauce", "cloves", "leaves", "flakes")
    private val stop = setOf("and", "or", "to", "in", "into", "on", "with", "until", "for", "then", "over", "if", "from", "as", "at", "by", "a", "the")

    private fun seconds(q: String): Int {
        val p = q.split('%', limit = 2)
        val n = Num.read(Num.plain(p[0]).trim())?.second ?: return 0
        val u = (p.getOrNull(1) ?: "min").trim().lowercase()
        return (n * when { u.startsWith("h") -> 3600; u.startsWith("s") -> 1; u.startsWith("d") -> 86400; else -> 60 }).toInt()
    }

    private fun ingredient(t: Token, part: String?, ings: MutableList<Ing>): Int {
        val name = t.name.substringBefore('|').substringAfterLast('/').trim()
        val q = Num.plain(t.qty).removePrefix("=").trim()
        val n = q.substringBefore('%').trim().trimEnd('*').removePrefix("=").trim()
        val unit = q.substringAfter('%', "").replace('%', ' ').trim()
        val hasNumber = n.isNotEmpty() && Num.read(n.substringBefore('|')) != null
        val line = if (hasNumber) Lines.parse("${n.substringBefore('|')} $unit $name".replace(Regex("\\s+"), " ")).first()
        else Lines.named(name).let { if (n.isNotEmpty()) it.copy(note = listOf(it.note, "$n $unit".trim()).filter { x -> x.isNotEmpty() }.joinToString("; ")) else it }
        val optional = t.optional || line.optional || Regex("\\boptional\\b", RegexOption.IGNORE_CASE).containsMatchIn(t.note)
        val note = listOf(line.note, t.note).filter { it.isNotEmpty() }.distinct().joinToString("; ")
        val ing = Ing(line.name.ifEmpty { name }, line.amt, line.each, note, line.or, optional, line.loose, part)
        val key = Names.key(ing.name)
        val had = ings.indexOfFirst { Names.key(it.name) == key }
        if (had < 0) { ings.add(ing); return ings.size - 1 }
        // The same ingredient again ("the rest of the butter"): add the amounts when both have one.
        val o = ings[had]
        val sum = when {
            ing.amt == null -> o.amt
            o.amt == null -> ing.amt
            o.amt.u == ing.amt.u -> Amt(o.amt.n + ing.amt.n, o.amt.u)
            o.amt.u.kind == ing.amt.u.kind && o.amt.u.kind != Kind.COUNT -> Amt(o.amt.n + ing.amt.n * ing.amt.u.base / o.amt.u.base, o.amt.u)
            else -> null
        }
        if (sum == null && o.amt != null) { ings.add(ing); return ings.size - 1 }
        ings[had] = o.copy(amt = sum, each = o.each ?: ing.each, loose = o.loose && ing.loose, optional = o.optional && ing.optional, note = o.note.ifEmpty { ing.note })
        return had
    }

    // ---- writing -----------------------------------------------------------------------------

    /** A recipe that came as a list and steps (a web page, typed in) as a Cooklang file. */
    fun write(
        title: String, lines: List<Line>, steps: List<String>, servings: Double? = null, minutes: Int? = null, url: String? = null, image: String? = null,
        author: String? = null, meal: Meal? = null, tags: List<String> = emptyList(), extra: Map<String, String> = emptyMap(), parts: Map<Int, String> = emptyMap(),
    ): String {
        val b = StringBuilder("---\n")
        fun put(k: String, v: String?) { if (!v.isNullOrBlank()) b.append(k).append(": ").append(quote(v.replace('\n', ' ').trim())).append('\n') }
        put("title", title)
        put("servings", servings?.let { Num.file(it) })
        put("time", minutes?.let { "$it minutes" })
        put("meal", meal?.name?.lowercase())
        put("tags", tags.joinToString(", "))
        put("author", author)
        put("source", url)
        put("image", image)
        for ((k, v) in extra) put(k, v)
        b.append("---\n\n")
        // The list first, as one step, so every amount is in the file even when the steps don't name it.
        var part: String? = null
        val group = ArrayList<String>()
        fun flush() {
            if (group.isEmpty()) return
            part?.let { b.append("= ").append(it).append("\n\n") }
            b.append("Get out ").append(group.joinToString(", ")).append(".\n\n")
            group.clear()
        }
        lines.forEachIndexed { i, l ->
            parts[i]?.let { flush(); part = it }
            if (l.name.isNotBlank()) group.add(mark(l))
        }
        flush()
        if (part != null && steps.isNotEmpty()) b.append("= Steps\n\n")
        for (s in steps) {
            val t = s.trim().replace(Regex("\\s+"), " ")
            if (t.isNotEmpty()) b.append(t.replace(Regex("[@#~](?=[\\p{L}\\p{N}{])")) { "\\" + it.value }).append("\n\n")
        }
        return b.toString().trimEnd() + "\n"
    }

    /** The same file with these facts about it added, or changed. */
    fun withMeta(text: String, facts: Map<String, String>): String {
        val body = text.replace("\r\n", "\n").removePrefix("\ufeff")
        val front = Regex("^\\s*---[ \\t]*\\n(.*?)\\n---[ \\t]*(?:\\n|$)", RegexOption.DOT_MATCHES_ALL).find(body)
        fun lines(mark: String) = facts.entries.joinToString("") { (k, v) -> "$mark$k: ${if (mark.isEmpty()) quote(v.replace('\n', ' ').trim()) else v.replace('\n', ' ').trim()}\n" }
        if (front != null && front.range.first == 0) {
            val keep = front.groupValues[1].split('\n').filter { l -> facts.keys.none { l.startsWith("$it:", true) } }.joinToString("\n")
            return "---\n" + lines("") + (if (keep.isBlank()) "" else keep.trimEnd() + "\n") + "---\n" + body.substring(front.range.last + 1)
        }
        return lines(">> ") + body.split('\n').filter { l -> facts.keys.none { Regex("^>>\\s*" + Regex.escape(it) + "\\s*:", RegexOption.IGNORE_CASE).containsMatchIn(l) } }.joinToString("\n")
    }

    private fun quote(v: String): String = if (Regex("^[\\[{\"'#&*!|>%@`-]|: |\\s#").containsMatchIn(v)) "\"" + v.replace("\\", "").replace("\"", "\\\"") + "\"" else v

    fun mark(l: Line): String {
        val name = safe(l.name) + if (l.or.isEmpty()) "" else " or " + l.or.joinToString(" or ") { safe(it) }
        val a = l.amt
        val q = when {
            a == null -> ""
            l.each != null -> "${Num.file(a.n)}%${Num.file(l.each.n)} ${l.each.u.names[0]} ${a.u.names[0]}"
            a.u == U.EACH -> Num.file(a.n)
            else -> "${Num.file(a.n)}%${if (a.u == U.KNOB) "piece" else a.u.names[0]}"
        }
        val note = listOf(l.note, if (l.optional && !l.note.contains("optional", true)) "optional" else "").filter { it.isNotBlank() }.joinToString("; ")
        return "@$name{$q}" + if (note.isEmpty()) "" else "(${note.replace('(', '[').replace(')', ']').replace('\n', ' ')})"
    }

    // ---- recipes that come as text ------------------------------------------------------------

    private val marked = Regex("@[^\\s@{][^@{\\n]*\\{[^}\\n]*\\}")
    private val heading = Regex("(?m)^---[ \\t]*\\n(?:(?!---)[^\\n]*\\n){0,12}?title:")

    /** Is this a recipe file ("@ground beef{1%lb}"), and not just any text? */
    fun looks(text: String): Boolean = marked.containsMatchIn(text)

    /**
     * The recipe files in a text. An assistant asked for one may put it in a code block, talk
     * before and after it, or give several at once; this keeps just the recipes.
     */
    fun files(text: String): List<String> {
        val t = text.replace("\r\n", "\n").replace('\r', '\n').removePrefix("\ufeff")
        // Inside ``` marks there's only the file.
        val fenced = Regex("(?ms)^[ \\t]*```[^\\n]*\\n(.*?)^[ \\t]*```").findAll(t).map { it.groupValues[1] }.filter { looks(it) }.toList()
        return (fenced.ifEmpty { listOf(t) }).flatMap { split(it) }.map { it.trim() + "\n" }.filter { looks(it) }
    }

    /** One text with several recipes in it, cut where each one's heading starts. */
    private fun split(t: String): List<String> {
        val at = heading.findAll(t).map { it.range.first }.toList()
        if (at.isEmpty()) return listOf(t)
        return at.mapIndexed { i, from -> t.substring(from, at.getOrElse(i + 1) { t.length }) }
    }

    /** The recipe with the person's own notes at the end, for sending it to someone. */
    fun withNotes(text: String, notes: List<RecipeNote>): String = if (notes.isEmpty()) text else
        text.trimEnd() + "\n\n" + notes.joinToString("\n\n") { n -> "> " + (n.step?.let { "Step ${it + 1}: " } ?: "Note: ") + n.text.replace(Regex("\\s+"), " ").replace(Regex("[@#~{}]"), " ") } + "\n"

    private fun safe(s: String) = s.replace(Regex("[@#~{}|/\\n]"), " ").replace(Regex("\\s+"), " ").trim()
}

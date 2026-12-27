// SPDX-License-Identifier: GPL-3.0-only
//
// Makes the starter recipes: reads the collections named in scripts/data/sources.json (already
// downloaded, one folder each), drops repeats and ones that can't be read well, works out what
// each recipe is for and what it needs, and writes one compressed file for the app:
//   Starter <folder of downloads> <sources.json> <out file>
// One JSON object per line: id, source, title, meal, minutes, servings, image, needs, text.

import java.io.File
import java.util.zip.GZIPOutputStream
import org.kitchenconfidential.core.*

fun main(args: Array<String>) {
    val (from, sources, out) = args
    val book = Core.foods
    val list = Json.map(File(sources).readText()).maps("starter")
    val seen = HashSet<String>()
    val rows = ArrayList<Pair<Card, String>>()
    for (s in list) {
        val id = s.str("id")!!
        val dir = File(from, id)
        var read = 0
        var kept = 0
        val files = dir.walkTopDown().onEnter { it.name != ".git" }.filter { it.isFile }.sortedBy { it.path }.toList()
        for (f in files) {
            val cook = when (s.str("kind")) {
                "cook" -> if (f.extension == "cook") cook(f) else null
                else -> if (f.extension == "md" && "/content/" in f.path.replace('\\', '/')) markdown(f, s.str("repo")!!) else null
            } ?: continue
            read++
            val r = Cook.parse(cook, f.nameWithoutExtension)
            val card = Card.of("$id:" + Names.key(r.title).replace(' ', '-').take(80), r, id, book)
            val known = card.needs.count { it.foods.isNotEmpty() }
            if (card.needs.size < 2 || r.steps.isEmpty() || known < card.needs.size * 0.7) continue
            // The same dish with much the same ingredients, already in from another collection.
            val key = Names.key(r.title)
            if (!seen.add(key) || !seen.add(card.needs.mapNotNull { it.foods.firstOrNull() }.sorted().joinToString("+") + "|" + key.split(' ').sorted().takeLast(2))) continue
            rows.add(card to cook)
            kept++
        }
        println("$id: read $read, kept $kept")
    }
    File(out).parentFile.mkdirs()
    GZIPOutputStream(File(out).outputStream()).bufferedWriter().use { w ->
        for ((c, text) in rows) w.append(Json.write(mapOf("id" to c.id, "src" to c.source, "title" to c.title, "meal" to c.meal.name, "min" to c.minutes, "srv" to c.servings, "img" to c.image, "needs" to c.needs.joinToString("\n") { it.line() }, "text" to text))).append('\n')
    }
    println("starter recipes: ${rows.size}, ${File(out).length() / 1024} KB; " + rows.groupingBy { it.first.meal }.eachCount().toSortedMap().entries.joinToString { "${it.key.label} ${it.value}" })
    val needs = rows.flatMap { it.first.needs }
    println("ingredients recognized: ${needs.count { it.foods.isNotEmpty() } * 100 / needs.size}%")
    check(rows.size > 800) { "too few starter recipes" }
}

/** A title worth showing for a file named "chicken-souvlaki.cook". */
private fun nice(s: String): String = if (' ' in s || '-' !in s && '_' !in s) s else s.split('-', '_').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

private fun cook(f: File): String {
    val t = f.readText().replace("\r\n", "\n")
    val r = Cook.parse(t, f.nameWithoutExtension)
    return if ("title" in r.meta) t else ">> title: ${nice(f.nameWithoutExtension)}\n$t"
}

private fun markdown(f: File, repo: String): String? {
    val t = f.readText().replace("\r\n", "\n")
    if (f.name.startsWith("_")) return null
    val front = Regex("^---\\n(.*?)\\n---\\n", RegexOption.DOT_MATCHES_ALL).find(t) ?: return null
    fun meta(k: String) = Regex("^$k:\\s*(.+)$", RegexOption.MULTILINE).find(front.groupValues[1])?.groupValues?.get(1)?.trim()?.trim('"', '\'')
    val title = meta("title") ?: return null
    val body = t.substring(front.range.last + 1)
    val ings = ArrayList<String>()
    val steps = ArrayList<String>()
    var part = 0
    for (raw in body.split('\n')) {
        val l = raw.trim()
        val h = Regex("^#{1,4}\\s+(.*)$").find(l)
        if (h != null) {
            val n = h.groupValues[1].lowercase()
            part = when { "ingredient" in n -> 1; Regex("direction|instruction|method|preparation|step|cooking").containsMatchIn(n) -> 2; part == 1 && raw.startsWith("###") -> { ings.add(h.groupValues[1].trimEnd(':') + ":"); 1 }; part == 2 && raw.startsWith("###") -> 2; else -> 3 }
            continue
        }
        if (l.isEmpty() || l.startsWith("![")) continue
        val item = plain(l.replace(Regex("^(?:[-*+]|\\d+[.)])\\s+"), ""))
        if (part == 1 && Regex("^[-*+]\\s").containsMatchIn(l)) ings.add(item)
        if (part == 2) { if (Regex("^(?:[-*+]|\\d+[.)])\\s").containsMatchIn(l) || steps.isEmpty()) steps.add(item) else steps[steps.size - 1] = steps.last() + " " + item }
    }
    if (ings.isEmpty() || steps.isEmpty()) return null
    fun head(k: String) = Regex("$k[^:\\n]*:\\**\\s*([^\\n]+)", RegexOption.IGNORE_CASE).find(body.substringBefore("## "))?.groupValues?.get(1)
    val minutes = (head("prep time")?.let { Cook.minutes(it) } ?: 0) + (head("cook time")?.let { Cook.minutes(it) } ?: 0)
    val tags = meta("tags")?.trim('[', ']')?.split(',')?.map { it.trim().trim('"', '\'') }?.filter { it.isNotEmpty() }.orEmpty()
    return Draft(plain(title), ings, steps, head("servings")?.let { Cook.people(it) }, minutes.takeIf { it > 0 }, "https://publicdomainrecipes.com/" + f.nameWithoutExtension + "/", author = meta("author"), tags = tags).cook()
}

private fun plain(s: String): String = s.replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "").replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1").replace(Regex("[*_`]{1,3}([^*_`]+)[*_`]{1,3}"), "$1").replace(Regex("\\s+"), " ").trim()

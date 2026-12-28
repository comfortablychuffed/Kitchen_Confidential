// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/**
 * A recipe on the stove: which steps are done and which ingredients are out. Saved with every
 * tick, because a phone may close an app that waits while something simmers. There can be more
 * than one: the roast and the potatoes.
 */
data class Cooking(
    val recipe: String, val title: String, val steps: Int, val times: Double = 1.0, val done: Set<Int> = emptySet(), val got: Set<Int> = emptySet(),
    /** What was decided about ingredients, by their number: a swap's id, "-" for left out, "" for just as written. */
    val choices: Map<Int, String> = emptyMap(),
    /** When it was started or last touched, in milliseconds. */
    val since: Long = 0,
) {
    /** The first step that isn't done; null when all are. */
    val next: Int? get() = (0 until steps).firstOrNull { it !in done }

    private fun json(): JsonMap = mapOf("recipe" to recipe, "title" to title, "steps" to steps, "times" to times, "done" to done.sorted(), "got" to got.sorted(), "choices" to choices.mapKeys { it.key.toString() }, "since" to since)

    companion object {
        const val SKIP = "-"
        const val WRITTEN = ""

        fun write(l: List<Cooking>): String = Json.write(mapOf("on" to l.map { it.json() }))

        /** What's on the stove now. Yesterday's dinner isn't any more. */
        fun read(text: String?, now: Long): List<Cooking> {
            val all = try { Json.map(text ?: return emptyList()).maps("on") } catch (e: Json.Bad) { return emptyList() }
            return all.mapNotNull { m ->
                fun ints(k: String) = m[k].asList().orEmpty().mapNotNull { (it as? Number)?.toInt() }.toSet()
                val c = m["choices"].asMap().orEmpty().mapNotNull { (k, v) -> k.toIntOrNull()?.let { i -> (v as? String)?.let { i to it } } }.toMap()
                Cooking(m.str("recipe") ?: return@mapNotNull null, m.str("title") ?: "", m.int("steps") ?: 0, m.num("times") ?: 1.0, ints("done"), ints("got"), c, m.num("since")?.toLong() ?: 0)
            }.filter { now - it.since < 20 * 3_600_000L }
        }
    }
}

/** Finds what each step takes, so its amounts can stand next to it. */
object Uses {
    /** Heads of names that say little by themselves: "the sauce" isn't always the tomato sauce. */
    private val vague = setOf("powder", "sauce", "juice", "extract", "paste", "leaf", "seed", "zest", "flake", "starch", "seasoning", "mix", "clove", "half")
    /** "Chicken broth" has no chicken to get out. */
    private val another = setOf("broth", "stock", "oil", "vinegar", "powder", "sauce", "paste", "starch", "syrup", "milk", "noodle", "crumb", "extract", "bouillon", "gravy")
    /** Not things one counts, so "the sugars" are all the kinds there are. */
    private val kinds = setOf("sugar", "cheese", "flour", "oil", "salt", "vinegar")
    private val cut = Regex("[^\\p{L}\\p{N}'’\\- ]+|\\b(?:and|or|with|the|a|an|in|into|to|of|for|on|until|then|over|from|your|plus)\\b", RegexOption.IGNORE_CASE)

    /**
     * For each of the recipe's tasks, the numbers of the ingredients it takes: the ones marked in
     * it or, when the recipe marks none (most web pages), the ones its words name.
     */
    fun of(r: Recipe, book: FoodBook): List<List<Int>> {
        val tasks = r.tasks
        if (tasks.any { t -> t.does.spans.any { it.ing >= 0 } }) return tasks.map { t -> t.does.spans.filter { it.ing >= 0 }.map { it.ing }.distinct() }
        val names = r.ings.map { Names.words(it.name) }
        val heads = names.mapNotNull { it.lastOrNull() }.toSet()
        // What else it may be called: chicken thighs are "the chicken", spaghetti is "the pasta".
        val also = r.ings.mapIndexed { i, ing -> book.match(ing.name)?.let { f -> book.line(f.key).mapNotNull { book[it] }.map { Names.words(it.name) } }.orEmpty().filter { it.isNotEmpty() && it != names[i] } }

        fun score(i: Int, w: List<String>, p: Int): Int {
            val own = names[i]
            if (own.isEmpty()) return 0
            val next = w.getOrNull(p + 1)
            if (next != null && next !in own && (next in heads || next in another)) return 0
            if (w[p] == "cream" && next in setOf("butter", "together", "sugar", "margarine", "shortening", "softened")) return 0
            if (w[p] == own.last()) {
                val before = own.dropLast(1)
                val near = w.subList(maxOf(0, p - 3), p)
                val m = before.count { it in near }
                if (m == 0 && before.isNotEmpty() && own.last() in vague) return 0
                return 4 + 2 * m + if (m == before.size) 2 else 0
            }
            if (own.size > 1 && own.last() in vague && w[p] == own[own.size - 2]) return 2
            return also[i].filter { a -> p + 1 >= a.size && w.subList(p + 1 - a.size, p + 1) == a }.maxOfOrNull { 2 + it.size } ?: 0
        }

        return tasks.map { t ->
            val out = LinkedHashSet<Int>()
            for (bit in t.does.text.split(cut)) {
                val raw = bit.trim().split(Regex("\\s+")).filter { Names.words(it).size == 1 }
                val w = raw.map { Names.words(it)[0] }
                for (p in w.indices) {
                    val s = r.ings.indices.map { it to score(it, w, p) }.filter { it.second > 0 }
                    val top = s.maxOfOrNull { it.second } ?: continue
                    val many = raw[p].endsWith("s", true) && !w[p].endsWith("s")
                    val best = if (many && w[p] in kinds) s.map { it.first } else s.filter { it.second == top }.map { it.first }
                    // "The onions" may be the red and the yellow one; "the pepper" could be either, so it's neither.
                    if (best.size == 1 || many) out.addAll(best)
                }
            }
            out.sorted()
        }
    }

    private val amount = Regex("(?:\\d|[¼½¾⅓⅔⅛⅜⅝⅞])\\s*(?:cups?|tbsps?|tablespoons?|tsps?|teaspoons?|ounces?|oz|pounds?|lbs?|grams?|g|kg|ml|liters?|quarts?|pints?)\\b", RegexOption.IGNORE_CASE)

    /** The steps say amounts of their own ("add 1 cup of the broth"), which nothing here can scale. */
    fun saysAmounts(r: Recipe): Boolean = r.method.any { s -> s.spans.any { it.ing < 0 && it.seconds == 0 && amount.containsMatchIn(it.text) } }
}

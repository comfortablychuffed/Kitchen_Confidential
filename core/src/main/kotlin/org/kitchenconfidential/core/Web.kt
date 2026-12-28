// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** A recipe read from somewhere else, on its way to becoming a Cooklang file. */
data class Draft(
    val title: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val servings: Double? = null,
    val minutes: Int? = null,
    val url: String? = null,
    val image: String? = null,
    val author: String? = null,
    val tags: List<String> = emptyList(),
    val extra: Map<String, String> = emptyMap(),
) {
    val good: Boolean get() = title.isNotBlank() && ingredients.isNotEmpty()

    companion object {
        /** A recipe file as the boxes of the writing page have it. */
        fun of(r: Recipe): Draft {
            var part: String? = null
            val ings = ArrayList<String>()
            for (i in r.ings) {
                if (i.part != part) { part = i.part; if (i.part != null && i.part != "Steps") ings.add("${i.part}:") }
                val size = i.each?.let { " (${it.show()})" } ?: ""
                ings.add(listOf(i.amt?.show()?.let { it + size } ?: "", (listOf(i.name) + i.or).joinToString(" or ")).filter { it.isNotEmpty() }.joinToString(" ") + (if (i.note.isEmpty()) "" else ", ${i.note}"))
            }
            return Draft(r.title, ings, r.method.map { it.text }, r.servings, r.minutes, r.url, r.image, r.author, r.tags, r.meta.filterKeys { it.startsWith("nutrition") })
        }

        /** What was pasted or shared: a recipe file, or a recipe written out in words. */
        fun read(text: String): Draft = Cook.files(text).firstOrNull()?.let { of(Cook.parse(it)) } ?: TextRecipe.parse(text)
    }

    fun cook(meal: Meal? = null): String {
        val lines = ArrayList<Line>()
        val parts = HashMap<Int, String>()
        for (t in ingredients) {
            val h = Lines.heading(t)
            if (h != null) parts[lines.size] = h.removePrefix("For the ").removePrefix("for the ").replaceFirstChar { it.uppercase() }
            else lines.addAll(Lines.parse(t).filter { it.name.isNotBlank() })
        }
        return Cook.write(title, lines, steps, servings, minutes, url, image, author, meal, tags, extra, parts)
    }
}

/**
 * Recipe pages carry the recipe a second time as data (schema.org "Recipe" in JSON-LD), for
 * search engines. That's what is read here; nothing is guessed from the page's text.
 */
object WebRecipe {
    fun fromJsonLd(blocks: List<String>, url: String? = null): Draft? {
        var best: Draft? = null
        for (b in blocks) {
            val v = try { Json.parse(b) } catch (e: Json.Bad) { continue }
            for (m in find(v, 0)) {
                val d = draft(m, url)
                if (d.good && (best == null || d.ingredients.size + d.steps.size > best.ingredients.size + best.steps.size)) best = d
            }
        }
        return best
    }

    /** The JSON-LD blocks in a page's HTML. */
    fun blocks(html: String): List<String> =
        Regex("<script[^>]*type\\s*=\\s*[\"']?application/ld\\+json[\"']?[^>]*>(.*?)</script>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(html).map { it.groupValues[1] }.toList()

    private fun find(v: Any?, depth: Int): List<JsonMap> {
        if (depth > 12) return emptyList()
        v.asList()?.let { l -> return l.flatMap { find(it, depth + 1) } }
        val m = v.asMap() ?: return emptyList()
        if (types(m).any { it.substringAfterLast('/').equals("Recipe", true) }) return listOf(m)
        return m.entries.filter { it.key == "@graph" || it.key == "mainEntity" || it.key == "mainEntityOfPage" || it.key == "itemListElement" || it.key == "item" || it.key == "hasPart" || it.key == "subjectOf" || it.key == "about" }
            .flatMap { find(it.value, depth + 1) }
    }

    private fun types(m: JsonMap): List<String> = when (val t = m["@type"] ?: m["type"]) {
        is String -> listOf(t)
        else -> t.asList()?.filterIsInstance<String>().orEmpty()
    }

    private fun texts(v: Any?): List<String> = when (v) {
        null -> emptyList()
        is String -> listOf(tidy(v)).filter { it.isNotEmpty() }
        is Double -> listOf(Num.file(v))
        else -> v.asList()?.flatMap { texts(it) } ?: v.asMap()?.let { m -> texts(m["name"] ?: m["text"] ?: m["@value"] ?: m["url"]) } ?: emptyList()
    }

    private fun tidy(s: String): String = Html.text(s).replace(Regex("[ \\t\\u00a0]+"), " ").trim()

    private fun draft(m: JsonMap, url: String?): Draft {
        val yields = texts(m["recipeYield"] ?: m["yield"])
        val y = yields.firstOrNull { Regex("serv|people|person|portion", RegexOption.IGNORE_CASE).containsMatchIn(it) && it.any { c -> c.isDigit() } } ?: yields.firstOrNull { it.any { c -> c.isDigit() } }
        val total = texts(m["totalTime"]).firstNotNullOfOrNull { Cook.minutes(it) }
        val parts = listOf("prepTime", "cookTime").mapNotNull { k -> texts(m[k]).firstNotNullOfOrNull { Cook.minutes(it) } }.sum()
        val extra = LinkedHashMap<String, String>()
        // Kept in the file for later; nothing shows it yet.
        m["nutrition"].asMap()?.let { n ->
            for ((k, name) in listOf("calories" to "calories", "proteinContent" to "protein", "carbohydrateContent" to "carbohydrate", "fatContent" to "fat", "servingSize" to "serving-size"))
                texts(n[k]).firstOrNull()?.let { extra["nutrition-$name"] = it }
        }
        return Draft(
            title = texts(m["name"] ?: m["headline"]).firstOrNull().orEmpty(),
            ingredients = (texts(m["recipeIngredient"]).ifEmpty { texts(m["ingredients"]) }).flatMap { it.split('\n') }.map { it.trim() }.filter { it.isNotEmpty() },
            steps = steps(m["recipeInstructions"], 0),
            servings = y?.let { Cook.people(it) },
            minutes = total ?: parts.takeIf { it > 0 },
            url = url ?: m.str("url"),
            image = image(m["image"]),
            author = texts(m["author"]).firstOrNull()?.takeIf { it.length < 80 && !it.startsWith("http") },
            tags = (texts(m["recipeCategory"]) + texts(m["recipeCuisine"])).flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() && it.length < 40 }.distinct().take(8),
            extra = extra,
        )
    }

    private fun image(v: Any?): String? = when (v) {
        is String -> v.takeIf { it.startsWith("http") }
        else -> v.asList()?.firstNotNullOfOrNull { image(it) } ?: v.asMap()?.let { image(it["url"] ?: it["contentUrl"] ?: it["@id"]) }
    }

    private fun steps(v: Any?, depth: Int): List<String> {
        if (v == null || depth > 6) return emptyList()
        if (v is String) {
            val t = tidy(v)
            val l = t.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
            // One long line: break it where a new numbered step or sentence group starts.
            val out = if (l.size == 1 && l[0].length > 400) l[0].split(Regex("(?<=[.!])\\s+(?=(?:Step\\s+)?\\d+[.):]\\s)")).let { p -> if (p.size > 1) p else sentences(l[0]) } else l
            return out.map { it.replace(Regex("^(?:Step\\s*)?\\d+\\s*[.):\\-]\\s*", RegexOption.IGNORE_CASE), "").trim() }.filter { it.length > 1 }
        }
        v.asList()?.let { l -> return l.flatMap { steps(it, depth + 1) } }
        val m = v.asMap() ?: return emptyList()
        val inner = m["itemListElement"] ?: m["steps"]
        if (inner != null) {
            val s = steps(inner, depth + 1)
            val name = m.str("name")?.let { tidy(it) }
            return if (name != null && s.isNotEmpty() && types(m).any { it.contains("Section") }) listOf(name.trimEnd(':') + ": " + s[0]) + s.drop(1) else s
        }
        return steps(m.str("text") ?: m.str("description") ?: m.str("name"), depth + 1)
    }

    private fun sentences(s: String): List<String> {
        val out = ArrayList<String>()
        val b = StringBuilder()
        for (x in s.split(Regex("(?<=[.!])\\s+(?=[A-Z])"))) {
            if (b.isNotEmpty() && b.length + x.length > 240) { out.add(b.toString()); b.setLength(0) }
            if (b.isNotEmpty()) b.append(' ')
            b.append(x)
        }
        if (b.isNotEmpty()) out.add(b.toString())
        return out
    }
}

/** TheMealDB (themealdb.com): one meal of its JSON answers. */
object MealDb {
    fun id(m: JsonMap): String? = m.str("idMeal")

    fun draft(m: JsonMap): Draft? {
        val title = m.str("strMeal") ?: return null
        val lines = ArrayList<String>()
        for (i in 1..20) {
            val name = m.str("strIngredient$i")?.trim() ?: continue
            val measure = m.str("strMeasure$i")?.trim().orEmpty()
            val start = measure.firstOrNull()
            // "1 lb Chicken" when the measure is an amount; "Salt, to taste" when it's words.
            lines.add(if (start != null && (start.isDigit() || start in "½⅓⅔¼¾⅛")) "$measure $name" else if (measure.isEmpty()) name else if (Num.read(measure) != null) "$measure $name" else "$name, $measure")
        }
        val steps = m.str("strInstructions").orEmpty().split(Regex("[\\r\\n]+")).map { it.trim() }
            .filter { it.isNotEmpty() && !Regex("^(?:step\\s*)?\\d+[.:)]?$", RegexOption.IGNORE_CASE).matches(it) && !it.matches(Regex("^[▢•\\s]+$")) }
            .map { it.replace(Regex("^(?:step\\s*\\d+\\s*[.:)\\-]?\\s*|\\d+\\s*[.:)]\\s+|[▢•]\\s*)", RegexOption.IGNORE_CASE), "") }.filter { it.length > 1 }
        return Draft(
            title = title.trim(), ingredients = lines, steps = steps, url = m.str("strSource")?.takeIf { it.startsWith("http") } ?: id(m)?.let { "https://www.themealdb.com/meal/$it" },
            image = m.str("strMealThumb"), tags = listOfNotNull(m.str("strCategory"), m.str("strArea")),
        )
    }

    fun meal(m: JsonMap): Meal? = when (m.str("strCategory")?.lowercase()) {
        "dessert" -> Meal.DESSERT
        "breakfast" -> Meal.BREAKFAST
        "side" -> Meal.SIDE
        "starter" -> Meal.SNACK
        "beef", "chicken", "pork", "lamb", "goat", "seafood", "pasta" -> Meal.DINNER
        else -> null
    }
}

/** A recipe typed, pasted, or read from a photo of a card or cookbook page. */
object TextRecipe {
    private val ingHead = Regex("^\\W*(?:ingredients?|you(?:'|’)?ll need|what you need|shopping list)\\b\\W*(.*)$", RegexOption.IGNORE_CASE)
    private val stepHead = Regex("^\\W*(?:directions?|instructions?|method|preparation|steps?|procedure|how to make(?: it)?|to make)\\b\\s*[:.\\-]?\\s*$", RegexOption.IGNORE_CASE)
    private val serves = Regex("\\b(?:serves|servings?|yields?|makes)\\b\\s*[:\\-]?\\s*(?:about\\s*)?(\\d+)|\\b(\\d+)\\s*(?:servings?|portions?)\\b", RegexOption.IGNORE_CASE)
    private val time = Regex("\\b(?:total|prep(?:aration)?|cook(?:ing)?|bake)\\s*(?:time)?\\s*[:\\-]?\\s*((?:\\d+\\s*(?:hours?|hrs?|h|minutes?|mins?|m)\\b\\s*)+)", RegexOption.IGNORE_CASE)

    fun parse(text: String): Draft {
        val lines = text.replace("\r", "").split('\n').map { it.trim() }
        var title = ""
        val ings = ArrayList<String>()
        val steps = ArrayList<String>()
        var servings: Double? = null
        var minutes = 0
        var part = 0 // 0 before, 1 ingredients, 2 steps
        val headed = lines.any { ingHead.matches(it) } || lines.any { stepHead.matches(it) }
        for (l in lines) {
            if (l.isEmpty()) continue
            if (title.isEmpty() && !ingHead.matches(l) && !stepHead.matches(l)) { title = Names.title(l.trimEnd(':')); continue }
            if (stepHead.matches(l)) { part = 2; continue }
            val h = ingHead.find(l)
            if (h != null && part < 2) { part = 1; h.groupValues[1].takeIf { it.length > 2 }?.let { ings.add(it) }; continue }
            if (part != 2 || l.length < 40) {
                val s = serves.find(l)
                val t = time.find(l)
                if (s != null && servings == null && l.length < 60) servings = (s.groupValues[1].ifEmpty { s.groupValues[2] }).toDoubleOrNull()
                if (t != null && l.length < 60) minutes += Cook.minutes(t.groupValues[1]) ?: 0
                if ((s != null || t != null) && l.length < 60) continue
            }
            val looksIng = Regex("^[•▢\\-*]?\\s*(?:\\d|½|⅓|⅔|¼|¾|⅛|(?:a|one|two|three|half) (?:pinch|cup|can|small|large|few|tablespoon|teaspoon|bunch))", RegexOption.IGNORE_CASE).containsMatchIn(l)
            val numbered = Regex("^\\d+\\s*[.)]\\s+").containsMatchIn(l)
            when {
                part == 2 -> steps.add(l)
                part == 1 -> if (!headed && l.length > 90) { part = 2; steps.add(l) } else ings.add(l)
                looksIng && !numbered && l.length < 90 -> { ings.add(l) }
                ings.isNotEmpty() || numbered -> { part = 2; steps.add(l) }
                else -> {} // a line of introduction before the ingredients
            }
        }
        // A photo breaks long lines: join a line to the one before when it carries on mid-sentence.
        val joined = ArrayList<String>()
        for (s in steps) {
            val prev = joined.lastOrNull()
            if (prev != null && !Regex("[.!?:]$").containsMatchIn(prev) && !Regex("^(?:\\d+\\s*[.)]|[•▢*-])\\s").containsMatchIn(s)) joined[joined.size - 1] = "$prev $s" else joined.add(s)
        }
        val wrapped = ArrayList<String>()
        for (s in ings) {
            val prev = wrapped.lastOrNull()
            if (prev != null && s.first().isLowerCase() && Num.read(s) == null && Lines.heading(s) == null && (prev.endsWith(",") || prev.count { it == '(' } > prev.count { it == ')' })) wrapped[wrapped.size - 1] = "$prev $s" else wrapped.add(s)
        }
        return Draft(
            title, wrapped.map { it.replace(Regex("^[•▢*\\-]\\s*"), "") }, joined.map { it.replace(Regex("^(?:\\d+\\s*[.)]|[•▢*-])\\s*"), "") },
            servings, minutes.takeIf { it > 0 },
        )
    }
}

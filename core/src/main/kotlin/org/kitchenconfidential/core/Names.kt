// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.text.Normalizer

/** Food names boiled down so "Jalapeño Peppers" and "jalapeno pepper" are the same thing. */
object Names {
    private val drop = setOf("of", "and", "the", "a", "an", "with", "for", "in", "into", "to", "your", "favorite", "favourite", "my", "&")
    private val ie = setOf(
        "cookies", "brownies", "smoothies", "pies", "veggies", "krispies", "hoagies", "weenies", "calories", "movies", "ties",
    )
    private val asIs = setOf(
        "hummus", "asparagus", "couscous", "molasses", "swiss", "bass", "grass", "lemongrass", "watercress", "brussels", "citrus",
        "octopus", "cactus", "less", "boneless", "skinless", "seedless", "press", "glass", "gas", "plus", "us", "is", "as", "this",
        "schnapps", "norris", "swerve", "haas", "hass", "jus", "asiago", "couscous", "guinness", "molass", "texas",
    )
    private val odd = mapOf(
        "leaves" to "leaf", "loaves" to "loaf", "halves" to "half", "knives" to "knife", "calves" to "calf", "patties" to "patty",
        "fries" to "fry", "cubes" to "cube", "slices" to "slice", "spices" to "spice", "juices" to "juice", "sauces" to "sauce",
        "cheeses" to "cheese", "oranges" to "orange", "sausages" to "sausage", "cabbages" to "cabbage", "olives" to "olive",
        "cloves" to "clove", "chives" to "chive", "endives" to "endive", "limes" to "lime", "dates" to "date", "grapes" to "grape",
        "noodles" to "noodle", "pickles" to "pickle", "truffles" to "truffle", "sprinkles" to "sprinkle", "rinses" to "rinse",
        "yoghurt" to "yogurt", "yoghurts" to "yogurt", "yogourt" to "yogurt", "doughnuts" to "donut", "doughnut" to "donut",
        "chilies" to "chili", "chillies" to "chilli", "chilis" to "chili", "chiles" to "chile", "filets" to "fillet", "filet" to "fillet",
        "tomatos" to "tomato", "potatos" to "potato", "avocadoes" to "avocado", "mangoes" to "mango", "buns" to "bun",
    )

    /** "Crème Brûlée" -> "Creme Brulee". */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('’', '\'').replace('‘', '\'')

    fun words(name: String): List<String> {
        val s = fold(name).lowercase()
            .replace(Regex("\\([^)]*\\)?"), " ")
            .replace(Regex("[®™©]"), "")
            .replace(Regex("[^a-z0-9'&]+"), " ")
        return s.split(' ').asSequence()
            .map { it.trim('\'').removeSuffix("'s").replace("'", "") }
            .filter { it.isNotEmpty() && it !in drop && !it.all { c -> c.isDigit() } }
            .map { singular(it) }
            .toList()
    }

    fun key(name: String): String = words(name).joinToString(" ")

    fun singular(w: String): String {
        odd[w]?.let { return it }
        if (w.length < 4 || w in asIs) return w
        if (w in ie) return w.dropLast(1)
        return when {
            w.endsWith("ies") -> w.dropLast(3) + "y"
            w.endsWith("oes") -> w.dropLast(2)
            w.endsWith("sses") || w.endsWith("shes") || w.endsWith("ches") || w.endsWith("xes") || w.endsWith("zzes") -> w.dropLast(2)
            w.endsWith("ss") || w.endsWith("us") || w.endsWith("is") -> w
            w.endsWith("s") -> w.dropLast(1)
            else -> w
        }
    }

    /** Foods whose name is one of them, and that come several at a time. */
    private val several = setOf("onion", "steak", "sausage", "eggplant", "grapefruit", "pineapple", "melon", "pomegranate", "crab", "lobster", "breast", "burger", "pizza", "pita", "waffle")

    /** "½ banana", "2 onions": a food's name after a number. "Buns and rolls" is a kind of food; two of it are buns. */
    fun counted(name: String, n: Double): String {
        val s = name.substringBefore(" and ")
        val last = s.substringAfterLast(' ')
        return s.dropLast(last.length) + if (n <= 1.0001) singular(last) else if (last in several) last + "s" else last
    }

    /** "boneless skinless chicken thighs" -> "Boneless skinless chicken thighs"; ALL CAPS is calmed down. */
    fun title(s: String): String {
        val t = s.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return t
        val shout = t.any { it.isLetter() } && t.none { it.isLowerCase() }
        val u = if (shout) t.lowercase() else t
        return u.replaceFirstChar { it.uppercase() }
    }
}

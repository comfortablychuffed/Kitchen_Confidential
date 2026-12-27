// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

enum class Place(val label: String) {
    PANTRY("Pantry"), FRIDGE("Fridge"), FREEZER("Freezer");

    companion object {
        fun of(s: String?): Place? = when (s?.trim()?.lowercase()) {
            "p", "pantry", "cupboard", "cabinet", "counter", "shelf", "spice rack", "garage" -> PANTRY
            "f", "fridge", "refrigerator" -> FRIDGE
            "z", "freezer", "deep freeze", "chest freezer" -> FREEZER
            else -> null
        }
    }
}

enum class Category(val key: String, val label: String) {
    PRODUCE("produce", "Produce"), MEAT("meat", "Meat"), SEAFOOD("seafood", "Seafood"), DAIRY("dairy", "Dairy & eggs"),
    BAKERY("bakery", "Bread & bakery"), GRAINS("grains", "Pasta, rice & grains"), CANNED("canned", "Canned & jarred"),
    BAKING("baking", "Baking"), SPICES("spices", "Spices"), OILS("oils", "Oils & vinegar"), SAUCES("sauces", "Sauces & condiments"),
    NUTS("nuts", "Nuts & dried fruit"), SNACKS("snacks", "Snacks"), FROZEN("frozen", "Frozen"), DRINKS("drinks", "Drinks"),
    MEALS("meals", "Leftovers & meals"), OTHER("other", "Other");

    companion object {
        fun of(s: String?): Category = entries.firstOrNull { it.key == s || it.name == s || it.label.equals(s, true) } ?: OTHER
    }
}

/** What a food can contain that people avoid. */
enum class Allergen(val code: Char, val label: String) {
    DAIRY('D', "Milk & dairy"), GLUTEN('G', "Wheat & gluten"), TREE_NUTS('N', "Tree nuts"), PEANUTS('P', "Peanuts"), EGG('E', "Eggs"),
    SOY('S', "Soy"), FISH('F', "Fish"), SHELLFISH('H', "Shellfish"), SESAME('M', "Sesame"),
}

/** Days a food usually keeps in each place, and once it's opened. */
data class Shelf(val pantry: Int? = null, val fridge: Int? = null, val freezer: Int? = null, val opened: Int? = null)

/**
 * One kind of food: what products and recipe ingredients "count as". The list is
 * resources/kc/foods.txt; foods the person adds are the same class with a key starting "my:".
 */
data class Food(
    val key: String,
    val name: String,
    val category: Category,
    val place: Place = Place.PANTRY,
    val parent: String? = null,
    val cup: Double? = null,
    val pieces: Map<String, Double> = emptyMap(),
    val shelf: Shelf = Shelf(),
    val pack: Amt? = null,
    val flags: String = "",
    val names: List<String> = emptyList(),
) {
    val common: Boolean get() = 'c' in flags
    val always: Boolean get() = 'b' in flags
    val main: Boolean get() = 'm' in flags
    val herb: Boolean get() = 'h' in flags
    val allergens: Set<Allergen> get() = Allergen.entries.filterTo(LinkedHashSet()) { it.code in flags }
    val mine: Boolean get() = key.startsWith("my:")

    /** Grams in this amount of the food; null when there's no way to tell. */
    fun grams(a: Amt, packSize: Amt? = null): Double? = when (a.u.kind) {
        Kind.MASS -> a.n * a.u.base
        Kind.VOLUME -> (cup ?: 236.0.takeIf { category == Category.DRINKS || category == Category.OILS })?.let { a.n * a.u.base / U.CUP.base * it }
        Kind.COUNT -> piece(a.u, packSize)?.let { it * a.n }
    }

    private fun piece(u: U, packSize: Amt?): Double? {
        if (u == U.DOZEN) return pieces["dozen"] ?: pieces["each"]?.let { it * 12 }
        for (n in u.names) pieces[n]?.let { return it }
        // A whole package is whatever size this food's package is.
        if (u.container || u == U.SERVING) {
            val size = packSize ?: pack
            if (size != null && !size.u.container && size.u != U.SERVING) return grams(size)
            return null
        }
        return if (u == U.EACH) null else when (u) {
            U.KNOB, U.FILLET, U.PATTY, U.LINK, U.CUBE, U.SHEET, U.STALK, U.EAR, U.HEAD, U.WEDGE -> pieces["each"]
            else -> null
        }
    }

    /** The same amount in another unit, or null. */
    fun convert(a: Amt, to: U, packSize: Amt? = null): Amt? {
        if (a.u == to) return a
        if (a.u.kind == to.kind && to.kind != Kind.COUNT) return Amt(a.n * a.u.base / to.base, to)
        val g = grams(a, packSize)
        if (g != null) {
            val one = grams(Amt(1.0, to), packSize)
            if (one != null && one > 0) return Amt(g / one, to)
        }
        // Two loose counts of the same thing ("2 whole" and "2 pieces") are taken as equal.
        if (a.u.kind == Kind.COUNT && to.kind == Kind.COUNT && pieces.isEmpty() && a.u != U.SERVING && to != U.SERVING) return Amt(a.n, to)
        return null
    }

    companion object {
        private fun days(s: String): Int? {
            val m = Regex("^(\\d+)([dwmy])$").find(s) ?: return null
            val n = m.groupValues[1].toInt()
            return when (m.groupValues[2]) { "d" -> n; "w" -> n * 7; "m" -> n * 30; else -> n * 365 }
        }

        /** One line of foods.txt. */
        fun line(l: String): Food? {
            val p = l.split('|')
            if (p.size != 11) return null
            var shelf = Shelf()
            for (t in p[7].split(' ')) if (t.length > 1) {
                val d = days(t.substring(1)) ?: continue
                shelf = when (t[0]) {
                    'p' -> shelf.copy(pantry = d); 'f' -> shelf.copy(fridge = d); 'z' -> shelf.copy(freezer = d); 'o' -> shelf.copy(opened = d)
                    else -> shelf
                }
            }
            return Food(
                key = p[0], name = p[1], category = Category.of(p[2]), place = Place.of(p[3]) ?: Place.PANTRY,
                parent = p[4].ifEmpty { null }, cup = p[5].toDoubleOrNull(),
                pieces = p[6].split(';').mapNotNull { x ->
                    val (k, v) = x.split('=').let { if (it.size == 2) it else return@mapNotNull null }
                    v.toDoubleOrNull()?.let { k.trim() to it }
                }.toMap(),
                shelf = shelf, pack = Amt.parse(p[8]), flags = p[9], names = p[10].split(',').map { it.trim() }.filter { it.isNotEmpty() },
            )
        }

        fun from(m: JsonMap): Food? {
            return Food(
                key = m.str("key") ?: return null, name = m.str("name") ?: return null, category = Category.of(m.str("cat")),
                place = Place.of(m.str("place")) ?: Place.PANTRY, parent = m.str("parent"), names = m.strs("names"),
                pack = m.str("pack")?.let { Amt.parse(it) }, flags = m.str("flags") ?: "",
            )
        }
    }

    fun json(): JsonMap = mapOf(
        "key" to key, "name" to name, "cat" to category.key, "place" to place.label.lowercase(), "parent" to parent,
        "names" to names.ifEmpty { null }, "pack" to pack?.let { "${Num.file(it.n)} ${it.u.names[0]}" }, "flags" to flags.ifEmpty { null },
    )
}

/** All the foods, and finding the one a name means. */
class FoodBook(builtIn: List<Food>, val custom: List<Food> = emptyList()) {
    private val base = builtIn
    val all: List<Food> = builtIn + custom
    private val byKey = all.associateBy { it.key }
    private val alias = HashMap<String, Food>()
    private var longest = 1

    init {
        // The person's own foods win, then a food's own name, then its other names.
        for (f in custom) for (n in listOf(f.name) + f.names) put(n, f)
        for (f in builtIn) put(f.name, f)
        for (f in builtIn) for (n in f.names) put(n, f)
        for (f in builtIn) put(f.key.replace('-', ' '), f)
    }

    private fun put(name: String, f: Food) {
        val w = Names.words(name)
        if (w.isEmpty()) return
        alias.putIfAbsent(w.joinToString(" "), f)
        if (w.size > longest) longest = w.size
    }

    fun with(custom: List<Food>): FoodBook = FoodBook(base, custom)

    operator fun get(key: String?): Food? = if (key == null) null else byKey[key]

    /** The food and everything it is a kind of: chicken-thigh, chicken. */
    fun line(key: String): List<String> {
        val out = ArrayList<String>(2)
        var k: String? = key
        while (k != null && k !in out) { out.add(k); k = byKey[k]?.parent }
        return out
    }

    fun children(key: String): List<Food> = all.filter { it.parent == key }

    /** The food an ingredient name means, or null when it isn't clearly one of them. */
    fun match(name: String): Food? = find(Names.words(name))

    private fun find(words: List<String>): Food? {
        if (words.isEmpty()) return null
        exact(words)?.let { return it }
        val a = words.filter { it !in soft }
        if (a.size < words.size && a.isNotEmpty()) exact(a)?.let { return it }
        tail(a.ifEmpty { words })?.let { return it }
        val b = a.filter { it !in state }
        if (b.isNotEmpty() && b.size < a.size) { exact(b)?.let { return it }; tail(b)?.let { return it } }
        val c = b.filter { it !in color }
        if (c.isNotEmpty() && c.size < b.size) { exact(c)?.let { return it }; tail(c)?.let { return it } }
        return null
    }

    private fun exact(w: List<String>): Food? = if (w.size > longest) null else alias[w.joinToString(" ")]

    /** The longest known name that ends the phrase ("smoked chicken apple sausage" is a sausage). */
    private fun tail(w: List<String>): Food? {
        var end = w.size
        while (end > 0) {
            for (from in maxOf(0, end - longest) until end) {
                if (end - from == 1 && from > 0 && w[from] in alone) continue
                val f = alias[w.subList(from, end).joinToString(" ")] ?: continue
                // "Bucatini pasta", "grana padano cheese": the word before says which one.
                if (from > 0) tail(w.subList(0, end - 1))?.let { g -> if (g.parent == f.key) return g }
                return f
            }
            if (w[end - 1] !in after) return null
            end--
        }
        return null
    }

    /** A shop product's food, from its name and (when known) the shelf it's sold on. */
    fun product(name: String, shelf: String? = null): Food? {
        val hint = Shelves.of(shelf)
        if (hint != null && hint.sure) return this[hint.food]
        val parts = name.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        for (p in parts) match(p)?.let { return it }
        match(name.replace(',', ' '))?.let { return it }
        return this[hint?.food]
    }

    /** For the picker: names that start with what was typed first, then names that contain it. */
    fun search(q: String, limit: Int = 40): List<Food> {
        val w = Names.fold(q).lowercase().trim()
        if (w.isEmpty()) return emptyList()
        val k = Names.key(q)
        val scored = all.mapNotNull { f ->
            val n = Names.fold(f.name).lowercase()
            val s = when {
                n == w || Names.key(f.name) == k -> 0
                n.startsWith(w) -> 1
                n.split(' ').any { it.startsWith(w) } -> 2
                f.names.any { Names.fold(it).startsWith(w) } -> 3
                f.names.any { a -> a.split(' ').any { it.startsWith(w) } } -> 4
                n.contains(w) || f.names.any { it.contains(w) } -> 5
                else -> return@mapNotNull null
            }
            Triple(s, if (f.common) 0 else 1, f)
        }
        return scored.sortedWith(compareBy({ it.first }, { it.second }, { it.third.name })).take(limit).map { it.third }
    }

    companion object {
        /** Words about size, cut or quality: they never change what the food is. */
        private val soft = setOf(
            "fresh", "freshly", "large", "small", "medium", "big", "extra", "jumbo", "chopped", "diced", "minced", "sliced", "grated", "shredded",
            "crushed", "boneless", "skinless", "skin", "on", "bone", "organic", "raw", "ripe", "very", "softened", "soft", "melted", "cold", "warm", "chilled",
            "optional", "finely", "coarsely", "thinly", "thickly", "roughly", "lightly", "loosely", "firmly", "packed", "good", "quality", "best", "lean", "room", "temperature",
            "uncooked", "peeled", "unpeeled", "seeded", "deseeded", "cored", "halved", "quartered", "trimmed", "cubed", "drained", "rinsed", "divided", "plus", "more",
            "about", "approximately", "thawed", "thick", "thin", "cut", "beaten", "pure", "real", "natural", "premium", "homemade", "store", "bought", "leftover",
            "washed", "cleaned", "scrubbed", "pitted", "stemmed", "torn", "crumbled", "squeezed", "strained", "sifted", "heaping", "scant", "level", "generous",
            "temp", "low", "sodium", "reduced", "fat", "free", "no", "added", "gluten", "lite", "light", "farm", "raised", "wild", "caught", "grass", "fed", "cage", "range",
            "piece", "pieces", "size", "sized", "bite", "inch", "thinly", "julienned", "shaved", "zested", "juiced", "mashed", "pureed", "heirloom", "young",
            "all", "natural", "style", "brand", "kind", "type", "any", "other", "additional", "remaining", "reserved", "each", "own", "nice", "tender", "crisp", "firm",
            "active", "instant", "regular", "standard", "classic", "traditional", "authentic", "gourmet", "original", "plain", "simple", "generic", "family", "pack", "value",
            "bunch", "handful", "package", "packet", "container", "jar", "can", "bag", "box", "bottle", "carton", "stick", "count", "tbsp", "tsp", "cup", "oz", "ounce", "lb", "pound", "g", "ml",
        )
        /** Words about how it was kept or cooked: dropped only when the name isn't known with them. */
        private val state = setOf(
            "dried", "dry", "ground", "frozen", "canned", "tinned", "jarred", "cooked", "smoked", "roasted", "toasted", "grilled", "baked", "steamed", "boiled", "fried", "sauteed",
            "sweet", "hot", "spicy", "mild", "unsweetened", "sweetened", "salted", "unsalted", "whole", "half", "hard", "sharp", "aged", "seasoned", "unseasoned", "flavored",
            "vegan", "vegetarian", "dairy", "creamy", "crunchy", "smooth", "chunky", "thick", "baby", "mini", "long", "short", "wide", "rolled", "quick", "old", "fashioned",
            "refined", "unrefined", "bleached", "unbleached", "pasteurized", "fermented", "pickled", "marinated", "blanched", "raw", "stale", "day", "crusty", "italian", "french",
            "greek", "mexican", "chinese", "japanese", "thai", "korean", "spanish", "indian", "american", "english", "european", "asian", "bulk", "deli", "breaded", "battered",
        )
        private val color = setOf("red", "green", "yellow", "white", "black", "brown", "purple", "orange", "golden", "dark", "blue", "pink")
        /** Words that are a food by themselves, but not after a word we don't know ("shishito pepper"). */
        private val alone = setOf("pepper", "clove", "fry", "starter", "chip", "bean", "steak", "cake", "herb", "nut", "seed", "roll", "ice", "fruit", "berry", "rib", "wing", "chili", "chile", "spirit", "white", "yolk", "flaky", "starch", "ranch", "port", "bay", "hop")

        /** Words that may follow a food without changing it: "salmon fillets", "thyme for garnish". */
        private val after = setOf(
            "piece", "chunk", "half", "slice", "strip", "cube", "fillet", "floret", "leaf", "sprig", "stem", "stalk", "wedge", "ring", "round", "segment", "kernel",
            "head", "bulb", "rib", "spear", "tip", "top", "meat", "fat", "skin", "bone", "serving", "serve", "garnish", "topping", "dusting", "sprinkling", "drizzling", "drizzle", "frying",
            "greasing", "brushing", "rolling", "taste", "needed", "need", "desired", "divided", "plus", "more", "extra", "optional", "room", "temperature", "note", "link",
            "crumble", "shaving", "matchstick", "coin", "stick", "block", "brick", "log", "ball", "bag", "can", "jar", "bottle", "box", "packet", "package", "bunch", "tender", "cutlet", "part",
            "dredging", "dredge", "cooking", "deep", "searing", "finishing", "finish", "coat", "coating", "cook", "choice", "liking", "crumb",
            "on", "off", "removed", "separated", "each", "total", "mix", "blend", "variety", "product", "original", "natural", "organic", "style", "flavor", "unsalted", "salted",
        )

        fun load(text: String): FoodBook = FoodBook(text.lineSequence().filter { it.isNotBlank() && it[0] != '#' }.mapNotNull { Food.line(it) }.toList())
    }
}

/**
 * Shop shelves (the USDA product list's food categories, and Open Food Facts' tags) as foods. Sure
 * ones win over the product's name, because there the name is mostly flavors: a "Peanut Butter &
 * Chocolate" bar is a bar, a "Tomato Basil" soup is soup.
 */
object Shelves {
    data class Hint(val food: String, val sure: Boolean)

    private val rules = listOf(
        "ice cream" to "ice-cream!", "frozen dessert" to "ice-cream!", "popsicle" to "ice-cream!", "candy" to "candy!", "confection" to "candy!", "chewing gum" to "candy!",
        "cookie" to "cookie", "snack, energy" to "granola-bar!", "granola bar" to "granola-bar!", "energy bar" to "granola-bar!", "canned soup" to "canned-soup!", "other soups" to "canned-soup!", "soups" to "canned-soup!",
        "chili & stew" to "canned-chili!", "frozen dinners" to "frozen-meal!", "frozen meals" to "frozen-meal!", "frozen appetizers" to "frozen-meal!", "entrees, sides" to "frozen-meal!", "ready-made" to "frozen-meal!",
        "pizza sauce" to "pasta-sauce", "pizza" to "frozen-pizza!", "frozen breakfast" to "frozen-waffle!", "frozen pancakes" to "frozen-waffle!",
        "chips, pretzels" to "potato-chip", "popcorn, peanuts" to "popcorn", "crackers" to "cracker!", "other snacks" to "granola-bar", "wholesome snacks" to "granola-bar",
        "soda" to "soda!", "carbonated" to "soda!", "energy drinks" to "soda!", "energy, protein" to "protein-powder!", "sport drinks" to "soda!", "powdered drinks" to "soda", "iced & bottle tea" to "tea!", "tea bags" to "tea!",
        "cakes, cupcakes" to "cookie!", "sweet rolls" to "croissant", "salad dressing & mayo" to "salad-dressing", "dips & salsa" to "salsa", "deli salads" to "hummus", "sandwiches" to "frozen-meal!",
        "ketchup, mustard" to "bbq-sauce", "pasta & pizza sauce" to "pasta-sauce", "gravy" to "gravy!", "cooking sauces" to "hoisin", "ethnic sauces" to "hoisin",
        "cereal" to "cereal", "breads & buns" to "bread", "bread & muffin mixes" to "pancake-mix", "cake, cookie & cupcake mixes" to "cake-mix!", "baking decorations" to "sprinkle", "gelatin" to "gelatin!", "pudding" to "gelatin!",
        "yogurt" to "yogurt", "cheese" to "cheese", "plant based milk" to "plant-milk", "milk additives" to "powdered-milk", "milk" to "milk", "butter & spread" to "butter", "cream" to "heavy-cream", "eggs" to "egg",
        "nut & seed butters" to "peanut-butter", "jam, jelly" to "jam!", "honey" to "honey", "syrups" to "maple-syrup", "sugar" to "sugar",
        "frozen vegetables" to "mixed-vegetable", "canned vegetables" to "mixed-vegetable", "tomatoes" to "diced-tomato", "canned & bottled beans" to "pinto-bean", "canned fruit" to "canned-fruit", "frozen fruit" to "mixed-berry",
        "french fries" to "french-fry!", "canned tuna" to "tuna!", "canned seafood" to "sardine", "fish & seafood" to "white-fish", "canned meat" to "lunch-meat",
        "cold cuts" to "lunch-meat", "salami" to "lunch-meat", "sausages" to "sausage", "bacon" to "bacon", "poultry, chicken" to "chicken", "frozen patties" to "ground-beef", "other meats" to "beef", "vegetarian frozen meats" to "tempeh",
        "pasta" to "pasta", "noodles" to "noodle", "rice" to "rice", "flours" to "flour", "stuffing" to "bread-crumb", "mexican dinner mixes" to "taco-shell",
        "seasoning mixes" to "seasoned-salt", "herbs & spices" to "seasoned-salt", "oils" to "vegetable-oil", "vinegar" to "vinegar", "pickles, olives" to "pickle",
        "juice" to "juice", "water" to "water", "coffee" to "coffee", "alcohol" to "liquor", "fruit & vegetable" to "canned-fruit",
    )

    fun of(shelf: String?): Hint? {
        val s = shelf?.lowercase()?.trim() ?: return null
        if (s.isEmpty()) return null
        val r = rules.firstOrNull { s.contains(it.first) } ?: return null
        return Hint(r.second.removeSuffix("!"), r.second.endsWith("!"))
    }
}

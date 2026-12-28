// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** One ingredient, as the lists need it: the foods that would do, and how much. */
data class Need(
    val name: String, val foods: List<String>, val amt: Amt? = null, val each: Amt? = null, val optional: Boolean = false, val loose: Boolean = false,
) {
    fun line(): String = listOf(
        name.replace(Regex("[\\t\\n]"), " "), foods.joinToString(","), amt?.let { Num.file(it.n) + " " + it.u.name } ?: "", each?.let { Num.file(it.n) + " " + it.u.name } ?: "",
        (if (optional) "o" else "") + (if (loose) "l" else ""),
    ).joinToString("\t")

    companion object {
        private fun amt(s: String): Amt? = s.split(' ').let { p -> if (p.size != 2) null else p[0].toDoubleOrNull()?.let { n -> U.entries.firstOrNull { it.name == p[1] }?.let { Amt(n, it) } } }

        fun line(s: String): Need? {
            val p = s.split('\t')
            if (p.size < 5) return null
            return Need(p[0], p[1].split(',').filter { it.isNotEmpty() }, amt(p[2]), amt(p[3]), 'o' in p[4], 'l' in p[4])
        }

        fun of(i: Ing, book: FoodBook): Need {
            val foods = (listOf(i.name) + i.or).mapNotNull { book.match(it)?.takeIf { f -> !f.vague }?.key }.distinct()
            return Need(i.name, foods, i.amt, i.each, i.optional, i.loose)
        }
    }
}

/** What the recipe lists keep in memory for each recipe; the file itself is read when it's opened. */
data class Card(
    val id: String, val title: String, val meal: Meal, val needs: List<Need>, val source: String, val minutes: Int? = null, val servings: Double? = null, val image: String? = null, val added: Int = 0,
) {
    companion object {
        fun of(id: String, r: Recipe, source: String, book: FoodBook, meal: Meal? = null, added: Int = 0): Card {
            val needs = r.ings.map { Need.of(it, book) }
            val foods = needs.mapNotNull { n -> n.foods.firstOrNull()?.let { book[it] } }
            return Card(id, r.title, meal ?: r.meal ?: Meals.guess(r.title, foods, r.tags), needs, source, r.minutes, r.servings, r.image, added)
        }
    }
}

/** What's never offered: foods, whole allergen groups, and words. */
data class Avoid(val foods: Set<String> = emptySet(), val allergens: Set<Allergen> = emptySet(), val words: Set<String> = emptySet()) {
    val empty: Boolean get() = foods.isEmpty() && allergens.isEmpty() && words.isEmpty()

    fun food(f: Food?, name: String, book: FoodBook): Boolean {
        val n = " " + Names.fold(name).lowercase().replace('-', ' ') + " "
        if (words.any { w -> w.isNotBlank() && Regex("\\b" + Regex.escape(Names.key(w))).containsMatchIn(Names.key(name)) }) return true
        if (f == null) return false
        if (book.line(f.key).any { it in foods }) return true
        if (allergens.isEmpty()) return false
        val vegan = "vegan" in n || "plant based" in n
        return f.allergens.any { a ->
            a in allergens && !(a == Allergen.GLUTEN && ("gluten free" in n || "corn tortilla" in n || "tamari" in n)) &&
                !(a == Allergen.DAIRY && (vegan || "dairy free" in n || "non dairy" in n)) && !(a == Allergen.EGG && (vegan || "egg free" in n || "eggless" in n))
        }
    }

    /** True when there's no way to make this ingredient without something avoided. */
    fun need(n: Need, book: FoodBook): Boolean =
        if (n.foods.isEmpty()) food(null, n.name, book) else n.foods.all { food(book[it], if (n.foods.size == 1) n.name else book[it]?.name ?: n.name, book) }
}

/** The kitchen as the matcher sees it. */
class Stock(val book: FoodBook, packs: List<Pack>, val always: Set<String>, today: Int) {
    private val byFood: Map<String, List<Pack>> = packs.filter { it.amt.n > 0 && !it.meal }.groupBy { it.food }
    /** For every food something here satisfies: the foods here that do. Chicken thighs satisfy "chicken". */
    private val satisfied = HashMap<String, MutableList<String>>()
    /** Days left on what's here, by food; only what runs out within the week. */
    val soon: Map<String, Int> = byFood.mapNotNull { (k, l) -> l.mapNotNull { it.expires }.minOrNull()?.let { it - today }?.takeIf { it in -2..7 }?.let { k to it } }.toMap()

    init {
        for (k in byFood.keys) for (a in book.line(k)) satisfied.getOrPut(a) { ArrayList() }.add(k)
    }

    fun having(food: String): List<String> = satisfied[food].orEmpty()
    fun isAlways(food: String): Boolean = food in always || book[food]?.always == true
    fun packs(food: String): List<Pack> = byFood[food].orEmpty()

    /** Grams of these foods here; null when some of it can't be weighed. */
    fun grams(foods: List<String>): Double? {
        var sum = 0.0
        for (k in foods) for (p in packs(k)) sum += book[k]?.grams(p.amt, p.size) ?: return null
        return sum
    }
}

enum class Got { HAVE, SHORT, SWAP, MISSING, SKIP }

/** A swap that can be made now: `here` is the food in the kitchen for each of its parts. */
data class Option(val swap: Swap, val here: List<String>)

/** How one ingredient stands. `options` are the swaps that are in the kitchen, best first. */
data class Check(
    val need: Need, val got: Got, val using: String? = null, val swap: Option? = null, val options: List<Option> = emptyList(), val have: Double? = null, val want: Double? = null,
    /** Not here, but the dish works without it: a few sprigs of parsley. */
    val leaveOut: Boolean = false,
)

/** How a whole recipe stands against the kitchen. `rush` says how much it uses of what's about to run out: more, and sooner, is higher. */
class Standing(val card: Card, val checks: List<Check>, val soon: List<String>, val rush: Int = 0) {
    /** Ingredients that aren't here as written: what "missing 1" counts. */
    val short: List<Check> = checks.filter { it.got == Got.MISSING || it.got == Got.SHORT || it.got == Got.SWAP }
    val missing: Int get() = short.size
    val swaps: Int = short.count { it.got == Got.SWAP }
    /** Still missing when every swap is used. */
    val blocked: Int = short.size - swaps
    /** Swaps for what the dish is named after: "Blackened Salmon" made with tuna comes last. */
    val named: Int = if (swaps == 0) 0 else Names.key(card.title).let { t -> short.count { c -> c.got == Got.SWAP && Names.words(c.need.name).lastOrNull()?.let { it in t } == true } }
}

/** An amount of a food to take out of the kitchen. */
data class Taken(val food: String, val amt: Amt?, val each: Amt? = null)

enum class Show(val label: String) { NOW("Make now"), SWAPS("With swaps"), ONE("Missing 1"), TWO("Missing 2"), ALL("All") }

class Matcher(private val book: FoodBook, private val swaps: SwapBook, val stock: Stock, private val avoid: Avoid, private val closeOnly: Boolean = false) {
    private class Found(val here: List<String>, val options: List<Option>)

    private val cache = HashMap<String, Found>()

    private fun find(food: String): Found = cache.getOrPut(food) {
        val here = stock.having(food)
        val options = swaps.forFood(food).mapNotNull { s ->
            if (closeOnly && s.level != Closeness.CLOSE) return@mapNotNull null
            val foods = s.parts.map { p ->
                stock.having(p.food).filter { !avoid.food(book[it], book[it]?.name ?: it, book) }.minByOrNull { stock.soon[it] ?: 99 } ?: p.food.takeIf { stock.isAlways(it) } ?: return@mapNotNull null
            }
            // "Any cheese" for Gruyere is really the cheddar that's here, however it was reached.
            if (food in foods) null else Option(s, foods)
        }.distinctBy { it.here }
        Found(here, options)
    }

    /** What could stand in for an ingredient, best first, out of what's in the kitchen. Also for one that's here: it may have gone bad. */
    fun options(n: Need): List<Option> {
        // For a whole cut another whole cut comes before ground meat, and the other way around.
        val ground = n.foods.firstOrNull()?.startsWith("ground-") == true
        return n.foods.flatMap { find(it).options }.distinctBy { it.here }
            .sortedWith(compareBy({ if (it.swap.mine) 0 else if (it.swap.level == Closeness.CLOSE) 1 else 2 }, { o -> if (o.here.any { book[it]?.main == true && it.startsWith("ground-") != ground }) 1 else 0 }))
    }

    /** What else would do, that isn't in the kitchen: good to know in the store. */
    fun elsewhere(n: Need): List<Swap> {
        val here = options(n).map { it.swap.id }.toSet()
        return n.foods.flatMap { swaps.forFood(it) }.distinctBy { s -> s.parts.map { it.food } }.filter { s ->
            s.id !in here && (!closeOnly || s.level == Closeness.CLOSE) && s.parts.none { p -> p.food in n.foods || stock.having(p.food).isNotEmpty() || avoid.food(book[p.food], book[p.food]?.name ?: p.food, book) }
        }
    }

    /** The packages here that an ingredient would be taken from, the one to use first at the top. */
    fun packs(n: Need): List<Pack> = n.foods.flatMap { stock.having(it) }.distinct().flatMap { stock.packs(it) }.sortedWith(compareBy({ if (it.opened != null) 0 else 1 }, { it.expires ?: Int.MAX_VALUE }, { it.added }))

    /** Up to a quarter cup of a fresh herb. */
    private fun fewHerbs(n: Need): Boolean {
        val f = book[n.foods.firstOrNull()] ?: return false
        if (!f.herb) return false
        val a = n.amt ?: return true
        return (f.grams(a, n.each) ?: return true) <= (f.cup ?: 30.0) * 0.27
    }

    fun check(n: Need, times: Double = 1.0): Check {
        if (n.foods.any { stock.isAlways(it) }) return Check(n, Got.SKIP)
        for (f in n.foods) {
            val here = find(f).here
            if (here.isEmpty()) continue
            val a = n.amt
            val want = if (a == null || n.loose) null else book[f]?.grams(Amt(a.n * times, a.u), n.each)
            val have = if (want == null) null else stock.grams(here)
            // Close is good enough: it's only short when there's less than half of what it takes.
            if (want != null && have != null && have < want * 0.5) {
                return Check(n, if (n.optional) Got.SKIP else Got.SHORT, here.first(), null, options(n), have, want)
            }
            return Check(n, Got.HAVE, here.minByOrNull { stock.soon[it] ?: 99 }, have = have, want = want)
        }
        val o = options(n)
        if (n.optional) return Check(n, Got.SKIP, options = o, leaveOut = true)
        if (o.isEmpty()) return if (fewHerbs(n)) Check(n, Got.SKIP, leaveOut = true) else Check(n, Got.MISSING)
        return Check(n, Got.SWAP, o.first().here.first(), o.first(), o)
    }

    fun stand(c: Card, times: Double = 1.0): Standing {
        val checks = c.needs.map { check(it, times) }
        val soon = checks.filter { it.got == Got.HAVE }.mapNotNull { it.using }.filter { it in stock.soon }.distinct().sortedBy { stock.soon[it] }
        return Standing(c, checks, soon, soon.sumOf { rush(it) })
    }

    /** A pound of chicken for tomorrow counts for more than a lime for Friday. What's already past its date isn't pushed. */
    private fun rush(food: String): Int {
        val days = stock.soon[food] ?: return 0
        val f = book[food]
        return (if (days < 0) 2 else 9 - days) * (if (f?.main == true) 3 else if (f?.herb == true) 1 else 2)
    }

    fun avoided(c: Card): Boolean = !avoid.empty && (c.needs.any { avoid.need(it, book) } || avoid.words.any { w -> w.isNotBlank() && Names.key(w) in Names.key(c.title) })

    fun avoidedNeed(n: Need): Boolean = !avoid.empty && avoid.need(n, book)

    /** The recipes a filter shows, best first. */
    fun list(cards: List<Card>, show: Show, meal: Meal? = null, use: String? = null, favorites: Set<String> = emptySet(), onlyFavorites: Boolean = false, hidden: Set<String> = emptySet(), query: String = "", maxMinutes: Int? = null, soonFirst: Boolean = false): List<Standing> =
        lists(cards, meal, use, favorites, onlyFavorites, hidden, query, maxMinutes, listOf(show), soonFirst).getValue(show)

    /**
     * The same for every filter at once: each recipe is held against the kitchen only once. With
     * `soonFirst`, what uses up the food that runs out next comes before favorites and everything else.
     */
    fun lists(cards: List<Card>, meal: Meal? = null, use: String? = null, favorites: Set<String> = emptySet(), onlyFavorites: Boolean = false, hidden: Set<String> = emptySet(), query: String = "", maxMinutes: Int? = null, shows: List<Show> = Show.entries, soonFirst: Boolean = false): Map<Show, List<Standing>> {
        val q = Names.words(query)
        val all = ArrayList<Standing>()
        for (c in cards) {
            if (c.id in hidden || c.needs.isEmpty()) continue
            if (meal != null && c.meal != meal) continue
            if (onlyFavorites && c.id !in favorites) continue
            if (maxMinutes != null && (c.minutes ?: Int.MAX_VALUE) > maxMinutes) continue
            if (use != null && c.needs.none { n -> n.foods.any { f -> f == use || f in book.line(use) } }) continue
            if (q.isNotEmpty() && !matches(c, q)) continue
            if (avoided(c)) continue
            all.add(stand(c))
        }
        // The same dish from two places is shown once: the favorite, then the person's own, then any.
        val once = all.groupBy { Names.key(it.card.title) + "|" + it.card.needs.size }.values.map { l -> if (l.size == 1) l[0] else l.minBy { if (it.card.id in favorites) 0 else if (it.card.source == "mine") 1 else 2 } }
        return shows.associateWith { show ->
            once.filter { s ->
                when (show) {
                    Show.NOW -> s.missing == 0
                    Show.SWAPS -> s.blocked == 0 && s.swaps > 0
                    Show.ONE -> s.missing == 1
                    Show.TWO -> s.missing == 2
                    Show.ALL -> true
                }
            }.sortedWith(
                compareBy<Standing>({ if (q.isNotEmpty()) title(it.card, q) else 0 }, { if (soonFirst) -it.rush else 0 }, { if (show == Show.ALL) it.missing.coerceAtMost(9) else it.blocked }, { if (it.card.id in favorites) 0 else 1 }, { it.named }, { -it.soon.size.coerceAtMost(3) }, { it.swaps }, { if (it.card.image != null) 0 else 1 }, { if (it.card.needs.size < 4) 1 else 0 }, { it.card.title.lowercase() }),
            )
        }
    }

    private fun tidy(a: Amt): Amt = when {
        a.u.kind != Kind.COUNT -> a.nice()
        a.n >= 3 -> Amt(Math.rint(a.n), a.u) // four cutlets are eight thighs, not 8.2
        else -> Amt(maxOf(0.5, Math.rint(a.n * 2) / 2), a.u)
    }

    /**
     * What an ingredient takes out of the kitchen when the recipe is made, `times` over, as
     * written or with a swap. The amount is null when the recipe doesn't give one.
     */
    fun take(c: Check, times: Double = 1.0, swap: Option? = c.swap): List<Taken> {
        val n = c.need
        val a = n.amt?.takeIf { !n.loose }?.let { Amt(it.n * times, it.u) }
        if (swap == null) return c.using?.takeIf { c.got == Got.HAVE || c.got == Got.SHORT }?.let { listOf(Taken(it, a, n.each)) } ?: emptyList()
        val f = book[swap.swap.food]
        return swap.swap.parts.zip(swap.here).mapNotNull { (p, here) ->
            if (stock.isAlways(here)) return@mapNotNull null
            val to = book[here]
            val x = when {
                a == null -> null
                p.byVolume -> Amt(a.n * p.ratio, a.u)
                else -> f?.grams(a, n.each)?.let { g -> to?.convert(Amt(g * p.ratio, U.G), if (a.u.container) U.OZ else a.u) ?: Amt(g * p.ratio / U.OZ.base, U.OZ) } ?: Amt(a.n * p.ratio, a.u)
            }
            Taken(here, x?.let { tidy(it) }, if (x?.u == a?.u) n.each else null)
        }
    }

    private fun title(c: Card, q: List<String>): Int { val t = Names.key(c.title); return if (q.all { it in t }) 0 else 1 }

    private fun matches(c: Card, q: List<String>): Boolean {
        val t = Names.key(c.title)
        return q.all { w -> w in t || c.needs.any { n -> Names.key(n.name).contains(w) } }
    }
}

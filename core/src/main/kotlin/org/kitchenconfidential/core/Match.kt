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

    private val citrus = setOf("lemon", "lime", "orange", "grapefruit")
    private val peel = Regex("\\b(?:zest|peel|rind)\\b", RegexOption.IGNORE_CASE)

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
        return n.foods.flatMap { find(it).options }.distinctBy { it.here }.filter { fits(it.swap, n, it.here) }
            .sortedWith(compareBy({ if (it.swap.mine) 0 else if (it.swap.level == Closeness.CLOSE) 1 else 2 }, { o -> if (o.here.any { book[it]?.main == true && it.startsWith("ground-") != ground }) 1 else 0 }))
    }

    /** Some only work for a little of it, and nothing but another peel stands in for a peel. */
    private fun fits(s: Swap, n: Need, with: List<String>): Boolean {
        if (peel.containsMatchIn(n.name) && with.any { it !in citrus }) return false
        val most = s.upTo ?: return true
        val a = n.amt ?: return true
        return (book[s.food]?.grams(a, n.each) ?: return true) <= most
    }

    /** What else would do, that isn't in the kitchen: good to know in the store. */
    fun elsewhere(n: Need): List<Swap> {
        val here = options(n).map { it.swap.id }.toSet()
        return n.foods.flatMap { swaps.forFood(it) }.distinctBy { s -> s.parts.map { it.food } }.filter { s ->
            s.id !in here && (!closeOnly || s.level == Closeness.CLOSE) && fits(s, n, s.parts.map { it.food }) && s.parts.none { p -> p.food in n.foods || stock.having(p.food).isNotEmpty() || avoid.food(book[p.food], book[p.food]?.name ?: p.food, book) }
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

    /**
     * What an ingredient takes out of the kitchen when the recipe is made, `times` over, as
     * written or with a swap. The amount is null when the recipe doesn't give one.
     */
    fun take(c: Check, times: Double = 1.0, swap: Option? = c.swap): List<Taken> {
        val n = c.need
        val a = n.amt?.takeIf { !n.loose }?.let { Amt(it.n * times, it.u) }
        if (swap == null) return c.using?.takeIf { c.got == Got.HAVE || c.got == Got.SHORT }?.let { listOf(Taken(it, a, n.each)) } ?: emptyList()
        return parts(c, a, swap).filter { !stock.isAlways(it.food) }
    }

    /** What to use instead of an ingredient, and how much: half an onion for the three shallots. */
    fun instead(c: Check, times: Double, swap: Option): List<Taken> = parts(c, c.need.amt?.takeIf { !c.need.loose }?.let { Amt(it.n * times, it.u) }, swap)

    private fun parts(c: Check, a: Amt?, swap: Option): List<Taken> {
        val n = c.need
        val f = book[swap.swap.food]
        return swap.swap.parts.zip(swap.here).map { (p, here) ->
            val to = book[here]
            Taken(here, a?.let { amount(it, n, f, to, p) })
        }
    }

    /**
     * How much of a stand-in: cup for cup when that's how the recipe measures, otherwise by weight,
     * in a unit a cook would use for it. A stand-in is never exact, so it's an amount there's a spoon for.
     */
    private fun amount(a: Amt, n: Need, f: Food?, to: Food?, p: SwapPart): Amt {
        // Dried herbs for fresh ones: a third as much. (Some fresh ones are known under the dried one's name.)
        val ratio = p.ratio * if (!p.byVolume && to?.category == Category.SPICES && f?.category == Category.SPICES && n.name.contains("fresh", true)) 1.0 / 3 else 1.0
        if (to == null) return rough(Amt(a.n * ratio, a.u))
        val u = unit(a.u, f, to).let { u ->
            // Four shrimp aren't half a chicken: when pieces for pieces comes out silly, it's weighed.
            val pieces = if (u.kind == Kind.COUNT && u == a.u && !p.byVolume) f?.grams(a, n.each)?.let { to.convert(Amt(it * ratio, U.G), u) } else null
            if (pieces != null && (pieces.n < 0.4 || pieces.n > maxOf(12.0, a.n * 4))) (if (to.main) U.OZ else if (to.cup != null) U.CUP else u) else u
        }
        if (a.u.kind == Kind.VOLUME && u.kind == Kind.VOLUME && (p.byVolume || p.ratio == 1.0)) return if (ratio == 1.0 && '.' !in a.cook().show()) a.cook() else rough(Amt(a.n * ratio, a.u))
        val x = if (p.byVolume) f?.convert(a, U.CUP, n.each)?.let { cups -> to.convert(Amt(cups.n * ratio, U.CUP), u) }
        else f?.grams(a, n.each)?.let { g -> to.convert(Amt(g * ratio, U.G), u) ?: Amt(g * ratio / U.OZ.base, U.OZ) }
        if (x != null && ratio == 1.0 && x.u == a.u && x.u.kind == Kind.MASS) return a.cook()
        return rough(x ?: Amt(a.n * ratio, a.u))
    }

    /** What a stand-in is measured with. */
    private fun unit(u: U, f: Food?, to: Food): U {
        val spice = to.category == Category.SPICES && to.cup != null && "each" !in to.pieces
        val each = to.pieces["each"]
        val own = when {
            spice -> U.TSP
            to.main -> U.OZ
            to.category == Category.PRODUCE && !to.herb && "clove" in to.pieces -> U.CLOVE
            to.category == Category.PRODUCE && !to.herb && "stalk" in to.pieces && "bunch" in to.pieces && each != null && each >= 30 -> U.STALK
            to.category == Category.PRODUCE && !to.herb && "inch" !in to.pieces && each != null && each in 10.0..300.0 -> U.EACH
            to.category == Category.BAKERY && "slice" in to.pieces -> U.SLICE
            to.cup != null -> U.CUP
            else -> U.OZ
        }
        return when {
            u.kind == Kind.MASS -> if (spice) own else u
            u.kind == Kind.VOLUME -> if (f?.category == Category.SPICES && to.category == Category.PRODUCE && !to.herb) own else if (to.cup != null || to.category == Category.DRINKS || to.category == Category.OILS) u else own
            u.container -> if (own == U.CUP && to.category in setOf(Category.CANNED, Category.GRAINS, Category.FROZEN)) U.OZ else own
            u == U.EACH && own in setOf(U.STALK, U.CLOVE, U.SLICE) -> own
            // Pieces for pieces when they're the same kind of thing: thighs for breasts, an onion for shallots.
            u.names.any { it in to.pieces } && f != null && (f.category == to.category || (f.main && to.main)) && own != U.SLICE && u != U.LEAF && u != U.SPRIG && u != U.BUNCH -> u
            else -> own
        }
    }

    private fun rough(a: Amt): Amt = near(a).let { if (it.u == U.TSP && it.n == 3.0) Amt(1.0, U.TBSP) else if (it.u == U.TBSP && it.n == 4.0) Amt(0.25, U.CUP) else it }

    private fun near(a: Amt): Amt {
        fun near(x: Double, vararg parts: Double): Double { val w = Math.floor(x); return (parts.map { w + it } + listOf(w, w + 1)).filter { it > 0 }.minBy { Math.abs(it - x) } }
        val x = if (a.u.kind == Kind.COUNT) a else a.nice()
        return when (x.u) {
            U.TSP -> if (x.n < 0.09) Amt(1.0, U.PINCH) else Amt(if (x.n < 1) near(x.n, 0.125, 0.25, 0.5, 0.75) else near(x.n, 0.5), U.TSP)
            U.TBSP -> Amt(near(x.n, 0.5), U.TBSP)
            U.CUP -> Amt(near(x.n, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75), U.CUP)
            U.OZ -> Amt(if (x.n < 2) near(x.n, 0.25, 0.5, 0.75) else near(x.n, 0.5), U.OZ)
            U.LB, U.KG, U.L, U.PINT, U.QUART, U.GAL, U.FLOZ -> Amt(near(x.n, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75), x.u)
            U.G, U.ML -> Amt(if (x.n >= 20) Math.rint(x.n / 5) * 5 else Math.rint(x.n).coerceAtLeast(1.0), x.u)
            U.PINCH, U.DASH, U.DROP -> x
            // Four cutlets are eight thighs, not 8.2.
            else -> Amt(if (x.n >= 3) Math.rint(x.n) else maxOf(0.5, Math.rint(x.n * 2) / 2), x.u)
        }
    }

    /** "½ onion", "2 tbsp lemon juice", "3 cloves garlic": a stand-in and how much of it, for this ingredient. */
    fun say(c: Check, times: Double, swap: Option, measure: Measure = Measure.WRITTEN): String = instead(c, times, swap).joinToString(" + ") { t ->
        val f = book[t.food]
        val a = t.amt
        val shown = a?.let { Convert.ingredient(Ing(f?.name ?: t.food, it), 1.0, measure, f).text }.orEmpty()
        val name = (f?.name ?: t.food).lowercase()
        val said = when {
            a != null && a.u.kind == Kind.VOLUME && t.food in citrus -> Names.singular(name) + if (peel.containsMatchIn(c.need.name)) " zest" else " juice"
            a?.u == U.EACH -> Names.counted(name, a.n)
            else -> name
        }
        "$shown $said".trim()
    }

    private fun title(c: Card, q: List<String>): Int { val t = Names.key(c.title); return if (q.all { it in t }) 0 else 1 }

    private fun matches(c: Card, q: List<String>): Boolean {
        val t = Names.key(c.title)
        return q.all { w -> w in t || c.needs.any { n -> Names.key(n.name).contains(w) } }
    }
}

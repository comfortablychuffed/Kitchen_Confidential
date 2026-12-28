// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A new package, as the quick menu after a scan has it. */
data class NewPack(
    val food: String, val label: String, val size: Amt, val count: Int = 1, val place: Place? = null, val expires: Int? = null, val price: Double? = null, val store: String? = null,
    val barcode: String? = null, val left: Double = 1.0, val opened: Boolean = false, val note: String = "", val photo: String? = null,
    /** The spot it goes in. Without one it goes where this food was last kept. */
    val spot: String? = null,
    /** The day it was bought, when that isn't today. */
    val day: Int? = null,
    /** Bought for sure (off a receipt): it takes the place of what was checked off the list, and checks off what wasn't. */
    val receipt: Boolean = false,
)

/** One line of "Made it": this much of this food is taken from the kitchen. */
data class Use(val food: String, val amt: Amt, val each: Amt? = null)

data class Change(val food: String, val label: String, val text: String)

/** A food that's worth buying, and why. */
data class Low(val food: String, val name: String, val reason: String, val out: Boolean)

/**
 * What can be done in the kitchen. Each function takes the kitchen as it is and gives back the
 * kitchen after; nothing here touches the phone, so all of it is covered by plain tests.
 */
class Actions(val book: FoodBook, val today: Int, private val newId: () -> String = { java.util.UUID.randomUUID().toString().take(12) }) {

    // ---- dates -------------------------------------------------------------------------------

    /** When a food kept in this place usually runs out, counted from today or the day it was bought. */
    fun guess(food: Food?, place: Place, opened: Boolean = false, from: Int = today): Int? {
        val s = food?.shelf ?: return null
        val whole = when (place) {
            Place.PANTRY -> s.pantry ?: s.fridge
            Place.FRIDGE -> s.fridge ?: s.pantry
            Place.FREEZER -> s.freezer ?: s.fridge?.let { it * 6 } ?: s.pantry
        } ?: return null
        val days = if (opened && place != Place.FREEZER && s.opened != null) min(whole, s.opened) else whole
        return from + days
    }

    private fun food(k: String): Food? = book[k]

    // ---- packages ----------------------------------------------------------------------------

    fun add(k: Kitchen, n: NewPack): Kitchen {
        if (n.barcode == null && !n.receipt) return put(k, n)
        // Checked off in the store, scanned at home: that's the same package, not another one.
        var from = k
        val day = n.day ?: today
        val instead = k.packs.filter { it.listed && it.added >= day - 3 && same(it.food, n.food) }.take(n.count.coerceAtLeast(1))
        for (p in instead) from = remove(from, p.id)
        val out = put(from, n)
        val old = instead.map { it.id }.toSet()
        val had = k.packs.map { it.id }.toSet()
        val new = out.packs.map { it.id }.filter { it !in had }
        return out.copy(groceries = out.groceries.map { g ->
            when {
                g.packs.any { it in old } -> g.copy(packs = g.packs.filter { it !in old } + new)
                // It was on the list, and the receipt says it was bought.
                n.receipt && !g.done && g.food != null && g.added <= day && same(g.food, n.food) -> g.copy(done = true, packs = new)
                else -> g
            }
        })
    }

    /** One is the other, or a kind of it: chicken thighs for "chicken". */
    private fun same(a: String, b: String): Boolean = a in book.line(b) || b in book.line(a)

    private fun put(k: Kitchen, n: NewPack): Kitchen {
        val f = food(n.food)
        val said = k.spot(n.spot)?.takeIf { !it.whole }
        val place = said?.place ?: n.place ?: f?.place ?: Place.PANTRY
        val spot = said ?: usual(k, n.food, place)
        val count = n.count.coerceIn(1, 200)
        val day = min(n.day ?: today, today)
        val packs = List(count) {
            Pack(
                id = newId(), food = n.food, label = n.label.ifBlank { f?.name ?: n.food }, amt = Amt(n.size.n * n.left.coerceIn(0.01, 1.0), n.size.u), size = n.size, place = place, added = day,
                expires = n.expires ?: guess(f, place, n.opened || n.left < 0.95, day), guessed = n.expires == null, opened = if (n.opened || n.left < 0.95) today else null,
                price = n.price, store = n.store, barcode = n.barcode, note = n.note, photo = n.photo, spot = spot?.id,
            )
        }
        val learned = if (n.barcode == null) k.learned else k.learned + (n.barcode to Learned(n.label, n.food, n.size, place))
        val events = k.events + packs.map { Event(day, What.BUY, n.food, price = n.price, size = n.size, store = n.store, label = n.label) }
        return k.copy(packs = k.packs + packs, learned = learned, events = trim(events), notNow = k.notNow - n.food, where = if (said == null) k.where else k.where + (n.food to said.id))
    }

    private fun trim(e: List<Event>): List<Event> = if (e.size <= 6000) e else e.filter { it.day > today - 730 }.takeLast(5500)

    private fun change(k: Kitchen, id: String, f: (Pack) -> Pack?): Kitchen = k.copy(packs = k.packs.mapNotNull { if (it.id == id) f(it) else it })

    fun edit(k: Kitchen, p: Pack): Kitchen = change(k, p.id) { p }

    /** Sets how much is left. Nothing left takes the package off the list, as used up. */
    fun setLeft(k: Kitchen, id: String, n: Double): Kitchen {
        val p = k.packs.firstOrNull { it.id == id } ?: return k
        if (n <= p.size.n * 0.02) return usedUp(k, id)
        val used = p.amt.n - n
        val now = p.copy(amt = Amt(n, p.amt.u), size = Amt(max(p.size.n, n), p.size.u), check = false).let { if (used > 0 && !it.meal) touch(it) else it }
        val e = if (used > p.size.n * 0.02) k.events + Event(today, What.USE, p.food, used / p.size.n) else k.events
        return change(k, id) { now }.copy(events = trim(e))
    }

    /**
     * Using some of a sealed package opens it, and an opened one doesn't keep as long. Taking one
     * lemon out of four doesn't cut the other three.
     */
    private fun touch(p: Pack): Pack {
        val f = food(p.food)
        val loose = f?.category == Category.PRODUCE && p.size.u == U.EACH && p.size.n >= 2
        return if (p.opened != null || p.meal || loose || f?.shelf?.opened == null) p else open(p)
    }

    private fun open(p: Pack): Pack {
        val g = guess(food(p.food), p.place, true)
        val e = when { g == null -> p.expires; p.expires == null -> g; else -> min(p.expires, g) }
        return p.copy(opened = today, expires = e, guessed = p.guessed || e != p.expires)
    }

    fun open(k: Kitchen, id: String): Kitchen = change(k, id) { open(it) }

    fun usedUp(k: Kitchen, id: String): Kitchen {
        val p = k.packs.firstOrNull { it.id == id } ?: return k
        return change(k, id) { null }.copy(events = trim(k.events + Event(today, What.USE, p.food, p.left)))
    }

    /** Thrown out: gone, but not counted as something this kitchen goes through. */
    fun toss(k: Kitchen, id: String): Kitchen {
        val p = k.packs.firstOrNull { it.id == id } ?: return k
        return change(k, id) { null }.copy(events = trim(k.events + Event(today, What.TOSS, p.food, p.left, price = p.price)))
    }

    /** Takes it off the list as if it had never been there (a mistake). */
    fun remove(k: Kitchen, id: String): Kitchen {
        val p = k.packs.firstOrNull { it.id == id } ?: return k
        val i = k.events.indexOfLast { it.what == What.BUY && it.food == p.food && it.day == p.added }
        return change(k, id) { null }.copy(events = if (i < 0) k.events else k.events.toMutableList().also { it.removeAt(i) })
    }

    /** Moving to the freezer or out of it changes the date. */
    fun move(k: Kitchen, id: String, to: Place): Kitchen = change(k, id) { p -> if (p.place == to) p else moved(p, to).copy(spot = usual(k, p.food, to)?.id) }

    private fun moved(p: Pack, to: Place): Pack {
        val g = guess(food(p.food), to, p.opened != null) ?: if (p.meal) today + (if (to == Place.FREEZER) FROZEN_MEAL_DAYS else LEFTOVER_DAYS) else null
        val keepTyped = !p.guessed && p.place != Place.FREEZER && to != Place.FREEZER && p.expires != null
        return p.copy(place = to, expires = if (keepTyped) p.expires else g ?: p.expires, guessed = if (keepTyped) false else g != null || p.guessed)
    }

    /** A finished meal in the fridge or the freezer, in as many containers as it was split into. */
    fun leftovers(k: Kitchen, name: String, servings: Double, recipe: String? = null, place: Place = Place.FRIDGE, containers: Int = 1, made: List<String> = emptyList()): Kitchen {
        if (servings <= 0) return k
        val n = containers.coerceIn(1, 40)
        // Five servings in two containers are three and two.
        val each = if (servings == Math.rint(servings) && servings >= n) List(n) { i -> floor(servings / n) + (if (i < servings.toInt() % n) 1 else 0) } else List(n) { servings / n }
        val days = if (place == Place.FREEZER) FROZEN_MEAL_DAYS else LEFTOVER_DAYS
        return k.copy(packs = k.packs + each.map { s -> Amt(s, U.SERVING).let { a -> Pack(newId(), "meal:" + (recipe ?: Names.key(name)), name, a, a, place, today, expires = today + days, guessed = true, meal = true, made = made.take(30)) } })
    }

    // ---- where things are --------------------------------------------------------------------

    /** Where this food was last put, when that's in this place. */
    private fun usual(k: Kitchen, food: String, place: Place): Spot? = k.spot(k.where[food])?.takeIf { it.place == place && !it.whole }

    /** Adds a spot, or changes its name, place or pictures. What's in it moves along with it. */
    fun saveSpot(k: Kitchen, s: Spot): Kitchen {
        val i = k.spots.indexOfFirst { it.id == s.id }
        if (i < 0) return k.copy(spots = k.spots + s)
        val out = k.copy(spots = k.spots.toMutableList().also { it[i] = s })
        return if (k.spots[i].place == s.place) out else out.copy(packs = out.packs.map { if (it.spot == s.id) moved(it, s.place) else it })
    }

    /** What was in it stays in the pantry, fridge or freezer. */
    fun removeSpot(k: Kitchen, id: String): Kitchen =
        k.copy(spots = k.spots.filter { it.id != id }, where = k.where.filterValues { it != id }, packs = k.packs.map { if (it.spot == id) it.copy(spot = null) else it })

    /** Puts packages in a spot; without a spot, takes them out of the one they're in. */
    fun putIn(k: Kitchen, ids: Collection<String>, spot: String?): Kitchen {
        val s = k.spot(spot)?.takeIf { !it.whole }
        val set = ids.toSet()
        val foods = k.packs.filter { it.id in set && !it.meal }.map { it.food }.distinct()
        return k.copy(
            packs = k.packs.map { p -> if (p.id !in set) p else if (s == null) p.copy(spot = null) else (if (p.place == s.place) p else moved(p, s.place)).copy(spot = s.id) },
            where = if (s == null) k.where - foods.toSet() else k.where + foods.associateWith { s.id },
        )
    }

    // ---- notes on recipes --------------------------------------------------------------------

    fun note(k: Kitchen, recipe: String, text: String, step: Int? = null): Kitchen =
        if (text.isBlank()) k else k.copy(notes = k.notes + (recipe to k.notes[recipe].orEmpty() + RecipeNote(newId(), text.trim(), today, step)))

    fun changeNote(k: Kitchen, recipe: String, id: String, text: String): Kitchen {
        val l = k.notes[recipe].orEmpty().mapNotNull { n -> if (n.id != id) n else if (text.isBlank()) null else n.copy(text = text.trim()) }
        return k.copy(notes = if (l.isEmpty()) k.notes - recipe else k.notes + (recipe to l))
    }

    // ---- cooking -----------------------------------------------------------------------------

    /** Takes what a recipe used out of the kitchen: opened packages first, then the oldest date. */
    fun cook(k: Kitchen, recipe: String, uses: List<Use>): Pair<Kitchen, List<Change>> {
        var now = k
        val changes = ArrayList<Change>()
        val events = ArrayList<Event>()
        for (u in uses) {
            if (u.amt.n <= 0) continue
            val f = food(u.food)
            val packs = now.packs.filter { !it.meal && it.amt.n > 0 && u.food in book.line(it.food) }.sortedWith(compareBy({ if (it.opened != null) 0 else 1 }, { it.expires ?: Int.MAX_VALUE }, { it.added }))
            if (packs.isEmpty()) continue
            var need = u.amt
            var done = false
            for (p in packs) {
                if (done) break
                val pf = food(p.food) ?: f
                // "1 can" is one whole package, whatever its size.
                val want = if (need.u.container && u.each == null && p.amt.u != need.u) Amt(need.n * p.size.n, p.size.u) else pf?.convert(need, p.amt.u, u.each ?: p.size)
                if (want == null) {
                    // No way to tell how much that is: ask at the weekly review.
                    now = change(now, p.id) { touch(it).copy(check = true) }
                    changes.add(Change(p.food, p.label, "check how much is left"))
                    done = true
                    break
                }
                val take = min(want.n, p.amt.n)
                val left = p.amt.n - take
                events.add(Event(today, What.USE, p.food, if (p.size.n > 0) take / p.size.n else 1.0))
                if (left <= p.size.n * 0.02) {
                    now = change(now, p.id) { null }
                    changes.add(Change(p.food, p.label, "used up"))
                } else {
                    now = change(now, p.id) { touch(it).copy(amt = Amt(left, p.amt.u)) }
                    changes.add(Change(p.food, p.label, "${Amt(left, p.amt.u).nice().show()} left"))
                }
                if (take >= want.n * 0.98) done = true
                else need = if (need.u.container && u.each == null && p.amt.u != need.u) Amt(need.n - take / p.size.n, need.u) else pf?.convert(Amt(want.n - take, want.u), need.u, u.each ?: p.size) ?: Amt(need.n * (1 - take / want.n), need.u)
            }
        }
        val m = now.made[recipe]
        return now.copy(made = now.made + (recipe to Made((m?.times ?: 0) + 1, today)), events = trim(now.events + events)) to changes
    }

    // ---- what to buy -------------------------------------------------------------------------

    /** How often a food is bought and what became of it lately. */
    private class Habit(val buys: Int, val recent: Int, val used: Int, val tossed: Int, val every: Int?, val lastUsed: Int)

    private fun habits(k: Kitchen): Map<String, Habit> {
        val by = k.events.filter { it.day > today - 180 }.groupBy { it.food }
        return by.mapValues { (_, l) ->
            val days = l.filter { it.what == What.BUY }.map { it.day }.distinct().sorted()
            val gaps = days.zipWithNext { a, b -> b - a }
            Habit(days.size, days.count { it > today - 60 }, l.count { it.what == What.USE }, l.count { it.what == What.TOSS }, if (gaps.isEmpty()) null else gaps.sum() / gaps.size, l.filter { it.what == What.USE }.maxOfOrNull { it.day } ?: 0)
        }
    }

    /**
     * Low or out: things marked "keep on hand", things bought often, and everyday foods (the ones
     * on the setup checklist) for three weeks after they run out. Not what mostly gets thrown out.
     */
    fun low(k: Kitchen): List<Low> {
        val h = habits(k)
        val onList = k.groceries.filter { !it.done }.mapNotNull { it.food }.toSet()
        val out = ArrayList<Low>()
        for (key in (k.keep + h.keys)) {
            if (key in onList || key.startsWith("meal:") || (k.notNow[key] ?: 0) > today) continue
            val f = book[key] ?: continue
            if (f.always) continue
            val x = h[key]
            val keep = key in k.keep
            val often = x != null && (x.buys >= 3 || x.recent >= 2)
            if (!keep && !often && !(f.common && x != null)) continue
            if (!keep && x != null && x.tossed > 0 && x.tossed * 2 >= x.tossed + x.used) continue
            val here = k.packs.filter { key in book.line(it.food) && !it.meal }
            val full = here.sumOf { it.left }
            val why = if (keep) "you keep this on hand" else if (!often) null else x?.every?.let { "you buy it about every ${days(it)}" } ?: "you buy this often"
            val few = full <= 0.3 || (f.pieces.containsKey("each") && here.isNotEmpty() && here.all { it.amt.u == U.EACH } && here.first().size.n > 1 && here.sumOf { it.amt.n } <= max(1.0, (here.first().size.n * 0.25)))
            when {
                here.isEmpty() -> if (why != null) out.add(Low(key, f.name, "Out; $why", true)) else if (x!!.lastUsed > today - 21) out.add(Low(key, f.name, "Ran out ${Days.near(x.lastUsed, today)}", true))
                few -> out.add(Low(key, f.name, "Running low" + if (why == null) "" else "; $why", false))
            }
        }
        return out.sortedWith(compareBy({ !it.out }, { it.name }))
    }

    private fun days(n: Int): String = when { n < 10 -> "$n days"; n < 60 -> "${(n + 3) / 7} weeks"; else -> "${(n + 15) / 30} months" }

    fun notNow(k: Kitchen, food: String, forDays: Int = 14): Kitchen = k.copy(notNow = k.notNow.filterValues { it > today } + (food to today + forDays))

    // ---- groceries ---------------------------------------------------------------------------

    /** Puts something on the list, or adds to it when it's there already. */
    fun need(k: Kitchen, name: String, food: String? = book.match(name)?.key, amt: Amt? = null, why: String = ""): Kitchen {
        val f = food(food ?: "")
        val i = k.groceries.indexOfFirst { !it.done && (if (food != null) it.food == food else Names.key(it.name) == Names.key(name)) }
        if (i >= 0) {
            val g = k.groceries[i]
            val sum = when {
                amt == null -> g.amt
                g.amt == null -> amt
                else -> f?.convert(amt, g.amt.u)?.let { Amt(g.amt.n + it.n, g.amt.u) } ?: if (amt.u == g.amt.u) Amt(g.amt.n + amt.n, amt.u) else g.amt
            }
            val both = (g.why.split("; ") + why).filter { it.isNotBlank() }.distinct().joinToString("; ")
            return k.copy(groceries = k.groceries.toMutableList().also { it[i] = g.copy(amt = sum?.nice(), why = both) })
        }
        return k.copy(groceries = k.groceries + Grocery(newId(), f?.name ?: Names.title(name), food, amt?.nice(), why, added = today))
    }

    /** Checked off: it's in the cart, so it goes in the kitchen, at the size usually bought. */
    fun check(k: Kitchen, id: String): Kitchen {
        val g = k.groceries.firstOrNull { it.id == id && !it.done } ?: return k
        val f = food(g.food ?: "")
        var out = k
        var made = emptyList<String>()
        if (f != null) {
            val last = k.events.lastOrNull { it.what == What.BUY && it.food == f.key && it.size != null }
            val size = last?.size ?: f.pack ?: g.amt ?: Amt(1.0, U.EACH)
            val times = g.amt?.let { a -> f.convert(a, size.u, size)?.let { ceil(it.n / size.n - 0.15).toInt() } ?: if (a.u.container) ceil(a.n).toInt() else 1 } ?: 1
            val before = k.packs.map { it.id }.toSet()
            out = add(k, NewPack(f.key, last?.label ?: f.name, size, times.coerceIn(1, 24), store = k.settings.store))
            made = out.packs.map { it.id }.filter { it !in before }
            out = out.copy(packs = out.packs.map { if (it.id in made) it.copy(listed = true) else it })
        }
        return out.copy(groceries = out.groceries.map { if (it.id == id) it.copy(done = true, packs = made) else it })
    }

    /** Unchecked: takes back what checking it put in the kitchen. */
    fun uncheck(k: Kitchen, id: String): Kitchen {
        val g = k.groceries.firstOrNull { it.id == id && it.done } ?: return k
        var out = k
        for (p in g.packs) out = remove(out, p)
        return out.copy(groceries = out.groceries.map { if (it.id == id) it.copy(done = false, packs = emptyList()) else it })
    }

    fun clearDone(k: Kitchen): Kitchen = k.copy(groceries = k.groceries.filter { !it.done })

    /** The list as a text message, by section of the store. */
    fun listText(k: Kitchen): String {
        val open = k.groceries.filter { !it.done }
        if (open.isEmpty()) return "The grocery list is empty."
        return open.groupBy { book[it.food]?.category ?: Category.OTHER }.toSortedMap(compareBy { it.ordinal }).entries.joinToString("\n\n") { (c, l) ->
            c.label.uppercase() + "\n" + l.sortedBy { it.name }.joinToString("\n") { "- " + it.name + (it.amt?.let { a -> " (" + a.show().ifBlank { "1" } + ")" } ?: "") }
        }
    }

    // ---- what's running out ------------------------------------------------------------------

    fun soon(k: Kitchen, days: Int = k.settings.soonDays): List<Pack> = k.packs.filter { it.expires != null && it.expires - today <= days }.sortedBy { it.expires }

    /** The daily notification: null when there's nothing worth saying. */
    fun summary(k: Kitchen): Pair<String, String>? {
        val s = soon(k).filter { it.expires!! >= today - 3 }
        val low = low(k)
        if (s.isEmpty() && low.isEmpty()) return null
        val lines = ArrayList<String>()
        if (s.isNotEmpty()) lines.add("Use soon: " + s.distinctBy { it.food }.take(5).joinToString(", ") { name(it) + " (" + (if (it.expires!! < today) "was " else "") + Days.near(it.expires, today) + ")" } + more(s.distinctBy { it.food }.size - 5))
        if (low.isNotEmpty()) lines.add("Low or out: " + low.take(6).joinToString(", ") { it.name } + more(low.size - 6))
        val title = when { s.isNotEmpty() && low.isNotEmpty() -> "${s.distinctBy { it.food }.size} to use soon, ${low.size} to buy"; s.isNotEmpty() -> "${s.distinctBy { it.food }.size} to use soon"; else -> "${low.size} running low" }
        return title to lines.joinToString("\n")
    }

    private fun more(n: Int) = if (n > 0) " and $n more" else ""

    fun name(p: Pack): String = if (p.meal) p.label else book[p.food]?.name ?: p.label

    /** What the weekly review asks about: amounts that got uncertain, and anything past its date. */
    fun review(k: Kitchen): List<Pack> = k.packs.filter { it.check || (it.expires != null && it.expires < today) }.sortedWith(compareBy({ it.expires ?: Int.MAX_VALUE }, { it.label }))

    /** Prices paid for a food, newest first, with what that is per ounce or per piece. */
    fun prices(k: Kitchen, food: String): List<Price> = k.events.filter { it.what == What.BUY && it.price != null && it.size != null && it.food == food }.asReversed().map { e ->
        val f = book[food]
        val per = f?.convert(e.size!!, U.OZ, e.size)?.n?.takeIf { it > 0 }
        Price(e.day, e.price!!, e.size!!, e.store, e.label ?: "", per?.let { e.price / it }, if (per != null) "oz" else "each")
    }

    data class Price(val day: Int, val price: Double, val size: Amt, val store: String?, val label: String, val each: Double?, val unit: String)

    companion object {
        /** USDA: leftovers keep 3 to 4 days in the fridge, and are best within 3 to 4 months frozen. */
        const val LEFTOVER_DAYS = 4
        const val FROZEN_MEAL_DAYS = 90
    }
}

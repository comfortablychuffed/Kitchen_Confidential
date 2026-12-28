// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

enum class Closeness { CLOSE, OK }

/** One food of a stand-in, and how much of it: ratio times the amount asked for. */
data class SwapPart(val food: String, val ratio: Double, val byVolume: Boolean = false)

/** Something that can be used instead of `food`. */
data class Swap(
    val food: String, val parts: List<SwapPart>, val level: Closeness, val note: String = "", val mine: Boolean = false,
    /** The most grams of the food it still makes sense for: a spoon of dried basil, but not two cups. */
    val upTo: Double? = null,
) {
    /** Names a swap, to switch it off: "chicken>beef", "buttermilk>milk+lemon". */
    val id: String get() = food + ">" + parts.joinToString("+") { it.food }
}

/** A swap the person added: always 1 for 1. */
data class MySwap(val food: String, val with: String, val bothWays: Boolean = true) {
    fun json(): JsonMap = mapOf("food" to food, "with" to with, "both" to bothWays)

    companion object {
        fun from(m: JsonMap): MySwap? {
            return MySwap(m.str("food") ?: return null, m.str("with") ?: return null, m["both"] != false)
        }
    }
}

/**
 * The swap table (resources/kc/swaps.txt) plus the person's own. Ask it what could stand in for a
 * food; the matcher then picks one that's in the kitchen.
 */
class SwapBook(private val book: FoodBook, text: String, private val mine: List<MySwap> = emptyList(), private val off: Set<String> = emptySet()) {
    private class Group(val level: Closeness, val foods: List<String>)

    private val groups = ArrayList<Group>()
    private val siblings = HashMap<String, Closeness>()
    private val oneWay = HashMap<String, MutableList<Swap>>()
    private val made = HashMap<String, List<Swap>>()
    private val source = text

    init {
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            if (l.isEmpty() || l[0] == '#') continue
            val p = l.split('|')
            when (p[0]) {
                "group" -> groups.add(Group(level(p[1]), p[2].split(',').map { it.trim() }))
                "siblings" -> for (k in p[2].split(',')) siblings[k.trim()] = level(p[1])
                "use" -> {
                    val parts = p[2].split('+').map { x ->
                        val (food, ratio) = x.trim().split(' ', limit = 2)
                        val v = ratio.startsWith("v")
                        SwapPart(food, ratio.removePrefix("v").toDouble(), v)
                    }
                    oneWay.getOrPut(p[1]) { ArrayList() }.add(Swap(p[1], parts, level(p[3]), p.getOrElse(4) { "" }, upTo = p.getOrNull(5)?.trim()?.toDoubleOrNull()))
                }
            }
        }
        for (m in mine) {
            add(m.food, m.with)
            if (m.bothWays) add(m.with, m.food)
        }
    }

    private fun level(s: String) = if (s.trim() == "close") Closeness.CLOSE else Closeness.OK

    private fun add(food: String, with: String) {
        oneWay.getOrPut(food) { ArrayList() }.add(0, Swap(food, listOf(SwapPart(with, 1.0)), Closeness.CLOSE, mine = true))
    }

    fun with(mine: List<MySwap>, off: Set<String>): SwapBook = SwapBook(book, source, mine, off)

    /** Everything that could stand in for a food, best first, without the ones switched off. */
    fun forFood(food: String): List<Swap> = all(food).filter { it.id !in off }

    /** The same, with the ones switched off (for the settings screen). */
    fun all(food: String): List<Swap> = made.getOrPut(food) { build(food) }

    fun isOff(s: Swap) = s.id in off

    private fun build(food: String): List<Swap> {
        val out = LinkedHashMap<String, Swap>()
        fun put(s: Swap) {
            if (s.parts.any { it.food == food }) return
            val had = out[s.id]
            // The person's own swap wins; then a line with its own amounts; then the closer one.
            if (had == null || (!had.mine && had.note.isEmpty() && s.level < had.level)) out[s.id] = s
        }
        val line = book.line(food)
        for (k in line) for (s in oneWay[k].orEmpty()) put(s.copy(food = food))
        val self = book[food]
        self?.parent?.let { p ->
            // Another cut or kind: chicken breast for chicken thighs. And plain "chicken" will do.
            put(Swap(food, listOf(SwapPart(p, 1.0)), Closeness.CLOSE))
            siblings[p]?.let { lv -> for (c in book.children(p)) put(Swap(food, listOf(SwapPart(c.key, 1.0)), lv)) }
        }
        for (g in groups) {
            if (line.none { it in g.foods }) continue
            for (m in g.foods) if (m !in line) put(Swap(food, listOf(SwapPart(m, 1.0)), g.level))
        }
        return out.values.sortedWith(compareBy({ !it.mine }, { it.level }, { it.parts.size }))
    }

    companion object {
        /** USDA safe inside temperatures, for when a swap changes how long something has to cook. */
        fun safeTemp(book: FoodBook, food: String): Int? {
            val line = book.line(food)
            return when {
                line.any { it in setOf("chicken", "turkey", "ground-chicken", "ground-turkey", "duck") } -> 165
                line.any { it.startsWith("ground-") && book[it]?.category == Category.MEAT || it == "sausage" } -> 160
                line.any { it in setOf("beef", "pork", "lamb", "venison", "bison") } -> 145
                line.any { it in setOf("salmon", "trout", "white-fish", "tuna-steak", "shrimp", "scallop", "lobster") } -> 145
                else -> null
            }
        }
    }
}

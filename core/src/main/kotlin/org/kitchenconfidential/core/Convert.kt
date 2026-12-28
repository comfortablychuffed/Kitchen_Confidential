// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import kotlin.math.roundToInt

/** What a recipe's amounts are shown in: as it was written, or all in one unit. */
enum class Measure(val label: String, val unit: U?) {
    WRITTEN("As written", null), GRAMS("Grams", U.G), OUNCES("Ounces", U.OZ), ML("Milliliters", U.ML), CUPS("Cups", U.CUP), TBSP("Tablespoons", U.TBSP), TSP("Teaspoons", U.TSP);

    companion object {
        fun of(s: String?): Measure = entries.firstOrNull { it.name == s } ?: WRITTEN
    }
}

/**
 * Turning amounts into other units. Weight to weight and volume to volume need nothing else;
 * between the two it takes the food, because a cup of flour is 120 g and a cup of honey 340.
 */
object Convert {
    val volumes = listOf(U.GAL, U.QUART, U.PINT, U.CUP, U.FLOZ, U.TBSP, U.TSP, U.L, U.ML)
    val weights = listOf(U.LB, U.OZ, U.KG, U.G)
    val units = volumes + weights

    /** The same amount in every other unit that makes sense, volumes first when that's what was asked. */
    fun all(a: Amt, food: Food? = null): List<Amt> {
        val order = if (a.u.kind == Kind.MASS) weights + volumes else volumes + weights
        // A teaspoon is also 0.001 gallons, which helps nobody.
        return order.filter { it != a.u }.mapNotNull { u -> to(a, u, food) }.filter { it.n >= 0.03 || it.u == U.G || it.u == U.ML }
    }

    fun to(a: Amt, u: U, food: Food? = null, each: Amt? = null): Amt? = when {
        a.u == u -> a
        a.u.kind == u.kind && u.kind != Kind.COUNT -> Amt(a.n * a.u.base / u.base, u)
        else -> food?.convert(a, u, each)
    }

    /** For the converter: "3 cups", "¾ cup", "177 ml", "0.05 gal". */
    fun show(a: Amt): String = number(a) + " " + a.u.label(a.n).ifEmpty { "count" }

    private fun number(a: Amt): String = when (a.u) {
        U.G, U.ML -> if (a.n >= 10) a.n.roundToInt().toString() else small(a.n)
        U.KG, U.L -> trim(a.n, 2)
        U.OZ, U.FLOZ -> if (a.n >= 10) trim(a.n, 1) else small(a.n)
        U.CUP, U.TBSP, U.TSP, U.PINT, U.QUART, U.GAL, U.LB -> fraction(a.n)
        else -> Num.show(a.n)
    }

    /** A cook's fraction when it's really that; otherwise the number, so 0.19 cup isn't called ¼. */
    private fun fraction(d: Double): String {
        val s = Num.show(d)
        val back = Num.read(s)?.first ?: return s
        return if (Math.abs(back - d) <= d * 0.021) s else trim(d, if (d < 1) 2 else 1)
    }

    private fun small(d: Double): String = trim(d, if (d < 1) 2 else 1)

    private fun trim(d: Double, places: Int): String {
        val m = Math.pow(10.0, places.toDouble())
        val r = Math.rint(d * m) / m
        if (r == 0.0 && d > 0) return if (d < 0.001) "under 0.001" else (Math.rint(d * 1000) / 1000).toString()
        return if (r == Math.rint(r)) r.toLong().toString() else r.toString()
    }

    /** An ingredient's amount in one unit. `exact` is false when it had to stay as the recipe has it. */
    class Shown(val text: String, val exact: Boolean)

    /**
     * The amount of an ingredient, `times` over, in the unit asked for. Things that are counted
     * (2 eggs, 3 cloves) stay counted, with their weight next to them when that's the unit.
     */
    fun ingredient(i: Ing, times: Double, to: Measure, food: Food?): Shown {
        val written = i.amount(times)
        val u = to.unit ?: return Shown(written, true)
        val a = i.amt?.let { Amt(it.n * times, it.u) } ?: return Shown(written, true)
        if (a.u == U.PINCH || a.u == U.DASH || a.u == U.DROP) return Shown(written, true)
        val counted = a.u.kind == Kind.COUNT && !a.u.container
        if (counted && u.kind != Kind.MASS) return Shown(written, false)
        // Nobody measures a pound of chicken in cups.
        if (a.u.kind == Kind.MASS && u.kind == Kind.VOLUME && (food == null || food.main || food.category == Category.MEAT || food.category == Category.SEAFOOD)) return Shown(written, false)
        val x = to(a, u, food, i.each) ?: return Shown(written, false)
        if (counted) return Shown(if (x.n * u.base < 0.5) written else "$written (${show(x)})", true)
        // A cup is no way to measure half a teaspoon: with cups come spoons.
        if (to == Measure.CUPS && x.n < 0.24) return Shown(show(spoons(x)), true)
        return Shown(show(x), true)
    }

    private fun spoons(cups: Amt): Amt {
        val b = cups.n * U.CUP.base
        return if (b >= U.TBSP.base * 0.98) Amt(b / U.TBSP.base, U.TBSP) else Amt(b / U.TSP.base, U.TSP)
    }

    /** 350 °F is 177 °C. */
    fun celsius(f: Double): Double = (f - 32) * 5 / 9
    fun fahrenheit(c: Double): Double = c * 9 / 5 + 32
}

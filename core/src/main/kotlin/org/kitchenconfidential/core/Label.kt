// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/**
 * What's written in the QR code on a container of leftovers. It's plain text, so any phone's
 * camera shows something a person can read; this app also finds the container by its number, or
 * adds it when it comes from someone else's kitchen.
 */
data class Label(
    val id: String, val name: String, val amt: Amt? = null, val made: Int? = null, val useBy: Int? = null, val frozen: Boolean = false, val with: List<String> = emptyList(), val meal: Boolean = true, val food: String? = null,
) {
    fun text(): String = buildString {
        append(HEAD).append('\n').append(name.replace(Regex("\\s+"), " ").trim().take(60)).append('\n')
        amt?.let { append(Num.file(it.n)).append(' ').append(it.u.label(it.n).ifEmpty { "count" }).append('\n') }
        made?.let { append(if (meal) "Made " else "Packed ").append(Days.date(it)).append('\n') }
        useBy?.let { append("Use by ").append(Days.date(it)).append('\n') }
        if (frozen) append("Frozen\n")
        if (with.isNotEmpty()) {
            // Short enough that the code stays coarse, and a small label can still be read.
            val l = ArrayList<String>()
            var n = 0
            for (w in with) { if (n + w.length > 88) break; l.add(w); n += w.length + 2 }
            append("With: ").append(l.joinToString(", ")).append(if (l.size < with.size) " and more" else "").append('\n')
        }
        food?.let { append("Food: ").append(it).append('\n') }
        append('#').append(id)
    }

    /** The package it stands for, when it isn't in this kitchen. */
    fun pack(today: Int): Pack {
        val a = amt ?: Amt(1.0, if (meal) U.SERVING else U.EACH)
        val from = made ?: today
        return Pack(
            id, if (meal || food == null) "meal:" + Names.key(name) else food, name, a, a, if (frozen) Place.FREEZER else if (meal) Place.FRIDGE else Place.PANTRY, min(from, today),
            expires = useBy ?: if (meal) from + (if (frozen) Actions.FROZEN_MEAL_DAYS else Actions.LEFTOVER_DAYS) else null, guessed = useBy == null, meal = meal || food == null, made = with,
        )
    }

    private fun min(a: Int, b: Int) = if (a < b) a else b

    companion object {
        const val HEAD = "KITCHEN CONFIDENTIAL"

        fun of(p: Pack, name: String): Label = Label(p.id, name, if (p.meal || p.amt.u != U.EACH || p.amt.n != 1.0) p.amt else null, p.added, p.expires, p.place == Place.FREEZER, p.made, p.meal, if (p.meal) null else p.food)

        fun looks(text: String): Boolean = text.trimStart().startsWith(HEAD, true) && Regex("(?m)^#\\S+\\s*$").containsMatchIn(text)

        fun read(text: String): Label? {
            if (!looks(text)) return null
            val l = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (l.size < 3) return null
            fun day(word: String) = l.firstNotNullOfOrNull { x -> if (x.startsWith("$word ", true)) Days.parse(x.substring(word.length + 1), 20000) else null }
            val packed = day("Packed")
            val food = l.firstOrNull { it.startsWith("Food: ") }?.removePrefix("Food: ")?.trim()
            return Label(
                id = l.last { it.startsWith("#") }.drop(1).take(40), name = l[1],
                amt = l.drop(2).firstNotNullOfOrNull { x -> if (x.first().isDigit()) Regex("^(\\d+(?:\\.\\d+)?) ([a-zA-Z ]+)$").find(x)?.let { m -> U.of(m.groupValues[2])?.let { Amt(m.groupValues[1].toDouble(), it) } } else null },
                made = day("Made") ?: packed, useBy = day("Use by"), frozen = l.any { it.equals("Frozen", true) },
                with = l.firstOrNull { it.startsWith("With: ", true) }?.substring(6)?.removeSuffix(" and more")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                meal = food == null, food = food,
            )
        }
    }
}

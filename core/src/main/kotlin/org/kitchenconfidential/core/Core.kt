// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** The lists that ship inside this module. */
object Core {
    fun text(name: String): String =
        (Core::class.java.getResourceAsStream("/kc/$name") ?: error("missing resource kc/$name")).use { it.readBytes().toString(Charsets.UTF_8) }

    val foods: FoodBook by lazy { FoodBook.load(text("foods.txt")) }
    val swaps: SwapBook by lazy { SwapBook(foods, text("swaps.txt")) }
}

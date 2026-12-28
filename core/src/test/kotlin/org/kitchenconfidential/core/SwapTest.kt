// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The swap table and the make-now lists. */
class SwapTest {
    private val book = Core.foods
    private val today = 20000
    private var n = 0
    private val act = Actions(book, today) { "id${n++}" }

    private fun kitchen(vararg foods: String): Kitchen = foods.fold(Kitchen()) { k, f ->
        val (name, amount) = if ('=' in f) f.split('=') else listOf(f, "")
        val food = book.match(name) ?: error("no food: $name")
        act.add(k, NewPack(food.key, food.name, Amt.parse(amount) ?: food.pack!!))
    }

    private fun matcher(k: Kitchen, avoid: Avoid = Avoid(), swaps: SwapBook = Core.swaps, close: Boolean = false) = Matcher(book, swaps, Stock(book, k.packs, k.settings.always, today), avoid, close)

    private fun card(title: String, vararg ings: String): Card = Card.of(title, Cook.parse(Draft(title, ings.toList(), listOf("Cook.")).cook()), "test", book)

    @Test fun table() {
        for (f in book.all) for (s in Core.swaps.all(f.key)) for (p in s.parts) {
            assertTrue("${s.id}: ${p.food}", book[p.food] != null)
            assertTrue(p.ratio > 0)
        }
        fun can(food: String, with: String) = Core.swaps.forFood(food).any { s -> s.parts.map { it.food } == listOf(with) }
        assertTrue(can("chicken-breast", "beef"))
        assertTrue(can("chicken-thigh", "ground-beef"))
        assertTrue(can("onion", "shallot"))
        assertTrue(can("shallot", "onion"))
        assertTrue(can("chicken-thigh", "chicken-breast"))
        assertFalse(can("milk", "beef"))
        assertEquals(Closeness.CLOSE, Core.swaps.forFood("shallot").first().level)
        assertEquals(165, SwapBook.safeTemp(book, "chicken-thigh"))
        assertEquals(160, SwapBook.safeTemp(book, "ground-beef"))
        assertEquals(145, SwapBook.safeTemp(book, "beef-steak"))
    }

    /** What would be used for one line of a recipe when only these are in the kitchen. */
    private fun instead(line: String, vararg here: String): List<String> {
        val m = matcher(kitchen(*here))
        val c = m.check(Need.of(Cook.parse(Draft("T", listOf(line), listOf("Cook.")).cook()).ings[0], book))
        return m.options(c.need).map { m.say(c, 1.0, it) }
    }

    @Test fun howMuchOfAStandIn() {
        // Strong for mild and mild for strong.
        assertEquals(listOf("¾ tsp cayenne"), instead("2 tbsp hot sauce", "cayenne"))
        assertEquals(listOf("1 tsp hot sauce"), instead("1/8 tsp cayenne", "hot sauce"))
        assertEquals(listOf("1 tsp cayenne"), instead("3 tbsp chili powder", "cayenne"))
        assertEquals(listOf("¼ tsp nutmeg"), instead("1 tsp cinnamon", "nutmeg"))
        // Fresh and dried, and only for a little of it.
        assertEquals(listOf("2 tsp dried basil"), instead("2 tbsp fresh basil", "dried basil"))
        assertEquals(emptyList<String>(), instead("2 cups fresh basil", "dried basil"))
        assertEquals(listOf("4 cloves garlic"), instead("1/2 tsp garlic powder", "garlic"))
        assertEquals(listOf("½ tsp garlic powder"), instead("4 cloves garlic", "garlic powder"))
        // Pieces, spoons and cups, whichever a cook would use.
        assertEquals(listOf("½ onion"), instead("3 shallots", "onion"))
        assertEquals(listOf("2 onions"), instead("3 leeks", "onion"))
        assertEquals(listOf("¼ tsp red pepper flakes"), instead("1 jalapeno", "red pepper flakes"))
        assertEquals(listOf("1¾ oz chicken"), instead("4 shrimp", "chicken"))
        assertEquals(listOf("12 slices bread"), instead("6 croissants", "bread"))
        assertEquals(listOf("¾ cup vegetable oil"), instead("1 cup butter", "vegetable oil"))
        assertEquals(listOf("1 lb ground turkey"), instead("1 lb ground beef", "ground turkey"))
        assertEquals(listOf("1 cup milk + 1 tbsp lemon juice"), instead("1 cup buttermilk", "milk", "lemon"))
        assertEquals(listOf("2 tbsp lemon juice"), instead("2 tbsp lime juice", "lemon"))
        // Vinegar is sour, but it has no peel.
        assertEquals(listOf("1 tsp lemon zest"), instead("1 tsp lime zest", "lemon", "vinegar"))
        assertEquals(listOf("1 tbsp cornstarch"), instead("2 tbsp flour", "cornstarch"))
        assertEquals(emptyList<String>(), instead("3 cups flour", "cornstarch"))
    }

    @Test fun lists() {
        val k = kitchen("ground beef", "onion", "rice", "canned tomatoes")
        val m = matcher(k)
        val ready = card("Beef and Rice", "1 lb ground beef", "1 onion", "1 cup rice", "salt and pepper to taste")
        val swap = card("Chicken and Rice", "1 lb chicken breast", "2 shallots", "1 cup rice")
        val one = card("Beef Stroganoff", "1 lb ground beef", "1 onion", "8 oz egg noodles", "1 cup rice")
        val two = card("Taco Night", "1 lb ground beef", "8 oz mushrooms", "1 cup spinach")
        val all = listOf(ready, swap, one, two)
        fun titles(s: Show) = m.list(all, s).map { it.card.title }
        assertEquals(listOf("Beef and Rice"), titles(Show.NOW))
        assertEquals(listOf("Chicken and Rice"), titles(Show.SWAPS))
        assertEquals(listOf("Beef Stroganoff"), titles(Show.ONE))
        assertEquals(setOf("Chicken and Rice", "Taco Night"), titles(Show.TWO).toSet())
        assertEquals(4, titles(Show.ALL).size)
        val s = m.stand(swap)
        assertEquals(2, s.swaps)
        assertEquals("ground-beef", s.checks[0].using)
        assertEquals("onion", s.checks[1].using)
        assertEquals(0, s.blocked)
    }

    @Test fun missingOneShowsItsSwap() {
        val m = matcher(kitchen("onion", "chicken broth", "potato"))
        val s = m.list(listOf(card("Leek Soup", "2 leeks", "4 cups chicken broth", "2 potatoes")), Show.ONE).single()
        assertEquals("leeks", s.short.single().need.name)
        assertEquals("onion", s.short.single().swap!!.here.single())
    }

    @Test fun specificForGeneral() {
        val m = matcher(kitchen("chicken thighs", "sharp cheddar"))
        assertEquals(Got.HAVE, m.check(Need("chicken", listOf("chicken"))).got)
        assertEquals(Got.HAVE, m.check(Need("shredded cheese", listOf("cheese"))).got)
        // Asked for one cheese, holding another: a swap, named after what's really here.
        val g = m.check(Need("gruyere", listOf("swiss-cheese")))
        assertEquals(Got.SWAP, g.got)
        assertEquals("cheddar", g.using)
    }

    @Test fun notEnough() {
        val m = matcher(kitchen("ground beef=0.5 lb"))
        assertEquals(Got.HAVE, m.check(Need("ground beef", listOf("ground-beef"), Amt(0.75, U.LB))).got) // close is good enough
        val c = m.check(Need("ground beef", listOf("ground-beef"), Amt(2.0, U.LB)))
        assertEquals(Got.SHORT, c.got)
        assertEquals(226.8, c.have!!, 1.0)
    }

    @Test fun moreThanOnePart() {
        val need = Need("buttermilk", listOf("buttermilk"), Amt(1.0, U.CUP))
        assertEquals(listOf("milk", "lemon"), matcher(kitchen("milk", "lemon")).check(need).swap!!.here)
        assertEquals(Got.MISSING, matcher(kitchen("milk")).check(need).got)
    }

    @Test fun herbsCanBeLeftOut() {
        val m = matcher(kitchen("rice"))
        val few = m.check(Need("parsley", listOf("parsley"), Amt(2.0, U.TBSP)))
        assertEquals(Got.SKIP, few.got)
        assertTrue(few.leaveOut)
        assertEquals(Got.MISSING, m.check(Need("basil", listOf("basil"), Amt(3.0, U.CUP))).got)
    }

    @Test fun avoiding() {
        val k = kitchen("butter", "bread", "peanut butter", "milk")
        val nuts = card("PB Toast", "2 slices bread", "2 tbsp peanut butter")
        val dairy = card("Buttered Toast", "2 slices bread", "1 tbsp butter")
        val almond = card("Almond Toast", "2 slices bread", "2 tbsp almond butter")
        assertEquals(listOf("Buttered Toast"), matcher(k, Avoid(allergens = setOf(Allergen.PEANUTS))).list(listOf(nuts, dairy, almond), Show.ALL).filter { it.blocked == 0 }.map { it.card.title })
        assertTrue(matcher(k, Avoid(allergens = setOf(Allergen.DAIRY))).avoided(dairy))
        assertFalse(matcher(k, Avoid(allergens = setOf(Allergen.DAIRY))).avoided(card("Vegan Toast", "2 slices bread", "1 tbsp vegan butter")))
        assertTrue(matcher(k, Avoid(words = setOf("cilantro"))).avoided(card("Salsa", "1 cup chopped cilantro", "2 tomatoes")))
        assertTrue(matcher(k, Avoid(foods = setOf("chicken"))).avoided(card("Wings", "2 lb chicken wings")))
        // Either would do, and one of them is fine.
        assertFalse(matcher(k, Avoid(allergens = setOf(Allergen.DAIRY))).avoided(card("Toast", "2 slices bread", "1 tbsp butter or olive oil")))
        assertFalse(matcher(k, Avoid(allergens = setOf(Allergen.GLUTEN))).avoided(card("Pasta", "8 oz gluten-free pasta")))
    }

    @Test fun mineAndOff() {
        val mine = Core.swaps.with(listOf(MySwap("rice", "broccoli")), emptySet())
        assertEquals("broccoli", mine.forFood("rice").first().parts.single().food)
        assertTrue(mine.forFood("broccoli").any { it.mine })
        val id = Core.swaps.forFood("shallot").first { it.parts.single().food == "onion" }.id
        val off = Core.swaps.with(emptyList(), setOf(id))
        assertTrue(off.forFood("shallot").none { it.id == id })
        assertTrue(off.all("shallot").any { it.id == id })
        // Close swaps only: beef no longer stands in for chicken, thighs still do for breast.
        val m = matcher(kitchen("ground beef", "chicken thighs"), close = true)
        assertEquals("chicken-thigh", m.check(Need("chicken breast", listOf("chicken-breast"))).using)
        assertEquals(Got.MISSING, matcher(kitchen("ground beef"), close = true).check(Need("chicken breast", listOf("chicken-breast"))).got)
    }

    @Test fun useItUpAndFavorites() {
        val k = kitchen("spinach", "rice", "egg")
        val a = card("Spinach Rice", "4 cups spinach", "1 cup rice", "1 egg")
        val b = card("Egg Rice", "2 eggs", "1 cup rice", "1 tsp salt")
        val m = matcher(k)
        assertEquals(listOf("Spinach Rice"), m.list(listOf(a, b), Show.NOW, use = "spinach").map { it.card.title })
        assertEquals("Egg Rice", m.list(listOf(a, b), Show.NOW, favorites = setOf(b.id)).first().card.title)
        assertEquals(listOf("Egg Rice"), m.list(listOf(a, b), Show.NOW, favorites = setOf(b.id), onlyFavorites = true).map { it.card.title })
        assertEquals(listOf("Spinach Rice"), m.list(listOf(a, b), Show.NOW, hidden = setOf(b.id)).map { it.card.title })
        assertEquals(listOf("spinach"), m.stand(a).soon)
    }

    @Test fun cardLines() {
        val c = card("X", "2 (15 oz) cans black beans", "1 tbsp butter or margarine", "parsley (optional)")
        for (x in c.needs) assertEquals(x, Need.line(x.line()))
    }

    @Test fun myCopyOfARecipeIsTheOneShown() {
        val needs = listOf(Need("onion", listOf("onion")), Need("rice", listOf("rice")))
        val cards = listOf(Card("a", "Onion Rice", Meal.SIDE, needs, "public"), Card("b", "Onion rice", Meal.SIDE, needs, "mine"), Card("c", "Other Rice", Meal.SIDE, needs, "public"))
        val m = Matcher(book, Core.swaps, Stock(book, emptyList(), emptySet(), 100), Avoid())
        assertEquals(setOf("b", "c"), m.list(cards, Show.ALL).map { it.card.id }.toSet())
        assertEquals(setOf("a", "c"), m.list(cards, Show.ALL, favorites = setOf("a")).map { it.card.id }.toSet())
    }

    @Test fun wholeCutsBeforeGroundMeat() {
        val k = Actions(book, 100).let { a -> listOf("ground-turkey", "ground-beef", "pork-chop").fold(Kitchen()) { x, f -> a.add(x, NewPack(f, f, Amt(1.0, U.LB))) } }
        val m = Matcher(book, Core.swaps, Stock(book, k.packs, emptySet(), 100), Avoid())
        assertEquals("pork-chop", m.check(Need("chicken cutlets", listOf("chicken-breast"))).using)
        assertTrue(m.check(Need("ground pork", listOf("ground-pork"))).using!!.startsWith("ground-"))
    }

    @Test fun whatASwapTakes() {
        val k = Actions(book, 100).let { a -> listOf("ground-turkey", "milk", "lemon", "onion").fold(Kitchen()) { x, f -> a.add(x, NewPack(f, f, book[f]!!.pack ?: Amt(1.0, U.EACH), 3)) } }
        val m = Matcher(book, Core.swaps, Stock(book, k.packs, setOf("water"), 100), Avoid())
        val beef = m.check(Need("ground beef", listOf("ground-beef"), Amt(1.0, U.LB)))
        assertEquals(Got.SWAP, beef.got)
        assertEquals(listOf(Taken("ground-turkey", Amt(2.0, U.LB))), m.take(beef, 2.0))
        val buttermilk = m.take(m.check(Need("buttermilk", listOf("buttermilk"), Amt(1.0, U.CUP))))
        assertEquals("milk", buttermilk[0].food)
        assertTrue(buttermilk[0].amt.toString(), buttermilk[0].amt!!.let { it.u == U.CUP && it.n in 0.8..1.1 })
        // Counted things come out whole.
        val cut = Actions(book, 100).add(Kitchen(), NewPack("chicken-thigh", "Thighs", Amt(3.0, U.LB)))
        val m2 = Matcher(book, Core.swaps, Stock(book, cut.packs, emptySet(), 100), Avoid())
        val thighs = m2.take(m2.check(Need("chicken cutlets", listOf("chicken-breast"), Amt(4.0, U.EACH)))).single().amt!!
        assertEquals(thighs.toString(), Math.rint(thighs.n), thighs.n, 0.0)
        // As written, and nothing for what isn't there.
        assertEquals(listOf(Taken("onion", Amt(1.0, U.EACH))), m.take(m.check(Need("onion", listOf("onion"), Amt(2.0, U.EACH))), 0.5))
        assertEquals(emptyList<Taken>(), m.take(m.check(Need("shrimp", listOf("shrimp"), Amt(1.0, U.LB))), swap = null))
        assertEquals(null, m.take(m.check(Need("onion", listOf("onion"))))[0].amt)
    }
}

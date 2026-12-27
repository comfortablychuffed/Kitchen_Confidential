// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Numbers, units, ingredient lines and food names. */
class ReadingTest {
    private val book = Core.foods

    private fun line(s: String) = Lines.parse(s).first()
    private fun food(s: String) = book.match(s)?.key

    @Test fun numbers() {
        assertEquals(1.5, Num.read("1 1/2 cups")!!.first, 1e-9)
        assertEquals(1.5, Num.read(Num.plain("1½ cups"))!!.first, 1e-9)
        assertEquals(0.75, Num.read("3/4 cup")!!.first, 1e-9)
        assertEquals(3.0, Num.read("2-3 cloves")!!.second, 1e-9)
        assertEquals(12.0, Num.read("a dozen eggs")!!.first, 1e-9)
        assertNull(Num.read("half and half"))
        assertEquals(0.5, Num.read("½")!!.first, 0.0)
        assertEquals(1.5, Num.read("1½")!!.first, 0.0)
        assertEquals("1½", Num.show(1.5))
        assertEquals("⅓", Num.show(0.33))
        assertEquals("2.4", Num.show(2.43))
        assertEquals("12", Num.show(12.0))
    }

    @Test fun units() {
        assertEquals(U.TBSP, U.of("Tablespoons"))
        assertEquals(U.TBSP, U.of("T"))
        assertEquals(U.TSP, U.of("t"))
        assertEquals(U.LB, U.of("lbs."))
        assertEquals(U.LEAF, U.of("leaves"))
        assertNull(U.of("chicken"))
        assertEquals(Amt(16.0, U.OZ), Amt.parse("16 oz/454 g"))
        assertEquals(Amt(64.0, U.FLOZ), Amt.parse("64 fl oz (1.89 L)"))
        assertEquals(24.0, Amt.parse("12 x 2 oz")!!.n, 1e-9)
        assertEquals(Amt(12.0, U.EACH), Amt.parse("12 each"))
        assertEquals("1¼ lb", Amt(20.0, U.OZ).nice().show())
        assertEquals("1 cup", Amt(48.0, U.TSP).nice().show())
        assertEquals("½ gal", Amt(8.0, U.CUP).nice().show())
    }

    @Test fun lines() {
        line("1 1/2 lbs boneless, skinless chicken thighs, trimmed").let {
            assertEquals(Amt(1.5, U.LB), it.amt)
            assertEquals("boneless skinless chicken thighs", it.name)
            assertEquals("trimmed", it.note)
        }
        line("2 (15-ounce) cans black beans, drained and rinsed").let {
            assertEquals(Amt(2.0, U.CAN), it.amt)
            assertEquals(Amt(15.0, U.OZ), it.each)
            assertEquals("black beans", it.name)
        }
        assertEquals(Amt(15.0, U.OZ), line("1 can (15 oz) black beans").each)
        assertEquals(Amt(12.0, U.OZ), line("2 (6-ounce) salmon fillets").amt)
        assertEquals("salmon fillets", line("2 (6-ounce) salmon fillets").name)
        assertEquals(Amt(6.0, U.CLOVE), line("6 cloves garlic, minced").amt)
        assertEquals("garlic cloves", line("6 garlic cloves, minced").name)
        assertEquals(0.375, line("1/4 cup plus 2 tablespoons sugar").amt!!.n, 1e-3)
        assertEquals("spaghetti", line("200g/7oz spaghetti").name)
        assertEquals("milk", line("1 cup (240 ml) milk").name)
        assertEquals("onion", line("1 onion (halved)").name)
        assertEquals("lemon", line("Juice of 1 lemon").name)
        assertEquals("half and half", line("1 cup half and half").name)
        assertTrue(line("Olive oil, for frying").loose)
        assertTrue(line("2 tablespoons chopped parsley, for garnish").optional)
        assertEquals("egg yolk", line("1 egg yolk beaten with 1 tbsp water").name)
        assertEquals(listOf("vegetable broth", "chicken broth"), line("4 cups vegetable or chicken broth").let { listOf(it.or.first(), it.or.last()) })
        val sp = Lines.parse("Salt and freshly ground black pepper, to taste")
        assertEquals(listOf("salt", "pepper"), sp.map { food(it.name) })
        assertTrue(sp.all { it.loose })
        assertEquals("sauce", Lines.heading("For the sauce:")!!.substringAfterLast(' '))
        assertNull(Lines.heading("2 eggs"))
    }

    @Test fun foods() {
        val want = mapOf(
            "boneless skinless chicken thighs" to "chicken-thigh", "Kosher salt" to "salt", "freshly grated Parmesan cheese" to "parmesan", "extra-virgin olive oil" to "olive-oil",
            "scallions" to "green-onion", "Jalapeño peppers" to "jalapeno", "low-sodium chicken broth" to "chicken-broth", "peanut butter cookies" to "cookie", "cream cheese" to "cream-cheese",
            "butter lettuce" to "lettuce", "hot dog buns" to "bun", "tomato soup" to "canned-soup", "mustard seeds" to "mustard-powder", "bucatini pasta" to "spaghetti", "ground elk" to "ground-venison",
            "whole wheat flour" to "whole-wheat-flour", "red bell pepper" to "bell-pepper", "fresh thyme" to "fresh-thyme", "thyme" to "thyme", "corn starch" to "cornstarch", "eggs" to "egg", "egg whites" to "egg",
        )
        for ((n, k) in want) assertEquals(n, k, food(n))
        // Not a food it knows: better nothing than something wrong.
        assertNull(food("chicken helper"))
        assertNull(food("shishito pepper"))
        assertNull(food("apple pie"))
        assertNull(food(""))
    }

    @Test fun products() {
        fun p(n: String, shelf: String? = null) = book.product(n, shelf)?.key
        assertEquals("peanut-butter", p("CREAMY PEANUT BUTTER", "Nut & Seed Butters"))
        assertEquals("candy", p("PEANUT BUTTER CUPS MILK CHOCOLATE", "Candy"))
        assertEquals("canned-soup", p("TOMATO BASIL", "Canned Soup"))
        assertEquals("cheddar", p("SHARP CHEDDAR CHEESE", "Cheese"))
        assertEquals("cheese", p("COLONEL'S FANCY RESERVE", "Cheese"))
        assertEquals("tortilla-chip", p("TORTILLA CHIPS, SEA SALT", "Chips, Pretzels & Snacks"))
        assertEquals("black-bean", p("ORGANIC BLACK BEANS", "Canned & Bottled Beans"))
        assertEquals("chicken-breast", p("BONELESS SKINLESS CHICKEN BREASTS"))
        assertEquals("ice-cream", p("STRAWBERRY CHEESECAKE", "Ice Cream & Frozen Yogurt"))
    }

    @Test fun weights() {
        fun g(k: String, a: Amt, each: Amt? = null) = book[k]!!.grams(a, each)
        assertEquals(125.0, g("flour", Amt(1.0, U.CUP))!!, 1.0)
        assertEquals(15.0, g("garlic", Amt(3.0, U.CLOVE))!!, 0.1)
        assertEquals(113.0, g("butter", Amt(1.0, U.STICK))!!, 0.5)
        assertEquals(850.5, g("black-bean", Amt(2.0, U.CAN), Amt(15.0, U.OZ))!!, 1.0)
        assertEquals(600.0, g("egg", Amt(1.0, U.DOZEN))!!, 0.1)
        assertNull(g("cinnamon", Amt(1.0, U.HANDFUL)))
        assertEquals(4.0, book["butter"]!!.convert(Amt(1.0, U.LB), U.STICK)!!.n, 0.05)
    }

    @Test fun everyFoodIsWhole() {
        for (f in book.all) {
            assertNotNull(f.key + " package", f.pack)
            assertTrue(f.key + " has no shelf life", f.shelf.pantry != null || f.shelf.fridge != null || f.shelf.freezer != null)
            if (f.parent != null) assertNotNull(f.key + " parent", book[f.parent])
            // Its usual package has to be something a recipe can take from.
            assertTrue(f.key + " package has no weight", f.pack!!.u == U.EACH || f.grams(f.pack!!) != null)
            assertEquals("${f.name} finds itself", f.key, book.match(f.name)?.key)
        }
    }

    @Test fun search() {
        assertEquals("chicken", book.search("chick").first().key)
        assertTrue(book.search("scall").any { it.key == "green-onion" })
        assertTrue(book.search("zzz").isEmpty())
    }

    @Test fun json() {
        val m = Json.map("{\"a\":1.5,\"b\":[true,null,\"x\\u00e9\\n\"],\"c\":{\"d\":\"line\nbreak\"},}")
        assertEquals(1.5, m.num("a")!!, 0.0)
        assertEquals("line\nbreak", m["c"].asMap()!!.str("d"))
        val again = Json.parse(Json.write(m))
        assertEquals(m, again)
        for (bad in listOf("{", "[1,", "\"x", "{\"a\"}", "nope", "")) assertTrue(bad, try { Json.parse(bad); false } catch (e: Json.Bad) { true })
    }

    @Test fun dates() {
        val today = Days.of(java.time.LocalDate.of(2026, 12, 27))
        fun d(s: String) = Days.parse(s, today)?.let { Days.date(it).toString() }
        assertEquals("2027-03-14", d("3/14"))
        assertEquals("2027-03-14", d("3/14/27"))
        assertEquals("2027-03-14", d("Best by MAR 14 2027"))
        assertEquals("2027-03-31", d("Mar 2027"))
        assertEquals("2027-03-31", d("03/2027"))
        assertEquals("2026-12-20", d("12/20"))
        assertEquals("2027-01-17", d("3 weeks"))
        assertEquals("2026-12-28", d("tomorrow"))
        assertEquals("2027-05-02", d("2027-05-02"))
        assertNull(d("13/45/27"))
        assertNull(d("soon"))
        assertEquals("tomorrow", Days.near(today + 1, today))
        assertEquals("3 days ago", Days.near(today - 3, today))
    }
}

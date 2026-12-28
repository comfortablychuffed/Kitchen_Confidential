// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What came with 0.2: where things are kept, other units, cooking step by step, notes, labels, and text from other apps. */
class SecondTest {
    private val book = Core.foods
    private val today = Days.of(java.time.LocalDate.of(2026, 12, 27))
    private var n = 0
    private val act = Actions(book, today) { "id${n++}" }

    private fun add(k: Kitchen, food: String, size: Amt = book[food]!!.pack!!, place: Place? = null, expires: Int? = null, spot: String? = null) = act.add(k, NewPack(food, book[food]!!.name, size, place = place, expires = expires, spot = spot))
    private fun matcher(k: Kitchen) = Matcher(book, Core.swaps, Stock(book, k.packs, k.settings.always, today), k.avoid)
    private fun card(title: String, vararg ings: String): Card = Card.of(title, Cook.parse(Draft(title, ings.toList(), listOf("Cook.")).cook()), "test", book)

    // ---- where things are kept ---------------------------------------------------------------

    @Test fun spots() {
        var k = act.saveSpot(Kitchen(), Spot("spice", "Spice cabinet", Place.PANTRY))
        k = act.saveSpot(k, Spot("door", "Fridge door", Place.FRIDGE, listOf("a.jpg")))
        k = add(k, "cumin", spot = "spice")
        k = add(k, "paprika")
        assertEquals(listOf("spice", null), k.packs.map { it.spot })
        // The next cumin goes where the last one was.
        k = add(k, "cumin")
        assertEquals("spice", k.packs[2].spot)
        k = act.putIn(k, listOf(k.packs[1].id), "spice")
        assertEquals("spice", k.where["paprika"])
        // Into the fridge door: another place, so another date.
        k = add(k, "ketchup")
        val shelf = k.packs[3].expires!!
        k = act.putIn(k, listOf(k.packs[3].id), "door")
        assertEquals(Place.FRIDGE, k.packs[3].place)
        assertTrue(k.packs[3].expires!! < shelf)
        // Out of the fridge again: it isn't in the door any more.
        k = act.move(k, k.packs[3].id, Place.PANTRY)
        assertNull(k.packs[3].spot)
        assertEquals(listOf("Spice cabinet"), k.spotsIn(Place.PANTRY).map { it.name })
        k = act.removeSpot(k, "spice")
        assertTrue(k.packs.all { it.spot == null })
        assertNull(k.where["cumin"])
        assertEquals(4, k.packs.size)
        assertEquals("Pantry", k.spot(Place.PANTRY).name)
    }

    @Test fun aFileThatSaysWhere() {
        val text = "name,counts_as,size,place,spot\nCumin,cumin,2 oz,pantry,Spice cabinet\nKetchup,ketchup,20 oz,fridge door,\nButter,butter,1 lb,fridge,\nChicken thighs,chicken thighs,2 lb,chest freezer,\n"
        val rows = Setup.parse(text, book, today)
        assertEquals(listOf("Spice cabinet", "Fridge door", null, null), rows.map { it.spot })
        assertEquals(listOf(Place.PANTRY, Place.FRIDGE, Place.FRIDGE, Place.FREEZER), rows.map { it.place })
        val k = Setup.add(Kitchen(), rows, act)
        assertEquals(listOf("Spice cabinet", "Fridge door"), k.spots.map { it.name })
        assertEquals("Fridge door", k.spot(k.packs[1].spot)!!.name)
        // Written out and read again, it's all still there.
        val again = Setup.parse(Setup.write(k, book), book, today)
        assertEquals(rows.map { it.spot }, again.map { it.spot })
        // The same file a second time adds nothing by itself.
        assertTrue(Setup.compare(k, again).all { it.out == Setup.HERE })
        // But a file with the places filled in can still say where things are.
        val bare = k.copy(packs = k.packs.map { it.copy(spot = null) }, spots = emptyList(), where = emptyMap())
        val (placed, count) = Setup.place(bare, again, act)
        assertEquals(2, count)
        assertEquals("Spice cabinet", placed.spot(placed.packs[0].spot)!!.name)
    }

    @Test fun whatEachStepTakes() {
        fun uses(ings: String, vararg steps: String): List<List<String>> {
            val r = Cook.parse(Draft("T", ings.split(';').map { it.trim() }, steps.toList()).cook())
            return Uses.of(r, book).map { l -> l.map { r.ings[it].name } }
        }
        assertEquals(
            listOf(listOf("ground beef", "onion"), listOf("whole kernel corn", "cream style corn"), listOf("butter", "milk"), emptyList()),
            uses("1 lb ground beef; 1 onion; 3 tbsp butter; 1/2 cup milk; 1 can whole kernel corn; 1 can cream style corn",
                "Brown the beef and the onions.", "Cover with the whole kernel corn, then the cream corn.", "Mash with the butter and milk.", "Bake for 20 minutes."),
        )
        // Chicken broth isn't the chicken, and pasta is the spaghetti.
        assertEquals(
            listOf(listOf("chicken thighs"), listOf("chicken broth", "spaghetti"), listOf("green onions"), listOf("onion"), emptyList()),
            uses("2 lb chicken thighs; 2 cups chicken broth; 8 oz spaghetti; 3 green onions; 1 onion; 1 can tomato sauce",
                "Brown the chicken.", "Pour in the chicken broth and add the pasta.", "Top with green onions.", "Chop an onion.", "Stir the sauce."),
        )
        // Which pepper isn't clear; both sugars are.
        assertEquals(
            listOf(emptyList(), listOf("butter", "sugar", "brown sugar"), listOf("vanilla extract")),
            uses("1 tsp black pepper; 1 bell pepper; 1 cup butter; 1 cup sugar; 1 cup brown sugar; 1 tsp vanilla extract; 1 cup heavy cream",
                "Add the pepper.", "Cream butter and sugars.", "Beat in the vanilla."),
        )
        // Marked ones are taken as they're marked.
        val r = Cook.parse("Fry @onion{1} in @butter{2%tbsp}.\n\nAdd the butter.\n")
        assertEquals(listOf(listOf(0, 1), emptyList<Int>()), Uses.of(r, book))
        assertTrue(Uses.saysAmounts(Cook.parse("Boil @pasta{1%lb}. Keep 1 cup of the water.\n")))
        assertFalse(Uses.saysAmounts(Cook.parse("Boil @pasta{1%lb} for ~{10%minutes} at 400 degrees.\n")))
    }

    @Test fun twoThingsOnTheStove() {
        val a = Cooking("my:1", "Roast", 5, 1.5, setOf(0, 1, 3), setOf(2), mapOf(0 to Cooking.SKIP, 4 to "beef-turkey", 5 to Cooking.WRITTEN), 1000)
        val b = Cooking("my:2", "Potatoes", 3, since = 5000)
        assertEquals(listOf(a, b), Cooking.read(Cooking.write(listOf(a, b)), 10_000))
        assertEquals(2, a.next)
        assertNull(a.copy(done = setOf(0, 1, 2, 3, 4)).next)
        assertEquals(listOf("Potatoes"), Cooking.read(Cooking.write(listOf(a, b)), 20 * 3_600_000L + 2000).map { it.title })
        assertTrue(Cooking.read("{", 0).isEmpty())
        assertTrue(Cooking.read(null, 0).isEmpty())
    }

    @Test fun aFoodListPastedFromAnotherApp() {
        val reply = "Here's your list:\n\n```csv\nname,counts_as,size,count,left,place,spot,expires,opened,note,price,store\n\"Great Value Beans, Black\",black beans,15 oz,4,,pantry,,,,,0.86,Walmart\nEggs,eggs,18 count,1,,fridge,,,,,3.62,Walmart\n```\nLet me know if anything is off."
        assertTrue(Setup.looks(reply))
        val rows = Setup.parse(Setup.only(reply), book, today)
        assertEquals(listOf("black-bean", "egg"), rows.map { it.food!!.key })
        assertEquals(0.86, rows[0].price!!, 0.001)
        assertFalse(Setup.looks("Chili\nServes 6\n1 lb beef, ground, or turkey"))
        assertFalse(Setup.looks("The name, size and color of a thing don't matter."))
        assertTrue(Setup.looks("item\tsize\tcount\nMilk\t1 gal\t1"))
    }

    @Test fun olderKitchensStillOpen() {
        val old = Json.map("""{"app":"Kitchen Confidential","version":1,"packs":[{"id":"a","food":"milk","label":"Milk","n":0.5,"u":"GAL","size":1,"place":"FRIDGE","added":20000,"expires":20010,"guessed":true}],"favorites":["x"]}""")
        val k = Kitchen.from(old)
        assertEquals(1, k.packs.size)
        assertTrue(k.spots.isEmpty() && k.notes.isEmpty() && k.seen.isEmpty())
        var now = act.saveSpot(k, Spot(Place.FRIDGE.name, "Fridge", Place.FRIDGE, listOf("p.jpg")))
        now = act.note(now, "my:1", "Less salt", 2)
        now = act.leftovers(now, "Chili", 3.0, "my:1", made = listOf("beef", "beans"))
        now = now.copy(seen = mapOf("receipt:1" to today), where = mapOf("milk" to "door"))
        val out = ByteArrayOutputStream()
        Backup.write(out, now, emptyList(), emptyList())
        assertEquals(now, Backup.read(ByteArrayInputStream(out.toByteArray()), null).kitchen)
    }

    // ---- recipes -----------------------------------------------------------------------------

    @Test fun whatRunsOutComesFirst() {
        var k = add(Kitchen(), "chicken-breast", expires = today + 1)
        k = add(k, "spinach", expires = today + 5)
        k = add(k, "rice")
        k = add(k, "egg")
        val cards = listOf(card("Fried Rice", "2 cups rice", "2 eggs"), card("Spinach Omelet", "1 cup spinach", "3 eggs"), card("Chicken and Rice", "1 lb chicken breast", "1 cup rice"))
        fun titles(first: Boolean, fav: Set<String> = emptySet()) = matcher(k).list(cards, Show.NOW, favorites = fav, soonFirst = first).map { it.card.title }
        assertEquals(listOf("Chicken and Rice", "Spinach Omelet", "Fried Rice"), titles(true))
        assertEquals(listOf("Chicken and Rice", "Spinach Omelet", "Fried Rice"), titles(true, setOf("Fried Rice")))
        assertEquals("Fried Rice", titles(false, setOf("Fried Rice")).first())
        assertEquals(listOf("spinach"), matcher(k).stand(cards[1]).soon)
    }

    @Test fun standInsForWhatIsHere() {
        var k = add(Kitchen(), "shallot")
        k = add(k, "onion")
        val m = matcher(k)
        val need = card("Soup", "2 shallots").needs[0]
        assertEquals(Got.HAVE, m.check(need).got)
        // It's here, but it may have gone bad.
        assertEquals(listOf("onion"), m.options(need).first().here)
        assertEquals(1, m.packs(need).size)
        assertTrue(m.elsewhere(need).none { s -> s.parts.any { it.food == "onion" } })
        assertTrue(m.elsewhere(need).any { s -> s.parts.any { it.food == "leek" } })
        // Thrown out, and the onion takes over.
        k = act.toss(k, m.packs(need)[0].id)
        assertEquals("onion", matcher(k).check(need).swap!!.here.single())
        assertTrue(matcher(k.copy(avoid = Avoid(foods = setOf("leek")))).elsewhere(need).none { s -> s.parts.any { it.food == "leek" } })
    }

    @Test fun largerAndSmaller() {
        fun times(line: String, x: Double) = Cook.parse(Draft("x", listOf(line), emptyList()).cook()).ings[0].amount(x)
        assertEquals("4 tbsp", times("4 tbsp butter", 1.0))
        assertEquals("½ cup", times("4 tbsp butter", 2.0))
        assertEquals("6 tbsp", times("2 tbsp oil", 3.0))
        assertEquals("2 tbsp", times("1/4 cup milk", 0.5))
        assertEquals("1½ tsp", times("1 tbsp vinegar", 0.5))
        assertEquals("8 cups", times("4 cups broth", 2.0))
        assertEquals("¾ lb", times("1.5 lb beef", 0.5))
        assertEquals("43½ oz", times("14.5 oz broth", 3.0))
        assertEquals("1¼ lb", times("10 oz beef", 2.0))
        assertEquals("1½ kg", times("500 g flour", 3.0))
        assertEquals("3", times("2 eggs", 1.5))
    }

    @Test fun allInOneUnit() {
        fun show(line: String, to: Measure, x: Double = 1.0): String {
            val i = Cook.parse(Draft("x", listOf(line), emptyList()).cook()).ings[0]
            return Convert.ingredient(i, x, to, book.match(i.name)).let { it.text + if (it.exact) "" else " *" }
        }
        assertEquals("125 g", show("1 cup flour", Measure.GRAMS))
        assertEquals("250 g", show("1 cup flour", Measure.GRAMS, 2.0))
        assertEquals("454 g", show("1 lb ground beef", Measure.GRAMS))
        assertEquals("425 g", show("1 (15 oz) can black beans", Measure.GRAMS))
        assertEquals("2 (100 g)", show("2 eggs", Measure.GRAMS))
        assertEquals("2 *", show("2 eggs", Measure.CUPS))
        assertEquals("2 tbsp", show("2 tbsp olive oil", Measure.CUPS))
        assertEquals("½ cup", show("8 tbsp olive oil", Measure.CUPS))
        assertEquals("16 tbsp", show("1 cup rice", Measure.TBSP))
        assertEquals("1 lb *", show("1 lb ground beef", Measure.CUPS))
        assertEquals("1 pinch", show("1 pinch salt", Measure.GRAMS))
        assertEquals("1 cup *", show("1 cup zork", Measure.GRAMS))
    }

    @Test fun theConverter() {
        fun all(a: Amt, food: String? = null) = Convert.all(a, book[food]).associate { it.u to Convert.show(it) }
        val gallon = all(Amt(1.0, U.GAL))
        assertEquals("16 cups", gallon[U.CUP])
        assertEquals("768 tsp", gallon[U.TSP])
        assertEquals("3785 ml", gallon[U.ML])
        assertNull(gallon[U.G]) // of what?
        assertEquals("454 g", all(Amt(1.0, U.LB))[U.G])
        assertEquals("16 oz", all(Amt(1.0, U.LB))[U.OZ])
        assertEquals("125 g", all(Amt(1.0, U.CUP), "flour")[U.G])
        assertEquals("¾ cup", Convert.show(Amt(0.75, U.CUP)))
        assertEquals("0.19 cup", Convert.show(Amt(0.1875, U.CUP)))
        assertEquals(177, Math.round(Convert.celsius(350.0)).toInt())
        assertEquals(392, Math.round(Convert.fahrenheit(200.0)).toInt())
    }

    @Test fun oneThingAtATime() {
        val long = "Heat the oil in a large pot over medium heat until it shimmers. Add the onions and cook until soft, about 5 to 7 minutes. Stir in 1.5 tbsp of the spices and let them bloom. Add the beef and break it up with a spoon as it browns, about 8 minutes. Drain off most of the fat. Pour in the tomatoes and the broth, scrape up the bottom, and bring it all to a boil. Turn it down and simmer. Enjoy!"
        val r = Cook.parse("---\ntitle: Chili\n---\n\nGet out @ground beef{1%lb}, @onion{1}.\n\n> Best the next day.\n\n$long\n\nServe with rice.\n\n> Freezes well.\n")
        val t = r.tasks
        assertEquals(listOf(0, 0, 1), t.map { it.step })
        assertEquals(listOf("Best the next day."), t[0].notes)
        assertEquals(listOf("Freezes well."), t.last().notes)
        assertEquals(long.filter { !it.isWhitespace() }, t.filter { it.step == 0 }.joinToString("") { it.does.text }.filter { !it.isWhitespace() })
        assertTrue(t[0].does.text.endsWith("."))
        assertTrue(t[1].does.text.endsWith("Enjoy!"))
    }

    @Test fun recipesFromOtherApps() {
        val one = "---\ntitle: Toast\nservings: 2\ntime: 5 minutes\n---\n\nGet out @bread{2%slices}, @butter{1%tbsp}(soft).\n\nToast it.\n\nButter it.\n"
        val two = one.replace("Toast\n", "Tea\n")
        assertEquals(listOf(one), Cook.files("Sure, here it is:\n\n```\n$one```\nEnjoy!"))
        assertEquals(listOf("Toast", "Tea"), Cook.files(one + "\n" + two).map { Cook.parse(it).title })
        assertEquals(listOf("Toast", "Tea"), Cook.files("```cook\n$one```\nand\n```cook\n$two```").map { Cook.parse(it).title })
        assertTrue(Cook.files("Toast\n2 slices bread\nToast it.").isEmpty())
        val d = Draft.read("Here you go!\n\n$one")
        assertEquals("Toast", d.title)
        assertEquals(listOf("2 slices bread", "1 tbsp butter, soft"), d.ingredients)
        assertEquals(listOf("Toast it.", "Butter it."), d.steps)
        assertEquals("Toast", Draft.read("Toast\nServes 2\nIngredients\n2 slices bread\nDirections\nToast it.").title)
        // What the app asks other apps for is what it can read.
        val r = Cook.parse(Prompts.recipe().substringAfter("exactly this layout:\n\n").substringBefore("\n\nRules:"))
        assertEquals(listOf("chicken thighs", "chicken broth", "garlic", "eggs", "salt"), r.ings.map { it.name })
        assertEquals(Meal.DINNER, r.meal)
        assertEquals(2, r.method.size)
        assertTrue(Prompts.BLANK in Prompts.recipe() && Prompts.BLANK !in Prompts.recipe("https://a.test/b") && "https://a.test/b" in Prompts.recipe("https://a.test/b"))
        val header = Prompts.food.lines().first { it.startsWith("name,") }
        assertTrue(header.split(',').all { it in Setup.columns })
    }

    @Test fun notesOnARecipe() {
        var k = act.note(Kitchen(), "my:1", " Less salt next time ")
        k = act.note(k, "my:1", "Needed 5 more minutes", 1)
        k = act.note(k, "my:1", "  ")
        assertEquals(listOf("Less salt next time" to null, "Needed 5 more minutes" to 1), k.notes["my:1"]!!.map { it.text to it.step })
        val text = Cook.withNotes("---\ntitle: Soup\n---\n\nBoil @water{1%cup}.\n", k.notes["my:1"]!!)
        val r = Cook.parse(text)
        assertEquals(listOf("Note: Less salt next time", "Step 2: Needed 5 more minutes"), r.steps.filter { it.note }.map { it.text })
        k = act.changeNote(k, "my:1", k.notes["my:1"]!![0].id, "No salt")
        assertEquals("No salt", k.notes["my:1"]!![0].text)
        for (x in k.notes["my:1"]!!) k = act.changeNote(k, "my:1", x.id, "")
        assertTrue(k.notes.isEmpty())
    }

    // ---- leftovers and their labels ----------------------------------------------------------

    @Test fun leftoversInContainers() {
        val k = act.leftovers(Kitchen(), "Chili", 5.0, "my:1", Place.FREEZER, 2, listOf("ground beef", "onion"))
        assertEquals(listOf(3.0, 2.0), k.packs.map { it.amt.n })
        assertEquals(today + 90, k.packs[0].expires)
        assertEquals(Place.FREEZER, k.packs[0].place)
        assertEquals(1, act.leftovers(Kitchen(), "Soup", 2.0).packs.size)
        assertEquals(today + 4, act.leftovers(Kitchen(), "Soup", 2.0).packs[0].expires)
        assertEquals(listOf(1.0, 1.0, 1.0), act.leftovers(Kitchen(), "Soup", 3.0, containers = 3).packs.map { it.amt.n })
    }

    @Test fun labels() {
        val many = listOf("ground beef", "onion", "kidney beans", "tomatoes", "chili powder", "garlic", "beef broth", "bell pepper", "cumin", "cheddar")
        val p = act.leftovers(Kitchen(), "Weeknight Beef and Bean Chili", 3.0, "my:1", Place.FREEZER, made = many).packs[0]
        val text = Label.of(p, p.label).text()
        assertTrue("${text.length}", text.toByteArray().size <= 215) // more would make the code too fine for a small label
        assertTrue(text.contains("3 servings\nMade 2026-12-27\nUse by 2027-03-27\nFrozen\n"))
        val l = Label.read(text)!!
        assertEquals(p.id, l.id)
        assertEquals(p.label, l.name)
        assertEquals(Amt(3.0, U.SERVING), l.amt)
        assertEquals(today, l.made)
        assertEquals(many.take(l.with.size), l.with)
        assertTrue(l.with.size >= 5)
        // From someone else's freezer into this one.
        val mine = l.pack(today + 10)
        assertTrue(mine.meal)
        assertEquals(Place.FREEZER, mine.place)
        assertEquals(p.expires, mine.expires)
        // Something that isn't a meal: a pound of elk burger.
        val elk = add(Kitchen(), "ground-venison", Amt(1.0, U.LB), Place.FREEZER).packs[0]
        val e = Label.read(Label.of(elk, "Elk burger").text())!!
        assertFalse(e.meal)
        assertEquals("ground-venison", e.pack(today).food)
        assertEquals(Amt(1.0, U.LB), e.pack(today).amt)
        assertNull(Label.read("https://example.com"))
        assertNull(Label.read("KITCHEN CONFIDENTIAL is a nice name"))
        assertNotNull(Label.read(text.replace("\n", "\r\n")))
    }

    @Test fun theGuideReads() {
        assertTrue(Guide.parts.isNotEmpty())
        val g = Guide.read("# Top\n\n## One\n\nSome **bold** text.\n- a point\n1. first\n2. second\n\n## Two\n\nMore")
        assertEquals(listOf("One", "Two"), g.map { it.title })
        assertEquals(listOf(Guide.Kind.TEXT, Guide.Kind.POINT, Guide.Kind.STEP, Guide.Kind.STEP), g[0].blocks.map { it.kind })
        assertEquals(listOf("Some " to false, "bold" to true, " text." to false), g[0].blocks[0].text)
    }
}

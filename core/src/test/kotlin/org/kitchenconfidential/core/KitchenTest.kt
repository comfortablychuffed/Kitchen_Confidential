// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adding, using, cooking, buying, and the files the app reads and writes. */
class KitchenTest {
    private val book = Core.foods
    private val today = Days.of(java.time.LocalDate.of(2026, 12, 27))
    private var n = 0
    private fun at(day: Int) = Actions(book, day) { "id${n++}" }
    private val act = at(today)

    private fun add(k: Kitchen, food: String, size: Amt, count: Int = 1, a: Actions = act, place: Place? = null, expires: Int? = null, price: Double? = null) =
        a.add(k, NewPack(food, book[food]!!.name, size, count, place, expires, price))

    @Test fun adding() {
        val k = add(Kitchen(), "milk", Amt(1.0, U.GAL), 2)
        assertEquals(2, k.packs.size)
        assertEquals(Place.FRIDGE, k.packs[0].place)
        assertEquals(today + 10, k.packs[0].expires)
        assertTrue(k.packs[0].guessed)
        val typed = add(Kitchen(), "milk", Amt(1.0, U.GAL), expires = today + 4).packs[0]
        assertFalse(typed.guessed)
        assertEquals(today + 4, typed.expires)
    }

    @Test fun openingAndFreezing() {
        var k = add(Kitchen(), "salsa", Amt(16.0, U.OZ))
        assertTrue(k.packs[0].expires!! > today + 300)
        k = act.open(k, k.packs[0].id)
        assertEquals(today + 14, k.packs[0].expires)
        k = add(Kitchen(), "chicken-thigh", Amt(2.0, U.LB))
        assertEquals(today + 2, k.packs[0].expires)
        k = act.move(k, k.packs[0].id, Place.FREEZER)
        assertEquals(today + 270, k.packs[0].expires)
        k = at(today + 60).move(k, k.packs[0].id, Place.FRIDGE)
        assertEquals(today + 62, k.packs[0].expires) // thawed: cook it within two days
        // A typed date stays when it only moves between shelf and fridge.
        k = add(Kitchen(), "ketchup", Amt(20.0, U.OZ), expires = today + 100)
        assertEquals(today + 100, act.move(k, k.packs[0].id, Place.FRIDGE).packs[0].expires)
    }

    @Test fun usingTossingAndUndoingAMistake() {
        var k = add(Kitchen(), "salsa", Amt(16.0, U.OZ))
        val id = k.packs[0].id
        k = act.setLeft(k, id, 8.0)
        assertEquals(0.5, k.packs[0].left, 1e-9)
        assertEquals(today, k.packs[0].opened) // using some opens it
        assertEquals(What.USE, k.events.last().what)
        assertTrue(act.setLeft(k, id, 0.1).packs.isEmpty())
        val tossed = act.toss(k, id)
        assertTrue(tossed.packs.isEmpty())
        assertEquals(What.TOSS, tossed.events.last().what)
        val removed = act.remove(add(Kitchen(), "salsa", Amt(16.0, U.OZ)).let { x -> k = x; x }, k.packs[0].id)
        assertTrue(removed.packs.isEmpty() && removed.events.isEmpty())
    }

    @Test fun cooking() {
        var k = add(Kitchen(), "chicken-thigh", Amt(2.0, U.LB))
        k = add(k, "onion", Amt(3.0, U.EACH))
        k = add(k, "black-bean", Amt(15.0, U.OZ), 2)
        k = add(k, "soy-sauce", Amt(15.0, U.FLOZ))
        k = add(k, "cinnamon", Amt(2.0, U.OZ))
        val (after, changes) = act.cook(k, "r1", listOf(
            Use("chicken", Amt(1.5, U.LB)), Use("onion", Amt(1.0, U.EACH)), Use("black-bean", Amt(1.0, U.CAN)), Use("soy-sauce", Amt(0.25, U.CUP)), Use("cinnamon", Amt(1.0, U.HANDFUL)), Use("saffron", Amt(1.0, U.PINCH)),
        ))
        assertEquals(0.5, after.packs.first { it.food == "chicken-thigh" }.amt.n, 1e-6)
        assertEquals(2.0, after.packs.first { it.food == "onion" }.amt.n, 1e-6)
        assertEquals(1, after.packs.count { it.food == "black-bean" })
        assertEquals(13.0, after.packs.first { it.food == "soy-sauce" }.amt.n, 0.05)
        assertTrue(after.packs.first { it.food == "cinnamon" }.check) // can't tell: the review asks
        assertEquals(1, after.made["r1"]!!.times)
        assertEquals(5, changes.size)
        assertEquals(listOf("cinnamon"), act.review(after).map { it.food })
    }

    @Test fun cookingTakesOpenedAndOldestFirst() {
        var k = add(Kitchen(), "milk", Amt(1.0, U.GAL), expires = today + 9)
        k = add(k, "milk", Amt(1.0, U.GAL), expires = today + 3)
        k = add(k, "milk", Amt(1.0, U.QUART), expires = today + 20)
        k = act.open(k, k.packs[2].id)
        val (a, _) = act.cook(k, "r", listOf(Use("milk", Amt(8.0, U.CUP))))
        assertEquals(2, a.packs.size) // the opened quart is gone
        assertEquals(1.0, a.packs.first { it.expires == today + 9 }.amt.n, 1e-9)
        assertEquals(0.75, a.packs.first { it.expires != today + 9 }.amt.n, 1e-6)
    }

    @Test fun leftovers() {
        var k = act.leftovers(Kitchen(), "Chicken Souvlaki", 3.0, "r1")
        val p = k.packs.single()
        assertTrue(p.meal)
        assertEquals(today + 4, p.expires)
        assertEquals("3 servings", p.amt.show())
        k = act.setLeft(k, p.id, 2.0)
        assertEquals(2.0, k.packs[0].amt.n, 0.0)
        assertTrue(act.setLeft(k, p.id, 0.0).packs.isEmpty())
        // Leftovers never count as an ingredient.
        assertTrue(Stock(book, k.packs, emptySet(), today).having("chicken").isEmpty())
        assertEquals(today + 90, act.move(k, p.id, Place.FREEZER).packs[0].expires)
    }

    @Test fun lowAndOften() {
        var k = Kitchen(keep = setOf("egg"))
        assertEquals(listOf("egg"), act.low(k).map { it.food })
        k = add(k, "egg", Amt(12.0, U.EACH))
        assertTrue(act.low(k).isEmpty())
        assertEquals("Eggs", act.low(act.setLeft(k, k.packs[0].id, 2.0)).single().name)
        // Bought every two weeks and used up: suggested when it's gone.
        var m = Kitchen()
        for (d in listOf(60, 45, 30, 15)) { val a = at(today - d); m = add(m, "milk", Amt(1.0, U.GAL), a = a); m = at(today - d + 10).usedUp(m, m.packs[0].id) }
        assertTrue(act.low(m).single().out)
        assertTrue(act.low(m).single().reason.contains("every 2 weeks"))
        assertTrue(act.low(act.notNow(m, "milk")).isEmpty())
        // Bought as often, but thrown out: not suggested.
        var t = Kitchen()
        for (d in listOf(60, 45, 30, 15)) { val a = at(today - d); t = add(t, "lettuce", Amt(1.0, U.HEAD), a = a); t = at(today - d + 10).toss(t, t.packs[0].id) }
        assertTrue(act.low(t).isEmpty())
    }

    @Test fun groceries() {
        var k = act.need(Kitchen(), "chicken thighs", amt = Amt(1.5, U.LB), why = "Souvlaki")
        k = act.need(k, "Boneless skinless chicken thighs", amt = Amt(8.0, U.OZ), why = "Curry")
        k = act.need(k, "birthday candles")
        assertEquals(2, k.groceries.size)
        assertEquals(2.0, k.groceries[0].amt!!.n, 1e-6)
        assertEquals("Souvlaki; Curry", k.groceries[0].why)
        assertNull(k.groceries[1].food)
        assertTrue(act.listText(k).contains("MEAT\n- Chicken thighs (2 lb)"))
        val done = act.check(k, k.groceries[0].id)
        assertEquals(1, done.packs.size)
        assertEquals("chicken-thigh", done.packs[0].food)
        assertTrue(done.groceries[0].done)
        assertTrue(act.check(done, k.groceries[1].id).packs.size == 1) // not a food: only crossed off
        val back = act.uncheck(done, k.groceries[0].id)
        assertTrue(back.packs.isEmpty() && back.events.isEmpty() && !back.groceries[0].done)
        assertEquals(1, act.clearDone(done).groceries.size)
        // Next time it comes in the size that was bought last, and as many as it takes.
        var b = add(Kitchen(), "black-bean", Amt(15.0, U.OZ))
        b = act.need(b, "black beans", amt = Amt(3.0, U.CAN))
        assertEquals(4, act.check(b, b.groceries[0].id).packs.size)
    }

    @Test fun everydayFoodsAreSuggestedWhenLow() {
        // Bought once: paprika is on the checklist, plantains aren't.
        var k = add(add(Kitchen(), "paprika", Amt(2.0, U.OZ)), "plantain", Amt(2.0, U.EACH))
        assertEquals(emptyList<Low>(), act.low(k))
        k = act.setLeft(act.setLeft(k, k.packs[0].id, 0.5), k.packs[1].id, 1.0)
        assertEquals(listOf("paprika"), act.low(k).map { it.food })
        assertEquals("Running low", act.low(k)[0].reason)
        k = act.usedUp(act.usedUp(k, k.packs[0].id), k.packs[1].id)
        assertEquals("Ran out today", act.low(k).single().reason)
        assertEquals("Ran out 5 days ago", at(today + 5).low(k).single().reason)
        assertEquals(emptyList<Low>(), at(today + 30).low(k))
        // One of a thing that's sold one at a time isn't "low".
        assertEquals(emptyList<Low>(), act.low(add(Kitchen(), "cabbage", Amt(1.0, U.EACH))))
    }

    @Test fun oneLemonOutOfFour() {
        var k = add(add(Kitchen(), "lemon", Amt(4.0, U.EACH)), "chicken-broth", Amt(32.0, U.OZ))
        val whole = k.packs[0].expires
        k = act.cook(k, "x", listOf(Use("lemon", Amt(0.5, U.EACH)), Use("chicken-broth", Amt(1.0, U.CUP)))).first
        assertEquals(3.5, k.packs[0].amt.n, 1e-9)
        assertNull(k.packs[0].opened)
        assertEquals(whole, k.packs[0].expires)
        assertEquals(today, k.packs[1].opened)
        assertEquals(today + 4, k.packs[1].expires)
    }

    @Test fun checkedOffThenScanned() {
        val a = act
        var k = a.need(Kitchen(), "Milk")
        k = a.check(k, k.groceries[0].id)
        assertEquals(1, k.packs.size)
        assertTrue(k.packs[0].listed)
        k = a.add(k, NewPack("milk", "Great Value Whole Milk", Amt(0.5, U.GAL), barcode = "078742351865"))
        assertEquals(1, k.packs.size)
        assertEquals("Great Value Whole Milk", k.packs[0].label)
        assertEquals(1, k.events.count { it.what == What.BUY })
        assertEquals(listOf(k.packs[0].id), k.groceries[0].packs)
        // A second carton is a second carton.
        k = a.add(k, NewPack("milk", "Great Value Whole Milk", Amt(0.5, U.GAL), barcode = "078742351865"))
        assertEquals(2, k.packs.size)
    }

    @Test fun summary() {
        assertNull(act.summary(Kitchen()))
        var k = add(Kitchen(keep = setOf("egg")), "spinach", Amt(10.0, U.OZ), expires = today + 1)
        k = add(k, "rice", Amt(5.0, U.LB))
        val (title, text) = act.summary(k)!!
        assertEquals("1 to use soon, 1 to buy", title)
        assertEquals("Use soon: Spinach (tomorrow)\nLow or out: Eggs", text)
    }

    @Test fun prices() {
        var k = add(Kitchen(), "ground-beef", Amt(1.0, U.LB), price = 6.40)
        k = add(k, "ground-beef", Amt(3.0, U.LB), price = 15.0)
        val p = act.prices(k, "ground-beef")
        assertEquals(0.3125, p[0].each!!, 1e-4)
        assertEquals(0.40, p[1].each!!, 1e-4)
    }

    @Test fun barcodes() {
        assertEquals("042100005264", Barcode.of("04252614", short = true)!!.code)
        assertEquals("042100005264", Barcode.of("0042100005264")!!.code)
        assertEquals("012345000065", Barcode.of("01234565", short = true)!!.code)
        assertEquals("3017620422003", Barcode.of("3017620422003")!!.code)
        assertNull(Barcode.of("042100005265")) // the last digit is wrong
        assertNull(Barcode.of("hello"))
        // A meat counter label: the store's item number and the price.
        val l = Barcode.of("200001807541")!!
        assertEquals("00001", l.store!!.item)
        assertEquals(7.54, l.store!!.price!!, 1e-9)
        assertEquals(l.key("Safeway"), Barcode.of("0200001807541")!!.key("safeway"))
        assertNull(Barcode.of("042100005264")!!.store)
    }

    @Test fun productList() {
        val rows = (0 until 1000).map { i ->
            val b = "0%010d".format(i * 7919L + 1600000000L)
            ProductList.Row(b + Barcode.checkDigit(b), "Product $i, Whole Milk", "Brand ${i / 50}", "${i % 40 + 1} oz", if (i % 2 == 0) "Milk" else "Cheese", 1000L + i)
        } + ProductList.Row("96385074", "Small Bar", "", "", "Candy", 5)
        val f = java.io.ByteArrayOutputStream()
        ProductList.write(f, "2026-10-29", rows.shuffled(java.util.Random(1)))
        val bytes = f.toByteArray()
        val l = ProductList { at, n -> bytes.copyOfRange(at.toInt(), at.toInt() + n) }
        assertEquals(1001, l.count)
        assertEquals("2026-10-29", l.date)
        for (r in rows) assertEquals(r, l.find(r.code))
        assertNull(l.find("000096385074"))
        assertNull(l.find("016000000018"))
        assertNull(l.find("999999999993"))
        val p = l.find(rows[2].code)!!.product(book)
        assertEquals("milk", p.food)
        assertEquals(Amt(3.0, U.OZ), p.size)
        assertEquals("Brand 0 Product 2, Whole Milk", p.label)
    }

    @Test fun theShelfDecidesWhatAProductNameMeans() {
        fun f(name: String, shelf: String?) = book.product(name, shelf)?.key
        assertEquals("juice", f("Splash Blast Pineapple Mango Flavored Water Beverage", "Fruit & Vegetable Juice, Nectars & Fruit Drinks"))
        assertEquals("canned-soup", f("Black Bean, Organic", "Canned Soup"))
        assertEquals("chicken-broth", f("Swanson Chicken Broth", "Canned Soup"))
        assertEquals("cookie", f("Orange European Biscuits", "Cookies & Biscuits"))
        assertEquals("diced-tomato", f("Classic Diced Tomatoes", "Tomatoes"))
        assertEquals("cheese", f("Peppadew & Chive", "Cheese"))
        assertEquals("flavored-yogurt", f("Greek Yogurt, Strawberry", "Yogurt"))
        assertEquals("greek-yogurt", f("Plain Nonfat Greek Yogurt", "Yogurt"))
        assertEquals("cheddar", f("Low Fat, Sharp Cheddar", "Cheese"))
        assertEquals("cheddar", f("Cheese, Wisconsin Sharp Cheddar", "Cheese"))
        assertEquals("rice", f("Long grain rice", null))
        assertNull(f("Claw Meat", "Canned Seafood"))
        // Only for keeping track: never what a recipe asks for.
        assertEquals(emptyList<String>(), Need.of(Ing("pork rinds"), book).foods)
    }

    @Test fun myFoodsWorkLikeOthers() {
        val b = book.with(listOf(Food("my:elk-burger", "Elk burger", Category.MEAT, Place.FREEZER, "ground-beef")))
        val elk = b.match("elk burger")!!
        assertEquals("my:elk-burger", elk.key)
        assertEquals(listOf("my:elk-burger", "ground-beef"), b.line(elk.key))
        assertEquals(book["ground-beef"]!!.shelf, elk.shelf)
        val k = Actions(b, today).add(Kitchen(), NewPack(elk.key, "Elk", Amt(1.0, U.LB)))
        assertEquals(Got.HAVE, Matcher(b, Core.swaps, Stock(b, k.packs, emptySet(), today), Avoid()).check(Need("ground beef", listOf("ground-beef"), Amt(1.0, U.LB))).got)
    }

    @Test fun learnedProducts() {
        val k = act.add(Kitchen(), NewPack("black-bean", "Bush's Black Beans", Amt(15.0, U.OZ), barcode = "039400016144"))
        assertEquals("Bush's Black Beans", k.learned["039400016144"]!!.label)
        val p = Product.openFoodFacts("""{"status":1,"product":{"product_name":"Sharp cheddar","brands":"Tillamook, x","quantity":"8 oz","categories_tags":["en:dairies","en:cheeses"]}}""", book)!!
        assertEquals("cheddar", p.food)
        assertEquals("Tillamook Sharp cheddar", p.label)
        assertEquals(Amt(8.0, U.OZ), p.size)
        assertNull(Product.openFoodFacts("""{"status":0}""", book))
        assertNull(Product.openFoodFacts("<html>", book))
    }

    @Test fun setupFile() {
        val csv = "Name,Counts As,Size,Count,Left,Place,Expires,Opened,Note\n\"Beans, black\",black beans,15 oz,4,,pantry,Mar 2028,,\nTillamook cheddar,,2 lb,1,half,,,yes,\nGround elk,,1 lb,6,,freezer,,,2026 season\nMystery jar,,,,,,,,\n"
        val rows = Setup.parse(csv, book, today)
        assertEquals(4, rows.size)
        assertEquals("black-bean", rows[0].food!!.key)
        assertEquals("2028-03-31", Days.date(rows[0].expires!!).toString())
        assertEquals(0.5, rows[1].left, 0.0)
        assertEquals("ground-venison", rows[2].food!!.key)
        assertEquals(Place.FREEZER, rows[2].place)
        assertNull(rows[3].food)
        val k = Setup.add(Kitchen(), rows, act)
        assertEquals(11, k.packs.size)
        assertEquals(1.0, k.packs.first { it.food == "cheddar" }.amt.n, 1e-9)
        // What it writes, it reads.
        val again = Setup.add(Kitchen(), Setup.parse(Setup.write(k, book), book, today), act)
        assertEquals(k.packs.map { Triple(it.food, it.amt, it.place) }.toSet(), again.packs.map { Triple(it.food, it.amt, it.place) }.toSet())
        assertEquals("'=1+1", Setup.write(add(Kitchen(), "rice", Amt(1.0, U.LB)).let { x -> x.copy(packs = x.packs.map { it.copy(label = "=1+1") }) }, book).lines()[1].substringBefore(','))
    }

    @Test fun savedAndReadBack() {
        var k = add(Kitchen(keep = setOf("egg"), favorites = setOf("a"), hidden = setOf("b"), mySwaps = listOf(MySwap("rice", "quinoa", false)), swapsOff = setOf("x>y"), avoid = Avoid(setOf("beet"), setOf(Allergen.SESAME), setOf("okra"))), "milk", Amt(1.0, U.GAL), price = 3.99)
        k = act.need(k, "eggs", amt = Amt(12.0, U.EACH))
        k = act.leftovers(k, "Chili", 2.5)
        k = act.cook(k, "r", listOf(Use("milk", Amt(1.0, U.CUP)))).first
        k = k.copy(foods = listOf(Food("my:pemmican", "Pemmican", Category.SNACKS, names = listOf("bison pemmican"))), snaps = listOf(Snap("s", "s.jpg", today, "half gone")), settings = k.settings.copy(alertAt = 900, store = "Safeway", stores = listOf("Safeway"), always = setOf("water")), learned = mapOf("1" to Learned("X", "rice", Amt(2.0, U.LB), Place.PANTRY)), notNow = mapOf("rice" to 5))
        assertEquals(k, Kitchen.from(Json.map(Json.write(k.json()))))
        // A file from an older version, with less in it, still opens.
        assertEquals(1, Kitchen.from(Json.map("""{"packs":[{"id":"1","food":"rice","n":5,"u":"LB"},{"broken":true}]}""")).packs.size)
        assertEquals("my:pemmican", book.with(k.foods).match("bison pemmican")!!.key)
    }

    @Test fun backup() {
        val dir = Files.createTempDirectory("kc").toFile()
        val photo = File(dir, "a1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val k = add(Kitchen(), "rice", Amt(5.0, U.LB))
        val out = ByteArrayOutputStream()
        Backup.write(out, k, listOf(SavedRecipe("m1", "mine", "---\ntitle: Soup\n---\nBoil @water{1%cup}."), SavedRecipe("m2", "web", "---\ntitle: Soup\n---\nOther.")), listOf(photo))
        val to = File(dir, "restored")
        val b = Backup.read(ByteArrayInputStream(out.toByteArray()), to)
        assertEquals(k, b.kitchen)
        assertEquals(listOf("m1", "m2"), b.recipes.map { it.id })
        assertEquals(3, File(to, "a1.jpg").length())
        assertTrue(try { Backup.read(ByteArrayInputStream("not a zip".toByteArray()), null); false } catch (e: IllegalArgumentException) { true })
        dir.deleteRecursively()
    }

    @Test fun backupCantWriteElsewhere() {
        val out = ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { z ->
            fun put(n: String, b: ByteArray) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(b); z.closeEntry() }
            put("kitchen.json", "{}".toByteArray()); put("photos/../../evil.jpg", byteArrayOf(1)); put("photos/.hidden", byteArrayOf(1)); put("photos/ok.jpg", byteArrayOf(1))
        }
        val dir = Files.createTempDirectory("kc").toFile()
        try {
            val b = Backup.read(ByteArrayInputStream(out.toByteArray()), File(dir, "in"))
            assertEquals(setOf("evil.jpg", "ok.jpg"), b.photos.toSet())
            assertEquals(setOf("evil.jpg", "ok.jpg"), File(dir, "in").list()!!.toSet())
        } catch (e: java.util.zip.ZipException) {
            // Android 14 and later refuse such a file altogether.
        }
        assertFalse(File(dir, "evil.jpg").exists())
        dir.deleteRecursively()
    }

    @Test fun log() {
        val f = Files.createTempFile("kc", ".log").toFile()
        val a = LogBook(f, keep = 5, maxBytes = 300)
        for (i in 1..40) a.add("test", "line $i\nwith a break", i.toLong())
        val b = LogBook(f, keep = 5, maxBytes = 300)
        assertEquals("line 40 with a break", b.all().last().text)
        assertTrue(b.all().size <= 5)
        assertTrue(f.length() < 1000)
        b.clear()
        assertFalse(f.exists())
        assertNotNull(b.add("x", "y"))
        f.delete()
    }
}

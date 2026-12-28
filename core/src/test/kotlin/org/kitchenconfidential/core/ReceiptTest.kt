// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receipts: from a register, from a store's app, and from photos of them. */
class ReceiptTest {
    private val book = Core.foods
    private val today = Days.of(java.time.LocalDate.of(2026, 12, 27))

    private fun rows(text: String, k: Kitchen = Kitchen(), find: (String, Boolean) -> Product? = { _, _ -> null }): List<SetupRow> = Receipts.rows(Receipts.read(text.trimIndent().lines(), today), k, book, today, find)
    private fun SetupRow.short() = "${food?.key ?: "-"} $count x ${size.show().ifEmpty { "1" }} $price" + (out?.let { " ($it)" } ?: "")

    private val register = Samples.register
    private val delivery = Samples.delivery

    @Test fun aRegisterReceipt() {
        val r = Receipts.read(register.trimIndent().lines(), today)
        assertEquals("Walmart", r.store)
        assertEquals(Days.of(java.time.LocalDate.of(2026, 12, 22)), r.day)
        assertEquals(
            listOf("heavy-cream 1 x 32 fl oz 4.98", "black-bean 4 x 15 oz 0.86", "banana 1 x 2.4 lb 1.4", "onion 1 x 3 lb 2.88", "- 1 x 1 5.97 (Not food)", "tomato-sauce 2 x 8 oz 0.42"),
            rows(register).map { it.short() },
        )
        assertEquals("Great Value heavy cream", rows(register)[0].name)
        assertEquals("GV HVY CRM 32", rows(register)[0].printed)
    }

    @Test fun aBarcodeOnAReceiptSaysWhatItReallyIs() {
        // Walmart leaves the last digit off, which only checks the others.
        assertEquals(listOf("078742351865"), Receipts.barcodes("007874235186"))
        assertEquals("bananas", Receipts.produce("000000004011"))
        assertEquals("bananas", Receipts.produce("94011"))
        assertNull(Receipts.produce("007874235186"))
        val list = mapOf("078742080413" to Product("Heavy Whipping Cream", "Great Value", Amt(32.0, U.FLOZ), null, "heavy-cream", ""), "078742371559" to Product("Motor Oil", "Super Tech", null, null, null, ""))
        val r = rows(register, find = { c, _ -> list[c] })
        assertEquals("Great Value Heavy Whipping Cream", r[0].name)
        assertEquals("078742080413", r[0].barcode)
        // One digit read wrong is another product: when the names have nothing in common, the name wins.
        assertEquals("black-bean", r[1].food!!.key)
        assertNull(r[1].barcode)
        // The store's brand on both isn't something in common.
        val corn = rows(register, find = { c, _ -> if (c == "078742371559") Product("Premium Yellow Popping Corn", "Great Value", Amt(32.0, U.OZ), "Popcorn", "popcorn", "") else null })
        assertEquals("black-bean 4 x 15 oz 0.86", corn[1].short())
        // Nor is a brand the only thing there: then the number is all there is to go by.
        val chips = rows("DORITOS 002840009089 F 4.98 N\nCHEETOS 002840058987 F 4.98 N\nTOTAL 9.96", find = { c, _ -> if (c.startsWith("0284000")) Product("Doritos Nacho Cheese", "Doritos", Amt(9.25, U.OZ), "Chips", "tortilla-chip", "") else null })
        assertEquals("tortilla-chip", chips[0].food?.key)
    }

    @Test fun lettersReadAsDigits() {
        val r = rows("Walmart\nSHRD M0ZZ 007874201234 F 2.22 N\nGV BUTTERM1LK 007874201235 F 2.98 N\nB0NELE55 HAM 160Z 007874201236 F 5.98 N\nC0KE ZER0 12PK 004900004255 F 7.98 X\n8 CT BUNS 007874201238 F 1.24 N\nTOTAL 20.40")
        assertEquals(listOf("SHRD MOZZ", "GV BUTTERMILK", "BONELESS HAM 16OZ", "COKE ZERO 12PK", "8 CT BUNS"), r.map { it.printed })
        assertEquals(listOf("mozzarella", "buttermilk", "ham"), r.take(3).map { it.food?.key })
        assertEquals(Amt(16.0, U.OZ), r[2].size)
    }

    @Test fun samsClub() {
        val r = rows(
            """
            990312230 EM BFBN BURF 12.86 N
            990312230 EM BFBN BURF 12.86 N
            990003155 BABY WIPES 21.74 T
               287945 FRESHMOZZ F 8.28 N
               287945 FRESHMOZZ F 8.28 N
            980264013 LTSTRINGCHSF 7.27 N
            984308172 MM 52Z AJ 2F 6.77 N
                         2 @ 2.00-
            E V INST SV  FRESHMOZZ  4.00-N
                    SUBTOTAL 76.06
                       TOTAL 81.28
            Sam's Club Anytown SD 00000
            """,
        )
        assertEquals(listOf("frozen-meal 2 x 1 12.86", "- 3", "mozzarella 2 x 8 oz 6.28", "mozzarella 1 x 8 oz 7.27", "juice 1 x 52 oz 6.77"), r.map { it.short() }.map { if (it.startsWith("- 1 x")) "- 3" else it })
        assertEquals("Not food", r[1].out)
        assertEquals("Light string cheese", r[3].name)
        assertEquals("Sam's Club", r[0].store)
    }

    @Test fun aGrocersReceiptWithNamesFirst() {
        val r = rows(
            """
            SAFEWAY
            Anytown SD 00000
            GROCERY
            SIG SEL DICED TOM    1.25 S
            2 QTY SIG SEL PASTA    2.98 S
            Regular Price 3.98
            Card Savings 1.00-
            PRODUCE
            WT GRAPES RED SEEDLESS
            2.15 lb @ ${'$'}1.99 /lb     4.28 S
            2 @ 0.79
            LEMONS LARGE   1.58 S
            GEN MERCHANDISE
            KITCHEN TIMER  5.49 T
            MEAT
            PORK LOIN CHOPS BNLS   8.12 S
            TAX   0.36
            **** BALANCE   27.85
            Credit Purchase 12/21/26 18:03
            """,
        )
        assertEquals(listOf("diced-tomato", "pasta", "grape", "lemon", null, "pork-chop"), r.map { it.food?.key })
        assertEquals("2 x 1.49", "${r[1].count} x ${r[1].price}")
        assertEquals(Amt(2.15, U.LB), r[2].size)
        assertEquals(Amt(2.0, U.EACH), r[3].size)
        assertEquals("Not marked as food", r[4].out)
    }

    @Test fun aWalmartDelivery() {
        val r = Receipts.read(delivery.trimIndent().lines(), today)
        assertEquals("Walmart", r.store)
        assertEquals(today - 3, r.day)
        assertEquals(
            listOf(
                "milk 1 x 128 fl oz 2.97", "black-bean 4 x 15 oz 0.86", "banana 1 x 6 1.32", "spinach 1 x 5 oz 2.98", "greek-yogurt 2 x 21.2 oz 4.98", "- 1 x 1 15.94 (Not food)", "- 1 x 8 lb 15.48 (Not food)", "tomato 1 x 1⅓ lb 1.58",
                "short-pasta 1 x 16 oz 1.84 (Didn't come)", "short-pasta 1 x 16 oz 0.98", "cilantro 1 x 1 0.87 (Didn't come)",
            ),
            rows(delivery).map { it.short() },
        )
        assertEquals(listOf("Great Value Whole Vitamin D Milk", "Great Value Black Beans", "Bananas", "Marketside Fresh Organic Baby Spinach", "Chobani Zero Sugar Greek Yogurt, Vanilla"), rows(delivery).take(5).map { it.name })
    }

    @Test fun aSamsClubPickupCopiedFromThePage() {
        val r = rows(
            """
            Order Details
            Hi, Member!
            Dec 19, 2026
            Member's Mark Boneless Skinless Chicken Breasts, priced per pound
            ${'$'}2.66/lb
            Weight 6.12 lbs
            Qty 1
            ${'$'}16.28
            Member's Mark Large White Eggs, 24 ct.
            ${'$'}7.98
            Qty 2
            $
            15
            96
            Member's Mark Premium Bath Tissue, 45 rolls
            ${'$'}23.98
            Qty 1
            ${'$'}23.98
            Unleaded Fuel
            ${'$'}3.129/gal
            Qty 10.500 gal
            Store location
            Subtotal
            ${'$'}53.85
            Total
            ${'$'}58.60
            """,
        )
        assertEquals(listOf("chicken-breast 1 x 6⅛ lb 16.28", "egg 2 x 24 7.98", "- 1 x 8 23.98 (Not food)"), r.map { it.short() })
        assertEquals("Sam's Club", r[0].store)
        assertEquals("Member's Mark Boneless Skinless Chicken Breasts", r[0].name)
    }

    @Test fun aScreenshotWithThePriceBesideTheName() {
        val r = rows(
            """
            12:07  LTE 83%
            Delivered Dec 20
            Great Value 2% Reduced Fat Milk,  ${'$'}2.97
            128 fl oz
            Qty 1
            Fresh Hass Avocado, Each  ${'$'}3.52
            Qty 4
            All Natural* 80% Lean/20% Fat  ${'$'}22.47
            Ground Beef Chuck, 5 lb Roll
            Qty 1
            Buy again  View details
            Subtotal  ${'$'}28.96
            """,
        )
        assertEquals(listOf("milk 1 x 128 fl oz 2.97", "avocado 1 x 4 3.52", "ground-beef 1 x 5 lb 22.47"), r.map { it.short() })
    }

    @Test fun aSavedPage() {
        val html = """<!DOCTYPE html><html><head><title>Order</title><style>.x{color:red}</style><script>var a = "$9.99";</script></head><body>
            <div><span>Great Value Black Beans, 15 oz Can</span><div>Qty <b>4</b></div><span>${'$'}3.44</span><span>${'$'}0.86 ea</span></div>
            <div>Bananas, Each</div><div>Qty 6</div><div>${'$'}1.32</div><div>Subtotal</div><div>${'$'}4.76</div></body></html>"""
        val l = Html.page(html)
        assertEquals(listOf("Great Value Black Beans, 15 oz Can", "Qty 4", "${'$'}3.44", "${'$'}0.86 ea", "Bananas, Each", "Qty 6", "${'$'}1.32", "Subtotal", "${'$'}4.76"), l)
        assertEquals(listOf("black-bean 4 x 15 oz 0.86", "banana 1 x 6 1.32"), rows(l.joinToString("\n")).map { it.short() })
        val saved = "From: <Saved by Blink>\nContent-Type: multipart/related;\n\n------MultipartBoundary--x\nContent-Type: text/html\nContent-Transfer-Encoding: quoted-printable\n\n<!DOCTYPE html><html><body><p>Jalape=C3=B1o Pep=\npers, Each</p><p>Qty 2</p></body></html>\n------MultipartBoundary--x--\n"
        assertEquals(listOf("Jalape\u00f1o Peppers, Each", "Qty 2"), Html.page(saved))
    }

    @Test fun linesOutOfAPicture() {
        // Names and prices are far apart, and the paper leans a little: the right side is lower.
        fun p(t: String, x: Double, y: Double, w: Double) = Piece(t, x, y + x * 0.02, x + w, 30.0)
        val l = Receipts.lines(listOf(p("GV BLK BEANS", 40.0, 100.0, 260.0), p("BANANAS", 40.0, 150.0, 150.0), p("0.86 N", 800.0, 100.0, 120.0), p("007874237155 F", 420.0, 100.0, 300.0), p("1.40 N", 800.0, 150.0, 120.0)), Math.atan(0.02))
        assertEquals(listOf("GV BLK BEANS  007874237155 F  0.86 N", "BANANAS  1.40 N"), l)
    }

    @Test fun picturesThatOverlap() {
        val a = listOf("9:41", "Order details", "Great Value Milk, 1 gal", "Qty 1", "$2.97", "Bananas, Each", "Qty 6", "$1.32", "Home  Search  Cart")
        val b = listOf("9:42", "Order details", "Bananas, Each", "Qty 6", "$1.32", "Eggs, 12 Count", "Qty 1", "$2.10")
        assertEquals(listOf("9:41", "Order details", "Great Value Milk, 1 gal", "Qty 1", "$2.97", "Bananas, Each", "Qty 6", "$1.32", "Eggs, 12 Count", "Qty 1", "$2.10"), Receipts.join(listOf(a, b)))
        // Nothing in common: all of both.
        assertEquals(4, Receipts.join(listOf(listOf("Milk 2.97", "Eggs 2.10"), listOf("Bread 3.10", "Rice 4.00"))).size)
    }

    @Test fun whatWasPutRightIsRemembered() {
        val first = rows(register)
        val fixed = first[0].copy(name = "Heavy cream", food = book["half-and-half"])
        val mystery = SetupRow("Zzqx", null, Amt(1.0, U.EACH), place = Place.PANTRY, store = "Walmart", printed = "ZZQX 12")
        val k = Receipts.remember(Kitchen(), listOf(fixed), listOf(mystery))
        val again = rows(register.replace("TOM SCE", "ZZQX 12"), k)
        assertEquals("half-and-half", again[0].food!!.key)
        assertEquals("Heavy cream", again[0].name)
        assertEquals("Left out last time", again.last().out)
        // Another store's "GV HVY CRM 32" is its own business.
        assertEquals("heavy-cream", Receipts.rows(Receipts.read(listOf("Costco", "GV HVY CRM 32 007874208041 F 4.98 N"), today), k, book, today) { _, _ -> null }[0].food!!.key)
    }

    @Test fun whatIsAReceipt() {
        assertTrue(Receipts.looks(register))
        assertTrue(Receipts.looks(delivery))
        assertFalse(Receipts.looks("Chili\nServes 6\n1 lb ground beef\n1.50 cups beans\nBrown the beef."))
        assertFalse(Receipts.looks(Prompts.recipe()))
        assertFalse(Receipts.notFood("Great Value Whole Vitamin D Milk", book["milk"]))
        assertTrue(Receipts.notFood("Spring Valley Vitamin C Gummies", null))
    }

    @Test fun whatWasScannedAtHomeIsNotAddedTwice() {
        val act = Actions(book, today)
        val r = rows(delivery)
        var k = act.add(Kitchen(), NewPack("milk", "Great Value Whole Milk", Amt(1.0, U.GAL), barcode = "078742351865"))
        k = act.add(k, NewPack("black-bean", "Black beans", Amt(15.0, U.OZ), 2)) // two of the four
        k = act.add(k, NewPack("spinach", "Spinach", Amt(16.0, U.OZ))) // another size: another package
        k = Actions(book, today - 9).add(k, NewPack("greek-yogurt", "Yogurt", Amt(21.2, U.OZ), 2)) // from before that day
        k = act.need(k, "Bananas")
        k = act.check(k, k.groceries[0].id) // checked off in the store: the receipt takes its place
        val c = Receipts.compare(k, r, today - 3).filter { it.out == Setup.HERE }.map { it.food!!.key }
        assertEquals(listOf("milk"), c)
        assertEquals(r, Receipts.compare(k, r, null))
    }

    @Test fun addingOneTicksOffTheList() {
        val act = Actions(book, today)
        val before = Actions(book, today - 4)
        var k = before.need(Kitchen(), "Milk")
        k = before.need(k, "Eggs")
        k = before.need(k, "Black beans")
        k = act.need(k, "Bananas") // wanted again since: that delivery isn't the answer
        k = before.check(k, k.groceries[0].id) // checked off in the store already
        assertEquals(1, k.packs.size)
        val r = rows(delivery).filter { it.out == null }
        k = Setup.add(k, r, act)
        assertEquals(1, k.packs.count { it.food == "milk" }) // the real one took its place
        assertEquals("Great Value Whole Vitamin D Milk", k.packs.first { it.food == "milk" }.label)
        assertEquals(listOf(true, false, true, false), k.groceries.map { it.done })
        assertEquals(4, k.groceries[2].packs.size)
        // Bought three days ago: its days are counted from then.
        assertEquals(today - 3, k.packs.first { it.food == "milk" }.added)
        assertEquals(today + 7, k.packs.first { it.food == "milk" }.expires)
        assertEquals(0.86, act.prices(k, "black-bean")[0].price, 0.001)
        assertEquals(Receipts.mark(Receipts.read(delivery.trimIndent().lines(), today)), Receipts.mark(Receipts.read(delivery.trimIndent().lines(), today)))
    }

    @Test fun aPageWithMoreAboutEachThing() {
        val r = rows("""
            Dec 24, 2026 order
            Your items were delivered
            12 items received
            Great Value Whole Vitamin D Milk
            Size: 128 fl oz
            Multipack Quantity: 1
            Qty 1
            ${'$'}3.12
            Add to cart
            Boneless, Skinless Chicken Breasts, 4.7 - 6.1 lb Tray
            5.21 lb
            ${'$'}13.86
            ${'$'}2.66/lb
            Marketside Fresh Organic Baby Spinach, 16 oz
            Flavor: Original
            Qty 1
            ${'$'}4.18
            Picked up on Dec 20
            Item #980012345
            Member's Mark 90/10 Lean Ground Beef, Priced Per Pound
            ${'$'}23.10
            Qty: 1
            4.62 lb
            Subtotal
            ${'$'}44.26
        """)
        assertEquals(listOf("milk 1 x 128 fl oz 3.12", "chicken-breast 1 x 5.2 lb 13.86", "spinach 1 x 16 oz 4.18", "ground-beef 1 x 4⅝ lb 23.1"), r.map { it.short() })
        assertEquals("Member's Mark 90/10 Lean Ground Beef", r[3].name)
    }

    @Test fun whatTheOrderComesToSaysWhatAPriceIsFor() {
        val items = "Great Value Black Beans, 15 oz\nQty: 3\n%s\nKikkoman Soy Sauce, 15 fl oz\nQty: 1\n\$3.28\nTotal \$5.86"
        // One can is $0.86; or three of them are $2.58. The same thing either way.
        for (x in listOf("\$0.86", "\$2.58")) assertEquals(listOf("black-bean 3 x 15 oz 0.86", "soy-sauce 1 x 15 fl oz 3.28"), rows(items.format(x)).map { it.short() })
    }

    @Test fun namesThatLookLikeWordsOfThePage() {
        val r = rows("""
            Order total ${'$'}33.27
            Items received (4)
            Great Value Purified Drinking Water, 16.9 fl oz Bottles, 40 Count
            Quantity: 2
            Unit price: ${'$'}5.52
            Total: ${'$'}11.04
            Snapple Peach Tea, 16 fl oz, 6 Pack
            Quantity: 1
            Unit price: ${'$'}6.48
            Total: ${'$'}6.48
            Homestyle Buttermilk Biscuits, 8 Count
            Quantity: 3
            Unit price: ${'$'}1.98
            Total: ${'$'}5.94
            Total Raisin Bran Cereal, 16 oz
            Quantity: 1
            Unit price: ${'$'}4.93
            Total: ${'$'}4.93
            Subtotal: ${'$'}28.39
            Driver tip: ${'$'}4.88
            Total: ${'$'}33.27
            You might also like
            Hello Panda Cookies
            ${'$'}2.50
        """)
        assertEquals(listOf("Great Value Purified Drinking Water", "Snapple Peach Tea", "Homestyle Buttermilk Biscuits", "Total Raisin Bran Cereal"), r.map { it.name })
        assertEquals(listOf(2, 6, 3, 1), r.map { it.count })
        assertEquals(listOf(5.52, 1.08, 1.98, 4.93), r.map { it.price })
    }

    @Test fun pricesAboveTheNames() {
        val r = rows("""
            Shopped (2)
            ${'$'}3.12
            Great Value Whole Vitamin D Milk, 128 fl oz
            Qty 1
            ${'$'}7.94
            Great Value Sharp Cheddar Cheese Block, 16 oz
            Qty 2
            Weight-adjusted (1)
            ${'$'}1.32
            Fresh Bananas
            2.4 lb
            Qty 1
            Subtotal
            ${'$'}12.38
        """)
        assertEquals(listOf("milk 1 x 128 fl oz 3.12", "cheddar 2 x 16 oz 3.97", "banana 1 x 2⅜ lb 1.32"), r.map { it.short() })
    }

    @Test fun namesThatLookLikeTheEndOfAReceipt() {
        assertEquals(
            listOf("yogurt", "snap-pea", "heavy-cream"),
            rows("WALMART\nTOTAL 2% YOG 068954400123 F 4.98 N\nSNAP PEAS 007874201239 F 2.98 N\nGV HVY CRM 32 007874208041 F 4.98 N\nSUBTOTAL 12.94\nTOTAL 12.94\nVISA TEND 12.94").map { it.food?.key },
        )
        assertEquals(
            listOf("CHKN TENDER", "SNAP PEAS", "CASHEWS", "CAN CORN"),
            rows("SAFEWAY\nGROCERY\nCHKN TENDER 5.98 S\nSNAP PEAS 2.99 S\nCASHEWS 7.49 S\n2 @ 1.25\nCAN CORN 2.50 S\nTAX 0.00\n**** BALANCE 18.96\nDEBIT TEND 18.96\nCHANGE 0.00").map { it.printed },
        )
    }

    @Test fun aTable() {
        val eggs = listOf("cooked-chicken 1 x 1 lb 4.98", "egg 2 x 24 9.84")
        for (d in listOf("\$", "")) assertEquals(eggs, rows("Sam's Club\nOrder number 10012345678\nITEM DESCRIPTION QTY UNIT PRICE AMOUNT\n980012345 Member's Mark Rotisserie Chicken 1 ${d}4.98 ${d}4.98\n980012346 Member's Mark Large Eggs 24 ct 2 ${d}9.84 ${d}19.68\nTotal ${d}24.66").map { it.short() })
        // Without item numbers.
        assertEquals(
            listOf("milk 2 x 1 gal 3.12", "banana 1 x 6 1.38", "soy-sauce 1 x 15 fl oz 3.28"),
            rows("Your Walmart receipt\nItem Qty Price Total\nGreat Value Whole Milk 1 gal 2 \$3.12 \$6.24\nBananas 6 \$0.23 \$1.38\nKikkoman Soy Sauce 15 fl oz 1 \$3.28 \$3.28\nTotal \$10.90").map { it.short() },
        )
    }

    @Test fun linesInPieces() {
        val want = listOf("milk 1 x 1 gal 3.12", "banana 1 x 2.4 lb 1.4", "black-bean 4 x 15 oz 0.86", "- 1 x 1 5.97 (Not food)")
        assertEquals(want, rows("Walmart\nST# 00001 OP# 000001 TE# 01 TR# 00001\nGV WHL MLK\n007874235187 F\n3.12 O\nBANANAS\n000000004011\n2.42 lb @ 1 lb /0.58\n1.40 O\nGV BLK BEANS\n007874237155 F\n4 AT 1 FOR 0.86\n3.44 O\nCLRX WIPES\n004460001593\n5.97 X\nSUBTOTAL\n13.93\nTOTAL\n13.93").map { it.short() })
        assertEquals(want, rows("Walmart\nIn-store purchase\nDec 22, 2026\nGV WHL MLK\n\$3.12\nBANANAS\n\$1.40\n2.42 lb\nGV BLK BEANS\nQty 4\n\$3.44\nCLRX WIPES\n\$5.97\nSubtotal\n\$13.93").map { it.short() })
    }
}

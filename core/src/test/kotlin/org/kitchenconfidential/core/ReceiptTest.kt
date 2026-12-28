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

    private val register = """
        Walmart
        Save money. Live better.
        100 MAIN ST
        ANYTOWN SD 00000
        ST# 01604 OP# 009044 TE# 44 TR# 08647
        GV HVY CRM 32 007874208041 F 4.98 N
        GV BLK BEANS 007874237155 F
        4 AT 1 FOR 0.86 3.44 N
        BANANAS 000000004011KF
        2.42 lb @ 1 lb /0.58 1.40 N
        YEL ONIONS 3L 003338366602 F 2.88 N
        CLRX WIPES 004460001593 5.97 X
        SHRD MOZZ 007874201234 F 2.22 N
        ** VOIDED ENTRY **
        SHRD MOZZ 007874201234 F 2.22-N
        TOM SCE 007874200321 F 0.42 N
        TOM SCE 007874200321 F 0.42 N
        SUBTOTAL 19.51
        TAX 1 6.200 % 0.37
        TOTAL 19.88
        VISA TEND 19.88
        # ITEMS SOLD 10
        TC# 1234 5678 9012 3456 7890
        12/22/26 17:42:09
    """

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

    private val delivery = """
        9:41
        Order details
        Dec 24, 2026 order
        Order# 200010000000042
        Delivery from store
        Delivered on Dec 24
        Return eligible until Sun, Jan 31
        Complete,
        Placed
        9 items delivered
        7 shopped
        Great Value Whole Vitamin D Milk, Gallon, Plastic, Jug, 128 Fl Oz
        Qty 1
        ${'$'}2.97
        Great Value Black Beans, 15 oz Can
        Qty 4
        ${'$'}3.44
        ${'$'}0.86 ea
        Bananas, Each
        Qty 6
        ${'$'}1.32
        ${'$'}0.22 ea
        Marketside Fresh Organic Baby Spinach,
        5 oz Clamshell
        Qty 1
        ${'$'}2.98
        Chobani Zero Sugar Greek Yogurt, Vanilla, 5.3 oz, 4 Count
        Qty 2
        ${'$'}9.96
        ${'$'}4.98 ea
        Bounty Select-A-Size Paper Towels, 6 Double Rolls
        Qty 1
        ${'$'}15.94
        Purina ONE Dry Dog Food, Chicken & Rice, 8 lb Bag
        Qty 1
        ${'$'}15.48
        1 weight adjusted
        Fresh Roma Tomato, Each
        Qty 5
        Final weight 1.35 lbs
        ${'$'}1.58
        1 substitution
        Barilla Classic Penne Pasta, 16 oz
        Qty 1
        ${'$'}1.84
        Substituted with
        Great Value Penne, 16 oz
        Qty 1
        ${'$'}0.98
        1 unavailable item
        Fresh Cilantro Bunch, Each
        Qty 1
        ${'$'}0.87
        Payment method
        Ending in 0000
        ${'$'}50.98
        Subtotal
        ${'$'}47.44
        Driver tip
        ${'$'}5.44
        Total
        ${'$'}53.48
    """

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
}

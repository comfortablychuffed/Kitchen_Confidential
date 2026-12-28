// SPDX-License-Identifier: GPL-3.0-only
package org.kitchenconfidential.core

/** Receipts made up for the tests, laid out like real ones. */
object Samples {
    /** From a Walmart register. */
    val register = """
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

    /** A Walmart order the way its app and website show it. */
    val delivery = """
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
}
